// The small server the client's conformance program calls (docs/ARCHITECTURE.md 18.3), from RS0's experiment 8.
// Node.js, no packages.
//
//   node server.mjs <the browser program's main.js> <server.p12> <server.pem>
//
//   47811  origin A: the service, and the page of the browser run (/page.html, /main.js)
//   47812  origin B: the same service as another origin, with the answers a browser asks of one (CORS)
//   47813  origin A's service over TLS, with the certificate of server.p12
//   47814  an HTTP proxy that answers itself, with the address it was asked for (A-RS3)
//
// The service keeps no state between requests, so that one run of it serves every host of the check.

import http from 'node:http';
import https from 'node:https';
import fs from 'node:fs';

const [, , mainJs, pfxFile, pemFile] = process.argv;
const A = 47811, B = 47812, TLS = 47813, PROXY = 47814;

const posts = [
  { id: '1', title: 'First', tags: ['scala', 'rest'], version: 1 },
  { id: '2', title: 'Second', tags: ['scala'], version: 4 },
  { id: '3', title: 'Third', tags: [], version: 2 },
];

function send(res, status, headers, body) {
  res.writeHead(status, headers);
  res.end(body);
}
const json = (res, status, value, extra = {}) => send(res, status, { 'Content-Type': 'application/json', ...extra }, JSON.stringify(value));
const problem = (res, status, title, detail) =>
  send(res, status, { 'Content-Type': 'application/problem+json' }, JSON.stringify({ type: 'about:blank', title, status, detail }));

function readBody(req) {
  return new Promise(resolve => {
    const chunks = [];
    req.on('data', c => chunks.push(c));
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
  });
}

async function service(req, res, origin) {
  const url = new URL(req.url, 'http://127.0.0.1');
  const path = url.pathname;
  const body = await readBody(req);

  if (origin === 'B') {
    // What a browser asks of another origin. /service/no-cors answers without it.
    if (path !== '/service/no-cors') {
      res.setHeader('Access-Control-Allow-Origin', '*');
      res.setHeader('Access-Control-Expose-Headers', 'X-Visible');
    }
    if (req.method === 'OPTIONS') {
      res.setHeader('Access-Control-Allow-Methods', 'GET, POST, PUT, DELETE');
      res.setHeader('Access-Control-Allow-Headers', req.headers['access-control-request-headers'] ?? '');
      return send(res, 204, {}, '');
    }
  }

  if (path === '/page.html') return send(res, 200, { 'Content-Type': 'text/html' }, '<!doctype html><meta charset="utf-8"><title>scala-ee-jax-rs client conformance</title><script src="/main.js"></script>');
  if (path === '/main.js') return send(res, 200, { 'Content-Type': 'text/javascript' }, fs.readFileSync(mainJs));
  if (path === '/tls/cert.pem') return send(res, 200, { 'Content-Type': 'text/plain' }, fs.readFileSync(pemFile));
  if (path === '/favicon.ico') return send(res, 204, {}, '');

  if (path === '/service/posts' && req.method === 'GET') {
    const tag = url.searchParams.get('tag');
    const limit = url.searchParams.get('limit');
    let found = posts.filter(p => !tag || p.tags.includes(tag));
    if (limit) found = found.slice(0, Number(limit));
    return json(res, 200, found);
  }
  const post = /^\/service\/posts\/([^/]+)$/.exec(path);
  if (post) {
    const id = decodeURIComponent(post[1]);
    if (id === 'none') return send(res, 204, {}, '');
    const found = posts.find(p => p.id === id);
    if (!found) return problem(res, 404, 'Not Found', `no post ${id}`);
    if (req.method === 'GET') return json(res, 200, found);
    if (req.method === 'DELETE') return send(res, 204, {}, '');
    if (req.method === 'PUT') {
      const sent = JSON.parse(body);
      if (sent.version !== found.version) return problem(res, 409, 'Conflict', `version ${sent.version}, expected ${found.version}`);
      return json(res, 200, { ...found, ...sent, id, version: found.version + 1 });
    }
  }
  if (path === '/service/echo' || path.startsWith('/service/echo;')) {
    return json(res, 200, { origin, method: req.method, path, query: url.search, headers: req.headers, body }, { 'X-Visible': 'yes', 'X-Hidden': 'yes' });
  }
  if (path === '/service/paths' || path.startsWith('/service/paths/') || path.startsWith('/service/paths;')) {
    return json(res, 200, { path, query: url.search });
  }
  if (path === '/service/slow') {
    const timer = setTimeout(() => send(res, 200, { 'Content-Type': 'text/plain' }, 'slow'), Number(url.searchParams.get('ms') ?? '1000'));
    res.on('close', () => clearTimeout(timer));
    return;
  }
  const status = /^\/service\/status\/([0-9]+)$/.exec(path);
  if (status) return problem(res, Number(status[1]), 'Status', `status ${status[1]}`);
  if (path === '/service/redirect-out') return send(res, 302, { Location: `http://127.0.0.1:${B}/service/echo` }, '');
  if (path === '/service/redirect-in') return send(res, 302, { Location: '/service/echo' }, '');
  if (path === '/service/login') return send(res, 200, { 'Content-Type': 'text/plain', 'Set-Cookie': 'sid=s1; Path=/' }, 'in');
  if (path === '/service/no-cors') return send(res, 200, { 'Content-Type': 'text/plain' }, 'no cors');
  // A-RS3: a body of n bytes, with Content-Length or in chunks without it; one that arrives in parts; links.
  if (path === '/service/big') {
    const n = Number(url.searchParams.get('n') ?? '0');
    const text = 'x'.repeat(n);
    if (url.searchParams.get('chunked') !== '1') return send(res, 200, { 'Content-Type': 'text/plain', 'Content-Length': String(n) }, text);
    res.writeHead(200, { 'Content-Type': 'text/plain' });
    for (let i = 0; i < n; i += 500) res.write(text.slice(i, i + 500));
    return res.end();
  }
  if (path === '/service/drip') {
    const parts = Number(url.searchParams.get('parts') ?? '3'), ms = Number(url.searchParams.get('ms') ?? '200');
    res.writeHead(200, { 'Content-Type': 'text/plain' });
    let i = 0;
    const next = () => {
      i += 1;
      res.write(`part ${i}\n`);
      if (i < parts) timer = setTimeout(next, ms); else res.end();
    };
    let timer = null;
    res.on('close', () => clearTimeout(timer));
    return next();
  }
  // 1.2 (11.8): events 1 to `until`, `ms` apart. A connection without `Last-Event-ID` breaks off after `cut` of them; one
  // with it goes on after that event and ends well. `silent`: after the first event nothing, on a connection left open.
  if (path === '/service/events') {
    const number = (name, or) => Number(url.searchParams.get(name) ?? or);
    const last = req.headers['last-event-id'], until = number('until', 3), cut = number('cut', 0), ms = number('ms', 10);
    res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache' });
    let i = Number(last ?? '0'), timer = null;
    res.on('close', () => clearTimeout(timer));
    res.write(`: silence at most ${number('silence', 15000)}\n\nretry: 50\n\n`);
    const next = () => {
      i += 1;
      const data = url.searchParams.get('text') === '1' ? `event ${i} for ${req.headers['x-token'] ?? 'nobody'}\nafter ${last ?? 'none'}` : JSON.stringify({ ...posts[0], id: String(i) }, null, 1);
      res.write(`id: ${i}\ndata: ${data.replaceAll('\n', '\ndata: ')}\n\n`);
      if (last === undefined && i === cut) return (timer = setTimeout(() => res.destroy(), 100));
      if (last === undefined && url.searchParams.get('silent') === '1') return;
      if (i < until) timer = setTimeout(next, ms); else res.end();
    };
    timer = setTimeout(next, ms);
    return;
  }
  if (path === '/service/links') {
    const link = `<http://127.0.0.1:${A}/service/posts?limit=1>; rel="next"; title="Next, then more", <http://127.0.0.1:${A}/service/echo>; rel="echo"; type="application/json"`;
    return send(res, 200, { 'Content-Type': 'text/plain', Link: link }, 'links');
  }
  return problem(res, 404, 'Not Found', `no resource for ${path}`);
}

const handler = origin => (req, res) => service(req, res, origin).catch(e => send(res, 500, { 'Content-Type': 'text/plain' }, String(e)));

http.createServer(handler('A')).listen(A, '127.0.0.1');
http.createServer(handler('B')).listen(B, '127.0.0.1');
https.createServer({ pfx: fs.readFileSync(pfxFile), passphrase: 'changeit' }, handler('A')).listen(TLS, '127.0.0.1');
http.createServer((req, res) => json(res, 200, { proxied: req.url, host: req.headers.host ?? '-' })).listen(PROXY, '127.0.0.1');
