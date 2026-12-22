package com.badmintontracker.android.invites

import com.badmintontracker.android.testing.FakePlayerAccessRepository
import com.badmintontracker.shared.invites.InviteErrorKind
import com.badmintontracker.shared.invites.InviteException
import com.badmintontracker.shared.invites.PlayerAccessState
import com.badmintontracker.shared.invites.PlayerAccessStatus
import com.badmintontracker.shared.invites.PlayerInviteCopy
import io.kotest.matchers.shouldBe
import kotlinx.datetime.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerAccessViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setMain() = Dispatchers.setMain(dispatcher)
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    @Test
    fun refreshAccessStates_failure_surfaces_in_errorMessage() = runTest {
        val repo = FakePlayerAccessRepository().apply {
            nextRefreshAccessResult = Result.failure(InviteException(InviteErrorKind.NETWORK))
        }
        val vm = PlayerAccessViewModel(repo)

        vm.refreshAccessStates()
        advanceUntilIdle()

        vm.state.value.errorMessage shouldBe PlayerInviteCopy.errorMessage(InviteErrorKind.NETWORK)

        vm.dismissError()
        advanceUntilIdle()
        vm.state.value.errorMessage shouldBe null
    }

    @Test
    fun refreshLinkedProfiles_failure_surfaces_in_errorMessage() = runTest {
        val repo = FakePlayerAccessRepository().apply {
            nextRefreshLinkedResult = Result.failure(RuntimeException("server down"))
        }
        val vm = PlayerAccessViewModel(repo)

        vm.refreshLinkedProfiles()
        advanceUntilIdle()

        vm.state.value.errorMessage shouldBe PlayerInviteCopy.errorMessage(InviteErrorKind.UNKNOWN)
    }

    @Test
    fun openInvite_on_cached_pending_without_code_refreshes_and_preserves_live_code() = runTest {
        val expires = Instant.parse("2026-12-01T00:00:00Z")
        val repo = FakePlayerAccessRepository(
            initialAccess = mapOf(
                "p-1" to PlayerAccessState(
                    playerId = "p-1",
                    status = PlayerAccessStatus.PENDING,
                    pendingCode = null,
                    pendingExpiresAt = expires,
                ),
            ),
        ).apply {
            onRefreshAccess = {
                accessByPlayerId.value = mapOf(
                    "p-1" to PlayerAccessState(
                        playerId = "p-1",
                        status = PlayerAccessStatus.PENDING,
                        pendingCode = "LIVE1234",
                        pendingExpiresAt = expires,
                    ),
                )
            }
        }
        val vm = PlayerAccessViewModel(repo)

        val opened = vm.openInvite("p-1")
        advanceUntilIdle()

        opened shouldBe true
        repo.refreshAccessCount shouldBe 1
        repo.createCalls shouldBe emptyList()
        vm.state.value.accessByPlayerId["p-1"]?.pendingCode shouldBe "LIVE1234"
        vm.state.value.busyPlayerId shouldBe null
        vm.state.value.errorMessage shouldBe null
    }

    @Test
    fun openInvite_on_cached_pending_surfaces_offline_error_without_creating_invite() = runTest {
        val repo = FakePlayerAccessRepository(
            initialAccess = mapOf(
                "p-1" to PlayerAccessState(
                    playerId = "p-1",
                    status = PlayerAccessStatus.PENDING,
                    pendingCode = null,
                ),
            ),
        ).apply {
            nextRefreshAccessResult = Result.failure(InviteException(InviteErrorKind.NETWORK))
        }
        val vm = PlayerAccessViewModel(repo)

        val opened = vm.openInvite("p-1")
        advanceUntilIdle()

        opened shouldBe false
        repo.refreshAccessCount shouldBe 1
        repo.createCalls shouldBe emptyList()
        vm.state.value.errorMessage shouldBe PlayerInviteCopy.errorMessage(InviteErrorKind.NETWORK)
        vm.state.value.busyPlayerId shouldBe null
    }

    @Test
    fun openInvite_on_cached_pending_creates_new_invite_when_expired_or_revoked() = runTest {
        val repo = FakePlayerAccessRepository(
            initialAccess = mapOf(
                "p-1" to PlayerAccessState(
                    playerId = "p-1",
                    status = PlayerAccessStatus.PENDING,
                    pendingCode = null,
                ),
            ),
        ).apply {
            onRefreshAccess = {
                accessByPlayerId.value = mapOf(
                    "p-1" to PlayerAccessState(
                        playerId = "p-1",
                        status = PlayerAccessStatus.UNINVITED,
                    ),
                )
            }
        }
        val vm = PlayerAccessViewModel(repo)

        val opened = vm.openInvite("p-1")
        advanceUntilIdle()

        opened shouldBe true
        repo.refreshAccessCount shouldBe 1
        repo.createCalls shouldBe listOf("p-1")
        vm.state.value.accessByPlayerId["p-1"]?.pendingCode shouldBe "K7M4QP9R"
    }

    @Test
    fun openInvite_on_cached_pending_closes_without_creating_when_player_became_linked() = runTest {
        val repo = FakePlayerAccessRepository(
            initialAccess = mapOf(
                "p-1" to PlayerAccessState(
                    playerId = "p-1",
                    status = PlayerAccessStatus.PENDING,
                    pendingCode = null,
                ),
            ),
        ).apply {
            onRefreshAccess = {
                accessByPlayerId.value = mapOf(
                    "p-1" to PlayerAccessState(
                        playerId = "p-1",
                        status = PlayerAccessStatus.LINKED,
                        linkedEmail = "marco@example.com",
                    ),
                )
            }
        }
        val vm = PlayerAccessViewModel(repo)

        val opened = vm.openInvite("p-1")
        advanceUntilIdle()

        opened shouldBe false
        repo.refreshAccessCount shouldBe 1
        repo.createCalls shouldBe emptyList()
        vm.state.value.errorMessage shouldBe null
    }

    @Test
    fun openInvite_on_uninvited_creates_invite_without_extra_refresh() = runTest {
        val repo = FakePlayerAccessRepository()
        val vm = PlayerAccessViewModel(repo)

        val opened = vm.openInvite("p-1")
        advanceUntilIdle()

        opened shouldBe true
        repo.refreshAccessCount shouldBe 0
        repo.createCalls shouldBe listOf("p-1")
    }
}
