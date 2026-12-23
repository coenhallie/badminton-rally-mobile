import AVKit
import Foundation
import Shared

@Observable @MainActor
final class ClipDetailModel {
    let rally: RallyApp
    let clipId: String
    private(set) var isLoading = true
    private(set) var clip: RallyClip? = nil
    /// Header label: the clip's own title if the user renamed it, otherwise its
    /// rally number. Resolved here rather than in the view because it needs the
    /// sibling clips to tell a per-clip rename from the shared match name.
    private(set) var displayTitle: String? = nil
    private(set) var annotations: [RallyAnnotation] = []
    private(set) var player: AVPlayer? = nil
    private(set) var isOwner = false
    var labels: [AnnotationLabel] = []
    var error: String? = nil
    var actionError: String? = nil
    private var resignAttempts = 0
    private var statusObservation: NSKeyValueObservation?
    private var fps: Float = 0

    /// Sends one note: its row once the server has it, or the sentence saying why not.
    typealias SendNote = (Float, String, AnnotationLabel?) async -> (row: RallyAnnotation?, problem: String?)
    private let sendNote: SendNote

    /// `isOwner` and `sendNote` are for tests, which have no server to load a clip
    /// from or to send a note to.
    init(rally: RallyApp, clipId: String, isOwner: Bool = false, sendNote: SendNote? = nil) {
        self.rally = rally
        self.clipId = clipId
        self.isOwner = isOwner
        self.sendNote = sendNote ?? { seconds, body, label in
            guard let outcome = try? await SwiftInteropKt.addAnnotationForSwift(
                rally.annotations, clipId: clipId, timestampSeconds: seconds, body: body, label: label
            ) else { return (nil, "Couldn't add note") }
            return (outcome.annotation, outcome.errorMessage)
        }
    }

    func load() async {
        isLoading = true
        error = nil
        // Cache first, then one refresh — mirrors ClipDetailViewModel.load().
        var found = try? await firstCachedClip()
        if found == nil {
            do {
                try await rally.clips.refresh()
                found = try? await firstCachedClip()
            } catch {
                self.error = Self.friendlyLoadError(error)
            }
        }
        guard let clip = found else {
            if error == nil { error = "Clip not found" }
            isLoading = false
            return
        }
        self.clip = clip
        isOwner = clip.ownerId == rally.auth.currentUserId()
        // Siblings tell a per-clip rename apart from the match name that the
        // web app stamps onto every clip of the video.
        let siblings = ((try? await firstCachedClips()) ?? [])
            .filter { $0.videoId == clip.videoId }
        displayTitle = clipRowTitle(
            ClipInfo(clip),
            matchTitle: matchTitle(of: siblings.map(ClipInfo.init))
        )

        if let rows = try? await rally.annotations.list(clipId: clipId) {
            annotations = rows   // server-sorted by timestamp ascending
        } else {
            actionError = "Couldn't load notes"
        }
        await sign(clip: clip)
        isLoading = false
    }

    /// Streams the clip-scoped subset of labels for the picker and the badge
    /// lookup. Runs for the lifetime of the screen (call once from a detached
    /// `.task`); `rally.labels` is a singleton, so this just mirrors its
    /// current value.
    func observeLabels() async {
        for await ls in rally.labels.clipLabels {
            labels = ls
        }
    }

    /// Kicks a real load off the network so a stale or empty cache catches up.
    /// Errors are swallowed here: the cached/streamed value above still renders.
    func refreshLabels() async {
        _ = try? await rally.labels.refreshLabelsOrMessage()
    }

    /// Re-sign the URL (used by load and by the manual Retry on player failure).
    func sign(clip: RallyClip) async {
        statusObservation?.invalidate()
        player?.pause()
        do {
            let signed = try await rally.media.signedClipUrl(clip: clip)
            if let url = URL(string: signed) {
                let newPlayer = AVPlayer(url: url)
                player = newPlayer
                observeFailure(of: newPlayer)
                Task { [weak self] in
                    await self?.loadFps(from: newPlayer)
                }
            } else {
                error = "Couldn't load video"
            }
        } catch {
            self.error = "Couldn't sign clip URL"
        }
    }

    private func observeFailure(of player: AVPlayer) {
        statusObservation = player.currentItem?.observe(\.status, options: [.new]) { [weak self] item, _ in
            guard item.status == .failed else { return }
            Task { @MainActor [weak self] in
                await self?.handlePlayerFailure()
            }
        }
    }

    private func handlePlayerFailure() async {
        guard let clip else { return }
        if resignAttempts >= 1 {
            error = "Couldn't load video"
            return
        }
        resignAttempts += 1
        await sign(clip: clip)
    }

    func retry() async {
        error = nil
        resignAttempts = 0
        if let clip { await sign(clip: clip) } else { await load() }
    }

    func seek(to seconds: Float) {
        player?.seek(to: CMTime(seconds: Double(seconds), preferredTimescale: 600))
    }

    private func loadFps(from player: AVPlayer) async {
        guard let asset = player.currentItem?.asset else { return }
        if let track = try? await asset.loadTracks(withMediaType: .video).first,
           let rate = try? await track.load(.nominalFrameRate) {
            fps = rate
        }
    }

    func stepFrames(_ delta: Int64) {
        guard let player else { return }
        if player.rate != 0 { player.pause() }
        let current = CMTimeGetSeconds(player.currentTime())
        let durationTime = player.currentItem?.duration
        let duration = (durationTime?.isNumeric == true) ? CMTimeGetSeconds(durationTime!) : 0
        let target = FrameStepMath.targetSeconds(
            currentSeconds: current.isFinite ? current : 0,
            fps: fps,
            delta: delta,
            durationSeconds: duration.isFinite ? duration : 0
        )
        player.seek(
            to: CMTime(seconds: target, preferredTimescale: 600),
            toleranceBefore: .zero,
            toleranceAfter: .zero
        )
    }

    func addQuickTag(label: AnnotationLabel, positionMs: Int64) async {
        if let problem = await saveNote(label: label, body: "", atSeconds: Float(positionMs) / 1000) {
            actionError = problem
        }
    }

    /// The add-note sheet's save: nil once the server has the note, or the sentence
    /// saying why not, for the sheet to show over the text it still holds.
    func saveNote(label: AnnotationLabel?, body: String, atSeconds: Float) async -> String? {
        guard isOwner else { return nil }
        let trimmed = body.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty && label == nil { return nil }
        let outcome = await sendNote(max(0, atSeconds), trimmed, label)
        guard let row = outcome.row else { return outcome.problem ?? "Couldn't add note" }
        annotations = (annotations + [row]).sorted { $0.timestampSeconds < $1.timestampSeconds }
        actionError = nil
        return nil
    }

    func delete(id: String) async {
        guard isOwner else { return }
        do {
            if let message = try await SwiftInteropKt.deleteAnnotationOrMessage(rally.annotations, id: id) {
                actionError = message
            } else {
                annotations = annotations.filter { $0.id != id }
                actionError = nil
            }
        } catch {
            actionError = "Couldn't delete note"
        }
    }

    func currentTimeSeconds() -> Float {
        guard let time = player?.currentTime(), time.isNumeric else { return 0 }
        return Float(CMTimeGetSeconds(time))
    }

    nonisolated static func friendlyLoadError(_ error: Error) -> String {
        let nsError = error as NSError
        if nsError.domain == NSURLErrorDomain {
            return "Couldn't load clip. Check your connection and try again."
        }
        return "Couldn't load clip. Please try again."
    }

    private func firstCachedClip() async throws -> RallyClip? {
        try await firstCachedClips().first { $0.id == clipId }
    }

    private func firstCachedClips() async throws -> [RallyClip] {
        for await clips in rally.clips.observeClips() {
            return clips   // take first emission only
        }
        return []
    }
}
