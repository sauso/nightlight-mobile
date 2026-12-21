// The words of the two pages that ship inside the app (www/index.html, the setup page; www/error.html, "Can't reach
// your server"). Translations phase 8b (#1282).
//
// WHY the PHONE's language and not the app's: these pages show before any server is known (nothing to ask a language
// of) and when it cannot be reached, so the only language that exists is the one the phone reports in
// navigator.languages. The Nightlight web app that loads after them follows the APP's language instead (the account's
// language setting), so a phone in English with the app in French shows one of each. That is a known limit, said in
// docs/platforms.md.
//
// WHY a plain classic script: Capacitor serves www/ as it is (no build step, no bundler), and both pages must work
// before anything else has loaded. It is one file, no modules, defines window.NLWords, and exports itself for the Node
// tests (tests/words.test.mjs) when `module` exists.
//
// HOW to add a language: copy the `en` table below, translate the values (keep every {placeholder}, and the
// {one, other} shape of a plural), add it to TABLES under its two-letter code. A key left out of a language falls
// back to English, one key at a time, so a partial language is safe. tests/words.test.mjs checks that every
// language has the same keys and the same placeholders as English. Characters must be ones the bundled fonts have
// (www/fonts, a Latin subset); the test reads the fonts' own character map.
//
// English is the default and the fallback, and it is the text that is also left in the HTML: a page whose words.js
// failed to load still reads right (and the scripts' own English fallback, in each page, covers the strings they
// build).
(function (global) {
  'use strict';

  // ---- The tables. Flat keys; values are strings, or { one, other } where a number appears. ----
  //
  // English first, and frozen: tests/fixtures/pages-english.json is the English the pages had before they were
  // translatable, and tests/words.test.mjs holds this table to it in both directions.
  const en = {
    // Setup page
    'setup.tagline': 'Connect to your server to watch over the nursery.',
    'setup.addressLabel': 'Server address',
    'setup.addressHint': 'The same address you use in your browser — a domain or IP address, e.g. 192.168.1.50:4000.',
    'setup.connect': 'Connect',
    'setup.connecting': 'Connecting…',
    'setup.connected': 'Connected',
    'saved.title': 'Saved servers',
    'saved.forget': 'Forget {url}',
    // "Look for my Nightlight"
    'find.label': 'Find your Nightlight',
    'find.intro': 'Make sure your phone is on your home Wi-Fi.',
    'find.look': 'Look for my Nightlight',
    'find.again': 'Search again',
    'find.or': 'or enter an address',
    'find.looking': 'Looking on your Wi-Fi…',
    'find.stillLooking': 'Still looking…',
    'find.stopped': 'Stopped looking.',
    'find.stoppedWithCount': '{count}. Stopped looking.',
    'find.startFailed': "Couldn't start looking on this phone. Type your server's address below.",
    'find.notOnWifi': "Your phone isn't on Wi-Fi. Join your home Wi-Fi, then search again.",
    'find.noneFound': "We couldn't find a Nightlight. You can search again or enter the address below.",
    'find.helpTitle': 'No Nightlight found yet.',
    'find.help.wifi': 'Is your phone on the same Wi-Fi as your Nightlight server?',
    'find.help.running': 'Is the server switched on and running?',
    'find.help.guest': 'Guest Wi-Fi often keeps devices apart. Try your main Wi-Fi.',
    'find.help.docker': "Is your server running in Docker on the default bridge network? Then it can't be found this way; type its address below.",
    'find.help.vpn': 'If your phone uses a VPN, turn it off while searching, or allow access to your local network.',
    'find.help.always': 'You can always enter the address below.',
    // The found-server cards
    'found.count': { one: 'Found {n} Nightlight', other: 'Found {n} Nightlights' },
    'found.saved': 'Already saved',
    'found.connectLabel': 'Connect to {name} at {address}',
    'found.note': 'Connects over your home network without encryption, at a different address from any https one you use, so you will be asked to sign in again.',
    'found.noteNamed': 'Connects over your home network without encryption, not through that web address, so you will be asked to sign in again.',
    // The page's own error texts
    'err.bridge': 'Native bridge unavailable - try reinstalling the app.',
    'err.generic': 'Could not connect to that address.',
    // The phone's own messages, as the page words them (see NATIVE_MESSAGES: in English these ARE the native text, word
    // for word, so an English phone shows exactly what it always did).
    'err.enterAddress': 'Enter your server address',
    'err.scheme': 'The address must start with https:// or http://',
    'err.notFoundServer': 'That address is not the server we found. Search again.',
    'err.taken': 'That address now belongs to a different server. Look for your Nightlight, or type its new address.',
    'err.unreachable': "Couldn't reach a Nightlight server at that address",
    'err.unreachableSecure': "Couldn't reach a Nightlight server at that address, or through its secure address",
    'err.searchStopped': 'The search stopped. Try again.',
    'err.localNetwork': 'Turn on Local Network for Nightlight in Settings > Privacy & Security > Local Network, then search again.',
    // "Can't reach your server" page
    'error.title': "Can't reach your server",
    'error.body': "Nightlight couldn't connect to your server. It may be offline, or this device may not have a connection to it right now.",
    'error.retry': 'Try again',
    'error.change': 'Use a different server',
    'error.fallback': 'If this keeps happening, fully close and reopen the app.',
    'error.reconnecting': 'Reconnecting…',
  };

  // French: a MACHINE DRAFT (no native reader has been through it), so French is `partial`, like the web app's. The
  // register is the web app's own (frontend/src/locales/fr.json): "vous", "serveur", "adresse", "Réessayer". The app's
  // name stays "Nightlight".
  const fr = {
    'setup.tagline': 'Connectez-vous à votre serveur pour veiller sur la chambre de bébé.',
    'setup.addressLabel': 'Adresse du serveur',
    'setup.addressHint': 'La même adresse que dans votre navigateur — un nom de domaine ou une adresse IP, par ex. 192.168.1.50:4000.',
    'setup.connect': 'Se connecter',
    'setup.connecting': 'Connexion…',
    'setup.connected': 'Connecté',
    'saved.title': 'Serveurs enregistrés',
    'saved.forget': 'Oublier {url}',
    'find.label': 'Trouver votre Nightlight',
    'find.intro': 'Assurez-vous que votre téléphone est connecté au Wi-Fi de votre domicile.',
    'find.look': 'Chercher mon Nightlight',
    'find.again': 'Chercher à nouveau',
    'find.or': 'ou saisissez une adresse',
    'find.looking': 'Recherche sur votre Wi-Fi…',
    'find.stillLooking': 'Recherche en cours…',
    'find.stopped': 'Recherche arrêtée.',
    'find.stoppedWithCount': '{count}. Recherche arrêtée.',
    'find.startFailed': 'Impossible de lancer la recherche sur ce téléphone. Saisissez l’adresse de votre serveur ci-dessous.',
    'find.notOnWifi': 'Votre téléphone n’est pas connecté au Wi-Fi. Rejoignez le Wi-Fi de votre domicile, puis relancez la recherche.',
    'find.noneFound': 'Nous n’avons trouvé aucun Nightlight. Vous pouvez relancer la recherche ou saisir l’adresse ci-dessous.',
    'find.helpTitle': 'Aucun Nightlight trouvé pour l’instant.',
    'find.help.wifi': 'Votre téléphone est-il sur le même Wi-Fi que votre serveur Nightlight ?',
    'find.help.running': 'Le serveur est-il allumé et en marche ?',
    'find.help.guest': 'Le Wi-Fi invité isole souvent les appareils entre eux. Essayez votre Wi-Fi principal.',
    'find.help.docker': 'Votre serveur tourne-t-il dans Docker sur le réseau pont par défaut ? Il ne peut alors pas être trouvé ainsi ; saisissez son adresse ci-dessous.',
    'find.help.vpn': 'Si votre téléphone utilise un VPN, désactivez-le pendant la recherche, ou autorisez l’accès à votre réseau local.',
    'find.help.always': 'Vous pouvez toujours saisir l’adresse ci-dessous.',
    'found.count': { one: '{n} Nightlight trouvé', other: '{n} Nightlight trouvés' },
    'found.saved': 'Déjà enregistré',
    'found.connectLabel': 'Se connecter à {name} à l’adresse {address}',
    'found.note': 'Se connecte via votre réseau domestique, sans chiffrement, à une adresse différente de toute adresse https que vous utilisez ; vous devrez donc vous reconnecter.',
    'found.noteNamed': 'Se connecte via votre réseau domestique, sans chiffrement, et non par cette adresse web ; vous devrez donc vous reconnecter.',
    'err.bridge': 'Liaison native indisponible - essayez de réinstaller l’application.',
    'err.generic': 'Impossible de se connecter à cette adresse.',
    'err.enterAddress': 'Saisissez l’adresse de votre serveur',
    'err.scheme': 'L’adresse doit commencer par https:// ou http://',
    'err.notFoundServer': 'Cette adresse n’est pas celle du serveur trouvé. Relancez la recherche.',
    'err.taken': 'Cette adresse appartient désormais à un autre serveur. Cherchez votre Nightlight, ou saisissez sa nouvelle adresse.',
    'err.unreachable': 'Impossible de joindre un serveur Nightlight à cette adresse',
    'err.unreachableSecure': 'Impossible de joindre un serveur Nightlight à cette adresse, ni par son adresse sécurisée',
    'err.searchStopped': 'La recherche s’est arrêtée. Réessayez.',
    'err.localNetwork': 'Activez « Réseau local » pour Nightlight dans Réglages > Confidentialité et sécurité > Réseau local, puis relancez la recherche.',
    'error.title': 'Impossible de joindre votre serveur',
    'error.body': 'Nightlight n’a pas pu se connecter à votre serveur. Il est peut-être hors ligne, ou cet appareil n’a pas de connexion avec lui pour le moment.',
    'error.retry': 'Réessayer',
    'error.change': 'Utiliser un autre serveur',
    'error.fallback': 'Si le problème persiste, fermez complètement l’application puis rouvrez-la.',
    'error.reconnecting': 'Reconnexion…',
  };

  const TABLES = { en, fr };

  // ---- The phone's own messages that the setup page shows, and the page's phrase for each. ----
  //
  // The native plugins (ServerConfigPlugin.kt/.swift, ServerDiscovery.swift) reject with fixed ENGLISH sentences, and
  // the web app's classifyAddRefusal reads some of them by their words ("Couldn't reach", "different server"), so they
  // are a machine contract and are NOT translated natively. This page, though, prints them to the person as they
  // come. So it recognises each known sentence and shows its own phrase instead; a message it does not recognise is
  // shown exactly as it came (text, never markup), as before.
  //
  // EXACT matches on the whole sentence (trimmed), not patterns on a few words: a looser rule would also swallow a
  // sentence that merely resembles one ("Couldn't reach a Nightlight server at that address (timeout)" stays as the
  // phone worded it, in English, rather than being shown as the wrong, shorter phrase). The cost is that a native
  // wording change shows English until this list follows; tests/words.test.mjs reads the native sources and fails
  // when a sentence here is no longer in them.
  const NATIVE_MESSAGES = [
    { en: 'Enter your server address', key: 'err.enterAddress' },
    { en: 'The address must start with https:// or http://', key: 'err.scheme' },
    { en: 'That address is not the server we found. Search again.', key: 'err.notFoundServer' },
    { en: 'That address now belongs to a different server. Look for your Nightlight, or type its new address.', key: 'err.taken' },
    { en: "Couldn't reach a Nightlight server at that address", key: 'err.unreachable' },
    { en: "Couldn't reach a Nightlight server at that address, or through its secure address", key: 'err.unreachableSecure' },
    // iOS only: the discoveryFailed event carries the message (Android sends none, and the page then uses find.startFailed).
    { en: 'The search stopped. Try again.', key: 'err.searchStopped' },
    { en: 'Turn on Local Network for Nightlight in Settings > Privacy & Security > Local Network, then search again.', key: 'err.localNetwork' },
  ];

  const has = (obj, key) => Object.prototype.hasOwnProperty.call(obj, key);

  // The first entry of the phone's language list whose PRIMARY subtag (fr in fr-CA, fr_FR, FR) has a table; else English.
  // Primary subtag only: the phone's list is already in the person's order of preference, and a regional tag we have no
  // table for (fr-CA) should get the language we do have (fr), not skip to the next entry. `has`, not `in`: a tag like
  // "__proto__" or "constructor" must not find something on Object.prototype.
  function pickLanguage(list) {
    const entries = typeof list === 'string' ? [list] : Array.isArray(list) ? list : [];
    for (const entry of entries) {
      if (typeof entry !== 'string') continue;
      const primary = entry.split(/[-_]/)[0].toLowerCase();
      if (has(TABLES, primary)) return primary;
    }
    return 'en';
  }

  // One set of functions bound to a language. The page uses the one made at load from navigator; the tests make others.
  function create(nav) {
    const list = nav && Array.isArray(nav.languages) && nav.languages.length ? nav.languages : nav && nav.language ? [nav.language] : [];
    const lang = pickLanguage(list);

    // The entry for `key` in the chosen language, else in English, else nothing. Per key, so a partial language shows
    // English only where it has no words yet.
    function entryFor(key) {
      for (const code of lang === 'en' ? ['en'] : [lang, 'en']) {
        const table = TABLES[code];
        if (has(table, key) && (typeof table[key] === 'string' || (table[key] && typeof table[key] === 'object'))) {
          return { entry: table[key], code };
        }
      }
      return null;
    }

    // The text for `key`, with {name} placeholders filled from `params`. An unknown key gives '' (never the key's own
    // name on screen), and a placeholder with no value gives '' (never "{name}" on screen). A plural entry
    // ({ one, other }) is chosen by params.n with the plural rules of the language the text is in.
    function t(key, params) {
      const found = typeof key === 'string' ? entryFor(key) : null;
      if (!found) return '';
      let text = found.entry;
      if (typeof text === 'object') {
        let category = 'other';
        try { category = new Intl.PluralRules(found.code).select(Number(params && params.n)); } catch { /* no Intl: other */ }
        text = typeof text[category] === 'string' ? text[category] : typeof text.other === 'string' ? text.other : '';
      }
      // One pass with a function replacer: a value that itself contains "{x}" or "$&" is inserted as it is.
      return text.replace(/\{(\w+)\}/g, (_, name) => (params && params[name] != null ? String(params[name]) : ''));
    }

    // Fills the page: every [data-i18n] element's text, every attribute named in [data-i18n-attr="aria-label:key;title:key"],
    // and <html lang>. `root` is the document (or any element); only querySelectorAll/getAttribute/setAttribute/textContent
    // and root.documentElement are used, which is what the Node test's small fake provides.
    function apply(root) {
      if (!root) return;
      const doc = root.documentElement ? root : root.ownerDocument;
      if (doc && doc.documentElement) doc.documentElement.lang = lang;
      for (const el of root.querySelectorAll('[data-i18n]')) {
        el.textContent = t(el.getAttribute('data-i18n'));
      }
      for (const el of root.querySelectorAll('[data-i18n-attr]')) {
        for (const pair of String(el.getAttribute('data-i18n-attr')).split(';')) {
          const at = pair.indexOf(':');
          if (at > 0) el.setAttribute(pair.slice(0, at).trim(), t(pair.slice(at + 1).trim()));
        }
      }
    }

    // A message from the phone's own code, shown in this language when it is a known one (see NATIVE_MESSAGES), else
    // returned untouched.
    function nativeText(message) {
      if (typeof message !== 'string') return message;
      const trimmed = message.trim();
      const known = NATIVE_MESSAGES.find((m) => m.en === trimmed);
      return known ? t(known.key) : message;
    }

    return { lang, t, apply, nativeText };
  }

  const nav = typeof navigator !== 'undefined' ? navigator : undefined;
  const words = Object.assign(create(nav), { TABLES, NATIVE_MESSAGES, pickLanguage, create });
  global.NLWords = words;
  if (typeof module !== 'undefined' && module.exports) module.exports = words;
})(typeof window !== 'undefined' ? window : globalThis);
