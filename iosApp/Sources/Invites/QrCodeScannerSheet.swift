import AVFoundation
import SwiftUI
import Shared

/// Lightweight AVFoundation QR scanner sheet. Uses the app's existing camera
/// permission (`NSCameraUsageDescription`) and shows a friendly fallback on
/// devices without a camera or when camera access is denied.
struct QrCodeScannerSheet: View {
    private enum CameraState: Equatable {
        case checking
        case authorized
        case unavailable(String)
    }

    let onScanned: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var cameraState: CameraState = .checking

    var body: some View {
        NavigationStack {
            Group {
                switch cameraState {
                case .checking:
                    ProgressView()
                        .tint(Volleya.accent)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(Volleya.bg)
                case .unavailable(let reason):
                    VStack(spacing: 16) {
                        Text(reason)
                            .volleyaType(VolleyaType.bodyMedium)
                            .foregroundStyle(Volleya.textSecondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 32)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Volleya.bg)
                case .authorized:
                    QrCameraRepresentable(
                        onScanned: { payload in
                            onScanned(payload)
                            dismiss()
                        },
                        onUnavailable: {
                            cameraState = .unavailable(PlayerInviteCopy.shared.JOIN_QR_UNAVAILABLE)
                        }
                    )
                    .ignoresSafeArea(edges: .bottom)
                }
            }
            .navigationTitle(PlayerInviteCopy.shared.JOIN_SCAN_QR)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
        }
        .task {
            await checkCameraAvailability()
        }
    }

    private func checkCameraAvailability() async {
        guard AVCaptureDevice.default(for: .video) != nil else {
            cameraState = .unavailable(PlayerInviteCopy.shared.JOIN_QR_UNAVAILABLE)
            return
        }
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized:
            cameraState = .authorized
        case .notDetermined:
            let granted = await AVCaptureDevice.requestAccess(for: .video)
            cameraState = granted
                ? .authorized
                : .unavailable(PlayerInviteCopy.shared.JOIN_QR_UNAVAILABLE)
        case .denied, .restricted:
            cameraState = .unavailable(PlayerInviteCopy.shared.JOIN_QR_UNAVAILABLE)
        @unknown default:
            cameraState = .unavailable(PlayerInviteCopy.shared.JOIN_QR_UNAVAILABLE)
        }
    }
}

private struct QrCameraRepresentable: UIViewControllerRepresentable {
    let onScanned: (String) -> Void
    let onUnavailable: () -> Void

    func makeUIViewController(context: Context) -> QrScannerViewController {
        QrScannerViewController(onScanned: onScanned, onUnavailable: onUnavailable)
    }

    func updateUIViewController(_ uiViewController: QrScannerViewController, context: Context) {}
}

private final class QrScannerViewController: UIViewController, AVCaptureMetadataOutputObjectsDelegate {
    private let onScanned: (String) -> Void
    private let onUnavailable: () -> Void
    private let session = AVCaptureSession()
    /// Single serial queue owning every `AVCaptureSession` configuration,
    /// `startRunning()`, and `stopRunning()` call so AVFoundation never races
    /// or blocks the main thread.
    private let sessionQueue = DispatchQueue(
        label: "com.badmintontracker.qr-scanner.session",
        qos: .userInitiated
    )
    private var previewLayer: AVCaptureVideoPreviewLayer?
    /// Accessed exclusively on the main thread.
    private var hasDelivered = false
    /// Accessed exclusively on `sessionQueue`.
    private var isStopped = false
    /// Accessed exclusively on `sessionQueue`.
    private var isConfigured = false
    /// Accessed exclusively on `sessionQueue`.
    private var isDelivered = false

    init(onScanned: @escaping (String) -> Void, onUnavailable: @escaping () -> Void) {
        self.onScanned = onScanned
        self.onUnavailable = onUnavailable
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { nil }

    deinit {
        let captureSession = session
        sessionQueue.async {
            if captureSession.isRunning {
                captureSession.stopRunning()
            }
        }
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black

        let preview = AVCaptureVideoPreviewLayer(session: session)
        preview.videoGravity = .resizeAspectFill
        preview.frame = view.bounds
        view.layer.addSublayer(preview)
        previewLayer = preview

        sessionQueue.async { [weak self] in
            self?.configureAndStartSession()
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer?.frame = view.bounds
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        guard !hasDelivered else { return }
        sessionQueue.async { [weak self] in
            guard let self, !self.isDelivered else { return }
            self.isStopped = false
            if self.isConfigured && !self.session.isRunning {
                self.session.startRunning()
            }
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        stopSessionAsync()
    }

    private func configureAndStartSession() {
        guard !isStopped, !isDelivered else { return }
        session.beginConfiguration()
        guard let device = AVCaptureDevice.default(for: .video),
              let input = try? AVCaptureDeviceInput(device: device),
              session.canAddInput(input)
        else {
            session.commitConfiguration()
            DispatchQueue.main.async { [weak self] in self?.onUnavailable() }
            return
        }
        session.addInput(input)

        let output = AVCaptureMetadataOutput()
        guard session.canAddOutput(output) else {
            session.commitConfiguration()
            DispatchQueue.main.async { [weak self] in self?.onUnavailable() }
            return
        }
        session.addOutput(output)
        guard output.availableMetadataObjectTypes.contains(.qr) else {
            session.commitConfiguration()
            DispatchQueue.main.async { [weak self] in self?.onUnavailable() }
            return
        }
        output.setMetadataObjectsDelegate(self, queue: .main)
        output.metadataObjectTypes = [.qr]
        session.commitConfiguration()
        isConfigured = true

        guard !isStopped, !isDelivered else { return }
        session.startRunning()
    }

    private func stopSessionAsync(delivered: Bool = false) {
        sessionQueue.async { [weak self] in
            guard let self else { return }
            self.isStopped = true
            if delivered { self.isDelivered = true }
            if self.session.isRunning {
                self.session.stopRunning()
            }
        }
    }

    func metadataOutput(
        _ output: AVCaptureMetadataOutput,
        didOutput metadataObjects: [AVMetadataObject],
        from connection: AVCaptureConnection
    ) {
        guard !hasDelivered,
              let first = metadataObjects.first as? AVMetadataMachineReadableCodeObject,
              let value = first.stringValue
        else { return }
        hasDelivered = true
        stopSessionAsync(delivered: true)
        onScanned(value)
    }
}
