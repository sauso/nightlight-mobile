# Platforms: Android, Android TV and iOS


- **Android** — signed APK, built in CI and attached to each GitHub release.
- **Android TV / Google TV / Fire TV** — the same APK. It shows in the TV launcher (`LEANBACK_LAUNCHER` and a banner) and
  asks for no touchscreen or microphone. The app reports whether it is on a TV through `ServerConfig.isTelevision()`
  (`TvDetect`: the television UI mode or the leanback feature), and skips the notification and battery prompts there.
  The setup and error pages work with a remote: the first found server (else **Look for my Nightlight**) takes focus, and
  the focused button has a thick white ring. The TV viewing screen is part of the web app, served by the server. Sideload
  it with `adb install`. Untried on a real TV so far (remote keys, the on-screen keyboard, the banner crop).
- **iOS** — Capacitor `ios/` project. Builds for the iOS Simulator in CI; an unsigned
  device IPA can also be produced for sideloading with a free Apple ID. App
  Store / TestFlight distribution requires an Apple Developer account.

Both platforms share the same web UI (from `nightlight/frontend`) and the same
JS↔native bridge, with the native plugins implemented per platform (Kotlin for
Android, Swift for iOS).

## Language

What the app itself shows follows the **phone's** language:

- the two pages that ship inside the app, the setup page (before any server is saved) and "Can't reach your server";
- the questions the phone asks before it changes a saved server: **Use this secure address?** and **Your server has a new
  address**, with their buttons;
- on Android, the background-listening notification: its text, its **Pause**, **Resume** and **Stop** buttons, and the
  name and description the phone's notification settings show for it.

They have to: no server is known when the pages show, so there is no account whose language could be asked, and the
new-address question can open before any page has loaded.

- **English is the default and the fallback.** The pages use the first language in your phone's list that they have words
  for (`fr-CA` and `fr_FR` count as French), and English when they have none. The prompts and the notification are chosen
  by Android itself, from the phone's language, with the same result. A phrase missing from a language shows in English,
  one phrase at a time.
- **French is a machine draft and `partial`.** No native reader has been through it, so expect some stiff or wrong
  phrases and please report them. The iPhone's own prompts are still English.
- **The web app after them follows the app's own language** (the account's or the household's setting on the server),
  not the phone's. A phone in English with the app in French, or the reverse, shows one of each: French screens with an
  English prompt, say. That is a known limit.
- **A prompt's meaning never depends on its words.** What a tap does is decided by which button it is, and in every
  language the tests require the secure-address question to show the saved address and the full secure name, and the
  new-address question to show both addresses, the server's name, its code and, if the name changed, the name you saved.
- **Messages from the phone's own code stay English underneath.** These are the sentences the app's native code answers
  the web page with, such as "Couldn't reach a Nightlight server at that address": the web app and the setup page tell
  them apart by their exact words, so translating them would break that. The setup page recognises the known ones and
  shows its own phrase in your language. A message it does not recognise, such as one added by a later app build, is
  shown as it came, in English. The app's log lines stay English too.
- **The "Details for support" line stays English** on purpose: it is what you copy to whoever is helping you.

### Adding a language

- **The two pages:** copy the `en` table in `www/words.js`, translate the values (keep every `{placeholder}`), and add it
  to `TABLES`. A phrase you leave out falls back to English. `npm test` checks that the keys and placeholders match English
  and that every character is one the bundled fonts have (they are a small Latin subset: the Latin-1 letters of Western
  European languages, œ, and common punctuation, but not Latin Extended-A, so Polish or Czech letters are missing). A
  language that needs other letters needs the fonts in `www/fonts` replaced first.
- **Android's prompts and notification:** copy the translatable strings of `android/app/src/main/res/values/strings.xml`
  into `values-<language>/strings.xml` (for example `values-de`) and translate them. Keep every `%1$s`, `%2$s` and so on
  (they may move within the sentence), and write an apostrophe as `\'` or the typographic `’`, a double quote as `\"`. The
  JVM unit tests (`NativeWordsResourcesTest`) check that the names and placeholders match English, that every string
  formats, and that both questions still show what they must (above).

