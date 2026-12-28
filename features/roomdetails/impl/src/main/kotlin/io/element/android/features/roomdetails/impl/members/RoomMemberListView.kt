/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.roomdetails.impl.members

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.roomdetails.impl.R
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.designsystem.atomic.molecules.IconTitleSubtitleMolecule
import io.element.android.libraries.designsystem.components.BigIcon
import io.element.android.libraries.designsystem.components.async.AsyncIndicator
import io.element.android.libraries.designsystem.components.async.AsyncIndicatorHost
import io.element.android.libraries.designsystem.components.async.rememberAsyncIndicatorState
import io.element.android.libraries.designsystem.components.avatar.Avatar
import io.element.android.libraries.designsystem.components.avatar.AvatarData
import io.element.android.libraries.designsystem.components.avatar.AvatarSize
import io.element.android.libraries.designsystem.components.avatar.AvatarType
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.components.dialogs.ConfirmationDialog
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.LinearProgressIndicator
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.ListItemStyle
import io.element.android.libraries.designsystem.theme.components.ModalBottomSheet
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.SearchField
import io.element.android.libraries.designsystem.theme.components.SegmentedButton
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.designsystem.utils.lazyColumnContentPadding
import io.element.android.libraries.designsystem.utils.scaffoldScrollableContentInsets
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.encryption.identity.IdentityState
import io.element.android.libraries.matrix.api.room.RoomMember
import io.element.android.libraries.matrix.api.room.ThirdPartyInvite
import io.element.android.libraries.matrix.api.room.getBestName
import io.element.android.libraries.matrix.api.room.toMatrixUser
import io.element.android.libraries.matrix.ui.components.MatrixUserRow
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import timber.log.Timber

@Composable
fun RoomMemberListView(
    state: RoomMemberListState,
    navigator: RoomMemberListNavigator,
    modifier: Modifier = Modifier,
) {
    fun onSelectUser(roomMember: RoomMember) {
        state.eventSink(RoomMemberListEvent.RoomMemberSelected(roomMember))
    }

    // :tchap: Third party invites
    fun onSelectThirdPartyInvite(invite: ThirdPartyInvite) {
        state.eventSink(RoomMemberListEvent.ThirdPartyInviteSelected(invite))
    }

    Box(modifier = modifier) {
        // Scaffold(
        //     modifier = modifier,
        Scaffold(
            // :tchap: end
            topBar = {
                RoomMemberListTopBar(
                    canInvite = state.canInvite,
                    onBackClick = navigator::exitRoomMemberList,
                    onInviteClick = navigator::openInviteMembers,
                )
            },
            contentWindowInsets = scaffoldScrollableContentInsets,
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(padding)
                    .consumeWindowInsets(padding),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SearchField(
                    state = state.searchQuery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()),
                    placeholder = stringResource(CommonStrings.common_search_for_someone),
                )
                RoomMemberList(
                    roomMembersData = state.filteredRoomMembers,
                    selectedSection = state.selectedSection,
                    showBannedSection = state.showBannedSection,
                    // :tchap: Third party invites
                    canRevokeThirdPartyInvite = state.canRevokeThirdPartyInvite,
                    // :tchap: end
                    searchQuery = state.searchQuery.text.toString(),
                    onSelectedSectionChange = { state.eventSink(RoomMemberListEvent.ChangeSelectedSection(it)) },
                    onSelectUser = ::onSelectUser,
                    // :tchap: Third party invites
                    onSelectThirdPartyInvite = ::onSelectThirdPartyInvite,
                    // :tchap: end
                )
            }
        }
        // :tchap: Third party invites
        ThirdPartyInviteModerationOverlay(
            selectedInvite = state.selectedThirdPartyInvite,
            showActionsSheet = state.showThirdPartyInviteActionsSheet,
            revokeAction = state.revokeThirdPartyInviteAction,
            eventSink = state.eventSink,
        )
    }
    // :tchap: end
}

@Composable
private fun RoomMemberList(
    roomMembersData: AsyncData<RoomMembers>,
    selectedSection: SelectedSection,
    showBannedSection: Boolean,
    // :tchap: Third party invites
    canRevokeThirdPartyInvite: Boolean,
    // :tchap: end
    searchQuery: String,
    onSelectedSectionChange: (SelectedSection) -> Unit,
    onSelectUser: (RoomMember) -> Unit,
    // :tchap: Third party invites
    onSelectThirdPartyInvite: (ThirdPartyInvite) -> Unit,
    // :tchap: end
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        state = rememberLazyListState(),
        contentPadding = lazyColumnContentPadding,
    ) {
        stickyHeader {
            Column {
                AnimatedVisibility(visible = showBannedSection) {
                    val segmentedButtonTitles = persistentListOf(
                        stringResource(id = R.string.screen_room_member_list_mode_members),
                        stringResource(id = R.string.screen_room_member_list_mode_banned),
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .background(ElementTheme.colors.bgCanvasDefault)
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    ) {
                        for ((index, title) in segmentedButtonTitles.withIndex()) {
                            SegmentedButton(
                                index = index,
                                count = segmentedButtonTitles.size,
                                selected = selectedSection.ordinal == index,
                                onClick = { onSelectedSectionChange(SelectedSection.entries[index]) },
                                text = title,
                            )
                        }
                    }
                }
                AnimatedVisibility(visible = roomMembersData.isLoading()) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
        when (roomMembersData) {
            is AsyncData.Failure -> failureItem(roomMembersData.error)
            is AsyncData.Loading,
            is AsyncData.Success -> {
                val roomMembers = roomMembersData.dataOrNull() ?: return@LazyColumn
                if (roomMembers.isEmpty(selectedSection)) {
                    emptySearchItem(searchQuery)
                } else {
                    memberItems(
                        roomMembers = roomMembers,
                        selectedSection = selectedSection,
                        // :tchap: Third party invites
                        canRevokeThirdPartyInvite = canRevokeThirdPartyInvite,
                        // :tchap: end
                        onSelectUser = onSelectUser,
                        // :tchap: Third party invites
                        onSelectThirdPartyInvite = onSelectThirdPartyInvite,
                        // :tchap: end
                    )
                }
            }
            AsyncData.Uninitialized -> Unit
        }
    }
}

private fun LazyListScope.memberItems(
    roomMembers: RoomMembers,
    selectedSection: SelectedSection,
    // :tchap: Third party invites
    canRevokeThirdPartyInvite: Boolean,
    // :tchap: end
    onSelectUser: (RoomMember) -> Unit,
    // :tchap: Third party invites
    onSelectThirdPartyInvite: (ThirdPartyInvite) -> Unit,
    // :tchap: end
) {
    when (selectedSection) {
        SelectedSection.MEMBERS -> {
            // :tchap: Third party invites
            // if (roomMembers.invited.isNotEmpty()) {
            val totalInvitedCount = roomMembers.invited.count() + roomMembers.thirdPartyInvites.count()
            if (totalInvitedCount > 0) {
                // :tchap: end
                roomMemberListSectionHeader(
                    text = {
                        // :tchap: Third party invites
                        // val memberCount = roomMembers.invited.count()
                        // pluralStringResource(id = R.plurals.screen_room_member_list_pending_header_title, memberCount, memberCount)
                        pluralStringResource(id = R.plurals.screen_room_member_list_pending_header_title, totalInvitedCount, totalInvitedCount)
                        // :tchap: end
                    },
                )
                roomMemberListSectionItems(
                    members = roomMembers.invited,
                    onMemberSelected = { onSelectUser(it) }
                )
                // :tchap: Third party invites
                roomThirdPartyInviteSectionItems(
                    invites = roomMembers.thirdPartyInvites,
                    canRevoke = canRevokeThirdPartyInvite,
                    onInviteSelected = onSelectThirdPartyInvite,
                )
                // :tchap: end
            }
            if (roomMembers.joined.isNotEmpty()) {
                roomMemberListSectionHeader(
                    text = {
                        val memberCount = roomMembers.joined.count()
                        pluralStringResource(id = R.plurals.screen_room_member_list_header_title, count = memberCount, memberCount)
                    },
                )
                roomMemberListSectionItems(
                    members = roomMembers.joined,
                    onMemberSelected = { onSelectUser(it) }
                )
            }
        }
        SelectedSection.BANNED -> {
            if (roomMembers.banned.isNotEmpty()) {
                roomMemberListSectionHeader(
                    text = {
                        val memberCount = roomMembers.banned.count()
                        pluralStringResource(id = R.plurals.screen_room_member_list_banned_header_title, memberCount, memberCount)
                    },
                    isCritical = true,
                )
                roomMemberListSectionItems(
                    members = roomMembers.banned,
                    onMemberSelected = { onSelectUser(it) }
                )
            }
        }
    }
}

private fun LazyListScope.failureItem(failure: Throwable) {
    item {
        Text(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 32.dp),
            text = stringResource(id = CommonStrings.error_unknown) + "\n\n" + failure.localizedMessage,
            color = ElementTheme.colors.textCriticalPrimary,
            textAlign = TextAlign.Center,
        )
    }
}

private fun LazyListScope.roomMemberListSectionHeader(
    text: @Composable (() -> String),
    modifier: Modifier = Modifier,
    isCritical: Boolean = false,
) {
    item {
        Text(
            modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            text = text(),
            style = ElementTheme.typography.fontBodyLgMedium,
            color = if (isCritical) ElementTheme.colors.textCriticalPrimary else ElementTheme.colors.textPrimary,
        )
    }
}

private fun LazyListScope.roomMemberListSectionItems(
    members: ImmutableList<RoomMemberWithIdentityState>?,
    onMemberSelected: (RoomMember) -> Unit,
) {
    items(members.orEmpty()) { matrixUser ->
        RoomMemberListItem(
            modifier = Modifier.fillMaxWidth(),
            roomMemberWithIdentity = matrixUser,
            onClick = { onMemberSelected(matrixUser.roomMember) }
        )
    }
}

// :tchap: Third party invites
private fun LazyListScope.roomThirdPartyInviteSectionItems(
    invites: ImmutableList<ThirdPartyInvite>,
    canRevoke: Boolean,
    onInviteSelected: (ThirdPartyInvite) -> Unit,
) {
    items(invites, key = { it.token }) { invite ->
        ThirdPartyInviteListItem(
            modifier = Modifier.fillMaxWidth(),
            invite = invite,
            canRevoke = canRevoke,
            onClick = { onInviteSelected(invite) },
        )
    }
}

@Composable
private fun ThirdPartyInviteListItem(
    invite: ThirdPartyInvite,
    canRevoke: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clickable(enabled = canRevoke, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(
            modifier = Modifier.padding(top = 4.dp),
            avatarData = AvatarData(
                id = invite.displayName,
                name = invite.displayName,
                size = AvatarSize.UserListItem,
            ),
            avatarType = AvatarType.User,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = invite.displayName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = ElementTheme.colors.textPrimary,
                style = ElementTheme.typography.fontBodyLgRegular,
            )
            Text(
                text = stringResource(R.string.screen_room_member_list_invited_by_email),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = ElementTheme.colors.textSecondary,
                style = ElementTheme.typography.fontBodySmRegular,
            )
        }
    }
}

@Composable
private fun ThirdPartyInviteModerationOverlay(
    selectedInvite: ThirdPartyInvite?,
    showActionsSheet: Boolean,
    revokeAction: AsyncAction<Unit>,
    eventSink: (RoomMemberListEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        if (selectedInvite != null && showActionsSheet) {
            ThirdPartyInviteActionsBottomSheet(
                invite = selectedInvite,
                onRevokeClick = { eventSink(RoomMemberListEvent.RequestRevokeThirdPartyInvite) },
                onDismiss = { eventSink(RoomMemberListEvent.DismissThirdPartyInviteActions) },
            )
        }

        val asyncIndicatorState = rememberAsyncIndicatorState()
        AsyncIndicatorHost(modifier = Modifier.statusBarsPadding(), state = asyncIndicatorState)

        when (revokeAction) {
            is AsyncAction.Confirming -> {
                if (selectedInvite != null) {
                    ConfirmationDialog(
                        title = stringResource(R.string.screen_room_member_list_revoke_email_invite_confirmation_title),
                        content = stringResource(
                            R.string.screen_room_member_list_revoke_email_invite_confirmation_description,
                            selectedInvite.displayName,
                        ),
                        submitText = stringResource(R.string.screen_room_member_list_revoke_email_invite),
                        destructiveSubmit = true,
                        onSubmitClick = { eventSink(RoomMemberListEvent.ConfirmRevokeThirdPartyInvite) },
                        onDismiss = { eventSink(RoomMemberListEvent.DismissThirdPartyInviteActions) },
                    )
                }
            }
            is AsyncAction.Loading -> {
                LaunchedEffect(revokeAction) {
                    val displayName = selectedInvite?.displayName.orEmpty()
                    asyncIndicatorState.enqueue {
                        AsyncIndicator.Loading(
                            text = stringResource(R.string.screen_room_member_list_revoking_email_invite, displayName),
                        )
                    }
                }
            }
            is AsyncAction.Failure -> {
                Timber.e(revokeAction.error, "Failed to revoke third-party invite.")
                LaunchedEffect(revokeAction) {
                    asyncIndicatorState.enqueue(AsyncIndicator.DURATION_SHORT) {
                        AsyncIndicator.Failure(
                            text = stringResource(CommonStrings.common_failed),
                        )
                    }
                }
            }
            is AsyncAction.Success -> {
                LaunchedEffect(revokeAction) { asyncIndicatorState.clear() }
            }
            AsyncAction.Uninitialized -> Unit
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThirdPartyInviteActionsBottomSheet(
    invite: ThirdPartyInvite,
    onRevokeClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val bottomSheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        sheetState = bottomSheetState,
        onDismissRequest = {
            coroutineScope.launch {
                bottomSheetState.hide()
                onDismiss()
            }
        },
        scrollable = false,
    ) {
        Column(
            modifier = Modifier
                .padding(vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Avatar(
                avatarData = AvatarData(
                    id = invite.displayName,
                    name = invite.displayName,
                    size = AvatarSize.RoomListManageUser,
                ),
                avatarType = AvatarType.User,
                modifier = Modifier
                    .padding(bottom = 24.dp)
                    .align(Alignment.CenterHorizontally),
            )
            Text(
                text = invite.displayName,
                style = ElementTheme.typography.fontHeadingLgBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    .fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(32.dp))
            ListItem(
                content = { Text(stringResource(R.string.screen_room_member_list_revoke_email_invite)) },
                leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.Close())),
                style = ListItemStyle.Destructive,
                onClick = {
                    coroutineScope.launch {
                        bottomSheetState.hide()
                        onRevokeClick()
                    }
                },
            )
        }
    }
}
// :tchap: end

private fun LazyListScope.emptySearchItem(searchQuery: String) {
    item {
        IconTitleSubtitleMolecule(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 32.dp),
            iconStyle = BigIcon.Style.Default(
                vectorIcon = CompoundIcons.Search(),
                contentDescription = null,
            ),
            title = stringResource(R.string.screen_room_member_list_empty_search_title, searchQuery),
            subTitle = stringResource(R.string.screen_room_member_list_empty_search_subtitle),
        )
    }
}

@Composable
private fun RoomMemberListItem(
    roomMemberWithIdentity: RoomMemberWithIdentityState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val member = roomMemberWithIdentity.roomMember
    val roleText = when (member.role) {
        RoomMember.Role.Admin -> stringResource(R.string.screen_room_member_list_role_administrator)
        RoomMember.Role.Moderator -> stringResource(R.string.screen_room_member_list_role_moderator)
        is RoomMember.Role.Owner -> stringResource(R.string.screen_room_member_list_role_owner)
        RoomMember.Role.User -> null
    }

    MatrixUserRow(
        modifier = modifier.clickable(onClick = onClick),
        matrixUser = roomMemberWithIdentity.roomMember.toMatrixUser(),
        avatarSize = AvatarSize.UserListItem,
        trailingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (roomMemberWithIdentity.identityState) {
                    IdentityState.Verified -> {
                        Icon(
                            modifier = Modifier.size(20.dp),
                            imageVector = CompoundIcons.Verified(),
                            contentDescription = stringResource(CommonStrings.common_verified),
                            tint = ElementTheme.colors.iconSuccessPrimary
                        )
                    }
                    IdentityState.VerificationViolation -> {
                        Icon(
                            modifier = Modifier.size(20.dp),
                            imageVector = CompoundIcons.ErrorSolid(),
                            contentDescription = stringResource(
                                CommonStrings.crypto_identity_change_profile_pin_violation,
                                roomMemberWithIdentity.roomMember.getBestName()
                            ),
                            tint = ElementTheme.colors.iconCriticalPrimary
                        )
                    }
                    IdentityState.Pinned,
                    IdentityState.PinViolation,
                    null -> Unit
                }

                roleText?.let {
                    Text(
                        text = it,
                        style = ElementTheme.typography.fontBodySmRegular,
                        color = ElementTheme.colors.textSecondary,
                    )
                }

                if (roomMemberWithIdentity.isInCall) {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = CompoundIcons.VideoCallSolid(),
                        contentDescription = stringResource(CommonStrings.action_video_call),
                        tint = ElementTheme.colors.iconSuccessPrimary
                    )
                }
            }
        }
    )
}

@Composable
private fun RoomMemberListTopBar(
    canInvite: Boolean,
    onBackClick: () -> Unit,
    onInviteClick: () -> Unit,
) {
    TopAppBar(
        titleStr = stringResource(CommonStrings.common_people),
        navigationIcon = { BackButton(onClick = onBackClick) },
        actions = {
            if (canInvite) {
                TextButton(
                    text = stringResource(CommonStrings.action_invite),
                    onClick = onInviteClick,
                )
            }
        }
    )
}

@PreviewsDayNight
@Composable
internal fun RoomMemberListViewPreview(@PreviewParameter(RoomMemberListStatePreviewParam::class) state: RoomMemberListState) = ElementPreview {
    RoomMemberListView(
        state = state,
        navigator = object : RoomMemberListNavigator {
            override fun exitRoomMemberList() {}
            override fun openRoomMemberDetails(roomMemberId: UserId) {}
            override fun openInviteMembers() {}
        },
    )
}
