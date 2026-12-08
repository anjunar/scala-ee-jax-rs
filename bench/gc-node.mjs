// RS6: the garbage collector of the bench server on Node.js under B-RS7's load (docs/rs6/report.md). Like
// bench/profile-node.mjs, with --trace-gc in place of the CPU profiler: prints the number of scavenges and of mark-compacts,
// their pause times in sum and at most, and the heap after the last collection, for the load's measured seconds.
//
//   cmd /c "start /affinity FFFF /wait /b node bench/gc-node.mjs rest|bare <path> [connections] [warm-up] [s]"
//
// One load run at a time on this machine (LOADRUN.lock in IdeaProjects).
import { spawn } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const [kind, path, connections = '64', warmup = '8', seconds = '12'] = process.argv.slice(2);
if (!kind || !path) throw new Error('usage: node bench/gc-node.mjs rest|bare <path> [connections] [warm-up] [s]');
const mainJs = readFileSync(join(root, 'target/bench/bench-js.path'), 'utf8').trim();
const benchArgs = join(root, 'rs0/target/rs0/exp6/exp6-bench.args');
const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', 'java') : 'java';

const server = spawn('node', ['--trace-gc', mainJs, 'serve', kind], { stdio: ['pipe', 'pipe', 'inherit'] });
let text = '', ready = false, measuring = false;
const gcs = [];
server.stdout.on('data', (d) => {
  text += d.toString();
  let nl;
  while ((nl = text.indexOf('\n')) >= 0) {
    const line = text.slice(0, nl);
    text = text.slice(nl + 1);
    const m = /\b(Scavenge|Mark-Compact|Mark-sweep|Minor Mark-Sweep|Mark-Compact \(reduce\))\b.*?([\d.]+) \(([\d.]+)\) -> ([\d.]+) \(([\d.]+)\) MB, (?:pooled: [\d.]+ MB, )?([\d.]+) \/ ([\d.]+) ms/.exec(line);
    if (m && measuring) gcs.push({ kind: m[1], after: Number(m[4]), pause: Number(m[6]) });
    if (!ready && /READY (\d+)/.test(line)) {
      ready = true;
      const port = /READY (\d+)/.exec(line)[1];
      setTimeout(() => { measuring = true; }, Number(warmup) * 1000);
      const load = spawn(java, [`@${benchArgs}`, 'load', port, path, connections, warmup, seconds], { stdio: ['ignore', 'inherit', 'inherit'] });
      load.on('exit', () => { measuring = false; server.stdin.end(); });
    }
  }
});
server.on('exit', () => {
  const by = new Map();
  for (const g of gcs) {
    const e = by.get(g.kind) || { n: 0, sum: 0, max: 0 };
    e.n++; e.sum += g.pause; e.max = Math.max(e.max, g.pause);
    by.set(g.kind, e);
  }
  console.log(`${kind} ${path}: ${gcs.length} collections in about ${seconds} s; heap after the last ${gcs.length ? gcs[gcs.length - 1].after : '-'} MB`);
  for (const [k, e] of by) console.log(`  ${k}: ${e.n}, pauses ${e.sum.toFixed(0)} ms in sum, ${e.max.toFixed(1)} ms at most`);
});
