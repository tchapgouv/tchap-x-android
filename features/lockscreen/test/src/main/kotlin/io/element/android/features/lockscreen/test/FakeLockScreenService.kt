/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.test

import io.element.android.features.lockscreen.api.LockScreenLockState
import io.element.android.features.lockscreen.api.LockScreenService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

class FakeLockScreenService : LockScreenService {
    private val isPinSetup = MutableStateFlow(false)
    private val _lockState: MutableStateFlow<LockScreenLockState> = MutableStateFlow(LockScreenLockState.Locked)
    override val lockState: StateFlow<LockScreenLockState> = _lockState

    // :tchap: Allow temporary screenshots
    override var isDebug: Boolean = true

    private val _temporaryScreenshotUnlockRemaining = MutableStateFlow<Duration?>(null)
    override val temporaryScreenshotUnlockRemaining: StateFlow<Duration?> = _temporaryScreenshotUnlockRemaining

    override fun setTemporaryScreenshotUnlock(enabled: Boolean) {
        _temporaryScreenshotUnlockRemaining.value = if (enabled) 3.minutes else null
    }

    fun setTemporaryScreenshotUnlockRemaining(remaining: Duration?) {
        _temporaryScreenshotUnlockRemaining.value = remaining
    }
    // :tchap: end

    override fun isSetupRequired(): Flow<Boolean> {
        return isPinSetup.map { !it }
    }

    fun setIsPinSetup(isPinSetup: Boolean) {
        this.isPinSetup.value = isPinSetup
    }

    override fun isPinSetup(): Flow<Boolean> {
        return isPinSetup
    }

    fun setLockState(lockState: LockScreenLockState) {
        _lockState.value = lockState
    }
}
