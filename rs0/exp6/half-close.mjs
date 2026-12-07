// RS0, experiment 6, without Servlet: does node:http answer a request whose client ended its side of the connection
// (FIN) right after sending it, when the answer comes 30 ms later? Once with node:http's default, once with
// `server.httpAllowHalfOpen = true`.
//
//   node exp6/half-close.mjs

import http from 'node:http';
import net from 'node:net';

async function trial(allowHalfOpen) {
  const server = http.createServer((req, res) => {
    req.resume();
    setTimeout(() => { res.setHeader('Content-Length', '2'); res.end('ok'); }, 30);
  });
  if (allowHalfOpen) server.httpAllowHalfOpen = true;
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  const bytes = await new Promise((resolve) => {
    const chunks = [];
    const s = net.connect({ port, host: '127.0.0.1' }, () => s.end('GET / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n'));
    s.on('data', (d) => chunks.push(d));
    s.on('close', () => resolve(Buffer.concat(chunks)));
    setTimeout(() => s.destroy(), 2000);
  });
  server.close();
  console.log(`httpAllowHalfOpen=${allowHalfOpen}: ${bytes.length} bytes${bytes.length ? ', ' + bytes.toString('latin1').split('\r\n')[0] : ''}`);
}

console.log(`node ${process.version}`);
await trial(false);
await trial(true);
