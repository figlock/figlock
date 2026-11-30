import Shared
import SwiftUI

/// A text field for a Secret Key or Recovery Key. The dashes go in after every four characters as the key is
/// typed or pasted, and the caret stays beside the character it was beside. The Rust core owns the rules
/// (`FigLockCore.formattedKey`), so the iPhone, the iPad and the desktop app format alike (FIG-323).
struct KeyInputField: View {
    let title: String
    @Binding var text: String
    var axis: Axis = .horizontal
    @State private var selection: TextSelection?

    init(_ title: String, text: Binding<String>, axis: Axis = .horizontal) {
        self.title = title
        _text = text
        self.axis = axis
    }

    var body: some View {
        TextField(title, text: $text, selection: $selection, axis: axis)
            .textInputAutocapitalization(.characters)
            .autocorrectionDisabled()
            .onChange(of: text) { _, new in reformat(new) }
    }

    private func reformat(_ new: String) {
        let caret = caretOffset(in: new)
        let formatted = FigLockCore.formattedKey(new, caret: caret)
        guard formatted.text != new else { return }
        text = formatted.text
        let spot = formatted.text.index(
            formatted.text.startIndex, offsetBy: min(formatted.caret, formatted.text.count))
        selection = TextSelection(insertionPoint: spot)
    }

    /// Where the caret is in `new`, counted in characters; the end when the field reports none.
    private func caretOffset(in new: String) -> Int {
        guard let selection else { return new.count }
        switch selection.indices {
        case .selection(let range):
            guard range.upperBound <= new.endIndex else { return new.count }
            return new.distance(from: new.startIndex, to: range.upperBound)
        default:
            return new.count
        }
    }
}
