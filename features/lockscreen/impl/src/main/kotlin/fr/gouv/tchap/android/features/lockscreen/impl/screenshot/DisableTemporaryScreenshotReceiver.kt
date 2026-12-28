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

package fr.gouv.tchap.android.features.lockscreen.impl.screenshot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.zacsweers.metro.Inject
import io.element.android.features.lockscreen.api.LockScreenService
import io.element.android.libraries.architecture.bindings

class DisableTemporaryScreenshotReceiver : BroadcastReceiver() {
    @Inject
    lateinit var lockScreenService: LockScreenService

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_DISABLE_TEMPORARY_SCREENSHOTS) return
        context.bindings<TemporaryScreenshotBindings>().inject(this)
        lockScreenService.setTemporaryScreenshotUnlock(false)
    }

    companion object {
        const val ACTION_DISABLE_TEMPORARY_SCREENSHOTS =
            "fr.gouv.tchap.android.features.lockscreen.ACTION_DISABLE_TEMPORARY_SCREENSHOTS"
    }
}
