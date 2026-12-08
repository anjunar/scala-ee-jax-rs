// RS6: a CPU profile of the bench server on Node.js under B-RS7's load (docs/rs6/report.md). Starts the server of
// `sbt --server benchFiles` (target/bench/bench-js.path) with --cpu-prof, runs rs0's load generator against it
// (`load <port> <path> <connections> <warm-up s> <s>` of rs0/exp6-bench), then ends the server's standard input, which
// stops it and makes Node write the profile into <out>. Run it on the performance cores, as bench/b-rs.ps1 does:
//
//   cmd /c "start /affinity FFFF /wait /b node bench/profile-node.mjs <out> rest|bare <path> [connections] [warm-up] [s]"
//
// One load run at a time on this machine (LOADRUN.lock in IdeaProjects).
import { spawn } from 'node:child_process';
import { readFileSync, mkdirSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const [out, kind, path, connections = '64', warmup = '5', seconds = '15'] = process.argv.slice(2);
if (!out || !kind || !path) throw new Error('usage: node bench/profile-node.mjs <out> rest|bare <path> [connections] [warm-up] [s]');
mkdirSync(out, { recursive: true });
const mainJs = readFileSync(join(root, 'target/bench/bench-js.path'), 'utf8').trim();
const benchArgs = join(root, 'rs0/target/rs0/exp6/exp6-bench.args');
const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', 'java') : 'java';

const server = spawn('node', ['--cpu-prof', '--cpu-prof-dir', out, mainJs, 'serve', kind], { stdio: ['pipe', 'pipe', 'inherit'] });
let seen = '';
server.stdout.on('data', (d) => {
  if (seen === null) return;
  seen += d.toString();
  const m = /READY (\d+)/.exec(seen);
  if (!m) return;
  seen = null;
  const load = spawn(java, [`@${benchArgs}`, 'load', m[1], path, connections, warmup, seconds], { stdio: 'inherit' });
  load.on('exit', (code) => {
    console.log(`load exited with ${code}; stopping the server`);
    server.stdin.end();
  });
});
server.on('exit', (code) => console.log(`server exited with ${code}; profile in ${out}`));
