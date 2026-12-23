import SwiftUI
import YeonsikShared

struct BodyView: UIViewControllerRepresentable {
    var openToday = false
    var initialDate: String?
    var recordID: String?
    var onClose: () -> Void = {}

    // Changing a SwiftUI binding during a write also updates the hosting sheet
    // while UIKit is dismissing its keyboard. Lock only this presentation.
    @MainActor final class Coordinator {
        weak var controller: UIViewController?

        func setWriting(_ writing: Bool) {
            guard var sheet = controller else { return }
            while let parent = sheet.parent { sheet = parent }
            guard sheet.presentingViewController != nil else { return }
            sheet.isModalInPresentation = writing
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> UIViewController {
        let coordinator = context.coordinator
        let controller = BodyMetricsHostKt.makeBodyMetricsViewController(
            openToday: openToday, initialDate: initialDate, recordID: recordID,
            onWritingChanged: { [weak coordinator] in coordinator?.setWriting($0.boolValue) },
            onClose: onClose)
        coordinator.controller = controller
        return controller
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

struct DisplaySettingsView: View {
    let account: () -> Void
    let openImport: () -> Void

    var body: some View {
        SettingsFiles(account: account, openImport: openImport)
    }
}

struct SettingsController: UIViewControllerRepresentable {
    let account: () -> Void
    let onFileAction: (SettingsFileAction) -> Void
    let openInformation: () -> Void
    let openSoma: (() -> Void)?

    func makeUIViewController(context: Context) -> UIViewController {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String
        return IosDisplaySettingsKt.makeDisplaySettingsViewController(
            account: account, version: version ?? "확인할 수 없음", onFileAction: onFileAction,
            openInformation: openInformation, openSoma: openSoma
        )
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
