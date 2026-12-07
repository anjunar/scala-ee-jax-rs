// RS0, experiment 6: what encoding about a kilobyte of ASCII (1054 characters, a JSON object) as UTF-8 costs on
// Node.js with the platform's encoders, for comparison with Scala.js's String.getBytes(UTF_8), which takes 4.8 µs of
// a request in exp6/profile.mjs's profile.
//
//   node exp6/encode.mjs
const s = '{' + '"k":"' + 'x'.repeat(1043) + '"}'.padEnd(5, ' ');
const text = s.slice(0, 1055);
const enc = new TextEncoder();
function time(label, f) {
  for (let i = 0; i < 200000; i++) f();
  const n = 1000000;
  const t0 = process.hrtime.bigint();
  let sink = 0;
  for (let i = 0; i < n; i++) sink += f().length;
  const ns = Number(process.hrtime.bigint() - t0) / n;
  console.log(`${label.padEnd(60)} ${(ns / 1000).toFixed(3)} µs  (${sink % 7})`);
}
console.log(`node ${process.version}, ${text.length} characters`);
time('TextEncoder.encode', () => enc.encode(text));
time('Buffer.from(s, "utf8")', () => Buffer.from(text, 'utf8'));
time('TextEncoder.encodeInto a reused Uint8Array', (() => { const u = new Uint8Array(4096); return () => u.subarray(0, enc.encodeInto(text, u).written); })());
time('TextEncoder.encode, then copied into a new Int8Array', () => { const u = enc.encode(text); const a = new Int8Array(u.length); a.set(new Int8Array(u.buffer, u.byteOffset, u.length)); return a; });
time('a loop of charCodeAt into a new Int8Array (ASCII only)', () => { const a = new Int8Array(text.length); for (let i = 0; i < text.length; i++) a[i] = text.charCodeAt(i); return a; });
