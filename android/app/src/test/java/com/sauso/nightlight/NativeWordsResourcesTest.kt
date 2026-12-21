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
 *     secure-address prompt the saved address and the FULL host (alone on its line), the moved-server prompt the old and new
 *     addresses, the offered name and the code, each on its own line in that order, and, when the saved name differs, the
 *     warning naming it;
 *  5. every shipped language has a PINNED row, written out and checked by a person: its exact button words and the exact
 *     text of both prompts from a hostile fixture. The checks in 4 see that a value is there, not what the words around it
 *     say (swapped button words, a warning that says the names match); the row does, for the languages shipped today.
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

    // A blank string is valid XML and formats fine, so nothing above sees it; on a phone it is an empty notification line or a
    // button with no words (8c review: iOS had this check, Android did not).
    @Test
    fun `every string of every language has words in it, the notification's included`() {
        for ((lang, table) in tables()) {
            for ((key, text) in texts(table)) assertTrue("$lang/$key is blank", text.isNotBlank())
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

    // The moved-server fixture: every value distinct from the others, so one cannot stand in for another.
    private val movedOld = "http://192.168.1.50:4000"
    private val movedNew = "http://10.0.0.77:4001"
    private val movedOffered = "Offered-x7q"
    private val movedStored = "Stored-k3m"
    private val movedCode = "9e8d7c6b"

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
            // The host ALONE on its own line, as in English: a translation that swapped the two places (the saved address on
            // the host's line, the host inside the sentence) still contains both, and only this sees it (8c review).
            assertTrue("$lang (custom): the host is not alone on its own line: $custom", custom.split("\n").contains(customHost))
            assertTrue("$lang (Tailscale): the host is not alone on its own line: $tailscale",
                tailscale.split("\n").contains(tailscaleHost))
            // The custom domain's instruction must not be the Tailscale one (it points at Settings, where a custom domain is
            // not listed). The same values in both, so only the instruction can differ.
            assertNotEquals("$lang: the custom and Tailscale instructions are the same text",
                NativeWords.fill(NativeWords.SECURE_BODY_CUSTOM, words, "a", "b"),
                NativeWords.fill(NativeWords.SECURE_BODY_TAILSCALE, words, "a", "b"))
        }
    }

    @Test
    fun `in every language the moved-server prompt shows both addresses, the offered name, the code and the name warning`() {
        for ((lang, table) in tables()) {
            val words = provider(texts(table))
            val message = MovedServerRules.promptMessage(movedOld, movedNew, movedOffered, movedStored, movedCode, words)
            for ((what, value) in listOf("new address" to movedNew, "old address" to movedOld, "offered name" to movedOffered,
                    "code" to movedCode, "saved name" to movedStored)) {
                assertTrue("$lang lost the $what: $message", message.contains(value))
            }
            val warning = NativeWords.fill(NativeWords.MOVED_NAME_DIFFERS, words, movedStored)
            assertTrue("$lang: an empty name warning", warning.isNotBlank())
            assertTrue("$lang lost the name warning: $message", message.contains("\n" + warning))
            // The warning comes from the rule, not the wording: with the same name it is not there.
            val same = MovedServerRules.promptMessage(movedOld, movedNew, movedOffered, movedOffered, movedCode, words)
            assertFalse("$lang warns about an unchanged name: $same",
                same.contains(NativeWords.fill(NativeWords.MOVED_NAME_DIFFERS, words, movedOffered)))
        }
    }

    // Each value on a line of its own, in the English order: old address, new address, name, code; then the warning on a line
    // of its own. A translation that swapped two places (old and new, or name and code) keeps every value, so `contains` passes;
    // the order does not (8c review). A language that needs another order changes this test and its pinned row, on purpose.
    @Test
    fun `in every language the moved-server prompt keeps each value on its own line, in the English order`() {
        for ((lang, table) in tables()) {
            val words = provider(texts(table))
            val message = MovedServerRules.promptMessage(movedOld, movedNew, movedOffered, movedStored, movedCode, words)
            val lines = message.split("\n")
            val at = listOf(movedOld, movedNew, movedOffered, movedCode, movedStored).map { value ->
                assertEquals("$lang: $value is not on exactly one line: $message", 1, lines.count { it.contains(value) })
                lines.indexOfFirst { it.contains(value) }
            }
            assertTrue("$lang: old address, new address, name and code are not in that order: $message",
                at[0] < at[1] && at[1] < at[2] && at[2] < at[3])
            assertFalse("$lang: the warning shares a line with another value: $message", at[4] in at.subList(0, 4))
        }
    }

    // ---- 5. The pinned rows: what each shipped language must show, checked by a person ----

    /**
     * One shipped language's known-good words (8c review, Codex P1 and Opus M2). WHY: the checks above prove a value is THERE,
     * not what the words around it say: a translation that swapped "use it" and "don't use it", or whose warning said the names
     * MATCH, passes all of them. A row is written out by hand and checked once by someone who reads the language; any later
     * change to that language's file then fails here until its row is changed too, on purpose. The French row was checked by the
     * author against the English (French is a machine draft; no native reader has seen it). Adding a language means adding its
     * row: the next test fails until it is there.
     */
    private data class Pinned(
        val secureTitle: String, val secureAccept: String, val secureDecline: String,
        val movedTitle: String, val movedAccept: String, val movedDecline: String,
        // The two prompts from the hostile fixtures above: secure for the custom and the Tailscale address, moved with a
        // changed name (so the warning is in it).
        val secureCustom: String, val secureTailscale: String, val moved: String,
    )

    private val pinned: Map<String, Pinned> = mapOf(
        "en" to Pinned(
            secureTitle = "Use this secure address?", secureAccept = "Use it", secureDecline = "Don't use it",
            movedTitle = "Your server has a new address", movedAccept = "Use new address", movedDecline = "Not now",
            secureCustom = "Your server at http://nightlight.home.example.org:4000 offered this secure address:\n\n" +
                "nightlight.home.example.org.x7q-secure.example.net:8443\n\n" +
                "This is your own address for this server. Continue only if you set up this address yourself.",
            secureTailscale = "Your server at http://nightlight-home-x7q.local:4000 offered this secure address:\n\n" +
                "nightlight-home-x7q.tail9z3k.ts.net\n\n" +
                "Only use it if you have just turned on the secure address in your server's Settings → Remote Access " +
                "and the name matches the one shown there.",
            moved = "Nightlight found it again on your Wi-Fi.\n\n" +
                "Old address: http://192.168.1.50:4000\nNew address: http://10.0.0.77:4001\nName: Offered-x7q\nCode: 9e8d7c6b\n" +
                "The name is different from the one you saved (\"Stored-k3m\").\n\n" +
                "Only use it if you recognise this address (check your server or router).",
        ),
        "fr" to Pinned(
            secureTitle = "Utiliser cette adresse sécurisée ?", secureAccept = "L’utiliser", secureDecline = "Ne pas l’utiliser",
            movedTitle = "Votre serveur a une nouvelle adresse", movedAccept = "Utiliser la nouvelle adresse",
            movedDecline = "Plus tard",
            secureCustom = "Votre serveur à l’adresse http://nightlight.home.example.org:4000 propose cette adresse sécurisée :\n\n" +
                "nightlight.home.example.org.x7q-secure.example.net:8443\n\n" +
                "Il s’agit de votre propre adresse pour ce serveur. Ne continuez que si vous avez configuré cette adresse vous-même.",
            secureTailscale = "Votre serveur à l’adresse http://nightlight-home-x7q.local:4000 propose cette adresse sécurisée :\n\n" +
                "nightlight-home-x7q.tail9z3k.ts.net\n\n" +
                "Ne l’utilisez que si vous venez d’activer l’adresse sécurisée dans les Paramètres → Accès à distance de votre " +
                "serveur et que le nom correspond à celui qui y est affiché.",
            moved = "Nightlight l’a retrouvé sur votre Wi-Fi.\n\n" +
                "Ancienne adresse : http://192.168.1.50:4000\nNouvelle adresse : http://10.0.0.77:4001\nNom : Offered-x7q\n" +
                "Code : 9e8d7c6b\nCe nom diffère de celui que vous aviez enregistré (« Stored-k3m »).\n\n" +
                "Ne l’utilisez que si vous reconnaissez cette adresse (vérifiez sur votre serveur ou votre routeur).",
        ),
    )

    @Test
    fun `every shipped language has a pinned row, and every pinned row is shipped`() {
        assertEquals("add the new language's row to `pinned` (docs/platforms.md, Adding a language)", languageFiles().keys, pinned.keys)
    }

    @Test
    fun `each shipped language shows exactly its pinned words and prompts`() {
        for ((lang, table) in tables()) {
            val row = pinned[lang] ?: continue // the test above fails for a language with no row
            val words = provider(texts(table))
            assertEquals("$lang: the secure-address alert's words", AlertWords(row.secureTitle, row.secureAccept, row.secureDecline),
                PromptGate.alertWords(words))
            assertEquals("$lang: the moved-server alert's words", AlertWords(row.movedTitle, row.movedAccept, row.movedDecline),
                MovedServerRules.alertWords(words))
            assertEquals("$lang: the custom secure prompt", row.secureCustom, PromptGate.promptBody(savedLookalike, customCandidate, words))
            assertEquals("$lang: the Tailscale secure prompt", row.secureTailscale,
                PromptGate.promptBody(tailscaleSaved, tailscaleCandidate, words))
            assertEquals("$lang: the moved-server prompt", row.moved,
                MovedServerRules.promptMessage(movedOld, movedNew, movedOffered, movedStored, movedCode, words))
        }
    }

    // Which words go on which button: the dialog takes AlertWords whole, and AlertWords.label is keyed by the same Button that
    // PromptGate.outcomeOf decides by. So the accepting words sit on the button that accepts, in every language (8c review).
    @Test
    fun `the accepting words go on the button that accepts, in English and in every shipped language`() {
        assertEquals(AlertWords("Use this secure address?", "Use it", "Don't use it"), PromptGate.alertWords())
        assertEquals(AlertWords("Your server has a new address", "Use new address", "Not now"), MovedServerRules.alertWords())
        for ((lang, table) in tables()) {
            val words = provider(texts(table))
            for (alert in listOf(PromptGate.alertWords(words), MovedServerRules.alertWords(words))) {
                assertEquals("$lang: ${alert.title}", alert.accept, alert.label(PromptGate.Button.POSITIVE))
                assertEquals("$lang: ${alert.title}", alert.decline, alert.label(PromptGate.Button.NEGATIVE))
                assertNotEquals("$lang: ${alert.title}: both buttons read the same", alert.accept, alert.decline)
            }
        }
        assertEquals(PromptGate.Outcome.USE_IT, PromptGate.outcomeOf(PromptGate.Button.POSITIVE))
        assertEquals(PromptGate.Outcome.DONT_USE_IT, PromptGate.outcomeOf(PromptGate.Button.NEGATIVE))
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
