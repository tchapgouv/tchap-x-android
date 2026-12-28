/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import fr.gouv.tchap.android.features.lockscreen.impl.screenshot.TemporaryScreenshotNotificationManager
import io.element.android.features.lockscreen.impl.biometric.BiometricAuthenticatorManager
import io.element.android.features.lockscreen.impl.biometric.FakeBiometricAuthenticatorManager
import io.element.android.features.lockscreen.impl.fixtures.aLockScreenConfig
import io.element.android.features.lockscreen.impl.pin.PinCodeManager
import io.element.android.features.lockscreen.impl.pin.SECRET_KEY_ALIAS
import io.element.android.features.lockscreen.impl.pin.createDefaultPinCodeManager
import io.element.android.features.lockscreen.impl.pin.storage.InMemoryLockScreenStore
import io.element.android.features.lockscreen.impl.storage.LockScreenStore
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.cryptography.api.SecretKeyRepository
import io.element.android.libraries.cryptography.test.SimpleSecretKeyRepository
import io.element.android.libraries.matrix.test.core.aBuildMeta
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import io.element.android.libraries.preferences.test.InMemoryAppPreferencesStore
import io.element.android.libraries.sessionstorage.api.observer.SessionObserver
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.services.appnavstate.api.AppForegroundStateService
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import io.element.android.services.toolbox.api.systemclock.SystemClock
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class DefaultLockScreenServiceTest {
    @Test
    fun `when the pin is not mandatory and no pin is configured isSetupRequired emits false`() = runTest {
        val sut = createDefaultLockScreenService(
            lockScreenConfig = aLockScreenConfig(isPinMandatory = false)
        )
        sut.isSetupRequired().test {
            assertThat(awaitItem()).isFalse()
        }
    }

    @Test
    fun `when the pin is mandatory, isSetupRequired emits true`() = runTest {
        val secretKeyRepository = SimpleSecretKeyRepository()
        val sut = createDefaultLockScreenService(
            lockScreenConfig = aLockScreenConfig(isPinMandatory = true),
            secretKeyRepository = secretKeyRepository,
        )
        sut.isSetupRequired().test {
            assertThat(awaitItem()).isTrue()
            // When the user configures the pin code, the setup is not required anymore
            secretKeyRepository.getOrCreateKey(SECRET_KEY_ALIAS, true)
            assertThat(awaitItem()).isFalse()
            // Users deletes the pin code
            secretKeyRepository.deleteKey("elementx.SECRET_KEY_ALIAS_PIN_CODE")
            assertThat(awaitItem()).isTrue()
        }
    }

    @Test
    fun `when the last session is deleted, the pin code is removed`() = runTest {
        val sessionObserver = FakeSessionObserver()
        val secretKeyRepository = SimpleSecretKeyRepository()
        val sut = createDefaultLockScreenService(
            lockScreenConfig = aLockScreenConfig(isPinMandatory = true),
            secretKeyRepository = secretKeyRepository,
            sessionObserver = sessionObserver,
        )
        sut.isPinSetup().test {
            assertThat(awaitItem()).isFalse()
            // When the user configure the pin code, the setup is not required anymore
            secretKeyRepository.getOrCreateKey(SECRET_KEY_ALIAS, true)
            assertThat(awaitItem()).isTrue()
            sessionObserver.onSessionDeleted("userId", wasLastSession = false)
            expectNoEvents()
            sessionObserver.onSessionDeleted("userId", wasLastSession = true)
            assertThat(awaitItem()).isFalse()
        }
    }

    // :tchap: Allow temporary screenshots
    @Test
    fun `temporary screenshot unlock enables for 3 minutes and expires automatically`() = runTest {
        val clock = FakeSystemClock(epochMillisResult = 10_000L)
        val appPreferencesStore = InMemoryAppPreferencesStore()
        val notificationManager = FakeTemporaryScreenshotNotificationManager()
        val sut = createDefaultLockScreenService(
            appPreferencesStore = appPreferencesStore,
            systemClock = clock,
            temporaryScreenshotNotificationManager = notificationManager,
        )

        assertThat(sut.temporaryScreenshotUnlockRemaining.value).isNull()
        assertThat(notificationManager.isShown).isFalse()

        sut.setTemporaryScreenshotUnlock(true)
        runCurrent()
        assertThat(sut.temporaryScreenshotUnlockRemaining.value).isEqualTo(3.minutes)
        assertThat(notificationManager.isShown).isTrue()

        // Advance wall clock and virtual time by 3 minutes
        clock.epochMillisResult += 3.minutes.inWholeMilliseconds
        advanceTimeBy(3.minutes.inWholeMilliseconds)
        runCurrent()
        assertThat(sut.temporaryScreenshotUnlockRemaining.value).isNull()
        assertThat(notificationManager.isShown).isFalse()
    }

    @Test
    fun `temporary screenshot unlock can be disabled manually before expiration`() = runTest {
        val clock = FakeSystemClock(epochMillisResult = 10_000L)
        val appPreferencesStore = InMemoryAppPreferencesStore()
        val notificationManager = FakeTemporaryScreenshotNotificationManager()
        val sut = createDefaultLockScreenService(
            appPreferencesStore = appPreferencesStore,
            systemClock = clock,
            temporaryScreenshotNotificationManager = notificationManager,
        )

        sut.setTemporaryScreenshotUnlock(true)
        runCurrent()
        assertThat(sut.temporaryScreenshotUnlockRemaining.value).isEqualTo(3.minutes)
        assertThat(notificationManager.isShown).isTrue()

        sut.setTemporaryScreenshotUnlock(false)
        runCurrent()
        assertThat(sut.temporaryScreenshotUnlockRemaining.value).isNull()
        assertThat(notificationManager.isShown).isFalse()
    }

    @Test
    fun `temporary screenshot unlock resumes remaining time after app restart`() = runTest {
        val clock = FakeSystemClock(epochMillisResult = 100_000L)
        val appPreferencesStore = InMemoryAppPreferencesStore(
            allowScreenshotsUntil = 100_000L + 90.seconds.inWholeMilliseconds,
        )
        val notificationManager = FakeTemporaryScreenshotNotificationManager()
        val sut = createDefaultLockScreenService(
            appPreferencesStore = appPreferencesStore,
            systemClock = clock,
            temporaryScreenshotNotificationManager = notificationManager,
        )
        runCurrent()
        assertThat(sut.temporaryScreenshotUnlockRemaining.value).isEqualTo(90.seconds)
        assertThat(notificationManager.isShown).isTrue()
    }

    @Test
    fun `temporary screenshot unlock expires immediately if persisted timestamp is in the past`() = runTest {
        val clock = FakeSystemClock(epochMillisResult = 500_000L)
        val appPreferencesStore = InMemoryAppPreferencesStore(
            allowScreenshotsUntil = 400_000L,
        )
        val notificationManager = FakeTemporaryScreenshotNotificationManager()
        val sut = createDefaultLockScreenService(
            appPreferencesStore = appPreferencesStore,
            systemClock = clock,
            temporaryScreenshotNotificationManager = notificationManager,
        )
        runCurrent()
        assertThat(sut.temporaryScreenshotUnlockRemaining.value).isNull()
        assertThat(notificationManager.isShown).isFalse()
    }
    // :tchap: end
}

private fun TestScope.createDefaultLockScreenService(
    lockScreenConfig: LockScreenConfig = aLockScreenConfig(),
    lockScreenStore: LockScreenStore = InMemoryLockScreenStore(),
    secretKeyRepository: SecretKeyRepository = SimpleSecretKeyRepository(),
    pinCodeManager: PinCodeManager = createDefaultPinCodeManager(
        lockScreenStore = lockScreenStore,
        secretKeyRepository = secretKeyRepository,
    ),
    sessionObserver: SessionObserver = FakeSessionObserver(),
    appForegroundStateService: AppForegroundStateService = FakeAppForegroundStateService(),
    biometricAuthenticatorManager: BiometricAuthenticatorManager = FakeBiometricAuthenticatorManager(),
    buildMeta: BuildMeta = aBuildMeta(),
    // :tchap: Allow temporary screenshots
    appPreferencesStore: AppPreferencesStore = InMemoryAppPreferencesStore(),
    systemClock: SystemClock = FakeSystemClock(),
    temporaryScreenshotNotificationManager: TemporaryScreenshotNotificationManager = FakeTemporaryScreenshotNotificationManager(),
    // :tchap: end
) = DefaultLockScreenService(
    lockScreenConfig = lockScreenConfig,
    lockScreenStore = lockScreenStore,
    pinCodeManager = pinCodeManager,
    coroutineScope = backgroundScope,
    sessionObserver = sessionObserver,
    appForegroundStateService = appForegroundStateService,
    biometricAuthenticatorManager = biometricAuthenticatorManager,
    buildMeta = buildMeta,
    // :tchap: Allow temporary screenshots
    appPreferencesStore = appPreferencesStore,
    systemClock = systemClock,
    temporaryScreenshotNotificationManager = temporaryScreenshotNotificationManager,
    // :tchap: end
)

// :tchap: Allow temporary screenshots
private class FakeTemporaryScreenshotNotificationManager : TemporaryScreenshotNotificationManager {
    var isShown: Boolean = false
        private set

    override fun show(untilEpochMillis: Long, remainingMillis: Long) {
        isShown = true
    }

    override fun cancel() {
        isShown = false
    }
}
// :tchap: end
