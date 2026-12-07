// RS0, experiment 6: where the time of a request goes on Node.js. Starts exp6's server linked to JavaScript under V8's
// CPU profiler, puts exp6-bench's load on it, stops it, and sums the profile's self time by where the code comes from.
//
//   node exp6/profile.mjs <main.js> <exp6-bench.args> <rest|bare> <path> <connections> <seconds> <out dir>
//
// The load is exp6-bench's (`load <port> <path> <connections> <warm-up> <seconds>`, 3 s of warm-up), run by the java
// that runs this script's caller (JAVA, else `java`). The profile covers warm-up and measurement alike.

import fs from 'node:fs';
import path from 'node:path';
import { spawn, spawnSync } from 'node:child_process';

const [mainJs, benchArgs, kind, requestPath, connections, seconds, out] = process.argv.slice(2);
if (!out) throw new Error('usage: node exp6/profile.mjs <main.js> <exp6-bench.args> <rest|bare> <path> <connections> <seconds> <out dir>');
fs.mkdirSync(out, { recursive: true });
const before = new Set(fs.readdirSync(out));

const server = spawn(process.execPath, ['--cpu-prof', `--cpu-prof-dir=${out}`, mainJs, 'serve', kind], { stdio: ['pipe', 'pipe', 'inherit'] });
const port = await new Promise((resolve, reject) => {
  let text = '';
  server.stdout.on('data', (d) => {
    text += d.toString();
    const m = /READY (\d+)/.exec(text);
    if (m) resolve(Number(m[1]));
  });
  server.on('exit', (code) => reject(new Error(`the server exited with ${code}`)));
});

const java = process.env.JAVA || 'java';
const load = spawnSync(java, ['-Dstdout.encoding=UTF-8', `@${benchArgs}`, 'load', String(port), requestPath, connections, '3', seconds], { encoding: 'utf8' });
const loadLine = (load.stdout || '').trim() || (load.stderr || '').trim();

server.stdin.end();
await new Promise((resolve) => server.on('exit', resolve));

const written = fs.readdirSync(out).filter((f) => f.endsWith('.cpuprofile') && !before.has(f));
if (written.length !== 1) throw new Error(`expected one new profile in ${out}, found ${written.length}`);
const profile = JSON.parse(fs.readFileSync(path.join(out, written[0]), 'utf8'));

// Self time per node: the samples' time deltas, attributed to the sampled node.
const self = new Map();
for (let i = 0; i < profile.samples.length; i++) self.set(profile.samples[i], (self.get(profile.samples[i]) || 0) + (profile.timeDeltas[i] || 0));

// The Scala.js class a line of main.js belongs to: the class of the last top-level declaration at or before it. The
// linker writes a class's constructor, prototype methods, private (`$p_`), static (`$s_`) and default (`$f_`) methods
// and module accessor (`$m_`) at the top level, each named with the class's encoded name; public method names are
// minified, the class names are not. Scala.js shortens common packages: `jl_` java.lang, `ju_` java.util, `s_` scala,
// `sc_`, `sci_`, `scm_`, `sr_` scala.collection, .immutable, .mutable and scala.runtime, `sjs_` scala.scalajs.
const source = fs.readFileSync(mainJs, 'utf8').split('\n');
const classes = [];
source.forEach((line, i) => {
  const m = /^(?:function |class )?\$(?:c|p|s|f|ct|h|m)_([A-Za-z][\w$]*?)(?:__|\.prototype|\(| |\{|$)/.exec(line);
  if (m) classes.push([i, m[1]]);
});
function classAt(line) {
  let lo = 0, hi = classes.length - 1, found = null;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    if (classes[mid][0] <= line) { found = classes[mid][1]; lo = mid + 1; } else hi = mid - 1;
  }
  return found;
}

const groups = [
  ['the REST layer (rs0 server)', /^Lcom_anjunar_scalaee_rs_rs0_server_/],
  ['the adapter and the application (exp6)', /^Lcom_anjunar_scalaee_rs_rs0_exp6_/],
  ['the API and the common code (rs0 core)', /^Lcom_anjunar_scalaee_rs_rs0_(api|common|core)_/],
  ['the mapper, the JSON layer and Property', /^Lcom_anjunar_scalaee_(json|property)_/],
  ['Reflection', /^Lcom_anjunar_scalaee_reflection_/],
  ['Servlet: the container', /^Lcom_anjunar_scalaee_servlet_/],
  ['Servlet: the HTTP core and its Node.js engine', /^Lcom_anjunar_scalaee_http_/],
  ['java.net (URI)', /^(Ljava_net_|jn_)/],
  ['java.util.regex', /^(Ljava_util_regex_|ju_regex_|jur_)/],
  ['other java.* (strings, collections, charsets, streams)', /^(Ljava_|jl_|ju_|ji_|jn|jnc_)/],
  ['the Scala library', /^(Lscala_|s_|sc_|sci_|scm_|sr_|sjs_|scg_|scs_)/],
];
const totals = new Map();
const functions = new Map();
let total = 0;
for (const node of profile.nodes) {
  const t = self.get(node.id) || 0;
  if (t === 0) continue;
  total += t;
  const f = node.callFrame;
  let group;
  if (f.functionName === '(garbage collector)') group = 'V8: garbage collection';
  else if (f.functionName === '(idle)') group = 'idle';
  else if (f.functionName === '(program)') group = 'V8: (program)';
  else if (f.url && f.url.startsWith('node:')) group = 'Node.js: its own JavaScript (node:http, streams, net)';
  else if (!f.url) group = 'V8 and Node.js native code';
  else if (f.url.endsWith('main.js')) {
    const cls = classAt(f.lineNumber);
    const hit = cls && groups.find(([, re]) => re.test(cls));
    group = hit ? hit[0] : cls ? 'Scala.js: other' : 'Scala.js: outside a class (helpers)';
  } else group = 'other';
  totals.set(group, (totals.get(group) || 0) + t);
  const key = `${f.functionName || '(anonymous)'} ${f.url.endsWith('main.js') ? classAt(f.lineNumber) || '' : f.url}`;
  functions.set(key, (functions.get(key) || 0) + t);
}

// By the stack: each sample goes to the innermost frame of ours on its stack, so that the code a layer calls (the Scala
// library, java.*) counts as that layer's; native code and Node.js's JavaScript below a servlet is the response's write.
const parent = new Map();
for (const node of profile.nodes) for (const c of node.children || []) parent.set(c, node.id);
const byId = new Map(profile.nodes.map((n) => [n.id, n]));
const layers = [
  ['mapper', /^Lcom_anjunar_scalaee_(json|property)_/],
  ['adapter', /^Lcom_anjunar_scalaee_rs_rs0_exp6_RestServlet/],
  ['bare', /^Lcom_anjunar_scalaee_rs_rs0_exp6_BareServlet/],
  ['application', /^Lcom_anjunar_scalaee_rs_rs0_exp6_/],
  ['rest', /^Lcom_anjunar_scalaee_rs_rs0_/],
  ['container', /^Lcom_anjunar_scalaee_(servlet|http)_/],
];
const layerOf = (n) => {
  const f = n.callFrame;
  if (!f.url || !f.url.endsWith('main.js')) return null;
  const c = classAt(f.lineNumber) || '';
  const hit = layers.find(([, re]) => re.test(c));
  return hit ? hit[0] : null;
};
const phases = new Map();
for (let i = 0; i < profile.samples.length; i++) {
  const t = profile.timeDeltas[i] || 0;
  const leaf = byId.get(profile.samples[i]);
  if (leaf.callFrame.functionName === '(idle)') continue;
  let innermost = null, servlet = false;
  for (let id = leaf.id; id !== undefined; id = parent.get(id)) {
    const l = layerOf(byId.get(id));
    if (l && innermost === null) innermost = l;
    if (l === 'adapter' || l === 'bare') servlet = true;
  }
  const ours = leaf.callFrame.url && leaf.callFrame.url.endsWith('main.js');
  const phase = !ours
    ? servlet ? "in the servlet: V8 and Node.js below it (the response's write to the socket: writev, node:http)"
      : "outside the servlet: V8 and Node.js (the socket, node:http's parser and events, garbage collection)"
    : innermost === 'mapper' ? 'in the servlet: the mapper writes the entity'
    : innermost === 'application' ? 'in the servlet: the application (the resource method, the filter)'
    : innermost === 'rest' ? 'in the servlet: the REST layer (matching, binding, the filter chain, the response)'
    : innermost === 'adapter' ? 'in the servlet: the adapter (the body, the headers, the encoding)'
    : innermost === 'bare' ? "in the servlet: the bare servlet's own code"
    : innermost === 'container' ? servlet ? "in the servlet: the container's request and response, called from the servlet"
      : 'outside the servlet: the container (parsing, dispatch, finishing the response)'
    : 'outside the servlet: other Scala.js code (the scheduler, futures)';
  phases.set(phase, (phases.get(phase) || 0) + t);
}

// A request's time: the server is busy throughout the measured window (one thread), so a request costs 1/rate.
const rate = Number(((/([\d.,']+)\s+req\/s/.exec(loadLine) || [])[1] || '').replace(/[.,']/g, ''));
const perRequest = rate > 0 ? 1e6 / rate : 0;

const busy = total - (totals.get('idle') || 0);
const pct = (t, of) => (100 * t / of).toFixed(1).padStart(5);
const us = (t, of) => (perRequest ? `${(perRequest * t / of).toFixed(1).padStart(5)} µs  ` : '');
const lines = [];
lines.push(`node ${process.version}; ${kind} ${requestPath}; ${connections} connections, 3 s warm-up and ${seconds} s measured`);
lines.push(`load: ${loadLine}`);
lines.push(`profile: ${(total / 1e6).toFixed(1)} s sampled, ${(busy / 1e6).toFixed(1)} s not idle${perRequest ? `; a request takes ${perRequest.toFixed(1)} µs (1/rate), the µs below are its share` : ''}`);
lines.push('');
lines.push('time by the innermost layer of ours on the stack, share of the time not idle:');
for (const [p, t] of [...phases].sort((a, b) => b[1] - a[1])) lines.push(`  ${pct(t, busy)} %  ${us(t, busy)}${p}`);
lines.push('');
lines.push('self time by origin, share of the time not idle:');
for (const [g, t] of [...totals].filter(([g]) => g !== 'idle').sort((a, b) => b[1] - a[1])) lines.push(`  ${pct(t, busy)} %  ${us(t, busy)}${g}`);
lines.push('');
lines.push('the 40 functions with the most self time, share of the time not idle:');
for (const [k, t] of [...functions].filter(([k]) => !k.startsWith('(idle)')).sort((a, b) => b[1] - a[1]).slice(0, 40)) lines.push(`  ${pct(t, busy)} %  ${us(t, busy)}${k}`);
const text = lines.join('\n') + '\n';
fs.writeFileSync(path.join(out, `profile-${kind}.txt`), text);
process.stdout.write(text);
