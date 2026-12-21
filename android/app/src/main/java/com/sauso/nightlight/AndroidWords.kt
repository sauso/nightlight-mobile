package com.sauso.nightlight

import android.content.Context

/**
 * The phone's own words for NativeWords' keys, from the app's string resources (translations phase 8c, #1282).
 *
 * Nothing here chooses a language: Android does, from the phone's settings. It reads `res/values-fr/strings.xml` on a phone set
 * to French (any French region) and `res/values/strings.xml`, the English, on any other phone and for any string a language
 * leaves out. So the native prompts and the notification follow the PHONE's language, while the web app after the setup screens
 * follows the app's own language setting on the server: a phone in English with the app in French shows one of each, a known
 * limit (docs/platforms.md "Language"). The native code cannot ask the web app: the moved-server prompt can open before any page
 * has loaded.
 *
 * Glue: reading a resource needs a Context, so no JVM test runs [of]. [idOf] is pure and NativeWordsResourcesTest checks it
 * names a resource for every key, and the resource files themselves.
 */
internal object AndroidWords {

    /** A provider for the builders in NativeWords, PromptGate and MovedServerRules. Never shows a key: anything it cannot read is English. */
    fun of(context: Context): (String) -> String = { key ->
        val id = idOf(key)
        val text = if (id == null) null else try {
            context.getString(id)
        } catch (e: Exception) {
            null
        }
        text ?: NativeWords.english(key)
    }

    /**
     * The resource for each key. An explicit table, not Resources.getIdentifier: the compiler then checks that every name exists
     * in values/strings.xml, and resource shrinking (off today) could not drop a string that is only ever looked up by name.
     */
    fun idOf(key: String): Int? = when (key) {
        NativeWords.SECURE_TITLE -> R.string.secure_prompt_title
        NativeWords.SECURE_USE_IT -> R.string.secure_prompt_use_it
        NativeWords.SECURE_DONT_USE_IT -> R.string.secure_prompt_dont_use_it
        NativeWords.SECURE_BODY_TAILSCALE -> R.string.secure_prompt_body_tailscale
        NativeWords.SECURE_BODY_CUSTOM -> R.string.secure_prompt_body_custom
        NativeWords.MOVED_TITLE -> R.string.moved_prompt_title
        NativeWords.MOVED_NOT_NOW -> R.string.moved_prompt_not_now
        NativeWords.MOVED_USE_NEW_ADDRESS -> R.string.moved_prompt_use_new_address
        NativeWords.MOVED_BODY -> R.string.moved_prompt_body
        NativeWords.MOVED_NAME_DIFFERS -> R.string.moved_prompt_name_differs
        NativeWords.NOTIFICATION_LISTENING -> R.string.notification_listening
        NativeWords.NOTIFICATION_PAUSED -> R.string.notification_paused
        NativeWords.NOTIFICATION_PAUSE -> R.string.notification_action_pause
        NativeWords.NOTIFICATION_RESUME -> R.string.notification_action_resume
        NativeWords.NOTIFICATION_STOP -> R.string.notification_action_stop
        NativeWords.NOTIFICATION_CHANNEL_NAME -> R.string.notification_channel_name
        NativeWords.NOTIFICATION_CHANNEL_DESCRIPTION -> R.string.notification_channel_description
        NativeWords.NOTIFICATION_DEFAULT_LABEL -> R.string.notification_default_label
        else -> null
    }
}
