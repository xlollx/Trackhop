import SwiftUI
import TrackhopEngine

/// A list of songs typed or pasted.
struct PasteView: View {
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var text = ""
    @State private var error: String?

    var body: some View {
        Form {
            Section {
                TextField(L("paste.name"), text: $name).accessibilityIdentifier("pasteName")
                if let error { ErrorText(error) }
            }
            Section {
                TextEditor(text: $text).frame(minHeight: 200).autocorrectionDisabled()
                    .accessibilityLabel(L("paste.songs")).accessibilityIdentifier("pasteText")
            } header: { Text(L("paste.songs")) } footer: { Text(L("paste.note")) }
        }
        .navigationTitle(L("home.paste"))
        .navigationBarTitleDisplayMode(.inline)
        // Both at the top: the keyboard covers what is below the songs.
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button(L("cancel")) { dismiss() } }
            ToolbarItem(placement: .confirmationAction) { Button(L("paste.save"), action: save).disabled(text.isEmpty).accessibilityIdentifier("savePaste") }
        }
    }

    private func save() {
        error = nil
        let given = name.trimmingCharacters(in: .whitespacesAndNewlines)
        model.engine.importText(name: given.isEmpty ? L("paste.defaultName") : given, text: text) { _, problem in
            error = problem
            if problem == nil { dismiss() }
        }
    }
}
