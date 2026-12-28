/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.roomdetails.impl.members

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.google.common.truth.Truth.assertThat
import io.element.android.features.roommembermoderation.api.RoomMemberModerationState
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.RoomMembersState
import io.element.android.libraries.matrix.api.room.RoomMembershipState
import io.element.android.libraries.matrix.api.room.StateEventType
import io.element.android.libraries.matrix.api.room.ThirdPartyInvite
import io.element.android.libraries.matrix.test.core.aBuildMeta
import io.element.android.libraries.matrix.test.encryption.FakeEncryptionService
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.libraries.matrix.test.room.powerlevels.FakeRoomPermissions
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.test
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

@ExperimentalCoroutinesApi
class RoomMemberListPresenterTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `initial state is loading`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.filteredRoomMembers.isLoading()).isTrue()
            assertThat(initialState.searchQuery.text.toString()).isEmpty()
            assertThat(initialState.selectedSection).isEqualTo(SelectedSection.MEMBERS)
        }
    }

    @Test
    fun `hide banned section when there is no banned users`() = runTest {
        val allRoomMembers = aRoomMemberList()
        val noBannedMembers = allRoomMembers
            .filterNot { it.membership == RoomMembershipState.BAN }
            .toImmutableList()
        val room = createFakeJoinedRoom()
            .apply {
                givenRoomMembersState(RoomMembersState.Ready(allRoomMembers))
            }
        val presenter = createPresenter(
            joinedRoom = room,
            roomMemberModerationState = aRoomMemberModerationState(canBan = true),
        )
        presenter.test {
            skipItems(1)
            val loadedState = awaitItem()
            assertThat(loadedState.showBannedSection).isTrue()
            loadedState.eventSink(RoomMemberListEvent.ChangeSelectedSection(SelectedSection.BANNED))
            val bannedSectionState = awaitItem()
            assertThat(bannedSectionState.selectedSection).isEqualTo(SelectedSection.BANNED)
            // Now update the room members to have no banned users
            room.givenRoomMembersState(RoomMembersState.Ready(noBannedMembers))
            skipItems(1)
            val noBannedMembersState = awaitItem()
            assertThat(noBannedMembersState.showBannedSection).isFalse()
            skipItems(1)
            val finalState = awaitItem()
            assertThat(finalState.selectedSection).isEqualTo(SelectedSection.MEMBERS)
        }
    }

    @Test
    fun `member loading is done automatically on start, but is async`() = runTest {
        val room = createFakeJoinedRoom()
        val presenter = createPresenter(joinedRoom = room)
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.filteredRoomMembers.isLoading()).isTrue()
            assertThat(initialState.searchQuery.text.toString()).isEmpty()
            room.givenRoomMembersState(RoomMembersState.Ready(aRoomMemberList()))
            // Skip items while the new members state is processed
            skipItems(2)
            val loadedState = awaitItem()
            val loadedRoomMembers = loadedState.filteredRoomMembers.dataOrNull()!!
            assertThat(loadedRoomMembers.joined).isNotEmpty()
            assertThat(loadedRoomMembers.banned).isNotEmpty()
            assertThat(loadedRoomMembers.invited).isNotEmpty()
            assertThat(loadedRoomMembers.isEmpty(SelectedSection.MEMBERS)).isFalse()
            assertThat(loadedRoomMembers.isEmpty(SelectedSection.BANNED)).isFalse()
        }
    }

    @Test
    fun `search for something which is not found`() = runTest {
        val room = createFakeJoinedRoom().apply {
            givenRoomMembersState(RoomMembersState.Ready(aRoomMemberList()))
        }
        val presenter = createPresenter(joinedRoom = room)
        presenter.test {
            skipItems(1)
            val loadedState = awaitItem()
            val loadedRoomMembers = loadedState.filteredRoomMembers.dataOrNull()!!
            assertThat(loadedRoomMembers.joined).isNotEmpty()
            assertThat(loadedRoomMembers.banned).isNotEmpty()
            assertThat(loadedRoomMembers.invited).isNotEmpty()
            assertThat(loadedRoomMembers.isEmpty(SelectedSection.MEMBERS)).isFalse()
            assertThat(loadedRoomMembers.isEmpty(SelectedSection.BANNED)).isFalse()
            loadedState.searchQuery.setTextAndPlaceCursorAtEnd("something")
            val searchQueryUpdatedState = awaitItem()
            assertThat(searchQueryUpdatedState.searchQuery.text).isEqualTo("something")
            val searchSearchResultDelivered = awaitItem()
            val emptyRoomMembers = searchSearchResultDelivered.filteredRoomMembers.dataOrNull()!!
            assertThat(emptyRoomMembers.joined).isEmpty()
            assertThat(emptyRoomMembers.banned).isEmpty()
            assertThat(emptyRoomMembers.invited).isEmpty()
            assertThat(emptyRoomMembers.isEmpty(SelectedSection.MEMBERS)).isTrue()
            assertThat(emptyRoomMembers.isEmpty(SelectedSection.BANNED)).isTrue()
        }
    }

    @Test
    fun `search for something which is found`() = runTest {
        val room = createFakeJoinedRoom().apply {
            givenRoomMembersState(RoomMembersState.Ready(aRoomMemberList()))
        }
        val presenter = createPresenter(joinedRoom = room)
        presenter.test {
            skipItems(1)
            val loadedState = awaitItem()
            val loadedRoomMembers = loadedState.filteredRoomMembers.dataOrNull()!!
            assertThat(loadedRoomMembers.joined).isNotEmpty()
            assertThat(loadedRoomMembers.banned).isNotEmpty()
            assertThat(loadedRoomMembers.invited).isNotEmpty()
            assertThat(loadedRoomMembers.isEmpty(SelectedSection.MEMBERS)).isFalse()
            assertThat(loadedRoomMembers.isEmpty(SelectedSection.BANNED)).isFalse()
            loadedState.searchQuery.setTextAndPlaceCursorAtEnd("alice")
            val searchQueryUpdatedState = awaitItem()
            assertThat(searchQueryUpdatedState.searchQuery.text).isEqualTo("alice")
            val searchSearchResultDelivered = awaitItem()
            val emptyRoomMembers = searchSearchResultDelivered.filteredRoomMembers.dataOrNull()!!
            assertThat(emptyRoomMembers.joined).isNotEmpty()
            assertThat(emptyRoomMembers.banned).isEmpty()
            assertThat(emptyRoomMembers.invited).isEmpty()
            assertThat(emptyRoomMembers.isEmpty(SelectedSection.MEMBERS)).isFalse()
            assertThat(emptyRoomMembers.isEmpty(SelectedSection.BANNED)).isTrue()
        }
    }

    @Test
    fun `present - asynchronously sets canInvite when user has correct power level`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            skipItems(1)
            val loadedState = awaitItem()
            assertThat(loadedState.canInvite).isTrue()
        }
    }

    @Test
    fun `present - asynchronously sets canInvite when user does not have correct power level`() = runTest {
        val presenter = createPresenter(
            joinedRoom = createFakeJoinedRoom(
                canInvite = false,
            )
        )
        presenter.test {
            val loadedState = awaitItem()
            assertThat(loadedState.canInvite).isFalse()
        }
    }

    @Test
    fun `present - RoomMemberSelected will open the moderation options`() = runTest {
        val presenter = createPresenter(
            roomMemberModerationState = aRoomMemberModerationState(canBan = true, canKick = true)
        )
        presenter.test {
            skipItems(1)
            awaitItem().eventSink(RoomMemberListEvent.RoomMemberSelected(anInvitedVictor()))
        }
    }

    @Test
    fun `call participants are shown first in joined members`() = runTest {
        val room = createFakeJoinedRoom().apply {
            givenRoomInfo(
                aRoomInfo(
                    joinedMembersCount = 5,
                    activeRoomCallParticipants = listOf(
                        aCarol().userId
                    ),
                )
            )
            givenRoomMembersState(RoomMembersState.Ready(aRoomMemberList()))
        }

        val presenter = createPresenter(joinedRoom = room)

        presenter.test {
            skipItems(1)

            val loadedState = awaitItem()
            val joined = loadedState.filteredRoomMembers.dataOrNull()!!.joined

            assertThat(joined.first().roomMember.userId)
                .isEqualTo(aCarol().userId)

            assertThat(joined.first().isInCall).isTrue()

            assertThat(joined.count { it.isInCall }).isEqualTo(1)
            assertThat(joined.drop(1).all { !it.isInCall }).isTrue()
        }
    }

    // :tchap: Third party invites
    @Test
    fun `third-party invites are loaded and searchable by email`() = runTest {
        val emailInvite = aThirdPartyInvite(token = "tok_1", displayName = "externe@example.org")
        val room = createFakeJoinedRoom().apply {
            givenRoomMembersState(RoomMembersState.Ready(aRoomMemberList()))
            givenThirdPartyInvites(listOf(emailInvite))
        }
        val presenter = createPresenter(joinedRoom = room)

        presenter.test {
            skipItems(1)
            val loadedState = awaitItem()
            val loadedMembers = loadedState.filteredRoomMembers.dataOrNull()!!
            assertThat(loadedMembers.thirdPartyInvites).containsExactly(emailInvite)

            loadedState.searchQuery.setTextAndPlaceCursorAtEnd("externe@")
            awaitItem()
            val searchResult = awaitItem().filteredRoomMembers.dataOrNull()!!
            assertThat(searchResult.thirdPartyInvites).containsExactly(emailInvite)
            assertThat(searchResult.invited).isEmpty()
            assertThat(searchResult.joined).isEmpty()
            assertThat(searchResult.isEmpty(SelectedSection.MEMBERS)).isFalse()
        }
    }

    @Test
    fun `admin can open bottom sheet and revoke third-party invite`() = runTest {
        val emailInvite = aThirdPartyInvite(token = "tok_revoke", displayName = "externe@example.org")
        var revokedToken: String? = null
        val room = createFakeJoinedRoom(
            canRevokeThirdPartyInvite = true,
            revokeThirdPartyInviteResult = { token ->
                revokedToken = token
                Result.success(Unit)
            },
        ).apply {
            givenRoomMembersState(RoomMembersState.Ready(aRoomMemberList()))
            givenThirdPartyInvites(listOf(emailInvite))
        }
        val presenter = createPresenter(joinedRoom = room)

        presenter.test {
            skipItems(1)
            val loadedState = awaitItem()
            assertThat(loadedState.canRevokeThirdPartyInvite).isTrue()

            loadedState.eventSink(RoomMemberListEvent.ThirdPartyInviteSelected(emailInvite))
            val sheetOpenState = awaitItem()
            assertThat(sheetOpenState.selectedThirdPartyInvite).isEqualTo(emailInvite)
            assertThat(sheetOpenState.showThirdPartyInviteActionsSheet).isTrue()

            sheetOpenState.eventSink(RoomMemberListEvent.RequestRevokeThirdPartyInvite)
            val confirmState = awaitItem()
            assertThat(confirmState.showThirdPartyInviteActionsSheet).isFalse()
            assertThat(confirmState.revokeThirdPartyInviteAction).isInstanceOf(AsyncAction.Confirming::class.java)

            confirmState.eventSink(RoomMemberListEvent.ConfirmRevokeThirdPartyInvite)
            skipItems(1) // Loading
            val successState = awaitItem()
            assertThat(revokedToken).isEqualTo("tok_revoke")
            assertThat(successState.revokeThirdPartyInviteAction).isInstanceOf(AsyncAction.Success::class.java)
            assertThat(successState.selectedThirdPartyInvite).isNull()
        }
    }

    @Test
    fun `regular member without permission cannot open revoke sheet for third-party invite`() = runTest {
        val emailInvite = aThirdPartyInvite(token = "tok_no_perm", displayName = "externe@example.org")
        val room = createFakeJoinedRoom(canRevokeThirdPartyInvite = false).apply {
            givenRoomMembersState(RoomMembersState.Ready(aRoomMemberList()))
            givenThirdPartyInvites(listOf(emailInvite))
        }
        val presenter = createPresenter(joinedRoom = room)

        presenter.test {
            skipItems(1)
            val loadedState = awaitItem()
            assertThat(loadedState.canRevokeThirdPartyInvite).isFalse()

            loadedState.eventSink(RoomMemberListEvent.ThirdPartyInviteSelected(emailInvite))
            expectNoEvents()
        }
    }
    // :tchap: end
}

private fun createFakeJoinedRoom(
    updateMembersResult: () -> Unit = { },
    canInvite: Boolean = true,
    // :tchap: Third party invites
    canRevokeThirdPartyInvite: Boolean = false,
    revokeThirdPartyInviteResult: (String) -> Result<Unit> = { Result.success(Unit) },
    // :tchap: end
): FakeJoinedRoom {
    return FakeJoinedRoom(
        baseRoom = FakeBaseRoom(
            updateMembersResult = updateMembersResult,
            roomPermissions = FakeRoomPermissions(
                canInvite = canInvite,
                // :tchap: Third party invites
                canSendState = { stateEvent ->
                    canRevokeThirdPartyInvite && stateEvent == StateEventType.RoomThirdPartyInvite
                },
                // :tchap: end
            ),
        ).apply {
            // Needed to avoid discarding the loaded members as a partial and invalid result
            givenRoomInfo(aRoomInfo(joinedMembersCount = 2))
        // :tchap: Third party invites
        // }
        },
        revokeThirdPartyInviteResult = revokeThirdPartyInviteResult,
        // :tchap: end
    )
}

@ExperimentalCoroutinesApi
private fun TestScope.createPresenter(
    buildMeta: BuildMeta = aBuildMeta(),
    coroutineDispatchers: CoroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
    joinedRoom: JoinedRoom = createFakeJoinedRoom(),
    encryptedService: FakeEncryptionService = FakeEncryptionService(),
    roomMemberModerationState: RoomMemberModerationState = aRoomMemberModerationState(),
) = RoomMemberListPresenter(
    buildMeta = buildMeta,
    room = joinedRoom,
    coroutineDispatchers = coroutineDispatchers,
    roomMembersModerationPresenter = Presenter {
        roomMemberModerationState
    },
    encryptionService = encryptedService,
)
