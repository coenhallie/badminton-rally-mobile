import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/// PHPicker (videos only) — no permission prompt; hands over a temp file copy.
struct VideoPicker: UIViewControllerRepresentable {
    let onPicked: (URL, String?) -> Void
    let onFailed: () -> Void
    /// Fired when the picked video exceeds the shared size cap before copying
    /// into `tmp/`. Falls back to `onFailed` if omitted.
    var onOversize: ((String) -> Void)? = nil
    /// Fired synchronously on the main thread when the user selects a valid
    /// video, right as the picker begins dismissing, so the host can show an
    /// importing overlay while `loadFileRepresentation` copies the file.
    var onBeginImport: (() -> Void)? = nil
    @Environment(\.dismiss) private var dismiss

    func makeUIViewController(context: Context) -> PHPickerViewController {
        var config = PHPickerConfiguration()
        config.filter = .videos
        config.selectionLimit = 1
        let picker = PHPickerViewController(configuration: config)
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: PHPickerViewController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    /// Checks the picked file's size against the shared cap before copying it
    /// into the app's temp directory.
    static func oversizeMessage(forPickedURL url: URL) -> String? {
        let sizeBytes = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize).map(Int64.init)
            ?? ((try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? Int64).flatMap { $0 })
            ?? 0
        return LocalVideoLogic.oversizeMessage(bytes: sizeBytes)
    }

    final class Coordinator: NSObject, PHPickerViewControllerDelegate {
        let parent: VideoPicker
        init(_ parent: VideoPicker) { self.parent = parent }

        func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
            parent.dismiss()
            guard let provider = results.first?.itemProvider,
                  provider.hasItemConformingToTypeIdentifier(UTType.movie.identifier) else { return }
            parent.onBeginImport?()
            let suggestedName = provider.suggestedName.map { name in
                ["mp4", "mov", "m4v"].contains((name as NSString).pathExtension.lowercased())
                    ? name : "\(name).mp4"
            }
            provider.loadFileRepresentation(forTypeIdentifier: UTType.movie.identifier) { url, _ in
                guard let url else {
                    DispatchQueue.main.async { self.parent.onFailed() }
                    return
                }
                if let oversize = VideoPicker.oversizeMessage(forPickedURL: url) {
                    DispatchQueue.main.async {
                        if let onOversize = self.parent.onOversize {
                            onOversize(oversize)
                        } else {
                            self.parent.onFailed()
                        }
                    }
                    return
                }
                let temp = FileManager.default.temporaryDirectory
                    .appendingPathComponent("import-\(UUID().uuidString).mp4")
                guard (try? FileManager.default.copyItem(at: url, to: temp)) != nil else {
                    DispatchQueue.main.async { self.parent.onFailed() }
                    return
                }
                try? FileManager.default.setAttributes(
                    [.protectionKey: FileProtectionType.completeUnlessOpen],
                    ofItemAtPath: temp.path
                )
                DispatchQueue.main.async {
                    self.parent.onPicked(temp, suggestedName ?? "video.mp4")
                }
            }
        }
    }
}

/// Non-jarring overlay shown while a picked video is being copied from Photos
/// into the app's local store. Blocks taps beneath so overlapping imports cannot
/// start.
struct VideoImportOverlay: View {
    var body: some View {
        ZStack {
            Color.black.opacity(0.28)
                .ignoresSafeArea()
            ProgressView("Importing video…")
                .volleyaType(VolleyaType.titleMedium)
                .foregroundStyle(Volleya.textHeading)
                .tint(Volleya.accent)
                .padding(.horizontal, VolleyaGutter.page)
                .padding(.vertical, 20)
                .background(Volleya.bgRaised, in: RoundedRectangle(cornerRadius: VolleyaRadius.large))
                .overlay(
                    RoundedRectangle(cornerRadius: VolleyaRadius.large)
                        .strokeBorder(Volleya.borderSecondary, lineWidth: 1)
                )
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Importing video")
    }
}
