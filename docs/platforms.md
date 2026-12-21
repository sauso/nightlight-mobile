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
  address**, with their buttons, on Android and on the iPhone;
- on Android, the background-listening notification: its text, its **Pause**, **Resume** and **Stop** buttons, and the
  name and description the phone's notification settings show for it;
- on the iPhone, the permission texts iOS shows when it asks for the microphone (two-way audio) and for the local network
  (finding your server on Wi-Fi). The iPhone app shows no notification of its own.

They have to: no server is known when the pages show, so there is no account whose language could be asked, and the
new-address question can open before any page has loaded.

- **English is the default and the fallback.** The pages use the first language in your phone's list that they have words
  for (`fr-CA` and `fr_FR` count as French), and English when they have none. The prompts, the notification and the
  permission texts are chosen by Android or iOS itself from the same list, read in order: a phone set to German and then
  French shows them in French. (iOS can also give one app its own language in the app's entry in Settings; the prompts and
  permission texts follow that.) A phrase missing from a language shows in English, one phrase at a time.
- **French is a machine draft and `partial`.** No native reader has been through it, so expect some stiff or wrong
  phrases and please report them.
- **The web app after them follows the app's own language** (the account's or the household's setting on the server),
  not the phone's. A phone in English with the app in French, or the reverse, shows one of each: French screens with an
  English prompt, say. That is a known limit.
- **What a tap does never depends on the words; what you read does.** The code decides by which button was tapped, never
  by its label, and it puts the accepting words on the accepting button. In every language the tests require the
  secure-address question to show the saved address and the full secure name (alone on its line), and the new-address
  question to show both addresses, the server's name and its code on lines of their own, in that order, and, if the name
  changed, the name you saved. Whether the words around those values say the right thing (that "Use it" really means use
  it, that the warning really says the name changed) is checked only for the languages shipped today: each has a row of
  exact, hand-checked words and messages in the tests. A new language is only as right as its row.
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
- **On both phones, a literal `%` is written `%%`.** A lone `%` fails the tests, and on a phone that message falls back to
  English.
- **Android's prompts and notification:** copy the translatable strings of `android/app/src/main/res/values/strings.xml`
  into `values-<language>/strings.xml` (for example `values-de`) and translate them. Keep every `%1$s`, `%2$s` and so on
  (they may move within the sentence), and write an apostrophe as `\'` or the typographic `’`, a double quote as `\"`. The
  JVM unit tests (`NativeWordsResourcesTest`) check that the names and placeholders match English, that every string
  formats and has words in it, and that both questions still show what they must (above). Then add the language's row to
  `pinned` in that test: its exact title and button words for both questions, and the exact text of both questions for
  the test's addresses, checked by someone who reads the language. The tests fail until the row is there.
- **The iPhone's prompts and permission texts:** create `ios/App/App/<language>.lproj/` (for example `de.lproj`) with
  copies of `en.lproj/Localizable.strings` and `en.lproj/InfoPlist.strings`, and translate the values. Keep every `%1$@`,
  `%2$@` and so on, and write a double quote inside a value as `\"`. Then register the language in
  `ios/App/App.xcodeproj/project.pbxproj`, by hand or by adding it in Xcode (Project → Info → Localizations): add it to
  `knownRegions`, and add a file reference for each of the two new files to the `Localizable.strings` and
  `InfoPlist.strings` variant groups (each needs its own unique 24-character hex id). A folder Xcode does not know about is
  left out of the app without any build error, so the iOS rules tests (`ios/Tests/NativeWordsTests.swift`, run by the iOS
  CI build) check the registration, as well as the keys, the placeholders and the two questions, and `plutil -lint`
  checks each file can be read. Leave `Info.plist` in English: it is the fallback. Then add the language's row to `pinned`
  in that test file (a `PinnedLanguage`, like `pinnedFrench()`), as for Android; the tests fail until it is there.

### Checking on a phone

None of this has been tried on a real phone or by a French-speaking reader yet. Before a release that changes it:

- **Android, phone set to French:** the secure-address and new-address questions and their buttons are in French, and a
  tap on each button does what it says; the listening notification, its buttons, and the channel's name in the phone's
  notification settings are in French. Then German first and French second in the phone's list: still French.
- **iPhone, set to French:** the same two questions; the microphone and Local Network permission texts (they show only
  the first time, so on a fresh install).
- **iPhone, the two pages inside the app:** adding `fr.lproj` gives the app a French localization of its own, and the web
  view's `navigator.languages` (which the setup page and "Can't reach your server" read) may now follow the phone's
  language or the per-app language in Settings differently from before. Check both pages on a French iPhone, and with the
  per-app language set to French on an English one. Unchecked so far.

