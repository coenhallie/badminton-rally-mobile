import SwiftUI
import Shared

/// Everything Home's overflow menu and the drawer's footer used to hold, in one
/// place: the version line used to be drawn twice. A page pushed from the
/// match list's gear, with a back button. The sign-in screen keeps its own
/// theme toggle; it is outside the signed-in stack.
struct SettingsView: View {
    let rally: RallyApp
    var accountRole: AccountRole = .coach
    var accessModel: PlayerAccessModel? = nil
    var onLinkedCoach: ((RedeemedInvite) -> Void)? = nil

    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var themeMode: ThemeMode
    /// Registered here rather than on HomeView: Labels is pushed from this
    /// page, and a destination belongs on the view that is on screen when it
    /// is pushed, not on one under it.
    @State private var showLabels = false
    @State private var showJoinCoach = false
    @State private var confirmSignOut = false
    @State private var isSigningOut = false
    @State private var signOutError: String? = nil

    init(
        rally: RallyApp,
        accountRole: AccountRole = .coach,
        accessModel: PlayerAccessModel? = nil,
        onLinkedCoach: ((RedeemedInvite) -> Void)? = nil
    ) {
        self.rally = rally
        self.accountRole = accountRole
        self.accessModel = accessModel
        self.onLinkedCoach = onLinkedCoach
        // Seeded from the stored preference, not a fixed .light: the `.task`
        // below only delivers it after the first frame, so a coach in dark
        // theme saw the switch start off and flip on.
        _themeMode = State(initialValue: rally.themePrefs.mode.value)
    }

    var body: some View {
        ScrollView {
            VStack(spacing: VolleyaSpacing.contentGap) {
                card {
                    if accountRole == .coach {
                        destination(
                            HomeCopy.shared.SETTINGS_LABELS, detail: HomeCopy.shared.SETTINGS_LABELS_DETAIL,
                            symbol: "tag", tint: Volleya.analysisGlyph
                        ) { showLabels = true }
                        Divider().overlay(Volleya.border)
                    }
                    if accessModel != nil {
                        destination(
                            PlayerInviteCopy.shared.JOIN_ANOTHER_COACH, detail: PlayerInviteCopy.shared.JOIN_ANOTHER_COACH_DETAIL,
                            symbol: "person.badge.plus", tint: Courtside.violet
                        ) { showJoinCoach = true }
                        Divider().overlay(Volleya.border)
                    }
                    Toggle(isOn: Binding(
                        get: { themeMode == .dark },
                        set: { _ in rally.themePrefs.toggle() }
                    )) {
                        rowLabel(symbol: "moon", tint: Courtside.violet) {
                            Text(HomeCopy.shared.SETTINGS_DARK_THEME)
                                .volleyaType(VolleyaType.titleLarge)
                                .foregroundStyle(Volleya.textHeading)
                        }
                    }
                    .accessibilityLabel(HomeCopy.shared.SETTINGS_DARK_THEME)
                    .tint(Volleya.accent)
                    .settingsRow()
                }
                CourtsideHeading(title: "Account")
                    .padding(.top, 8)
                card {
                    if let email = rally.auth.currentUserEmail() {
                        rowLabel(symbol: "person.crop.circle", tint: Volleya.analysisGlyph) {
                            Text(HomeCopy.shared.SETTINGS_SIGNED_IN_AS)
                                .volleyaType(VolleyaType.bodySmall)
                                .foregroundStyle(Volleya.textSecondary)
                            Text(email)
                                .volleyaType(VolleyaType.bodyLarge)
                                .foregroundStyle(Volleya.textHeading)
                        }
                        .settingsRow()
                        Divider().overlay(Volleya.border)
                    }
                    Button {
                        signOutError = nil
                        confirmSignOut = true
                    } label: {
                        rowLabel(symbol: "rectangle.portrait.and.arrow.right", tint: Volleya.error) {
                            Text(HomeCopy.shared.SETTINGS_SIGN_OUT)
                                .volleyaType(VolleyaType.titleLarge)
                                .foregroundStyle(Volleya.error)
                        }
                        .opacity(isSigningOut ? 0.4 : 1)
                        .settingsRow()
                    }
                    .buttonStyle(.plain)
                    .disabled(isSigningOut)
                }
                if let signOutError {
                    ErrorBanner(message: signOutError)
                }
                Text(versionLabel())
                    .volleyaType(VolleyaType.bodySmall)
                    .foregroundStyle(Volleya.textTertiary)
                    .padding(.top, 6)
            }
            // The page gutter, so each card's edge sits in the column the
            // other pages and Android lay their content in.
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.top, 8)
            .padding(.bottom, 24)
        }
        .background(Volleya.bg)
        .navigationTitle(MatchPageCopy.shared.SETTINGS)
        .navigationBarTitleDisplayMode(.inline)
        .volleyaNavigationBarBackground()
        .toolbar {
            if accountRole == .coach {
                // The chrome indicator, on every bar androidApp puts it on. See
                // `BackgroundWorkAction`.
                ToolbarItem(placement: .topBarTrailing) { BackgroundWorkAction() }
            }
        }
        .navigationDestination(isPresented: $showLabels) {
            LabelsView(rally: rally)
        }
        .sheet(isPresented: $showJoinCoach) {
            if let accessModel {
                RedeemInviteSheet(
                    onRedeem: { await accessModel.redeemExistingCode($0) },
                    onLinked: { redeemed in onLinkedCoach?(redeemed) }
                )
            }
        }
        .alert("Sign out?", isPresented: $confirmSignOut) {
            Button("Cancel", role: .cancel) {}
            Button(HomeCopy.shared.SETTINGS_SIGN_OUT, role: .destructive) {
                signOut()
            }
        } message: {
            Text("You'll need to sign in again to access your cloud matches and labels.")
        }
        .task {
            for await mode in rally.themePrefs.mode { themeMode = mode }
        }
    }

    // A Toggle stacks separate label children. Supply the same single horizontal
    // label as the navigation rows so the switch stays centred on the title.
    private func rowLabel<Content: View>(
        symbol: String, tint: Color, @ViewBuilder content: () -> Content
    ) -> some View {
        HStack(spacing: VolleyaSpacing.contentGap) {
            if !typeSize.isAccessibilitySize {
                CourtsideGlyph(symbol: symbol, tint: tint)
            }
            VStack(alignment: .leading, spacing: VolleyaSpacing.textGap, content: content)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .multilineTextAlignment(.leading)
    }

    private func destination(
        _ title: String, detail: String, symbol: String, tint: Color, action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: VolleyaSpacing.contentGap) {
                rowLabel(symbol: symbol, tint: tint) {
                    Text(title).volleyaType(VolleyaType.titleLarge).foregroundStyle(Volleya.textHeading)
                    Text(detail).volleyaType(VolleyaType.bodySmall).foregroundStyle(Volleya.textSecondary)
                }
                Image(systemName: "chevron.right")
                    .volleyaFixedType(VolleyaType.labelMedium)
                    .foregroundStyle(Volleya.textSecondary)
                    .accessibilityHidden(true)
            }
            .settingsRow()
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
        .accessibilityHint(detail)
    }

    private func signOut() {
        guard !isSigningOut else { return }
        isSigningOut = true
        signOutError = nil
        Task {
            do {
                if let message = try await SwiftInteropKt.signOutOrMessage(rally.auth) {
                    signOutError = message
                }
            } catch {
                signOutError = "Sign-out failed."
            }
            isSigningOut = false
        }
    }

    /// bgSecondary on the page's bg: never bgInput on bgTertiary, one colour in light.
    private func card<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        VStack(spacing: 0) { content() }
            .background(Volleya.bgSecondary, in: RoundedRectangle(cornerRadius: VolleyaRadius.large, style: .continuous))
    }
}

private extension View {
    func settingsRow() -> some View {
        padding(.horizontal, VolleyaSpacing.panel)
            .padding(.vertical, VolleyaSpacing.contentGap)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .contentShape(Rectangle())
    }
}
