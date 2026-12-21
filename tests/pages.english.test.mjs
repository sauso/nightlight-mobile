// The English of the two bundled pages is frozen in tests/fixtures/pages-english.json (translations phase 8b, #1282).
// WHY: the pages are about to speak the phone's language, and the risk of that change is the English quietly changing
// for everyone who does not switch language (a word dropped while moving a string into a table). These tests were
// written against the pages BEFORE that change and passed then; they must keep passing after it, unedited.
//
//  - the MARKUP is compared as a whole list, in document order, so a changed, dropped or added visible string fails;
//  - the inline-script strings are checked by hand-written anchors while a page still holds them. Once a page loads
//    words.js its strings live in the table in www/words.js instead, and tests/words.test.mjs pins that table to the
//    same fixture in both directions, so no string can leave this net.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { readPage, markupItems, scriptsOf, scriptSrcs } from './helpers/html.mjs';

const fixture = JSON.parse(readFileSync(fileURLToPath(new URL('./fixtures/pages-english.json', import.meta.url)), 'utf8'));

for (const file of ['index.html', 'error.html']) {
  const html = readPage(file);
  const spec = fixture[file];

  test(`${file}: the visible English of the markup is unchanged`, () => {
    assert.deepEqual(markupItems(html), spec.markup);
  });

  test(`${file}: the strings its script builds are unchanged, wherever they now live`, () => {
    if (scriptSrcs(html).includes('words.js')) return; // moved to the table; words.test.mjs pins it to this fixture
    const script = scriptsOf(html);
    for (const entry of spec.script) {
      for (const anchor of entry.anchors) {
        assert.ok(script.includes(anchor), `${file}: the script no longer contains ${anchor} (for "${entry.english}")`);
      }
    }
  });
}

// A guard on the fixture itself: where it says the anchors are whole quoted literals that make up the English, they do.
// Otherwise the "english" field could drift from the anchors it is supposed to describe and nothing would notice.
test('fixture: a "literal" entry is exactly its anchors concatenated', () => {
  for (const file of ['index.html', 'error.html']) {
    for (const entry of fixture[file].script.filter((e) => e.literal)) {
      const text = entry.anchors.map((a) => {
        assert.match(a, /^(['"]).*\1$/s, `${a} is not a whole quoted literal`);
        return a.slice(1, -1);
      }).join('');
      assert.equal(text, entry.english);
    }
  }
});
