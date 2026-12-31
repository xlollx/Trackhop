import SwiftUI
import TrackhopEngine

/// Something to choose in a list.
struct Choice: Identifiable, Equatable {
    let id: String
    let name: String
    var detail = ""
}

/// Makes a sync: a list or a server's playlist, to a new or existing playlist of a server.
struct NewSyncView: View {
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    /// "" is "my lists", otherwise a server's id.
    @State private var source: Choice?
    @State private var from: Choice?
    @State private var target: Choice?
    /// The new playlist's own choice has an empty id.
    @State private var to: Choice? = Choice(id: "", name: L("new.newPlaylist"))
    @State private var name = ""

    private var servers: [Choice] { model.state.servers.map { Choice(id: $0.id, name: $0.name, detail: $0.user) } }
    private var lists: [Choice] { model.state.files.map { Choice(id: $0.id, name: $0.id, detail: L("songs.count", $0.songs)) } }
    private var sources: [Choice] { (lists.isEmpty ? [] : [Choice(id: "", name: L("new.myLists"))]) + servers }
    private var same: Bool { source != nil && source?.id == target?.id && from?.id == to?.id }
    private var ready: Bool { from != nil && target != nil && to != nil && !same }

    var body: some View {
        Form {
            Section {
                ChoiceLink(title: L("new.source"), id: "source", choice: $source) { $0(sources, nil) }
                if let source {
                    ChoiceLink(title: L(source.id.isEmpty ? "new.list" : "new.playlist"), id: "from", choice: $from) { done in
                        if source.id.isEmpty { done(lists, nil) } else { playlists(source.id, done) }
                    }
                }
            } header: { Text(L("new.from")) }
            Section {
                ChoiceLink(title: L("new.server"), id: "target", choice: $target) { $0(servers, nil) }
                if let target {
                    ChoiceLink(title: L("new.playlist"), id: "to", choice: $to) { done in
                        playlists(target.id) { found, error in done([Choice(id: "", name: L("new.newPlaylist"))] + found, error) }
                    }
                }
                if to?.id == "" {
                    TextField(from?.name ?? L("new.name"), text: $name)
                        .accessibilityLabel(L("new.name")).accessibilityIdentifier("newName")
                }
            } header: { Text(L("new.to")) } footer: { Text(L(same ? "new.same" : "new.note")) }
            Section {
                Button(L("new.create")) { create() }.disabled(!ready).accessibilityIdentifier("create")
            }
        }
        .navigationTitle(L("home.newSync"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .cancellationAction) { Button(L("cancel")) { dismiss() } } }
        .onChange(of: source) { _ in from = nil }
        .onChange(of: target) { _ in to = Choice(id: "", name: L("new.newPlaylist")) }
        .onAppear {
            // Nothing to choose where there is one thing only.
            if source == nil, sources.count == 1 || !lists.isEmpty { source = sources.first }
            if target == nil, servers.count == 1 { target = servers.first }
        }
    }

    private func playlists(_ server: String, _ done: @escaping ([Choice], String?) -> Void) {
        model.engine.playlists(serverId: server) { found, error in
            done(found.map { Choice(id: $0.id, name: $0.name, detail: L("songs.count", $0.songs)) }, error)
        }
    }

    private func create() {
        guard let source, let from, let target, let to else { return }
        let id = model.engine.createSync(
            fromServer: source.id.isEmpty ? nil : source.id, fromId: from.id, fromName: from.name,
            toServer: target.id, toId: to.id.isEmpty ? nil : to.id, toName: to.id.isEmpty ? name : to.name)
        model.engine.start(id: id)
        dismiss()
    }
}

/// A row that says what is chosen and opens the list to choose from. `load` gives the choices, at once or after asking a server.
struct ChoiceLink: View {
    let title: String
    let id: String
    @Binding var choice: Choice?
    let load: (@escaping ([Choice], String?) -> Void) -> Void

    var body: some View {
        NavigationLink { ChoiceList(title: title, choice: $choice, load: load) } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.caption).foregroundColor(.secondary)
                Text(choice?.name ?? L("new.choose")).foregroundColor(choice == nil ? .accentColor : .primary)
            }
        }
        .accessibilityIdentifier(id)
    }
}

private struct ChoiceList: View {
    let title: String
    @Binding var choice: Choice?
    let load: (@escaping ([Choice], String?) -> Void) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var all: [Choice]?
    @State private var error: String?

    var body: some View {
        List {
            if let error { ErrorText(error) }
            if let all {
                if all.isEmpty, error == nil { Text(L("new.none")).foregroundColor(.secondary) }
                ForEach(all) { one in
                    Button { choice = one; dismiss() } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(one.name).foregroundColor(.primary)
                                if !one.detail.isEmpty { Text(one.detail).font(.subheadline).foregroundColor(.secondary) }
                            }
                            Spacer()
                            if one.id == choice?.id { Image(systemName: "checkmark").accessibilityLabel(L("new.chosen")) }
                        }
                    }
                    .accessibilityIdentifier("choice." + one.name)
                }
            } else {
                HStack { ProgressView(); Text(L("new.loading")) }
            }
        }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if all == nil { load { all = $0; error = $1 } } }
    }
}
