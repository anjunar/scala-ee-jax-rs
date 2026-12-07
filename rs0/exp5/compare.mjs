// RS0, experiment 5: the answers of rs0's matcher (exp5's log) beside RESTEasy 7.0.5's (spikes/resteasy-compare), request
// by request. Notes after '|' are left out of the comparison and shown with each difference.
//
//   node exp5/compare.mjs [exp5 log] [RESTEasy log] [report]
//
// Defaults, from rs0/: target/rs0/exp5/jvm.log, ../spikes/resteasy-compare/target/resteasy.log,
// target/rs0/exp5/compare.txt.

import fs from 'node:fs';
import path from 'node:path';

const [, , ownPath = 'target/rs0/exp5/jvm.log', theirPath = '../spikes/resteasy-compare/target/resteasy.log',
  reportPath = 'target/rs0/exp5/compare.txt'] = process.argv;

/** Scenario name -> {deployment: [...], answers: Map(label -> {core, notes})}. */
function read(file) {
  const scenarios = new Map();
  let current = null;
  for (const line of fs.readFileSync(file, 'utf8').split(/\r?\n/)) {
    if (line.startsWith('=== ')) {
      current = { deployment: [], answers: new Map() };
      scenarios.set(line.slice(4).trim(), current);
    } else if (current && line.startsWith('deployment: ')) {
      current.deployment.push(line.slice(12));
    } else if (current && /^\d{4} /.test(line)) {
      const arrow = line.indexOf(' -> ');
      const label = line.slice(0, arrow);
      const rest = line.slice(arrow + 4);
      const bar = rest.indexOf(' | ');
      current.answers.set(label, bar < 0 ? { core: rest, notes: '' } : { core: rest.slice(0, bar), notes: rest.slice(bar + 3) });
    }
  }
  return scenarios;
}

/** RESTEasy's warning shortened: the message's number and the methods by their generated names. */
function shortNotes(notes) {
  return notes.replace(/Matching methods: \[(.*?)\]/g, (_, ms) =>
    'Matching methods: ' + ms.split(/,\s*(?=public )/).map(m => (m.match(/\.(\w+)\.(m\d+)\(/) || [, '?', '?']).slice(1).join('.')).join(', '))
    .replace(/Multiple resource methods match request "([^"]*)"\. Selecting one\. /, '');
}

const own = read(ownPath);
const theirs = read(theirPath);
const out = [];
let total = 0, same = 0, atShadowed = 0;
const perScenario = [];
for (const [name, mine] of own) {
  const other = theirs.get(name);
  if (!other) { out.push(`${name}: missing in ${theirPath}`); continue; }
  const diffs = [];
  // The paths at which rs0's deployment reports a template that shadows another (Model.shadows).
  const shadowed = new Set(mine.deployment.map(d => d.match(/^shadowed \S+ \S+ at (\S+): /)).filter(Boolean).map(m => '/' + m[1]));
  for (const [label, a] of mine.answers) {
    const b = other.answers.get(label);
    total++;
    if (b && a.core === b.core) { same++; continue; }
    if (shadowed.has(label.split(' ')[2])) atShadowed++;
    diffs.push({ label, a, b });
  }
  perScenario.push({ name, n: mine.answers.size, diffs: diffs.length });
  if (diffs.length === 0 && mine.deployment.length === 0 && other.deployment.length === 0) continue;
  out.push(`=== ${name}: ${mine.answers.size - diffs.length} of ${mine.answers.size} alike`);
  for (const d of mine.deployment) out.push(`  deployment, rs0: ${d}`);
  for (const d of other.deployment) out.push(`  deployment, RESTEasy: ${shortNotes(d)}`);
  for (const { label, a, b } of diffs) {
    out.push(`  ${label}`);
    out.push(`    rs0       ${a.core}${a.notes ? ' | ' + a.notes : ''}`);
    out.push(`    RESTEasy  ${b ? b.core + (b.notes ? ' | ' + shortNotes(b.notes) : '') : '<no answer>'}`);
  }
}
const header = [
  `RS0 experiment 5: rs0's matcher (${ownPath}) beside RESTEasy 7.0.5 (${theirPath})`,
  `alike: ${same} of ${total} requests; different: ${total - same}, of which ${atShadowed} at a path where rs0's deployment reports a shadowed template`,
  ...perScenario.filter(s => s.diffs > 0).map(s => `  ${s.name}: ${s.diffs} of ${s.n} different`),
  '',
];
fs.mkdirSync(path.dirname(reportPath), { recursive: true });
fs.writeFileSync(reportPath, header.concat(out).join('\n') + '\n');
console.log(header.join('\n'));
console.log(`report: ${reportPath}`);
