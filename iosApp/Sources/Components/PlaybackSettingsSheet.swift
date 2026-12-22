import Shared
import SwiftUI

/// The playback sheet: speed and skip interval as chips, both writing the shared
/// preference so a choice made on any player is the one every player uses next.
///
/// Lived inside `PlaybackControlBar.swift` until that file was replaced by
/// `VolleyaTransportBar`. It is reached from the gear on the video card, from the
/// speed readout at the end of the transport row, and from holding either skip pill.
struct PlaybackSettingsSheet: View {
    let skipSeconds: Int
    let speed: Float
    let onSkipSeconds: (Int) -> Void
    let onSpeed: (Float) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize

    /// The detent follows the measured content instead of a fixed height: the
    /// chip rows wrap, so how tall the sheet needs to be depends on the text
    /// size. This is only the estimate the sheet opens at; the first layout
    /// replaces it with the real height.
    @State private var contentHeight: CGFloat = 300

    // A floating sheet can scale its content down. Leave enough room for
    // the visible touch targets to stay at least 44pt after that transform.
    private static let controlSize: CGFloat = 48

    private var speedOptions: [Float] {
        PlaybackOptions.shared.speedOptions.map { $0.floatValue }
    }
    private var skipOptions: [Int] {
        PlaybackOptions.shared.skipSecondsOptions.map { $0.intValue }
    }

    var body: some View {
        if Courtside.enabled {
            options.presentationBackground(Courtside.surface)
        } else {
            options
        }
    }

    private var options: some View {
        // Scrolls only when the content outgrows the detent, which the system
        // caps at the screen height: at the largest text sizes the wrapped rows
        // can be taller than that, and clipping them would hide the chips.
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack(spacing: 8) {
                    if Courtside.enabled && !typeSize.isAccessibilitySize {
                        CourtsideGlyph(symbol: "slider.horizontal.3")
                    }
                    Text("Playback")
                        .volleyaType(VolleyaType.headlineMedium)
                        .foregroundStyle(Volleya.textHeading)
                        .lineLimit(1).minimumScaleFactor(0.72)
                        .accessibilityAddTraits(.isHeader)
                    Spacer(minLength: 0)
                    Button { dismiss() } label: {
                        Group {
                            if typeSize.isAccessibilitySize {
                                Image(systemName: "xmark")
                                    .volleyaFixedType(VolleyaType.titleLarge)
                            } else {
                                Text("Done")
                            }
                        }
                        .frame(minWidth: Self.controlSize, minHeight: Self.controlSize)
                        .contentShape(Rectangle())
                    }
                    .fixedSize()
                    .accessibilityLabel("Done")
                }

                Text("Speed")
                    .volleyaType(VolleyaType.labelMedium)
                    .foregroundStyle(Volleya.textSecondary)
                ChipFlow(spacing: 6, rowSpacing: 4) {
                    ForEach(speedOptions, id: \.self) { option in
                        chip(
                            label: PlaybackOptions.shared.formatSpeed(speed: option),
                            selected: option == speed
                        ) { onSpeed(option) }
                    }
                }

                Text("Skip interval")
                    .volleyaType(VolleyaType.labelMedium)
                    .foregroundStyle(Volleya.textSecondary)
                ChipFlow(spacing: 6, rowSpacing: 4) {
                    ForEach(skipOptions, id: \.self) { option in
                        chip(label: "\(option)s", selected: option == skipSeconds) {
                            onSkipSeconds(option)
                        }
                    }
                }
            }
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.top, 24)
            .padding(.bottom, 16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                GeometryReader { proxy in
                    Color.clear.onChange(of: proxy.size.height, initial: true) { _, height in
                        contentHeight = height
                    }
                }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(contentHeight)])
    }

    private func chip(label: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .volleyaType(VolleyaType.bodySmall)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(Capsule().fill(selected ? Volleya.accent : (Courtside.enabled ? Volleya.bgRaised : Volleya.bgTertiary)))
                .foregroundStyle(selected ? Volleya.onAccent : Volleya.text)
                .frame(minWidth: Self.controlSize, minHeight: Self.controlSize)
                .contentShape(Rectangle())
        }
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
