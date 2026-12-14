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

package fr.gouv.tchap.android.features.preferences.impl.rageshake

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.zacsweers.metro.Inject
import io.element.android.features.lockscreen.api.LockScreenService
import io.element.android.features.rageshake.api.preferences.RageshakePreferencesState
import io.element.android.libraries.architecture.Presenter

@Inject
class RageshakeSettingsPresenter(
    private val rageshakePreferencesPresenter: Presenter<RageshakePreferencesState>,
    private val lockScreenService: LockScreenService,
) : Presenter<RageshakeSettingsState> {
    @Composable
    override fun present(): RageshakeSettingsState {
        val rageshakePreferencesState = rageshakePreferencesPresenter.present()
        val temporaryScreenshotUnlockRemaining by lockScreenService
            .temporaryScreenshotUnlockRemaining
            .collectAsState()

        fun handleEvent(event: RageshakeSettingsEvent) {
            when (event) {
                is RageshakeSettingsEvent.SetAllowScreenshots -> {
                    lockScreenService.setTemporaryScreenshotUnlock(event.enabled)
                }
            }
        }
        return RageshakeSettingsState(
            rageshakePreferencesState = rageshakePreferencesState,
            temporaryScreenshotUnlockRemaining = temporaryScreenshotUnlockRemaining,
            eventSink = ::handleEvent,
        )
    }
}
