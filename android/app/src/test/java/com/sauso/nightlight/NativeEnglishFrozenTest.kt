package com.sauso.nightlight

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The English the native prompts and the listening notification show, pinned WHOLE before translations phase 8c (#1282)
 * moves those words into string resources. PromptGateTest and MovedServerRulesTest check the parts a person relies on (the
 * full host, both addresses, the name warning) with `contains`; this file pins every character, line break included, so moving
 * the words cannot change an English phone's text by a space.
 *
 * Fixtures are documentation addresses and invented names.
 */
class NativeEnglishFrozenTest {

    private val saved = "http://192.168.1.50:4000"
    private val old = "http://192.168.1.50:4000"
    private val moved = "http://192.168.1.51:4000"

    @Test
    fun `the secure-address prompt for a Tailscale address, word for word`() {
        assertEquals(
            "Your server at http://192.168.1.50:4000 offered this secure address:\n\n" +
                "nightlight.example-tailnet.ts.net\n\n" +
                "Only use it if you have just turned on the secure address in your server's Settings → Remote Access " +
                "and the name matches the one shown there.",
            PromptGate.promptBody(saved, "https://nightlight.example-tailnet.ts.net"),
        )
    }

    @Test
    fun `the secure-address prompt for a custom address, word for word`() {
        assertEquals(
            "Your server at http://192.168.1.50:4000 offered this secure address:\n\n" +
                "nightlight.example.com:8443\n\n" +
                "This is your own address for this server. Continue only if you set up this address yourself.",
            PromptGate.promptBody(saved, "https://nightlight.example.com:8443"),
        )
    }

    @Test
    fun `the secure-address prompt's title and buttons`() {
        assertEquals("Use this secure address?", SecureAddressPrompt.TITLE)
        assertEquals("Use it", SecureAddressPrompt.USE_IT)
        assertEquals("Don't use it", SecureAddressPrompt.DONT_USE_IT)
    }

    @Test
    fun `the moved-server prompt with an unchanged name, word for word`() {
        assertEquals(
            "Nightlight found it again on your Wi-Fi.\n\n" +
                "Old address: http://192.168.1.50:4000\nNew address: http://192.168.1.51:4000\nName: Demo Server\nCode: 4f1c2b9e" +
                "\n\nOnly use it if you recognise this address (check your server or router).",
            MovedServerRules.promptMessage(old, moved, "Demo Server", "Demo Server", "4f1c2b9e"),
        )
    }

    @Test
    fun `the moved-server prompt with a changed name, word for word`() {
        assertEquals(
            "Nightlight found it again on your Wi-Fi.\n\n" +
                "Old address: http://192.168.1.50:4000\nNew address: http://192.168.1.51:4000\nName: New Name\nCode: 4f1c2b9e" +
                "\nThe name is different from the one you saved (\"Old Name\")." +
                "\n\nOnly use it if you recognise this address (check your server or router).",
            MovedServerRules.promptMessage(old, moved, "New Name", "Old Name", "4f1c2b9e"),
        )
    }

    @Test
    fun `the moved-server prompt with no offered name shows Nightlight, word for word`() {
        assertEquals(
            "Nightlight found it again on your Wi-Fi.\n\n" +
                "Old address: http://192.168.1.50:4000\nNew address: http://192.168.1.51:4000\nName: Nightlight\nCode: 4f1c2b9e" +
                "\n\nOnly use it if you recognise this address (check your server or router).",
            MovedServerRules.promptMessage(old, moved, null, null, "4f1c2b9e"),
        )
    }

    /**
     * The words AudioService used to hold as literals ("Listening to $currentLabel", "Paused - $currentLabel", "Pause",
     * "Resume", "Stop", the channel's "Background listening" and its description, and the "camera" fallback that
     * BackgroundAudioPlugin and AudioService both used), now built by the pure NativeWords builders AudioService calls. Before
     * phase 8c this test read them from AudioService.kt's source, the only place they existed; the values are unchanged.
     */
    @Test
    fun `the listening notification's English`() {
        assertEquals("Listening to Hall camera", NativeWords.listeningText(false, "Hall camera"))
        assertEquals("Paused - Hall camera", NativeWords.listeningText(true, "Hall camera"))
        assertEquals("Pause", NativeWords.toggleActionLabel(false))
        assertEquals("Resume", NativeWords.toggleActionLabel(true))
        assertEquals("Stop", NativeWords.stopActionLabel())
        assertEquals("Background listening", NativeWords.channelName())
        assertEquals("Shown while Nightlight keeps listening with the screen off", NativeWords.channelDescription())
        assertEquals("camera", NativeWords.labelOrDefault(null))
        assertEquals("Listening to camera", NativeWords.listeningText(false, NativeWords.labelOrDefault(null)))
        assertEquals("the web app's label wins", "Hall camera", NativeWords.labelOrDefault("Hall camera"))
    }
}
