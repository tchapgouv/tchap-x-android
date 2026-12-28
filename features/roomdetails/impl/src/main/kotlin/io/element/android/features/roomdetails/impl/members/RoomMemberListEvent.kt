/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.roomdetails.impl.members

import io.element.android.libraries.matrix.api.room.RoomMember
import io.element.android.libraries.matrix.api.room.ThirdPartyInvite

sealed interface RoomMemberListEvent {
    data class ChangeSelectedSection(val section: SelectedSection) : RoomMemberListEvent
    data class RoomMemberSelected(val roomMember: RoomMember) : RoomMemberListEvent
    // :tchap: Third party invites
    data class ThirdPartyInviteSelected(val invite: ThirdPartyInvite) : RoomMemberListEvent
    data object RequestRevokeThirdPartyInvite : RoomMemberListEvent
    data object ConfirmRevokeThirdPartyInvite : RoomMemberListEvent
    data object DismissThirdPartyInviteActions : RoomMemberListEvent
    // :tchap: end
}
