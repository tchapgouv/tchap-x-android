/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.roomdetails.impl.members

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.roommembermoderation.api.RoomMemberModerationEvent.ShowActionsForUser
import io.element.android.features.roommembermoderation.api.RoomMemberModerationState
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.architecture.map
import io.element.android.libraries.architecture.runUpdatingState
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.encryption.EncryptionService
import io.element.android.libraries.matrix.api.encryption.identity.IdentityState
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.RoomMember
import io.element.android.libraries.matrix.api.room.RoomMembersState
import io.element.android.libraries.matrix.api.room.RoomMembershipState
import io.element.android.libraries.matrix.api.room.ThirdPartyInvite
import io.element.android.libraries.matrix.api.room.powerlevels.canRevokeThirdPartyInvite
import io.element.android.libraries.matrix.api.room.powerlevels.permissionsAsState
import io.element.android.libraries.matrix.api.room.roomMembers
import io.element.android.libraries.matrix.api.room.toMatrixUser
import io.element.android.libraries.matrix.ui.room.PowerLevelRoomMemberComparator
import io.element.android.libraries.matrix.ui.room.roomMemberIdentityStateChange
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Inject
class RoomMemberListPresenter(
    private val room: JoinedRoom,
    private val coroutineDispatchers: CoroutineDispatchers,
    private val roomMembersModerationPresenter: Presenter<RoomMemberModerationState>,
    private val encryptionService: EncryptionService,
) : Presenter<RoomMemberListState> {
    private val powerLevelRoomMemberComparator = PowerLevelRoomMemberComparator()

    @Composable
    override fun present(): RoomMemberListState {
        // :tchap: Third party invites
        val coroutineScope = rememberCoroutineScope()
        // :tchap: end
        val searchQuery = rememberTextFieldState()
        val membersState by room.membersStateFlow.collectAsState()
        // :tchap: Third party invites
        val thirdPartyInvites by room.thirdPartyInvitesFlow.collectAsState(initial = emptyList())
        // :tchap: end
        val roomInfo by room.roomInfoFlow.collectAsState()
        val canInvite by room.permissionsAsState(false) { perms -> perms.canOwnUserInvite() }
        // :tchap: Third party invites
        val canRevokeThirdPartyInvite by room.permissionsAsState(false) { perms -> perms.canRevokeThirdPartyInvite() }
        // :tchap: end
        val roomModerationState = roomMembersModerationPresenter.present()

        val roomMemberIdentityStates by produceState(persistentMapOf()) {
            room.roomMemberIdentityStateChange(waitForEncryption = true)
                .onEach { identities ->
                    value = identities.associateBy({ it.identityRoomMember.userId }, { it.identityState }).toImmutableMap()
                }
                .launchIn(this)
        }

        var selectedSection by remember { mutableStateOf(SelectedSection.MEMBERS) }
        var roomMembers: AsyncData<RoomMembers> by remember { mutableStateOf(AsyncData.Loading()) }
        var filteredRoomMembers: AsyncData<RoomMembers> by remember { mutableStateOf(AsyncData.Loading()) }
        // :tchap: Third party invites
        var selectedThirdPartyInvite by remember { mutableStateOf<ThirdPartyInvite?>(null) }
        var showThirdPartyInviteActionsSheet by remember { mutableStateOf(false) }
        val revokeThirdPartyInviteAction = remember { mutableStateOf<AsyncAction<Unit>>(AsyncAction.Uninitialized) }
        // :tchap: end
        val activeCallParticipants = roomInfo.activeRoomCallParticipants

        val comparator = remember(activeCallParticipants) {
            roomMemberListComparator(activeCallParticipants)
        }

        // Update the room members when the screen is loaded
        LaunchedEffect(Unit) {
            room.updateMembers()
        }

        // :tchap: Third party invites
        // LaunchedEffect(membersState, roomMemberIdentityStates, activeCallParticipants) {
        LaunchedEffect(membersState, thirdPartyInvites, roomMemberIdentityStates, activeCallParticipants) {
            // :tchap: end
            if (membersState is RoomMembersState.Unknown) {
                return@LaunchedEffect
            }
            val finalMembersState = membersState
            if (finalMembersState is RoomMembersState.Error && finalMembersState.roomMembers().orEmpty().isEmpty()) {
                // Cannot fetch members and no cached members, display the error
                roomMembers = AsyncData.Failure(finalMembersState.failure)
                return@LaunchedEffect
            }
            withContext(coroutineDispatchers.io) {
                val members = membersState.roomMembers().orEmpty().groupBy { it.membership }
                if (members.getOrDefault(RoomMembershipState.JOIN, emptyList()).size < roomInfo.joinedMembersCount / 2) {
                    // Don't display initial room member list if we have less than half of the joined members:
                    // This result will come from the timeline loading membership events, and it'll be wrong.
                    return@withContext
                }
                val result = RoomMembers(
                    invited = members.getOrDefault(RoomMembershipState.INVITE, emptyList())
                        .map { it.withIdentityState(roomMemberIdentityStates, activeCallParticipants) }
                        .toImmutableList(),
                    // :tchap: Third party invites
                    thirdPartyInvites = thirdPartyInvites.toImmutableList(),
                    // :tchap: end
                    joined = members.getOrDefault(RoomMembershipState.JOIN, emptyList())
                        .sortedWith(comparator)
                        // .sortedWith(powerLevelRoomMemberComparator)
                        .map { it.withIdentityState(roomMemberIdentityStates, activeCallParticipants) }
                        .toImmutableList(),
                    banned = members.getOrDefault(RoomMembershipState.BAN, emptyList())
                        .sortedBy { it.userId.value }
                        .map { it.withIdentityState(roomMemberIdentityStates, activeCallParticipants) }
                        .toImmutableList(),
                )
                roomMembers = if (membersState is RoomMembersState.Pending) {
                    AsyncData.Loading(result)
                } else {
                    AsyncData.Success(result)
                }
            }
        }

        LaunchedEffect(searchQuery.text, roomMembers) {
            filteredRoomMembers = roomMembers.map { members ->
                withContext(coroutineDispatchers.io) {
                    members.filter(searchQuery.text.toString())
                }
            }
        }

        fun handleEvent(event: RoomMemberListEvent) {
            when (event) {
                is RoomMemberListEvent.RoomMemberSelected ->
                    roomModerationState.eventSink(ShowActionsForUser(event.roomMember.toMatrixUser()))
                is RoomMemberListEvent.ChangeSelectedSection -> selectedSection = event.section
                // :tchap: Third party invites
                is RoomMemberListEvent.ThirdPartyInviteSelected -> {
                    if (canRevokeThirdPartyInvite) {
                        selectedThirdPartyInvite = event.invite
                        showThirdPartyInviteActionsSheet = true
                        revokeThirdPartyInviteAction.value = AsyncAction.Uninitialized
                    }
                }
                RoomMemberListEvent.RequestRevokeThirdPartyInvite -> {
                    showThirdPartyInviteActionsSheet = false
                    revokeThirdPartyInviteAction.value = AsyncAction.ConfirmingNoParams
                }
                RoomMemberListEvent.ConfirmRevokeThirdPartyInvite -> {
                    selectedThirdPartyInvite?.let { invite ->
                        coroutineScope.revokeThirdPartyInvite(
                            invite = invite,
                            action = revokeThirdPartyInviteAction,
                            onSuccess = { selectedThirdPartyInvite = null },
                        )
                    }
                }
                RoomMemberListEvent.DismissThirdPartyInviteActions -> {
                    showThirdPartyInviteActionsSheet = false
                    selectedThirdPartyInvite = null
                    revokeThirdPartyInviteAction.value = AsyncAction.Uninitialized
                }
                // :tchap: end
            }
        }

        val state = RoomMemberListState(
            roomMembers = roomMembers,
            filteredRoomMembers = filteredRoomMembers,
            searchQuery = searchQuery,
            canInvite = canInvite,
            moderationState = roomModerationState,
            selectedSection = selectedSection,
            // :tchap: Third party invites
            canRevokeThirdPartyInvite = canRevokeThirdPartyInvite,
            selectedThirdPartyInvite = selectedThirdPartyInvite,
            showThirdPartyInviteActionsSheet = showThirdPartyInviteActionsSheet,
            revokeThirdPartyInviteAction = revokeThirdPartyInviteAction.value,
            // :tchap: end
            eventSink = ::handleEvent,
        )
        if (!state.showBannedSection && selectedSection == SelectedSection.BANNED) {
            SideEffect {
                selectedSection = SelectedSection.MEMBERS
            }
        }
        return state
    }

    // :tchap: Third party invites
    private fun CoroutineScope.revokeThirdPartyInvite(
        invite: ThirdPartyInvite,
        action: MutableState<AsyncAction<Unit>>,
        onSuccess: () -> Unit,
    ) = launch(coroutineDispatchers.io) {
        action.runUpdatingState {
            room.revokeThirdPartyInvite(invite.token).onSuccess {
                onSuccess()
            }
        }
    }
    // :tchap: end

    private suspend fun RoomMember.withIdentityState(
        identityStates: ImmutableMap<UserId, IdentityState>,
        activeCallParticipants: ImmutableList<UserId>
    ): RoomMemberWithIdentityState {
        return if (room.info().isEncrypted != true) {
            RoomMemberWithIdentityState(this, null, userId in activeCallParticipants)
        } else {
            val identityState = identityStates[userId] ?: encryptionService.getUserIdentity(userId, fallbackToServer = false).getOrNull()
            RoomMemberWithIdentityState(this, identityState, userId in activeCallParticipants)
        }
    }

    private fun roomMemberListComparator(
        activeCallParticipants: List<UserId>,
    ): Comparator<RoomMember> =
        Comparator { a, b ->
            val aInCall = a.userId in activeCallParticipants
            val bInCall = b.userId in activeCallParticipants

            when {
                aInCall && !bInCall -> -1
                !aInCall && bInCall -> 1
                else -> powerLevelRoomMemberComparator.compare(a, b)
            }
        }
}
