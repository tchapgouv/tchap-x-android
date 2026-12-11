/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.room

import androidx.compose.runtime.Immutable
import io.element.android.libraries.matrix.api.core.UserId

/**
 * A pending third-party (3PID / email) invitation in a room (`m.room.third_party_invite`).
 */
@Immutable
data class ThirdPartyInvite(
    val token: String,
    val displayName: String,
    val sender: UserId,
)
