import Shared
import SwiftUI

/// A text field for a Secret Key, Recovery Key or pairing code. The dashes go in after every four characters as
/// the key is typed or pasted, and the caret stays beside the character it was beside. The Rust core owns the
/// rules (`FigLockCore.formattedKey`, `FigLockCore.formattedInviteCode`), so every app formats alike (FIG-323,
/// FIG-437).
struct KeyInputField: View {
    enum Format {
        /// A Secret Key (`FL1-...`) or Recovery Key (`FLR1-...`).
        case key
        /// A pairing code (`XXXX-XXXX-XXXX-XXXX-XXXX`).
        case inviteCode
    }

    let title: String
    @Binding var text: String
    var axis: Axis = .horizontal
    var format: Format = .key
    /// Held outside `@State` so a caret move alone never re-renders the field mid-keystroke; that drops characters
    /// from fast typing. The box is read and written only around a reformat.
    @State private var box = SelectionBox()

    init(_ title: String, text: Binding<String>, axis: Axis = .horizontal, format: Format = .key) {
        self.title = title
        _text = text
        self.axis = axis
        self.format = format
    }

    var body: some View {
        TextField(title, text: $text, selection: Binding(get: { box.value }, set: { box.value = $0 }), axis: axis)
            .textInputAutocapitalization(.characters)
            .autocorrectionDisabled()
            .onChange(of: text) { _, new in reformat(new) }
    }

    private func reformat(_ new: String) {
        let caret = caretOffset(in: new)
        let formatted =
            switch format {
            case .key: FigLockCore.formattedKey(new, caret: caret)
            case .inviteCode: FigLockCore.formattedInviteCode(new, caret: caret)
            }
        guard formatted.text != new else { return }
        text = formatted.text
        let spot = formatted.text.index(
            formatted.text.startIndex, offsetBy: min(formatted.caret, formatted.text.count))
        box.value = TextSelection(insertionPoint: spot)
    }

    /// Where the caret is in `new`, counted in characters; the end when the field reports none.
    private func caretOffset(in new: String) -> Int {
        guard let selection = box.value else { return new.count }
        switch selection.indices {
        case .selection(let range):
            guard range.upperBound <= new.endIndex else { return new.count }
            return new.distance(from: new.startIndex, to: range.upperBound)
        default:
            return new.count
        }
    }
}

/// A plain reference holder: changing `value` does not invalidate any view.
final class SelectionBox {
    var value: TextSelection?
}
