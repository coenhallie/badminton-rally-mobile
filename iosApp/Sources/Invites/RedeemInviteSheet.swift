import SwiftUI
import Shared

/// In-app sheet for an already signed-in account (Settings "Join another coach"
/// or Unlinked player screen "Enter invite code") to link a coach's player
/// profile via code or QR scan. Mirrors androidApp's `RedeemInviteSheet.kt`.
struct RedeemInviteSheet: View {
    let onRedeem: (String) async -> RedeemInviteOutcome
    let onLinked: (RedeemedInvite) -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var codeInput = ""
    @State private var isSubmitting = false
    @State private var error: String? = nil
    @State private var showQrScanner = false

    var body: some View {
        let copy = PlayerInviteCopy.shared
        VStack(alignment: .leading, spacing: 16) {
            let heading = typeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(spacing: 12))
            heading {
                Text(copy.JOIN_ANOTHER_COACH)
                    .volleyaType(VolleyaType.headlineMedium)
                    .foregroundStyle(Volleya.textHeading)
                    .accessibilityAddTraits(.isHeader)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Button { showQrScanner = true } label: {
                    Label(copy.JOIN_SCAN_QR, systemImage: "qrcode.viewfinder")
                        .volleyaType(VolleyaType.labelMedium)
                        .frame(minWidth: VolleyaTarget.minimum, minHeight: VolleyaTarget.minimum)
                        .contentShape(Rectangle())
                }
                .fixedSize(horizontal: true, vertical: false)
                .disabled(isSubmitting)
            }

            InviteCodeField(text: $codeInput, autoFocus: !typeSize.isAccessibilitySize) { submit(codeInput) }
                .disabled(isSubmitting)
                .onChange(of: codeInput) { _, raw in
                    let formatted = InviteCodeFormatKt.formatInviteInput(raw: raw)
                    if formatted != raw { codeInput = formatted }
                    error = nil
                }

            if let error {
                ErrorBanner(message: error)
            }

            let actions = typeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(spacing: 10)) : AnyLayout(HStackLayout(spacing: 12))
            actions {
                Button("Cancel") { dismiss() }
                    .buttonStyle(SecondaryPillButtonStyle())
                    .disabled(isSubmitting)
                Button {
                    submit(codeInput)
                } label: {
                    HStack(spacing: 8) {
                        if isSubmitting { ProgressView().tint(Volleya.onAccent).controlSize(.small) }
                        Text(isSubmitting ? copy.JOIN_LINKING : copy.JOIN_ANOTHER_SUBMIT)
                    }
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(codeInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isSubmitting)
            }
        }
        .padding(.horizontal, VolleyaGutter.page)
        .padding(.top, 20)
        .padding(.bottom, 16)
        .sizedToContentSheet(defaultHeight: 240)
        .presentationDragIndicator(.visible)
        .presentationBackground(Volleya.bgDialog)
        .interactiveDismissDisabled(isSubmitting)
        .sheet(isPresented: $showQrScanner) {
            QrCodeScannerSheet { raw in
                guard let parsed = InviteCodeFormatKt.parseQrInvitePayload(raw: raw) else {
                    error = copy.JOIN_QR_INVALID
                    return
                }
                codeInput = InviteCodeFormatKt.formatInviteCode(code: parsed)
                submit(parsed)
            }
        }
    }

    private func submit(_ raw: String) {
        guard !isSubmitting else { return }
        guard let normalized = InviteCodeFormatKt.normalizeInviteCode(raw: raw) else {
            error = PlayerInviteCopy.shared.errorMessage(kind: .invalidOrExpired)
            return
        }
        isSubmitting = true
        error = nil
        Task {
            let outcome = await onRedeem(normalized)
            isSubmitting = false
            if let redeemed = outcome.redeemed {
                onLinked(redeemed)
                dismiss()
            } else {
                error = outcome.errorMessage ?? PlayerInviteCopy.shared.errorMessage(kind: .unknown)
            }
        }
    }
}
