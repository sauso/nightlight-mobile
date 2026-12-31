// A small, explicit scan of the two bundled pages (www/index.html, www/error.html) for the tests. The repo has no test
// dependencies and no JSDOM on purpose: the pages are hand-written, so a scan of tags, attributes and text nodes is
// enough, and a reader can see exactly what it does. It is NOT a general HTML parser (no entities, no unclosed
// non-void tags, no `>` inside an attribute value); the pages use none of those, and the tests below would fail
// loudly (a changed item list) rather than silently if a page started to.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

export const WWW = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'www');

export const readPage = (name) => readFileSync(join(WWW, name), 'utf8').replace(/\r\n/g, '\n');

const VOID = new Set(['meta', 'link', 'img', 'input', 'br', 'hr']);

// The page with its comments, <style> and <script> blocks cut out (the scripts are read separately, see scriptsOf).
const stripped = (html) => html
  .replace(/<!doctype[^>]*>/gi, '')
  .replace(/<!--[\s\S]*?-->/g, '')
  .replace(/<style[\s\S]*?<\/style>/g, '')
  .replace(/<script[\s\S]*?<\/script>/g, '');

// Every inline <script> (no src) of the page, joined: what the page's own code says.
export function scriptsOf(html) {
  const out = [];
  const re = /<script(\s[^>]*)?>([\s\S]*?)<\/script>/g;
  let m;
  while ((m = re.exec(html))) if (!/\ssrc\s*=/.test(m[1] || '')) out.push(m[2]);
  return out.join('\n');
}

// Every external script src of the page, in order.
export function scriptSrcs(html) {
  return [...html.matchAll(/<script\s[^>]*\bsrc\s*=\s*"([^"]*)"/g)].map((m) => m[1]);
}

// Tokens in document order: { type: 'tag', name, attrs } for each opening tag, { type: 'text', text, parent } for each
// non-blank text node (whitespace collapsed to single spaces, trimmed), `parent` being the enclosing tag's token.
export function tokens(html) {
  const body = stripped(html);
  const out = [];
  const stack = [];
  const re = /<\/([a-zA-Z][a-zA-Z0-9]*)\s*>|<([a-zA-Z][a-zA-Z0-9]*)((?:\s+[^\s>=/]+(?:\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>"']+))?)*)\s*\/?>|([^<]+)/g;
  let m;
  while ((m = re.exec(body))) {
    if (m[1]) {
      const at = stack.map((t) => t.name).lastIndexOf(m[1].toLowerCase());
      if (at >= 0) stack.length = at;
    } else if (m[2]) {
      const attrs = {};
      for (const a of m[3].matchAll(/([^\s>=/]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>"']+)))?/g)) {
        attrs[a[1]] = a[2] ?? a[3] ?? a[4] ?? '';
      }
      const tok = { type: 'tag', name: m[2].toLowerCase(), attrs };
      out.push(tok);
      if (!VOID.has(tok.name)) stack.push(tok);
    } else {
      const text = m[4].replace(/\s+/g, ' ').trim();
      if (text) out.push({ type: 'text', text, parent: stack[stack.length - 1] || null });
    }
  }
  return out;
}

const label = (tok) => tok.name + (tok.attrs.id ? '#' + tok.attrs.id : tok.attrs.class ? '.' + tok.attrs.class.split(/\s+/)[0] : '');

export const TEXT_ATTRS = ['aria-label', 'title', 'placeholder', 'alt', 'value'];

// The user-visible strings of a page's MARKUP, as "<element>: <text>" and "<element>[<attr>]: <value>", in document order.
// `alt=""` (a decorative image) is an empty value and is listed too, so the day it gets words it is noticed.
export function markupItems(html) {
  const items = [];
  for (const tok of tokens(html)) {
    if (tok.type === 'text') items.push(`${label(tok.parent || { name: '(root)', attrs: {} })}: ${tok.text}`);
    else for (const a of TEXT_ATTRS) if (a in tok.attrs) items.push(`${label(tok)}[${a}]: ${tok.attrs[a]}`);
  }
  return items;
}
