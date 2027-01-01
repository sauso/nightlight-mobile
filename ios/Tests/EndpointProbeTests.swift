import Foundation

// EndpointProbeTests.swift: the pure half of EndpointProbe, with no network. Two Android files are mirrored here:
//   - DiscoveryRulesTest.kt's parseHealth, name-cleaning and isPlausibleId cases (one parser, fail closed; the fixtures are
//     hostile because a health reply can come from anything), and
//   - EndpointProbeTest.kt's status, body and size cases, through acceptReply (the decision fetchHealth makes on a finished
//     request), plus the "answered from the address asked" check that backs up the redirect refusal.
// The last block (#52) makes real requests to a loopback server: redirects, cookies, size and the headers-only check.
// NOT tested here, stated: https, and ServerConfigPlugin's use of fetchTypedBody (that file is not compiled into the tests).

func runEndpointProbeTests() {
    let id = "4f1c2b9e-7a3d-4e21-9c5b-6d8e0f1a2b3c"

    // `name: nil` leaves the field out; `name: "null"` sends JSON null. `idValue: nil` sends the fixture's id.
    func healthJson(ok: String = "true", app: String = "\"nightlight\"", idValue: String? = nil, name: String? = "\"Nursery\"") -> String {
        let idText: String = idValue ?? "\"\(id)\""
        var nameField = ""
        if let n = name {
            nameField = ",\"name\":\(n)"
        }
        return "{\"ok\":\(ok),\"app\":\(app),\"id\":\(idText)\(nameField)}"
    }

    func parse(_ body: String) -> ServerHealth? {
        return EndpointProbe.parseHealth(Data(body.utf8))
    }

    func scalars(_ text: String?) -> [UInt32] {
        guard let value = text else { return [] }
        return value.unicodeScalars.map { $0.value }
    }

    // ---- parseHealth (DiscoveryRulesTest.kt) ----

    test("a valid health reply parses") {
        checkEqual(parse(healthJson()), ServerHealth(id: id, name: "Nursery"))
    }

    test("extra unknown fields are allowed") {
        let body = "{\"ok\":true,\"app\":\"nightlight\",\"id\":\"" + id + "\",\"name\":\"Home\",\"version\":\"9.9\",\"extra\":{\"a\":[1,2]}}"
        checkEqual(parse(body), ServerHealth(id: id, name: "Home"))
    }

    // ---- parseHealth: the optional friendly `address`, display only (DiscoveryRulesTest.kt's address cases) ----

    // `address` is raw JSON text, so a non-string type can be sent; nil leaves the field out.
    func addressOf(_ raw: String) -> String? {
        let body = "{\"ok\":true,\"app\":\"nightlight\",\"id\":\"" + id + "\",\"name\":\"Nursery\",\"address\":" + raw + "}"
        return parse(body)?.address
    }

    test("a valid https address is read, with or without a port") {
        checkEqual(addressOf("\"https://home.example.com\""), "https://home.example.com")
        checkEqual(addressOf("\"https://nl.example.co.uk:8443\""), "https://nl.example.co.uk:8443")
        let body = "{\"ok\":true,\"app\":\"nightlight\",\"id\":\"" + id + "\",\"name\":\"Nursery\",\"address\":\"https://home.example.com\"}"
        checkEqual(parse(body), ServerHealth(id: id, name: "Nursery", address: "https://home.example.com"))
    }

    test("no address, or a JSON null, leaves it nil and the reply still parses (an older server)") {
        checkEqual(parse(healthJson())?.address, nil, "absent")
        checkEqual(parse(healthJson())?.id, id, "absent: still parses")
        checkEqual(addressOf("null"), nil, "null")
        check(parse("{\"ok\":true,\"app\":\"nightlight\",\"id\":\"" + id + "\",\"address\":null}") != nil, "null: still parses")
    }

    test("an address of the wrong type is ignored without refusing the server") {
        // Unlike a name of the wrong type: a display extra must never hide a server that is otherwise fine.
        for raw in ["42", "true", "[\"https://home.example.com\"]", "{\"a\":\"https://home.example.com\"}"] {
            checkEqual(addressOf(raw), nil, "address = " + raw)
            let body = "{\"ok\":true,\"app\":\"nightlight\",\"id\":\"" + id + "\",\"address\":" + raw + "}"
            check(parse(body) != nil, "still parses with address = " + raw)
        }
    }

    test("an address that is not a plain https DNS origin is dropped, and the card keeps the IP") {
        let bad = [
            "http://home.example.com",           // not https
            "https://192.168.1.50",              // an IP address is what the card is replacing
            "https://[::1]",                     // an IPv6 literal
            "https://nightlight.local",          // mDNS name, not a public domain
            "https://box.tail1234.ts.net",       // Tailscale: a dead link off the tailnet, never offered
            "https://ts.net",
            "https://localhost",                 // one label
            "https://user@home.example.com",     // user info
            "https://user:pw@home.example.com",
            "https://home.example.com/",         // the server sends the bare origin
            "https://home.example.com/path",
            "https://home.example.com?x=1",
            "https://home.example.com#frag",
            "https://home.example.com:443",      // the server strips :443
            "https://home.example.com:0",
            "https://home.example.com:99999",
            "https://home.example.com:80a",
            "https://home example.com",          // whitespace
            " https://home.example.com",
            "https://home.example.com ",
            "https://HOME.example.com",          // lower case only: the server prints a lower-cased origin
            "https://home.example.123",          // a numeric last label parses as an IP in a URL parser
            "https://-home.example.com",         // bad label
            "https://home.example.com.",         // trailing dot
            "https://m\u{00FC}nchen.example.com", // non-ASCII: the server asks for the xn-- form
            "",
        ]
        for raw in bad {
            checkEqual(addressOf("\"" + raw + "\""), nil, "address = " + raw)
        }
    }

    test("an address with control or invisible characters is dropped") {
        // NUL, bell, newline, right-to-left override (would make the host read backwards), zero-width space, line
        // separator: each inside an otherwise valid address, written as a JSON escape.
        for c in ["\\u0000", "\\u0007", "\\u000a", "\\u202e", "\\u200b", "\\u2028"] {
            checkEqual(addressOf("\"https://home" + c + ".example.com\""), nil, "inside, " + c)
            checkEqual(addressOf("\"https://home.example.com" + c + "\""), nil, "trailing, " + c)
        }
    }

    test("an address over 255 characters is dropped; one that is long but valid is kept") {
        let label = String(repeating: "a", count: 63)
        let tooLong = "https://" + label + "." + label + "." + label + "." + label + ".example.com"
        check(tooLong.count > 255, "fixture is over the limit")
        checkEqual(addressOf("\"" + tooLong + "\""), nil, "too long")
        let ok = "https://" + label + "." + label + "." + label + ".com"
        check(ok.count <= 255, "fixture is within the limit")
        checkEqual(addressOf("\"" + ok + "\""), ok, "long but valid")
    }

    test("ok must be the boolean true") {
        // "1" matters most on iOS: JSONSerialization gives true and 1 as the same NSNumber class, and Swift reads 1 as true.
        for ok in ["false", "\"true\"", "1", "0", "null", "{}"] {
            checkEqual(parse(healthJson(ok: ok)), nil, "ok = " + ok)
        }
        checkEqual(parse("{\"app\":\"nightlight\",\"id\":\"" + id + "\"}"), nil, "no ok")
    }

    test("app must be exactly nightlight") {
        for app in ["\"Nightlight\"", "\"nightlight \"", "\"other\"", "\"\"", "null", "1", "true", "[\"nightlight\"]"] {
            checkEqual(parse(healthJson(app: app)), nil, "app = " + app)
        }
        checkEqual(parse("{\"ok\":true,\"id\":\"" + id + "\"}"), nil, "no app")
    }

    test("id must be a non-empty string") {
        let wrongIds: [String] = ["\"\"", "null", "42", "true", "[\"\(id)\"]", "{\"id\":\"\(id)\"}"]
        for value in wrongIds {
            checkEqual(parse(healthJson(idValue: value)), nil, "id = " + value)
        }
        checkEqual(parse("{\"ok\":true,\"app\":\"nightlight\"}"), nil, "no id")
    }

    test("the old ok-only reply is not a Nightlight we can verify") {
        checkEqual(parse("{\"ok\":true}"), nil)
    }

    test("non-objects, nesting, truncation and empty bodies are refused") {
        let valid = healthJson()
        let bodies: [String] = [
            "[" + valid + "]",
            "null",
            "true",
            "\"" + id + "\"",
            "{\"health\":" + valid + "}",
            String(valid.dropLast()),
            "{\"ok\":true,\"app\":\"nightl",
            "",
            "   ",
            "<html><body>ok</body></html>",
        ]
        for body in bodies {
            checkEqual(parse(body), nil, "accepted: " + body)
        }
    }

    test("a deeply nested body is refused, not a crash") {
        // save() parses a reply of any size, so a deep `[[[[...` must be a refusal. JSONSerialization stops at its own nesting
        // limit with an error; if it ever recursed without one, this test would crash the runner (the RUN line names it).
        let deep = String(repeating: "[", count: 100_000) + String(repeating: "]", count: 100_000)
        checkEqual(parse(deep), nil, "a bare deep array")
        checkEqual(parse("{\"x\":" + deep + "}"), nil, "a deep array inside an object")
    }

    test("name is optional, and null or absent means no name") {
        checkEqual(parse(healthJson(name: nil)), ServerHealth(id: id, name: nil), "absent")
        checkEqual(parse(healthJson(name: "null")), ServerHealth(id: id, name: nil), "JSON null")
    }

    test("a name of the wrong type refuses the whole reply") {
        for name in ["42", "true", "[\"Home\"]", "{\"n\":\"Home\"}"] {
            checkEqual(parse(healthJson(name: name)), nil, "name = " + name)
        }
    }

    test("control and invisible characters are stripped from the name, then it is trimmed") {
        // \u0007 bell, \u001b escape, \u007f delete, \u0085 next-line (C1), \u202e right-to-left override (would make the name
        // read backwards), \u200b zero-width space, \u2028 line separator. Written as JSON escapes.
        let raw = "\"  Nu\\u0007rs\\u001bery\\u007f\\u0085\\u202e\\u200b\\u2028 \""
        checkEqual(parse(healthJson(name: raw))?.name, "Nursery")
    }

    test("a name that is only invisible characters means no name") {
        let blank = parse(healthJson(name: "\"\\u0000\\u202e \\t\""))
        check(blank != nil, "the reply itself was refused")
        checkEqual(blank?.name ?? "<nil>", "<nil>", "only invisible characters")
        let empty = parse(healthJson(name: "\"\""))
        check(empty != nil, "the reply itself was refused")
        checkEqual(empty?.name ?? "<nil>", "<nil>", "an empty name")
    }

    test("characters that render blank are dropped, and a name of only them means no name") {
        // U+3164 Hangul filler, U+2800 blank Braille, U+FFA0 halfwidth Hangul filler (Android, code review of #20).
        checkEqual(parse(healthJson(name: "\"Ho\\u3164me\\u2800\\uFFA0\""))?.name, "Home")
        let blank = parse(healthJson(name: "\"\\u3164\\u2800\\uFFA0\\u115F\\u1160\""))
        check(blank != nil, "the reply itself was refused")
        checkEqual(blank?.name ?? "<nil>", "<nil>")
    }

    test("a run of combining marks is cut to 3") {
        // "e" with five combining acute accents keeps three; separate letters keep their own marks. Compared scalar by scalar:
        // Swift's == on strings is canonical equivalence, which would hide a difference in the marks.
        let name = parse(healthJson(name: "\"e\\u0301\\u0301\\u0301\\u0301\\u0301x\\u0301\""))?.name
        checkEqual(scalars(name), [0x65, 0x301, 0x301, 0x301, 0x78, 0x301])
    }

    test("a 10 000-character name is cut to 64 characters") {
        let long = String(repeating: "N", count: 10_000)
        let name = parse(healthJson(name: "\"" + long + "\""))?.name
        checkEqual(scalars(name).count, EndpointProbe.maxNameChars)
        checkEqual(EndpointProbe.maxNameChars, 64)
    }

    test("the cut never splits a surrogate pair") {
        // 70 moons (U+1F319, two UTF-16 units each): 64 code points survive, 128 UTF-16 units, the last one a low surrogate.
        let moons = String(repeating: "\u{1F319}", count: 70)
        let name = parse(healthJson(name: "\"" + moons + "\""))?.name ?? ""
        checkEqual(name.unicodeScalars.count, 64)
        checkEqual(name.utf16.count, 128)
        let last: UInt16 = name.utf16.last ?? 0
        check(last >= 0xDC00 && last <= 0xDFFF, "the last UTF-16 unit is not a low surrogate")
    }

    test("a name exactly 64 characters long is kept whole") {
        let exact = String(repeating: "A", count: 63) + "Z"
        checkEqual(parse(healthJson(name: "\"" + exact + "\""))?.name, exact)
    }

    test("isPlausibleId accepts a UUID in either case and nothing else") {
        check(EndpointProbe.isPlausibleId(id), "lower case")
        check(EndpointProbe.isPlausibleId(id.uppercased()), "upper case")
        check(!EndpointProbe.isPlausibleId("4f1c2b9e7a3d4e219c5b6d8e0f1a2b3c"), "no dashes")
        check(!EndpointProbe.isPlausibleId("g763c3b6-1f2e-4d5c-9b8a-0123456789ab"), "a g")
        check(!EndpointProbe.isPlausibleId(id + "\n"), "a trailing line break")
        check(!EndpointProbe.isPlausibleId(nil), "nil")
    }

    // ---- acceptReply: the decision on a finished request (EndpointProbeTest.kt) ----

    let validBody = "{\"ok\":true,\"app\":\"nightlight\",\"id\":\"" + id + "\",\"name\":\"Nursery\"}"

    test("a healthy server answers with its id and name") {
        let health = EndpointProbe.acceptReply(status: 200, sameAddress: true, body: Data(validBody.utf8))
        checkEqual(health?.id, id)
        checkEqual(health?.name, "Nursery")
    }

    test("any status but 200 is a failure, including a redirect that was not followed") {
        for status in [404, 500, 204, 401, 302, 301, 0] {
            checkEqual(EndpointProbe.acceptReply(status: status, sameAddress: true, body: Data(validBody.utf8)), nil, "status " + String(status))
        }
    }

    test("an answer from another address than the one asked is a failure (a redirect followed anyway)") {
        checkEqual(EndpointProbe.acceptReply(status: 200, sameAddress: false, body: Data(validBody.utf8)), nil)
    }

    test("not a nightlight reply is a failure") {
        for body in ["", "<html>router login</html>", "{\"ok\":true}", "{\"ok\":true,\"app\":\"nightlight\",\"id\":\"not-a-uuid\"}"] {
            checkEqual(EndpointProbe.acceptReply(status: 200, sameAddress: true, body: Data(body.utf8)), nil, "accepted: " + body)
        }
    }

    test("a body over 4 KB is refused, and one of exactly 4 KB is read") {
        checkEqual(EndpointProbe.maxBodyBytes, 4 * 1024)
        let big = validBody + String(repeating: " ", count: EndpointProbe.maxBodyBytes)
        checkEqual(EndpointProbe.acceptReply(status: 200, sameAddress: true, body: Data(big.utf8)), nil, "over the bound")
        // White space after the object is still valid JSON, so the body can be padded to the exact bound (kills `>=` for `>`).
        let exact = validBody + String(repeating: " ", count: EndpointProbe.maxBodyBytes - validBody.utf8.count)
        checkEqual(exact.utf8.count, EndpointProbe.maxBodyBytes, "fixture length")
        checkEqual(EndpointProbe.acceptReply(status: 200, sameAddress: true, body: Data(exact.utf8))?.id, id, "exactly at the bound")
        let oneOver = exact + " "
        checkEqual(EndpointProbe.acceptReply(status: 200, sameAddress: true, body: Data(oneOver.utf8)), nil, "one byte over")
    }

    // ---- sameEndpoint: the backstop to the redirect refusal ----

    test("an answer counts as the asked address only when scheme, host, port and path agree") {
        let asked = URL(string: "https://nightlight.example.ts.net/api/health")!
        check(EndpointProbe.sameEndpoint(asked, asked), "the same URL")
        check(EndpointProbe.sameEndpoint(URL(string: "https://NightLight.Example.ts.net/api/health"), asked), "a host in other case is the same host")
        check(EndpointProbe.sameEndpoint(URL(string: "https://nightlight.example.ts.net:443/api/health"), asked), "the default port written out")
        check(!EndpointProbe.sameEndpoint(URL(string: "https://other.example.ts.net/api/health"), asked), "another host")
        check(!EndpointProbe.sameEndpoint(URL(string: "https://nightlight.example.ts.net/login"), asked), "another path")
        check(!EndpointProbe.sameEndpoint(URL(string: "http://nightlight.example.ts.net/api/health"), asked), "another scheme")
        check(!EndpointProbe.sameEndpoint(URL(string: "https://nightlight.example.ts.net:8443/api/health"), asked), "another port")
        check(!EndpointProbe.sameEndpoint(nil, asked), "no answer")
        let home = URL(string: "http://192.168.1.50:4000/api/health")!
        check(EndpointProbe.sameEndpoint(URL(string: "http://192.168.1.50:4000/api/health"), home), "a home address")
        check(!EndpointProbe.sameEndpoint(URL(string: "http://192.168.1.50/api/health"), home), "the port dropped is another port")
    }

    test("a tailscale address with no saved id never counts as answering") {
        // Tailscale first opens this address before the saved one, so the id check must fail CLOSED: with no id saved the answer
        // is false before any request is made. (A version that compared the live id with the missing one would read nil == nil
        // as a match here, since this name never answers.)
        let ts = "https://nightlight.example.ts.net"
        check(!EndpointProbe.addressAnswers(ts, tailscale: ts, wantedId: nil, expectedId: nil, timeout: 2.0), "a tailscale address with no saved id counted as answering")
    }

    // ---- addressAnswers with the network reads passed in (Codex code review of PR #38) ----
    // The replies go through acceptReply, so the real parsing decides what id (if any) a body carries; no network is used.

    let tsAddress = "https://nightlight.example.ts.net"
    let homeAddress = "http://192.168.1.50:4000"
    let otherId = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d"

    // A health read that answers every address with what acceptReply makes of `body` (a 200 from the address asked).
    func replying(_ body: String) -> (String) -> ServerHealth? {
        return { (_: String) -> ServerHealth? in
            return EndpointProbe.acceptReply(status: 200, sameAddress: true, body: Data(body.utf8))
        }
    }

    test("addressAnswers: a tailscale address counts with the id it was saved for, and not with another one") {
        check(EndpointProbe.addressAnswers(tsAddress, tailscale: tsAddress, wantedId: id, expectedId: otherId, readHealth: replying(validBody), reachable: { (_: String) -> Bool in false }),
              "the right id was refused")
        // `reachable` says yes here, so a version that let the tailscale address through the plain path would pass it.
        check(!EndpointProbe.addressAnswers(tsAddress, tailscale: tsAddress, wantedId: id, expectedId: nil, readHealth: replying(healthJson(idValue: "\"\(otherId)\"")),
                                            reachable: { (_: String) -> Bool in true }),
              "a reply with another server's id counted")
    }

    test("addressAnswers: a custom slot keeps the same strict id check") {
        let custom = "https://nightlight.example.com"
        check(EndpointProbe.addressAnswers(custom, tailscale: custom, wantedId: id, expectedId: nil,
                                           readHealth: replying(validBody), reachable: { _ in false }), "matching custom id was refused")
        check(!EndpointProbe.addressAnswers(custom, tailscale: custom, wantedId: id, expectedId: nil,
                                            readHealth: replying(healthJson(idValue: "\"\(otherId)\"")), reachable: { _ in true }),
              "another server's id counted")
        check(!EndpointProbe.addressAnswers(custom, tailscale: custom, wantedId: nil, expectedId: nil,
                                            readHealth: replying(validBody), reachable: { _ in true }), "a custom slot without an id counted")
    }

    test("addressAnswers: a tailscale reply with a null or unreadable id, or no reply, never counts") {
        // `reachable` says yes throughout: only the id check may decide for the tailscale address.
        let alwaysReachable: (String) -> Bool = { (_: String) -> Bool in true }
        check(!EndpointProbe.addressAnswers(tsAddress, tailscale: tsAddress, wantedId: id, expectedId: nil, readHealth: replying(healthJson(idValue: "null")), reachable: alwaysReachable),
              "a null id counted")
        check(!EndpointProbe.addressAnswers(tsAddress, tailscale: tsAddress, wantedId: id, expectedId: nil, readHealth: replying("<html>router login</html>"), reachable: alwaysReachable),
              "an unreadable reply counted")
        check(!EndpointProbe.addressAnswers(tsAddress, tailscale: tsAddress, wantedId: id, expectedId: nil, readHealth: { (_: String) -> ServerHealth? in nil }, reachable: alwaysReachable),
              "no reply counted")
    }

    test("addressAnswers: with no saved id the tailscale address never counts and is not even read") {
        var read = false
        let answered = EndpointProbe.addressAnswers(tsAddress, tailscale: tsAddress, wantedId: nil, expectedId: id,
                                                    readHealth: { (_: String) -> ServerHealth? in
                                                        read = true
                                                        return ServerHealth(id: id, name: nil)
                                                    },
                                                    reachable: { (_: String) -> Bool in true })
        check(!answered, "counted with no saved id")
        check(!read, "the tailscale address was read with no saved id")
    }

    test("addressAnswers: without an expected id the saved address uses reachable without a strict read") {
        var readCount = 0
        let countingRead: (String) -> ServerHealth? = { (_: String) -> ServerHealth? in
            readCount += 1
            return nil
        }
        check(EndpointProbe.addressAnswers(homeAddress, tailscale: tsAddress, wantedId: id, expectedId: nil, readHealth: countingRead,
                                           reachable: { (address: String) -> Bool in address == homeAddress }),
              "a reachable saved address was refused")
        check(!EndpointProbe.addressAnswers(homeAddress, tailscale: tsAddress, wantedId: id, expectedId: nil, readHealth: countingRead,
                                            reachable: { (_: String) -> Bool in false }),
              "an unreachable saved address counted")
        check(EndpointProbe.addressAnswers(homeAddress, tailscale: tsAddress, wantedId: nil, expectedId: nil, readHealth: countingRead,
                                           reachable: { (_: String) -> Bool in true }),
              "the saved address needs no id: a missing one must not refuse it")
        checkEqual(readCount, 0, "the saved address went through the id check")
    }

    test("addressAnswers: known saved id requires the same strict reply") {
        let reachable: (String) -> Bool = { _ in true }
        check(EndpointProbe.addressAnswers(homeAddress, tailscale: tsAddress, wantedId: nil, expectedId: id,
                                           readHealth: replying(validBody), reachable: { _ in false }), "matching id refused")
        check(!EndpointProbe.addressAnswers(homeAddress, tailscale: tsAddress, wantedId: nil, expectedId: id,
                                            readHealth: replying(healthJson(idValue: "\"\(otherId)\"")), reachable: reachable),
              "different id accepted")
        check(!EndpointProbe.addressAnswers(homeAddress, tailscale: tsAddress, wantedId: nil, expectedId: id,
                                            readHealth: replying(healthJson(idValue: "null")), reachable: reachable),
              "reply without an id accepted")
        check(!EndpointProbe.addressAnswers(homeAddress, tailscale: tsAddress, wantedId: nil, expectedId: id,
                                            readHealth: { _ in nil }, reachable: reachable), "no reply accepted")
    }

    test("addressAnswers: a hostname with a pair id keeps legacy reachability") {
        let hostname = "http://server.local:4000"
        var readCount = 0
        let readHealth: (String) -> ServerHealth? = { _ in
            readCount += 1
            return nil
        }
        check(EndpointProbe.addressAnswers(hostname, tailscale: tsAddress, wantedId: id, expectedId: id,
                                           readHealth: readHealth, reachable: { $0 == hostname }),
              "reachable hostname was refused because its pair had an id")
        checkEqual(readCount, 0, "hostname used a strict health read")
    }

    // ---- the typed-address rule (#52; Android's isTypedHealth) ----

    test("a typed address must answer ok true and app nightlight, and needs no id") {
        check(EndpointProbe.isTypedHealth(Data("{\"ok\":true,\"app\":\"nightlight\"}".utf8)), "no id is fine")
        for body in ["{\"ok\":true}", "{\"ok\":1,\"app\":\"nightlight\"}", "{\"ok\":\"true\",\"app\":\"nightlight\"}",
                     "{\"ok\":true,\"app\":\"other\"}", "<html>\"ok\"</html>", ""] {
            check(!EndpointProbe.isTypedHealth(Data(body.utf8)), "accepted: " + body)
        }
        let good = Data(validBody.utf8)
        check(EndpointProbe.acceptTypedReply(status: 200, sameAddress: true, body: good), "a good reply")
        check(!EndpointProbe.acceptTypedReply(status: 302, sameAddress: true, body: good), "a redirect")
        check(!EndpointProbe.acceptTypedReply(status: 200, sameAddress: false, body: good), "another address")
    }

    // ---- real requests to a loopback server (#52) ----

    func withServer(_ handler: @escaping (Int32) -> Void, _ body: (LoopbackServer) -> Void) {
        guard let server = LoopbackServer(handler) else {
            check(false, "no loopback server")
            return
        }
        body(server)
        server.shut()
    }

    test("no cookie is sent or stored by either check") {
        let planted = HTTPCookie(properties: [.domain: "127.0.0.1", .path: "/", .name: "planted", .value: "1"])!
        HTTPCookieStorage.shared.setCookie(planted)
        withServer({ client in LoopbackServer.reply(client, "200 OK", validBody, headers: "Set-Cookie: taken=1\r\n") }) { server in
            check(EndpointProbe.fetchTypedBody(server.url, timeout: 5) != nil, "a good server was refused")
            check(EndpointProbe.isReachable(server.url, timeout: 5), "a good server was not reachable")
            checkEqual(server.requests.count, 2)
            for request in server.requests {
                check(!request.lowercased().contains("cookie:"), "a cookie was sent")
            }
            let names = (HTTPCookieStorage.shared.cookies ?? []).map { $0.name }
            check(!names.contains("taken"), "the reply's cookie was stored")
        }
        HTTPCookieStorage.shared.deleteCookie(planted)
    }

    test("a redirect is followed by neither check") {
        withServer({ client in LoopbackServer.reply(client, "302 Found", "", headers: "Location: /other\r\n") }) { server in
            check(EndpointProbe.fetchTypedBody(server.url, timeout: 5) == nil, "typed accepted a redirect")
            check(!EndpointProbe.isReachable(server.url, timeout: 5), "reachable accepted a redirect")
            Thread.sleep(forTimeInterval: 0.3)
            checkEqual(server.requests.count, 2, "one request each: the target was never asked")
        }
    }

    test("a typed reply over 4 KB is refused") {
        let big = validBody + String(repeating: " ", count: EndpointProbe.maxBodyBytes)
        withServer({ client in LoopbackServer.reply(client, "200 OK", big) }) { server in
            check(EndpointProbe.fetchTypedBody(server.url, timeout: 5) == nil, "accepted an oversize reply")
        }
    }

    test("a typed reply over 4 KB that declares no length is refused while it streams") {
        // No Content-Length, so the headers cannot refuse it: only the bound on the bytes as they arrive can.
        let big = validBody + String(repeating: " ", count: EndpointProbe.maxBodyBytes)
        withServer({ client in LoopbackServer.send(client, "HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n" + big) }) { server in
            check(EndpointProbe.fetchTypedBody(server.url, timeout: 5) == nil, "accepted an oversize reply")
        }
    }

    test("reachable decides at the headers and does not wait for a body") {
        withServer({ client in
            LoopbackServer.send(client, "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 100\r\n\r\n{")
            Thread.sleep(forTimeInterval: 6)
        }) { server in
            let start = DispatchTime.now().uptimeNanoseconds
            check(EndpointProbe.isReachable(server.url, timeout: 5), "a 200 was not reachable")
            check(elapsedMs(since: start) < 3000, "waited for the body")
        }
    }

    test("a URL with a user name is not asked at all") {
        withServer({ client in LoopbackServer.reply(client, "200 OK", validBody) }) { server in
            check(EndpointProbe.fetchTypedBody("http://user:pw@127.0.0.1:\(server.port)", timeout: 2) == nil, "accepted")
            checkEqual(server.requests.count, 0)
        }
    }
}
