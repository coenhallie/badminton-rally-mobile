import AVFoundation
import AVKit
import SwiftUI

/// The video surface for both player screens.
///
/// An `AVPlayerLayer` in a bare `UIView`, not an `AVPlayerViewController`.
/// Everything AVKit's controller offers was already switched off here - its
/// controls, its speed menu - because `ShuttlVideoCard` draws the timecode chip,
/// the speed chip and the scrub bar, and `ShuttlTransportBar` under the card owns
/// playback. What was left was a render surface with one piece of behaviour that
/// could not be switched off: the controller's own pinch, which toggles
/// `videoGravity` between `.resizeAspect` and `.resizeAspectFill`.
///
/// That gesture is why this changed. The card now has a real pinch-to-zoom of its
/// own, and it has to scale the video and whatever is drawn over it as one layer
/// or the skeleton drifts off the player. AVKit's pinch would fight it: two
/// recognizers on the same fingers, one scaling the card's contents and one
/// re-fitting the video inside its own frame, with the overlay able to follow
/// only the first. A layer has no gestures, so there is nothing to fight.
///
/// Nothing is lost by dropping the controller. Picture in Picture and external
/// playback are not used anywhere in this app, which is what made AVKit's
/// remaining features worth nothing here.
///
/// `videoGravity` is `.resizeAspect`: the card imposes the aspect ratio, so the
/// layer letterboxes inside a box that already matches it, and a portrait video
/// pillarboxes in its square card rather than being cropped. It is set once and
/// never changes, which is the property the old controller could not promise.
struct PlayerSurface: UIViewRepresentable {
    /// Optional to match the `VideoPlayer(player:)` signature this replaces:
    /// ClipDetailView has no player until the clip URL is signed.
    let player: AVPlayer?

    func makeUIView(context: Context) -> PlayerLayerView {
        let view = PlayerLayerView()
        view.playerLayer.videoGravity = .resizeAspect
        view.playerLayer.player = player
        return view
    }

    func updateUIView(_ view: PlayerLayerView, context: Context) {
        if view.playerLayer.player !== player {
            view.playerLayer.player = player
        }
    }
}

/// A view whose backing layer IS the player layer, so the layer resizes with the
/// view for free. Sizing a sublayer by hand means doing it again in
/// `layoutSubviews` and getting it wrong during rotation and fullscreen
/// transitions, which is exactly when a video is most visibly misplaced.
final class PlayerLayerView: UIView {
    override static var layerClass: AnyClass { AVPlayerLayer.self }

    var playerLayer: AVPlayerLayer {
        // Safe by construction: `layerClass` above is what makes the backing
        // layer an AVPlayerLayer, and UIKit honours it for the life of the view.
        layer as! AVPlayerLayer
    }
}
