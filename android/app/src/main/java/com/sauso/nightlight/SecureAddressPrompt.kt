package com.sauso.nightlight

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The native confirmation dialog for a secure address or a moved server. Both callers pass the title, body and buttons in the
 * phone's language (NativeWords, through AndroidWords.of; translations phase 8c, #1282); the defaults below are the English, for
 * a caller that has none. What a tap means is decided by WHICH button was tapped (PromptGate.outcomeOf), never by its words.
 *
 * It is NOT cancelable (as on the iPhone, whose buttons carry no cancel style): the back key and a tap outside do nothing, so
 * neither can count as an explicit "Don't use it". [onShown] runs once it is on screen (the gate's cooldown starts then).
 *
 * It ends EXACTLY ONCE (the addendum review: exactly-once completion), with whichever comes first: a tap on "Use it" or
 * "Don't use it", a dismissal that is not a tap (the system closing it), the [PromptGate.ANSWER_TIMEOUT_MS] timeout,
 * [finish] from outside (ServerConfigPlugin.cancelPending, from MainActivity.onDestroy), no activity to show it in, or an
 * error while showing it. [onOutcome] is called once with that ending; PromptGate.effectOf says what it leads to (only the
 * explicit "Don't use it" tap stores a decline). Later endings are ignored: an AlertDialog button first calls its listener and
 * then dismisses the dialog (AlertController posts the dismiss after the click), so a tap is followed by a dismissal that must
 * change nothing; the once-guard makes that so whatever the order.
 *
 * The framework AlertDialog (android.app), not the AppCompat one: it needs no extra dependency and takes the activity's theme.
 * Glue: no JVM test reaches this; the phone checklist covers it (first learn, accept, decline, back button, timeout, a
 * rebuild while it shows).
 */
internal class SecureAddressPrompt(
    private val onShown: () -> Unit,
    private val onOutcome: (PromptGate.Outcome) -> Unit,
) {

    companion object {
        // The English, kept in PromptGate (pure, so NativeWords and the JVM tests can name it without loading this class).
        const val TITLE = PromptGate.PROMPT_TITLE
        const val USE_IT = PromptGate.USE_IT_BUTTON
        const val DONT_USE_IT = PromptGate.DONT_USE_IT_BUTTON
    }

    private val done = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())
    private val timeout = Runnable { finish(PromptGate.Outcome.TIMED_OUT) }

    // The dialog on screen. Main thread only.
    private var dialog: AlertDialog? = null

    /**
     * Shows the prompt on [activity], on the main thread. No activity, or one that is going away, ends it as NO_WINDOW. [alert]
     * comes whole from the prompt's rule (PromptGate.alertWords or MovedServerRules.alertWords), never as loose strings, so no
     * caller can put the declining words on the accepting button (8c review).
     */
    fun show(
        activity: Activity?, message: String,
        alert: AlertWords = PromptGate.alertWords(),
        requireResumed: Boolean = false,
    ) {
        main.post {
            // Ended before it could be shown (cancelPending): nothing to show.
            if (done.get()) return@post
            if (activity == null || activity.isFinishing || activity.isDestroyed ||
                (requireResumed && (activity as? MainActivity)?.movedPromptResumed != true)) {
                finish(PromptGate.Outcome.NO_WINDOW)
                return@post
            }
            try {
                val d = AlertDialog.Builder(activity)
                    .setTitle(alert.title)
                    .setMessage(message)
                    // Each button's words AND its listener come from the same Button (AlertWords.label, PromptGate.outcomeOf), both
                    // pure and tested; the label is only shown (it is translated, so it must decide nothing).
                    .setPositiveButton(alert.label(PromptGate.Button.POSITIVE)) { _, _ ->
                        finish(PromptGate.outcomeOf(PromptGate.Button.POSITIVE))
                    }
                    .setNegativeButton(alert.label(PromptGate.Button.NEGATIVE)) { _, _ ->
                        finish(PromptGate.outcomeOf(PromptGate.Button.NEGATIVE))
                    }
                    .setCancelable(false)
                    .setOnDismissListener { finish(PromptGate.Outcome.DISMISSED) }
                    .create()
                dialog = d
                d.show()
                main.postDelayed(timeout, PromptGate.ANSWER_TIMEOUT_MS)
                onShown()
            } catch (e: Exception) {
                // A window that cannot take the dialog (BadTokenException), say: refused, nothing stored.
                finish(PromptGate.Outcome.FAILED)
            }
        }
    }

    /** Ends the prompt with [outcome], the first time only. Callable from any thread. */
    fun finish(outcome: PromptGate.Outcome) {
        if (!done.compareAndSet(false, true)) return
        main.removeCallbacks(timeout)
        // Directly when already on the main thread: from MainActivity.onDestroy the window must be closed before it goes, or
        // Android reports a leaked window. Its dismiss listener then finds the prompt already ended.
        if (Looper.myLooper() == Looper.getMainLooper()) closeDialog() else main.post { closeDialog() }
        onOutcome(outcome)
    }

    private fun closeDialog() {
        val d = dialog ?: return
        dialog = null
        try {
            if (d.isShowing) d.dismiss()
        } catch (e: Exception) {
            // The window is already gone: nothing to close.
        }
    }
}
