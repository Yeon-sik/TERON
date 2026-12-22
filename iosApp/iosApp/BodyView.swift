import SwiftUI
import YeonsikShared

struct BodyView: View {
    var openToday = false
    var initialDate: String?
    var recordID: String?
    var onClose: () -> Void = {}
    @State private var writing = false

    var body: some View {
        BodyController(openToday: openToday, initialDate: initialDate, recordID: recordID,
                       writing: $writing, onClose: onClose)
            .interactiveDismissDisabled(writing)
    }
}

private struct BodyController: UIViewControllerRepresentable {
    let openToday: Bool
    let initialDate: String?
    let recordID: String?
    @Binding var writing: Bool
    let onClose: () -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        BodyMetricsHostKt.makeBodyMetricsViewController(
            openToday: openToday, initialDate: initialDate, recordID: recordID,
            onWritingChanged: { writing = $0.boolValue }, onClose: onClose)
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
