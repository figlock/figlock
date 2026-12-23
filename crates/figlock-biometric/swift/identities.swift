// The credential identity store for the Mac AutoFill extension (docs/adr/0057-mac-autofill-native-first.md).
//
// The desktop app calls this after it has the logins of an unlocked vault, so Safari can offer them by site without
// opening the extension first. Plain C interface for Rust. Returns 0 on success, 1 when the person has not turned
// FigLock on under System Settings > AutoFill & Passwords, 2 for input it cannot read and 3 for any other failure.
// Nothing is logged and nothing but the site, the username and the record id is passed in: no password.

import AuthenticationServices
import Foundation

private struct Identity: Decodable {
    let domain: String
    let username: String
    let record: String
}

private func waitFor(_ work: (@escaping () -> Void) -> Void) {
    let done = DispatchSemaphore(value: 0)
    work { done.signal() }
    done.wait()
}

@_cdecl("figlock_identities_replace")
public func figlock_identities_replace(_ json: UnsafePointer<UInt8>, _ length: Int) -> Int32 {
    guard let identities = try? JSONDecoder().decode([Identity].self, from: Data(bytes: json, count: length)) else {
        return 2
    }
    let store = ASCredentialIdentityStore.shared
    var enabled = false
    waitFor { finish in
        store.getState { state in
            enabled = state.isEnabled
            finish()
        }
    }
    guard enabled else { return 1 }
    let system: [ASPasswordCredentialIdentity] = identities.map {
        ASPasswordCredentialIdentity(
            serviceIdentifier: ASCredentialServiceIdentifier(identifier: $0.domain, type: .domain),
            user: $0.username, recordIdentifier: $0.record)
    }
    // The completion form of this call needs macOS 14, the same floor as the extension itself.
    guard #available(macOS 14.0, *) else { return 3 }
    var ok = false
    waitFor { finish in
        store.replaceCredentialIdentities(system) { success, _ in
            ok = success
            finish()
        }
    }
    return ok ? 0 : 3
}

@_cdecl("figlock_identities_clear")
public func figlock_identities_clear() -> Int32 {
    var ok = false
    waitFor { finish in
        ASCredentialIdentityStore.shared.removeAllCredentialIdentities { success, _ in
            ok = success
            finish()
        }
    }
    return ok ? 0 : 3
}
