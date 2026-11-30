import Shared
import SwiftUI

/// Adding a device from this phone: the invite code and QR for the new device, then approval of what it asks
/// (`pairing-recovery.md` 3.2). The same flow the desktop app has.
@MainActor
@Observable
final class AddDeviceModel {
    enum Phase: Equatable {
        case preparing
        /// The code is on screen and no request has come.
        case showing
        /// A request opened: compare the fingerprint, then approve or decline.
        case asking(DeviceInvite.Request)
        case approving
        case added(String)
        case expired
        case failed(String)
        /// The device is in the vault but its answer has not reached the storage yet.
        case uploadFailed(String)
    }

    private(set) var phase: Phase = .preparing
    private(set) var invite: DeviceInvite?
    var typedSecretKey = ""
    var approvalError: String?

    let context: SettingsContext
    private let authenticator: any Authenticating
    private var remote: RemoteSyncCoordinator.OpenedRemote?
    private var watching: Task<Void, Never>?

    init(context: SettingsContext, authenticator: any Authenticating = DeviceAuthenticator()) {
        self.context = context
        self.authenticator = authenticator
    }

    var needsSecretKey: Bool { context.service.keptSecretKey() == nil }

    func start() async {
        end()
        phase = .preparing
        approvalError = nil
        guard let session = context.lock.session else {
            phase = .failed("FigLock is locked. Unlock it and try again.")
            return
        }
        guard let opened = await context.sync.openPairingRemote() else {
            phase = .failed(
                context.sync.list.entries().isEmpty
                    ? "Adding a device needs your vault in Google Drive or iCloud Drive, so the new device can find it. Set up sync in Settings first."
                    : "FigLock could not open the place your vault is kept. Check it in Settings, then try again.")
            return
        }
        remote = opened
        do {
            invite = try DeviceInvite.open(
                session: session, remote: opened.store,
                release: { opened.close() })
        } catch let failure as DeviceInvite.Failure {
            phase = .failed(Self.words(for: failure))
            remote = nil
            opened.close()
            return
        } catch {
            phase = .failed(Self.words(for: .failed))
            remote = nil
            opened.close()
            return
        }
        phase = .showing
        watch()
    }

    private func watch() {
        watching?.cancel()
        watching = Task { [weak self] in
            while !Task.isCancelled {
                guard let self, let invite = self.invite else { return }
                do {
                    if let request = try await Task.detached(operation: { try invite.checkForRequest() }).value {
                        self.phase = .asking(request)
                        return
                    }
                } catch DeviceInvite.Failure.expired {
                    self.finishInvite()
                    self.phase = .expired
                    return
                } catch let failure as DeviceInvite.Failure {
                    self.finishInvite()
                    self.phase = .failed(Self.words(for: failure))
                    return
                } catch {}
                try? await Task.sleep(for: .seconds(2))
            }
        }
    }

    /// Approve the request on screen after a biometric check.
    func approve() async {
        guard let invite, case .asking(let request) = phase else { return }
        approvalError = nil
        let secretKey: String
        do {
            secretKey = try context.service.approvalSecretKey(typed: needsSecretKey ? typedSecretKey : nil)
        } catch {
            approvalError = "Type your Secret Key. It starts with FL1-."
            return
        }
        guard await authenticator.authenticate(reason: "Add \(request.deviceName) to your vault") else {
            approvalError = "FigLock could not confirm it is you."
            return
        }
        phase = .approving
        do {
            try await Task.detached { try invite.approve(secretKey: secretKey) }.value
            typedSecretKey = ""
            self.invite = nil
            remote = nil
            phase = .added(request.deviceName)
            context.sync.noteLocalWrite()
        } catch let failure as DeviceInvite.Failure {
            if failure == .secretKeyNeeded {
                phase = .asking(request)
                approvalError = "That Secret Key is not well formed. It starts with FL1-."
            } else if failure == .uploadPending {
                phase = .uploadFailed(request.deviceName)
            } else {
                finishInvite()
                phase = .failed(Self.words(for: failure))
            }
        } catch {
            finishInvite()
            phase = .failed(Self.words(for: .failed))
        }
    }

    /// Repeat only the uploads after the device was added; the request is not approved a second time.
    func retryUploads() async {
        guard let invite, case .uploadFailed(let name) = phase else { return }
        phase = .approving
        do {
            try await Task.detached { try invite.approve(secretKey: "") }.value
            typedSecretKey = ""
            self.invite = nil
            remote = nil
            phase = .added(name)
            context.sync.noteLocalWrite()
        } catch {
            phase = .uploadFailed(name)
        }
    }

    func decline() {
        end()
    }

    /// Leave the screen: take the invite's files out of the inbox.
    func end() {
        watching?.cancel()
        watching = nil
        finishInvite()
    }

    private func finishInvite() {
        invite?.end()
        invite = nil
        remote = nil
    }

    static func words(for failure: DeviceInvite.Failure) -> String {
        switch failure {
        case .expired: return "The code ran out. Make a new one."
        case .secretKeyNeeded: return "Type your Secret Key. It starts with FL1-."
        case .notAllowed:
            return "This \(DeviceNoun.current) cannot add devices right now. It may have been removed from the vault."
        case .storage: return "FigLock could not reach where your vault is kept. Check your connection and try again."
        case .uploadPending:
            return "The device was added, but its answer has not reached where your vault is kept yet. Try again."
        case .failed: return "FigLock could not add the device. Nothing was changed. Try again with a new code."
        }
    }
}

struct AddDeviceSheet: View {
    @State private var model: AddDeviceModel
    @Environment(\.dismiss) private var dismiss

    init(context: SettingsContext) {
        _model = State(initialValue: AddDeviceModel(context: context))
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: FLSpace.s5) {
                    content
                }
                .frame(maxWidth: 480)
                .frame(maxWidth: .infinity)
                .padding(FLSpace.s5)
            }
            .background(FLColor.bg)
            .navigationTitle("Add a device")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(isDone ? "Done" : "Cancel") {
                        model.end()
                        dismiss()
                    }
                    .accessibilityIdentifier("add-device-close")
                }
            }
        }
        .interactiveDismissDisabled(model.phase == .approving)
        .task { await model.start() }
        .onDisappear { model.end() }
    }

    private var isDone: Bool {
        if case .added = model.phase { return true }
        return false
    }

    @ViewBuilder private var content: some View {
        switch model.phase {
        case .preparing, .approving:
            ProgressView().padding(.top, FLSpace.s8)
        case .showing:
            if let invite = model.invite { CodeCard(invite: invite) }
        case .asking(let request):
            AskCard(model: model, request: request)
        case .added(let name):
            VStack(spacing: FLSpace.s3) {
                Image(systemName: "checkmark.circle.fill").font(.system(size: 44)).foregroundStyle(FLColor.success)
                    .accessibilityHidden(true)
                Text("\(name) was added").font(FLFont.ui(FLText.lg, weight: FLWeight.semibold, relativeTo: .headline))
                Text("It can finish setting up now. It will ask for your password.")
                    .font(FLFont.ui(FLText.base, relativeTo: .callout)).foregroundStyle(FLColor.textSecondary)
                    .multilineTextAlignment(.center)
            }
            .padding(.top, FLSpace.s6)
            .accessibilityElement(children: .combine)
        case .expired:
            Retry(text: "The code ran out. Make a new one.", model: model)
        case .failed(let text):
            Retry(text: text, model: model)
        case .uploadFailed:
            VStack(spacing: FLSpace.s4) {
                Notice(text: AddDeviceModel.words(for: .uploadPending), isError: true)
                Button("Try again") { Task { await model.retryUploads() } }
                    .buttonStyle(.borderedProminent)
                    .accessibilityIdentifier("add-device-retry-upload")
            }
        }
    }
}

private struct Retry: View {
    let text: String
    let model: AddDeviceModel

    var body: some View {
        VStack(spacing: FLSpace.s4) {
            Notice(text: text, isError: true)
            Button("Make a new code") { Task { await model.start() } }
                .buttonStyle(.borderedProminent)
                .accessibilityIdentifier("add-device-retry")
        }
    }
}

/// The code and QR for the new device to scan or type.
private struct CodeCard: View {
    let invite: DeviceInvite

    var body: some View {
        VStack(spacing: FLSpace.s4) {
            Text("On the new device, choose Join my vault by pairing, then scan this code or type it.")
                .font(FLFont.ui(FLText.base, relativeTo: .callout)).foregroundStyle(FLColor.textSecondary)
                .multilineTextAlignment(.center)
            QRView(rows: invite.qrRows)
                .frame(maxWidth: 260, maxHeight: 260)
                .accessibilityLabel("QR code for the pairing code")
            Text(invite.code)
                .font(FLFont.mono(FLText.lg))
                .textSelection(.enabled)
                .minimumScaleFactor(0.6)
                .lineLimit(1)
                .accessibilityIdentifier("add-device-code")
            TimelineView(.periodic(from: .now, by: 1)) { context in
                let left = max(0, Int(invite.expiresAt.timeIntervalSince(context.date)))
                Text("Valid for \(left / 60):\(String(format: "%02d", left % 60))")
                    .font(FLFont.ui(FLText.base, relativeTo: .callout)).foregroundStyle(FLColor.textSecondary)
                    .monospacedDigit()
            }
            HStack(spacing: FLSpace.s2) {
                ProgressView()
                Text("Waiting for the new device").font(FLFont.ui(FLText.base, relativeTo: .callout))
                    .foregroundStyle(FLColor.textSecondary)
            }
        }
    }
}

/// The request that came back: compare the fingerprint, then approve or decline.
private struct AskCard: View {
    let model: AddDeviceModel
    let request: DeviceInvite.Request

    var body: some View {
        VStack(spacing: FLSpace.s4) {
            Text("Add \"\(request.deviceName)\"?")
                .font(FLFont.ui(FLText.lg, weight: FLWeight.semibold, relativeTo: .headline))
                .multilineTextAlignment(.center)
            Text("Check that this fingerprint is the one on the new device.")
                .font(FLFont.ui(FLText.base, relativeTo: .callout)).foregroundStyle(FLColor.textSecondary)
                .multilineTextAlignment(.center)
            Text(request.fingerprint)
                .font(FLFont.mono(FLText.lg))
                .minimumScaleFactor(0.6)
                .lineLimit(1)
                .accessibilityIdentifier("add-device-fingerprint")
            if model.needsSecretKey {
                TextField("Secret Key (FL1-...)", text: Bindable(model).typedSecretKey)
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled()
                    .textFieldStyle(.roundedBorder)
            }
            if let error = model.approvalError { Notice(text: error, isError: true) }
            Button {
                Task { await model.approve() }
            } label: {
                Text("Add this device").frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
            }
            .buttonStyle(.borderedProminent)
            .accessibilityIdentifier("add-device-approve")
            Button("Not now", role: .cancel) { model.decline() }
                .accessibilityIdentifier("add-device-decline")
        }
    }
}

/// QR modules drawn as squares with a quiet zone, dark on white so any scanner reads it in dark mode too.
struct QRView: View {
    let rows: [String]

    var body: some View {
        Canvas { context, size in
            let count = rows.count + 8
            let cell = min(size.width, size.height) / CGFloat(count)
            context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(.white))
            for (rowIndex, row) in rows.enumerated() {
                for (columnIndex, module) in row.enumerated() where module == "1" {
                    let rect = CGRect(
                        x: CGFloat(columnIndex + 4) * cell, y: CGFloat(rowIndex + 4) * cell, width: cell, height: cell)
                    context.fill(Path(rect), with: .color(.black))
                }
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: FLRadius.lg))
        .accessibilityElement()
    }
}
