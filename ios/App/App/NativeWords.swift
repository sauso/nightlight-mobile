import Foundation

// NativeWords.swift: the words the iPhone's NATIVE prompts show a person, by key, and how they are filled in (translations
// phase 8c, #1282): the "Use this secure address?" alert and the "Your server has a new address" alert. The permission texts
// iOS shows from Info.plist are translated by InfoPlist.strings instead; iOS reads that file itself, so no code is involved.
//
// WHY a provider, `(key) -> String`, whose default is `localized`: on a phone, NSLocalizedString reads Localizable.strings
// from the language iOS picked for the app (fr.lproj on a phone set to French, en.lproj otherwise, and en for any key a
// language leaves out). Its `value:` is the English below, so a key that no file has still shows the English. The swiftc
// rules program (build-ios.yml) has no app bundle and no .strings files, so `localized` gives it exactly the English: every
// test written before 8c runs unchanged, and NativeWordsTests builds the other languages from the real .strings files with
// `provider(_:)`. NativeWordsTests also holds en.lproj/Localizable.strings equal to `englishWords`, so the two copies of the
// English cannot drift.
//
// WHAT IS NOT HERE, on purpose: the sentences a plugin rejects a call with (EndpointRules.refusal, ServerConfigPlugin's
// NOT_THE_FOUND_SERVER and the rest) and ServerDiscovery's two failure messages stay English in the code. They are a machine
// contract, not text for a person: the web app's classifyAddRefusal (nativeBridge.js) reads them by their words ("Couldn't
// reach", "different server"), and the bundled setup page recognises them by the whole sentence (www/words.js
// NATIVE_MESSAGES, which a test checks against the native sources) to show its own translated phrase. Translating them here
// would break both. Log lines stay English too: they are for whoever reads the log.
enum NativeWords {

    typealias Provider = (String) -> String

    // ---- Keys: each is a key of en.lproj/Localizable.strings and of every other <language>.lproj/Localizable.strings ----
    // The same names as Android's string resources (NativeWords.kt), so one language list serves both platforms.

    static let secureTitle = "secure_prompt_title"
    static let secureUseIt = "secure_prompt_use_it"
    static let secureDontUseIt = "secure_prompt_dont_use_it"
    // Two whole templates rather than one with an instruction slot: each language can then word the whole message as it reads
    // best, and the guard can require the saved address (%1$@) and the full host (%2$@) in each.
    static let secureBodyTailscale = "secure_prompt_body_tailscale"
    static let secureBodyCustom = "secure_prompt_body_custom"

    static let movedTitle = "moved_prompt_title"
    static let movedNotNow = "moved_prompt_not_now"
    static let movedUseNewAddress = "moved_prompt_use_new_address"
    // %1$@ saved address, %2$@ new address, %3$@ the offered name, %4$@ the short code, %5$@ the name warning: empty, or a
    // line break and movedNameDiffers. The line break is added by the code, so a language never has to start a string with one.
    static let movedBody = "moved_prompt_body"
    static let movedNameDiffers = "moved_prompt_name_differs"

    /// The English, word for word what the app showed before 8c (NativeEnglishFrozenTests pins every message whole). This
    /// platform's wording differs slightly from Android's (the secure instruction, "Saved address" and no blank lines in the
    /// moved message): each keeps the text it always showed. `%1$@`-style placeholders only, so a language can put them in any
    /// order. The moved title and buttons stay constants of MovedServerRules (its tests name them).
    static let englishWords: [String: String] = [
        secureTitle: "Use this secure address?",
        secureUseIt: "Use it",
        secureDontUseIt: "Don't use it",
        secureBodyTailscale: "Your server at %1$@ offered this secure address:\n\n%2$@\n\n"
            + "Only use it if you just turned on the secure address in your server's Settings \u{2192} Remote Access and this name matches.",
        secureBodyCustom: "Your server at %1$@ offered this secure address:\n\n%2$@\n\n"
            + "This is your own address for this server. Continue only if you set up this address yourself.",
        movedTitle: MovedServerRules.title,
        movedNotNow: MovedServerRules.notNowButton,
        movedUseNewAddress: MovedServerRules.useNewAddressButton,
        movedBody: "Nightlight found it again on your Wi-Fi.\nSaved address: %1$@\nNew address: %2$@\nName: %3$@\nCode: %4$@%5$@\n"
            + "Only use it if you recognise this address (check your server or router).",
        movedNameDiffers: "The name is different from the one you saved (\"%1$@\")."
    ]

    /// Every key, in a fixed order, for the tests and the glue.
    static let keys: [String] = [secureTitle, secureUseIt, secureDontUseIt, secureBodyTailscale, secureBodyCustom,
                                 movedTitle, movedNotNow, movedUseNewAddress, movedBody, movedNameDiffers]

    /// The English provider. An unknown key returns itself, not a crash: a typo must not take the prompt down on a phone, and
    /// NativeWordsTests checks every key has its English.
    static let english: Provider = { key in NativeWords.englishWords[key] ?? key }

    /// The phone's language, from the app bundle's Localizable.strings, with the English as the fallback (see the top).
    static let localized: Provider = { key in
        NSLocalizedString(key, tableName: nil, bundle: Bundle.main, value: NativeWords.english(key), comment: "")
    }

    /// A provider from one parsed Localizable.strings dictionary, with the English for a key the dictionary leaves out, as
    /// iOS itself falls back. The tests use it to build every language's prompts from the real files.
    static func provider(_ table: [String: String]) -> Provider {
        return { key in table[key] ?? NativeWords.english(key) }
    }

    /// `key`'s template from `words`, with `args` in its `%1$@`... places. WHY not String(format:): with a translated template
    /// that names an argument that was not passed (`%6$@`), String(format:) reads memory that is not there, which can crash the
    /// app or show garbage. This fills only `%<n>$@` with n from 1 to args.count and `%%`; a template with anything else falls
    /// back to the English one. A template that merely LEAVES OUT an argument is not caught here, on purpose: the guards must
    /// see it (NativeWordsTests checks the built prompts contain the address, the host, the name and the warning), and a
    /// fallback that hid it would let a bad translation pass them.
    static func fill(_ key: String, _ words: Provider, _ args: String...) -> String {
        if let out = substitute(words(key), args) { return out }
        return substitute(english(key), args) ?? english(key)
    }

    /// `template` with `%<n>$@` replaced by `args[n - 1]` and `%%` by `%`, or nil when it has any other `%` sequence or a
    /// number outside 1...args.count. Works on Unicode scalars, so an accented letter next to a placeholder stays whole.
    static func substitute(_ template: String, _ args: [String]) -> String? {
        let scalars = Array(template.unicodeScalars)
        var out = String.UnicodeScalarView()
        var index = 0
        while index < scalars.count {
            let scalar = scalars[index]
            if scalar != "%" {
                out.append(scalar)
                index += 1
                continue
            }
            if index + 1 < scalars.count && scalars[index + 1] == "%" {
                out.append("%")
                index += 2
                continue
            }
            var end = index + 1
            var number = 0
            // ASCII digits only, at most three: a longer number is no placeholder this app uses.
            while end < scalars.count, end - index <= 3, scalars[end].value >= 0x30, scalars[end].value <= 0x39 {
                number = number * 10 + Int(scalars[end].value - 0x30)
                end += 1
            }
            guard end > index + 1, number >= 1, number <= args.count, end + 1 < scalars.count,
                  scalars[end] == "$", scalars[end + 1] == "@" else { return nil }
            out.append(contentsOf: args[number - 1].unicodeScalars)
            index = end + 2
        }
        return String(out)
    }
}

/// The words of one alert, BY NAME: its title, the words that ACCEPT and the words that DECLINE (8c review, Opus M1 and Codex
/// P1). WHY a type and not three strings: AddressPrompt.present took the title and the two button words as a positional pair of
/// strings, so swapping "Use it" and "Don't use it" at a call site compiled, and every test still passed (they checked the word
/// table, not which word went on which button). Now each prompt's rule builds this (PromptGate.alertWords,
/// MovedServerRules.alertWords), the callers hand it over whole, and `label(_:)` is the ONE place a word meets a button, keyed
/// by the same PromptGate.Button that PromptGate.outcome(of:) turns into the decision. NativeWordsTests pins both, per language.
struct AlertWords: Equatable {
    let title: String
    let accept: String
    let decline: String

    /// The words on `button`: the accepting words on the button whose tap PromptGate.outcome(of:) makes `.accepted`.
    func label(_ button: PromptGate.Button) -> String {
        switch button {
        case .accept:
            return accept
        case .decline:
            return decline
        }
    }
}
