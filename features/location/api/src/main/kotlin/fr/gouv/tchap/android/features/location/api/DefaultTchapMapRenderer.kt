/*
 * MIT License
 *
 * Copyright (c) 2025. DINUM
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

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import io.element.android.features.enterprise.api.remoteconfig.MapTilerConfig
import io.element.android.features.location.api.buildTimeMapTilerConfig
import io.element.android.features.location.api.internal.MapTilerTileServerStyleUriBuilder
import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.map.DefaultMapRuntime
import org.maplibre.compose.map.MapSnapshotter
import org.maplibre.compose.style.BaseStyle
import org.maplibre.spatialk.geojson.Position
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class DefaultTchapMapRenderer(
    private val darkMode: Boolean,
    private val context: Context,
    private val mapTilerConfig: MapTilerConfig? = buildTimeMapTilerConfig(),
) : TchapMapRenderer {
    companion object {
        private const val MAP_SNAPSHOT_SUBDIR = "tchap/map-snapshot-cache"
        private const val MAP_SNAPSHOT_MAX_AGE_DAYS = 30L
        private const val SNAPSHOT_CAPTURE_TIMEOUT_MS = 15_000L
        private const val SNAPSHOT_CLOSE_TIMEOUT_MS = 5_000L
        private const val TEMP_FILE_SUFFIX = ".tmp"

        @Volatile
        private var hasCleanedSnapshots = false

        // Limit the number of concurrent snapshots to avoid overloading Vulkan/GPU resources,
        // especially on emulators or low-end devices.
        private val snapshotSemaphore = Semaphore(2)

        // Dedicated background scope so snapshot generation survives UI recompositions,
        // timeline scrolling, or navigating to ShowLocationView.
        private val snapshotScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        private val inFlightSnapshots = ConcurrentHashMap<String, Deferred<Boolean>>()

        private fun File.isValidSnapshot(): Boolean = exists() && isFile && length() > 0L

        private fun cleanOldSnapshots(context: Context) {
            if (hasCleanedSnapshots) return
            hasCleanedSnapshots = true
            val appContext = context.applicationContext
            thread(name = "TchapMapSnapshotCacheCleaner") {
                runCatchingExceptions {
                    val snapshotDir = File(appContext.cacheDir, MAP_SNAPSHOT_SUBDIR)
                    if (!snapshotDir.exists() || !snapshotDir.isDirectory) return@runCatchingExceptions

                    val now = System.currentTimeMillis()
                    val retentionMillis = TimeUnit.DAYS.toMillis(MAP_SNAPSHOT_MAX_AGE_DAYS)

                    snapshotDir.listFiles()?.forEach { file ->
                        val isExpired = now - file.lastModified() > retentionMillis
                        val isIncomplete = file.name.endsWith(TEMP_FILE_SUFFIX) || file.length() == 0L
                        if (isExpired || isIncomplete) {
                            file.delete()
                        }
                    }
                }
            }
        }
    }

    init {
        cleanOldSnapshots(context)
    }

    private fun hashString(input: String): String {
        return MessageDigest
            .getInstance("SHA-256")
            .digest(input.toByteArray())
            .fold("") { str, byte -> str + "%02x".format(Locale.ROOT, byte) }
    }

    private fun getStaticMapFilenameFromLocation(locationUiData: LocationUiData): String {
        val mapModeText = if (darkMode) "dark" else "light"

        return hashString("$locationUiData$mapModeText")
    }

    override fun getStaticMapFileFromLocation(locationUiData: LocationUiData): File {
        val snapshotDir = File(context.applicationContext.cacheDir, MAP_SNAPSHOT_SUBDIR)

        if (!snapshotDir.exists()) snapshotDir.mkdirs()

        return File(snapshotDir, getStaticMapFilenameFromLocation(locationUiData))
    }

    override suspend fun generateMapSnapshot(
        locationUiData: LocationUiData,
    ): Boolean {
        if (locationUiData.widthPx <= 0 || locationUiData.heightPx <= 0) {
            return false
        }
        val mapSnapshotFile = getStaticMapFileFromLocation(locationUiData)
        if (mapSnapshotFile.isValidSnapshot()) {
            return true
        }
        val config = mapTilerConfig
            ?: buildTimeMapTilerConfig()
            ?: return false
        val styleUri = MapTilerTileServerStyleUriBuilder().build(config, darkMode)
        val mapSnapshotFilename = getStaticMapFilenameFromLocation(locationUiData)

        val deferred = synchronized(inFlightSnapshots) {
            inFlightSnapshots[mapSnapshotFilename]?.takeIf { existingDeferred -> existingDeferred.isActive }
                ?: snapshotScope.async {
                    try {
                        renderAndSaveSnapshot(
                            locationUiData = locationUiData,
                            styleUri = styleUri,
                            targetFile = mapSnapshotFile,
                        )
                    } finally {
                        synchronized(inFlightSnapshots) {
                            inFlightSnapshots.remove(mapSnapshotFilename)
                        }
                    }
                }.also { newDeferred ->
                    inFlightSnapshots[mapSnapshotFilename] = newDeferred
                }
        }

        return deferred.await()
    }

    private suspend fun renderAndSaveSnapshot(
        locationUiData: LocationUiData,
        styleUri: String,
        targetFile: File,
    ): Boolean = snapshotSemaphore.withPermit {
        if (targetFile.isValidSnapshot()) {
            return@withPermit true
        }
        val tempFile = File(targetFile.parentFile, "${targetFile.name}$TEMP_FILE_SUFFIX")
        var mapSnapshotter: MapSnapshotter? = null
        try {
            runCatchingExceptions {
                val imageBitmap = withTimeoutOrNull(SNAPSHOT_CAPTURE_TIMEOUT_MS) {
                    TchapMapRuntime.ensureConfigured()
                    val snapshotter = DefaultMapRuntime.instance.createSnapshotter(
                        baseStyle = BaseStyle.Uri(styleUri),
                        content = {},
                    )
                    mapSnapshotter = snapshotter
                    snapshotter.capture(size = locationUiData.mapSize) {
                        cameraPosition = CameraPosition(
                            center = Position(locationUiData.location.lon, locationUiData.location.lat),
                            zoom = locationUiData.mapZoom,
                        )
                        density = locationUiData.density
                    }
                } ?: error("Timed out after ${SNAPSHOT_CAPTURE_TIMEOUT_MS}ms waiting for map snapshot")

                withContext(Dispatchers.IO) {
                    val bitmap = imageBitmap.asAndroidBitmap()
                    tempFile.outputStream().use { outputStream ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)) {
                            "Failed to compress map snapshot bitmap"
                        }
                        outputStream.flush()
                    }
                    check(tempFile.isValidSnapshot()) {
                        "Generated map snapshot file is empty"
                    }
                    if (!tempFile.renameTo(targetFile)) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }
                }
                true
            }.onFailure { throwable ->
                Timber.e(throwable, "Error during map snapshot generation")
            }.getOrDefault(false)
        } finally {
            withContext(NonCancellable) {
                if (tempFile.exists()) {
                    runCatchingExceptions { tempFile.delete() }
                }
                mapSnapshotter?.let { snapshotter ->
                    runCatchingExceptions {
                        snapshotter.close()
                        withTimeoutOrNull(SNAPSHOT_CLOSE_TIMEOUT_MS) {
                            snapshotter.awaitClosed()
                        }
                    }
                }
            }
        }
    }
}
