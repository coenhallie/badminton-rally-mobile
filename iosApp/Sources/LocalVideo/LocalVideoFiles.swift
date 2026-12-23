import Foundation

/// File store for on-device videos. Entries persist paths RELATIVE to Documents
/// (the app container path changes across app updates).
enum LocalVideoFiles {
    static let folderName = "LocalVideos"

    static var documents: URL {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    }

    static var directory: URL {
        documents.appendingPathComponent(folderName, isDirectory: true)
    }

    static func resolve(relativePath: String, documents baseDocuments: URL = documents) -> URL {
        let storeDir = baseDocuments.appendingPathComponent(folderName, isDirectory: true)
        let invalid = storeDir.appendingPathComponent("_invalid_path_")
        guard !relativePath.isEmpty,
              !relativePath.contains("\0"),
              !relativePath.contains("\\"),
              !relativePath.hasPrefix("/"),
              !relativePath.split(separator: "/").contains("..")
        else {
            return invalid
        }
        let canonicalStore = storeDir.resolvingSymlinksInPath().standardizedFileURL
        let storePrefix = canonicalStore.path.hasSuffix("/") ? canonicalStore.path : canonicalStore.path + "/"
        let rawCandidate = baseDocuments.appendingPathComponent(relativePath)
        if (try? FileManager.default.destinationOfSymbolicLink(atPath: rawCandidate.path)) != nil {
            return invalid
        }
        let canonicalCandidate = rawCandidate.resolvingSymlinksInPath().standardizedFileURL
        guard canonicalCandidate.path.hasPrefix(storePrefix),
              canonicalCandidate.path.count > storePrefix.count
        else {
            return invalid
        }
        return canonicalCandidate
    }

    /// Moves (or copies, if moving across volumes fails) the temp file into the
    /// store under a fresh UUID name. Returns the relative path to persist.
    static func store(tempURL: URL) throws -> String {
        var storeDir = directory
        try FileManager.default.createDirectory(at: storeDir, withIntermediateDirectories: true)
        var resourceValues = URLResourceValues()
        resourceValues.isExcludedFromBackup = true
        try? storeDir.setResourceValues(resourceValues)
        let name = "\(UUID().uuidString).mp4"
        let dest = storeDir.appendingPathComponent(name)
        do {
            try FileManager.default.moveItem(at: tempURL, to: dest)
        } catch {
            try FileManager.default.copyItem(at: tempURL, to: dest)
            try? FileManager.default.removeItem(at: tempURL)
        }
        try? FileManager.default.setAttributes(
            [.protectionKey: FileProtectionType.completeUnlessOpen],
            ofItemAtPath: dest.path
        )
        return "\(folderName)/\(name)"
    }

    static func delete(relativePath: String) {
        let resolved = resolve(relativePath: relativePath)
        guard resolved.lastPathComponent != "_invalid_path_" else { return }
        try? FileManager.default.removeItem(at: resolved)
    }

    /// Deletes every stored file that no registry entry references, and returns how
    /// many went. Reclaims videos stranded before removal took the file with it, and
    /// any left by a process death between dropping the entry and deleting the file.
    ///
    /// Call only at startup: an import stores its file before adding its entry, so a
    /// sweep racing one would delete the video the user just picked.
    ///
    /// Deletes nothing when `referenced` is nil or empty. Nil is the registry
    /// saying it cannot tell. Empty is also what the settings read as before the
    /// phone's first unlock, when iOS may already have started the app, and
    /// taking that at its word would delete every video on the phone. A stray
    /// file on a phone with no videos waits until there is one again.
    ///
    /// `store` is the folder swept, the app's own unless a test hands it a
    /// scratch one: the tests run inside the app, and a sweep of the real store
    /// from a test takes every video on the device with it.
    @discardableResult
    static func sweepOrphans(referenced: [String]?, in store: URL = directory) -> Int {
        guard let referenced, !referenced.isEmpty else { return 0 }
        let names = (try? FileManager.default.contentsOfDirectory(atPath: store.path)) ?? []
        let orphans = LocalVideoLogic.orphanedFileNames(inStore: names, referenced: referenced)
        for name in orphans {
            try? FileManager.default.removeItem(at: store.appendingPathComponent(name))
        }
        return orphans.count
    }

    /// Removes stale `import-*.mp4` and `photos-*.mp4` temporary video copies
    /// left behind if the app was terminated mid-import or mid-Photos-export.
    @discardableResult
    static func sweepTempVideos(in tempDir: URL = FileManager.default.temporaryDirectory) -> Int {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: tempDir.path)) ?? []
        var removed = 0
        for name in names where (name.hasPrefix("import-") || name.hasPrefix("photos-")) && name.hasSuffix(".mp4") {
            let target = tempDir.appendingPathComponent(name)
            if (try? FileManager.default.removeItem(at: target)) != nil {
                removed += 1
            }
        }
        return removed
    }
}
