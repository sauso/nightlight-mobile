package com.sauso.nightlight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The packaged words of the native prompts and the notification, in EVERY language the app ships (translations phase 8c, #1282;
 * Codex plan review M3 and M5). It reads the real strings.xml of every `res/values-<language>` folder (and `res/values`), the ones
 * Android packages, not a copy. (Not written as a glob: a star then a slash would END this block comment, which broke CI once.) It
 * holds them to four things:
 *  1. the English file equals NativeWords.ENGLISH, the English the rules tests pin, so the two cannot drift;
 *  2. every language has exactly the English names, and the same `%n$s` placeholders in each string;
 *  3. every string of every language formats with sample arguments (a stray `%` fails here, not on a phone), and is written the
 *     way Android reads it (an unescaped apostrophe or double quote, which Android refuses or drops, fails here);
 *  4. the two confirmation prompts, BUILT from each language through the real rules, still show what makes them a gate: the
 *     secure-address prompt the saved address and the FULL host, the moved-server prompt the new and old addresses, the offered
 *     name, the code and, when the saved name differs, the warning naming it.
 *
 * What Android does with these files on a phone (picking values-fr on a French phone) is the platform's, and is not tested here.
 */
class NativeWordsResourcesTest {

    // JUnit's fail() is a Java void, which Kotlin cannot use where a value is expected; this one is typed Nothing.
    private fun failWith(message: String): Nothing = throw AssertionError(message)

    // ---- Reading the resource files the way Android does ----

    // Unit tests run with the module (android/app) as the working directory; Gradle from the repo root has been seen to differ
    // (the same lookup as BackupRulesTest).
    private fun resDir(): File {
        val here = File("src/main/res")
        return if (here.isDirectory) here else File("android/app/src/main/res")
    }

    /** Every `values*` folder that has a strings.xml, by language: `values` is English, `values-fr` French. */
    private fun languageFiles(): Map<String, File> {
        val dirs = resDir().listFiles { f -> f.isDirectory && (f.name == "values" || f.name.startsWith("values-")) }.orEmpty()
        return dirs.filter { File(it, "strings.xml").isFile }
            .associate { (if (it.name == "values") "en" else it.name.removePrefix("values-")) to File(it, "strings.xml") }
            .toSortedMap()
    }

    private data class Entry(val text: String, val translatable: Boolean)

    private fun parse(file: File): Map<String, Entry> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.documentElement.getElementsByTagName("string")
        val out = LinkedHashMap<String, Entry>()
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as Element
            val name = e.getAttribute("name")
            assertFalse("${file.parentFile.name}: $name is defined twice", out.containsKey(name))
            out[name] = Entry(decode(e.textContent, "${file.parentFile.name}/$name"), e.getAttribute("translatable") != "false")
        }
        return out
    }

    /**
     * The text Android makes of a <string>'s content (aapt2's rules, the parts these files can meet): `\n`, `\t`, `\'`, `\"`,
     * `\\`, `\@`, `\?` and `\uXXXX` are escapes; a run of literal white space is one space, trimmed at both ends. Stricter than
     * aapt2 where it would silently change the text: an unescaped double quote (Android drops it and starts a quoted run) fails,
     * like an unescaped apostrophe (aapt2 refuses the build), an unknown escape, or a value Android reads as a reference.
     */
    private fun decode(raw: String, where: String): String {
        val start = raw.trimStart(' ', '\t', '\n', '\r')
        assertFalse("$where: a value starting with @ or ? is read as a resource reference", start.startsWith("@") || start.startsWith("?"))
        val chars = StringBuilder()
        val literalSpace = ArrayList<Boolean>()
        var i = 0
        var inSpace = false
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\') {
                if (i + 1 >= raw.length) failWith("$where: a lone \\ at the end")
                when (val e = raw[i + 1]) {
                    'n' -> chars.append('\n')
                    't' -> chars.append('\t')
                    '\\', '\'', '"', '@', '?' -> chars.append(e)
                    'u' -> {
                        if (i + 6 > raw.length) failWith("$where: a short \\u escape")
                        chars.append(raw.substring(i + 2, i + 6).toInt(16).toChar())
                        i += 4
                    }
                    else -> failWith("$where: \\$e is not an escape Android knows")
                }
                literalSpace.add(false)
                inSpace = false
                i += 2
                continue
            }
            if (c == '"') failWith("$where: an unescaped \" is dropped by Android (it starts a quoted run); write \\\"")
            if (c == '\'') failWith("$where: Android refuses an apostrophe not preceded by a backslash; write \\' or the typographic ’")
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                if (!inSpace) {
                    chars.append(' ')
                    literalSpace.add(true)
                }
                inSpace = true
            } else {
                chars.append(c)
                literalSpace.add(false)
                inSpace = false
            }
            i++
        }
        var from = 0
        var to = chars.length
        while (from < to && literalSpace[from]) from++
        while (to > from && literalSpace[to - 1]) to--
        return chars.substring(from, to)
    }

    private val placeholder = Regex("%(\\d+)\\\$s")

    /** The `%n$s` indices in [template]. Any other `%` (not `%%`) fails: a phone would read it differently or throw. */
    private fun placeholders(template: String, where: String): Set<Int> {
        val found = sortedSetOf<Int>()
        var i = 0
        while (i < template.length) {
            if (template[i] != '%') {
                i++
                continue
            }
            if (i + 1 < template.length && template[i + 1] == '%') {
                i += 2
                continue
            }
            val m = placeholder.find(template, i)?.takeIf { it.range.first == i }
                ?: failWith("$where: only %1\$s-style placeholders are allowed, found: ${template.substring(i).take(8)}")
            found.add(m.groupValues[1].toInt())
            i = m.range.last + 1
        }
        return found
    }

    private fun tables(): Map<String, Map<String, Entry>> = languageFiles().mapValues { (_, f) -> parse(f) }

    /** A language's translatable strings, as text. */
    private fun texts(table: Map<String, Entry>): Map<String, String> =
        table.filterValues { it.translatable }.mapValues { it.value.text }

    /** A provider over one language's file, falling back to English for a missing name, as Android falls back to values/. */
    private fun provider(texts: Map<String, String>): (String) -> String = { key -> texts[key] ?: NativeWords.english(key) }

    // ---- 1. The English file is the English the tests pin ----

    @Test
    fun `the app ships English and French, and the check sees both`() {
        // A renamed folder must not make every check below pass over nothing.
        assertTrue(languageFiles().keys.toString(), languageFiles().keys.containsAll(listOf("en", "fr")))
    }

    @Test
    fun `values strings xml is NativeWords ENGLISH, character for character`() {
        val en = texts(tables().getValue("en"))
        assertEquals("the translatable names of values/strings.xml", NativeWords.ENGLISH.keys, en.keys)
        for ((key, english) in NativeWords.ENGLISH) assertEquals(key, english, en[key])
    }

    @Test
    fun `only the app's name and identifiers are untranslatable, and only in English`() {
        for ((lang, table) in tables()) {
            val fixed = table.filterValues { !it.translatable }.keys
            if (lang == "en") {
                assertEquals(setOf("app_name", "title_activity_main", "package_name", "custom_url_scheme"), fixed)
            } else {
                assertTrue("$lang redefines an untranslatable string: $fixed", fixed.isEmpty())
            }
        }
    }

    @Test
    fun `every prompt and notification built from the English file is byte-identical to the English default`() {
        val en = provider(texts(tables().getValue("en")))
        val saved = "http://192.168.1.50:4000"
        for (candidate in listOf("https://nightlight.example-tailnet.ts.net", "https://nightlight.example.com:8443")) {
            assertEquals(PromptGate.promptBody(saved, candidate), PromptGate.promptBody(saved, candidate, en))
        }
        val old = "http://192.168.1.50:4000"
        val moved = "http://192.168.1.51:4000"
        for ((offered, stored) in listOf("Demo" to "Demo", "New Name" to "Old Name", null to null, null to "Old Name")) {
            assertEquals(MovedServerRules.promptMessage(old, moved, offered, stored, "4f1c2b9e"),
                MovedServerRules.promptMessage(old, moved, offered, stored, "4f1c2b9e", en))
        }
        for (paused in listOf(false, true)) {
            assertEquals(NativeWords.listeningText(paused, "Hall camera"), NativeWords.listeningText(paused, "Hall camera", en))
            assertEquals(NativeWords.toggleActionLabel(paused), NativeWords.toggleActionLabel(paused, en))
        }
        assertEquals(NativeWords.stopActionLabel(), NativeWords.stopActionLabel(en))
        assertEquals(NativeWords.channelName(), NativeWords.channelName(en))
        assertEquals(NativeWords.channelDescription(), NativeWords.channelDescription(en))
        assertEquals(NativeWords.labelOrDefault(null), NativeWords.labelOrDefault(null, en))
    }

    // ---- 2 and 3. Same names, same placeholders, every string formats ----

    @Test
    fun `every language has exactly the English names`() {
        for ((lang, table) in tables()) {
            assertEquals("$lang: the names differ from English", NativeWords.ENGLISH.keys, texts(table).keys)
        }
    }

    @Test
    fun `every string has the English placeholders, and only positional ones`() {
        val english = NativeWords.ENGLISH.mapValues { (key, text) -> placeholders(text, "en/$key") }
        for ((lang, table) in tables()) {
            for ((key, text) in texts(table)) {
                val wanted = english[key] ?: continue // a stray name is the test above's failure
                assertEquals("$lang/$key: placeholders", wanted, placeholders(text, "$lang/$key"))
            }
        }
    }

    @Test
    fun `every string of every language formats with sample arguments and shows each one`() {
        for ((lang, table) in tables()) {
            for ((key, text) in texts(table)) {
                val count = NativeWords.ENGLISH[key]?.let { placeholders(it, "en/$key").maxOrNull() } ?: 0
                val args = (1..count).map { "<arg$it-x7q>" }.toTypedArray()
                // String.format itself, not NativeWords.fill: fill falls back to English on a bad template, which would hide it.
                val out = try {
                    String.format(Locale.ROOT, text, *args)
                } catch (e: java.util.IllegalFormatException) {
                    failWith("$lang/$key does not format: ${e.message}")
                }
                for (arg in args) assertTrue("$lang/$key leaves out $arg: $out", out.contains(arg))
            }
        }
    }

    // ---- 4. The gates, built from each language through the real rules ----

    // The saved address shares the host's first labels, so a translation that showed the saved address where the host belongs
    // (or only the start of the host) would still "contain nightlight.home.example.org", and only the FULL host check fails it.
    private val savedLookalike = "http://nightlight.home.example.org:4000"
    private val customCandidate = "https://nightlight.home.example.org.x7q-secure.example.net:8443"
    private val customHost = "nightlight.home.example.org.x7q-secure.example.net:8443"
    private val tailscaleSaved = "http://nightlight-home-x7q.local:4000"
    private val tailscaleCandidate = "https://nightlight-home-x7q.tail9z3k.ts.net"
    private val tailscaleHost = "nightlight-home-x7q.tail9z3k.ts.net"

    @Test
    fun `the fixtures are the shapes the prompt really gets`() {
        assertTrue(EndpointRules.isCustomUrl(customCandidate))
        assertTrue(EndpointRules.isTailscaleUrl(tailscaleCandidate))
        assertFalse("the lookalike must not already contain the host", savedLookalike.contains(customHost))
    }

    @Test
    fun `in every language the secure-address prompt shows the saved address and the FULL host`() {
        for ((lang, table) in tables()) {
            val words = provider(texts(table))
            val custom = PromptGate.promptBody(savedLookalike, customCandidate, words)
            assertTrue("$lang (custom) lost the saved address: $custom", custom.contains(savedLookalike))
            assertTrue("$lang (custom) lost the full host: $custom", custom.contains(customHost))
            val tailscale = PromptGate.promptBody(tailscaleSaved, tailscaleCandidate, words)
            assertTrue("$lang (Tailscale) lost the saved address: $tailscale", tailscale.contains(tailscaleSaved))
            assertTrue("$lang (Tailscale) lost the full host: $tailscale", tailscale.contains(tailscaleHost))
        }
    }

    @Test
    fun `in every language the moved-server prompt shows both addresses, the offered name, the code and the name warning`() {
        // Each value is distinct from the others, so one cannot stand in for another in `contains`.
        val old = "http://192.168.1.50:4000"
        val new = "http://10.0.0.77:4001"
        val offered = "Offered-x7q"
        val stored = "Stored-k3m"
        val code = "9e8d7c6b"
        for ((lang, table) in tables()) {
            val words = provider(texts(table))
            val message = MovedServerRules.promptMessage(old, new, offered, stored, code, words)
            for ((what, value) in listOf("new address" to new, "old address" to old, "offered name" to offered, "code" to code,
                    "saved name" to stored)) {
                assertTrue("$lang lost the $what: $message", message.contains(value))
            }
            val warning = NativeWords.fill(NativeWords.MOVED_NAME_DIFFERS, words, stored)
            assertTrue("$lang: an empty name warning", warning.isNotBlank())
            assertTrue("$lang lost the name warning: $message", message.contains("\n" + warning))
            // The warning comes from the rule, not the wording: with the same name it is not there.
            val same = MovedServerRules.promptMessage(old, new, offered, offered, code, words)
            assertFalse("$lang warns about an unchanged name: $same",
                same.contains(NativeWords.fill(NativeWords.MOVED_NAME_DIFFERS, words, offered)))
        }
    }

    @Test
    fun `in every language each prompt's two buttons say different things`() {
        for ((lang, table) in tables()) {
            val words = provider(texts(table))
            for ((accept, decline) in listOf(NativeWords.SECURE_USE_IT to NativeWords.SECURE_DONT_USE_IT,
                    NativeWords.MOVED_USE_NEW_ADDRESS to NativeWords.MOVED_NOT_NOW)) {
                assertTrue("$lang/$accept is blank", words(accept).isNotBlank())
                assertTrue("$lang/$decline is blank", words(decline).isNotBlank())
                assertNotEquals("$lang: both buttons read the same, the person cannot tell yes from no", words(accept), words(decline))
            }
            for (title in listOf(NativeWords.SECURE_TITLE, NativeWords.MOVED_TITLE)) assertTrue("$lang/$title", words(title).isNotBlank())
        }
    }

    /**
     * The gate decides by WHICH button was tapped (PromptGate.outcomeOf takes the button, not its words; SecureAddressPrompt binds
     * each listener to its button), so a translated label cannot change what a tap does. Shown here with the packaged French: its
     * labels differ from the English ones, and the decisions are the same.
     */
    @Test
    fun `a translated label does not change what a tap decides`() {
        val en = provider(texts(tables().getValue("en")))
        val fr = provider(texts(tables().getValue("fr")))
        assertNotEquals("the French accept label must be a real translation for this to show anything",
            en(NativeWords.SECURE_USE_IT), fr(NativeWords.SECURE_USE_IT))
        assertNotEquals(en(NativeWords.MOVED_USE_NEW_ADDRESS), fr(NativeWords.MOVED_USE_NEW_ADDRESS))
        assertEquals(PromptGate.Outcome.USE_IT, PromptGate.outcomeOf(PromptGate.Button.POSITIVE))
        assertEquals(PromptGate.Outcome.DONT_USE_IT, PromptGate.outcomeOf(PromptGate.Button.NEGATIVE))
        assertEquals(PromptGate.Effect.SAVE, PromptGate.effectOf(PromptGate.outcomeOf(PromptGate.Button.POSITIVE)))
        assertEquals(PromptGate.Effect.REMEMBER_DECLINE_AND_REFUSE, PromptGate.effectOf(PromptGate.outcomeOf(PromptGate.Button.NEGATIVE)))
    }

    // ---- The Android lookup table and the fallbacks ----

    @Test
    fun `every key has its own string resource`() {
        val ids = NativeWords.ENGLISH.keys.associateWith { AndroidWords.idOf(it) }
        for ((key, id) in ids) assertNotNull("$key has no R.string entry in AndroidWords.idOf", id)
        assertEquals("two keys share a resource", ids.size, ids.values.toSet().size)
        assertNull(AndroidWords.idOf("not_a_key"))
    }

    @Test
    fun `a template that cannot be formatted falls back to English, one that drops a place does not`() {
        // The fallback only stops a crash; dropping the host must stay visible to the guards above.
        val broken: (String) -> String = { key -> if (key == NativeWords.SECURE_BODY_CUSTOM) "Broken %q %2\$s" else NativeWords.english(key) }
        assertEquals(PromptGate.promptBody(savedLookalike, customCandidate), PromptGate.promptBody(savedLookalike, customCandidate, broken))
        val dropped: (String) -> String = { key -> if (key == NativeWords.SECURE_BODY_CUSTOM) "Server %1\$s offered an address." else NativeWords.english(key) }
        assertEquals("Server $savedLookalike offered an address.", PromptGate.promptBody(savedLookalike, customCandidate, dropped))
    }

    @Test
    fun `the notification builders use the packaged words of each language`() {
        for ((lang, table) in tables()) {
            val words = provider(texts(table))
            assertTrue(lang, NativeWords.listeningText(false, "Hall camera", words).contains("Hall camera"))
            assertTrue(lang, NativeWords.listeningText(true, "Hall camera", words).contains("Hall camera"))
            assertNotEquals("$lang: listening and paused read the same", NativeWords.listeningText(false, "X", words),
                NativeWords.listeningText(true, "X", words))
            assertNotEquals("$lang: Pause and Resume read the same", NativeWords.toggleActionLabel(false, words),
                NativeWords.toggleActionLabel(true, words))
        }
        val fr = provider(texts(tables().getValue("fr")))
        assertEquals("caméra", NativeWords.labelOrDefault(null, fr))
        assertEquals("an empty label is shown as sent, as before", "", NativeWords.labelOrDefault("", fr))
    }
}
