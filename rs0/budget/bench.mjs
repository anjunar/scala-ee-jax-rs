// RS0, budget B-RS5 (ARCHITECTURE.md 15.2): times budget's phases, each in processes of their own, on HotSpot (the
// default JIT, and C2), in the native image and on Node.js. A process times one phase once at its start (cold) and then
// n times more (warm, the median); the table holds the median over the processes of each target and phase.
//
// Needs `sbt budgetCheck` first (target/rs0/budget/jvm.args and conformance-image.exe) and budget's fullLinkJS.
// Run in rs0/: node budget/bench.mjs <budget's fullLinkJS main.js> [processes]

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync, spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const out = path.resolve(here, '..', 'target', 'rs0', 'budget');
const mainJs = process.argv[2] && path.resolve(process.argv[2]);
const processes = Number(process.argv[3] || 7);
if (!mainJs || !fs.existsSync(mainJs)) throw new Error('usage: node budget/bench.mjs <fullLinkJS main.js> [processes]');

const java = path.join(process.env.JAVA_HOME || '', 'bin', process.platform === 'win32' ? 'java.exe' : 'java');
const jvmArgs = path.join(out, 'jvm.args');
const image = path.join(out, process.platform === 'win32' ? 'conformance-image.exe' : 'conformance-image');

const targets = [
  ['HotSpot', [fs.existsSync(java) ? java : 'java', `@${jvmArgs}`]],
  ['HotSpot C2', [fs.existsSync(java) ? java : 'java', '-XX:-UseJVMCICompiler', `@${jvmArgs}`]],
  ['native image', [image]],
  ['Node.js', ['node', mainJs]],
];
const phases = [['registry', 0], ['model', 50], ['templates', 50], ['application', 50], ['matching', 50], ['deployment', 50], ['cdi-bare', 20], ['cdi-rest', 20]];

const median = xs => {
  const s = [...xs].sort((a, b) => a - b);
  return s.length % 2 ? s[(s.length - 1) / 2] : (s[s.length / 2 - 1] + s[s.length / 2]) / 2;
};
// `java -version` writes to standard error, `node --version` to standard output: either, the first line.
const version = (cmd, args) => {
  const r = spawnSync(cmd, args, { encoding: 'utf8' });
  return String(r.stdout || r.stderr || r.error?.message || '').trim().split('\n')[0].trim();
};

const raw = [];
const rows = [];
for (const [label, command] of targets) {
  for (const [phase, n] of phases) {
    const colds = [], warms = [];
    for (let i = 0; i < processes; i++) {
      const line = execFileSync(command[0], [...command.slice(1), 'bench', phase, String(n)], { encoding: 'utf8', cwd: out }).trim().split('\n').pop();
      raw.push(`${label}\t${line}`);
      const m = /cold_us=(\d+) warm_us=(\d+|-)/.exec(line);
      if (!m) throw new Error(`${label} ${phase}: ${line}`);
      colds.push(Number(m[1]) / 1000);
      if (m[2] !== '-') warms.push(Number(m[2]) / 1000);
    }
    const row = { label, phase, cold: median(colds), coldMin: Math.min(...colds), coldMax: Math.max(...colds), warm: warms.length ? median(warms) : null };
    rows.push(row);
    console.log(`${label.padEnd(13)} ${phase.padEnd(12)} cold ${row.cold.toFixed(2).padStart(9)} ms (${row.coldMin.toFixed(2)} to ${row.coldMax.toFixed(2)})  warm ${row.warm === null ? '-' : row.warm.toFixed(3) + ' ms'}`);
  }
}

const javaVersion = version(fs.existsSync(java) ? java : 'java', ['-version']);
const header = [
  `B-RS5: the deployment of the application's 117 resource classes and 486 resource methods (budget-app), ms`,
  `${processes} processes per target and phase; cold = the phase's first run in the process, median (min to max); warm = median over the processes of each process's median of n runs`,
  `phases: registry = Reflection's registry at its first access and the resource classes' descriptors through annotatedWith[Path]; model = ResourceModel.build (9.4's checks);`,
  `        templates = of the model, rs0's UriTemplate for each method (a regular expression compiled); application = RestApplication (model, suppliers, callers, providers);`,
  `        matching = section 6's checks and tree; deployment = application + matching; cdi-bare / cdi-rest = CDI's bootstrap, registry included, without and with the REST layer's extension`,
  `java: ${javaVersion}; node: ${process.version}; ${os.cpus()[0].model}, ${os.cpus().length} logical processors; ${os.platform()} ${os.release()}`,
  '',
  'target        phase           cold ms   (min to max)        warm ms',
];
const lines = rows.map(r => `${r.label.padEnd(13)} ${r.phase.padEnd(12)} ${r.cold.toFixed(2).padStart(9)}   (${r.coldMin.toFixed(2)} to ${r.coldMax.toFixed(2)})`.padEnd(54) + `${r.warm === null ? '-' : r.warm.toFixed(3)}`.padStart(10));
const extra = [];
for (const [label] of targets) {
  const bare = rows.find(r => r.label === label && r.phase === 'cdi-bare');
  const rest = rows.find(r => r.label === label && r.phase === 'cdi-rest');
  extra.push(`${label}: the REST layer adds ${(rest.cold - bare.cold).toFixed(2)} ms to CDI's cold bootstrap (${bare.cold.toFixed(2)} -> ${rest.cold.toFixed(2)}), ${(rest.warm - bare.warm).toFixed(3)} ms to a warm one (${bare.warm.toFixed(3)} -> ${rest.warm.toFixed(3)})`);
}
fs.writeFileSync(path.join(out, 'bench.txt'), [...header, ...lines, '', ...extra, ''].join('\n'));
fs.writeFileSync(path.join(out, 'bench-raw.txt'), raw.join('\n') + '\n');
console.log(extra.join('\n'));
console.log(`written ${path.join(out, 'bench.txt')}`);
