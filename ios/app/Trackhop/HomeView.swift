import SwiftUI
import TrackhopEngine
import UniformTypeIdentifiers

/// The one main screen: syncs, servers, lists.
struct HomeView: View {
    @EnvironmentObject private var model: Model
    @State private var sheet: Sheet?
    @State private var picking = false
    @State private var importing = false
    @State private var importError: String?

    private enum Sheet: Identifiable {
        case server(ServerRow?), paste, sync
        var id: String {
            switch self {
            case .server(let s): return "server" + (s?.id ?? "")
            case .paste: return "paste"
            case .sync: return "sync"
            }
        }
    }

    private var canSync: Bool { !model.state.servers.isEmpty }

    var body: some View {
        List {
            Section {
                NavigationLink { AboutView() } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(L("alpha.title")).font(.headline)
                        Text(L("alpha.short")).font(.subheadline).foregroundColor(.secondary)
                    }
                }
                .accessibilityIdentifier("alpha")
                if model.state.damaged { Text(L("home.damaged")).foregroundColor(.red) }
            }
            syncs
            servers
            lists
        }
        .navigationTitle(L("app.name"))
        .sheet(item: $sheet) { which in
            NavigationView {
                switch which {
                case .server(let s): ServerForm(server: s)
                case .paste: PasteView()
                case .sync: NewSyncView()
                }
            }
            .navigationViewStyle(.stack)
            .environmentObject(model)
        }
        // Any file: many apps give a CSV or an M3U no type at all, and the engine reads what is inside.
        .fileImporter(isPresented: $picking, allowedContentTypes: [.item]) { result in
            switch result {
            case .success(let url): take(url)
            case .failure(let error): importError = error.localizedDescription
            }
        }
    }

    private var syncs: some View {
        Section {
            ForEach(model.state.syncs, id: \.id) { sync in
                NavigationLink { SyncView(id: sync.id) } label: { SyncLine(sync: sync) }
                    .accessibilityIdentifier("sync." + sync.name)
            }
            if canSync {
                Button { sheet = .sync } label: { Label(L("home.newSync"), systemImage: "plus") }
                    .accessibilityIdentifier("newSync")
            } else {
                Text(L("home.start")).foregroundColor(.secondary)
            }
        } header: { Text(L("home.syncs")) }
    }

    private var servers: some View {
        Section {
            ForEach(model.state.servers, id: \.id) { server in
                NavigationLink { ServerView(id: server.id) } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(server.name)
                        if server.signedIn {
                            Text(server.user).font(.subheadline).foregroundColor(.secondary)
                        } else {
                            Text(L("server.signInAgain")).font(.subheadline).foregroundColor(.red)
                        }
                    }
                }
                .accessibilityIdentifier("server." + server.id)
            }
            Button { sheet = .server(nil) } label: { Label(L("home.addServer"), systemImage: "plus") }
                .accessibilityIdentifier("addServer")
        } header: { Text(L("home.servers")) }
    }

    private var lists: some View {
        Section {
            ForEach(model.state.files, id: \.id) { file in
                VStack(alignment: .leading, spacing: 2) {
                    Text(file.id)
                    Text(L("songs.count", file.songs)).font(.subheadline).foregroundColor(.secondary)
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("list." + file.id)
                .swipeActions {
                    // Not a list a sync reads: the sync goes first.
                    if !used(file) { Button(L("delete"), role: .destructive) { model.engine.deleteFile(id: file.id) } }
                }
            }
            if importing { HStack { ProgressView(); Text(L("import.reading")) } }
            Button { importError = nil; picking = true } label: { Label(L("home.importFile"), systemImage: "square.and.arrow.down") }
                .accessibilityIdentifier("importFile")
            Button { sheet = .paste } label: { Label(L("home.paste"), systemImage: "doc.on.clipboard") }
                .accessibilityIdentifier("paste")
            if let importError { ErrorText(importError) }
        } header: { Text(L("home.lists")) } footer: { Text(L("home.lists.note")) }
    }

    private func used(_ file: FileRow) -> Bool { model.state.syncs.contains { $0.listId == file.id } }

    /// The engine reads a copy: the file itself may be another app's, open to us only for this moment.
    private func take(_ url: URL) {
        importing = true
        DispatchQueue.global(qos: .userInitiated).async {
            let open = url.startAccessingSecurityScopedResource()
            let copy = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
            let problem = Result { try FileManager.default.copyItem(at: url, to: copy) }
            if open { url.stopAccessingSecurityScopedResource() }
            DispatchQueue.main.async {
                if case .failure(let error) = problem { importing = false; importError = error.localizedDescription; return }
                model.engine.importFile(name: url.lastPathComponent, path: copy.path) { _, error in
                    try? FileManager.default.removeItem(at: copy)
                    importing = false
                    importError = error
                }
            }
        }
    }
}

/// A sync in the list: its name, where it goes, and how it stands.
struct SyncLine: View {
    let sync: SyncRow
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(sync.name).font(.headline)
            Text(L("sync.fromTo", sync.from, sync.to)).font(.subheadline).foregroundColor(.secondary)
            if let run = sync.run {
                HStack { ProgressView(); Text(run.stopping ? L("run.stopping") : L("run." + run.step)) }.font(.subheadline)
            } else if sync.signIn != nil {
                Text(L("server.signInAgain")).font(.subheadline).foregroundColor(.red)
            } else if let last = sync.last {
                Text(last.short).font(.subheadline).foregroundColor(last.outcome == "failed" ? .red : .primary)
            } else {
                Text(L("sync.never")).font(.subheadline)
            }
        }
        .padding(.vertical, 2)
    }
}

extension ResultView {
    /// One line on how it ended.
    var short: String {
        switch outcome {
        case "done": return notFound.isEmpty ? L("result.done", added) : L("result.doneMissing", added, notFound.count)
        case "stopped": return L("result.stopped")
        case "interrupted": return L("result.interrupted")
        default: return L("result.failed")
        }
    }
}

/// What went wrong, in the engine's words or, for an "error.…" of the app's own, in Localizable.strings'.
struct ErrorText: View {
    private let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(L(text)).foregroundColor(.red).accessibilityIdentifier("error") }
}
