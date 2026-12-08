// RS6: the code at lines of the linked program that a CPU profile names (0-based, as V8 counts), with the nearest
// enclosing definition above, for anonymous functions in bench/profile-diff.mjs's list.
//   node bench/profile-lines.mjs <main.js> <line> [line...]
import { readFileSync } from 'node:fs';
const [file, ...lines] = process.argv.slice(2);
const text = readFileSync(file, 'utf8').split('\n');
for (const l of lines.map(Number)) {
  let k = l;
  while (k > 0 && !/^(function |[$A-Za-z_][\w$]*\.prototype\.[\w$]+ = function|var \$|const \$|class )/.test(text[k])) k--;
  console.log(`== ${l}: ${text[l].trim().slice(0, 140)}\n   in ${k}: ${text[k].trim().slice(0, 160)}`);
}
