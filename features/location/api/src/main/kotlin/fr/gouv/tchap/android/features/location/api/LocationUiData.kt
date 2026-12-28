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

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import io.element.android.features.location.api.Location

/**
 * Data used to generate and cache static map snapshots on device.
 */
data class LocationUiData(
    // TCHAP Generate and load map on device
    val location: Location,
    val mapZoom: Double,
    val mapSize: DpSize,
    val density: Density,
) {
    val widthPx: Int = with(density) { mapSize.width.roundToPx() }
    val heightPx: Int = with(density) { mapSize.height.roundToPx() }

    override fun toString(): String {
        return StringBuilder()
            .append(location.lat)
            .append(",")
            .append(location.lon)
            .append(",")
            .append(mapZoom)
            .append(",")
            .append(widthPx)
            .append("x")
            .append(heightPx)
            .toString()
    }
}
