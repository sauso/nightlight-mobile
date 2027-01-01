package com.sauso.nightlight

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * The raw-socket health request for discovery and saved-address move checks: `GET
 * http://<ip>:<port>/api/health` to a private LAN address, to read a Nightlight id without cookies or redirects.
 *
 * java.net only, no Android imports, so the JVM unit tests run it against a real local socket server
 * (HealthProbeTest): a rule like "redirects are not followed" is only proven by a test that makes a request.
 *
 * Why a plain socket and not HttpURLConnection (a deviation from the plan, which named HttpURLConnection with
 * `instanceFollowRedirects = false`): Capacitor's built-in CapacitorCookies plugin, which loads in every app,
 * installs a process-wide java.net.CookieHandler backed by the WebView's cookie store
 * (CapacitorCookies.load -> CookieHandler.setDefault). HttpURLConnection consults that handler on every request:
 * it would SEND the WebView's cookies for that address, and STORE any Set-Cookie the reply carries, a second time
 * at the app's own origin when the cookie names no domain (CapacitorCookieManager.put). A probe of an address that
 * any device on the LAN can announce must do neither, and must not go through a system proxy either. A socket
 * opened with Proxy.NO_PROXY, writing a fixed request, has no cookie, credential, cache, proxy or redirect code
 * path at all; the tests plant a cookie handler and a proxy selector to hold that. Issue #22 also uses this
 * transport for typed HTTP/HTTPS addresses and the saved-address launch check; those paths may name public hosts.
 *
 * Bounded work, because the other end may be hostile (design 7.5 step 2):
 *  - one TOTAL deadline ([totalDeadlineMs], 2 s by default) for connect, TLS handshake, request, headers and body.
 *    Each socket read waits at most the time left, and a deadline closer interrupts a slow TLS handshake or write;
 *    a server that dribbles one byte at a time cannot hold the probe past the deadline;
 *  - at most [maxBodyBytes] (4 KB) of body and [MAX_HEADER_BYTES] of headers. A real reply is about 100 bytes;
 *  - no redirects: any status but 200 is a failure, decided as soon as the status line arrives;
 *  - HTTP/1.0, so a well-behaved server never answers chunked (Node, which serves the real reply, does not);
 *    a chunked reply is refused rather than decoded.
 *
 * [addressPolicy] decides which hosts may be contacted at all: the RFC 1918 allowlist in production, injectable
 * only so a test can allow its own loopback server. The address is built from the parsed octets, so no DNS lookup
 * is ever made.
 */
class HealthProbe(
    private val addressPolicy: (String) -> Boolean = DiscoveryRules::isPrivateIpv4,
    private val totalDeadlineMs: Long = TOTAL_DEADLINE_MS,
    private val maxBodyBytes: Int = MAX_BODY_BYTES,
    private val connectTimeoutMs: Long = CONNECT_TIMEOUT_MS,
    // A seam for the test that checks the connect timeout actually passed (code review of #20: `connect(…, 0)`, which
    // means "wait for ever", survived every other test). Production always uses a socket with Proxy.NO_PROXY.
    private val newSocket: () -> Socket = { Socket(Proxy.NO_PROXY) },
    // Seams for tests of a name with several addresses and of TLS (#51): production asks the system resolver and
    // trusts what the system trusts.
    private val resolve: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) },
    private val tlsFactory: () -> SSLSocketFactory = { SSLSocketFactory.getDefault() as SSLSocketFactory },
) {
    companion object {
        // Design 7.5: "a ~2 s total deadline". The spike (design 15.1) measured the phone finding a server on the
        // same network almost at once, and a LAN health reply takes milliseconds, so 2 s is generous for a real
        // server and still short enough that probing every announced address in parallel never holds the page.
        const val TOTAL_DEADLINE_MS = 2_000L

        // The connect step alone, and never more than the time left of the total deadline. A LAN connect takes
        // milliseconds; an address the phone cannot reach (a Docker bridge gateway, say) is given up after this.
        // Never 0: Socket.connect reads 0 as "no timeout". A judgement, not a measurement.
        const val CONNECT_TIMEOUT_MS = 1_500L

        // Review of #50: typed addresses can be on cellular or a VPN; give each candidate close to the former
        // 5 s connect/5 s read allowance without making discovery or the network watcher wait longer.
        const val TYPED_TOTAL_DEADLINE_MS = 5_000L
        const val TYPED_CONNECT_TIMEOUT_MS = 3_000L

        fun forTypedAddress() = HealthProbe(totalDeadlineMs = TYPED_TOTAL_DEADLINE_MS,
            connectTimeoutMs = TYPED_CONNECT_TIMEOUT_MS)

        // Review of #50: launch asked for 2.5 s, while the watcher asks for 1.5 s. Respect either caller's
        // requested total and connect allowance, with a 5 s ceiling and no zero (zero means infinite connect).
        fun forReachability(timeoutMs: Int): HealthProbe {
            val boundedMs = timeoutMs.coerceIn(1, TYPED_TOTAL_DEADLINE_MS.toInt()).toLong()
            return HealthProbe(totalDeadlineMs = boundedMs, connectTimeoutMs = boundedMs)
        }

        // Design 7.5: "a small maximum body size (e.g. 4 KB)". The real reply is `{ ok, app, id, name }`.
        const val MAX_BODY_BYTES = 4 * 1024

        // Node's own limit for request headers is 16 KB; a health reply's headers are a few hundred bytes.
        const val MAX_HEADER_BYTES = 8 * 1024

        private const val READ_CHUNK = 1024
        private val HEADER_END = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())

        // Issue #22: DNS for a typed hostname can itself stall. One daemon resolver bounds that wait and
        // avoids creating unbounded threads if an unresponsive resolver ignores interruption.
        private val resolver = Executors.newSingleThreadExecutor { task ->
            Thread(task, "nightlight-probe-dns").apply { isDaemon = true }
        }

        // Review of #50: SO_TIMEOUT resets on every TLS read. Closing the socket at the total deadline
        // also bounds a peer that advances the handshake one byte at a time.
        private val deadlineCloser = ScheduledThreadPoolExecutor(1) { task ->
            Thread(task, "nightlight-probe-deadline").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
    }

    /** Why a probe ended. Reported so tests (and a debug log) can tell a timeout from a refusal. */
    enum class Outcome {
        VERIFIED,
        REFUSED_ADDRESS,
        BAD_PORT,
        CONNECT_FAILED,
        TIMED_OUT,
        NOT_OK_STATUS,
        TOO_LARGE,
        BAD_RESPONSE,
        NOT_NIGHTLIGHT,
        ID_MISMATCH,
    }

    data class Result(val outcome: Outcome, val health: DiscoveryRules.Health?)

    /** The verified health reply, or null for any failure. */
    fun probe(host: String, port: Int, expectedId: String): DiscoveryRules.Health? = check(host, port, expectedId).health

    /**
     * The same check for a found server's URL, `http://<ip>:<port>` exactly as discovery reported it
     * (DiscoveryRules.parseFoundUrl). Used by `ServerConfig.save({ url, expectId })` when a card is tapped (code
     * review of #20): HttpURLConnection, which typed `save` used before issue #22, follows redirects by default, so a
     * redirect to the real server could pass the id check while the ORIGINAL address was saved; and it would store a
     * Set-Cookie from whatever answers there (see the class comment). This check has neither problem. Anything that
     * is not that exact URL form is refused without a request.
     */
    fun checkUrl(url: String?, expectedId: String): Result {
        val target = DiscoveryRules.parseFoundUrl(url) ?: return Result(Outcome.REFUSED_ADDRESS, null)
        return check(target.first, target.second, expectedId)
    }

    /** Read a strict health reply when the saved address has no expected id yet; only a UUID-shaped id is usable. */
    fun fetchUrl(url: String?): DiscoveryRules.Health? {
        val target = DiscoveryRules.parseFoundUrl(url) ?: return null
        return checkInternal(target.first, target.second, null).health
    }

    /**
     * Who answers at a checked http or https address, by name or IP: its id and name, or null (#51, used by
     * EndpointProbe). Only a UUID-shaped id is usable, as in discovery.
     */
    fun fetchNamed(url: String): DiscoveryRules.Health? {
        val target = parseTarget(url) ?: return null
        val reply = requestHost(target, readBody = true)
        if (reply.outcome != Outcome.VERIFIED) return null
        return DiscoveryRules.parseHealth(reply.body)?.takeIf { DiscoveryRules.isPlausibleId(it.id) }
    }

    /** Probe and say why it ended. Never throws. */
    fun check(host: String, port: Int, expectedId: String): Result = checkInternal(host, port, expectedId)

    // Issue #22: typed and saved URLs may be HTTPS or named hosts, unlike discovery's private IPv4 URL.
    // The same socket reader supplies the deadline, size limits, no-cookie and no-redirect rules to all three paths.
    fun checkTypedUrl(url: String): String? {
        val target = parseTarget(url) ?: return null
        val reply = requestHost(target, readBody = true)
        return reply.body?.takeIf { reply.outcome == Outcome.VERIFIED && DiscoveryRules.isTypedHealth(it) }
    }

    // The legacy launch gate asks only whether this address itself returned 200; it does not require a health body.
    fun isReachableUrl(url: String): Boolean {
        val target = parseTarget(url) ?: return false
        return requestHost(target, readBody = false).outcome == Outcome.VERIFIED
    }

    private data class Target(val host: String, val port: Int, val secure: Boolean, val path: String,
        val address: InetSocketAddress? = null)
    private data class RawReply(val outcome: Outcome, val body: String? = null)
    // tryNext: the failure was in reaching this address (connect or TLS handshake), so another address may work.
    private data class Attempt(val reply: RawReply, val tryNext: Boolean = false)

    private fun parseTarget(url: String): Target? = try {
        val uri = URI("$url/api/health")
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") null
        else if (uri.host == null || uri.rawUserInfo != null || uri.rawFragment != null) null
        else {
            val port = if (uri.port == -1) (if (scheme == "https") 443 else 80) else uri.port
            if (port !in 1..65535) null
            else {
                val path = uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: "")
                Target(uri.host, port, scheme == "https", path)
            }
        }
    } catch (e: Exception) { null }

    private fun checkInternal(host: String, port: Int, expectedId: String?): Result {
        if (!addressPolicy(host)) return Result(Outcome.REFUSED_ADDRESS, null)
        if (port !in 1..65535) return Result(Outcome.BAD_PORT, null)
        val octets = DiscoveryRules.parseIpv4(host) ?: return Result(Outcome.REFUSED_ADDRESS, null)
        val address = try {
            InetAddress.getByAddress(ByteArray(4) { octets[it].toByte() })
        } catch (e: Exception) {
            return Result(Outcome.REFUSED_ADDRESS, null)
        }
        val reply = requestHost(Target(host, port, false, "/api/health", InetSocketAddress(address, port)), readBody = true)
        if (reply.outcome != Outcome.VERIFIED) return Result(reply.outcome, null)
        val health = DiscoveryRules.parseHealth(reply.body) ?: return Result(Outcome.NOT_NIGHTLIGHT, null)
        if (!DiscoveryRules.isPlausibleId(health.id) ||
            (expectedId != null && !DiscoveryRules.matches(health, expectedId))) return Result(Outcome.ID_MISMATCH, null)
        return Result(Outcome.VERIFIED, health)
    }

    private fun requestHost(target: Target, readBody: Boolean): RawReply {
        val deadline = System.nanoTime() + totalDeadlineMs * 1_000_000L
        val addresses: List<InetSocketAddress> = if (target.address != null) listOf(target.address) else {
            val future = resolver.submit<Array<InetAddress>> { resolve(target.host) }
            try {
                val left = remainingMs(deadline)
                if (left <= 0) return RawReply(Outcome.TIMED_OUT)
                future.get(left, TimeUnit.MILLISECONDS).map { InetSocketAddress(it, target.port) }
            } catch (e: TimeoutException) {
                return RawReply(Outcome.TIMED_OUT)
            } catch (e: Exception) {
                return RawReply(Outcome.CONNECT_FAILED)
            } finally { future.cancel(true) }
        }
        // #51: a secure or Tailscale name can have an IPv6 and an IPv4 address, and the phone may reach only one.
        // HttpURLConnection, which this replaced for named hosts, tried each. All attempts share the one deadline.
        var last = RawReply(Outcome.CONNECT_FAILED)
        for ((index, address) in addresses.withIndex()) {
            val left = remainingMs(deadline)
            if (left <= 0) return RawReply(Outcome.TIMED_OUT)
            // Only the CONNECT is limited to a share, so a silent first address cannot use up the others' time.
            val connectShare = (left / (addresses.size - index)).coerceAtLeast(1)
            val attempt = attempt(target, address, connectShare, deadline, readBody)
            if (!attempt.tryNext) return attempt.reply
            last = attempt.reply
        }
        return last
    }

    private fun attempt(target: Target, address: InetSocketAddress, connectShare: Long, deadline: Long,
        readBody: Boolean): Attempt {
        val socket = try { newSocket() } catch (e: Exception) { return Attempt(RawReply(Outcome.CONNECT_FAILED)) }
        var ioSocket: Socket = socket
        val timedOut = AtomicBoolean(false)
        val closer = deadlineCloser.schedule({
            timedOut.set(true)
            // The TLS wrapper shares this TCP socket, so closing it interrupts either a handshake or a plain read.
            try { socket.close() } catch (e: Exception) { /* The probe decides the result. */ }
        }, (deadline - System.nanoTime()).coerceAtLeast(0), TimeUnit.NANOSECONDS)
        try {
            val connectMs = minOf(connectTimeoutMs, connectShare, remainingMs(deadline))
            if (connectMs <= 0) return Attempt(RawReply(Outcome.TIMED_OUT))
            try {
                socket.connect(address, connectMs.toInt())
            } catch (e: SocketTimeoutException) {
                return Attempt(RawReply(Outcome.TIMED_OUT), tryNext = true)
            } catch (e: IOException) {
                return Attempt(RawReply(if (timedOut.get()) Outcome.TIMED_OUT else Outcome.CONNECT_FAILED), tryNext = true)
            }
            if (timedOut.get()) return Attempt(RawReply(Outcome.TIMED_OUT))
            if (target.secure) try {
                // Issue #22: TLS needs hostname verification even though the transport bypasses URLConnection.
                socket.soTimeout = remainingMs(deadline).coerceAtLeast(1).toInt()
                val ssl = tlsFactory().createSocket(socket, target.host, target.port, true) as SSLSocket
                val parameters = ssl.sslParameters
                parameters.endpointIdentificationAlgorithm = "HTTPS"
                ssl.sslParameters = parameters
                ioSocket = ssl
                ssl.soTimeout = remainingMs(deadline).coerceAtLeast(1).toInt()
                ssl.startHandshake()
            } catch (e: IOException) {
                // Nothing has been sent yet. A stall that used up the deadline is a timeout; no time is left to retry.
                val outcome = if (timedOut.get() || e is SocketTimeoutException) Outcome.TIMED_OUT else Outcome.BAD_RESPONSE
                return Attempt(RawReply(outcome), tryNext = true)
            }
            if (timedOut.get()) return Attempt(RawReply(Outcome.TIMED_OUT))
            val hostHeader = hostHeader(target.host, target.port)
            // Issue #22: fixed headers never consult a CookieHandler or ProxySelector, including for typed URLs.
            val request = "GET ${target.path} HTTP/1.0\r\n" +
                "Host: $hostHeader\r\n" +
                "Accept: application/json\r\n" +
                "Accept-Encoding: identity\r\n" +
                "Connection: close\r\n" +
                "\r\n"
            val out = ioSocket.getOutputStream()
            out.write(request.toByteArray(StandardCharsets.US_ASCII))
            out.flush()
            return Attempt(readReply(ioSocket, deadline, readBody))
        } catch (e: SocketTimeoutException) {
            return Attempt(RawReply(Outcome.TIMED_OUT))
        } catch (e: Exception) {
            return Attempt(RawReply(if (timedOut.get()) Outcome.TIMED_OUT else Outcome.BAD_RESPONSE))
        } finally {
            closer.cancel(false)
            try { ioSocket.close() } catch (e: Exception) { /* Result already decided. */ }
            if (ioSocket !== socket) try { socket.close() } catch (e: Exception) { /* Result already decided. */ }
        }
    }

    // Review of #50: URI.host retains IPv6 brackets on the JVM, so adding another pair made an invalid Host header.
    internal fun hostHeader(host: String, port: Int): String {
        val bareHost = host.removeSurrounding("[", "]")
        return if (bareHost.contains(':')) "[$bareHost]:$port" else "$bareHost:$port"
    }

    private class Head(val status: Int, val contentLength: Long?, val chunked: Boolean)

    private fun readReply(socket: Socket, deadline: Long, readBody: Boolean): RawReply {
        val input = socket.getInputStream()
        val received = ByteArrayOutputStream()
        val chunk = ByteArray(READ_CHUNK)
        var bodyStart = -1
        var expectedTotal: Long? = null
        while (true) {
            // The TOTAL deadline: each read may wait only for the time that is left, and the loop ends when none
            // is left, however the bytes arrive.
            val left = remainingMs(deadline)
            if (left <= 0) return RawReply(Outcome.TIMED_OUT)
            socket.soTimeout = left.toInt()
            val n = input.read(chunk)
            if (n < 0) break
            received.write(chunk, 0, n)
            if (bodyStart < 0) {
                val bytes = received.toByteArray()
                val end = indexOf(bytes, HEADER_END)
                // One exact check for both cases (code review of #20: with the cap removed, a server that sends
                // headers and never the blank line held each probe for the whole deadline while its buffer grew to
                // about 61 MB). Without the blank line yet, the head is at least as long as what arrived minus the
                // three bytes that could be the start of it, so a head of exactly MAX_HEADER_BYTES still passes
                // however the bytes are split across reads.
                val headLength = if (end >= 0) end else bytes.size - (HEADER_END.size - 1)
                if (headLength > MAX_HEADER_BYTES) return RawReply(Outcome.TOO_LARGE)
                if (end < 0) continue
                val head = parseHead(String(bytes, 0, end, StandardCharsets.ISO_8859_1))
                    ?: return RawReply(Outcome.BAD_RESPONSE)
                // Decided on the status line alone: a redirect is a failure, never a new address to try.
                if (head.status != 200) return RawReply(Outcome.NOT_OK_STATUS)
                if (!readBody) return RawReply(Outcome.VERIFIED)
                if (head.chunked) return RawReply(Outcome.BAD_RESPONSE)
                // Refuse a declared oversize body at once, instead of waiting for bytes that would be refused.
                if (head.contentLength != null && head.contentLength > maxBodyBytes) return RawReply(Outcome.TOO_LARGE)
                bodyStart = end + HEADER_END.size
                expectedTotal = head.contentLength?.let { bodyStart + it }
            }
            val bodyBytes = received.size() - bodyStart
            if (bodyBytes > maxBodyBytes) return RawReply(Outcome.TOO_LARGE)
            // With a Content-Length, stop as soon as the body is complete: a server that keeps the connection open
            // after a complete reply must not turn a good answer into a timeout.
            if (expectedTotal != null && received.size() >= expectedTotal) break
        }
        if (bodyStart < 0) return RawReply(Outcome.BAD_RESPONSE)
        val all = received.toByteArray()
        val end = expectedTotal?.toInt() ?: all.size
        if (end > all.size) return RawReply(Outcome.BAD_RESPONSE) // the connection closed before the body ended
        val body = String(all, bodyStart, end - bodyStart, StandardCharsets.UTF_8)
        return RawReply(Outcome.VERIFIED, body)
    }

    // Status line `HTTP/1.x NNN reason`, then `Name: value` lines. Only what the probe needs is read: the status,
    // Content-Length (digits only; two different values are refused, the classic smuggling shape) and whether the
    // reply claims Transfer-Encoding.
    private fun parseHead(text: String): Head? {
        val lines = text.split("\r\n")
        val status = lines[0].split(' ', limit = 3)
        if (status.size < 2 || !status[0].startsWith("HTTP/1.")) return null
        val code = status[1]
        if (code.length != 3 || !code.all { it in '0'..'9' }) return null
        var contentLength: Long? = null
        var chunked = false
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) return null
            val name = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            if (name.equals("Content-Length", ignoreCase = true)) {
                // More than 18 digits cannot be a body we would accept; say "too large" rather than overflow.
                if (value.isEmpty() || !value.all { it in '0'..'9' }) return null
                val length = if (value.length > 18) Long.MAX_VALUE else value.toLong()
                if (contentLength != null && contentLength != length) return null
                contentLength = length
            } else if (name.equals("Transfer-Encoding", ignoreCase = true)) {
                chunked = true
            }
        }
        return Head(code.toInt(), contentLength, chunked)
    }

    private fun remainingMs(deadline: Long): Long = (deadline - System.nanoTime()) / 1_000_000L

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
