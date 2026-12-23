import AVFoundation
import Foundation
import Photos
import Shared

/// The match a pick is for. Mirrors Android's `VideoIntake.MatchTarget`: the
/// title is not decoration - it rides along on the videos INSERT and the
/// database grants no UPDATE on videos.title, so this is the only moment the
/// video can be given the name the coach already chose.
struct MatchTarget {
    let scoreLogId: String
    let title: String
}

/// Mirrors Android's VideoIntake.addEntryFromUri: copy into the store, extract
/// metadata, enforce the shared size cap (`LocalVideoLimits`) on imports, persist a
/// LOCAL-stage entry. Calls may overlap: each works on its own file and its own entry.
@MainActor @Observable
final class LocalVideoIntake {
    let rally: RallyApp
    var error: String? = nil
    /// Id of the entry this intake just persisted, for the host view to open the
    /// details sheet over. Cleared by the host once it has acted on it.
    var lastAddedId: String? = nil

    private let exportToPhotos: (URL) async -> Bool
    private let store: @Sendable (URL) throws -> String

    /// `exportToPhotos` and `store` are the app's own unless a test hands in
    /// others: the real export raises the system's permission alert, and the
    /// real store cannot be made to fail on demand.
    init(
        rally: RallyApp,
        exportToPhotos: @escaping (URL) async -> Bool = LocalVideoIntake.saveToPhotos,
        store: @escaping @Sendable (URL) throws -> String = { try LocalVideoFiles.store(tempURL: $0) }
    ) {
        self.rally = rally
        self.exportToPhotos = exportToPhotos
        self.store = store
    }

    /// tempURL: file handed over by the picker/camera (consumed by this call).
    /// suggestedName: picker-provided name; recordings pass nil and get the
    /// volleya_<epochMillis>.mp4 pattern. isRecording additionally saves to Photos.
    /// forMatch: the score log this pick is for, or nil for a video-first import.
    /// forPlayer: the player it is for (their page's Add match), or nil from
    /// anywhere else; see `newEntry`.
    func add(
        tempURL: URL, suggestedName: String?, isRecording: Bool,
        forMatch: MatchTarget?, forPlayer: String?
    ) async {
        error = nil
        let sizeBytes = (try? FileManager.default
            .attributesOfItem(atPath: tempURL.path)[.size] as? Int64).flatMap { $0 } ?? 0
        // An import only: its original is still in Photos. A recording is the only
        // copy there is, and its upload is where the cap is met.
        if !isRecording, let message = LocalVideoLogic.oversizeMessage(bytes: sizeBytes) {
            try? FileManager.default.removeItem(at: tempURL)
            error = message
            return
        }

        let epochMs = Int64(Date().timeIntervalSince1970 * 1000)
        let displayName = suggestedName ?? "volleya_\(epochMs).mp4"
        // Read before the file moves, so nothing stands between the store taking
        // it and the registry naming it: a file no entry names is an orphan, and
        // the next launch deletes those.
        let durationMs = await loadDurationMs(tempURL)

        let relativePath: String
        do {
            relativePath = try await Task.detached(priority: .userInitiated) { [store] in
                try store(tempURL)
            }.value
        } catch {
            await storeFailed(tempURL: tempURL, isRecording: isRecording)
            return
        }

        // Persist first, then surface the id: a dismissed details sheet, a
        // backgrounded app or a crash must never cost the video just taken.
        let id = UUID().uuidString
        rally.localVideos.add(entry: Self.newEntry(
            id: id, uri: relativePath, displayName: displayName,
            durationMs: durationMs, sizeBytes: sizeBytes, addedAtEpochMs: epochMs,
            forMatch: forMatch, forPlayer: forPlayer
        ))
        lastAddedId = id

        // Last, because the first one waits on the system's permission alert for
        // as long as that stays up. Best-effort: the app's copy is authoritative.
        if isRecording {
            _ = await exportToPhotos(LocalVideoFiles.resolve(relativePath: relativePath))
        }
    }

    /// The app's store would not take the file at `tempURL`. An import is simply
    /// picked again. A recording gets its second chance in Photos, and its file
    /// is deleted only once Photos has it.
    private func storeFailed(tempURL: URL, isRecording: Bool) async {
        guard isRecording else {
            try? FileManager.default.removeItem(at: tempURL)
            error = "Couldn't save the video. Please try again."
            return
        }
        if await exportToPhotos(tempURL) {
            try? FileManager.default.removeItem(at: tempURL)
            error = "Couldn't keep the recording in the app. It is in your Photos library: import it from there."
        } else {
            error = "Couldn't save the recording. Please check the free space on this phone."
        }
    }

    /// The entry a new recording or import is stored as, at the LOCAL stage.
    /// A pick for a match carries the match's name and link (`forMatch`). A
    /// pick for a player (`forPlayer`) has them at home and at the near end,
    /// the side an on-device run follows: the coach filmed their own player.
    /// Mirrors androidApp's `newLocalVideoEntry`.
    nonisolated static func newEntry(
        id: String,
        uri: String,
        displayName: String,
        durationMs: Int64,
        sizeBytes: Int64,
        addedAtEpochMs: Int64,
        forMatch: MatchTarget?,
        forPlayer: String?
    ) -> LocalVideoEntry {
        LocalVideoEntry(
            id: id,
            uri: uri,
            displayName: displayName,
            durationMs: durationMs,
            sizeBytes: sizeBytes,
            addedAtEpochMs: addedAtEpochMs,
            title: forMatch?.title,
            description: nil,
            keypoints: nil,
            stage: .local,
            failedStep: nil,
            failureMessage: nil,
            resultSeen: false,
            scoreLogId: forMatch?.scoreLogId,
            homePlayerId: forPlayer, awayPlayerId: nil, homePlayers: [], awayPlayers: [],
            nearSide: forPlayer == nil ? nil : .home
        )
    }

    /// Best-effort, mirrors Android's runCatching retriever (0 on failure).
    private func loadDurationMs(_ url: URL) async -> Int64 {
        let asset = AVURLAsset(url: url)
        guard let duration = try? await asset.load(.duration) else { return 0 }
        let seconds = CMTimeGetSeconds(duration)
        return seconds.isFinite ? Int64(seconds * 1000) : 0
    }

    /// Whether Photos now has a copy of the recording at `url`.
    private static func saveToPhotos(_ url: URL) async -> Bool {
        let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard status == .authorized || status == .limited else { return false }
        // Copy first: creationRequestForAssetFromVideo needs the file to outlive
        // the change block, and the video at `url` can be removed meanwhile.
        let photosCopy = FileManager.default.temporaryDirectory
            .appendingPathComponent("photos-\(UUID().uuidString).mp4")
        defer { try? FileManager.default.removeItem(at: photosCopy) }
        let copied = await Task.detached(priority: .userInitiated) {
            guard (try? FileManager.default.copyItem(at: url, to: photosCopy)) != nil else { return false }
            try? FileManager.default.setAttributes(
                [.protectionKey: FileProtectionType.completeUnlessOpen],
                ofItemAtPath: photosCopy.path
            )
            return true
        }.value
        guard copied else { return false }
        do {
            try await PHPhotoLibrary.shared().performChanges {
                PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: photosCopy)
            }
            return true
        } catch {
            return false
        }
    }
}
