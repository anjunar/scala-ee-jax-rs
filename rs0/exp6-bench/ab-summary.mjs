// Experiment 6, S5 against S6 (docs/rs0/exp6.md 4.1): sums up the runs of ab.ps1. Per run the rates per row and round
// and the ratios; then, over the runs not excluded, S5 against S6: the means of the rates, and the means, medians and
// ranges of B-RS1 and B-RS2 per round. A row during which the log of other processes (ab.ps1) shows one above 200 % of
// a processor is disturbed: it is left out of the rates, and its round out of the ratios that use it.
// Usage: node ab-summary.mjs <rs0/target/rs0/exp6> <log of other processes, or -> <run>... [--exclude <run>,<run>]
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
const dir = args.shift();
const foreignLog = args.shift();
const ex = args.indexOf('--exclude');
const excluded = ex >= 0 ? args.splice(ex, 2)[1].split(',') : [];
const runs = args;
const ROWS = ['rs0-servlet entity', 'rs0-servlet string', 'scala-ee-servlet bare', 'resteasy entity'];
const rowRe = /^round (\d+) (.+?)\s+(\d+) conns\s+([\d.]+) req\/s .*?p99\s+([\d,]+) .s/;
const mean = (a) => a.reduce((x, y) => x + y, 0) / a.length;
const median = (a) => {
  const s = [...a].sort((x, y) => x - y);
  return s.length % 2 ? s[(s.length - 1) / 2] : (s[s.length / 2 - 1] + s[s.length / 2]) / 2;
};
const f3 = (v) => v.toFixed(3);

// Disturbed rows: run -> Set of row numbers counted from 0 in the order the bench ran them (round-major).
const disturbed = {};
const why = {};
if (foreignLog !== '-' && fs.existsSync(foreignLog)) {
  let run = null;
  for (const line of fs.readFileSync(foreignLog, 'utf8').split(/\r?\n/)) {
    const start = /^== (\S+) \S+ start/.exec(line);
    if (start) { run = start[1]; disturbed[run] ??= new Set(); continue; }
    if (/^== \S+ \S+ end/.test(line)) { run = null; continue; }
    const sample = /^(\S+) rows done (\d+); (.*)$/.exec(line);
    if (!run || !sample) continue;
    const heavy = [...sample[3].matchAll(/([^,]+?)\((\d+)\) (\d+)%/g)].filter((m) => Number(m[3]) > 200);
    if (heavy.length === 0) continue;
    const row = Number(sample[2]); // the row that was running
    disturbed[run].add(row);
    (why[run] ??= []).push({ row, text: `${sample[1]} row ${row + 1} (round ${Math.floor(row / ROWS.length) + 1} ${ROWS[row % ROWS.length]}): ${heavy.map((m) => `${m[1].trim()} ${m[3]} %`).join(', ')}` });
  }
}
const isDisturbed = (run, round, row) => disturbed[run]?.has((round - 1) * ROWS.length + ROWS.indexOf(row)) ?? false;

const perRun = {};
const out = [];
for (const run of runs) {
  const text = fs.readFileSync(path.join(dir, `bench-ab-${run}`, 'b-rs1-b-rs2-b-rs7.md'), 'utf8');
  const rates = {};
  const p99 = {};
  for (const line of text.split(/\r?\n/)) {
    const m = rowRe.exec(line);
    if (!m) continue;
    const row = m[2].trim();
    (rates[row] ??= []).push(Number(m[4].replace(/\./g, '')));
    (p99[row] ??= []).push(Number(m[5].replace(',', '.')));
  }
  const rounds = rates[ROWS[0]].length;
  const ratio = (a, b) => [...Array(rounds).keys()].map((i) => ({
    v: rates[a][i] / rates[b][i],
    ok: !isDisturbed(run, i + 1, a) && !isDisturbed(run, i + 1, b),
  }));
  perRun[run] = {
    rates, p99,
    brs1: ratio('rs0-servlet entity', 'resteasy entity'),
    brs2: ratio('rs0-servlet entity', 'scala-ee-servlet bare'),
    str: ratio('rs0-servlet string', 'scala-ee-servlet bare'),
  };
  const mark = (row, i) => (isDisturbed(run, i + 1, row) ? '*' : '');
  const showRates = (row) => rates[row].map((v, i) => `${v}${mark(row, i)}`).join(' ');
  const showRatios = (xs) => xs.map((x) => `${f3(x.v)}${x.ok ? '' : '*'}`).join(', ');
  out.push(`${run}${excluded.includes(run) ? ' (excluded)' : ''}: rs0 ${showRates(ROWS[0])} | string ${showRates(ROWS[1])} | bare ${showRates(ROWS[2])} | resteasy ${showRates(ROWS[3])}`);
  out.push(`   B-RS1 ${showRatios(perRun[run].brs1)}; B-RS2 ${showRatios(perRun[run].brs2)}; string/bare ${showRatios(perRun[run].str)}`);
  out.push(`   p99 rs0 ${p99[ROWS[0]].join(' ')} µs, RESTEasy ${p99[ROWS[3]].join(' ')} µs`);
  // Samples after the last row fall on the bench's summary, after the measurements.
  for (const w of why[run] ?? []) if (w.row < rounds * ROWS.length) out.push(`   disturbed: ${w.text}`);
}
out.push('(* a row during which another process used more than two processors, and the ratios that use it)');
out.push('');
const kept = (prefix) => runs.filter((k) => k.startsWith(prefix) && !excluded.includes(k));
out.push(`S5 against S6, rounds of the runs ${kept('s5').join(' ')} against ${kept('s6').join(' ')}${excluded.length ? ` (left out: ${excluded.join(', ')})` : ''}, rows and rounds marked * left out:`);
for (const [label, row] of [['rs0 entity', ROWS[0]], ['rs0 string', ROWS[1]], ['bare servlet', ROWS[2]], ['RESTEasy', ROWS[3]]]) {
  const of = (prefix) => kept(prefix).flatMap((k) => perRun[k].rates[row].filter((_, i) => !isDisturbed(k, i + 1, row)));
  const a = of('s5');
  const b = of('s6');
  out.push(`${label}: S5 ${Math.round(mean(a))} (${a.length} rounds), S6 ${Math.round(mean(b))} (${b.length} rounds) requests a second; S6/S5 ${f3(mean(b) / mean(a))}`);
}
for (const [label, key] of [['B-RS1', 'brs1'], ['B-RS2', 'brs2'], ['string/bare', 'str']]) {
  const of = (prefix) => kept(prefix).flatMap((k) => perRun[k][key].filter((x) => x.ok).map((x) => x.v));
  const a = of('s5');
  const b = of('s6');
  out.push(`${label}: S5 mean ${f3(mean(a))}, median ${f3(median(a))}, ${f3(Math.min(...a))} to ${f3(Math.max(...a))} (${a.length} rounds); S6 mean ${f3(mean(b))}, median ${f3(median(b))}, ${f3(Math.min(...b))} to ${f3(Math.max(...b))} (${b.length} rounds)`);
}
console.log(out.join('\n'));
