/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.api

import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlin.time.Duration

/**
 * Exposes the app lock state: whether a PIN or biometric lock is set up, whether it is mandatory, and whether the app is locked right now.
 */
interface LockScreenService {
    /**
     * The current lock state of the app.
     */
    val lockState: StateFlow<LockScreenLockState>

    /**
     * Check if setting up the lock screen is required.
     * @return true if the lock screen is mandatory and not setup yet, false otherwise.
     */
    fun isSetupRequired(): Flow<Boolean>

    /**
     * Check if pin is setup.
     * @return true if the pin is setup, false otherwise.
     */
    fun isPinSetup(): Flow<Boolean>

    // :tchap: Allow temporary screenshots

    /**
     * Check isDebug to allow screenshots.
     */
    val isDebug: Boolean

    /**
     * Remaining duration during which screenshots are temporarily allowed by the user,
     * or `null` when temporary screenshots are not active.
     */
    val temporaryScreenshotUnlockRemaining: StateFlow<Duration?>

    /**
     * Enables or disables temporary screenshot allowance (3 minutes).
     */
    fun setTemporaryScreenshotUnlock(enabled: Boolean)
    // :tchap: end
}

/**
 * Makes sure the secure flag is set on the activity if the pin is setup.
 * @param activity the activity to set the flag on.
 */
fun LockScreenService.handleSecureFlag(activity: ComponentActivity) {
    // :tchap: Allow temporary screenshots - Apply FLAG_SECURE on all Android versions and support temporary unlock
//    isPinSetup()
//        .onEach { isPinSetup ->
//            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
//                activity.setRecentsScreenshotEnabled(!isPinSetup)
//            } else {
//                if (isPinSetup) {
//                    activity.window.setFlags(
//                        WindowManager.LayoutParams.FLAG_SECURE,
//                        WindowManager.LayoutParams.FLAG_SECURE
//                    )
//                } else {
//                    activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
//                }
//            }
//        }
//        .launchIn(activity.lifecycleScope)
    combine(
        isPinSetup(),
        temporaryScreenshotUnlockRemaining.map { it != null }.distinctUntilChanged(),
    ) { isPinSetup, isTemporarilyAllowed ->
        // Enable screenshots in debug (when no PIN is set) or while temporary unlock is active
        (isDebug && !isPinSetup) || isTemporarilyAllowed
    }
        .distinctUntilChanged()
        .onEach { enableScreenshots ->
            if (!enableScreenshots) {
                activity.window.setFlags(
                    WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE
                )
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setRecentsScreenshotEnabled(enableScreenshots)
            }
        }
        .launchIn(activity.lifecycleScope)
    // :tchap: end
}
