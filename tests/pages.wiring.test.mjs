// The WIRING of the two bundled pages to words.js, tested by running each page's real inline script (translations phase
// 8b, #1282). words.test.mjs proves the table and the helpers; these prove the pages actually call them, which no
// token scan can: a page whose local t() ignored NLWords, whose native-message display skipped nativeText(), or whose
// apply() call was disabled would pass every other test and still show a French phone English.
//
// How: the page's markup is turned into a small hand-written fake DOM (an element per tag, with its attributes and the
// English text left in the markup), words.js is run in a vm context under a chosen navigator, then the page's inline
// script runs in the same context against a stubbed Capacitor bridge. Only what these two scripts touch is faked; it is
// not a browser, so what it cannot say (layout, focus, a real WebView) is NOT covered here.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import vm from 'node:vm';
import { readPage, scriptsOf, tokens, WWW } from './helpers/html.mjs';

const wordsSource = readFileSync(join(WWW, 'words.js'), 'utf8');
const fr = (key) => { const w = { navigator: { languages: ['fr'] } }; w.window = w; vm.runInNewContext(wordsSource, w); return w.NLWords.t(key); };

class El {
  constructor(tag, attrs, text) {
    this.tag = tag; this.attrs = { ...attrs }; this.textContent = text || ''; this.style = {};
    this.children = []; this.handlers = {}; this.disabled = false; this.value = ''; this.hidden = 'hidden' in this.attrs;
    this.lang = this.attrs.lang; this.classList = { add() {} };
  }
  getAttribute(n) { return n in this.attrs ? this.attrs[n] : null; }
  setAttribute(n, v) { this.attrs[n] = v; }
  addEventListener(type, fn) { (this.handlers[type] ||= []).push(fn); }
  click() { return Promise.all((this.handlers.click || []).map((fn) => fn({}))); }
  append(...kids) { this.children.push(...kids); }
  remove() {}
  focus() {}
  scrollIntoView() {}
  querySelector() { return null; }
}

// `words`: run words.js first (under `languages`), or not at all (a page whose words.js failed to load).
function loadPage(file, { languages = ['en'], words = true, plugin } = {}) {
  const html = readPage(file);
  const toks = tokens(html);
  const els = toks.filter((t) => t.type === 'tag').map((tok) => {
    const text = toks.find((x) => x.type === 'text' && x.parent === tok);
    return new El(tok.name, tok.attrs, text && text.text);
  });
  const byId = Object.fromEntries(els.filter((e) => e.attrs.id).map((e) => [e.attrs.id, e]));
  const document = {
    documentElement: els.find((e) => e.tag === 'html'), body: new El('body', {}), activeElement: null, hidden: false,
    getElementById: (id) => byId[id],
    createElement: (tag) => new El(tag, {}),
    addEventListener() {},
    querySelectorAll: (sel) => els.filter((e) => e.getAttribute(sel.slice(1, -1)) !== null),
  };
  const ctx = { document, navigator: { languages }, setTimeout: () => 0, clearTimeout() {}, addEventListener() {}, console };
  ctx.window = ctx;
  if (plugin) ctx.Capacitor = { Plugins: { ServerConfig: plugin } };
  vm.createContext(ctx);
  if (words) vm.runInContext(wordsSource, ctx);
  vm.runInContext(scriptsOf(html), ctx, { filename: file });
  return { ctx, document, el: (id) => byId[id], byTag: (tag, key) => els.find((e) => e.tag === tag && e.attrs['data-i18n'] === key) };
}
const flush = () => new Promise((resolve) => setImmediate(resolve));

// ------------------------------------------------------------------------------------------------------ error.html

test('error.html: under a French phone its words and <html lang> are French (apply() is called)', () => {
  const page = loadPage('error.html', { languages: ['fr-CA'] });
  assert.equal(page.document.documentElement.lang, 'fr');
  assert.equal(page.byTag('h1', 'error.title').textContent, fr('error.title'));
  assert.equal(page.el('retry').textContent, fr('error.retry'));
  assert.equal(page.el('change').textContent, fr('error.change'));
});

test('error.html: under an English phone nothing changes', () => {
  const page = loadPage('error.html', { languages: ['en-GB'] });
  assert.equal(page.document.documentElement.lang, 'en');
  assert.equal(page.el('retry').textContent, 'Try again');
  assert.equal(page.byTag('h1', 'error.title').textContent, "Can't reach your server");
});

test('error.html: the string its script builds ("Reconnecting…") is in the phone language, and English without words.js', async () => {
  for (const [opts, expected] of [[{ languages: ['fr'] }, fr('error.reconnecting')], [{ words: false }, 'Reconnecting…']]) {
    const page = loadPage('error.html', { ...opts, plugin: { restart: async () => {}, clear: async () => {} } });
    await page.el('retry').click();
    assert.equal(page.el('retry').textContent, expected);
  }
});

// ------------------------------------------------------------------------------------------------------- index.html

const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b; }); return { promise, resolve, reject }; };
const setupPlugin = (save) => ({ save, list: async () => ({ servers: [] }), restart: async () => {}, forget: async () => {}, clear: async () => {} });

test('index.html: under a French phone the markup, and the strings the script builds, are French', async () => {
  const d = deferred();
  const page = loadPage('index.html', { languages: ['fr'], plugin: setupPlugin(() => d.promise) });
  assert.equal(page.document.documentElement.lang, 'fr');
  assert.equal(page.byTag('p', 'setup.tagline').textContent, fr('setup.tagline'));
  page.el('server').value = 'x';
  page.el('connect').click();
  await flush();
  assert.equal(page.el('connect').textContent, fr('setup.connecting'));
  d.reject(new Error('whatever'));
  await flush();
  assert.equal(page.el('connect').textContent, fr('setup.connect'));
});

test('index.html: a KNOWN native refusal is shown in the phone language; an unknown one exactly as it came', async () => {
  const known = "Couldn't reach a Nightlight server at that address";
  for (const [message, expected] of [[known, fr('err.unreachable')], ['Something nobody has seen before <b>x</b>', 'Something nobody has seen before <b>x</b>']]) {
    const page = loadPage('index.html', { languages: ['fr'], plugin: setupPlugin(async () => { throw new Error(message); }) });
    page.el('server').value = 'x';
    await page.el('connect').click();
    assert.equal(page.el('error').textContent, expected);
    assert.equal(page.el('error').style.display, 'block');
  }
  // and an English phone shows the sentence itself
  const en = loadPage('index.html', { plugin: setupPlugin(async () => { throw new Error(known); }) });
  await en.el('connect').click();
  assert.equal(en.el('error').textContent, known);
});

test('index.html without words.js: the script still runs and falls back on its own English (no ReferenceError)', async () => {
  const d = deferred();
  const page = loadPage('index.html', { words: false, plugin: setupPlugin(() => d.promise) });
  assert.equal(page.document.documentElement.lang, 'en');
  page.el('connect').click();
  await flush();
  assert.equal(page.el('connect').textContent, 'Connecting…');
  d.reject({}); // no message: the page's own generic sentence
  await flush();
  assert.equal(page.el('error').textContent, 'Could not connect to that address.');
  assert.equal(page.el('connect').textContent, 'Connect');
  // and with no bridge at all
  const bare = loadPage('index.html', { words: false });
  await bare.el('connect').click();
  assert.equal(bare.el('error').textContent, 'Native bridge unavailable - try reinstalling the app.');
});

test('error.html without words.js: the script runs and the markup keeps its English', () => {
  const page = loadPage('error.html', { words: false });
  assert.equal(page.el('retry').textContent, 'Try again');
});
