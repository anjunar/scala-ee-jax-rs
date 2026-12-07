// B-RS4: the table of bench-rs4.ps1's log (docs/rs3/report.md). Per target: the reference request and the request
// without providers on RS2's runtime and on RS3's, the medians over the processes and RS3 over RS2, per pair and of the
// medians; the bytes per request; and RS3's application with the counterparts over the one without, alone and mixed.
// A row is marked when, in one of the samples taken while it ran, another process used more than two processors or all
// the others together more than three: what the script waits to be over before it starts a process. `--quiet` leaves
// such rows out. Several logs make one table; `--targets=` names the targets to show, in their order.
//
//   node server-tests/bench-rs4-summary.mjs [log ...] [--quiet] [--targets=HotSpot,native image]

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const quietOnly = args.includes('--quiet');
const given = args.filter(a => !a.startsWith('--'));
const logs = given.length > 0 ? given : [path.join(here, '..', 'target', 'bench-rs4', 'rs4.txt')];
const only = args.find(a => a.startsWith('--targets='))?.slice('--targets='.length).split(',');

const median = xs => {
  const s = [...xs].sort((a, b) => a - b);
  return s.length === 0 ? NaN : s.length % 2 ? s[(s.length - 1) / 2] : (s[s.length / 2 - 1] + s[s.length / 2]) / 2;
};
const f1 = x => x.toFixed(1);
const f2 = x => x.toFixed(2);

// A sample is "name(pid) percent%, ..."; the samples of a row are separated by " | ".
const disturbedBy = foreign => foreign.split(' | ').some(sample => {
  const percents = [...sample.matchAll(/\) (\d+)%/g)].map(m => +m[1]);
  return percents.some(p => p > 200) || percents.reduce((a, b) => a + b, 0) > 300;
});

const rows = logs.flatMap(log => fs.readFileSync(log, 'utf8').split(/\r?\n/)).filter(l => l.includes('\t')).map(l => {
  const [target, side, time, waited, line, foreign = ''] = l.split('\t');
  return { target, side, time, waited, line, disturbed: disturbedBy(foreign), foreign };
}).filter(r => !only || only.includes(r.target));

const targets = only ? only.filter(t => rows.some(r => r.target === t)) : [...new Set(rows.map(r => r.target))];
const out = [];
out.push(`| Target | Reference, RS2 | Reference, RS3 | RS3 over RS2, per pair; of the medians | Without providers, RS2; RS3 | Bytes per request, RS2 / RS3 (reference; without providers) | With the counterparts over without, alone; mixed (per process) | Bytes, without / with / through them |`);
out.push('|---|---|---|---|---|---|---|---|');
let disturbed = 0;
for (const t of targets) {
  const use = rows.filter(r => r.target === t && (!quietOnly || !r.disturbed));
  disturbed += rows.filter(r => r.target === t && r.disturbed).length;
  const parse = r => {
    const m = /reference ([\d.]+) ns \(([\d.]+) to ([\d.]+)\), nothing ([\d.]+) ns .*bytes per request (not counted|(\d+) and (\d+))/.exec(r.line);
    return m && { ref: +m[1], nothing: +m[4], bytes: m[6] ? `${m[6]}; ${m[7]}` : 'not counted', disturbed: r.disturbed };
  };
  const rs2 = use.filter(r => r.side === 'RS2').map(parse).filter(Boolean);
  const rs3 = use.filter(r => r.side === 'RS3').map(parse).filter(Boolean);
  const pairs = rs2.map((a, i) => rs3[i] && rs3[i].ref / a.ref).filter(x => x !== undefined);
  const mark = xs => xs.map(x => `${f1(x.ref)}${x.disturbed ? '*' : ''}`).join(', ');
  const mixed = use.filter(r => r.side === 'RS3 mixed').map(r => {
    const m = /without ([\d.]+) ns; with over without, alone ([\d.]+) \(([\d.]+) to ([\d.]+)\), mixed ([\d.]+) \(([\d.]+) to ([\d.]+)\); bytes per request (not counted|(\d+) without, (\d+) with, (\d+) through)/.exec(r.line);
    return m && { alone: +m[2], mixed: +m[5], bytes: m[9] ? `${m[9]} / ${m[10]} / ${m[11]}` : 'not counted', disturbed: r.disturbed };
  }).filter(Boolean);
  out.push([
    t,
    `${f1(median(rs2.map(x => x.ref)))} ns (${mark(rs2)})`,
    `${f1(median(rs3.map(x => x.ref)))} ns (${mark(rs3)})`,
    `${pairs.map(f2).join(', ')}; **${f2(median(rs3.map(x => x.ref)) / median(rs2.map(x => x.ref)))}**`,
    `${f1(median(rs2.map(x => x.nothing)))}; ${f1(median(rs3.map(x => x.nothing)))} ns`,
    `${[...new Set(rs2.map(x => x.bytes))].join(' or ')} / ${[...new Set(rs3.map(x => x.bytes))].join(' or ')}`,
    `${mixed.map(x => f2(x.alone) + (x.disturbed ? '*' : '')).join(', ')}; ${mixed.map(x => f2(x.mixed) + (x.disturbed ? '*' : '')).join(', ')}`,
    [...new Set(mixed.map(x => x.bytes))].join(' or '),
  ].join(' | ').replace(/^/, '| ').replace(/$/, ' |'));
}
out.push('');
out.push(`${rows.length} processes; ${disturbed} with another process above two processors, or all others above three, while they ran (marked *)${quietOnly ? ', left out' : ''}.`);
console.log(out.join('\n'));
