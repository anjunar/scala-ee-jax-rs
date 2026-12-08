// CL2's comparison of proxies (docs/ARCHITECTURE.md 18.3, docs/rs6/report.md 2.2): what arrived at client-record.mjs
// from RESTEasy's proxies and from this project's, call by call. Node.js, no packages.
//
//   node client-compare.mjs <client-resteasy.log> <client-ours.log>
//
// Compared: the method; the target as sent; the headers by name, case ignored, each name's values in order, without
// those the engine adds for the connection (KEPT_ENGINE); the body, as JSON where it is JSON (members in any order),
// else byte for byte. Every difference must be listed in KEPT with its reason, or the run fails; a listed one that no
// longer differs fails it too.

import fs from 'node:fs';

const [, , theirsFile, oursFile] = process.argv;

// What the engines add for the connection, not the proxies: Apache HttpClient's and the JDK's HttpClient's own.
const ENGINE = new Set(['host', 'user-agent', 'connection', 'content-length', 'accept-encoding', 'upgrade', 'http2-settings', 'transfer-encoding', 'keep-alive']);

// case name -> { aspect: reason }; aspect is 'target', 'header <name>' or 'body'.
const SEGMENT = 'DR-32: a path parameter is one segment, every character outside RFC 3986\'s unreserved ones encoded; RESTEasy\'s '
  + 'proxies resolve the template with encodeSlashInPath only for @Encoded, and leave sub-delimiters, ":" and "@", so a "/" '
  + 'splits the value and a ";" starts matrix parameters';
const QUERY = 'DR-33: a query value\'s space is %20 and "?" is encoded; RESTEasy writes "+" and leaves "?"; a server reads both alike';
const KEPT = {
  'read, a space and a slash': { target: SEGMENT },
  'read, sub-delimiters': { target: SEGMENT },
  'echo': { target: QUERY },
  'echo, query characters': { target: QUERY },
  'form': { body: 'DR-34: a form value\'s space is %20 where RESTEasy writes "+"; application/x-www-form-urlencoded reads both as a space' },
  'cookies': { 'header cookie': 'DR-35: the cookies go in one Cookie header, joined by "; " (RFC 6265 5.4); RESTEasy sends one header per cookie' },
};

function parse(file) {
  const cases = new Map();
  let current = null;
  for (const line of fs.readFileSync(file, 'utf8').split('\n')) {
    if (!line) continue;
    if (line.startsWith('=== ')) {
      current = { name: line.slice(4), requests: [] };
      cases.set(current.name, current);
    } else if (!line.startsWith('  ')) {
      const space = line.indexOf(' ');
      current.requests.push({ method: line.slice(0, space), target: line.slice(space + 1), headers: [], body: '', engine: [] });
    } else {
      const r = current.requests[current.requests.length - 1];
      const text = line.slice(2);
      if (text.startsWith('body ')) r.body = text.replace(/^body \d+ bytes(: )?/, '');
      else {
        const colon = text.indexOf(': ');
        const name = text.slice(0, colon).toLowerCase();
        const value = text.slice(colon + 2);
        (ENGINE.has(name) ? r.engine : r.headers).push([name, value]);
      }
    }
  }
  return cases;
}

function headerMap(pairs) {
  const m = new Map();
  for (const [n, v] of pairs) m.set(n, [...(m.get(n) ?? []), v]);
  return m;
}

function sameJson(a, b) {
  try {
    const norm = v => (Array.isArray(v) ? v.map(norm) : v && typeof v === 'object' ? Object.fromEntries(Object.keys(v).sort().map(k => [k, norm(v[k])])) : v);
    return JSON.stringify(norm(JSON.parse(a))) === JSON.stringify(norm(JSON.parse(b)));
  } catch {
    return false;
  }
}

const theirs = parse(theirsFile);
const ours = parse(oursFile);
let same = 0, kept = 0, differs = 0, stale = 0;
const out = [];

for (const [name, t] of theirs) {
  const o = ours.get(name);
  const kept1 = KEPT[name] ?? {};
  const used = new Set();
  const diffs = [];
  if (!o) diffs.push(['calls', 'no call of ours']);
  else if (o.requests.length !== t.requests.length) diffs.push(['calls', `${t.requests.length} requests from RESTEasy, ${o.requests.length} from ours`]);
  else {
    t.requests.forEach((tr, i) => {
      const or = o.requests[i];
      if (tr.method !== or.method) diffs.push(['method', `${tr.method} / ${or.method}`]);
      if (tr.target !== or.target) diffs.push(['target', `${tr.target} / ${or.target}`]);
      const th = headerMap(tr.headers), oh = headerMap(or.headers);
      for (const n of [...new Set([...th.keys(), ...oh.keys()])].sort()) {
        const a = (th.get(n) ?? []).join(' | '), b = (oh.get(n) ?? []).join(' | ');
        if (a !== b) diffs.push([`header ${n}`, `${a || '(none)'} / ${b || '(none)'}`]);
      }
      const type = (oh.get('content-type') ?? th.get('content-type') ?? [''])[0];
      const bodiesSame = tr.body === or.body || (/json/.test(type) && sameJson(tr.body, or.body));
      if (!bodiesSame) diffs.push(['body', `${tr.body || '(none)'} / ${or.body || '(none)'}`]);
    });
  }
  if (diffs.length === 0) {
    same++;
    out.push(`  same     ${name}: ${t.requests.map(r => `${r.method} ${r.target}`).join(', ')}`);
  } else {
    const unexplained = diffs.filter(([aspect]) => !kept1[aspect]);
    diffs.forEach(([aspect]) => used.add(aspect));
    if (unexplained.length) {
      differs++;
      out.push(`  DIFFERS  ${name}`);
    } else {
      kept++;
      out.push(`  kept     ${name}`);
    }
    for (const [aspect, text] of diffs) {
      out.push(`             ${aspect}: RESTEasy / ours: ${text}`);
      if (kept1[aspect]) out.push(`             why:      ${kept1[aspect]}`);
    }
  }
  for (const aspect of Object.keys(kept1)) {
    if (!used.has(aspect)) {
      stale++;
      out.push(`  STALE    ${name}: '${aspect}' is listed as kept but does not differ`);
    }
  }
}
for (const name of ours.keys()) if (!theirs.has(name)) { differs++; out.push(`  DIFFERS  ${name}: no call of RESTEasy's`); }

const engines = (cases, who) => {
  const names = new Set();
  for (const c of cases.values()) for (const r of c.requests) for (const [n, v] of r.engine) names.add(`${n}: ${n === 'content-length' ? '<n>' : v}`);
  return `  the engine's own headers, ${who}: ${[...names].sort().join('; ')}`;
};
out.push(engines(theirs, 'RESTEasy (Apache HttpClient)'));
out.push(engines(ours, 'ours (the JDK\'s HttpClient)'));
out.push(`${same} same, ${kept} kept differences, ${differs} unexplained, ${stale} stale`);
console.log(out.join('\n'));
process.exit(differs || stale ? 1 : 0);
