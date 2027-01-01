package com.sauso.nightlight

/**
 * Reads a server's `/api/health` and says who answered: its id and name, or null. Used to check that a Tailscale address the
 * server offered is the SAME server the app has open (ServerConfig.addEndpoint): the ids must be equal.
 *
 * The request is HealthProbe's raw socket (#51): no cookies, proxy or redirects, at most [MAX_BODY_BYTES] of body, and
 * `timeoutMs` (at most 5 s) is the TOTAL time for name lookup, connect, TLS and reply. It used HttpURLConnection, which
 * consults Capacitor's process-wide cookie handler and whose timeouts restart on every read.
 *
 * Never throws. Pure java.net, so a JVM test runs it against a local server.
 */
object EndpointProbe {
    const val MAX_BODY_BYTES = 4 * 1024

    fun fetchHealth(url: String, timeoutMs: Int): DiscoveryRules.Health? = try {
        HealthProbe.forReachability(timeoutMs).fetchNamed(url)
    } catch (e: Exception) {
        null
    }
}
