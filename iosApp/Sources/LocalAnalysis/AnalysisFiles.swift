import Foundation
import os
import Shared

/// Where an on-device analysis keeps what it produced.
///
/// Android hangs everything off `context.filesDir`. The iOS equivalent is
/// Application Support, not Documents: Documents is where `LocalVideoFiles`
/// puts videos because those are the user's own recordings and belong in a
/// backup and, on a file-sharing build, in Files. A track, a skeleton and a set
/// of cut clips are derived - re-analysing reproduces them - so they belong
/// beside the app's other private state, out of the user's way and out of
/// iCloud's.
///
/// Excluded from backup for the same reason: a 30-minute match's skeleton is
/// 11MB and its clips are tens of megabytes of re-encoded video, and pushing
/// that into a coach's iCloud quota to save re-running an analysis they can
/// re-run is not a trade this app gets to make for them.
enum AnalysisFiles {

    enum Failure: LocalizedError {
        case invalidEntryId(String)
        case invalidPath(String)
        case signedOut

        var errorDescription: String? {
            switch self {
            case .invalidEntryId(let id): return "invalid analysis entry id: \(id)"
            case .invalidPath(let path): return "invalid analysis path: \(path)"
            case .signedOut: return "no signed-in account for analysis storage"
            }
        }
    }

    enum OwnerScope: Equatable {
        case unscoped
        case signedOut
        case user(String)
    }

    private enum OwnerMode {
        case fixed(OwnerScope)
        case provider(@Sendable () -> String?)
    }

    private static let root = "Analysis"
    private static let legacyOwnerMarker = ".analysis-legacy-owner"
    private static let ownerMode = OSAllocatedUnfairLock<OwnerMode>(initialState: .fixed(.unscoped))
    private static let markerLock = NSLock()

    static var currentScope: OwnerScope {
        let mode = ownerMode.withLock { $0 }
        switch mode {
        case .fixed(let scope):
            return scope
        case .provider(let resolve):
            if let uid = resolve(), isValidEntryId(uid) {
                return .user(uid)
            }
            return .signedOut
        }
    }

    /// Configures a live owner-ID provider (e.g. `{ app.auth.currentUserId() }`)
    /// so `currentScope` and `activeDirectory` resolve atomically from the
    /// active auth session with zero transient `.signedOut` window on account
    /// switches and immediate availability on cold-start session restoration.
    static func configureOwnerProvider(_ provider: @escaping @Sendable () -> String?) {
        ownerMode.withLock { $0 = .provider(provider) }
    }

    /// Updates the active signed-in user ID for on-disk track/skeleton isolation.
    /// Passing `nil` hides all accounts' cached files while signed out.
    static func setActiveOwner(_ ownerId: String?) {
        ownerMode.withLock { state in
            if let ownerId, isValidEntryId(ownerId) {
                state = .fixed(.user(ownerId))
            } else {
                state = .fixed(.signedOut)
            }
        }
    }

    /// Restores legacy unscoped behavior (used in unit tests).
    static func resetOwnerScopeForTesting() {
        ownerMode.withLock { $0 = .fixed(.unscoped) }
    }

    private static func excludeFromBackup(_ url: URL) {
        var target = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? target.setResourceValues(values)
    }

    /// Convenience wrapper resolving an explicit owner's root under `baseDirectory`.
    static func accountRoot(ownerId: String?) -> URL? {
        accountRoot(baseDir: baseDirectory, ownerId: ownerId)
    }

    /// Resolves the per-account root directory under `baseDir`. The first
    /// signed-in account claims `baseDir` so pre-upgrade coach files stay
    /// intact; subsequent accounts live under `baseDir/users/<ownerId>`.
    ///
    /// Serialized under `markerLock` and fails closed (`nil`) if creating
    /// `baseDir` or writing the legacy owner marker fails.
    static func accountRoot(baseDir: URL, ownerId: String?) -> URL? {
        guard let ownerId, isValidEntryId(ownerId) else { return nil }
        return markerLock.withLock {
            let marker = baseDir.appendingPathComponent(legacyOwnerMarker)
            if let existing = (try? String(contentsOf: marker, encoding: .utf8))?
                .trimmingCharacters(in: .whitespacesAndNewlines),
               !existing.isEmpty {
                excludeFromBackup(baseDir)
                if existing == ownerId { return baseDir }
                let usersDir = baseDir.appendingPathComponent("users", isDirectory: true)
                let candidate = usersDir.appendingPathComponent(ownerId, isDirectory: true)
                return isStrictlyInside(candidate, base: usersDir) ? candidate : nil
            }
            do {
                try FileManager.default.createDirectory(at: baseDir, withIntermediateDirectories: true)
                excludeFromBackup(baseDir)
                try Data(ownerId.utf8).write(to: marker, options: [.atomic, .completeFileProtectionUnlessOpen])
                return baseDir
            } catch {
                return nil
            }
        }
    }

    /// Validates that `entryId` matches `^[A-Za-z0-9_-]{1,128}$` so it can
    /// never traverse directories or escape its store.
    static func isValidEntryId(_ entryId: String) -> Bool {
        let count = entryId.utf8.count
        guard count >= 1, count <= 128 else { return false }
        return entryId.utf8.allSatisfy { b in
            (b >= 0x30 && b <= 0x39)       // 0-9
                || (b >= 0x41 && b <= 0x5A) // A-Z
                || (b >= 0x61 && b <= 0x7A) // a-z
                || b == 0x5F                // _
                || b == 0x2D                // -
        }
    }

    /// Verifies that `url`'s standardized file path remains strictly inside `base`.
    static func isStrictlyInside(_ url: URL, base: URL) -> Bool {
        let basePath = base.standardizedFileURL.path
        let prefix = basePath.hasSuffix("/") ? basePath : basePath + "/"
        let resolvedPath = url.standardizedFileURL.path
        return resolvedPath.hasPrefix(prefix) && resolvedPath.count > prefix.count
    }

    static func validatedFile(in store: String, entryId: String, suffix: String, root: URL? = nil) -> URL? {
        guard isValidEntryId(entryId), let rootDir = root ?? activeDirectory else { return nil }
        let base = rootDir.appendingPathComponent(store, isDirectory: true)
        let target = base.appendingPathComponent(entryId + suffix)
        guard isStrictlyInside(target, base: base) else { return nil }
        return target
    }

    static func validatedSubdirectory(in store: String, entryId: String, root: URL? = nil) -> URL? {
        guard isValidEntryId(entryId), let rootDir = root ?? activeDirectory else { return nil }
        let base = rootDir.appendingPathComponent(store, isDirectory: true)
        let target = base.appendingPathComponent(entryId, isDirectory: true)
        guard isStrictlyInside(target, base: base) else { return nil }
        return target
    }

    /// Base unscoped Analysis folder in Application Support.
    static var baseDirectory: URL {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return support.appendingPathComponent(root, isDirectory: true)
    }

    /// Active per-account Analysis folder, or nil when explicitly signed out.
    static var activeDirectory: URL? {
        switch currentScope {
        case .unscoped: return baseDirectory
        case .signedOut: return nil
        case .user(let uid): return accountRoot(baseDir: baseDirectory, ownerId: uid)
        }
    }

    /// Paths are relative to this and resolved on every use, never persisted:
    /// the app container path changes across updates, which is the same reason
    /// `LocalVideoFiles` persists paths relative to Documents.
    static var directory: URL {
        activeDirectory ?? baseDirectory
    }

    /// Creates a subdirectory of the analysis root, unconditionally excluding
    /// the root (and `baseDirectory` when nested beneath it) from iCloud backup.
    @discardableResult
    static func directory(_ name: String, root: URL? = nil) throws -> URL {
        let base: URL
        if let root {
            base = root
        } else if let active = activeDirectory {
            base = active
        } else {
            throw Failure.signedOut
        }
        let url = base.appendingPathComponent(name, isDirectory: true)
        guard isStrictlyInside(url, base: base) else { throw Failure.invalidPath(name) }
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        excludeFromBackup(base)
        if base.standardizedFileURL != baseDirectory.standardizedFileURL,
           isStrictlyInside(base, base: baseDirectory) {
            excludeFromBackup(baseDirectory)
        }
        return url
    }

    /// What goes whatever the reason: the footage, the re-encoded clips beside
    /// it, and both skeletons.
    ///
    /// The skeletons are here rather than with the tracks because a skeleton is
    /// drawn OVER playback. With the video gone it is an artifact nothing can
    /// display - roughly 11MB of it for a 30-minute match - so keeping one past
    /// its video would be storage held for a panel that can never open.
    private static let videoStores = [
        "local-clips", "local-sources", "skeletons", "cloud-skeletons", checkpoints,
    ]
    private static let checkpoints = "checkpoints"
    private static let checkpointSuffix = ".raw"

    /// Where an unfinished run keeps what the models found. Only that same video
    /// can use it. Makes the directory, not the file.
    static func checkpoint(entryId: String, root: URL) throws -> URL {
        try directory(checkpoints, root: root)
        guard let file = validatedFile(in: checkpoints, entryId: entryId, suffix: checkpointSuffix, root: root) else {
            throw Failure.invalidEntryId(entryId)
        }
        return file
    }

    /// The player tracks, local and cloud.
    ///
    /// Kept when the coach is only freeing the footage. The heatmap and the
    /// base position are computed entirely from these and need no video at all:
    /// a track kept after its file is gone still opens the match page's
    /// Analysis, with Heatmap and Base but no Skeleton. Taking them here would
    /// turn "get my storage back" into "lose my analysis". Only a match with a
    /// cloud copy is listed again afterwards; one only on this phone leaves the
    /// list with its entry, and its kept track with it.
    private static let trackStores = ["player-tracks", "cloud-tracks"]

    /// Removes what this video left on disk, as much of it as `reason` allows.
    ///
    /// Called when the video leaves the phone. Without it a deleted match keeps
    /// its clips - tens of megabytes - and its skeleton for the life of the
    /// install, reachable by nothing.
    ///
    /// Mirrors Android's `AnalysisFiles.deleteAll`, over the same names and
    /// the same rule.
    static func deleteAll(entryId: String, reason: LocalVideoRemoval, root: URL? = nil) {
        guard isValidEntryId(entryId), let rootDir = root ?? activeDirectory else { return }
        let stores = reason == .discarded ? videoStores + trackStores : videoStores
        for store in stores {
            let base = rootDir.appendingPathComponent(store, isDirectory: true)
            // Two shapes: a directory named for the entry (clips) and a file
            // named for it with an extension (the rest). Removing a path that
            // is not there is not an error worth reporting.
            let dirTarget = base.appendingPathComponent(entryId, isDirectory: true)
            if isStrictlyInside(dirTarget, base: base) {
                try? FileManager.default.removeItem(at: dirTarget)
            }
            // The last is a write that never became the file it was for.
            for suffix in [".track", ".skel", ".mp4", checkpointSuffix, checkpointSuffix + ".tmp"] {
                let fileTarget = base.appendingPathComponent(entryId + suffix)
                if isStrictlyInside(fileTarget, base: base) {
                    try? FileManager.default.removeItem(at: fileTarget)
                }
            }
        }
    }
}
