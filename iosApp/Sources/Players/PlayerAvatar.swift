import SwiftUI
import Shared

/// A player's initials on a disc in the home side's colour, `rowSize` on a
/// Players row and in a player's page title. Hidden from VoiceOver, since the
/// name is always beside it.
///
/// The letters scale with the disc rather than with the text size (the mock's
/// 15 on 40, 21 on 60): two letters at a large text size would overrun a disc
/// whose size is fixed. Mirrors androidApp's PlayerAvatar.kt.
struct PlayerAvatar: View {
    /// A player's row, and their page's title row.
    static let rowSize: CGFloat = 40

    let name: String
    let size: CGFloat

    var body: some View {
        Text(PlayerKt.initials(name: name))
            .volleyaFixedType(letters)
            .foregroundStyle(Volleya.playerInitials)
            .lineLimit(1)
            .frame(width: size, height: size)
            .background(Volleya.sideHome, in: Circle())
            .accessibilityHidden(true)
    }

    /// titleMedium's face in bold, at the mock's letter size for this disc.
    private var letters: VolleyaType.Role {
        VolleyaType.Role(
            name: "playerAvatar",
            size: size * Self.lettersPerDisc,
            weight: .bold,
            trackingEm: VolleyaType.titleMedium.trackingEm,
            lineHeightMultiple: 1
        )
    }

    /// The mock's letter size against its disc: 15 on 40, 21 on 60.
    private static let lettersPerDisc: CGFloat = 0.36
}
