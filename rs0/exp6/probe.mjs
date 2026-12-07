// RS0, experiment 6: the requests whose answer depends on the floor, sent as raw bytes to a server that a command
// starts. The server prints `READY <port>` (or `listening <port>`); this script sends each request on a connection of
// its own with `Connection: close`, prints one section per scenario in the form of the conformance logs, then stops the
// server with `GET /shutdown` and the end of its standard input. The client keeps its side of the connection open until
// the server closes it, as browsers and curl do; the scenario exp6-half-close ends it right after the request instead.
//
//   node exp6/probe.mjs <server command> [arguments...]
//
// A response is printed as its status code, the headers that tell the floors apart (not Date or Server), and its body:
// in full up to 160 bytes, else its length and FNV-1a hash. For HEAD the bytes after the head are counted: there must
// be none.

import net from 'node:net';
import { spawn } from 'node:child_process';

const command = process.argv.slice(2);
if (command.length === 0) throw new Error('usage: node exp6/probe.mjs <server command> [arguments...]');

const uuid = '3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f';
const shown = ['content-type', 'content-length', 'transfer-encoding', 'x-content-type-options', 'allow', 'location'];

function fnv(bytes) {
  let h = 0x811c9dc5;
  for (const b of bytes) h = Math.imul(h ^ b, 16777619) >>> 0;
  return h.toString(16).padStart(8, '0');
}

function start() {
  return new Promise((resolve, reject) => {
    const child = spawn(command[0], command.slice(1), { stdio: ['pipe', 'pipe', 'pipe'] });
    let out = '', err = '', done = false;
    const timer = setTimeout(() => { if (!done) { done = true; child.kill(); reject(new Error(`no READY line within 60 s: ${out}${err}`)); } }, 60000);
    child.stdout.on('data', (d) => {
      out += d.toString();
      const m = /(?:READY|listening) (\d+)/.exec(out);
      if (m && !done) { done = true; clearTimeout(timer); resolve({ child, port: Number(m[1]), stderr: () => err }); }
    });
    child.stderr.on('data', (d) => { err += d.toString(); });
    child.on('exit', (code) => { if (!done) { done = true; clearTimeout(timer); reject(new Error(`exited with ${code} before READY: ${out}${err}`)); } });
  });
}

/** One request on a connection of its own; resolves with the bytes received until the server closes or 3 s pass. With
  * `halfClose` the client ends its side of the connection (FIN) right after the request. */
function exchange(port, raw, halfClose = false) {
  return new Promise((resolve) => {
    const chunks = [];
    let error = null;
    const socket = net.connect({ port, host: '127.0.0.1' }, () => (halfClose ? socket.end(raw) : socket.write(raw)));
    const finish = (how) => { clearTimeout(timer); socket.destroy(); resolve({ bytes: Buffer.concat(chunks), error, how }); };
    const timer = setTimeout(() => finish('open'), 3000);
    socket.on('data', (d) => chunks.push(d));
    socket.on('error', (e) => { error = e.code || e.message; });
    socket.on('close', () => finish('closed'));
  });
}

function parse(bytes, head) {
  const end = bytes.indexOf('\r\n\r\n');
  if (end < 0) return null;
  const lines = bytes.subarray(0, end).toString('latin1').split('\r\n');
  const status = lines[0].split(' ')[1];
  const headers = new Map();
  for (const l of lines.slice(1)) {
    const i = l.indexOf(':');
    const name = l.slice(0, i).trim().toLowerCase();
    const value = l.slice(i + 1).trim();
    headers.set(name, headers.has(name) ? `${headers.get(name)}, ${value}` : value);
  }
  let rest = bytes.subarray(end + 4);
  let body = rest, extra = 0;
  if (head) { body = Buffer.alloc(0); extra = rest.length; }
  else if ((headers.get('transfer-encoding') || '').toLowerCase().includes('chunked')) {
    const parts = [];
    let at = 0;
    for (;;) {
      const nl = rest.indexOf('\r\n', at);
      if (nl < 0) break;
      const size = parseInt(rest.subarray(at, nl).toString('latin1').split(';')[0], 16);
      if (!(size > 0)) break;
      parts.push(rest.subarray(nl + 2, nl + 2 + size));
      at = nl + 2 + size + 2;
    }
    body = Buffer.concat(parts);
  } else if (headers.has('content-length')) {
    const n = Number(headers.get('content-length'));
    extra = Math.max(0, rest.length - n);
    body = rest.subarray(0, n);
  }
  return { status, headers, body, extra };
}

function show(label, result, head) {
  const r = parse(result.bytes, head);
  if (!r) return [`${label}: no response${result.error ? ` (${result.error})` : ''}, ${result.bytes.length} bytes, ${result.how === 'open' ? 'the connection still open after 3 s' : 'the connection closed by the server'}`];
  const hs = shown.filter((h) => r.headers.has(h)).map((h) => `${h}=${r.headers.get(h)}`);
  const text = r.body.toString('utf8');
  const printable = r.body.length <= 160 && /^[\x20-\x7e -￿]*$/.test(text);
  const body = r.body.length === 0 ? 'no body' : printable ? `body ${text}` : `body ${r.body.length} bytes fnv1a ${fnv(r.body)}`;
  const out = [`${label}: ${r.status} ${hs.join(' ')}`.trimEnd(), `  ${body}`];
  if (head || r.extra > 0) out.push(`  bytes after the response: ${r.extra}`);
  return out;
}

function request(method, path, { headers = {}, body = null, chunked = false } = {}) {
  const b = body === null ? null : Buffer.isBuffer(body) ? body : Buffer.from(body, 'utf8');
  const lines = [`${method} ${path} HTTP/1.1`, 'Host: localhost', 'Connection: close'];
  for (const [n, v] of Object.entries(headers)) lines.push(`${n}: ${v}`);
  if (b && chunked) lines.push('Transfer-Encoding: chunked');
  else if (b) lines.push(`Content-Length: ${b.length}`);
  const head = Buffer.from(lines.join('\r\n') + '\r\n\r\n', 'latin1');
  if (!b) return head;
  if (!chunked) return Buffer.concat([head, b]);
  // Two chunks, split in the middle, and the last chunk.
  const chunk = (part) => Buffer.concat([Buffer.from(part.length.toString(16) + '\r\n', 'latin1'), part, Buffer.from('\r\n', 'latin1')]);
  const half = b.length >> 1;
  return Buffer.concat([head, chunk(b.subarray(0, half)), chunk(b.subarray(half)), Buffer.from('0\r\n\r\n', 'latin1')]);
}

const { child, port, stderr } = await start();

async function probe(label, method, path, options = {}) {
  const result = await exchange(port, request(method, path, options), options.halfClose === true);
  return show(`${method} ${path}${options.note ? ` (${options.note})` : ''}`, result, method === 'HEAD');
}

const posted = await exchange(port, request('GET', `/api/posts/${uuid}`));
const document = parse(posted.bytes, false)?.body ?? Buffer.from('{}');

const scenarios = [
  ['exp6-entity', [
    ['GET', `/api/posts/${uuid}`],
    ['GET', `/api/posts/${uuid}/raw`],
    ['GET', `/bare/posts/${uuid}`],
    ['GET', `/api/posts/${uuid}?unused=1`],
  ]],
  ['exp6-methods', [
    ['GET', '/api/posts/not-a-uuid'],
    ['DELETE', `/api/posts/${uuid}`],
    ['PUT', `/api/posts/${uuid}`, { headers: { 'Content-Type': 'application/json' }, body: '{}' }],
    ['HEAD', `/api/posts/${uuid}`],
    ['GET', `/api/posts/${uuid}`, { headers: { Accept: 'text/html' }, note: 'Accept: text/html' }],
    ['GET', '/api/no/such'],
  ]],
  ['exp6-bodies', [
    ['POST', '/api/posts', { headers: { 'Content-Type': 'application/json' }, body: document, note: 'the entity of GET' }],
    ['POST', '/api/posts', { headers: { 'Content-Type': 'application/json' }, body: document, chunked: true, note: 'the entity of GET, chunked' }],
    ['POST', '/api/posts', { headers: { 'Content-Type': 'text/plain' }, body: 'text', note: 'text/plain' }],
    ['POST', '/api/posts', { headers: { 'Content-Type': 'application/json' }, body: '', note: 'an empty body' }],
    ['POST', '/api/posts', { headers: { 'Content-Type': 'application/json' }, body: Buffer.alloc(100 * 1024, 0x20), note: '100 KiB of spaces' }],
  ]],
  ['exp6-async', [
    ['GET', '/api/async/30'],
    ['GET', '/api/async/0'],
  ]],
  ['exp6-root-and-parameters', [
    ['GET', '/api'],
    ['GET', '/api/'],
    ['GET', '/api/lang?q=a%20b+c', { headers: { 'Accept-Language': 'de-CH, en;q=0.5' } }],
    ['GET', '/api/lang?q=a%2Bb'],
  ]],
  ['exp6-c36-dots', [
    ['GET', '/api/n/x'],
    ['GET', '/api/n/./x'],
    ['GET', '/api/n/../n/x'],
    ['GET', '/api/./n/x'],
    ['GET', '/api/n/x/'],
  ]],
  ['exp6-c36-escapes', [
    ['GET', '/api/n/%78'],
    ['GET', '/api/p/%c3%a4'],
    ['GET', '/api/p/%C3%A4'],
    ['GET', '/api/p/a%2Fb'],
    ['GET', '/api/p/a%2fb'],
    ['GET', '/api/p/a%20b'],
    ['GET', '/api/p/a+b'],
    ['GET', '/api/p/%7e'],
    ['GET', '/api/p/%zz'],
  ]],
  // Differs by floor, as its first line says: the client ends its side of the connection right after the request.
  ['exp6-half-close', [
    ['GET', '/api/async/30', { halfClose: true, note: 'the client ends its side after the request' }],
    ['GET', '/api/async/0', { halfClose: true, note: 'the client ends its side after the request' }],
  ], true],
  ['exp6-prefix', [
    ['GET', '/a%70i/n/x'],
    ['GET', '/API/n/x'],
  ]],
];

const out = [];
for (const [name, requests, perPlatform] of scenarios) {
  out.push(`=== ${name}`);
  if (perPlatform) out.push('[per-platform]');
  for (const [method, path, options] of requests) out.push(...await probe(name, method, path, options));
}
console.log(out.join('\n'));

await exchange(port, request('GET', '/shutdown'));
child.stdin.end();
const exited = await new Promise((resolve) => {
  const t = setTimeout(() => resolve(false), 10000);
  child.on('exit', () => { clearTimeout(t); resolve(true); });
});
if (!exited) { child.kill(); console.error('the server did not stop; killed'); }
const err = stderr().trim();
if (err) console.error(err);
