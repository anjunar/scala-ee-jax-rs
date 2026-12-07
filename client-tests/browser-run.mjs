// The client's conformance program in a headless browser (docs/ARCHITECTURE.md 18.3, A-RS11).
//
//   node browser-run.mjs <directory that holds node_modules/playwright> [url]
//
// Opens the page that client-tests/server.mjs serves, prints what the program logs to the console, and ends when the program
// prints its last line, `done`. Playwright is not a dependency of this project: the run uses the installation of
// scalajs-ui, which sits beside this repository, as that project's own browser suite does.

import { createRequire } from 'node:module';
import path from 'node:path';

const [, , playwrightHome, url = 'http://127.0.0.1:47811/page.html'] = process.argv;
const require = createRequire(path.join(playwrightHome, 'package.json'));
const { chromium } = require('playwright');

const browser = await chromium.launch();
const page = await browser.newPage();
let finished;
const done = new Promise(resolve => (finished = resolve));
page.on('console', message => {
  // The browser's own complaints (a failed request, a refused header) go to stderr: they are not the program's log.
  if (message.type() !== 'log') return process.stderr.write(`[${message.type()}] ${message.text()}\n`);
  const text = message.text();
  process.stdout.write(text + '\n');
  if (text === 'done') finished();
});
page.on('pageerror', error => {
  process.stdout.write(`FAIL page error: ${error.message}\n`);
  finished();
});
const timeout = setTimeout(() => {
  process.stdout.write('FAIL the program did not end within 60 s\n');
  finished();
}, 60000);
await page.goto(url);
await done;
clearTimeout(timeout);
await browser.close();
