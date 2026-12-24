import SwiftUI
import TrackhopEngine

/// What an alpha is, what this one does and does not, and the log to send with a problem.
struct AboutView: View {
    @EnvironmentObject private var model: Model
    @State private var log: Log?

    private struct Log: Identifiable { let id = UUID(); let file: URL }

    var body: some View {
        List {
            Section { Text(L("about.what")) }
            points("about.does", 4)
            points("about.not", 6)
            Section { Text(L("about.private")) } header: { Text(L("about.private.title")) }
            Section {
                Button(L("about.log")) {
                    model.engine.report { text in
                        let file = FileManager.default.temporaryDirectory.appendingPathComponent("trackhop-alpha-log.txt")
                        if (try? Data(text.utf8).write(to: file)) != nil { log = Log(file: file) }
                    }
                }
                .accessibilityIdentifier("log")
            } header: { Text(L("about.log.title")) } footer: { Text(L("about.log.note")) }
            KeeperLines()
            Section {
                Text(L("about.version", Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?", Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "?"))
                    .foregroundColor(.secondary)
            }
        }
        .navigationTitle(L("alpha.title"))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $log) { ShareSheet(file: $0.file) }
    }

    private func points(_ name: String, _ count: Int) -> some View {
        Section { ForEach(1...count, id: \.self) { Text(L("\(name).\($0)")) } } header: { Text(L(name)) }
    }
}

/// iOS's own share sheet: SwiftUI has one only from iOS 16.
private struct ShareSheet: UIViewControllerRepresentable {
    let file: URL
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: [file], applicationActivities: nil) }
    func updateUIViewController(_ view: UIActivityViewController, context: Context) {}
}
