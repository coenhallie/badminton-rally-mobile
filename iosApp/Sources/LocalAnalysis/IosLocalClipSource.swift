import AVFoundation
import Foundation
import Shared

/// The clip sidecar as shared sees it. Port of Android's `AndroidLocalClipSource`.
///
/// Two things happen here that `PlayerTrackStore.loadClips` does not do. The URL
/// becomes a string, because shared cannot hold a `URL`. And a clip whose bounds
/// are unknown - a run recovered by filename, which is every run cut before the
/// sidecar existed - gets its own length probed from the file, because otherwise
/// every one of its rallies renders as "0.0s" in a list the coach is scanning.
///
/// `nonisolated` for the same reason `LocalAnalysisRunner.storedClips` is: this
/// is a directory listing and a small parse, called off the main actor.
final class IosLocalClipSource: @unchecked Sendable {
    static let shared = IosLocalClipSource()

    private let lock = NSLock()
    private var durations: [String: Double] = [:]

    nonisolated func clips(entryId: String) -> [LocalClipFile] {
        PlayerTrackStore().loadClips(entryId: entryId).map { clip in
            let known = clip.endSeconds - clip.startSeconds
            return LocalClipFile(
                index: Int32(clip.index),
                startSeconds: clip.startSeconds,
                endSeconds: clip.endSeconds,
                durationSeconds: known > 0 ? known : probe(clip.url),
                url: clip.url.absoluteString
            )
        }
    }

    /// Synchronous on purpose: the caller is already off the main actor, and an
    /// async probe here would make the whole source async and with it every
    /// shared read of the clip list. `AVURLAsset.duration` is the deprecated
    /// synchronous accessor and is the right one for exactly that reason - do
    /// not "fix" the warning by making this async.
    private func probe(_ url: URL) -> Double {
        lock.lock(); defer { lock.unlock() }
        if let cached = durations[url.path] { return cached }
        let seconds = CMTimeGetSeconds(AVURLAsset(url: url).duration)
        let value = seconds.isFinite ? seconds : 0
        durations[url.path] = value
        return value
    }
}
