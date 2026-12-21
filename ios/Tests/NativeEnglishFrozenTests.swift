import Foundation

// NativeEnglishFrozenTests.swift: the English the iPhone's native prompts and permission texts show, pinned WHOLE before
// translations phase 8c (#1282) moves those words into Localizable.strings and InfoPlist.strings. PromptGateTests and
// MovedServerRulesTests check the parts a person relies on (the full host, both addresses, the name warning) with `contains`;
// these pin every character, line breaks included, so moving the words cannot change an English phone's text by a space.
// Fixtures are documentation addresses and invented names.

/// A file of this repo, from the directory the program runs in: CI runs it from the checkout's root (build-ios.yml).
func repoPath(_ relative: String) -> String {
    return FileManager.default.currentDirectoryPath + "/" + relative
}

/// The text of a repo file, or nil with a failed check naming it (a missing file must fail, never skip).
func repoText(_ relative: String, file: String = #file, line: Int = #line) -> String? {
    let text = try? String(contentsOfFile: repoPath(relative), encoding: .utf8)
    check(text != nil, "missing or unreadable: " + relative + " (the program must run from the repo root)", file: file, line: line)
    return text
}

func runNativeEnglishFrozenTests() {
    let saved = "http://192.168.1.50:4000"
    let old = "http://192.168.1.50:4000"
    let moved = "http://192.168.1.51:4000"

    test("frozen English: the secure-address prompt for a Tailscale address, word for word") {
        checkEqual(PromptGate.promptBody(savedAddress: saved, candidate: "https://nightlight.example-tailnet.ts.net"),
                   "Your server at http://192.168.1.50:4000 offered this secure address:\n\nnightlight.example-tailnet.ts.net\n\n"
                   + "Only use it if you just turned on the secure address in your server's Settings \u{2192} Remote Access and this name matches.")
    }

    test("frozen English: the secure-address prompt for a custom address, word for word") {
        checkEqual(PromptGate.promptBody(savedAddress: saved, candidate: "https://nightlight.example.com:8443"),
                   "Your server at http://192.168.1.50:4000 offered this secure address:\n\nnightlight.example.com:8443\n\n"
                   + "This is your own address for this server. Continue only if you set up this address yourself.")
    }

    test("frozen English: the moved-server prompt with an unchanged name, word for word") {
        checkEqual(MovedServerRules.promptMessage(oldUrl: old, newUrl: moved, offeredName: "Demo Server", storedName: "Demo Server",
                                                  fingerprint: "4f1c2b9e"),
                   "Nightlight found it again on your Wi-Fi.\nSaved address: http://192.168.1.50:4000\nNew address: http://192.168.1.51:4000\n"
                   + "Name: Demo Server\nCode: 4f1c2b9e\nOnly use it if you recognise this address (check your server or router).")
    }

    test("frozen English: the moved-server prompt with a changed name, word for word") {
        checkEqual(MovedServerRules.promptMessage(oldUrl: old, newUrl: moved, offeredName: "New Name", storedName: "Old Name",
                                                  fingerprint: "4f1c2b9e"),
                   "Nightlight found it again on your Wi-Fi.\nSaved address: http://192.168.1.50:4000\nNew address: http://192.168.1.51:4000\n"
                   + "Name: New Name\nCode: 4f1c2b9e\nThe name is different from the one you saved (\"Old Name\").\n"
                   + "Only use it if you recognise this address (check your server or router).")
    }

    test("frozen English: the moved-server prompt with no offered name shows Nightlight, word for word") {
        checkEqual(MovedServerRules.promptMessage(oldUrl: old, newUrl: moved, offeredName: nil, storedName: nil, fingerprint: "4f1c2b9e"),
                   "Nightlight found it again on your Wi-Fi.\nSaved address: http://192.168.1.50:4000\nNew address: http://192.168.1.51:4000\n"
                   + "Name: Nightlight\nCode: 4f1c2b9e\nOnly use it if you recognise this address (check your server or router).")
    }

    // The alert itself (AddressPrompt, ServerConfigPlugin.swift) imports UIKit, which this program cannot compile, so today's
    // title and buttons are pinned as the literals in its source. A source pin is the last resort (workspace rule): phase 8c
    // replaces it with a check of the words through the rules.
    test("frozen English: the secure-address alert's title and buttons, as ServerConfigPlugin.swift has them today") {
        guard let plugin = repoText("ios/App/App/ServerConfigPlugin.swift") else { return }
        check(plugin.contains("static let title: String = \"Use this secure address?\""), "the alert title changed")
        check(plugin.contains("declineButton: \"Don't use it\", acceptButton: \"Use it\""), "the alert buttons changed")
    }

    test("frozen English: the permission texts iOS shows from Info.plist") {
        guard let plist = NSDictionary(contentsOfFile: repoPath("ios/App/App/Info.plist")) as? [String: Any] else {
            check(false, "Info.plist did not parse")
            return
        }
        checkEqual(plist["NSMicrophoneUsageDescription"] as? String,
                   "Nightlight uses the microphone for two-way audio \u{2014} hold to talk through a camera's speaker.")
        checkEqual(plist["NSLocalNetworkUsageDescription"] as? String,
                   "Nightlight looks for your server on your Wi-Fi, so you do not have to type its address.")
    }
}
