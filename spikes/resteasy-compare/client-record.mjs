// CL2's comparison of proxies (docs/ARCHITECTURE.md 18.3; docs/rs6/report.md 2.2): the one server both clients call,
// RESTEasy's proxies (rc.client.ClientCompare) and this project's (spikes/client-compare). It writes what arrives on
// the wire, request by request: the method, the target as sent, every header with the case and order it came in, and
// the body. Node.js, no packages.
//
//   node client-record.mjs <port> <directory of the logs>
//
// A program announces itself with GET /__begin/<side> and each call with GET /__case/<name>; GET /__end writes
// <directory>/client-<side>.log; GET /__quit ends the server. The answers are what the traits' result types read, so
// that neither client fails on them; they are not compared.

import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';

const [, , portText, dir] = process.argv;
const port = Number(portText);

const post = { id: '1', title: 'First', tags: ['scala', 'rest'], version: 1 };

let side = null;
let label = '-';
let lines = [];

function show(bytes) {
  // Text as it is where it is printable UTF-8 without a control character, else the bytes in hex.
  const text = bytes.toString('utf8');
  const printable = Buffer.from(text, 'utf8').equals(bytes) && !/[\u0000-\u0008\u000b-\u001f\u007f]/.test(text);
  return printable ? text.replace(/\r/g, '\\r').replace(/\n/g, '\\n') : 'hex ' + bytes.toString('hex');
}

function answer(req, res, url) {
  const send = (status, type, body) => {
    res.writeHead(status, type ? { 'Content-Type': type } : {});
    res.end(body);
  };
  const p = url.pathname;
  if (p.startsWith('/service/posts')) {
    if (req.method === 'DELETE') return send(204, null, '');
    if (p === '/service/posts') return send(200, 'application/json', JSON.stringify([post]));
    return send(200, 'application/json', JSON.stringify(post));
  }
  if (p === '/service/echo') return send(200, 'application/json', '{"ok":true}');
  if (req.method === 'HEAD') return send(200, 'text/plain', '');
  return send(200, 'text/plain', 'ok');
}

const server = http.createServer((req, res) => {
  const chunks = [];
  req.on('data', c => chunks.push(c));
  req.on('end', () => {
    const url = new URL(req.url, 'http://127.0.0.1');
    const control = url.pathname.match(/^\/__(begin|case|end|quit)(?:\/(.*))?$/);
    if (control) {
      const [, what, arg] = control;
      if (what === 'begin') { side = decodeURIComponent(arg); label = '-'; lines = []; }
      if (what === 'case') { label = decodeURIComponent(arg); lines.push(`=== ${label}`); }
      if (what === 'end') {
        fs.mkdirSync(dir, { recursive: true });
        fs.writeFileSync(path.join(dir, `client-${side}.log`), lines.join('\n') + '\n');
      }
      res.writeHead(204);
      res.end();
      if (what === 'quit') server.close();
      return;
    }
    lines.push(`${req.method} ${req.url}`);
    for (let i = 0; i < req.rawHeaders.length; i += 2) lines.push(`  ${req.rawHeaders[i]}: ${req.rawHeaders[i + 1]}`);
    const body = Buffer.concat(chunks);
    lines.push(`  body ${body.length} bytes${body.length ? ': ' + show(body) : ''}`);
    answer(req, res, url);
  });
});
server.listen(port, '127.0.0.1', () => console.log(`client-record listening on ${port}`));
