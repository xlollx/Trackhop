import SwiftUI
import TrackhopEngine

/// Adds a server, or signs in again to `server`.
struct ServerForm: View {
    let server: ServerRow?
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @State private var url: String
    @State private var away: String
    @State private var user: String
    @State private var password = ""
    @State private var working = false
    @State private var error: String?
    /// The return key goes to the field after, and signs in from the last: the keyboard covers the button.
    @FocusState private var focus: Int?

    init(server: ServerRow?) {
        self.server = server
        _url = State(initialValue: server?.address ?? "")
        _away = State(initialValue: server?.away ?? "")
        _user = State(initialValue: server?.user ?? "")
    }

    var body: some View {
        Form {
            Section {
                address(L("server.address"), example: "http://192.168.1.10:4533", $url, id: "url", place: 1)
                address(L("server.away"), example: "https://music.example.com", $away, id: "away", place: 2)
            } footer: { Text(L("server.address.note")) }
            Section {
                field(L("server.user")) {
                    TextField("", text: $user).textContentType(.username).textInputAutocapitalization(.never).autocorrectionDisabled()
                        .accessibilityLabel(L("server.user")).accessibilityIdentifier("user").focused($focus, equals: 3).submitLabel(.next)
                }
                field(L("server.password")) {
                    SecureField("", text: $password).textContentType(.password)
                        .accessibilityLabel(L("server.password")).accessibilityIdentifier("password").focused($focus, equals: 4).submitLabel(.go)
                }
            } footer: { Text(L("server.password.note")) }
            Section {
                Button(action: save) {
                    if working { HStack { ProgressView(); Text(L("server.checking")) } } else { Text(L("server.save")) }
                }
                .disabled(!ready)
                .accessibilityIdentifier("saveServer")
                if let error {
                    ErrorText(error)
                    Text(L("server.error.note")).font(.footnote).foregroundColor(.secondary)
                }
            }
        }
        .onSubmit { if let at = focus, at < 4 { focus = at + 1 } else { save() } }
        .navigationTitle(L(server == nil ? "server.add" : "server.again"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .cancellationAction) { Button(L("cancel")) { dismiss() } } }
    }

    /// A field with its name above it: a name inside it goes away as soon as something is typed.
    private func field<F: View>(_ name: String, @ViewBuilder _ content: () -> F) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(name).font(.caption).foregroundColor(.secondary).accessibilityHidden(true)
            content()
        }
    }

    private func address(_ name: String, example: String, _ text: Binding<String>, id: String, place: Int) -> some View {
        field(name) {
            TextField(example, text: text).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                .accessibilityLabel(name).accessibilityIdentifier(id).focused($focus, equals: place).submitLabel(.next)
        }
    }

    private var ready: Bool { !(working || url.isEmpty || user.isEmpty || password.isEmpty) }

    private func save() {
        guard ready else { return }
        working = true
        error = nil
        model.engine.saveServer(id: server?.id, url: url, away: away, user: user, password: password) {
            working = false
            error = $0
            if $0 == nil { dismiss() }
        }
    }
}

/// A server already added.
struct ServerView: View {
    let id: String
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @State private var signingIn = false
    @State private var asking = false

    var body: some View {
        List {
            if let server = model.state.servers.first(where: { $0.id == id }) {
                Section {
                    Fact(L("server.address"), server.address)
                    if !server.away.isEmpty { Fact(L("server.away"), server.away) }
                    Fact(L("server.user"), server.user)
                }
                Section {
                    Button(L("server.again")) { signingIn = true }
                    Button(L("server.remove"), role: .destructive) { asking = true }
                        .confirmationDialog(L("server.remove.ask"), isPresented: $asking, titleVisibility: .visible) {
                            Button(L("server.remove"), role: .destructive) { dismiss(); model.engine.removeServer(id: id) }
                        }
                }
                .sheet(isPresented: $signingIn) {
                    NavigationView { ServerForm(server: server) }.navigationViewStyle(.stack).environmentObject(model)
                }
            }
        }
        .navigationTitle(L("server.title"))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// A name and its value, one above the other: a long value or a large text never pushes the other away.
struct Fact: View {
    private let name: String
    private let value: String
    init(_ name: String, _ value: String) { self.name = name; self.value = value }
    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(name).font(.caption).foregroundColor(.secondary)
            Text(value)
        }
        .accessibilityElement(children: .combine)
    }
}
