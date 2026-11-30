import Testing

@testable import Shared

// The rules live in the Rust core (figlock-core `key_input`); these check the Swift wrapper reaches them.
private let key = "FL1-ABCD-EFGH-JKMN-PQRS-TVWX-YZ01-2345-6789"

@Test func aKeyPastedWithoutDashesGetsThemAndAKeyTypedOneCharacterAtATimeToo() {
    let flat = key.replacingOccurrences(of: "-", with: "").lowercased()
    #expect(FigLockCore.formattedKey(flat, caret: flat.count).text == key)
    var typed = ""
    for character in flat {
        typed.append(character)
        typed = FigLockCore.formattedKey(typed, caret: typed.count).text
    }
    #expect(typed == key)
}

@Test func aTypedDashNeverDoublesAndThePastedKeyIsKept() {
    #expect(FigLockCore.formattedKey("FL1-ABCD-", caret: 9).text == "FL1-ABCD-")
    #expect(FigLockCore.formattedKey("FL1-ABCD--", caret: 10).text == "FL1-ABCD-")
    #expect(FigLockCore.formattedKey("FL1-AB-", caret: 7).text == "FL1-AB")
    var typed = ""
    for character in key {
        typed.append(character)
        #expect(FigLockCore.formattedKey(typed, caret: typed.count).text == typed)
    }
    #expect(FigLockCore.formattedKey(key, caret: key.count).text == key)
}

@Test func theCaretStaysBesideItsCharacterOnAMidStringEdit() {
    let edit = FigLockCore.formattedKey("FL1-ABCXD-EFGH", caret: 8)
    #expect(edit.text == "FL1-ABCX-DEFG-H")
    #expect(edit.caret == 8)
}

@Test func aRecoveryKeyGetsTheSameTreatment() {
    #expect(FigLockCore.formattedKey("flr1abcde", caret: 9).text == "FLR1-ABCD-E")
}
