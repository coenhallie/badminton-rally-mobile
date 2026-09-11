import AVFoundation
import Shared
import SwiftUI

/// Where the playhead is and how long the media is, in milliseconds. Duration is
/// zero until the player knows it, which is what makes `fraction` safe to read
/// before the first frame decodes.
///
/// Port of androidApp's `PlaybackPosition`.
struct PlaybackPosition: Equatable {
    var positionMs: Int64 = 0
    var durationMs: Int64 = 0

    var fraction: Double {
        durationMs > 0 ? min(max(Double(positionMs) / Double(durationMs), 0), 1) : 0
    }
}

/// The video on the mock's card: rounded, in the page gutter, with the timecode
/// chip top left, the speed chip top right, and the progress bar along the bottom
/// edge, which also scrubs.
///
/// AVKit's own controls are off. Its play button and time bar would sit on top of
/// the scrub bar and the chips, and the transport under the card owns playback
/// anyway - the same reason Android sets `useController = false`.
///
/// `aspectRatio` is the video's own when the caller knows it; otherwise it is
/// read from the player once the first frame decodes, with 16:9 until then.
/// Portrait video gets a square card and sits pillarboxed in it rather than a
/// card taller than the screen.
///
/// The frame pinches to zoom and pans once zoomed, up to `VideoZoom`'s limit; a
/// double tap zooms in, or out again. The video and the `overlay` scale as one
/// layer, which is the whole point of doing it here rather than leaving it to
/// AVKit: the skeleton view draws its pose by letterbox arithmetic against the
/// box it is handed, so a video that scales without the overlay leaves the
/// drawing at the old size over a body that has moved.
///
/// Port of androidApp's `VideoCard.kt`, including its pinch-to-zoom and pan,
/// which this carried a note about not having ported until it turned out that
/// AVKit's own pinch was filling the gap badly - see `PlayerSurface`.
struct ShuttlVideoCard<Overlay: View, ErrorContent: View>: View {
    let player: AVPlayer?
    let position: PlaybackPosition
    let speed: Float
    let onSpeedTap: () -> Void
    var aspectRatio: Double? = nil
    var onSeek: ((Double) -> Void)? = nil
    @ViewBuilder var overlay: Overlay
    @ViewBuilder var errorContent: ErrorContent

    /// Non-zero only once the first frame has decoded, so the card opens at 16:9
    /// and settles rather than jumping from nothing.
    @State private var measured: Double? = nil

    /// Pinch, pan and double tap. The video and the overlay scale together as
    /// one layer - see the body - because the overlay positions itself by
    /// letterbox arithmetic against the box it is handed, so a frame that
    /// scales without it leaves the drawing behind on a body that has moved.
    @State private var zoom = VideoZoom()

    private var ratio: Double {
        // Never below 1: a portrait video in a card of its own ratio would be
        // taller than the screen. It gets a square card and pillarboxes.
        max(aspectRatio ?? measured ?? (16.0 / 9.0), 1)
    }

    var body: some View {
        GeometryReader { proxy in
            ZStack {
                Color.black
                // The frame and whatever is drawn over it scale as ONE layer.
                // Splitting them is the bug this exists to prevent: the skeleton
                // is positioned by letterbox arithmetic against the box it is
                // given, so a video that scales without it leaves the drawing
                // sitting at the old size over a body that has moved.
                ZStack {
                    PlayerSurface(player: player)
                    overlay
                }
                .scaleEffect(zoom.scale)
                .offset(x: zoom.offset.width, y: zoom.offset.height)
                // Chips, scrub bar and the error message stay outside the zoom
                // layer. They are chrome about the video, not part of the
                // picture, and Android keeps them outside its own layer too.
                chips
                scrubBar
                errorContent
            }
            .contentShape(Rectangle())
            .gesture(zoomGesture(in: proxy.size))
            .simultaneousGesture(panGesture(in: proxy.size))
            .onTapGesture(count: 2) { zoom.toggle(in: proxy.size) }
        }
        .aspectRatio(ratio, contentMode: .fit)
        .frame(maxWidth: .infinity)
        .clipShape(RoundedRectangle(cornerRadius: ShuttlRadius.large))
        .padding(.horizontal, CardMetrics.gutter)
        .task(id: playerIdentity) { await trackPresentationSize() }
        // An offset computed for one size is nonsense at another, and the card
        // changes size on rotation and on entering fullscreen.
        .onChange(of: ratio) { _, _ in zoom.reset() }
    }

    private func zoomGesture(in size: CGSize) -> some Gesture {
        MagnifyGesture()
            .onChanged { value in zoom.magnify(by: value.magnification, in: size) }
            .onEnded { _ in zoom.settle() }
    }

    /// A one-finger drag pans only once zoomed. At 1x the card has nothing to
    /// pan, and swallowing the drag there would take it from the scrub bar.
    private func panGesture(in size: CGSize) -> some Gesture {
        DragGesture()
            .onChanged { value in zoom.pan(to: value.translation, in: size) }
            .onEnded { _ in zoom.settle() }
    }

    private var chips: some View {
        VStack {
            HStack {
                OverlayChip(text: LocalVideoLogic.formatDuration(ms: position.positionMs))
                Spacer()
                OverlayChip(
                    text: PlaybackOptions.shared.formatSpeed(speed: speed),
                    tint: ShuttlVideoOverlay.accentText,
                    action: onSpeedTap,
                    accessibilityLabel: "Playback settings, speed "
                        + PlaybackOptions.shared.formatSpeed(speed: speed)
                )
            }
            Spacer()
        }
        .padding(CardMetrics.chipInset)
    }

    private var scrubBar: some View {
        VStack {
            Spacer()
            ScrubBar(fraction: position.fraction, onSeek: onSeek)
        }
    }

    /// Identity, not the object: `ClipDetailView` re-signs its clip on a playback
    /// failure and hands back a different `AVPlayer`, and an observer keyed on
    /// anything coarser would keep reading the old one.
    private var playerIdentity: ObjectIdentifier? {
        player.map(ObjectIdentifier.init)
    }

    /// `presentationSize` is zero until the first frame decodes, so it is polled
    /// alongside the rest rather than read once. Cheap: it settles on the first
    /// non-zero value and the loop ends there.
    private func trackPresentationSize() async {
        guard aspectRatio == nil else { return }
        measured = nil
        guard let player else { return }
        while !Task.isCancelled {
            if let item = player.currentItem {
                let size = item.presentationSize
                if size.width > 0 && size.height > 0 {
                    measured = Double(size.width / size.height)
                    return
                }
            }
            try? await Task.sleep(for: .milliseconds(100))
        }
    }

}

/// Pinch-to-zoom, pan and double-tap state for the card.
///
/// Port of the three `remember`ed values and the `clamped` helper in
/// androidApp's `VideoCard.kt`, with the same limits, so a coach who zooms on a
/// phone and on an iPad-sized simulator gets the same frame either way. Holding
/// it in one type rather than in three `@State` properties is what lets the
/// clamping stay next to the numbers it clamps: an offset is only meaningful
/// against the scale it was computed at, and the two are changed together on
/// every gesture.
@Observable
final class VideoZoom {
    private(set) var scale: CGFloat = 1
    private(set) var offset: CGSize = .zero

    /// The scale a gesture started from, so a magnification that reports its
    /// change relative to the gesture's own start does not compound.
    private var gestureStart: CGFloat = 1
    private var offsetStart: CGSize = .zero

    var isZoomed: Bool { scale > 1 }

    func magnify(by magnification: CGFloat, in size: CGSize) {
        let next = min(max(gestureStart * magnification, 1), Self.maxZoom)
        // The offset scales with the zoom for the same reason Android's does:
        // the point under the fingers should stay under them, and an offset
        // computed at one scale points somewhere else at another.
        offset = Self.clamped(offsetStart.scaled(by: next / gestureStart), at: next, in: size)
        scale = next
    }

    func pan(to translation: CGSize, in size: CGSize) {
        // At 1x there is nothing to pan, and swallowing the drag here would
        // take it from the scrub bar underneath.
        guard isZoomed else { return }
        let candidate = CGSize(
            width: offsetStart.width + translation.width,
            height: offsetStart.height + translation.height
        )
        offset = Self.clamped(candidate, at: scale, in: size)
    }

    /// A double tap zooms in, or back out if already zoomed. Deliberately not
    /// zooming on the tapped point: SwiftUI's tap gesture reports no location,
    /// and Android's own double tap centres too once it clamps.
    func toggle(in size: CGSize) {
        if isZoomed {
            reset()
        } else {
            scale = Self.doubleTapZoom
            offset = .zero
            settle()
        }
    }

    func reset() {
        scale = 1
        offset = .zero
        settle()
    }

    /// Anchors the next gesture to where this one left off.
    func settle() {
        gestureStart = scale
        offsetStart = offset
    }

    /// How far the frame may be pushed before its own edge would come inside
    /// the card, which is what stops a pan from revealing the black behind it.
    private static func clamped(_ candidate: CGSize, at scale: CGFloat, in size: CGSize) -> CGSize {
        let maxX = size.width * (scale - 1) / 2
        let maxY = size.height * (scale - 1) / 2
        return CGSize(
            width: min(max(candidate.width, -maxX), maxX),
            height: min(max(candidate.height, -maxY), maxY)
        )
    }

    /// Both numbers are androidApp's, from `VideoCard.kt`.
    private static let maxZoom: CGFloat = 5
    private static let doubleTapZoom: CGFloat = 2.5
}

private extension CGSize {
    func scaled(by factor: CGFloat) -> CGSize {
        CGSize(width: width * factor, height: height * factor)
    }
}

/// Mirrors the mock's own numbers. File-scope rather than nested in the card:
/// `ShuttlVideoCard` is generic over its overlay, and a generic type cannot hold
/// a static stored property.
private enum CardMetrics {
    /// The page gutter the mock lays the card in.
    static let gutter: CGFloat = 24
    static let chipInset: CGFloat = 12
}

extension ShuttlVideoCard where Overlay == EmptyView, ErrorContent == EmptyView {
    init(
        player: AVPlayer?,
        position: PlaybackPosition,
        speed: Float,
        onSpeedTap: @escaping () -> Void,
        aspectRatio: Double? = nil,
        onSeek: ((Double) -> Void)? = nil
    ) {
        self.init(
            player: player,
            position: position,
            speed: speed,
            onSpeedTap: onSpeedTap,
            aspectRatio: aspectRatio,
            onSeek: onSeek,
            overlay: { EmptyView() },
            errorContent: { EmptyView() }
        )
    }
}

/// The three-point progress bar, with a touch strip eight times taller so it can
/// be scrubbed. While a finger is down the bar follows the finger and the seek
/// lands on release; a tap seeks straight away.
private struct ScrubBar: View {
    let fraction: Double
    let onSeek: ((Double) -> Void)?

    @State private var dragging = false
    @State private var dragFraction: Double = 0

    var body: some View {
        GeometryReader { proxy in
            let shown = dragging ? dragFraction : fraction
            ZStack(alignment: .bottomLeading) {
                // The strip is transparent and only there to be touched; the bar
                // it carries is the three points the mock draws.
                Color.clear.contentShape(Rectangle())
                Rectangle()
                    .fill(ShuttlVideoOverlay.track)
                    .frame(height: ScrubMetrics.barHeight)
                Rectangle()
                    .fill(ShuttlVideoOverlay.progress)
                    .frame(width: proxy.size.width * shown, height: ScrubMetrics.barHeight)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
            .gesture(seekGesture(width: proxy.size.width))
        }
        .frame(height: ScrubMetrics.touchHeight)
        .allowsHitTesting(onSeek != nil)
    }

    private func seekGesture(width: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { value in
                guard width > 0 else { return }
                dragging = true
                dragFraction = min(max(Double(value.location.x / width), 0), 1)
            }
            .onEnded { value in
                guard width > 0 else { return }
                let target = min(max(Double(value.location.x / width), 0), 1)
                dragging = false
                onSeek?(target)
            }
    }

    private enum ScrubMetrics {
        static let barHeight: CGFloat = 3
        static let touchHeight: CGFloat = 24
    }
}

/// A small pill over the video: the mock's `rgba(11,12,13,.7)` scrim with an 11pt
/// label. Port of androidApp's `OverlayChip`.
private struct OverlayChip: View {
    let text: String
    var tint: Color = ShuttlVideoOverlay.text
    var action: (() -> Void)? = nil
    var accessibilityLabel: String? = nil

    var body: some View {
        let label = Text(text)
            .shuttlType(ShuttlType.labelSmall)
            .foregroundStyle(tint)
            .padding(.horizontal, 9)
            .padding(.vertical, 5)
            .background(ShuttlVideoOverlay.scrim)
            .clipShape(Capsule())

        if let action {
            Button(action: action) { label }
                .buttonStyle(.plain)
                .accessibilityLabel(accessibilityLabel ?? text)
        } else {
            label.accessibilityLabel(accessibilityLabel ?? text)
        }
    }
}

/// The colours drawn ON the video, which is always dark whatever the app's theme
/// is - so these are the dark palette's values in both themes rather than tokens
/// that flip. Mirrors androidApp's `ShuttlVideoOverlay`.
enum ShuttlVideoOverlay {
    /// 70% of the dark page colour, the mock's own `rgba(11,12,13,.7)`.
    static let scrim = Color(rgb: ShuttlPalette.bg.dark).opacity(0.7)
    static let text = Color(rgb: ShuttlPalette.text.dark)
    static let accentText = Color(rgb: ShuttlPalette.accentDark.dark)
    /// The unfilled part of the progress bar: the mock's `rgba(255,255,255,.12)`.
    static let track = Color.white.opacity(0.12)
    static let progress = Color(rgb: ShuttlPalette.accent.dark)
}
