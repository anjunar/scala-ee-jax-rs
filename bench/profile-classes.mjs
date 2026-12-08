// RS6: two CPU profiles of the bench server compared per request and per Scala.js class: each sampled function of the
// linked program is assigned to the class whose definition encloses it in main.js (`function $h_<class>()` and the
// prototype that follows), node's own functions to "node", the rest by name. µs of CPU per request in a and in b.
//   node bench/profile-classes.mjs <main.js> <a.cpuprofile> <requests of a> <b.cpuprofile> <requests of b> [top]
import { readFileSync } from 'node:fs';
const [mainJs, fa, na, fb, nb, topArg] = process.argv.slice(2);
const top = Number(topArg || 40);
const lines = readFileSync(mainJs, 'utf8').split('\n');
const owner = new Array(lines.length);
let current = '(top level)';
for (let i = 0; i < lines.length; i++) {
  const m = /^function \$(?:h|c|f|p|s|m|ct|is|isArrayOf|as|asArrayOf|d)_([\w$]+?)(?:__|\()/.exec(lines[i]);
  if (m) current = m[1];
  owner[i] = current;
}
function classes(file) {
  const p = JSON.parse(readFileSync(file, 'utf8'));
  const byId = new Map(p.nodes.map((n) => [n.id, n]));
  const out = new Map();
  for (let i = 0; i < p.samples.length; i++) {
    const f = byId.get(p.samples[i]).callFrame;
    let key;
    if (f.functionName === '(idle)') continue;
    if (f.url && f.url.endsWith('main.js')) key = owner[f.lineNumber] || '?';
    else if (!f.url) key = f.functionName.startsWith('(') ? f.functionName : `native ${f.functionName}`;
    else key = 'node ' + f.url.replace(/^node:/, '').split(/[\/]/).pop();
    out.set(key, (out.get(key) || 0) + (p.timeDeltas[i] || 0));
  }
  return out;
}
const a = classes(fa), b = classes(fb), ra = Number(na), rb = Number(nb);
const rows = [...new Set([...a.keys(), ...b.keys()])].map((k) => [k, (a.get(k) || 0) / ra, (b.get(k) || 0) / rb]);
const sum = (i) => rows.reduce((s, r) => s + r[i], 0);
console.log(`# µs of CPU per request: ${sum(1).toFixed(1)} and ${sum(2).toFixed(1)}`);
for (const [k, x, y] of rows.sort((p, q) => (q[1] - q[2]) - (p[1] - p[2])).slice(0, top))
  console.log(`${(x - y).toFixed(2).padStart(7)}  ${x.toFixed(2).padStart(6)}  ${y.toFixed(2).padStart(6)}  ${k}`);
