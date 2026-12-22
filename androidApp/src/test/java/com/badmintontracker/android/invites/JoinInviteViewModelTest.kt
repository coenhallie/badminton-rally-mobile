package com.badmintontracker.android.invites

import app.cash.turbine.test
import com.badmintontracker.android.testing.FakeAuthRepository
import com.badmintontracker.android.testing.FakePlayerAccessRepository
import com.badmintontracker.shared.invites.InviteErrorKind
import com.badmintontracker.shared.invites.InviteException
import com.badmintontracker.shared.invites.InvitePreview
import com.badmintontracker.shared.invites.PlayerInviteCopy
import com.badmintontracker.shared.prefs.RacketArm
import io.kotest.matchers.shouldBe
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
class JoinInviteViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setMain() = Dispatchers.setMain(dispatcher)
    @AfterTest  fun resetMain() = Dispatchers.resetMain()

    private val preview = InvitePreview(
        playerName = "Marco",
        racketArm = RacketArm.RIGHT,
        coachEmail = "coach@example.com",
    )

    @Test
    fun qr_scan_populates_and_verifies_valid_payload() = runTest {
        val repo = FakePlayerAccessRepository().apply {
            nextPreviewResult = Result.success(preview)
        }
        val vm = JoinInviteViewModel(repo, FakeAuthRepository())

        vm.onQrScanned("volleya-invite:k7m4qp9r")
        advanceUntilIdle()

        vm.state.value.codeInput shouldBe "K7M4-QP9R"
        vm.state.value.verifiedCode shouldBe "K7M4QP9R"
        vm.state.value.preview shouldBe preview
        vm.state.value.error shouldBe null
        repo.previewCalls shouldBe listOf("K7M4QP9R")
    }

    @Test
    fun qr_scan_rejects_unrelated_qr_without_network_call() = runTest {
        val repo = FakePlayerAccessRepository()
        val vm = JoinInviteViewModel(repo, FakeAuthRepository())

        vm.onQrScanned("https://example.com/menu")
        advanceUntilIdle()

        vm.state.value.error shouldBe PlayerInviteCopy.JOIN_QR_INVALID
        vm.state.value.preview shouldBe null
        repo.previewCalls shouldBe emptyList()
    }

    @Test
    fun create_account_happy_path_emits_completed() = runTest {
        val repo = FakePlayerAccessRepository().apply {
            nextPreviewResult = Result.success(preview)
        }
        val vm = JoinInviteViewModel(repo, FakeAuthRepository())
        vm.onCodeChange("k7m4-qp9r")
        vm.verifyCode()
        advanceUntilIdle()

        vm.onEmailChange("marco@example.com")
        vm.onPasswordChange("strongpass123")

        vm.events.test {
            vm.submit()
            awaitItem() shouldBe JoinInviteEvent.Completed
            cancelAndIgnoreRemainingEvents()
        }
        repo.redeemNewCalls shouldBe listOf(Triple("K7M4QP9R", "marco@example.com", "strongpass123"))
    }

    @Test
    fun email_exists_offers_switch_to_sign_in_keeping_email_prefilled() = runTest {
        val repo = FakePlayerAccessRepository().apply {
            nextPreviewResult = Result.success(preview)
            nextRedeemNewResult = Result.failure(InviteException(InviteErrorKind.EMAIL_EXISTS))
        }
        val vm = JoinInviteViewModel(repo, FakeAuthRepository())
        vm.onCodeChange("K7M4QP9R")
        vm.verifyCode()
        advanceUntilIdle()

        vm.onEmailChange("marco@example.com")
        vm.onPasswordChange("strongpass123")
        vm.submit()
        advanceUntilIdle()

        vm.state.value.offerSignInSwitch shouldBe true
        vm.state.value.error shouldBe PlayerInviteCopy.errorMessage(InviteErrorKind.EMAIL_EXISTS)

        vm.switchAuthMode(JoinAuthMode.SIGN_IN)
        vm.state.value.authMode shouldBe JoinAuthMode.SIGN_IN
        vm.state.value.email shouldBe "marco@example.com"
        vm.state.value.offerSignInSwitch shouldBe false
        vm.state.value.error shouldBe null
    }

    @Test
    fun sign_in_and_link_signs_in_then_redeems_authenticated() = runTest {
        val repo = FakePlayerAccessRepository().apply {
            nextPreviewResult = Result.success(preview)
        }
        val auth = FakeAuthRepository().apply {
            currentUserIdValue = null
            nextEmailResult = Result.success(Unit)
        }
        val vm = JoinInviteViewModel(repo, auth)
        vm.onCodeChange("K7M4QP9R")
        vm.verifyCode()
        advanceUntilIdle()

        vm.switchAuthMode(JoinAuthMode.SIGN_IN)
        vm.onEmailChange("marco@example.com")
        vm.onPasswordChange("secret123")

        vm.events.test {
            vm.submit()
            awaitItem() shouldBe JoinInviteEvent.Completed
            cancelAndIgnoreRemainingEvents()
        }
        auth.emailCalls shouldBe listOf("marco@example.com" to "secret123")
        repo.redeemExistingCalls shouldBe listOf("K7M4QP9R")
    }

    @Test
    fun editing_code_after_verification_clears_preview() = runTest {
        val repo = FakePlayerAccessRepository().apply {
            nextPreviewResult = Result.success(preview)
        }
        val vm = JoinInviteViewModel(repo, FakeAuthRepository())
        vm.onCodeChange("K7M4QP9R")
        vm.verifyCode()
        advanceUntilIdle()
        vm.state.value.preview shouldBe preview

        vm.onCodeChange("K7M4QP9")
        vm.state.value.preview shouldBe null
        vm.state.value.verifiedCode shouldBe null
    }

    @Test
    fun cancel_after_failed_sign_in_link_signs_out_and_emits_cancelled() = runTest {
        val repo = FakePlayerAccessRepository().apply {
            nextPreviewResult = Result.success(preview)
            nextRedeemExistingResult = Result.failure(InviteException(InviteErrorKind.CANNOT_INVITE_SELF))
        }
        val auth = FakeAuthRepository().apply {
            currentUserIdValue = null
            nextEmailResult = Result.success(Unit)
        }
        val vm = JoinInviteViewModel(repo, auth)
        vm.onCodeChange("K7M4QP9R")
        vm.verifyCode()
        advanceUntilIdle()

        vm.switchAuthMode(JoinAuthMode.SIGN_IN)
        vm.onEmailChange("coach@example.com")
        vm.onPasswordChange("secret123")
        vm.submit()
        advanceUntilIdle()

        vm.state.value.error shouldBe PlayerInviteCopy.errorMessage(InviteErrorKind.CANNOT_INVITE_SELF)
        auth.signOutCalls.size shouldBe 0

        vm.events.test {
            vm.cancel()
            awaitItem() shouldBe JoinInviteEvent.Cancelled
            cancelAndIgnoreRemainingEvents()
        }
        auth.signOutCalls.size shouldBe 1
        vm.state.value.isSubmitting shouldBe false
    }

    @Test
    fun cancel_without_sign_in_emits_cancelled_without_signing_out() = runTest {
        val repo = FakePlayerAccessRepository()
        val auth = FakeAuthRepository().apply { currentUserIdValue = null }
        val vm = JoinInviteViewModel(repo, auth)

        vm.events.test {
            vm.cancel()
            awaitItem() shouldBe JoinInviteEvent.Cancelled
            cancelAndIgnoreRemainingEvents()
        }
        auth.signOutCalls.size shouldBe 0
    }

    @Test
    fun cancel_while_submitting_is_ignored() = runTest {
        val repo = FakePlayerAccessRepository().apply {
            nextPreviewResult = Result.success(preview)
        }
        val auth = FakeAuthRepository().apply { currentUserIdValue = null }
        val vm = JoinInviteViewModel(repo, auth)
        vm.onCodeChange("K7M4QP9R")
        vm.verifyCode()
        advanceUntilIdle()

        vm.onEmailChange("marco@example.com")
        vm.onPasswordChange("strongpass123")

        vm.events.test {
            vm.submit()
            vm.state.value.isSubmitting shouldBe true
            // Pressing Back while submit() is in flight must be ignored.
            vm.cancel()
            awaitItem() shouldBe JoinInviteEvent.Completed
            cancelAndIgnoreRemainingEvents()
        }
        auth.signOutCalls.size shouldBe 0
    }
}
