import Foundation

// NativeWordsTests.swift: the guards on the iPhone's translated native words (translations phase 8c, #1282). They read EVERY
// <language>.lproj folder of ios/App/App, so a language added later is checked without editing this file:
//  - en.lproj/Localizable.strings equals NativeWords.englishWords, and en.lproj/InfoPlist.strings equals Info.plist's own
//    values, so an English phone's text cannot change by moving it into files;
//  - every language has the same keys and the same %1$@... placeholders as the English, and every string fills;
//  - the prompts BUILT from each language's real Localizable.strings still show what a person relies on to decide: the secure
//    prompt shows the saved address and the FULL offered host (fixtures where one looks like the other, so a translation that
//    shows the wrong one, or only part of the host, fails), and the moved prompt shows both addresses, the offered name, the
//    code and the changed-name warning;
//  - no decision depends on a button's words;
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
