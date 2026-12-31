import Foundation

// NativeWordsTests.swift: the guards on the iPhone's translated native words (translations phase 8c, #1282). They read EVERY
// <language>.lproj folder of ios/App/App, so a language added later is checked without editing this file:
//  - en.lproj/Localizable.strings equals NativeWords.englishWords, and en.lproj/InfoPlist.strings equals Info.plist's own
//    values, so an English phone's text cannot change by moving it into files;
//  - every language has the same keys and the same %1$@... placeholders as the English, and every string fills;
//  - the prompts BUILT from each language's real Localizable.strings still show what a person relies on to decide: the secure
//    prompt shows the saved address and the FULL offered host (fixtures where one looks like the other, so a translation that
//    shows the wrong one, or only part of the host, fails) with the host alone on its line, and the moved prompt shows both
//    addresses, the offered name and the code, each on its own line in the English order, and the changed-name warning;
//  - every shipped language has a PINNED row, written out and checked by a person: its exact button words and the exact text
//    of both prompts from the hostile fixtures (the checks above see that a value is there, not what the words around it say);
//  - no decision depends on a button's words, and the accepting words go on the button that accepts (AlertWords.label);
//  - every language folder is registered in project.pbxproj (knownRegions, the variant groups, the Resources phase): a folder
//    Xcode does not know about is silently left out of the app, and no build fails.
// Fixtures are documentation-style addresses and invented names.

/// Every language the app ships native words for: the <language>.lproj folders of ios/App/App. Base.lproj holds the
/// storyboards, not words, and is left out.
func nativeLanguages() -> [String] {
    let names = (try? FileManager.default.contentsOfDirectory(atPath: repoPath("ios/App/App"))) ?? []
    return names.filter { $0.hasSuffix(".lproj") && $0 != "Base.lproj" }
        .map { String($0.dropLast(".lproj".count)) }
        .sorted()
}

/// One .strings file, parsed by the same property-list reader iOS uses, or nil with a failed check naming it. A key written
/// twice is a failed check too: the reader keeps only the last one, silently.
func stringsTable(_ relative: String, file: String = #file, line: Int = #line) -> [String: String]? {
    guard let data = FileManager.default.contents(atPath: repoPath(relative)),
          let text = String(data: data, encoding: .utf8) else {
        check(false, "missing or not UTF-8: " + relative, file: file, line: line)
        return nil
    }
    let parsed = try? PropertyListSerialization.propertyList(from: data, options: [], format: nil)
    guard let table = parsed as? [String: String] else {
        check(false, "does not parse as a .strings file: " + relative, file: file, line: line)
        return nil
    }
    // Each entry is one line starting with its quoted key (the files' own layout), so the entry lines count the keys written.
    let entryLines = text.components(separatedBy: "\n").filter { $0.trimmingCharacters(in: .whitespaces).hasPrefix("\"") }
    check(entryLines.count == table.count, relative + ": \(entryLines.count) entries but \(table.count) keys (a key written twice?)",
          file: file, line: line)
    return table
}

/// The placeholder numbers a template uses (`%2$@` gives 2).
func nativePlaceholders(_ template: String) -> Set<Int> {
    guard let regex = try? NSRegularExpression(pattern: "%([0-9]+)\\$@", options: []) else { return [] }
    let ns = template as NSString
    let matches = regex.matches(in: template, options: [], range: NSRange(location: 0, length: ns.length))
    return Set(matches.compactMap { Int(ns.substring(with: $0.range(at: 1))) })
}

/// The Localizable.strings provider of `language`, from the real file (nil, with a failed check, if it is missing).
func nativeWordsOf(_ language: String) -> NativeWords.Provider? {
    guard let table = stringsTable("ios/App/App/\(language).lproj/Localizable.strings") else { return nil }
    return NativeWords.provider(table)
}

/// One shipped language's known-good words, written out by hand (see "The pinned rows" in runNativeWordsTests for why).
struct PinnedLanguage {
    let secure: AlertWords
    let moved: AlertWords
    // The prompts from the guards' hostile fixtures: secure for the custom and the Tailscale address, moved with a changed name.
    let secureCustom: String
    let secureTailscale: String
    let movedMessage: String
}

// One function per row, each string argument typed, so the compiler never has to infer one large literal.
func pinnedEnglish() -> PinnedLanguage {
    let custom: String = "Your server at http://nightlight.home.example.org:4000 offered this secure address:\n\n"
        + "nightlight.home.example.org.x7q-secure.example.net:8443\n\n"
        + "This is your own address for this server. Continue only if you set up this address yourself."
    let tailscale: String = "Your server at http://nightlight-home-x7q.local:4000 offered this secure address:\n\n"
        + "nightlight-home-x7q.tail9z3k.ts.net\n\n"
        + "Only use it if you just turned on the secure address in your server's Settings \u{2192} Remote Access and this name matches."
    let moved: String = "Nightlight found it again on your Wi-Fi.\nSaved address: http://192.168.1.50:4000\n"
        + "New address: http://10.0.0.77:4001\nName: Offered-x7q\nCode: 9e8d7c6b\n"
        + "The name is different from the one you saved (\"Stored-k3m\").\n"
        + "Only use it if you recognise this address (check your server or router)."
    return PinnedLanguage(secure: AlertWords(title: "Use this secure address?", accept: "Use it", decline: "Don't use it"),
                          moved: AlertWords(title: "Your server has a new address", accept: "Use new address", decline: "Not now"),
                          secureCustom: custom, secureTailscale: tailscale, movedMessage: moved)
}

// Checked by the author against the English; French is a machine draft that no native reader has seen yet.
func pinnedFrench() -> PinnedLanguage {
    let custom: String = "Votre serveur à l’adresse http://nightlight.home.example.org:4000 propose cette adresse sécurisée :\n\n"
        + "nightlight.home.example.org.x7q-secure.example.net:8443\n\n"
        + "Il s’agit de votre propre adresse pour ce serveur. Ne continuez que si vous avez configuré cette adresse vous-même."
    let tailscale: String = "Votre serveur à l’adresse http://nightlight-home-x7q.local:4000 propose cette adresse sécurisée :\n\n"
        + "nightlight-home-x7q.tail9z3k.ts.net\n\n"
        + "Ne l’utilisez que si vous venez d’activer l’adresse sécurisée dans les Paramètres \u{2192} Accès à distance de votre "
        + "serveur et que ce nom correspond."
    let moved: String = "Nightlight l’a retrouvé sur votre Wi-Fi.\nAdresse enregistrée : http://192.168.1.50:4000\n"
        + "Nouvelle adresse : http://10.0.0.77:4001\nNom : Offered-x7q\nCode : 9e8d7c6b\n"
        + "Ce nom diffère de celui que vous aviez enregistré (« Stored-k3m »).\n"
        + "Ne l’utilisez que si vous reconnaissez cette adresse (vérifiez sur votre serveur ou votre routeur)."
    return PinnedLanguage(secure: AlertWords(title: "Utiliser cette adresse sécurisée ?", accept: "L’utiliser", decline: "Ne pas l’utiliser"),
                          moved: AlertWords(title: "Votre serveur a une nouvelle adresse", accept: "Utiliser la nouvelle adresse",
                                            decline: "Plus tard"),
                          secureCustom: custom, secureTailscale: tailscale, movedMessage: moved)
}

func runNativeWordsTests() {
    let languages = nativeLanguages()
    // Recognisable markers, one per placeholder, so a filled string shows which argument landed where.
    let samples = ["arg1-q7z", "arg2-q7z", "arg3-q7z", "arg4-q7z", "arg5-q7z", "arg6-q7z", "arg7-q7z", "arg8-q7z", "arg9-q7z"]

    test("native words: English and French are shipped, each with both .strings files that parse") {
        check(languages.contains("en"), "no en.lproj")
        check(languages.contains("fr"), "no fr.lproj")
        for language in languages {
            _ = stringsTable("ios/App/App/\(language).lproj/Localizable.strings")
            _ = stringsTable("ios/App/App/\(language).lproj/InfoPlist.strings")
        }
    }

    test("native words: NativeWords.keys lists every English key exactly once") {
        checkEqual(Set(NativeWords.keys).count, NativeWords.keys.count, "a key listed twice")
        checkEqual(Set(NativeWords.keys), Set(NativeWords.englishWords.keys))
        for key in NativeWords.keys {
            check(NativeWords.english(key) != key, "no English for " + key)
        }
    }

    test("native words: en.lproj/Localizable.strings is the English in the code, word for word") {
        guard let table = stringsTable("ios/App/App/en.lproj/Localizable.strings") else { return }
        checkEqual(table, NativeWords.englishWords)
    }

    // The swiftc program has no app bundle, so the default provider gives the English: what the frozen tests rely on.
    test("native words: with no app bundle the phone's-language provider gives the English") {
        for key in NativeWords.keys {
            checkEqual(NativeWords.localized(key), NativeWords.english(key), key)
        }
    }

    test("native words: every language has exactly the English keys") {
        for language in languages {
            guard let table = stringsTable("ios/App/App/\(language).lproj/Localizable.strings") else { continue }
            checkEqual(Set(table.keys), Set(NativeWords.englishWords.keys), language)
        }
    }

    test("native words: every language keeps every placeholder of every string") {
        for language in languages {
            guard let table = stringsTable("ios/App/App/\(language).lproj/Localizable.strings") else { continue }
            for key in NativeWords.keys {
                checkEqual(nativePlaceholders(table[key] ?? ""), nativePlaceholders(NativeWords.english(key)), language + " " + key)
            }
        }
    }

    test("native words: every string of every language fills with sample arguments") {
        for language in languages {
            guard let table = stringsTable("ios/App/App/\(language).lproj/Localizable.strings") else { continue }
            for (key, template) in table {
                check(!template.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, language + " " + key + " is blank")
                guard let filled = NativeWords.substitute(template, samples) else {
                    check(false, language + " " + key + " has a % that is neither %<n>$@ nor %%")
                    continue
                }
                for number in nativePlaceholders(template) {
                    check(filled.contains(samples[number - 1]), language + " " + key + " lost argument \(number)")
                }
                check(!filled.contains("$@"), language + " " + key + " left a placeholder unfilled")
            }
        }
    }

    // THE GUARD for the secure-address prompt. The saved address and the offered host share their start on purpose: a
    // translation that shows %1$@ where %2$@ belongs still contains "nightlight.home.example.org", but not the full host.
    test("native words: the secure prompt in every language shows the saved address and the FULL offered host") {
        let savedLookalike = "http://nightlight.home.example.org:4000"
        let custom = "https://nightlight.home.example.org.x7q-secure.example.net:8443"
        let tailscaleSaved = "http://nightlight-home-x7q.local:4000"
        let tailscale = "https://nightlight-home-x7q.tail9z3k.ts.net"
        check(EndpointRules.isCustomUrl(custom), "fixture: the custom address must be a custom address")
        check(EndpointRules.isTailscaleUrl(tailscale) && !EndpointRules.isCustomUrl(tailscale), "fixture: the Tailscale address")
        for language in languages {
            guard let words = nativeWordsOf(language) else { continue }
            let customBody = PromptGate.promptBody(savedAddress: savedLookalike, candidate: custom, words: words)
            check(customBody.contains(savedLookalike), language + ": the custom prompt lost the saved address")
            check(customBody.contains("nightlight.home.example.org.x7q-secure.example.net:8443"),
                  language + ": the custom prompt lost the full host")
            checkEqual(customBody, NativeWords.fill(NativeWords.secureBodyCustom, words, savedLookalike,
                                                    "nightlight.home.example.org.x7q-secure.example.net:8443"), language)
            let tailscaleBody = PromptGate.promptBody(savedAddress: tailscaleSaved, candidate: tailscale, words: words)
            check(tailscaleBody.contains(tailscaleSaved), language + ": the Tailscale prompt lost the saved address")
            check(tailscaleBody.contains("nightlight-home-x7q.tail9z3k.ts.net"), language + ": the Tailscale prompt lost the full host")
            checkEqual(tailscaleBody, NativeWords.fill(NativeWords.secureBodyTailscale, words, tailscaleSaved,
                                                       "nightlight-home-x7q.tail9z3k.ts.net"), language)
            // The host ALONE on its own line, as in English: a translation that swapped the two places (the saved address on
            // the host's line, the host inside the sentence) still contains both, and only this sees it (8c review).
            check(customBody.components(separatedBy: "\n").contains("nightlight.home.example.org.x7q-secure.example.net:8443"),
                  language + ": the custom host is not alone on its own line")
            check(tailscaleBody.components(separatedBy: "\n").contains("nightlight-home-x7q.tail9z3k.ts.net"),
                  language + ": the Tailscale host is not alone on its own line")
            check(NativeWords.fill(NativeWords.secureBodyCustom, words, "a", "b")
                  != NativeWords.fill(NativeWords.secureBodyTailscale, words, "a", "b"),
                  language + ": the custom and Tailscale instructions are the same text")
        }
    }

    // THE GUARD for the moved-server prompt.
    test("native words: the moved prompt in every language shows both addresses, the name, the code and the name warning") {
        let old = "http://192.168.1.50:4000"
        let new = "http://10.0.0.77:4001"
        for language in languages {
            guard let words = nativeWordsOf(language) else { continue }
            let renamed = MovedServerRules.promptMessage(oldUrl: old, newUrl: new, offeredName: "Offered-x7q",
                                                         storedName: "Stored-k3m", fingerprint: "9e8d7c6b", words: words)
            check(renamed.contains(old), language + ": lost the saved address")
            check(renamed.contains(new), language + ": lost the new address")
            check(renamed.contains("Offered-x7q"), language + ": lost the offered name")
            check(renamed.contains("9e8d7c6b"), language + ": lost the code")
            check(renamed.contains("Stored-k3m"), language + ": lost the saved name in the warning")
            check(renamed.contains("\n" + NativeWords.fill(NativeWords.movedNameDiffers, words, "Stored-k3m")),
                  language + ": lost the changed-name warning")
            let same = MovedServerRules.promptMessage(oldUrl: old, newUrl: new, offeredName: "Offered-x7q",
                                                      storedName: "Offered-x7q", fingerprint: "9e8d7c6b", words: words)
            check(!same.contains(NativeWords.fill(NativeWords.movedNameDiffers, words, "Offered-x7q")),
                  language + ": warned about a name that did not change")
            let unnamed = MovedServerRules.promptMessage(oldUrl: old, newUrl: new, offeredName: nil, storedName: nil,
                                                         fingerprint: "9e8d7c6b", words: words)
            check(unnamed.contains(DiscoveryRules.DEFAULT_NAME), language + ": no name shown when the server sent none")
        }
    }

    // Each value on a line of its own, in the English order: saved address, new address, name, code; then the warning on a
    // line of its own. A translation that swapped two places (old and new, or name and code) keeps every value, so `contains`
    // passes; the order does not (8c review). A language that needs another order changes this test and its pinned row.
    test("native words: the moved prompt in every language keeps each value on its own line, in the English order") {
        let values = ["http://192.168.1.50:4000", "http://10.0.0.77:4001", "Offered-x7q", "9e8d7c6b", "Stored-k3m"]
        for language in languages {
            guard let words = nativeWordsOf(language) else { continue }
            let message = MovedServerRules.promptMessage(oldUrl: values[0], newUrl: values[1], offeredName: values[2],
                                                         storedName: values[4], fingerprint: values[3], words: words)
            let lines = message.components(separatedBy: "\n")
            var at: [Int] = []
            for value in values {
                checkEqual(lines.filter { $0.contains(value) }.count, 1, language + ": " + value + " is not on exactly one line")
                at.append(lines.firstIndex { $0.contains(value) } ?? -1)
            }
            check(at[0] >= 0 && at[0] < at[1] && at[1] < at[2] && at[2] < at[3],
                  language + ": saved address, new address, name and code are not in that order")
            check(at[4] >= 0 && !at[0..<4].contains(at[4]), language + ": the warning shares a line with another value")
        }
    }

    // ---- The pinned rows: what each shipped language must show, checked by a person ----
    //
    // WHY (8c review, Codex P1 and Opus M2): the checks above prove a value is THERE, not what the words around it say: a
    // translation that swapped "use it" and "don't use it", or whose warning said the names MATCH, passes all of them. A row is
    // written out by hand and checked once by someone who reads the language; any later change to that language's file then
    // fails here until its row is changed too, on purpose. The French row was checked by the author against the English
    // (French is a machine draft; no native reader has seen it). Adding a language means adding its row: the first test below
    // fails until it is there. The prompts use the hostile fixtures of the guards above (secure: custom and Tailscale; moved:
    // a changed name, so the warning is in it).
    let pinned: [String: PinnedLanguage] = ["en": pinnedEnglish(), "fr": pinnedFrench()]

    test("native words: every shipped language has a pinned row, and every pinned row is shipped") {
        checkEqual(Set(pinned.keys), Set(languages), "add the new language's row to `pinned` (docs/platforms.md, Adding a language)")
    }

    test("native words: each shipped language shows exactly its pinned words and prompts") {
        for language in languages {
            guard let row = pinned[language], let words = nativeWordsOf(language) else { continue }
            checkEqual(PromptGate.alertWords(words: words), row.secure, language + ": the secure-address alert's words")
            checkEqual(MovedServerRules.alertWords(words: words), row.moved, language + ": the moved-server alert's words")
            checkEqual(PromptGate.promptBody(savedAddress: "http://nightlight.home.example.org:4000",
                                             candidate: "https://nightlight.home.example.org.x7q-secure.example.net:8443", words: words),
                       row.secureCustom, language + ": the custom secure prompt")
            checkEqual(PromptGate.promptBody(savedAddress: "http://nightlight-home-x7q.local:4000",
                                             candidate: "https://nightlight-home-x7q.tail9z3k.ts.net", words: words),
                       row.secureTailscale, language + ": the Tailscale secure prompt")
            checkEqual(MovedServerRules.promptMessage(oldUrl: "http://192.168.1.50:4000", newUrl: "http://10.0.0.77:4001",
                                                      offeredName: "Offered-x7q", storedName: "Stored-k3m",
                                                      fingerprint: "9e8d7c6b", words: words),
                       row.movedMessage, language + ": the moved-server prompt")
        }
    }

    // Which words go on which button: AddressPrompt takes AlertWords whole, and AlertWords.label is keyed by the same Button
    // that PromptGate.outcome(of:) decides by. So the accepting words sit on the button that accepts, in every language.
    test("native words: the accepting words go on the button that accepts, in English and in every shipped language") {
        checkEqual(PromptGate.alertWords(), AlertWords(title: "Use this secure address?", accept: "Use it", decline: "Don't use it"))
        checkEqual(MovedServerRules.alertWords(),
                   AlertWords(title: "Your server has a new address", accept: "Use new address", decline: "Not now"))
        for language in languages {
            guard let words = nativeWordsOf(language) else { continue }
            for alert in [PromptGate.alertWords(words: words), MovedServerRules.alertWords(words: words)] {
                checkEqual(alert.label(.accept), alert.accept, language + ": " + alert.title)
                checkEqual(alert.label(.decline), alert.decline, language + ": " + alert.title)
                check(alert.accept != alert.decline, language + ": " + alert.title + ": both buttons read the same")
            }
        }
        checkEqual(PromptGate.outcome(of: .accept), PromptGate.Outcome.accepted)
        checkEqual(PromptGate.outcome(of: .decline), PromptGate.Outcome.declined)
    }

    test("native words: each alert's buttons are two different, non-blank words in every language") {
        for language in languages {
            guard let words = nativeWordsOf(language) else { continue }
            for (title, decline, accept) in [(NativeWords.secureTitle, NativeWords.secureDontUseIt, NativeWords.secureUseIt),
                                             (NativeWords.movedTitle, NativeWords.movedNotNow, NativeWords.movedUseNewAddress)] {
                check(!words(title).trimmingCharacters(in: .whitespaces).isEmpty, language + ": blank " + title)
                check(!words(decline).trimmingCharacters(in: .whitespaces).isEmpty, language + ": blank " + decline)
                check(!words(accept).trimmingCharacters(in: .whitespaces).isEmpty, language + ": blank " + accept)
                check(words(decline) != words(accept), language + ": " + decline + " and " + accept + " read the same")
            }
        }
    }

    // The alert's actions pass the Button they are; nothing reads a title. With the French titles (which differ from the
    // English), the outcomes and what they store are exactly the English ones.
    test("native words: a translated button title never changes what the tap decides") {
        guard let french = nativeWordsOf("fr") else { return }
        check(french(NativeWords.secureUseIt) != NativeWords.english(NativeWords.secureUseIt), "fixture: French must differ")
        check(french(NativeWords.secureDontUseIt) != NativeWords.english(NativeWords.secureDontUseIt), "fixture: French must differ")
        checkEqual(PromptGate.outcome(of: .accept), PromptGate.Outcome.accepted)
        checkEqual(PromptGate.outcome(of: .decline), PromptGate.Outcome.declined)
        check(PromptGate.refusal(after: PromptGate.outcome(of: .accept)) == nil, "an accept must write")
        check(PromptGate.refusal(after: PromptGate.outcome(of: .decline)) == .notAccepted, "a decline must refuse")
        checkEqual(PromptGate.declineChange(after: PromptGate.outcome(of: .decline), candidate: "https://a.ts.net", nowWallMs: 5),
                   PromptGate.DeclineChange.store(PromptGate.DeclineRecord(candidate: "https://a.ts.net", atWallMs: 5)))
    }

    test("native words: a template that cannot be filled falls back to the English; one that drops a value does not") {
        let broken: NativeWords.Provider = { _ in "Broken %q %2$@" }
        checkEqual(NativeWords.fill(NativeWords.movedNameDiffers, broken, "Name"),
                   "The name is different from the one you saved (\"Name\").")
        let tooHigh: NativeWords.Provider = { _ in "Too high %6$@" }
        checkEqual(NativeWords.fill(NativeWords.movedNameDiffers, tooHigh, "Name"),
                   "The name is different from the one you saved (\"Name\").")
        // A dropped value must reach the guards above, not be hidden by the fallback.
        let dropped: NativeWords.Provider = { _ in "Only %1$@" }
        checkEqual(NativeWords.fill(NativeWords.secureBodyCustom, dropped, "first", "second"), "Only first")
        checkEqual(NativeWords.substitute("100%% %1$@ é%1$@", ["x"]), "100% x éx")
        // A value is inserted as it is, never read again for placeholders.
        checkEqual(NativeWords.substitute("%1$@ %2$@", ["%2$@", "b"]), "%2$@ b")
    }

    test("native words: en.lproj/InfoPlist.strings is Info.plist's own English, and every language has every permission text") {
        guard let plist = NSDictionary(contentsOfFile: repoPath("ios/App/App/Info.plist")) as? [String: Any] else {
            check(false, "Info.plist did not parse")
            return
        }
        let usageKeys = Set(plist.keys.filter { $0.hasPrefix("NS") && $0.hasSuffix("UsageDescription") })
        check(usageKeys.contains("NSMicrophoneUsageDescription") && usageKeys.contains("NSLocalNetworkUsageDescription"),
              "Info.plist lost a permission text")
        guard let english = stringsTable("ios/App/App/en.lproj/InfoPlist.strings") else { return }
        for key in usageKeys {
            checkEqual(english[key], plist[key] as? String, "en " + key)
        }
        for language in languages {
            guard let table = stringsTable("ios/App/App/\(language).lproj/InfoPlist.strings") else { continue }
            checkEqual(Set(table.keys), Set(english.keys), language)
            for key in usageKeys {
                check(!(table[key] ?? "").trimmingCharacters(in: .whitespaces).isEmpty, language + " has no " + key)
            }
        }
    }

    // Read as the property list it is (the same reader as above), not as text: what is checked is the structure Xcode builds
    // from, so a reformatted file still passes and a missing link fails.
    test("native words: every language folder is registered in project.pbxproj") {
        let path = "ios/App/App.xcodeproj/project.pbxproj"
        guard let data = FileManager.default.contents(atPath: repoPath(path)),
              let root = (try? PropertyListSerialization.propertyList(from: data, options: [], format: nil)) as? [String: Any],
              let objects = root["objects"] as? [String: [String: Any]] else {
            check(false, path + " did not parse")
            return
        }
        let project = objects.values.first { ($0["isa"] as? String) == "PBXProject" }
        let regions = Set((project?["knownRegions"] as? [String]) ?? [])
        let resources = objects.values.filter { ($0["isa"] as? String) == "PBXResourcesBuildPhase" }
            .flatMap { ($0["files"] as? [String]) ?? [] }
        for language in languages {
            check(regions.contains(language), "knownRegions lacks " + language)
        }
        for fileName in ["Localizable.strings", "InfoPlist.strings"] {
            let groups = objects.filter { ($0.value["isa"] as? String) == "PBXVariantGroup" && ($0.value["name"] as? String) == fileName }
            checkEqual(groups.count, 1, "variant groups named " + fileName)
            guard let group = groups.first else { continue }
            let paths = Set(((group.value["children"] as? [String]) ?? []).compactMap { objects[$0]?["path"] as? String })
            checkEqual(paths, Set(languages.map { "\($0).lproj/" + fileName }), fileName + " variants")
            let buildFiles = objects.filter { ($0.value["isa"] as? String) == "PBXBuildFile" && ($0.value["fileRef"] as? String) == group.key }
            checkEqual(buildFiles.count, 1, fileName + " build files")
            check(buildFiles.contains { resources.contains($0.key) }, fileName + " is not in the Resources phase")
        }
    }
}
