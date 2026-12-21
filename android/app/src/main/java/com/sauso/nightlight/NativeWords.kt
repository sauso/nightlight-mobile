package com.sauso.nightlight

import java.util.IllegalFormatException
import java.util.Locale

/**
 * The words the app's NATIVE code shows a person (translations phase 8c, #1282): the "Use this secure address?" prompt, the
 * "Your server has a new address" prompt, and the background-listening notification (its text, its Pause / Resume / Stop
 * buttons and its channel's name and description in the system settings).
 *
 * WHY a provider, `(key) -> String`, whose DEFAULT is the English below: the rules that build these texts
 * (PromptGate.promptBody, MovedServerRules.promptMessage and the notification builders here) are pure Kotlin, so the JVM tests
 * run exactly them, without Android. On a phone the Android layer passes [AndroidWords.of], which reads the app's string
 * resources: Android itself picks `values-fr/strings.xml` on a phone set to French and `values/strings.xml` (English) otherwise,
 * and for any string a language leaves out. A caller that passes nothing (every test written before 8c, any future caller with
 * no Context) gets exactly the English the app showed before. The keys ARE the resource names, and NativeWordsResourcesTest
 * holds `values/strings.xml` equal to [ENGLISH], so the two copies of the English cannot drift.
 *
 * WHAT IS NOT HERE, on purpose: the sentences a plugin rejects a call with (EndpointRules.refusal, ServerConfigPlugin's
 * NOT_THE_FOUND_SERVER and the rest, DownloadPlugin's) stay English in the code. They are a machine contract, not text for a
 * person: the web app's classifyAddRefusal (nativeBridge.js) reads them by their words ("Couldn't reach", "different server"),
 * and the bundled setup page recognises them by the whole sentence (www/words.js NATIVE_MESSAGES, which a test checks against
 * the native sources) to show its own translated phrase. Translating them here would break both. Log lines stay English too:
 * they are for whoever reads the log.
 */
object NativeWords {

    // ---- Keys: each is the name of a <string> in res/values/strings.xml and every res/values-xx/strings.xml ----

    const val SECURE_TITLE = "secure_prompt_title"
    const val SECURE_USE_IT = "secure_prompt_use_it"
    const val SECURE_DONT_USE_IT = "secure_prompt_dont_use_it"
    // Two whole templates rather than one with an instruction slot: each language can then word the whole message as it
    // reads best, and the guard can require the saved address (%1$s) and the full host (%2$s) in each.
    const val SECURE_BODY_TAILSCALE = "secure_prompt_body_tailscale"
    const val SECURE_BODY_CUSTOM = "secure_prompt_body_custom"

    const val MOVED_TITLE = "moved_prompt_title"
    const val MOVED_NOT_NOW = "moved_prompt_not_now"
    const val MOVED_USE_NEW_ADDRESS = "moved_prompt_use_new_address"
    // %1$s old address, %2$s new address, %3$s the offered name, %4$s the short code, %5$s the name warning: empty, or a line
    // break and MOVED_NAME_DIFFERS. The line break is added by the code, so a language never has to start a string with one.
    const val MOVED_BODY = "moved_prompt_body"
    const val MOVED_NAME_DIFFERS = "moved_prompt_name_differs"

    const val NOTIFICATION_LISTENING = "notification_listening"
    const val NOTIFICATION_PAUSED = "notification_paused"
    const val NOTIFICATION_PAUSE = "notification_action_pause"
    const val NOTIFICATION_RESUME = "notification_action_resume"
    const val NOTIFICATION_STOP = "notification_action_stop"
    const val NOTIFICATION_CHANNEL_NAME = "notification_channel_name"
    const val NOTIFICATION_CHANNEL_DESCRIPTION = "notification_channel_description"
    // The camera word when the web app names none ("Listening to camera"); the web app normally sends the camera's name.
    const val NOTIFICATION_DEFAULT_LABEL = "notification_default_label"

    /**
     * The English, word for word what the app showed before 8c (NativeEnglishFrozenTest pins every message whole). The short
     * prompt words stay constants of the rules that own them (PromptGate, MovedServerRules: the existing tests name them); the
     * templates are here. `%1$s`-style placeholders only, so a language can put them in any order.
     */
    val ENGLISH: Map<String, String> = linkedMapOf(
        SECURE_TITLE to PromptGate.PROMPT_TITLE,
        SECURE_USE_IT to PromptGate.USE_IT_BUTTON,
        SECURE_DONT_USE_IT to PromptGate.DONT_USE_IT_BUTTON,
        SECURE_BODY_TAILSCALE to "Your server at %1\$s offered this secure address:\n\n%2\$s\n\n" +
            "Only use it if you have just turned on the secure address in your server's Settings → Remote Access " +
            "and the name matches the one shown there.",
        SECURE_BODY_CUSTOM to "Your server at %1\$s offered this secure address:\n\n%2\$s\n\n" +
            "This is your own address for this server. Continue only if you set up this address yourself.",
        MOVED_TITLE to MovedServerRules.PROMPT_TITLE,
        MOVED_NOT_NOW to MovedServerRules.NOT_NOW_BUTTON,
        MOVED_USE_NEW_ADDRESS to MovedServerRules.USE_NEW_ADDRESS_BUTTON,
        MOVED_BODY to "Nightlight found it again on your Wi-Fi.\n\n" +
            "Old address: %1\$s\nNew address: %2\$s\nName: %3\$s\nCode: %4\$s%5\$s" +
            "\n\nOnly use it if you recognise this address (check your server or router).",
        MOVED_NAME_DIFFERS to "The name is different from the one you saved (\"%1\$s\").",
        NOTIFICATION_LISTENING to "Listening to %1\$s",
        NOTIFICATION_PAUSED to "Paused - %1\$s",
        NOTIFICATION_PAUSE to "Pause",
        NOTIFICATION_RESUME to "Resume",
        NOTIFICATION_STOP to "Stop",
        NOTIFICATION_CHANNEL_NAME to "Background listening",
        NOTIFICATION_CHANNEL_DESCRIPTION to "Shown while Nightlight keeps listening with the screen off",
        NOTIFICATION_DEFAULT_LABEL to "camera",
    )

    /** The English provider, the default of every builder. A key it does not know is a programming error (a test lists them all). */
    val english: (String) -> String = { key -> ENGLISH[key] ?: throw IllegalArgumentException("no English for $key") }

    /**
     * [key]'s template from [words], with [args] in its `%1$s`... places. A template that cannot be formatted (a stray `%` in a
     * translation) falls back to the English one instead of throwing: on a phone the throw would crash the listening service or
     * the prompt's thread. NativeWordsResourcesTest formats every template of every language, so such a template should never
     * reach a release; this is the second line. A template that merely LEAVES OUT an argument is not caught here, on purpose:
     * the guards must see it (they check the built prompts contain the address, host, name and warning), and a fallback that
     * hid it would let a bad translation pass them.
     */
    fun fill(key: String, words: (String) -> String, vararg args: String): String = try {
        format(words(key), *args)
    } catch (e: IllegalFormatException) {
        format(english(key), *args)
    }

    // Locale.ROOT: every argument is a string, so no locale can change the result; it only keeps the platform's digits out.
    private fun format(template: String, vararg args: String): String = String.format(Locale.ROOT, template, *args)

    // ---- The listening notification (AudioService shows these; pure so the JVM tests run them) ----

    /** "Listening to Hall camera", or "Paused - Hall camera" while paused. */
    fun listeningText(paused: Boolean, label: String, words: (String) -> String = english): String =
        fill(if (paused) NOTIFICATION_PAUSED else NOTIFICATION_LISTENING, words, label)

    /** The camera word when the web app sent no label. Only a missing label: an empty one is shown as sent, as before. */
    fun labelOrDefault(label: String?, words: (String) -> String = english): String = label ?: words(NOTIFICATION_DEFAULT_LABEL)

    /** The one toggle button: "Pause" while playing, "Resume" while paused. */
    fun toggleActionLabel(paused: Boolean, words: (String) -> String = english): String =
        words(if (paused) NOTIFICATION_RESUME else NOTIFICATION_PAUSE)

    fun stopActionLabel(words: (String) -> String = english): String = words(NOTIFICATION_STOP)

    /** The channel's name and description, as the phone's notification settings list them. */
    fun channelName(words: (String) -> String = english): String = words(NOTIFICATION_CHANNEL_NAME)

    fun channelDescription(words: (String) -> String = english): String = words(NOTIFICATION_CHANNEL_DESCRIPTION)
}

/**
 * The words of one confirmation dialog, BY NAME: its title, the words that ACCEPT and the words that DECLINE (8c review, Opus M1
 * and Codex P1). WHY a type and not three strings: the dialog took the title and the two labels as a positional pair of strings,
 * so swapping "Use it" and "Don't use it" at a call site compiled, and every test still passed (they checked the word table,
 * not which word went on which button). Now each prompt's rule builds this (PromptGate.alertWords, MovedServerRules.alertWords),
 * the callers hand it over whole, and [label] is the ONE place a word meets a button, keyed by the same [PromptGate.Button] that
 * PromptGate.outcomeOf turns into the decision. NativeWordsResourcesTest pins both, per language.
 */
data class AlertWords(val title: String, val accept: String, val decline: String) {
    /** The words on [button]: the accepting words on the positive button, the one PromptGate.outcomeOf makes USE_IT. */
    fun label(button: PromptGate.Button): String = when (button) {
        PromptGate.Button.POSITIVE -> accept
        PromptGate.Button.NEGATIVE -> decline
    }
}
