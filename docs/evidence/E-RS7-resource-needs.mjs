// E-RS7: the application's resource classes sorted by what each needs of a REST layer, and the corpus of their
// templates for experiment 5 (matching).
// Usage: node E-RS7-resource-needs.mjs <anjunar-stack root> <out.txt> <corpus.json>
// Reads *.scala under the root outside node_modules, target, .git and the test folders. Changes nothing.
// The parser is E-RS1-jaxrs-survey.mjs's, shortened to resource classes.
import fs from 'node:fs';
import path from 'node:path';

const [root, outTxt, outJson] = process.argv.slice(2);
const skip = new Set(['node_modules', 'target', '.git', '.idea', '.bsp', '.metals', '.bloop', 'dist']);
const walk = (dir, acc) => {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    if (e.isDirectory()) { if (!skip.has(e.name)) walk(path.join(dir, e.name), acc); }
    else if (e.name.endsWith('.scala')) acc.push(path.join(dir, e.name));
  }
  return acc;
};
const rel = f => path.relative(root, f).split(path.sep).join('/');
const isTest = f => /\/src\/test\//.test(rel(f));
const files = walk(root, []).filter(f => !isTest(f));

const stripComments = src =>
  src.replace(/\/\*[\s\S]*?\*\//g, m => m.replace(/[^\n]/g, ' ')).replace(/(^|[^:"])\/\/[^\n]*/g, '$1');

// Declarations with the annotations (and their arguments) that precede them.
function parseDecls(src) {
  const decls = []; let i = 0; const n = src.length; let pending = [];
  const ident = /[A-Za-z_][\w]*/y;
  while (i < n) {
    const c = src[i];
    if (c === '"') {
      if (src.startsWith('"""', i)) { const j = src.indexOf('"""', i + 3); i = j < 0 ? n : j + 3; }
      else { let j = i + 1; while (j < n && src[j] !== '"' && src[j] !== '\n') { if (src[j] === '\\') j++; j++; } i = j + 1; }
      continue;
    }
    if (c === '@') {
      ident.lastIndex = i + 1; const m = ident.exec(src);
      if (m) {
        let j = i + 1 + m[0].length;
        while (src[j] === '.') { ident.lastIndex = j + 1; const m2 = ident.exec(src); if (!m2) break; j = j + 1 + m2[0].length; }
        const name = src.slice(i + 1, j).split('.').pop();
        let args = '';
        if (src[j] === '(') {
          let d = 0, k = j;
          for (; k < n; k++) {
            if (src[k] === '(') d++; else if (src[k] === ')') { d--; if (d === 0) break; }
            else if (src[k] === '"') { let q = k + 1; while (q < n && src[q] !== '"') { if (src[q] === '\\') q++; q++; } k = q; }
          }
          args = src.slice(j + 1, k); j = k + 1;
        }
        pending.push({ name, args }); i = j; continue;
      }
    }
    const kw = /^(def|class|object|trait|val|var|enum|case\s+class)\b/.exec(src.slice(i, i + 12));
    if (kw && (i === 0 || /[\s;{}(\]]/.test(src[i - 1]))) {
      const kind = kw[1].replace(/\s+/g, ' ');
      let j = i + kw[0].length; while (src[j] === ' ') j++;
      ident.lastIndex = j; const m = ident.exec(src);
      decls.push({ kind, name: m ? m[0] : '?', at: i, anns: pending }); pending = [];
      i = j + (m ? m[0].length : 0); continue;
    }
    if (!/\s/.test(c) && pending.length && !/^(override|final|private|protected|abstract|sealed|implicit|inline|transparent|open|lazy|given|case)\b/.test(src.slice(i, i + 12))) {
      if (c !== '(' && c !== ')' && c !== ',') pending = [];
    }
    i++;
  }
  return decls;
}

function readSignature(src, at) {
  const i = src.indexOf('(', at);
  if (i < 0) return { params: [], ret: '' };
  const head = src.slice(at, i);
  if (/[:=]/.test(head.replace(/^def\s+\S+/, ''))) {
    const m = /^def\s+[\w`]+(?:\[[^\]]*\])?\s*:\s*([^=]+?)\s*=/.exec(src.slice(at, at + 400));
    return { params: [], ret: m ? m[1].trim() : '' };
  }
  let k = i; const parts = [];
  while (src[k] === '(') {
    let d = 0; const s = k;
    for (; k < src.length; k++) { if (src[k] === '(' || src[k] === '[') d++; else if (src[k] === ')' || src[k] === ']') { d--; if (d === 0) break; } }
    parts.push(src.slice(s + 1, k)); k++;
    while (src[k] === ' ') k++;
  }
  let ret = '';
  if (src[k] === ':') {
    let j = k + 1, dd = 0;
    for (; j < src.length; j++) {
      const ch = src[j];
      if (ch === '[' || ch === '(') dd++; else if (ch === ']' || ch === ')') dd--;
      else if (dd === 0 && ch === '=' && src[j + 1] !== '>') break;
      else if (dd === 0 && (ch === '{' || ch === '\n')) break;
    }
    ret = src.slice(k + 1, j).trim();
  }
  const params = [];
  for (const p of parts) {
    let d = 0, s = 0;
    for (let x = 0; x < p.length; x++) {
      const c = p[x];
      if (c === '(' || c === '[' || c === '{') d++; else if (c === ')' || c === ']' || c === '}') d--;
      else if (c === ',' && d === 0) { params.push(p.slice(s, x)); s = x + 1; }
    }
    params.push(p.slice(s));
  }
  return { params: params.map(x => x.trim()).filter(Boolean), ret: ret.replace(/\s+/g, ' ') };
}

// Media types written as constants.
const constants = new Map([
  ['MediaType.APPLICATION_JSON', 'application/json'], ['MediaType.WILDCARD', '*/*'], ['MediaType.TEXT_PLAIN', 'text/plain'],
  ['MediaType.APPLICATION_OCTET_STREAM', 'application/octet-stream'], ['MediaType.APPLICATION_FORM_URLENCODED', 'application/x-www-form-urlencoded']
]);
for (const f of files) {
  const src = fs.readFileSync(f, 'utf8');
  const obj = /object\s+(\w+)/.exec(src);
  for (const m of src.matchAll(/val\s+(ContentType)\s*(?::\s*String\s*)?=\s*"([^"]+)"/g)) if (obj) constants.set(`${path.basename(f, '.scala')}.${m[1]}`, m[2]);
}
const mediaValues = args => {
  if (!args) return [];
  return [...args.matchAll(/"([^"]*)"|([A-Z]\w*\.[A-Z_a-z]\w*)/g)].map(m => m[1] ?? (constants.get(m[2]) ?? `?${m[2]}`));
};
const pathValue = args => { const m = /"([^"]*)"/.exec(args || ''); return m ? m[1] : (args ? `?${args}` : ''); };

const httpMethods = new Set(['GET', 'POST', 'PUT', 'DELETE', 'PATCH', 'HEAD', 'OPTIONS']);
const simpleTypes = new Set(['String', 'Int', 'Long', 'Boolean', 'JavaBoolean', 'Double', 'UUID', 'util.UUID', 'java.util.UUID', 'Short', 'Float', 'BigDecimal']);
const policies = new Set(['AdminOnly', 'Public', 'MembersOnly', 'Authenticated', 'OwnerOnly']);

const classes = [];
const clientTraits = [];   // a trait with @Path is a client interface (RESTEasy's proxies), not a resource class
for (const f of files) {
  const src = stripComments(fs.readFileSync(f, 'utf8'));
  if (!/import\s+jakarta\.ws\.rs/.test(src)) continue;
  let current = null;
  for (const d of parseDecls(src)) {
    if (['class', 'object', 'trait', 'case class'].includes(d.kind)) {
      const p = d.anns.find(a => a.name === 'Path');
      current = p ? {
        file: rel(f), cls: d.name, kind: d.kind, path: pathValue(p.args),
        produces: mediaValues(d.anns.find(a => a.name === 'Produces')?.args),
        consumes: mediaValues(d.anns.find(a => a.name === 'Consumes')?.args),
        annotations: d.anns.map(a => a.name).filter(n => n !== 'Path' && n !== 'Produces' && n !== 'Consumes'),
        methods: []
      } : null;
      if (current) (d.kind === 'trait' ? clientTraits : classes).push(current);
      continue;
    }
    if (d.kind !== 'def' || !current) continue;
    const names = d.anns.map(a => a.name);
    const http = names.filter(x => httpMethods.has(x));
    const p = d.anns.find(a => a.name === 'Path');
    if (!http.length && !p) continue;
    const sig = readSignature(src, d.at);
    const params = sig.params.map(prm => {
      const anns = [...prm.matchAll(/@(\w+)(\(([^)]*)\))?/g)].map(m => ({ name: m[1], arg: m[3] }));
      const bare = prm.replace(/@\w+(\([^)]*\))?/g, ' ').trim();
      const tm = /^(\w+)\s*:\s*([^=]+?)(\s*=.*)?$/.exec(bare);
      const binding = anns.find(a => ['PathParam', 'QueryParam', 'FormParam', 'HeaderParam', 'CookieParam', 'MatrixParam', 'BeanParam', 'Context', 'Suspended'].includes(a.name));
      return {
        kind: binding ? binding.name : 'Entity',
        name: binding && binding.arg ? pathValue(binding.arg) : (tm ? tm[1] : '?'),
        type: tm ? tm[2].trim().replace(/\s+/g, ' ') : '?',
        defaultValue: anns.some(a => a.name === 'DefaultValue')
      };
    });
    current.methods.push({
      name: d.name, http: http.join('+') || '(locator)', path: p ? pathValue(p.args) : '',
      produces: mediaValues(d.anns.find(a => a.name === 'Produces')?.args),
      consumes: mediaValues(d.anns.find(a => a.name === 'Consumes')?.args),
      params, result: sig.ret, annotations: names.filter(n => !httpMethods.has(n) && !['Path', 'Produces', 'Consumes'].includes(n))
    });
  }
}

// What a method needs, and the phase of the architecture (18.2) that first gives it.
const NEEDS = [
  ['model',          'RS1', 'matching, the model, a result as JSON or 204 (every method)'],
  ['path-simple',    'RS1', 'a path parameter of a built-in type (String, Int, Long, UUID, Boolean)'],
  ['path-described', 'RS1', 'a path parameter of a described class through a ParamConverterProvider (an entity loaded by id, or an enum)'],
  ['query',          'RS1', '@QueryParam'],
  ['query-default',  'RS1', '@QueryParam with @DefaultValue'],
  ['header',         'RS1', '@HeaderParam'],
  ['cookie',         'RS1', '@CookieParam'],
  ['matrix',         'RS1', '@MatrixParam'],
  ['bean',           'RS1', '@BeanParam, bound through the constructor'],
  ['response',       'RS1', 'a Response result'],
  ['policy',         'RS1', 'a policy annotation read from the model (@AdminOnly, @Public, @MembersOnly)'],
  ['head',           'RS1', 'an explicit @HEAD'],
  ['form',           'RS2', '@FormParam or form-urlencoded, the built-in form provider'],
  ['json-tree',      'RS2', 'JsonObject or JsonArray as entity or result (the JSON tree as entity)'],
  ['custom-media',   'RS2', 'a media type other than JSON for a result (images, audio, video, PDF, markdown, calendar): a writer of the application or a byte writer'],
  ['bytes-in',       'RS3', 'a body that is not JSON (uploads: images, audio, PDF, octet-stream), read as a stream or as bytes'],
  ['mapper-read',    'RS5', 'an entity read by the mapper (a command, a document)'],
  ['mapper-write',   'RS5', 'a result written by the mapper with the method\'s view (@EntityGraph today)'],
  ['prepared',       'RS5', 'PreparedChange[T]: a binder from the path id and the body, with a loader'],
];
const phaseOrder = ['RS1', 'RS2', 'RS3', 'RS5'];
const needPhase = new Map(NEEDS.map(([k, ph]) => [k, ph]));

const JSON_RE = /json/i;
function needsOf(cls, m) {
  const out = new Set(['model']);
  const produces = m.produces.length ? m.produces : cls.produces;
  const consumes = m.consumes.length ? m.consumes : cls.consumes;
  for (const p of m.params) {
    const t = p.type.replace(/^Option\[(.*)\]$/, '$1');
    if (p.kind === 'PathParam') {
      if (/^PreparedChange\[/.test(t)) out.add('prepared');
      else if (simpleTypes.has(t)) out.add('path-simple');
      else out.add('path-described');
    }
    if (p.kind === 'QueryParam') out.add(p.defaultValue ? 'query-default' : 'query');
    if (p.kind === 'HeaderParam') out.add('header');
    if (p.kind === 'CookieParam') out.add('cookie');
    if (p.kind === 'MatrixParam') out.add('matrix');
    if (p.kind === 'BeanParam') out.add('bean');
    if (p.kind === 'FormParam') out.add('form');
    if (p.kind === 'Entity') {
      if (/^PreparedChange\[/.test(t)) out.add('prepared');
      else if (/^Json(Object|Array|Node)$/.test(t)) out.add('json-tree');
      else if (t === 'Upload' || consumes.some(c => !JSON_RE.test(c) && !/form-urlencoded/.test(c))) out.add('bytes-in');
      else out.add('mapper-read');
    }
  }
  if (consumes.some(c => /form-urlencoded/.test(c))) out.add('form');
  const r = m.result;
  if (/^Response\b/.test(r)) out.add('response');
  else if (/^Json(Object|Array|Node)$/.test(r)) out.add('json-tree');
  else if (r && r !== 'Unit') {
    if (produces.some(p => !JSON_RE.test(p))) out.add('custom-media');
    if (produces.length === 0 || produces.some(p => JSON_RE.test(p))) out.add('mapper-write');
  }
  if (m.annotations.some(a => policies.has(a)) || cls.annotations.some(a => policies.has(a))) out.add('policy');
  if (m.http.includes('HEAD')) out.add('head');
  return out;
}

const lines = [];
const log = s => lines.push(s);
const methodsAll = classes.flatMap(c => c.methods.map(m => ({ c, m, needs: needsOf(c, m) })));
const latest = set => phaseOrder.filter(ph => [...set].some(k => needPhase.get(k) === ph)).pop();

log('E-RS7 — the application\'s resource classes sorted by what each needs');
log(`Root: ${root}`);
log(`Read: ${files.length} main *.scala files; resource classes (a class or object with a class-level @Path): ${classes.length}; resource methods and locators: ${methodsAll.length}`);
log(`Traits with a class-level @Path (client interfaces, left out): ${clientTraits.length} with ${clientTraits.reduce((a, c) => a + c.methods.length, 0)} methods: ${clientTraits.map(c => c.cls).join(', ')}`);
log('Script: docs/evidence/E-RS7-resource-needs.mjs. A need is assigned from annotations and written types only; nothing is compiled.');
log('');
log('== The needs, with the phase of ARCHITECTURE.md 18.2 that first gives each ==');
for (const [k, ph, what] of NEEDS) {
  const ms = methodsAll.filter(x => x.needs.has(k));
  const cs = new Set(ms.map(x => x.c.file + '#' + x.c.cls));
  log(`${k.padEnd(15)} ${ph}  methods ${String(ms.length).padStart(3)}  classes ${String(cs.size).padStart(3)}  ${what}`);
}
log('');
log('== Classes by the last phase they need (a class moves once every method of it is served) ==');
const byPhase = new Map(phaseOrder.map(p => [p, []]));
for (const c of classes) {
  const all = new Set(c.methods.flatMap(m => [...needsOf(c, m)]));
  byPhase.get(latest(all)).push(c);
}
for (const ph of phaseOrder) log(`${ph}: ${byPhase.get(ph).length} classes, ${byPhase.get(ph).reduce((a, c) => a + c.methods.length, 0)} methods`);
log('');
log('== Methods by the last phase they need ==');
for (const ph of phaseOrder) log(`${ph}: ${methodsAll.filter(x => latest(x.needs) === ph).length}`);
log('');
log('== Methods whose class and method templates overlap with another method of the same class at the same depth (candidates for experiment 5) ==');
let overlaps = 0;
for (const c of classes) {
  const segs = m => (c.path + '/' + m.path).split('/').filter(Boolean);
  for (let i = 0; i < c.methods.length; i++) for (let j = i + 1; j < c.methods.length; j++) {
    const a = segs(c.methods[i]), b = segs(c.methods[j]);
    if (a.length !== b.length) continue;
    let clash = true, differs = false;
    for (let k = 0; k < a.length; k++) {
      const va = /^\{.*\}$/.test(a[k]), vb = /^\{.*\}$/.test(b[k]);
      if (!va && !vb && a[k] !== b[k]) { clash = false; break; }
      if (va !== vb) differs = true;
    }
    if (clash && differs) { overlaps++; log(`  ${c.cls}: ${c.methods[i].http} /${a.join('/')} (${c.methods[i].name})  ~  ${c.methods[j].http} /${b.join('/')} (${c.methods[j].name})`); }
  }
}
log(`  ${overlaps} pairs`);
log('');
log('== Every class with what it needs (needs of all its methods; phase = the last one) ==');
for (const ph of phaseOrder) {
  log(`-- ${ph} --`);
  for (const c of byPhase.get(ph).sort((a, b) => a.file.localeCompare(b.file))) {
    const all = new Set(c.methods.flatMap(m => [...needsOf(c, m)]));
    all.delete('model');
    log(`  ${c.cls} (${c.methods.length}) ${c.path}  [${[...all].sort().join(', ')}]  ${c.file}`);
  }
}
fs.writeFileSync(outTxt, lines.join('\n') + '\n');
fs.writeFileSync(outJson, JSON.stringify({ source: root, classes }, null, 1) + '\n');
console.log(lines.slice(0, 60).join('\n'));
