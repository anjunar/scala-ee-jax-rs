// RS4's servletCheck (docs/rs4/report.md): the requests whose answer depends on the floor, sent as raw bytes to the
// server of servlet-tests (SeBootstrap, the REST servlet under /api), on a connection each with `Connection: close`.
// One section per scenario, in the form of the conformance logs; then the end of the server's standard input stops it.
// Adapted from RS0's exp6/probe.mjs.
//
//   node servlet-tests/probe.mjs <server command> [arguments...]
//
// A response is printed as its status code, the headers that tell the floors apart (not Date or Server), and its body:
// in full up to 160 bytes, else its length and FNV-1a hash. For HEAD the bytes after the head are counted: there must
// be none. A response that ends before its declared or chunked end says so.
import net from 'node:net';
import { spawn } from 'node:child_process';

const command = process.argv.slice(2);
if (command.length === 0) throw new Error('usage: node servlet-tests/probe.mjs <server command> [arguments...]');

const uuid = '3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f';
const shown = ['content-type', 'content-length', 'transfer-encoding', 'x-content-type-options', 'allow', 'location'];

function fnv(bytes) {
  let h = 0x811c9dc5;
  for (const b of bytes) h = Math.imul(h ^ b, 16777619) >>> 0;
  return h.toString(16).padStart(8, '0');
}

function start(extra = []) {
  return new Promise((resolve, reject) => {
    const child = spawn(command[0], [...command.slice(1), ...extra], { stdio: ['pipe', 'pipe', 'pipe'] });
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

let { child, port, stderr } = await start();

async function probe(method, path, options = {}) {
  const result = await exchange(port, request(method, path, options), options.halfClose === true);
  const lines = show(`${method} ${path}${options.note ? ` (${options.note})` : ''}`, result, method === 'HEAD');
  const r = parse(result.bytes, method === 'HEAD');
  if (r && method !== 'HEAD') {
    const chunked = (r.headers.get('transfer-encoding') || '').toLowerCase().includes('chunked');
    const complete = chunked ? result.bytes.includes(Buffer.from('\r\n0\r\n\r\n', 'latin1')) : !r.headers.has('content-length') || r.body.length === Number(r.headers.get('content-length'));
    if (!complete) lines.push('  the response ended before its end: incomplete');
  }
  return lines;
}

/** A stream of events (since 1.2): the head and the events as they come, a comment as `:`, with `...` where at least 60 ms
  * passed since the event before; `leave` closes the connection after so many events, `pause` reads nothing for so many
  * milliseconds. Then how the response ended.
  */
function follow(path, { leave = 0, pause = 0, within = 3000, meanwhile = null } = {}) {
  return new Promise((resolve) => {
    const seen = [];
    let head = null, text = '', last = Date.now(), error = null, length = 0, ending = 'left open after 3 s';
    const socket = net.connect({ port, host: '127.0.0.1' }, () => socket.write(request('GET', path, { headers: { Accept: 'text/event-stream' } })));
    const finish = (how) => {
      clearTimeout(timer);
      socket.destroy();
      const beats = seen.filter((e) => e === ':').length;
      const events = seen.filter((e) => e !== ':');
      resolve([`GET ${path}: ${head}`, `  ${length > 5000 ? `${length > 1000000 ? 'more' : 'less'} than a megabyte of events` : events.join(' | ')}`, `  comments ${beats > 0 ? 'came' : '-'}; ${how}${error ? ` (${error})` : ''}`]);
    };
    const timer = setTimeout(() => finish(ending), within);
    if (pause > 0) socket.pause(), setTimeout(() => socket.resume(), pause);
    let raw = Buffer.alloc(0), complete = false;
    socket.on('data', (d) => {
      raw = Buffer.concat([raw, d]);
      if (head === null) {
        const end = raw.indexOf('\r\n\r\n');
        if (end < 0) return;
        const r = parse(raw.subarray(0, end + 4), true);
        head = [r.status, ...['content-type', 'cache-control', 'x-accel-buffering', 'transfer-encoding', 'content-length'].filter((h) => r.headers.has(h)).map((h) => `${h}=${r.headers.get(h)}`)].join(' ');
        raw = raw.subarray(end + 4);
        if (meanwhile) meanwhile();
      }
      for (;;) {
        const nl = raw.indexOf('\r\n');
        if (nl < 0) break;
        const size = parseInt(raw.subarray(0, nl).toString('latin1'), 16);
        if (raw.length < nl + 2 + size + 2) break;
        if (size === 0) { complete = true; break; }
        length += size;
        text += raw.subarray(nl + 2, nl + 2 + size).toString('utf8');
        raw = raw.subarray(nl + 2 + size + 2);
      }
      for (let i = text.indexOf('\n\n'); i >= 0; i = text.indexOf('\n\n')) {
        const event = text.slice(0, i).replaceAll('\n', ' / ');
        text = text.slice(i + 2);
        const now = Date.now();
        if (event === ':') { seen.push(':'); continue; }
        seen.push(`${seen.length > 0 && now - last >= 60 ? '... ' : ''}${event}`);
        last = now;
        if (leave > 0 && seen.filter((e) => e !== ':').length === leave + 1) return finish('the client left');
      }
    });
    socket.on('error', (e) => { error = e.code || e.message; });
    socket.on('close', () => finish(complete ? 'the response ended' : 'the response was cut'));
  });
}

const large = Buffer.alloc(100 * 1024, 0x61);
const medium = Buffer.alloc(40 * 1024, 0x62);

const scenarios = [
  ['servlet-request', [
    ['GET', '/api/echo/x'],
    ['GET', '/api/echo/a%2Bb;m=1'],
    ['GET', '/api/echo/%c3%a4'],
    ['GET', '/api/echo?q=a%20b+c', { headers: { 'X-Two': 'one', 'Accept-Language': 'de-CH, en;q=0.5' } }],
    ['GET', '/api/echo'],
    ['HEAD', '/api/echo/x'],
    ['GET', '/api/security'],
    ['GET', '/api/security', { headers: { 'X-User': 'alice' }, note: 'alice, an admin' }],
    ['GET', '/api/security', { headers: { 'X-User': 'bob' }, note: 'bob' }],
    ['GET', '/api/security', { headers: { 'X-User': 'carol' }, note: 'carol, a principal of the application' }],
    ['GET', '/api/no/such'],
    ['DELETE', '/api/echo/x'],
  ]],
  ['servlet-prefix', [
    ['GET', '/a%70i/echo/x', { note: 'the prefix escaped' }],
    ['GET', '/API/echo/x'],
    ['GET', '/api'],
    ['GET', '/api/'],
  ]],
  // RS7: Servlet's parser review, F-4 and F-2, through the REST servlet: a container filter on /api/admin/* answers 403
  // (Main); a dot or empty segment with parameters, or `..` after an empty segment, is the container's 400; what passes
  // the filter is matched by this layer's canonical path (DR-39).
  ['servlet-path', [
    ['GET', '/api/admin/users'],
    ['GET', '/api/admin;x/users'],
    ['GET', '/api/admin;x=1;y=2/users'],
    ['GET', '/api//admin/users'],
    ['GET', '/api/admin//users'],
    ['GET', '/api/x/../admin/users'],
    ['GET', '/api/x;p/../admin/users'],
    ['GET', '/api/%61dmin/users'],
    ['GET', '/api;x/admin/users', { note: 'parameters on the prefix' }],
    ['GET', '/api/admin/..;/users'],
    ['GET', '/api/x/..;/admin/users'],
    ['GET', '/api/admin%3Bx/users', { note: 'an encoded semicolon is part of the name' }],
    ['GET', '/api/ADMIN/users'],
    ['GET', '/api/bob/users'],
    ['GET', '/api/bob;m=1/users'],
    ['GET', '/api;x/echo/y', { note: 'parameters on the prefix' }],
    ['GET', '/api//echo/y'],
    ['GET', '/api///evil.example/users', { note: 'a leading empty segment stays below the base' }],
  ]],
  ['servlet-bodies', [
    ['POST', '/api/echo', { headers: { 'Content-Type': 'text/plain' }, body: 'hello' }],
    ['POST', '/api/echo', { headers: { 'Content-Type': 'text/plain' }, body: 'hello in two chunks', chunked: true, note: 'chunked' }],
    ['POST', '/api/echo', { headers: { 'Content-Type': 'text/plain' }, body: medium, note: '40 KiB' }],
    ['POST', '/api/echo', { headers: { 'Content-Type': 'text/plain' }, body: large, note: '100 KiB, above the limit of 64 KiB' }],
    ['POST', '/api/echo', { headers: { 'Content-Type': 'text/plain' }, body: large, chunked: true, note: '100 KiB chunked, above the limit' }],
    ['POST', '/api/echo', { headers: { 'Content-Type': 'text/plain' }, body: '', note: 'an empty body' }],
    ['POST', '/api/upload', { headers: { 'Content-Type': 'application/octet-stream' }, body: medium, note: 'read as a stream, where a request may block' }],
  ]],
  ['servlet-waiting', [
    ['GET', '/api/wait/future/0'],
    ['GET', '/api/wait/future/30'],
    ['GET', '/api/wait/suspended/30'],
    ['GET', '/api/wait/timeout/50'],
    ['GET', '/api/wait/handled/50'],
    ['GET', '/api/wait/failed/30'],
    ['GET', '/api/wait/disconnect', { halfClose: true, note: 'the client goes away' }],
    ['GET', '/api/wait/gone'],
  ]],
  ['servlet-streams', [
    ['GET', '/api/streams/small'],
    ['GET', '/api/streams/large'],
    ['HEAD', '/api/streams/large'],
    ['GET', '/api/streams/fails-early'],
    ['GET', '/api/streams/fails-late'],
    ['GET', '/api/streams-later'],
  ]],
  // F-ORS-1 (1.1): the request's properties are the servlet request's attributes. A servlet filter on /api/properties
  // sets t.servlet and t.doomed; the REST filter reads t.servlet, sets t.rest, removes t.doomed, sets t.nulled and sets
  // it to null; the writer interceptor sets t.interceptor and lists the properties. /api/heard answers what the
  // attribute listener heard (+ added, ~ replaced, - removed) and what the servlet filter saw after the chain.
  ['servlet-properties', [
    ['GET', '/api/properties'],
    ['GET', '/api/heard'],
  ]],
];

const out = [];
for (const [name, requests] of scenarios) {
  out.push(`=== ${name}`);
  for (const [method, path, options] of requests) out.push(...await probe(method, path, options));
}
// Since 1.2: streams of events (8.6), each event sent when it comes; the comments that keep a quiet one alive, at least
// one in 400 ms here; a stream whose source fails; a client that leaves, which closes the source, also where the stream
// is quiet; a client that reads nothing, whose stream is cut once 1024 events wait; the server stopped below a stream.
out.push('=== servlet-events');
const heard = async () => out.push(...await probe('GET', '/api/wait/gone'));
out.push(...await follow('/api/events/ending/3/100'));
out.push(...await follow('/api/events/ending/1/0'));
out.push(...await probe('HEAD', '/api/events/ending/3/100'));
out.push(...await follow('/api/events/failing/2/100'));
await heard();
out.push(...await follow('/api/events/open/1/100', { within: 1500 }));
out.push(...await follow('/api/events/open/1000/20', { leave: 2 }));
await heard();
out.push(...await follow('/api/events/open/1/10', { leave: 1 }));
await new Promise((resolve) => setTimeout(resolve, 500));
await heard();
out.push(...await follow('/api/events/flood/4000', { pause: 6000, within: 15000 }));
await heard();
const before = Date.now();
const exited = new Promise((resolve) => child.on('exit', (code) => resolve(`the server ended with ${code}, ${Date.now() - before < 5000 ? 'within 5 s' : `after ${Date.now() - before} ms`}`)));
out.push(...await follow('/api/events/open/2/10', { within: 20000, meanwhile: () => setTimeout(() => child.stdin.end(), 100) }));
out.push(`the server is stopped below the stream: ${await exited}`);
const errors = [stderr().trim()];

// RS6: Servlet's answers to XR-RS1 points 5 and 6 (its S7), on a second server started with `--allow`, which turns on
// ServerOptions.AllowEncodedSlash and ServerOptions.AllowHalfOpen.
({ child, port, stderr } = await start(['--allow']));
out.push('=== servlet-options');
for (const [method, path, options] of [
  ['GET', '/api/echo/a%2Fb', { note: 'an encoded slash in a path parameter' }],
  ['GET', '/api/echo/a%2fb%20c', { note: 'in lower case, with a space' }],
  ['GET', '/api/wait/future/30', { halfClose: true, note: 'the client half-closes, the request waits' }],
  ['GET', '/api/echo/x', { halfClose: true, note: 'the client half-closes' }],
]) out.push(...await probe(method, path, options));
child.stdin.end();
errors.push(stderr().trim());
console.log(out.join('\n'));
const err = errors.filter((e) => e).join('\n');
if (err) console.error(err);
