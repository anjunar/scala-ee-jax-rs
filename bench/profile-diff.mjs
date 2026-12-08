// RS6: two CPU profiles of the bench server (bench/profile-node.mjs) compared per request: the self time of each
// function in µs per request in the first and the second, sorted by the difference. The request counts are the load
// generator's rate times the profile's seconds (warm-up included), given on the command line.
//
//   node bench/profile-diff.mjs <a.cpuprofile> <requests of a> <b.cpuprofile> <requests of b> [top]
import { readFileSync } from 'node:fs';

const [fa, na, fb, nb, topArg] = process.argv.slice(2);
const top = Number(topArg || 40);

function perFunction(file) {
  const p = JSON.parse(readFileSync(file, 'utf8'));
  const byId = new Map(p.nodes.map((n) => [n.id, n]));
  const out = new Map();
  for (let i = 0; i < p.samples.length; i++) {
    const f = byId.get(p.samples[i]).callFrame;
    const key = `${f.functionName || '(anonymous)'} ${f.url ? f.url.split(/[\/]/).pop() : ''}:${f.lineNumber}`;
    out.set(key, (out.get(key) || 0) + (p.timeDeltas[i] || 0));
  }
  out.delete('(idle) :-1');
  return out;
}

const a = perFunction(fa), b = perFunction(fb);
const ra = Number(na), rb = Number(nb);
const keys = new Set([...a.keys(), ...b.keys()]);
const rows = [...keys].map((k) => [k, (a.get(k) || 0) / ra, (b.get(k) || 0) / rb]);
const sum = (i) => rows.reduce((s, r) => s + r[i], 0);
console.log(`# µs of CPU per request: ${sum(1).toFixed(1)} in ${fa}, ${sum(2).toFixed(1)} in ${fb}`);
for (const [k, x, y] of rows.sort((p, q) => (q[1] - q[2]) - (p[1] - p[2])).slice(0, top))
  console.log(`${(x - y).toFixed(2).padStart(7)}  ${x.toFixed(2).padStart(6)}  ${y.toFixed(2).padStart(6)}  ${k.slice(0, 160)}`);
