import SwiftUI
import YeonsikShared

struct BodyView: UIViewControllerRepresentable {
    var openToday = false
    var initialDate: String?
    var onClose: () -> Void = {}

    func makeUIViewController(context: Context) -> UIViewController {
        BodyMetricsHostKt.makeBodyMetricsViewController(openToday: openToday, initialDate: initialDate, onClose: onClose)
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
