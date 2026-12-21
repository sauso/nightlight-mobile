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

The two pages that ship inside the app, the setup page (before any server is saved) and "Can't reach your server", follow
the **phone's** language. They have to: no server is known yet, so there is no account whose language could be asked.

- **English is the default and the fallback.** The page uses the first language in your phone's list that it has words
  for (`fr-CA` and `fr_FR` count as French), and English when it has none. A phrase missing from a language shows in
  English, one phrase at a time.
- **French is a machine draft and `partial`.** No native reader has been through it, so expect some stiff or wrong
  phrases and please report them. Only these two pages have it so far. The prompts the phone itself shows (such as the
  one that asks before saving a server's secure address) are still English.
- **The web app after them follows the app's own language** (the account's or the household's setting on the server),
  not the phone's. A phone in English with the app in French, or the reverse, shows one of each. That is a known limit.
- **Messages from the phone's own code stay English underneath.** The setup page recognises the known ones (for example
  "Couldn't reach a Nightlight server at that address") and shows its own phrase in your language. A message it does not
  recognise, such as one added by a later app build, is shown as it came, in English.
- **The "Details for support" line stays English** on purpose: it is what you copy to whoever is helping you.

To add a language, copy the `en` table in `www/words.js`, translate the values (keep every `{placeholder}`), and add it to
`TABLES`. A phrase you leave out falls back to English. `npm test` checks that the keys and placeholders match English
and that every character is one the bundled fonts have (they are a small Latin subset: the Latin-1 letters of Western European languages, œ, and common punctuation, but not
Latin Extended-A, so Polish or Czech letters are missing). A language that needs other letters needs the fonts in
`www/fonts` replaced first.

