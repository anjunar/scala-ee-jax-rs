// RS1, budgets B-RS3 and B-RS5 (docs/ARCHITECTURE.md 15.2) on the runtime, as RS0 measured them with its prototypes
// (rs0/budget/bench.mjs, rs0/exp5): on HotSpot, in the native image and on Node.js.
//
// B-RS5: a process times one phase once at its start (cold) and then n times more (warm, the median); the table holds
// the median over the processes of each target and phase. B-RS3: one process per target runs `bench matching`.
//
// Needs `sbt serverCheck` first (target/conformance/server/jvm.args and conformance-image.exe) and the conformance
// program's fullLinkJS. Run in the repository: node server-tests/bench.mjs <fullLinkJS main.js> [processes]

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync, spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const repo = path.resolve(here, '..');
const out = path.join(repo, 'target', 'conformance', 'server');
const mainJs = process.argv[2] && path.resolve(process.argv[2]);
const processes = Number(process.argv[3] || 7);
if (!mainJs || !fs.existsSync(mainJs)) throw new Error('usage: node server-tests/bench.mjs <fullLinkJS main.js> [processes]');

const java = path.join(process.env.JAVA_HOME || '', 'bin', process.platform === 'win32' ? 'java.exe' : 'java');
const javaCmd = fs.existsSync(java) ? java : 'java';
const jvmArgs = path.join(out, 'jvm.args');
const image = path.join(out, process.platform === 'win32' ? 'conformance-image.exe' : 'conformance-image');
for (const f of [jvmArgs, image]) if (!fs.existsSync(f)) throw new Error(`${f} is missing: run sbt serverCheck first`);

const targets = [
  ['HotSpot', [javaCmd, `@${jvmArgs}`]],
  ['native image', [image]],
  ['Node.js', ['node', mainJs]],
];
const phases = [['registry', 0], ['deployment', 50]];

const median = xs => {
  const s = [...xs].sort((a, b) => a - b);
  return s.length % 2 ? s[(s.length - 1) / 2] : (s[s.length / 2 - 1] + s[s.length / 2]) / 2;
};
// `java -version` writes to standard error, `node --version` to standard output: either, the first line.
const version = (cmd, args) => {
  const r = spawnSync(cmd, args, { encoding: 'utf8' });
  return String(r.stdout || r.stderr || r.error?.message || '').trim().split('\n')[0].trim();
};
const run = (command, args) => execFileSync(command[0], [...command.slice(1), ...args], { encoding: 'utf8', cwd: repo, maxBuffer: 1 << 24 });

const raw = [];
const rows = [];
for (const [label, command] of targets) {
  for (const [phase, n] of phases) {
    const colds = [], warms = [];
    for (let i = 0; i < processes; i++) {
      const line = run(command, ['bench', phase, String(n)]).trim().split('\n').pop();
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

const matching = [];
for (const [label, command] of targets) {
  const text = run(command, ['bench', 'matching']).trim();
  console.log(text);
  matching.push(text, '');
}

const javaVersion = version(javaCmd, ['-version']);
const environment = `java: ${javaVersion}; node: ${process.version}; ${os.cpus()[0].model}, ${os.cpus().length} logical processors; ${os.platform()} ${os.release()}`;
const header = [
  `B-RS5: the deployment of the application's 117 resource classes and 486 resource methods (server-tests/app) by the runtime, ms`,
  `${processes} processes per target and phase; cold = the phase's first run in the process, median (min to max); warm = median over the processes of each process's median of n runs`,
  `phases: registry = Reflection's registry at its first access and the resource classes' descriptors through annotatedWith[Path], as RS0's;`,
  `        deployment = RestApplication.builder(registry).resources(the 117 classes).deploy(): the model with 9.4's checks, the plans, section 6's checks and tree, the report`,
  environment,
  '',
  'target        phase           cold ms   (min to max)        warm ms',
];
const lines = rows.map(r => `${r.label.padEnd(13)} ${r.phase.padEnd(12)} ${r.cold.toFixed(2).padStart(9)}   (${r.coldMin.toFixed(2)} to ${r.coldMax.toFixed(2)})`.padEnd(54) + `${r.warm === null ? '-' : r.warm.toFixed(3)}`.padStart(10));
fs.writeFileSync(path.join(out, 'bench.txt'), [...header, ...lines, ''].join('\n'));
fs.writeFileSync(path.join(out, 'bench-raw.txt'), raw.join('\n') + '\n');
fs.writeFileSync(path.join(out, 'bench-matching.txt'), [`B-RS3 on the runtime's tree (exp5's measurement); ${environment}`, '', ...matching].join('\n'));
console.log(`written ${path.join(out, 'bench.txt')} and bench-matching.txt`);
