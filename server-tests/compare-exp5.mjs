// RS1: the runtime's matching against RS0's experiment 5 on the same corpus. Every golden file matching-<name>.log of
// server-tests/golden is compared line by line with rs0/exp5/golden/exp5-<name>.log; a line only one side has is
// printed with its side. Experiment 5's log ends a scenario with its comparison of two matchers, which the runtime has
// no second of: those lines are counted apart.
//
// Run in the repository: node server-tests/compare-exp5.mjs

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const repo = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const ours = path.join(repo, 'server-tests', 'golden');
const theirs = path.join(repo, 'rs0', 'exp5', 'golden');

const read = f => fs.readFileSync(f, 'utf8').replace(/\r\n/g, '\n').split('\n').filter(l => l !== '');
const reference = l => /the tree answers as the reference|answers as the reference/.test(l);

let scenarios = 0, lines = 0, same = 0, referenceLines = 0;
const differences = [];
const names = fs.readdirSync(ours).filter(f => f.startsWith('matching-') && f.endsWith('.log')).map(f => f.slice('matching-'.length, -'.log'.length)).sort();
const missing = fs.readdirSync(theirs).filter(f => /^exp5-.*\.log$/.test(f)).map(f => f.slice(5, -4)).filter(n => !names.includes(n));

for (const name of names) {
  const a = read(path.join(ours, `matching-${name}.log`));
  const file = path.join(theirs, `exp5-${name}.log`);
  if (!fs.existsSync(file)) { differences.push(`${name}: no exp5-${name}.log`); continue; }
  const b = read(file);
  scenarios++;
  lines += a.length;
  const bOwn = b.filter(l => !reference(l));
  referenceLines += b.length - bOwn.length;
  const setB = new Map();
  for (const l of bOwn) setB.set(l, (setB.get(l) || 0) + 1);
  const onlyOurs = [];
  for (const l of a) {
    const n = setB.get(l) || 0;
    if (n > 0) { setB.set(l, n - 1); same++; } else onlyOurs.push(l);
  }
  const onlyTheirs = [...setB].flatMap(([l, n]) => Array(n).fill(l));
  const order = onlyOurs.length === 0 && onlyTheirs.length === 0 && a.join('\n') !== bOwn.join('\n');
  for (const l of onlyOurs) differences.push(`${name}: only RS1: ${l}`);
  for (const l of onlyTheirs) differences.push(`${name}: only exp5: ${l}`);
  if (order) differences.push(`${name}: the same lines in another order`);
}

console.log(`${scenarios} scenarios, ${lines} lines of RS1's golden files; ${same} the same as experiment 5's, ${differences.length} differences; ${referenceLines} lines of exp5's own comparison of two matchers left aside`);
if (missing.length) console.log(`experiment 5's scenarios without a section here: ${missing.join(', ')}`);
for (const d of differences) console.log(d);
