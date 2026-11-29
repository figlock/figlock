import AVFoundation
import Shared
import SwiftUI

/// Scans the QR code the trusted device shows in Add device (FIG-317). The code in it is the plain invite
/// code, so this hands back the first QR payload it reads and leaves checking it to the caller. Nothing is
/// recorded or saved; the camera stops as soon as a code is read or the sheet closes.
struct QRScannerSheet: View {
    let onCode: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var access: Access = .checking

    enum Access { case checking, allowed, denied, unavailable }

    var body: some View {
        NavigationStack {
            ZStack {
                FLColor.bg.ignoresSafeArea()
                switch access {
                case .checking:
                    ProgressView()
                case .allowed:
                    CameraPreview { code in
                        onCode(code)
                        dismiss()
                    }
                    .ignoresSafeArea(edges: .bottom)
                    .overlay(alignment: .bottom) {
                        Text("Point the camera at the QR code on your other device.")
                            .font(FLFont.ui(FLText.md, weight: FLWeight.medium)).foregroundStyle(.white)
                            .multilineTextAlignment(.center).padding(FLSpace.s3)
                            .background(.black.opacity(0.6), in: .rect(cornerRadius: 12))
                            .padding(FLSpace.s4)
                    }
                case .denied:
                    Message(
                        text: "FigLock cannot use the camera. Turn it on in Settings, or type the code instead.",
                        showsSettings: true)
                case .unavailable:
                    Message(text: "This device has no camera. Type the code instead.", showsSettings: false)
                }
            }
            .navigationTitle("Scan QR code").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
        }
        .task { access = await Self.requestAccess() }
    }

    static func requestAccess() async -> Access {
        guard AVCaptureDevice.default(for: .video) != nil else { return .unavailable }
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: return .allowed
        case .notDetermined: return await AVCaptureDevice.requestAccess(for: .video) ? .allowed : .denied
        default: return .denied
        }
    }

    private struct Message: View {
        let text: String
        let showsSettings: Bool

        var body: some View {
            VStack(spacing: FLSpace.s4) {
                Text(text).font(FLFont.ui(FLText.md)).foregroundStyle(FLColor.textSecondary)
                    .multilineTextAlignment(.center)
                if showsSettings {
                    Button("Open Settings") {
                        if let url = URL(string: UIApplication.openSettingsURLString) {
                            UIApplication.shared.open(url)
                        }
                    }
                    .buttonStyle(SecondaryActionStyle())
                }
            }
            .padding(FLSpace.s4).frame(maxWidth: 420)
        }
    }
}

private struct CameraPreview: UIViewRepresentable {
    let onCode: (String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onCode: onCode) }

    func makeUIView(context: Context) -> PreviewView {
        let view = PreviewView()
        view.previewLayer.videoGravity = .resizeAspectFill
        view.previewLayer.session = context.coordinator.session
        context.coordinator.start()
        return view
    }

    func updateUIView(_ view: PreviewView, context: Context) {}

    static func dismantleUIView(_ view: PreviewView, coordinator: Coordinator) { coordinator.stop() }

    final class PreviewView: UIView {
        override static var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        // swiftlint:disable:next force_cast
        var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    }

    final class Coordinator: NSObject, AVCaptureMetadataOutputObjectsDelegate, @unchecked Sendable {
        let session = AVCaptureSession()
        private let queue = DispatchQueue(label: "com.figlock.qr-scan")
        private let onCode: (String) -> Void
        private var delivered = false

        init(onCode: @escaping (String) -> Void) { self.onCode = onCode }

        func start() {
            queue.async { [session, self] in
                guard let device = AVCaptureDevice.default(for: .video),
                    let input = try? AVCaptureDeviceInput(device: device), session.canAddInput(input)
                else { return }
                session.addInput(input)
                let output = AVCaptureMetadataOutput()
                guard session.canAddOutput(output) else { return }
                session.addOutput(output)
                output.setMetadataObjectsDelegate(self, queue: .main)
                output.metadataObjectTypes = [.qr]
                session.startRunning()
            }
        }

        func stop() {
            queue.async { [session] in if session.isRunning { session.stopRunning() } }
        }

        func metadataOutput(
            _ output: AVCaptureMetadataOutput, didOutput objects: [AVMetadataObject],
            from connection: AVCaptureConnection
        ) {
            guard !delivered,
                let text = objects.compactMap({ ($0 as? AVMetadataMachineReadableCodeObject)?.stringValue }).first
            else { return }
            delivered = true
            stop()
            onCode(text)
        }
    }
}
