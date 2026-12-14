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

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.preferences.impl.R
import io.element.android.features.rageshake.api.preferences.RageshakePreferencesView
import io.element.android.libraries.designsystem.components.preferences.PreferenceCategory
import io.element.android.libraries.designsystem.components.preferences.PreferencePage
import io.element.android.libraries.designsystem.components.preferences.PreferenceSwitch
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.strings.CommonStrings
import kotlin.time.Duration

@Composable
fun RageshakeSettingsView(
    state: RageshakeSettingsState,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PreferencePage(
        modifier = modifier,
        onBackClick = onBackClick,
        title = stringResource(id = CommonStrings.tchap_common_rageshake)
    ) {
        RageshakePreferencesView(
            state = state.rageshakePreferencesState,
        )
        PreferenceCategory(
            title = stringResource(id = R.string.tchap_screen_screenshots_section_title),
        ) {
            PreferenceSwitch(
                title = stringResource(id = R.string.tchap_screen_screenshots_allow_title),
                subtitle = state.temporaryScreenshotUnlockRemaining?.let { remaining ->
                    stringResource(
                        id = R.string.tchap_screen_screenshots_allow_remaining,
                        formatRemainingDuration(remaining),
                    )
                },
                isChecked = state.isTemporaryScreenshotUnlockEnabled,
                onCheckedChange = { enabled ->
                    state.eventSink(RageshakeSettingsEvent.SetAllowScreenshots(enabled))
                },
            )
            Text(
                text = stringResource(id = R.string.tchap_screen_screenshots_allow_description),
                style = ElementTheme.typography.fontBodySmRegular,
                color = ElementTheme.colors.textSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

private fun formatRemainingDuration(duration: Duration): String {
    val totalSeconds = ((duration.inWholeMilliseconds + 999L) / 1_000L).coerceAtLeast(1L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return if (minutes > 0) {
        "$minutes min ${seconds.toString().padStart(2, '0')} s"
    } else {
        "$seconds s"
    }
}

@PreviewsDayNight
@Composable
internal fun RageshakeSettingsViewPreview(
    @PreviewParameter(RageshakeSettingsStatePreviewParam::class) state: RageshakeSettingsState
) = ElementPreview {
    RageshakeSettingsView(
        state = state,
        onBackClick = {},
    )
}
