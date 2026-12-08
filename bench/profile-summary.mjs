// RS6: the self time of a V8 CPU profile (node --cpu-prof) by function, and by the layer its Scala.js name belongs to,
// for B-RS7's profile on Node.js (docs/rs6/report.md). Scala.js's linker names a method `$c_<encoded class>.prototype.<m>`
// or `$f_<encoded class>__<m>`; the layer is read from the encoded package of the class.
//
//   node bench/profile-summary.mjs <file.cpuprofile> [top]
import { readFileSync } from 'node:fs';

const [file, topArg] = process.argv.slice(2);
if (!file) throw new Error('usage: node bench/profile-summary.mjs <file.cpuprofile> [top]');
const top = Number(topArg || 40);
const profile = JSON.parse(readFileSync(file, 'utf8'));

const byId = new Map(profile.nodes.map((n) => [n.id, n]));
const self = new Map();
const deltas = profile.timeDeltas;
for (let i = 0; i < profile.samples.length; i++) {
  const id = profile.samples[i];
  self.set(id, (self.get(id) || 0) + (deltas[i] || 0));
}

const total = [...self.values()].reduce((a, b) => a + b, 0);
const byFunction = new Map();
const byLayer = new Map();

function layer(name, url) {
  if (name === '(idle)' || name === '(program)' || name === '(garbage collector)') return name;
  if (!url || url.startsWith('node:')) return 'node';
  const m = /\$[cfsmihpb]_(?:[A-Za-z]+_)?([A-Za-z0-9_]+?)(?:\$|__|\.|$)/.exec(name);
  const encoded = m ? m[1] : name;
  if (/^Lcom_anjunar_scalaee_rs_servlet/.test(encoded) || /rs_servlet/.test(name)) return 'rest servlet adapter';
  if (/scalaee_rs_json/.test(name)) return 'rest json';
  if (/scalaee_rs_/.test(name)) return 'rest runtime and api';
  if (/scalaee_servlet/.test(name)) return 'servlet container';
  if (/scalaee_http/.test(name)) return 'http core';
  if (/scalaee_json/.test(name)) return 'json and mapper';
  if (/scalaee_reflection/.test(name)) return 'reflection';
  if (/scalaee_cdi/.test(name)) return 'cdi';
  if (/^\$c_s|^\$f_s|_scala_|scala_/.test(name) || /\$s_s|\$c_sc|\$c_sci|\$c_scm/.test(name)) return 'scala library';
  if (/^\$c_jl|^\$c_ju|^\$c_jn|java_/.test(name)) return 'java library (scala.js)';
  return 'other';
}

for (const [id, t] of self) {
  const n = byId.get(id);
  const f = n.callFrame;
  const key = `${f.functionName || '(anonymous)'} ${f.url ? f.url.split(/[\\/]/).pop() : ''}:${f.lineNumber}`;
  byFunction.set(key, (byFunction.get(key) || 0) + t);
  const l = layer(f.functionName || '', f.url || '');
  byLayer.set(l, (byLayer.get(l) || 0) + t);
}

const pct = (t) => ((100 * t) / total).toFixed(1).padStart(5) + ' %';
console.log(`# ${file}: ${(total / 1000).toFixed(0)} ms sampled`);
console.log('## by layer');
for (const [l, t] of [...byLayer].sort((a, b) => b[1] - a[1])) console.log(`${pct(t)}  ${l}`);
console.log(`## top ${top} functions by self time`);
for (const [k, t] of [...byFunction].sort((a, b) => b[1] - a[1]).slice(0, top)) console.log(`${pct(t)}  ${k}`);
