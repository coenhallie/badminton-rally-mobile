import SwiftUI
import Shared

/// Signed-out invite onboarding: enter or scan a coach's 8-character invite
/// code, confirm the verified profile preview, and either create a new player
/// account or sign into an existing account to link it.
/// Mirrors androidApp's `JoinInviteScreen.kt` + `JoinInviteViewModel.kt`.
struct JoinInviteView: View {
    enum AuthMode { case createAccount, signIn }

    enum CancelSignOutResult: Equatable {
        case dismissed
        case blocked(String)
    }

    let rally: RallyApp
    /// Held to this sheet's `sheetInstanceId` while "Sign in & link" signs into
    /// an existing account and redeems the invite so `RootView` waits to
    /// transition until linking finishes, and a dismissing sheet can never
    /// clear a guard owned by a newer sheet instance.
    @Binding var linkingInviteOwner: UUID?

    @Environment(\.dismiss) private var dismiss

    @State private var sheetInstanceId = UUID()
    @State private var codeInput = ""
    @State private var preview: InvitePreview? = nil
    @State private var verifiedCode: String? = nil
    @State private var authMode: AuthMode = .createAccount
    @State private var email = ""
    @State private var password = ""
    @State private var isCheckingCode = false
    @State private var isSubmitting = false
    /// True once `.signIn` mode signs the user into an existing account inside
    /// this sheet. Cleared when invite redemption succeeds; if the user cancels
    /// or dismisses after a failed link, we sign out so no stranded session
    /// stays active.
    @State private var signedInByThisSheet = false
    @State private var error: String? = nil
    @State private var offerSignInSwitch = false
    @State private var showQrScanner = false

    @FocusState private var focus: Field?
    private enum Field { case email, password }

    var body: some View {
        let copy = PlayerInviteCopy.shared
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    InviteCodeField(text: $codeInput, autoFocus: true, onSubmit: verifyCode)
                        .disabled(isCheckingCode || isSubmitting)
                        .onChange(of: codeInput) { _, raw in
                            let formatted = InviteCodeFormatKt.formatInviteInput(raw: raw)
                            if formatted != raw { codeInput = formatted }
                            let normalized = InviteCodeFormatKt.normalizeInviteCode(raw: formatted)
                            if let verifiedCode, normalized != verifiedCode {
                                preview = nil
                                self.verifiedCode = nil
                            }
                            error = nil
                            offerSignInSwitch = false
                        }

                    if let preview {
                        verifiedPreviewCard(preview)
                            .padding(.top, 16)

                        VolleyaTextField(copy.JOIN_EMAIL_LABEL, text: $email)
                            .keyboardType(.emailAddress)
                            .textContentType(.username)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .submitLabel(.next)
                            .focused($focus, equals: .email)
                            .onSubmit { focus = .password }
                            .disabled(isSubmitting)
                            .padding(.top, 20)

                        VolleyaTextField(
                            authMode == .createAccount ? copy.JOIN_PASSWORD_LABEL : copy.JOIN_SIGN_IN_PASSWORD_LABEL,
                            text: $password,
                            secure: true
                        )
                        .textContentType(authMode == .createAccount ? .newPassword : .password)
                        .submitLabel(.go)
                        .focused($focus, equals: .password)
                        .onSubmit(submit)
                        .disabled(isSubmitting)
                        .padding(.top, 14)

                        errorBlock

                        Button(action: submit) {
                            HStack(spacing: 8) {
                                if isSubmitting {
                                    ProgressView().tint(Volleya.onAccent).controlSize(.small)
                                }
                                Text(submitLabel)
                            }
                        }
                        .buttonStyle(PrimaryButtonStyle())
                        .disabled(isSubmitting)
                        .padding(.top, 20)

                        Button {
                            authMode = authMode == .createAccount ? .signIn : .createAccount
                            error = nil
                            offerSignInSwitch = false
                        } label: {
                            Text(
                                authMode == .createAccount
                                    ? copy.JOIN_SWITCH_TO_SIGN_IN
                                    : copy.JOIN_SWITCH_TO_CREATE
                            )
                            .volleyaType(VolleyaType.bodyMedium)
                            .foregroundStyle(Volleya.accentDark)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: VolleyaTarget.minimum)
                        }
                        .buttonStyle(.plain)
                        .disabled(isSubmitting)
                        .padding(.top, 8)
                    } else {
                        errorBlock

                        Button(action: verifyCode) {
                            HStack(spacing: 8) {
                                if isCheckingCode {
                                    ProgressView().tint(Volleya.onAccent).controlSize(.small)
                                }
                                Text(isCheckingCode ? copy.JOIN_VERIFYING : copy.JOIN_VERIFY)
                            }
                        }
                        .buttonStyle(PrimaryButtonStyle())
                        .disabled(codeInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isCheckingCode)
                        .padding(.top, 20)
                    }
                }
                .frame(maxWidth: 400, alignment: .leading)
                .padding(.horizontal, VolleyaGutter.page)
                .padding(.top, 12)
                .padding(.bottom, 24)
                .frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(Volleya.bg)
            .navigationTitle(copy.JOIN_TITLE)
            .navigationBarTitleDisplayMode(.inline)
            .volleyaNavigationBarBackground()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") {
                        cancelAndDismiss()
                    }
                    .disabled(isSubmitting)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button(copy.JOIN_SCAN_QR) {
                        focus = nil
                        showQrScanner = true
                    }
                    .disabled(isCheckingCode || isSubmitting)
                }
            }
            .sheet(isPresented: $showQrScanner) {
                QrCodeScannerSheet { raw in
                    handleQrScan(raw)
                }
            }
            .onChange(of: email) { error = nil; offerSignInSwitch = false }
            .onChange(of: password) { error = nil; offerSignInSwitch = false }
            .onDisappear {
                let ownerId = sheetInstanceId
                if signedInByThisSheet {
                    signedInByThisSheet = false
                    let auth = rally.auth
                    let flow = rally.authState
                    let binding = $linkingInviteOwner
                    Task { @MainActor in
                        _ = await Self.performCancelSignOut(
                            signOut: { try await SwiftInteropKt.signOutOrMessage(auth) },
                            currentUserId: { auth.currentUserId() },
                            awaitUnauthenticated: { await Self.awaitUnauthenticated(flow: flow) },
                            releaseGuardIfOwned: {
                                if binding.wrappedValue == ownerId {
                                    binding.wrappedValue = nil
                                }
                            }
                        )
                    }
                } else {
                    releaseLinkGuardIfOwned()
                }
            }
        }
        .interactiveDismissDisabled(isSubmitting || signedInByThisSheet)
    }

    private func claimLinkGuard() {
        linkingInviteOwner = sheetInstanceId
    }

    private func releaseLinkGuardIfOwned() {
        if linkingInviteOwner == sheetInstanceId {
            linkingInviteOwner = nil
        }
    }

    @MainActor
    static func performCancelSignOut(
        signOut: @MainActor () async throws -> String?,
        currentUserId: @MainActor () -> String?,
        awaitUnauthenticated: @MainActor () async -> Bool,
        releaseGuardIfOwned: @MainActor () -> Void
    ) async -> CancelSignOutResult {
        let signOutError: String?
        do {
            signOutError = try await signOut()
        } catch {
            signOutError = "Sign-out failed."
        }
        if let signOutError {
            return .blocked(signOutError)
        }
        if currentUserId() != nil {
            return .blocked("Sign-out failed.")
        }
        let settled = await awaitUnauthenticated()
        guard settled, currentUserId() == nil else {
            return .blocked("Sign-out failed.")
        }
        // Give RootView's MainActor authState collector a turn to process
        // `.unauthenticated` before releasing the link guard so HomeView
        // cannot flash on an intermediate frame.
        await Task.yield()
        releaseGuardIfOwned()
        return .dismissed
    }

    private static func awaitUnauthenticated(
        flow: SkieSwiftFlow<AuthState>,
        timeout: Duration = .seconds(2)
    ) async -> Bool {
        await withTaskGroup(of: Bool.self) { group in
            group.addTask { @MainActor in
                for await state in flow {
                    if state == .unauthenticated { return true }
                }
                return false
            }
            group.addTask {
                try? await Task.sleep(for: timeout)
                return false
            }
            let settled = await group.next() ?? false
            group.cancelAll()
            return settled
        }
    }

    private func cancelAndDismiss() {
        guard !isSubmitting else { return }
        if signedInByThisSheet {
            isSubmitting = true
            error = nil
            let auth = rally.auth
            let flow = rally.authState
            Task { @MainActor in
                let result = await Self.performCancelSignOut(
                    signOut: { try await SwiftInteropKt.signOutOrMessage(auth) },
                    currentUserId: { auth.currentUserId() },
                    awaitUnauthenticated: { await Self.awaitUnauthenticated(flow: flow) },
                    releaseGuardIfOwned: { releaseLinkGuardIfOwned() }
                )
                switch result {
                case .dismissed:
                    signedInByThisSheet = false
                    isSubmitting = false
                    dismiss()
                case .blocked(let message):
                    isSubmitting = false
                    error = message
                }
            }
        } else {
            releaseLinkGuardIfOwned()
            dismiss()
        }
    }

    private var submitLabel: String {
        let copy = PlayerInviteCopy.shared
        switch authMode {
        case .createAccount: return isSubmitting ? copy.JOIN_CREATING : copy.JOIN_CREATE_SUBMIT
        case .signIn:        return isSubmitting ? copy.JOIN_LINKING : copy.JOIN_LINK_SUBMIT
        }
    }

    @ViewBuilder
    private var errorBlock: some View {
        if let error {
            VStack(spacing: 10) {
                ErrorBanner(message: error)
                if offerSignInSwitch {
                    Button(PlayerInviteCopy.shared.JOIN_SWITCH_TO_SIGN_IN) {
                        authMode = .signIn
                        self.error = nil
                        offerSignInSwitch = false
                    }
                    .buttonStyle(CompactPillButtonStyle(secondary: true, fullTarget: true))
                }
            }
            .padding(.top, 14)
        }
    }

    private func verifiedPreviewCard(_ preview: InvitePreview) -> some View {
        let copy = PlayerInviteCopy.shared
        return HStack(spacing: 12) {
            PlayerAvatar(name: preview.playerName, size: PlayerAvatar.rowSize)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 8) {
                    Text(preview.playerName)
                        .volleyaType(VolleyaType.titleMedium)
                        .foregroundStyle(Volleya.textHeading)
                    Text(copy.JOIN_VERIFIED_BADGE)
                        .volleyaType(VolleyaType.labelSmall)
                        .foregroundStyle(Volleya.accentDark)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2)
                        .background(Volleya.accent.opacity(0.16), in: Capsule())
                }
                if let hand = PlayersCopy.shared.handLine(racketArm: preview.racketArm) {
                    Text(hand)
                        .volleyaType(VolleyaType.bodySmall)
                        .foregroundStyle(Volleya.textSecondary)
                }
                Text(copy.invitedBy(coachEmail: preview.coachEmail))
                    .volleyaType(VolleyaType.bodySmall)
                    .foregroundStyle(Volleya.textSecondary)
            }
            Spacer(minLength: 0)
        }
        .padding(16)
        .background(
            Volleya.bgSecondary,
            in: RoundedRectangle(cornerRadius: VolleyaRadius.large, style: .continuous)
        )
        .overlay(
            RoundedRectangle(cornerRadius: VolleyaRadius.large, style: .continuous)
                .stroke(Volleya.border, lineWidth: 1)
        )
    }

    private func handleQrScan(_ raw: String) {
        guard let parsed = InviteCodeFormatKt.parseQrInvitePayload(raw: raw) else {
            error = PlayerInviteCopy.shared.JOIN_QR_INVALID
            offerSignInSwitch = false
            return
        }
        codeInput = InviteCodeFormatKt.formatInviteCode(code: parsed)
        preview = nil
        verifiedCode = nil
        verifyCode()
    }

    private func verifyCode() {
        guard !isCheckingCode, !isSubmitting else { return }
        focus = nil
        guard let normalized = InviteCodeFormatKt.normalizeInviteCode(raw: codeInput) else {
            error = PlayerInviteCopy.shared.errorMessage(kind: .invalidOrExpired)
            return
        }
        isCheckingCode = true
        error = nil
        offerSignInSwitch = false
        Task {
            defer { isCheckingCode = false }
            do {
                let outcome = try await SwiftInteropKt.previewInviteForSwift(rally.playerAccess, code: normalized)
                if let found = outcome.preview {
                    codeInput = InviteCodeFormatKt.formatInviteCode(code: normalized)
                    preview = found
                    verifiedCode = normalized
                } else {
                    preview = nil
                    verifiedCode = nil
                    error = outcome.errorMessage ?? PlayerInviteCopy.shared.errorMessage(kind: .invalidOrExpired)
                }
            } catch {
                self.error = PlayerInviteCopy.shared.errorMessage(kind: .network)
            }
        }
    }

    private func submit() {
        guard let code = verifiedCode, !isSubmitting, !isCheckingCode else { return }
        focus = nil
        let trimmedEmail = email.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedEmail.isEmpty, !password.isEmpty else {
            error = "Enter your email and password."
            return
        }
        isSubmitting = true
        error = nil
        offerSignInSwitch = false
        claimLinkGuard()

        Task {
            switch authMode {
            case .createAccount:
                do {
                    let outcome = try await SwiftInteropKt.redeemInviteNewAccountForSwift(
                        rally.playerAccess, code: code, email: trimmedEmail, password: password
                    )
                    if outcome.redeemed != nil {
                        signedInByThisSheet = false
                        isSubmitting = false
                        releaseLinkGuardIfOwned()
                        dismiss()
                    } else {
                        isSubmitting = false
                        if !signedInByThisSheet {
                            releaseLinkGuardIfOwned()
                        }
                        error = outcome.errorMessage ?? PlayerInviteCopy.shared.errorMessage(kind: .unknown)
                        offerSignInSwitch = outcome.errorKind == .emailExists
                    }
                } catch {
                    isSubmitting = false
                    if !signedInByThisSheet {
                        releaseLinkGuardIfOwned()
                    }
                    self.error = PlayerInviteCopy.shared.errorMessage(kind: .network)
                }

            case .signIn:
                let currentEmail = rally.auth.currentUserEmail()
                let needsSignIn = rally.auth.currentUserId() == nil
                    || currentEmail?.caseInsensitiveCompare(trimmedEmail) != .orderedSame
                if needsSignIn {
                    do {
                        if let signInErr = try await SwiftInteropKt.signInEmailOrMessage(
                            rally.auth, email: trimmedEmail, password: password
                        ) {
                            isSubmitting = false
                            if !signedInByThisSheet {
                                releaseLinkGuardIfOwned()
                            }
                            error = signInErr
                            return
                        }
                        signedInByThisSheet = true
                    } catch {
                        isSubmitting = false
                        if !signedInByThisSheet {
                            releaseLinkGuardIfOwned()
                        }
                        self.error = AuthErrorMessagesKt.SIGN_IN_UNREACHABLE_MESSAGE
                        return
                    }
                }
                do {
                    let outcome = try await SwiftInteropKt.redeemInviteExistingAccountForSwift(
                        rally.playerAccess, code: code
                    )
                    if outcome.redeemed != nil {
                        signedInByThisSheet = false
                        isSubmitting = false
                        releaseLinkGuardIfOwned()
                        dismiss()
                    } else {
                        isSubmitting = false
                        error = outcome.errorMessage ?? PlayerInviteCopy.shared.errorMessage(kind: .unknown)
                        // Keep linkingInviteOwner held while the error stays visible so
                        // RootView doesn't yank the sheet away before the user reads it.
                    }
                } catch {
                    isSubmitting = false
                    self.error = PlayerInviteCopy.shared.errorMessage(kind: .network)
                }
            }
        }
    }
}
