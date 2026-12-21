package com.sauso.nightlight

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicInteger

/** One foreground check for a saved LAN address. Discovery callbacks only hand work to [worker]: they run
 * while ServerDiscovery holds its lock, so stopping discovery or showing UI there would deadlock or block NSD.
 * All network work and storage decisions stay off the main thread; the dialog and recreate use the activity thread.
 */
class MovedServerCheck(private val activity: MainActivity) {
    companion object {
        private val worker: Handler by lazy {
            val thread = HandlerThread("nightlight-moved")
            thread.isDaemon = true
            thread.start()
            Handler(thread.looper)
        }
        private val gate = PromptGate() // Its cooldown is separate from the secure-address question.
        private val runLock = Any()
        private var lastRunMs: Long? = null
        private var inFlight = false
        private var refusedUrl: String? = null
        private var suppressNextLaunchRefusalFor: String? = null

        fun noteLaunchChoice(savedUrl: String?, refusedKnownServer: Boolean) {
            synchronized(runLock) {
                // An accepted move rebuilds the root at its verified new address. If that one launch probe
                // fails transiently, the check's own recreate must not start another urgent search.
                val ownRestart = savedUrl != null && suppressNextLaunchRefusalFor == savedUrl
                suppressNextLaunchRefusalFor = null
                // Every launch result replaces the previous request, including a successful or empty launch.
                refusedUrl = if (refusedKnownServer && !ownRestart) savedUrl else null
            }
        }

        private fun noteAcceptedMoveRestart(newUrl: String) {
            synchronized(runLock) { suppressNextLaunchRefusalFor = newUrl }
        }
    }

    private val generation = AtomicInteger()
    @Volatile private var started = false
    @Volatile private var pendingPrompt: SecureAddressPrompt? = null
    private var discovery: ServerDiscovery? = null // worker thread only
    private val healthProbe = HealthProbe(totalDeadlineMs = MovedServerRules.PROBE_TIMEOUT_MS)
    private var running = false // worker thread only
    private var searchTimeout: Runnable? = null // worker thread only

    fun start() {
        if (started) return
        started = true
        val gen = generation.incrementAndGet()
        worker.post { check(gen) }
    }

    fun stop() {
        started = false
        generation.incrementAndGet()
        pendingPrompt?.finish(PromptGate.Outcome.CANCELLED)
        worker.post { endRun() }
    }

    private fun current(gen: Int) = started && generation.get() == gen && !activity.isFinishing && !activity.isDestroyed

    private fun check(gen: Int) {
        if (!current(gen) || PromptGate.isAnyShowing()) return
        val context = activity.applicationContext
        val old = ServerConfigPlugin.getSavedUrl(context) ?: return
        val parsed = DiscoveryRules.parseFoundUrl(old) ?: return
        if (!DiscoveryRules.isPrivateIpv4(parsed.first)) return
        if (!LocalNetwork.isOn(context)) return
        val d = ServerDiscovery(context)
        if (!d.isAvailable) { d.release(); return } // LocalNetwork fails open; NSD still must exist.
        synchronized(runLock) {
            val now = SystemClock.elapsedRealtime()
            // A different saved server cannot inherit this launch's bypass, even if its routine check is throttled.
            if (refusedUrl != null && refusedUrl != old) refusedUrl = null
            val skipOnce = MovedServerRules.Throttle.skipOnceFor(refusedUrl, old)
            if (inFlight || !MovedServerRules.Throttle.mayRun(now, lastRunMs, skipOnce)) { d.release(); return }
            // Consume only as this run starts. Earlier exits leave the same URL pending, e.g. off Wi-Fi then back on.
            refusedUrl = null
            inFlight = true
            lastRunMs = now
        }
        running = true
        discovery = d
        // The saved URL is probed strictly once. A different answering id starts discovery for the stored identity.
        val health = healthProbe.fetchUrl(old)
        if (!current(gen)) { endRun(); return }
        val stored = ServerConfigPlugin.getServerId(context, old)
        val pairUrl = ServerConfigPlugin.getTailscaleUrl(context, old)
        val pairStoredId = ServerConfigPlugin.getTailscaleId(context, old)
        if (!current(gen)) { endRun(); return }
        val probe = if (health == null) MovedServerRules.Probe.NoAnswer else MovedServerRules.Probe.Answered(health.id)
        when (val step = MovedServerRules.decide(old, stored, pairStoredId, probe)) {
            is MovedServerRules.Step.Learn -> {
                ServerConfigPlugin.setServerIdIfAbsent(context, old, step.id)
                endRun()
            }
            is MovedServerRules.Step.Search -> search(gen, old, step.wantedId, pairUrl)
            MovedServerRules.Step.Stop, MovedServerRules.Step.Skip -> endRun()
        }
    }

    private fun search(gen: Int, old: String, wanted: String, pairUrlAtCheck: String?) {
        val d = discovery ?: run { endRun(); return }
        if (!current(gen)) { endRun(); return }
        val listener = object : ServerDiscovery.Listener {
            override fun onServerFound(generation: Int, found: DiscoveryState.Found) {
                worker.post { onFoundCard(gen, old, wanted, pairUrlAtCheck, found) }
            }
            override fun onServerLost(generation: Int, id: String) {}
            override fun onDiscoveryFailed(generation: Int, message: String) {
                worker.post { if (current(gen) && discovery != null) endRun() }
            }
        }
        if (d.start(listener) == null) { endRun(); return }
        val timeout = Runnable { if (current(gen)) endRun() }
        searchTimeout = timeout
        worker.postDelayed(timeout, MovedServerRules.SEARCH_BOUND_MS)
    }

    private fun onFoundCard(gen: Int, old: String, wanted: String, pairUrlAtCheck: String?, card: DiscoveryState.Found) {
        if (!current(gen) || !running || discovery == null) return
        if (!MovedServerRules.acceptCandidate(wanted, old, card.id, card.url)) return
        val context = activity.applicationContext
        if (MovedServerRules.Declines.isDeclined(ServerConfigPlugin.getMovedDeclines(context, old), card.url,
                System.currentTimeMillis())) return
        stopSearch()
        if (gate.reserve(card.url, null, null, System.currentTimeMillis(), SystemClock.elapsedRealtime()) != PromptGate.Decision.ASK) {
            endRun()
            return
        }
        // In the phone's language (AndroidWords; translations phase 8c). MovedServerRules.alertWords names the accepting and the
        // declining words, and AlertWords.label puts the accepting ones on the POSITIVE button, which is what makes a tap on it
        // USE_IT (PromptGate.outcomeOf): the words themselves decide nothing.
        val words = AndroidWords.of(activity)
        val message = MovedServerRules.promptMessage(old, card.url, card.name,
            ServerConfigPlugin.getStoredName(context, old), card.fingerprint, words)
        val prompt = SecureAddressPrompt(onShown = { gate.shown(SystemClock.elapsedRealtime()) }) { result ->
            pendingPrompt = null
            gate.release()
            worker.post { handleOutcome(gen, old, wanted, pairUrlAtCheck, card, result) }
        }
        pendingPrompt = prompt
        prompt.show(activity, message, alert = MovedServerRules.alertWords(words), requireResumed = true)
    }

    private fun handleOutcome(gen: Int, old: String, wanted: String, pairUrlAtCheck: String?,
        card: DiscoveryState.Found, result: PromptGate.Outcome) {
        if (!current(gen)) { endRun(); return }
        when (result) {
            PromptGate.Outcome.DONT_USE_IT -> {
                ServerConfigPlugin.recordMovedDecline(activity.applicationContext, old, card.url)
                endRun()
            }
            PromptGate.Outcome.USE_IT -> {
                // Re-check at the tap. Discovery's earlier card is only a suggestion, and its address may have changed hands.
                val live = healthProbe.fetchUrl(card.url)
                if (!current(gen) || live?.id != wanted) { endRun(); return }
                ServerConfigPlugin.moveServer(activity.applicationContext, old, card.url, wanted, live.name,
                    pairUrlAtCheck, mayCommit = { current(gen) }) { moved ->
                    if (moved) activity.runOnUiThread {
                        if (current(gen)) {
                            MainActivity.recreateLog.noteRecreate(MainActivity.recreateClockMs())
                            AudioService.stopForServerChange(activity)
                            noteAcceptedMoveRestart(card.url)
                            activity.recreate()
                        }
                    }
                    worker.post { endRun() }
                }
            }
            else -> endRun() // Timeout, dismissal, no window, cancellation and failure store no decline.
        }
    }

    private fun stopSearch() {
        searchTimeout?.let { worker.removeCallbacks(it) }
        searchTimeout = null
        discovery?.release()
        discovery = null
    }

    private fun endRun() {
        stopSearch()
        if (running) {
            running = false
            synchronized(runLock) { inFlight = false }
        }
    }
}
