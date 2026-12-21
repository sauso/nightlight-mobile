// Tests for www/words.js and the way the two bundled pages use it (translations phase 8b, #1282).
// Run with `node --test "tests/*.test.mjs"` (no dependencies; CI runs it before the Gradle step).
//
// What these guard, in the order of what would hurt a person most:
//   1. English users see the same words as before (the table equals the frozen fixture, in both directions).
//   2. A key can never print as its own name or as "{name}" (the fallback chain), and a language list can never pick
//      something off Object.prototype.
//   3. A language that is added later is complete and safe (same keys, same placeholders, characters the fonts have).
//   4. The page really uses what the table holds (every key used exists, every key is used, the markup's own English
//      is what the English table says).
//   5. The phone's own English sentences the setup page prints are recognised exactly, and only exactly.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { brotliDecompressSync } from 'node:zlib';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { join, dirname } from 'node:path';
import vm from 'node:vm';
import { readPage, markupItems, scriptsOf, scriptSrcs, tokens, WWW } from './helpers/html.mjs';

const require = createRequire(import.meta.url);
const NLWords = require('../www/words.js');
const { TABLES, NATIVE_MESSAGES, pickLanguage, create } = NLWords;
const { en, fr } = TABLES;

const here = dirname(fileURLToPath(import.meta.url));
const ROOT = join(here, '..');
const fixture = JSON.parse(readFileSync(join(here, 'fixtures', 'pages-english.json'), 'utf8'));
const PAGES = ['index.html', 'error.html'];

const placeholders = (value) => {
  const forms = typeof value === 'string' ? [value] : Object.values(value);
  return [...new Set(forms.flatMap((s) => [...s.matchAll(/\{(\w+)\}/g)].map((m) => m[1])))].sort();
};
const forms = (value) => (typeof value === 'string' ? [value] : Object.values(value));
const withoutKey = (lang, key, fn) => {
  const had = Object.prototype.hasOwnProperty.call(TABLES[lang], key);
  const old = TABLES[lang][key];
  delete TABLES[lang][key];
  try { return fn(); } finally { if (had) TABLES[lang][key] = old; }
};

// ---------------------------------------------------------------------------------------------------- tables

test('every language has exactly the keys of English, and each key the same shape', () => {
  for (const [code, table] of Object.entries(TABLES)) {
    assert.deepEqual(Object.keys(table).sort(), Object.keys(en).sort(), `${code} keys differ from en`);
    for (const key of Object.keys(en)) {
      assert.equal(typeof table[key], typeof en[key], `${code}.${key}: a plural in one language and a string in the other`);
      if (typeof en[key] === 'object') assert.deepEqual(Object.keys(table[key]).includes('other'), true, `${code}.${key} has no "other"`);
    }
  }
});

test('every language uses exactly the placeholders of English for each key (a dropped {name} prints a blank)', () => {
  for (const [code, table] of Object.entries(TABLES)) {
    for (const key of Object.keys(en)) {
      assert.deepEqual(placeholders(table[key]), placeholders(en[key]), `${code}.${key}`);
      for (const form of forms(table[key])) assert.ok(form.trim() !== '', `${code}.${key} is empty`);
    }
  }
});

// ------------------------------------------------------------------------------ the pages use what the table holds

const KEY_USE = /\bdata-i18n="([^"]+)"/g;
const ATTR_USE = /\bdata-i18n-attr="([^"]+)"/g;
// t('key' ...): a string literal as the first argument. `(?<![\w.])` leaves out NLWords.t( (the fallback's own call).
const T_USE = /(?<![\w.])t\(\s*'([^']+)'/g;
const T_ANY = /(?<![\w.])t\(\s*([^\s')])/g;

function keysUsedBy(file) {
  const html = readPage(file);
  const keys = new Set();
  for (const m of html.matchAll(KEY_USE)) keys.add(m[1]);
  for (const m of html.matchAll(ATTR_USE)) for (const pair of m[1].split(';')) keys.add(pair.slice(pair.indexOf(':') + 1).trim());
  const script = scriptsOf(html);
  for (const m of script.matchAll(T_USE)) keys.add(m[1]);
  return keys;
}

test('the pages call t() only with string-literal keys (no computed keys: they could not be checked)', () => {
  for (const file of PAGES) {
    const bad = [...scriptsOf(readPage(file)).matchAll(T_ANY)].map((m) => m[0]);
    assert.deepEqual(bad, [], `${file} computes a key`);
  }
});

test('every key a page uses exists in English, and every English key is used by a page or by the native classifier', () => {
  const used = new Set();
  for (const file of PAGES) for (const key of keysUsedBy(file)) used.add(key);
  for (const key of used) assert.ok(Object.prototype.hasOwnProperty.call(en, key), `a page uses "${key}", which en does not have`);
  const viaNative = new Set(NATIVE_MESSAGES.map((m) => m.key));
  for (const key of Object.keys(en)) assert.ok(used.has(key) || viaNative.has(key), `en.${key} is used nowhere`);
});

test('both pages load words.js before their own script, and call apply()', () => {
  for (const file of PAGES) {
    const html = readPage(file);
    assert.deepEqual(scriptSrcs(html), ['words.js']);
    assert.ok(html.indexOf('<script src="words.js"></script>') < html.indexOf('<script>'), `${file}: words.js must come first`);
    assert.match(scriptsOf(html), /NLWords\.apply\(document\)/);
  }
});

test('words.js is not loaded in a way a CSP or a different base could block: same-folder, no module, no CSP meta', () => {
  for (const file of PAGES) {
    const html = readPage(file);
    assert.doesNotMatch(html, /Content-Security-Policy/i, `${file} gained a CSP: check it allows words.js`);
    assert.doesNotMatch(html, /<script[^>]*type="module"/);
  }
});

test('the English the markup leaves in place is exactly what the English table says for its key', () => {
  for (const file of PAGES) {
    const toks = tokens(readPage(file));
    let checked = 0;
    for (const tok of toks) {
      if (tok.type !== 'tag') continue;
      if (tok.attrs['data-i18n']) {
        const text = toks.find((x) => x.type === 'text' && x.parent === tok);
        assert.equal(en[tok.attrs['data-i18n']], text && text.text, `${file}: ${tok.attrs['data-i18n']}`);
        checked++;
      }
      if (tok.attrs['data-i18n-attr']) {
        for (const pair of tok.attrs['data-i18n-attr'].split(';')) {
          const [attr, key] = [pair.slice(0, pair.indexOf(':')), pair.slice(pair.indexOf(':') + 1)];
          assert.equal(en[key], tok.attrs[attr], `${file}: ${attr} ${key}`);
          checked++;
        }
      }
    }
    assert.ok(checked > 0);
  }
});

test('every visible string in the markup is either translatable (has a key) or on the short list that stays as it is', () => {
  // The brand name and an example address are not words; the rest of the page must all be keyed.
  const STAYS = new Set(['Nightlight', 'nightlight.example.com']);
  for (const file of PAGES) {
    const toks = tokens(readPage(file));
    for (const tok of toks) {
      if (tok.type === 'text' && !STAYS.has(tok.text)) {
        assert.ok(tok.parent && tok.parent.attrs['data-i18n'], `${file}: "${tok.text}" has no data-i18n`);
      }
      if (tok.type === 'tag') {
        for (const a of ['aria-label', 'title', 'alt', 'value', 'placeholder']) {
          if (!tok.attrs[a] || STAYS.has(tok.attrs[a])) continue;
          const mapped = (tok.attrs['data-i18n-attr'] || '').split(';').map((p) => p.split(':')[0]);
          assert.ok(mapped.includes(a), `${file}: ${a}="${tok.attrs[a]}" has no data-i18n-attr`);
        }
      }
    }
  }
});

test("the English each page script falls back on (if words.js did not load) equals the English table", () => {
  for (const file of PAGES) {
    const m = scriptsOf(readPage(file)).match(/const EN = (\{[\s\S]*?\});\n/);
    assert.ok(m, `${file}: no EN fallback table`);
    // Through JSON: an object made in the vm's own realm has another Object.prototype, which deepEqual would report.
    const fallback = JSON.parse(JSON.stringify(vm.runInNewContext('(' + m[1] + ')')));
    for (const [key, text] of Object.entries(fallback)) assert.deepEqual(text, en[key], `${file}: EN['${key}'] drifted`);
    // ...and it covers every key that script builds itself with t().
    const built = new Set([...scriptsOf(readPage(file)).matchAll(T_USE)].map((x) => x[1]));
    for (const key of built) assert.ok(key in fallback, `${file}: t('${key}') has no English fallback`);
  }
});

test('the fallback t() of a page, run without words.js, reproduces the English (incl. the plural and a missing value)', () => {
  const m = scriptsOf(readPage('index.html'));
  const src = m.match(/const EN = [\s\S]*?\n  const t = [\s\S]*?\n  \};\n/)[0];
  const t = vm.runInNewContext(`const window = {};\n${src}\nt`);
  assert.equal(t('found.count', { n: 1 }), 'Found 1 Nightlight');
  assert.equal(t('found.count', { n: 3 }), 'Found 3 Nightlights');
  assert.equal(t('saved.forget', { url: 'http://x' }), 'Forget http://x');
  assert.equal(t('saved.forget', {}), 'Forget ');
  assert.equal(t('nope'), '');
});

// -------------------------------------------------------------------------------------- English is frozen, both ways

const stripLabel = (item) => item.slice(item.indexOf(': ') + 2);

test('the English table reproduces the frozen English of the pages exactly, in both directions', () => {
  // These stay English on purpose: the brand, an example address, a symbol, and the "Details for support" line (codes
  // for whoever helps, which must read the same on both ends), plus the ID label of a found server.
  const STAYS_ENGLISH = new Set(['Nightlight', 'nightlight.example.com', '✕', 'Details for support: {details}', 'ID {fingerprint}…']);
  const frozen = new Set();
  for (const file of PAGES) {
    for (const item of fixture[file].markup) if (stripLabel(item) !== '') frozen.add(stripLabel(item));
    for (const entry of fixture[file].script) frozen.add(entry.english);
  }
  for (const s of STAYS_ENGLISH) assert.ok(frozen.delete(s), `"${s}" is not in the fixture any more`);
  const native = new Set(NATIVE_MESSAGES.map((m) => m.key));
  const table = new Set(Object.entries(en).filter(([k]) => !native.has(k)).flatMap(([, v]) => forms(v)));
  assert.deepEqual([...table].sort(), [...frozen].sort());
});

// ------------------------------------------------------------------------------------------------ pickLanguage

test('pickLanguage: the first entry whose primary subtag has a table, else English', () => {
  assert.equal(pickLanguage(['fr-CA']), 'fr');
  assert.equal(pickLanguage(['fr_FR']), 'fr');
  assert.equal(pickLanguage(['FR']), 'fr');
  assert.equal(pickLanguage(['fr']), 'fr');
  assert.equal(pickLanguage(['de', 'fr']), 'fr');
  assert.equal(pickLanguage(['fr', 'en']), 'fr');
  assert.equal(pickLanguage(['en-GB', 'fr']), 'en');
  assert.equal(pickLanguage(['de']), 'en');
  assert.equal(pickLanguage([]), 'en');
  assert.equal(pickLanguage(undefined), 'en');
  assert.equal(pickLanguage(null), 'en');
  assert.equal(pickLanguage('fr-CA'), 'fr');
  assert.equal(pickLanguage(''), 'en');
});

test('pickLanguage: a hostile tag cannot find something on Object.prototype', () => {
  for (const tag of ['__proto__', 'constructor', 'hasOwnProperty', 'toString', 'valueOf', '__proto__-x']) {
    assert.equal(pickLanguage([tag]), 'en', tag);
  }
  assert.equal(pickLanguage(['__proto__', 'fr']), 'fr');
  assert.equal(pickLanguage([null, 42, {}, ['fr']]), 'en');
});

test('create(): reads navigator.languages, else navigator.language, else English', () => {
  assert.equal(create({ languages: ['fr-CA', 'en'] }).lang, 'fr');
  assert.equal(create({ languages: [], language: 'fr-FR' }).lang, 'fr');
  assert.equal(create({ language: 'fr' }).lang, 'fr');
  assert.equal(create({}).lang, 'en');
  assert.equal(create(undefined).lang, 'en');
});

// ------------------------------------------------------------------------------------------------------------ t()

test('t(): the language, then English, then nothing; never a key name and never a {placeholder}', () => {
  const f = create({ languages: ['fr'] });
  const e = create({ languages: ['en'] });
  assert.equal(f.t('error.retry'), fr['error.retry']);
  assert.equal(e.t('error.retry'), 'Try again');
  // a key the language has not been given yet shows the English, one key at a time
  withoutKey('fr', 'error.retry', () => assert.equal(f.t('error.retry'), 'Try again'));
  // an unknown key is empty, not its own name
  assert.equal(f.t('no.such.key'), '');
  assert.equal(f.t(undefined), '');
  assert.equal(f.t(42), '');
  assert.equal(f.t('__proto__'), '');
  assert.equal(f.t('constructor'), '');
  // a missing parameter is empty, not "{url}"
  assert.equal(e.t('saved.forget'), 'Forget ');
  assert.equal(e.t('saved.forget', {}), 'Forget ');
  assert.equal(e.t('saved.forget', { url: null }), 'Forget ');
  assert.equal(e.t('saved.forget', { url: 'http://a' }), 'Forget http://a');
  assert.equal(f.t('found.connectLabel', { name: 'X' }), 'Se connecter à X à l’adresse ');
  // a value is inserted as text: no second round of substitution, no regex replacement patterns
  assert.equal(e.t('saved.forget', { url: '{url}' }), 'Forget {url}');
  assert.equal(e.t('saved.forget', { url: '$&$1' }), 'Forget $&$1');
  assert.equal(e.t('saved.forget', { url: 0 }), 'Forget 0');
});

test('t(): a plural entry is chosen by the language\'s own rules, falling back to "other"', () => {
  const e = create({ languages: ['en'] });
  const f = create({ languages: ['fr'] });
  assert.equal(e.t('found.count', { n: 1 }), 'Found 1 Nightlight');
  assert.equal(e.t('found.count', { n: 0 }), 'Found 0 Nightlights');
  assert.equal(e.t('found.count', { n: 2 }), 'Found 2 Nightlights');
  // French counts 0 and 1 as "one"
  assert.equal(f.t('found.count', { n: 1 }), '1 Nightlight trouvé');
  assert.equal(f.t('found.count', { n: 0 }), '0 Nightlight trouvé');
  assert.equal(f.t('found.count', { n: 2 }), '2 Nightlight trouvés');
  // no n: "other", and the placeholder is empty, never "{n}"
  assert.equal(e.t('found.count'), 'Found  Nightlights');
  // a plural missing from the language falls back to English, in English's rules
  withoutKey('fr', 'found.count', () => assert.equal(f.t('found.count', { n: 1 }), 'Found 1 Nightlight'));
});

// ---------------------------------------------------------------------------------------------------------- apply()

class FakeEl {
  constructor(attrs, text) { this.attrs = { ...attrs }; this.textContent = text; }
  getAttribute(n) { return n in this.attrs ? this.attrs[n] : null; }
  setAttribute(n, v) { this.attrs[n] = v; }
}
const fakeDoc = (els) => ({
  documentElement: { lang: 'en' },
  querySelectorAll: (sel) => els.filter((e) => e.getAttribute(sel.slice(1, -1)) !== null),
});

test('apply(): fills text and attributes from the language, and sets <html lang>', () => {
  const a = new FakeEl({ 'data-i18n': 'error.retry' }, 'Try again');
  const b = new FakeEl({ 'data-i18n-attr': 'aria-label:find.label; title:find.intro', 'aria-label': 'x' }, 'keep me');
  const c = new FakeEl({}, 'untouched');
  const doc = fakeDoc([a, b, c]);
  create({ languages: ['fr-CA'] }).apply(doc);
  assert.equal(a.textContent, fr['error.retry']);
  assert.equal(b.attrs['aria-label'], fr['find.label']);
  assert.equal(b.attrs.title, fr['find.intro']);
  assert.equal(b.textContent, 'keep me');
  assert.equal(c.textContent, 'untouched');
  assert.equal(doc.documentElement.lang, 'fr');
});

test('apply(): English leaves the English; an unknown key empties nothing important and prints no key', () => {
  const a = new FakeEl({ 'data-i18n': 'error.retry' }, 'Try again');
  const bad = new FakeEl({ 'data-i18n': 'no.such' }, 'x');
  const doc = fakeDoc([a, bad]);
  create({ languages: ['de'] }).apply(doc);
  assert.equal(a.textContent, 'Try again');
  assert.equal(bad.textContent, '');
  assert.equal(doc.documentElement.lang, 'en');
  assert.doesNotThrow(() => create({}).apply(null));
});

test('apply(): on the real pages, English changes nothing and French changes every keyed element', () => {
  for (const file of PAGES) {
    const toks = tokens(readPage(file));
    const els = toks.filter((x) => x.type === 'tag' && x.attrs['data-i18n']).map((tok) => {
      const text = toks.find((x) => x.type === 'text' && x.parent === tok);
      return new FakeEl(tok.attrs, text.text);
    });
    const original = els.map((e) => e.textContent);
    create({ languages: ['en'] }).apply(fakeDoc(els));
    assert.deepEqual(els.map((e) => e.textContent), original, `${file}: English changed the page`);
    create({ languages: ['fr'] }).apply(fakeDoc(els));
    els.forEach((e) => assert.ok(e.textContent !== '' && !/[{}]/.test(e.textContent), `${file}: ${e.attrs['data-i18n']}`));
    assert.deepEqual(els.map((e) => e.textContent), els.map((e) => fr[e.attrs['data-i18n']]));
  }
});

// ----------------------------------------------------------------------------------------- the browser path (no module)

test('words.js in a browser-like context (no `module`, a fake navigator) defines window.NLWords', () => {
  const src = readFileSync(join(WWW, 'words.js'), 'utf8');
  const win = { navigator: { languages: ['fr-CA', 'en'] } };
  win.window = win;
  vm.runInNewContext(src, win);
  assert.equal(typeof win.module, 'undefined');
  assert.equal(win.NLWords.lang, 'fr');
  assert.equal(win.NLWords.t('error.retry'), fr['error.retry']);
  // and with no navigator at all (a context that has none) it is English, not a crash
  const bare = {};
  bare.window = bare;
  vm.runInNewContext(src, bare);
  assert.equal(bare.NLWords.lang, 'en');
});

// ------------------------------------------------------------------------------------- the phone's own English sentences

test('nativeText(): each known sentence the setup page can print is shown in the language, by its own key', () => {
  const f = create({ languages: ['fr'] });
  const e = create({ languages: ['en'] });
  assert.equal(NATIVE_MESSAGES.length, 8);
  for (const { en: sentence, key } of NATIVE_MESSAGES) {
    assert.equal(f.nativeText(sentence), fr[key], sentence);
    assert.notEqual(fr[key], sentence, `${key}: the French is still English`);
    // in English the page's phrase IS the phone's sentence, word for word
    assert.equal(e.nativeText(sentence), sentence);
    assert.equal(en[key], sentence);
  }
  assert.equal(f.nativeText('  Enter your server address \n'), fr['err.enterAddress'], 'surrounding whitespace is ignored');
});

test('nativeText(): anything not an exact known sentence is returned untouched, never swallowed', () => {
  const f = create({ languages: ['fr'] });
  const near = [
    "Couldn't reach a Nightlight server at that address (timeout)",
    "Couldn't reach a Nightlight server at that address.",
    "couldn't reach a nightlight server at that address",
    "Couldn't reach a Nightlight server",
    'Error: Couldn\'t reach a Nightlight server at that address',
    "Couldn't reach that Tailscale address",
    'That address is a different server',
    'Enter your server address, please',
    'Not available on this page',
    'Native bridge unavailable',
    '<b>Enter your server address</b>',
    '',
  ];
  for (const message of near) assert.equal(f.nativeText(message), message, message);
  // a non-string is passed back as it is (the page only calls this with err.message, which may be anything)
  assert.equal(f.nativeText(undefined), undefined);
  assert.equal(f.nativeText(null), null);
  const o = {};
  assert.equal(f.nativeText(o), o);
});

test('every sentence in the classifier is still in the native source, word for word (a native rewording must reach here)', () => {
  const sources = [
    'android/app/src/main/java/com/sauso/nightlight/ServerConfigPlugin.kt',
    'ios/App/App/ServerConfigPlugin.swift',
    'ios/App/App/ServerDiscovery.swift',
  ].map((p) => readFileSync(join(ROOT, p), 'utf8'));
  for (const { en: sentence } of NATIVE_MESSAGES) {
    assert.ok(sources.some((s) => s.includes(`"${sentence}"`)), `"${sentence}" is no longer in the native code: update NATIVE_MESSAGES`);
  }
});

// ------------------------------------------------------------------------------------------------------- the fonts

// Which characters the bundled fonts have, read from the fonts themselves (their `cmap`), so a language added later that
// uses a letter the Latin subset lacks fails here instead of showing an empty box. A WOFF2 file is a table directory
// plus ONE brotli stream holding the tables back to back; the `cmap` table is never transformed, so it is read as it
// is. (https://www.w3.org/TR/WOFF2/ : header 48 bytes; UIntBase128 lengths; glyf/loca/hmtx are the transformed ones.)
function cmapCodePoints(file) {
  const buf = readFileSync(join(WWW, 'fonts', file));
  assert.equal(buf.toString('latin1', 0, 4), 'wOF2');
  const numTables = buf.readUInt16BE(12);
  const compressed = buf.readUInt32BE(20);
  let pos = 48;
  const base128 = () => {
    let v = 0;
    for (let i = 0; i < 5; i++) { const b = buf[pos++]; v = v * 128 + (b & 0x7f); if (!(b & 0x80)) return v; }
    throw new Error('bad UIntBase128');
  };
  const dir = [];
  for (let i = 0; i < numTables; i++) {
    const flags = buf[pos++];
    const index = flags & 0x3f;
    if (index === 63) pos += 4; // an arbitrary tag
    const version = flags >> 6;
    const origLength = base128();
    // glyf (10) and loca (11): transformed unless version 3; hmtx (3): transformed only for version 1; all others: never.
    const transformed = index === 10 || index === 11 ? version !== 3 : index === 3 ? version === 1 : false;
    const length = transformed ? base128() : origLength;
    dir.push({ index, length });
  }
  const data = brotliDecompressSync(buf.subarray(pos, pos + compressed));
  let at = 0;
  let cmap = null;
  for (const d of dir) { if (d.index === 0) cmap = data.subarray(at, at + d.length); at += d.length; }
  assert.ok(cmap, `${file} has no cmap`);
  const chars = new Set();
  for (let i = 0; i < cmap.readUInt16BE(2); i++) {
    const offset = cmap.readUInt32BE(4 + i * 8 + 4);
    const format = cmap.readUInt16BE(offset);
    if (format === 4) {
      const segs = cmap.readUInt16BE(offset + 6) / 2;
      const end = offset + 14, start = end + segs * 2 + 2, delta = start + segs * 2, range = delta + segs * 2;
      for (let s = 0; s < segs; s++) {
        const e = cmap.readUInt16BE(end + s * 2), b = cmap.readUInt16BE(start + s * 2);
        const d = cmap.readUInt16BE(delta + s * 2), r = cmap.readUInt16BE(range + s * 2);
        for (let c = b; c <= e && c < 0xffff; c++) {
          let glyph = 0;
          if (r === 0) glyph = (c + d) & 0xffff;
          else { glyph = cmap.readUInt16BE(range + s * 2 + r + (c - b) * 2); if (glyph) glyph = (glyph + d) & 0xffff; }
          if (glyph) chars.add(c);
        }
      }
    } else if (format === 12) {
      const groups = cmap.readUInt32BE(offset + 12);
      for (let g = 0; g < groups; g++) {
        const b = cmap.readUInt32BE(offset + 16 + g * 12), e = cmap.readUInt32BE(offset + 20 + g * 12), gl = cmap.readUInt32BE(offset + 24 + g * 12);
        for (let c = b; c <= e; c++) if (gl + (c - b) > 0) chars.add(c);
      }
    }
  }
  return chars;
}

test('the font reader itself works: the Latin subset has A, é, ’ and … and not a Greek letter', () => {
  const inter = cmapCodePoints('inter-latin-400-normal.woff2');
  for (const ch of ['A', 'é', 'ç', '’', '…', '—', '«']) assert.ok(inter.has(ch.codePointAt(0)), ch);
  assert.ok(!inter.has('λ'.codePointAt(0)));
});

test('every character of every language is in the fonts the pages use (Inter 400 and 600; Nunito 800 for the heading)', () => {
  const inter400 = cmapCodePoints('inter-latin-400-normal.woff2');
  const inter600 = cmapCodePoints('inter-latin-600-normal.woff2');
  const nunito = cmapCodePoints('nunito-latin-800-normal.woff2');
  for (const [code, table] of Object.entries(TABLES)) {
    for (const [key, value] of Object.entries(table)) {
      for (const text of forms(value)) {
        for (const ch of text) {
          assert.ok(inter400.has(ch.codePointAt(0)), `${code}.${key}: "${ch}" (U+${ch.codePointAt(0).toString(16)}) is not in Inter 400`);
          assert.ok(inter600.has(ch.codePointAt(0)), `${code}.${key}: "${ch}" is not in Inter 600`);
          // the one heading set in Nunito is the error page's h1
          if (key === 'error.title') assert.ok(nunito.has(ch.codePointAt(0)), `${code}.${key}: "${ch}" is not in Nunito 800`);
        }
      }
    }
  }
});

// -------------------------------------------------------------------------------------------- package.json and CI

test('npm test runs these tests (it was the "no test specified" placeholder)', () => {
  const pkg = JSON.parse(readFileSync(join(ROOT, 'package.json'), 'utf8'));
  assert.match(pkg.scripts.test, /node --test/);
});
