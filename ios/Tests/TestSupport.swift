import Foundation

// TestSupport.swift: a tiny assertion runner for ios/Tests. The iOS project has no Xcode test target (the project file is
// hand-edited and the app is built only by CI), so the pure rules (EndpointRules, EndpointProbe's parsing, EndpointChooser)
// are compiled together with these files by swiftc into one plain program and run on the macOS runner (build-ios.yml). The
// program prints every test as it runs, then every failed check with its file and line, and exits non-zero if any check failed
// (main.swift), which fails the CI job.
//
// Output is flushed after every line on purpose: if a test crashes the program, the last "RUN" line in the CI log names it.

final class TestRun {
    var failures: [String] = []
    var checks: Int = 0
    var tests: Int = 0
    var current: String = ""
}

let testRun = TestRun()

func say(_ line: String) {
    print(line)
    fflush(stdout)
}

/// Runs one named test. Its checks are counted; a test with a failed check is reported as FAIL.
func test(_ name: String, _ body: () -> Void) {
    testRun.tests += 1
    testRun.current = name
    say("RUN   " + name)
    let before = testRun.failures.count
    body()
    if testRun.failures.count == before {
        say("PASS  " + name)
    } else {
        say("FAIL  " + name)
    }
}

/// One check. A false condition is recorded with the test's name, the message and where it is.
func check(_ condition: Bool, _ message: String, file: String = #file, line: Int = #line) {
    testRun.checks += 1
    if !condition {
        let place = (file as NSString).lastPathComponent
        testRun.failures.append("\(testRun.current): \(message) [\(place):\(line)]")
    }
}

/// `actual == expected`, with both shown when they differ.
func checkEqual<T: Equatable>(_ actual: T, _ expected: T, _ message: String = "", file: String = #file, line: Int = #line) {
    check(actual == expected, "expected \(expected), got \(actual). " + message, file: file, line: line)
}

/// Milliseconds since `startNs` (a DispatchTime uptime), for the chooser's timing checks.
func elapsedMs(since startNs: UInt64) -> Int {
    let nowNs = DispatchTime.now().uptimeNanoseconds
    return Int((nowNs - startNs) / 1_000_000)
}

/// A tiny HTTP server on 127.0.0.1 (#52), so a test can show what a request really does: a redirect followed or not, a
/// cookie sent or not, a reply that never finishes. `handler` gets the accepted socket after the request's headers are read.
final class LoopbackServer {
    private(set) var port: Int = 0
    private let listener: Int32
    private let lock = NSLock()
    private var seen: [String] = []

    var requests: [String] {
        lock.lock()
        defer { lock.unlock() }
        return seen
    }

    var url: String { return "http://127.0.0.1:\(port)" }

    init?(_ handler: @escaping (Int32) -> Void) {
        listener = socket(AF_INET, SOCK_STREAM, 0)
        if listener < 0 { return nil }
        var address = sockaddr_in()
        address.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        address.sin_family = sa_family_t(AF_INET)
        address.sin_port = 0
        address.sin_addr.s_addr = inet_addr("127.0.0.1")
        var length = socklen_t(MemoryLayout<sockaddr_in>.size)
        let bound = withUnsafeMutablePointer(to: &address) { pointer -> Bool in
            return pointer.withMemoryRebound(to: sockaddr.self, capacity: 1) { generic -> Bool in
                return bind(listener, generic, length) == 0 && listen(listener, 16) == 0 &&
                    getsockname(listener, generic, &length) == 0
            }
        }
        if !bound { return nil }
        port = Int(UInt16(bigEndian: address.sin_port))
        let fd = listener
        Thread.detachNewThread { [weak self] in
            while true {
                let client = accept(fd, nil, nil)
                if client < 0 { return }
                var on: Int32 = 1
                setsockopt(client, SOL_SOCKET, SO_NOSIGPIPE, &on, socklen_t(MemoryLayout<Int32>.size))
                Thread.detachNewThread {
                    var request = Data()
                    var byte: UInt8 = 0
                    while read(client, &byte, 1) == 1 {
                        request.append(byte)
                        if request.suffix(4) == Data("\r\n\r\n".utf8) { break }
                    }
                    self?.record(String(decoding: request, as: UTF8.self))
                    handler(client)
                    close(client)
                }
            }
        }
    }

    private func record(_ request: String) {
        lock.lock()
        seen.append(request)
        lock.unlock()
    }

    func shut() {
        close(listener)
    }

    static func send(_ client: Int32, _ text: String) {
        let bytes = Array(text.utf8)
        _ = bytes.withUnsafeBytes { write(client, $0.baseAddress, $0.count) }
    }

    static func reply(_ client: Int32, _ status: String, _ body: String, headers: String = "") {
        send(client, "HTTP/1.1 \(status)\r\nContent-Length: \(body.utf8.count)\r\nConnection: close\r\n\(headers)\r\n\(body)")
    }
}
