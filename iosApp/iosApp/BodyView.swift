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

struct DisplaySettingsView: UIViewControllerRepresentable {
    let account: () -> Void
    let openImport: () -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        IosDisplaySettingsKt.makeDisplaySettingsViewController(account: account, openImport: openImport)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
