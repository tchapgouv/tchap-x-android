/*
 * MIT License
 *
 * Copyright (c) 2026. DINUM
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
 * IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
 * DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR
 * OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE
 * OR OTHER DEALINGS IN THE SOFTWARE.
 */

package fr.gouv.tchap.android.features.location.api

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.lifecycle.Lifecycle
import coil3.compose.AsyncImagePainter
import io.element.android.features.enterprise.api.remoteconfig.MapTilerConfig
import io.element.android.features.location.api.Location
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.designsystem.utils.OnLifecycleEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

private val snapshotRetryDelaysMs = listOf(2_000L, 5_000L, 15_000L)

@Immutable
internal data class TchapMapSnapshotState(
    val readyFile: File?,
    val reloadVersion: Int,
    val onDecodeError: () -> Unit,
)

@Composable
internal fun rememberTchapMapSnapshotState(
    location: Location,
    zoom: Double,
    maxWidth: Dp,
    maxHeight: Dp,
    hasValidSize: Boolean,
    darkMode: Boolean,
    mapTilerConfig: MapTilerConfig?,
): TchapMapSnapshotState {
    val context = LocalContext.current
    val isInspectionMode = LocalInspectionMode.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val tchapMapRenderer: TchapMapRenderer = remember(darkMode, isInspectionMode, mapTilerConfig) {
        if (isInspectionMode) {
            FakeTchapMapRenderer()
        } else {
            DefaultTchapMapRenderer(darkMode = darkMode, context = context, mapTilerConfig = mapTilerConfig)
        }
    }
    val locationUiData = remember(location, zoom, maxWidth, maxHeight, density) {
        LocationUiData(
            location = location,
            mapZoom = zoom,
            mapSize = DpSize(maxWidth, maxHeight),
            density = density,
        )
    }
    val imageFile = remember(tchapMapRenderer, locationUiData) {
        tchapMapRenderer.getStaticMapFileFromLocation(locationUiData)
    }
    var isSnapshotReady by remember(imageFile) {
        mutableStateOf(imageFile.exists() && imageFile.length() > 0L)
    }
    var reloadVersion by remember(imageFile) { mutableIntStateOf(0) }
    var reloadTrigger by remember(imageFile) { mutableIntStateOf(0) }
    val currentIsSnapshotReady by rememberUpdatedState(isSnapshotReady)

    LaunchedEffect(imageFile, locationUiData, hasValidSize, reloadTrigger) {
        if (!hasValidSize) return@LaunchedEffect
        if (imageFile.exists() && imageFile.length() > 0L) {
            isSnapshotReady = true
            return@LaunchedEffect
        }
        for (attempt in 0..snapshotRetryDelaysMs.size) {
            if (attempt > 0) {
                delay(snapshotRetryDelaysMs[attempt - 1])
            }
            if (tchapMapRenderer.generateMapSnapshot(locationUiData)) {
                isSnapshotReady = true
                reloadVersion++
                break
            }
        }
    }

    var hasPausedWhileMissing by remember(imageFile) { mutableStateOf(false) }
    OnLifecycleEvent { _, event ->
        when (event) {
            Lifecycle.Event.ON_PAUSE -> {
                if (!currentIsSnapshotReady) {
                    hasPausedWhileMissing = true
                }
            }
            Lifecycle.Event.ON_RESUME -> {
                if (hasPausedWhileMissing && !currentIsSnapshotReady) {
                    hasPausedWhileMissing = false
                    reloadTrigger++
                }
            }
            else -> Unit
        }
    }

    DisposableEffect(context, isSnapshotReady) {
        if (isSnapshotReady) {
            return@DisposableEffect onDispose {}
        }
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
        val hadUnavailableNetwork = AtomicBoolean(connectivityManager?.activeNetwork == null)
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                hadUnavailableNetwork.set(true)
            }

            override fun onAvailable(network: Network) {
                if (hadUnavailableNetwork.compareAndSet(true, false)) {
                    coroutineScope.launch { reloadTrigger++ }
                }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val isValidated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (!isValidated) {
                    hadUnavailableNetwork.set(true)
                } else if (hadUnavailableNetwork.compareAndSet(true, false)) {
                    coroutineScope.launch { reloadTrigger++ }
                }
            }
        }
        val registered = runCatchingExceptions {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager?.registerNetworkCallback(request, networkCallback)
        }.isSuccess

        onDispose {
            if (registered) {
                runCatchingExceptions {
                    connectivityManager?.unregisterNetworkCallback(networkCallback)
                }
            }
        }
    }

    val onDecodeError: () -> Unit = remember(imageFile) {
        {
            runCatchingExceptions { imageFile.delete() }
            isSnapshotReady = false
            reloadTrigger++
        }
    }

    return remember(isSnapshotReady, imageFile, reloadVersion, onDecodeError) {
        TchapMapSnapshotState(
            readyFile = imageFile.takeIf { isSnapshotReady },
            reloadVersion = reloadVersion,
            onDecodeError = onDecodeError,
        )
    }
}

@Composable
internal fun TchapMapSnapshotErrorEffect(
    snapshotState: TchapMapSnapshotState,
    painterState: AsyncImagePainter.State,
) {
    LaunchedEffect(snapshotState.readyFile, painterState) {
        val readyFile = snapshotState.readyFile
        if (readyFile != null &&
            painterState is AsyncImagePainter.State.Error &&
            painterState.result.request.data == readyFile
        ) {
            snapshotState.onDecodeError()
        }
    }
}
