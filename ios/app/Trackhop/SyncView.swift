import SwiftUI
import TrackhopEngine

/// A sync: run it, watch it, stop it, and read how it ended.
struct SyncView: View {
    let id: String
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @State private var asking = false
    @State private var signingIn: Server?

    private struct Server: Identifiable { let id: String; let row: ServerRow }

    var body: some View {
        List {
            if let sync = model.state.syncs.first(where: { $0.id == id }) {
                Section {
                    Fact(L("new.from"), sync.from)
                    Fact(L("new.to"), sync.to)
                }
                Section {
                    if let run = sync.run { RunLine(run: run, stop: { model.engine.stop(id: id) }) } else if let server = sync.signIn {
                        Text(L("sync.signIn", server.name)).foregroundColor(.red)
                        Button(L("server.again")) { signingIn = Server(id: server.id, row: server) }.accessibilityIdentifier("signInAgain")
                    } else {
                        Button { model.engine.start(id: id) } label: { Label(L("sync.now"), systemImage: "arrow.triangle.2.circlepath") }
                            .accessibilityIdentifier("syncNow")
                    }
                } footer: { if sync.run != nil { Text(L("run.keepOpen")) } }
                if sync.run == nil, let last = sync.last { ResultSections(result: last) }
                Section {
                    Button(L("sync.delete"), role: .destructive) { asking = true }
                        .confirmationDialog(L("sync.delete.ask"), isPresented: $asking, titleVisibility: .visible) {
                            Button(L("sync.delete"), role: .destructive) { dismiss(); model.engine.deleteSync(id: id) }
                        }
                }
            }
        }
        .sheet(item: $signingIn) { server in
            NavigationView { ServerForm(server: server.row) }.navigationViewStyle(.stack).environmentObject(model)
        }
        .navigationTitle(model.state.syncs.first { $0.id == id }?.name ?? "")
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct RunLine: View {
    let run: RunView
    let stop: () -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(run.stopping ? L("run.stopping") : L("run." + run.step)).font(.headline).accessibilityIdentifier("step")
            if run.total > 0 {
                ProgressView(value: Double(min(run.done, run.total)), total: Double(run.total))
                Text(L("run.of", run.done, run.total)).font(.subheadline).monospacedDigit().accessibilityIdentifier("count")
            } else {
                ProgressView()
            }
            // One line, whatever the title's length: the rows below do not jump at each song.
            if !run.song.isEmpty { Text(run.song).font(.subheadline).foregroundColor(.secondary).lineLimit(1) }
        }
        .padding(.vertical, 4)
        Button(L("run.stop"), role: .destructive, action: stop).disabled(run.stopping).accessibilityIdentifier("stop")
    }
}

private struct ResultSections: View {
    let result: ResultView
    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(result.short).font(.headline).foregroundColor(result.outcome == "failed" ? .red : .primary).accessibilityIdentifier("result")
                if result.at > 0 { Text(Date(timeIntervalSince1970: Double(result.at) / 1000), style: .date) + Text(" ") + Text(Date(timeIntervalSince1970: Double(result.at) / 1000), style: .time) }
            }
            if !result.error.isEmpty { ErrorText(result.error) }
            if result.outcome == "interrupted" || result.outcome == "stopped" { Text(L("result.again")) }
            if result.outcome == "done" {
                Fact(L("result.songs"), "\(result.songs)")
                Fact(L("result.added"), "\(result.added)")
                Fact(L("result.notFound"), "\(result.notFound.count)")
            }
        } header: { Text(L("result.title")) }
        if !result.notFound.isEmpty {
            Section {
                ForEach(Array(result.notFound.enumerated()), id: \.offset) { _, song in
                    VStack(alignment: .leading, spacing: 2) {
                        Text(song.title)
                        Text([song.artist, song.album].filter { !$0.isEmpty }.joined(separator: " · ")).font(.subheadline).foregroundColor(.secondary)
                    }
                    .accessibilityElement(children: .combine)
                }
                Button(L("result.copy")) {
                    UIPasteboard.general.string = result.notFound.map { $0.artist.isEmpty ? $0.title : "\($0.artist) - \($0.title)" }.joined(separator: "\n")
                }
            } header: { Text(L("result.notFound")) } footer: { Text(L("result.notFound.note")) }
        }
        if !result.unsure.isEmpty {
            Section {
                ForEach(Array(result.unsure.enumerated()), id: \.offset) { _, pair in
                    VStack(alignment: .leading, spacing: 2) {
                        Text(pair.wanted)
                        Text(L("result.chosen", pair.chosen)).font(.subheadline).foregroundColor(.secondary)
                    }
                    .accessibilityElement(children: .combine)
                }
            } header: { Text(L("result.unsure")) } footer: { Text(L("result.unsure.note")) }
        }
        if !result.notAdded.isEmpty {
            Section { ForEach(Array(result.notAdded.enumerated()), id: \.offset) { Text($0.element) } } header: { Text(L("result.notAdded")) }
        }
        if !result.notes.isEmpty {
            Section { ForEach(Array(result.notes.enumerated()), id: \.offset) { Text($0.element) } } header: { Text(L("result.notes")) }
        }
    }
}
