import AVFoundation
import os
import Shared
import SwiftUI

/// Keep play centred between the two frame controls. When the skip labels
/// and speed cannot fit around them, move those three controls together.
/// Both platforms use the text measurements in TransportRowLayout.fit.
struct VolleyaTransportBar: View {
    let player: AVPlayer
    let prefs: PlaybackPreferenceRepository
    /// Steps whole frames. The caller owns it because only it knows the media's
    /// frame rate (`FrameStepMath`).
    let step: (Int64) -> Void
    /// Opens the playback sheet. Owned by the caller so the card's settings chip and
    /// these pills open one sheet rather than two.
    let onSettings: () -> Void
    /// True in fullscreen, where the row sits on the frame rather than on the page:
    /// the readout has no surface of its own, so it is lettered for the video.
    var overVideo = false

    @State private var skipSeconds = Int(PlaybackOptions.shared.DEFAULT_SKIP_SECONDS)
    @State private var playing = false
    @State private var speed = PlaybackOptions.shared.DEFAULT_SPEED
    @State private var width: CGFloat = 0
    /// The text size the row is drawn at, which the measurement follows: the
    /// environment's, not the app-wide setting, so a row under a size override
    /// measures what it draws. Reading it also re-runs `metrics` when the size
    /// changes, which nothing else did with the width unchanged: a row laid out
    /// at an accessibility size kept those metrics back at the default size,
    /// its skip pills empty. The same measurement as `VolleyaPillTabs`.
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private struct TextWidthKey: Hashable {
        let text: String
        let fontName: String
        let size: CGFloat
        let kerning: CGFloat
        let dynamicTypeSize: DynamicTypeSize
    }

    private static let textWidthCache = OSAllocatedUnfairLock<[TextWidthKey: CGFloat]>(initialState: [:])
    private static let readoutWidthCache = OSAllocatedUnfairLock<[DynamicTypeSize: CGFloat]>(initialState: [:])

    /// Measured, not guessed, so a larger text size costs the row a step rather
    /// than clipping a label. `.custom(_:size:)` scales with Dynamic Type relative
    /// to the body style, so the measurement does too, at `dynamicTypeSize`.
    /// Cached by label, role and `dynamicTypeSize` to avoid repeated CoreText
    /// layout calls on redraw.
    private static func textWidth(
        _ text: String, _ role: VolleyaType.Role, _ dynamicTypeSize: DynamicTypeSize
    ) -> CGFloat {
        let key = TextWidthKey(
            text: text,
            fontName: role.weight.rawValue,
            size: role.size,
            kerning: role.kerning,
            dynamicTypeSize: dynamicTypeSize
        )
        if let cached = textWidthCache.withLock({ $0[key] }) {
            return cached
        }
        let traits = UITraitCollection(preferredContentSizeCategory: UIContentSizeCategory(dynamicTypeSize))
        let size = UIFontMetrics(forTextStyle: .body).scaledValue(for: role.size, compatibleWith: traits)
        let font = UIFont(name: role.weight.rawValue, size: size) ?? .systemFont(ofSize: size)
        let width = ceil((text as NSString).size(withAttributes: [.font: font, .kern: role.kerning]).width)
        textWidthCache.withLock { $0[key] = width }
        return width
    }

    private static func maxReadoutWidth(_ dynamicTypeSize: DynamicTypeSize) -> CGFloat {
        if let cached = readoutWidthCache.withLock({ $0[dynamicTypeSize] }) {
            return cached
        }
        // The widest the readout gets, not what it says now: the row must not
        // re-space itself when the speed changes.
        let width = PlaybackOptions.shared.speedOptions
            .map { textWidth(PlaybackOptions.shared.formatSpeed(speed: $0.floatValue), VolleyaType.labelMedium, dynamicTypeSize) }
            .max() ?? 0
        readoutWidthCache.withLock { $0[dynamicTypeSize] = width }
        return width
    }

    private var metrics: TransportRowMetrics {
        let layout = TransportRowLayout.shared
        func pill(_ forward: Bool, _ icons: Bool) -> CGFloat {
            Self.textWidth(
                layout.pillLabel(skipSeconds: Int32(skipSeconds), forward: forward, showPillIcons: icons),
                VolleyaType.bodySmall,
                dynamicTypeSize
            )
        }
        let readout = Self.maxReadoutWidth(dynamicTypeSize)
        return layout.fit(
            availableWidth: Float(width),
            readoutWidth: Float(readout),
            pillLabelWidth: Float(pill(true, true)),
            signedPillLabelWidth: Float(max(pill(true, false), pill(false, false)))
        )
    }

    var body: some View {
        let metrics = metrics
        Group {
            if metrics.stacked && width > 0 {
                VStack(spacing: 6) {
                    HStack(spacing: 12) { frameControls }
                    HStack(spacing: 8) {
                        skipButton(forward: false, metrics: metrics)
                        speedButton(metrics)
                        skipButton(forward: true, metrics: metrics)
                    }
                    .padding(.horizontal, 8)
                }
            } else {
                HStack(spacing: CGFloat(metrics.gap)) {
                    skipButton(forward: false, metrics: metrics)
                    frameControls
                    skipButton(forward: true, metrics: metrics)
                }
                .padding(.horizontal, CGFloat(metrics.gutter))
                .frame(maxWidth: .infinity)
                .overlay(alignment: .trailing) { speedButton(metrics) }
            }
        }
        .frame(maxWidth: .infinity)
        .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { width = $0 }
        .task {
            for await value in prefs.skipSeconds {
                skipSeconds = value.intValue
            }
        }
        .task {
            for await value in prefs.speed {
                speed = value.floatValue
            }
        }
        .task(id: ObjectIdentifier(player)) { await trackPlaying() }
    }

    /// `rate` rather than `timeControlStatus`: the latter reports `.playing`
    /// while a seek settles, which would flip the glyph to a pause during frame
    /// stepping. Observed via KVO instead of a polling timer so updates land
    /// immediately with zero background wakeups.
    private func trackPlaying() async {
        let initialPlaying = player.rate != 0
        if initialPlaying != playing { playing = initialPlaying }
        let stream = AsyncStream<Bool> { continuation in
            let observation = player.observe(\.rate, options: [.new]) { observed, _ in
                Task { @MainActor in
                    continuation.yield(observed.rate != 0)
                }
            }
            continuation.onTermination = { _ in
                Task { @MainActor in
                    observation.invalidate()
                }
            }
            Task { @MainActor in
                continuation.yield(player.rate != 0)
            }
        }
        for await now in stream {
            if now != playing { playing = now }
        }
    }

    private func skipButton(forward: Bool, metrics: TransportRowMetrics) -> some View {
        SkipPill(
            symbol: forward ? "chevron.right.2" : "chevron.left.2",
            label: TransportRowLayout.shared.pillLabel(
                skipSeconds: Int32(skipSeconds), forward: forward, showPillIcons: metrics.showPillIcons
            ),
            metrics: metrics,
            iconFirst: !forward,
            accessibilityLabel: forward ? "Skip forward \(skipSeconds) seconds" : "Skip back \(skipSeconds) seconds",
            onTap: { skip(forward ? 1 : -1) },
            onHold: onSettings
        )
        .background(overlayFill, in: Capsule())
    }

    private var overlayFill: Color { overVideo ? VolleyaVideoOverlay.scrim : .clear }

    private func speedButton(_ metrics: TransportRowMetrics) -> some View {
        Button(action: onSettings) {
            Text(PlaybackOptions.shared.formatSpeed(speed: speed))
                .volleyaType(VolleyaType.labelMedium)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .foregroundStyle(overVideo ? VolleyaVideoOverlay.text : Volleya.textSecondary)
                .frame(width: max(VolleyaTarget.minimum, CGFloat(metrics.gutter)), height: Metrics.buttonSize)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .background(overlayFill, in: Capsule())
        .accessibilityLabel("Speed \(PlaybackOptions.shared.formatSpeed(speed: speed))")
        .accessibilityHint("Opens playback settings")
    }

    @ViewBuilder private var frameControls: some View {
        RoundTransportButton(
            symbol: "backward.frame.fill",
            accessibilityLabel: "Previous frame",
            onTap: {
                pauseIfPlaying()
                step(-1)
            },
            onHoldActivate: { pauseIfPlaying() },
            onHoldTick: { step(-3) }
        )
        .background(overlayFill, in: Circle())
        RoundTransportButton(
            symbol: playing ? "pause.fill" : "play.fill",
            accessibilityLabel: playing ? "Pause" : "Play",
            accent: true,
            size: Metrics.playSize,
            onTap: togglePlay
        )
        RoundTransportButton(
            symbol: "forward.frame.fill",
            accessibilityLabel: "Next frame",
            onTap: {
                pauseIfPlaying()
                step(1)
            },
            onHoldActivate: { player.play() },
            onRelease: { pauseIfPlaying() }
        )
        .background(overlayFill, in: Circle())
    }

    private func pauseIfPlaying() {
        if player.rate != 0 { player.pause() }
    }

    private func togglePlay() {
        if player.rate != 0 {
            player.pause()
            return
        }
        // At the end, play means from the start; otherwise `play()` sits on the
        // last frame and does nothing. Android argues the same way.
        if let item = player.currentItem,
           item.duration.isNumeric,
           CMTimeGetSeconds(item.currentTime()) >= CMTimeGetSeconds(item.duration) - 0.05 {
            player.seek(to: .zero)
        }
        player.play()
    }

    private func skip(_ direction: Int) {
        let current = player.currentTime()
        let position = current.isNumeric ? Int64(CMTimeGetSeconds(current) * 1000) : 0
        let durationTime = player.currentItem?.duration
        // A non-positive duration tells SkipMath "unknown", which is what an
        // indefinite CMTime means here - do not clamp the skip against it.
        let duration = (durationTime?.isNumeric == true)
            ? Int64(CMTimeGetSeconds(durationTime!) * 1000)
            : -1
        let target = SkipMath.shared.targetMs(
            positionMs: position,
            deltaSeconds: Int32(direction * skipSeconds),
            durationMs: duration
        )
        player.seek(
            to: CMTime(value: target, timescale: 1000),
            toleranceBefore: .zero,
            toleranceAfter: .zero
        )
    }

    /// Mirrors androidApp's `TransportBar.kt` number for number.
    fileprivate enum Metrics {
        static let buttonSize: CGFloat = 48
        static let playSize: CGFloat = 60
        static let glyph: CGFloat = 14
        static let accentGlyph: CGFloat = 18
        static let pillGap: CGFloat = 6
    }
}

/// A 48pt pill with a double chevron and the skip interval, lettered in the
/// secondary text colour. On a narrow screen `metrics` takes the chevron away and
/// the direction is carried by the sign: "-10s" and "+10s".
private struct SkipPill: View {
    let symbol: String
    let label: String
    let metrics: TransportRowMetrics
    let iconFirst: Bool
    let accessibilityLabel: String
    let onTap: () -> Void
    let onHold: () -> Void

    var body: some View {
        TransportSurface(shape: Capsule(), accent: false, onTap: onTap, onHoldActivate: onHold) {
            HStack(spacing: VolleyaTransportBar.Metrics.pillGap) {
                if iconFirst && metrics.showPillIcons { glyph }
                Text(label)
                    .volleyaType(VolleyaType.bodySmall)
                    .foregroundStyle(Volleya.textSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                if !iconFirst && metrics.showPillIcons { glyph }
            }
            .padding(.horizontal, CGFloat(metrics.pillPadding))
            .frame(minWidth: VolleyaTarget.minimum, minHeight: VolleyaTransportBar.Metrics.buttonSize)
        }
        .accessibilityLabel(accessibilityLabel)
    }

    private var glyph: some View {
        Image(systemName: symbol)
            .font(.system(size: VolleyaTransportBar.Metrics.glyph, weight: .semibold))
            .foregroundStyle(Volleya.textSecondary)
    }
}

/// A circle: 48pt on the card colour, or 60pt in the accent for play/pause.
private struct RoundTransportButton: View {
    let symbol: String
    let accessibilityLabel: String
    var accent: Bool = false
    var size: CGFloat = VolleyaTransportBar.Metrics.buttonSize
    var onTap: () -> Void = {}
    var onHoldActivate: () -> Void = {}
    var onHoldTick: (() -> Void)? = nil
    var onRelease: () -> Void = {}

    var body: some View {
        TransportSurface(
            shape: Circle(),
            accent: accent,
            onTap: onTap,
            onHoldActivate: onHoldActivate,
            onHoldTick: onHoldTick,
            onRelease: onRelease
        ) {
            Image(systemName: symbol)
                .font(.system(
                    size: accent
                        ? VolleyaTransportBar.Metrics.accentGlyph
                        : VolleyaTransportBar.Metrics.glyph,
                    weight: .semibold
                ))
                .foregroundStyle(accent ? Volleya.onAccent : Volleya.text)
                .frame(width: size, height: size)
        }
        .accessibilityLabel(accessibilityLabel)
    }
}

/// The press behaviour every transport control shares: a tap that fires on
/// release (cancelling cleanly if the finger drifts into a scroll), a hold
/// that activates once after a delay, and an optional tick that repeats
/// afterwards.
private struct TransportSurface<S: Shape, Content: View>: View {
    let shape: S
    let accent: Bool
    var onTap: () -> Void = {}
    var onHoldActivate: () -> Void = {}
    var onHoldTick: (() -> Void)? = nil
    var onRelease: () -> Void = {}
    var holdActivationDelay: Duration = .milliseconds(400)
    var holdTickPeriod: Duration = .milliseconds(100)
    @ViewBuilder var content: Content

    @State private var pressed = false
    @State private var holdActivated = false
    @State private var dragCancelled = false
    @State private var holdTask: Task<Void, Never>? = nil
    @GestureState private var gestureActive = false

    private static var dragCancelDistance: CGFloat { 12 }

    var body: some View {
        content
            .background(fill)
            .clipShape(shape)
            .contentShape(shape)
            // A gesture-driven view, not a `Button`, because a hold has to be
            // told apart from a tap with custom activation delay and repeat
            // ticks - which `Button` does not offer. That costs the traits a
            // Button would have carried, so they are added back by hand: without
            // them VoiceOver announces these as plain images and never says
            // "button".
            .accessibilityElement(children: .ignore)
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { onTap() }
            .simultaneousGesture(
                DragGesture(minimumDistance: 0)
                    .updating($gestureActive) { _, active, _ in active = true }
                    .onChanged { value in
                        let moved = hypot(value.translation.width, value.translation.height)
                        if !pressed {
                            guard !dragCancelled else { return }
                            if moved > Self.dragCancelDistance {
                                dragCancelled = true
                                return
                            }
                            pressed = true
                            holdActivated = false
                            holdTask = Task {
                                try? await Task.sleep(for: holdActivationDelay)
                                guard !Task.isCancelled else { return }
                                holdActivated = true
                                onHoldActivate()
                                guard let tick = onHoldTick else { return }
                                while !Task.isCancelled {
                                    tick()
                                    try? await Task.sleep(for: holdTickPeriod)
                                }
                            }
                        } else if !holdActivated && moved > Self.dragCancelDistance {
                            dragCancelled = true
                            endPress(fireTap: false)
                        }
                    }
                    .onEnded { _ in endPress(fireTap: true) }
            )
            .onChange(of: gestureActive) { _, active in
                if !active { endPress(fireTap: false) }
            }
            .onDisappear { endPress(fireTap: false) }
    }

    private var fill: Color {
        if accent { return pressed ? Volleya.accentDark : Volleya.accent }
        if Courtside.enabled { return pressed ? Volleya.text.opacity(0.14) : .clear }
        return pressed ? Volleya.bgTertiary : Volleya.bgSecondary
    }

    private func endPress(fireTap: Bool = false) {
        holdTask?.cancel()
        holdTask = nil
        let wasCancelled = dragCancelled
        if fireTap || !gestureActive { dragCancelled = false }
        guard pressed else { return }
        let wasHeld = holdActivated
        pressed = false
        holdActivated = false
        if wasHeld {
            onRelease()
        } else if fireTap && !wasCancelled {
            onTap()
        }
    }
}
