// Survey of JAX-RS (Jakarta REST) and RESTEasy usage in a Scala code base.
// Usage: node jaxrs-survey.mjs <root> [outFile]
// Reads *.scala and *.java outside node_modules, target, .git, .idea, .bsp. Changes nothing.
import fs from 'node:fs';
import path from 'node:path';

const root = process.argv[2];
const out = process.argv[3];
const skip = new Set(['node_modules', 'target', '.git', '.idea', '.bsp', '.metals', '.bloop', 'dist']);

function walk(dir, acc) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    if (e.isDirectory()) { if (!skip.has(e.name)) walk(path.join(dir, e.name), acc); }
    else if (e.name.endsWith('.scala') || e.name.endsWith('.java')) acc.push(path.join(dir, e.name));
  }
  return acc;
}

const files = walk(root, []);
const rel = f => path.relative(root, f).split(path.sep).join('/');
const isTest = f => /\/src\/test\//.test(rel(f)) || /\/tests?\//.test(rel(f).replace(/^[^/]+\//, '/'));

const lines = [];
const log = s => lines.push(s);
const inc = (m, k, n = 1) => m.set(k, (m.get(k) || 0) + n);
const sorted = m => [...m.entries()].sort((a, b) => b[1] - a[1] || String(a[0]).localeCompare(String(b[0])));

const importRe = /^\s*import\s+((?:jakarta\.ws\.rs|org\.jboss\.resteasy|jakarta\.validation|jakarta\.annotation|jakarta\.servlet|jakarta\.enterprise|jakarta\.inject)[\w.]*?)(?:\.\{([^}]*)\}|\.(\w+|\*|`[^`]+`))\s*$/;

const imp = { main: new Map(), test: new Map() };         // symbol -> files
const impFiles = { main: new Set(), test: new Set() };
const annRe = /@(GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS|Path|Produces|Consumes|PathParam|QueryParam|FormParam|HeaderParam|CookieParam|MatrixParam|BeanParam|DefaultValue|Encoded|Context|Provider|PreMatching|Priority|NameBinding|ApplicationPath|Suspended|Valid|RolesAllowed|PermitAll|DenyAll|HttpMethod|ConstrainedTo|Inject|ApplicationScoped|RequestScoped|Dependent|Singleton|Named|Transactional)\b/g;
const ann = { main: new Map(), test: new Map() };

const typeNames = ['Response', 'ResponseBuilder', 'UriInfo', 'HttpHeaders', 'SecurityContext', 'Request', 'ContainerRequestContext', 'ContainerResponseContext',
  'ContainerRequestFilter', 'ContainerResponseFilter', 'ReaderInterceptor', 'WriterInterceptor', 'ReaderInterceptorContext', 'WriterInterceptorContext',
  'MessageBodyReader', 'MessageBodyWriter', 'ExceptionMapper', 'ParamConverter', 'ParamConverterProvider', 'ContextResolver', 'Feature', 'FeatureContext',
  'DynamicFeature', 'ResourceInfo', 'ResourceContext', 'Providers', 'Configuration', 'Application', 'AsyncResponse', 'CompletionStage', 'CompletableFuture', 'StreamingOutput', 'Sse',
  'SseEventSink', 'SseBroadcaster', 'OutboundSseEvent', 'EntityTag', 'CacheControl', 'NewCookie', 'Cookie', 'MediaType', 'MultivaluedMap', 'MultivaluedHashMap', 'Variant', 'Link', 'UriBuilder',
  'GenericEntity', 'GenericType', 'EntityPart', 'StatusType', 'Status', 'WebApplicationException', 'NotFoundException', 'BadRequestException', 'ForbiddenException',
  'NotAuthorizedException', 'ClientErrorException', 'ServerErrorException', 'InternalServerErrorException', 'NotAllowedException', 'NotAcceptableException',
  'NotSupportedException', 'ServiceUnavailableException', 'RedirectionException', 'ProcessingException', 'ClientBuilder', 'Client', 'WebTarget', 'Invocation', 'Entity', 'ClientRequestFilter', 'ClientResponseFilter',
  'HttpServletRequest', 'HttpServletResponse', 'HttpSession', 'ServletContext', 'Validator', 'ConstraintViolation', 'ConstraintViolationException', 'ValidationException'];
const typeRe = new RegExp('\\b(' + typeNames.join('|') + ')\\b', 'g');
const typeFiles = { main: new Map(), test: new Map() };   // only in files that import jakarta.ws.rs or resteasy

const httpMethods = new Set(['GET', 'POST', 'PUT', 'DELETE', 'PATCH', 'HEAD', 'OPTIONS']);
const resourceMethods = [];   // {file, cls, name, http, path, params, ret, anns}
const locators = [];
const classPaths = [];
const providers = [];         // {file, cls, kinds}
const mediaTypes = new Map();
const pathTemplates = new Map();
const paramKinds = new Map();
const contextTypes = new Map();
const returnTypes = new Map();
const returnKinds = new Map();
const entityParamTypes = new Map();
const validOnParams = { count: 0 };
const constraintOnParams = new Map();
const resteasyImports = new Map();
const pathValues = [];

function stripComments(src) {
  return src.replace(/\/\*[\s\S]*?\*\//g, m => m.replace(/[^\n]/g, ' ')).replace(/(^|[^:"])\/\/[^\n]*/g, '$1');
}

// Collect the annotations (with arguments) that precede a declaration.
function parseDecls(src) {
  const decls = [];
  let i = 0; const n = src.length;
  let pending = [];
  const ident = /[A-Za-z_][\w]*/y;
  while (i < n) {
    const c = src[i];
    if (c === '"') { // skip strings, triple-quoted too
      if (src.startsWith('"""', i)) { const j = src.indexOf('"""', i + 3); i = j < 0 ? n : j + 3; }
      else { let j = i + 1; while (j < n && src[j] !== '"' && src[j] !== '\n') { if (src[j] === '\\') j++; j++; } i = j + 1; }
      continue;
    }
    if (c === '@') {
      ident.lastIndex = i + 1; const m = ident.exec(src);
      if (m) {
        let j = i + 1 + m[0].length;
        // qualified name
        while (src[j] === '.' ) { ident.lastIndex = j + 1; const m2 = ident.exec(src); if (!m2) break; j = j + 1 + m2[0].length; }
        const name = src.slice(i + 1, j).split('.').pop();
        let args = '';
        if (src[j] === '(') { let d = 0, k = j; for (; k < n; k++) { if (src[k] === '(') d++; else if (src[k] === ')') { d--; if (d === 0) break; } else if (src[k] === '"') { let q = k + 1; while (q < n && src[q] !== '"') { if (src[q] === '\\') q++; q++; } k = q; } } args = src.slice(j + 1, k); j = k + 1; }
        pending.push({ name, args, at: i });
        i = j; continue;
      }
    }
    const kw = /^(def|class|object|trait|val|var|enum|case\s+class)\b/.exec(src.slice(i, i + 12));
    if (kw && (i === 0 || /[\s;{}(\]]/.test(src[i - 1]))) {
      const kind = kw[1].replace(/\s+/g, ' ');
      let j = i + kw[0].length; while (src[j] === ' ') j++;
      ident.lastIndex = j; const m = ident.exec(src) || /[^\s(\[:]+/y.exec(src);
      const name = m ? m[0] : '?';
      decls.push({ kind, name, at: i, anns: pending });
      pending = [];
      i = j + (m ? m[0].length : 0); continue;
    }
    // a parameter annotation belongs to the parameter; keep pending only across whitespace and modifiers
    if (!/\s/.test(c) && pending.length && !/^(override|final|private|protected|abstract|sealed|implicit|inline|transparent|open|lazy|given|case)\b/.test(src.slice(i, i + 12))) {
      if (c !== '(' && c !== ')' && c !== ',') pending = [];
    }
    i++;
  }
  return decls;
}

// From a def at position `at`, read the parameter list and the result type.
function readSignature(src, at) {
  let i = src.indexOf('(', at); const nl = src.indexOf('\n', at);
  const eqLine = src.slice(at, nl < 0 ? undefined : nl);
  if (i < 0) return { params: '', ret: '' };
  // a def without parameters: name: Type =
  const head = src.slice(at, i);
  if (/[:=]/.test(head.replace(/^def\s+\S+/, ''))) {
    const m = /^def\s+[\w`]+(?:\[[^\]]*\])?\s*:\s*([^=]+?)\s*=/.exec(src.slice(at, at + 400));
    return { params: '', ret: m ? m[1].trim() : '' };
  }
  let d = 0, k = i;
  const parts = [];
  // possibly several parameter lists
  while (src[k] === '(') {
    d = 0; let s = k;
    for (; k < src.length; k++) { if (src[k] === '(' || src[k] === '[') d++; else if (src[k] === ')' || src[k] === ']') { d--; if (d === 0) break; } }
    parts.push(src.slice(s + 1, k)); k++;
    while (src[k] === ' ') k++;
  }
  let ret = '';
  if (src[k] === ':') {
    let j = k + 1; let dd = 0;
    for (; j < src.length; j++) {
      const ch = src[j];
      if (ch === '[' || ch === '(') dd++; else if (ch === ']' || ch === ')') dd--;
      else if (dd === 0 && ch === '=' && src[j + 1] !== '>') break;
      else if (dd === 0 && (ch === '{' || ch === '\n')) break;
    }
    ret = src.slice(k + 1, j).trim();
  }
  return { params: parts.join(' ;; '), ret };
}

function splitParams(p) {
  const res = []; let d = 0, s = 0;
  for (let i = 0; i < p.length; i++) {
    const c = p[i]; if (c === '(' || c === '[' || c === '{') d++; else if (c === ')' || c === ']' || c === '}') d--;
    else if ((c === ',' || (c === ';' && p[i + 1] === ';')) && d === 0) { res.push(p.slice(s, i)); s = i + (c === ';' ? 2 : 1); if (c === ';') i++; }
  }
  res.push(p.slice(s)); return res.map(x => x.trim()).filter(Boolean);
}

for (const f of files) {
  const raw = fs.readFileSync(f, 'utf8');
  const src = stripComments(raw);
  const where = isTest(f) ? 'test' : 'main';
  let usesRs = false;
  for (const line of src.split('\n')) {
    const m = importRe.exec(line);
    if (!m) continue;
    const pkg = m[1];
    const syms = m[2] ? m[2].split(',').map(s => s.trim().split(/\s+as\s+|\s*=>\s*/)[0].trim()).filter(Boolean) : [m[3]];
    for (const s of syms) {
      const fq = pkg + '.' + s;
      inc(imp[where], fq);
      if (pkg.startsWith('org.jboss.resteasy')) inc(resteasyImports, fq + (where === 'test' ? ' (test)' : ''));
    }
    if (pkg.startsWith('jakarta.ws.rs') || pkg.startsWith('org.jboss.resteasy')) usesRs = true;
  }
  if (usesRs) impFiles[where].add(rel(f));
  for (const m of src.matchAll(annRe)) inc(ann[where], '@' + m[1]);
  if (!usesRs) continue;
  const seen = new Set();
  for (const m of src.matchAll(typeRe)) seen.add(m[1]);
  for (const t of seen) inc(typeFiles[where], t);

  if (where === 'test') continue;
  // providers: classes that extend/implement provider interfaces
  const provRe = /(class|object)\s+(\w+)[^{\n]*?(?:extends|with)\s+([^{\n]*)/g;
  for (const m of src.matchAll(provRe)) {
    const kinds = [...m[3].matchAll(/\b(ContainerRequestFilter|ContainerResponseFilter|ReaderInterceptor|WriterInterceptor|MessageBodyReader|MessageBodyWriter|ExceptionMapper|ParamConverterProvider|ParamConverter|ContextResolver|DynamicFeature|Feature|Application|ClientRequestFilter|ClientResponseFilter)\b(\[[^\]]*\])?/g)].map(x => x[1] + (x[2] || ''));
    if (kinds.length) providers.push({ file: rel(f), cls: m[2], kinds });
  }
  // media types
  for (const m of src.matchAll(/@(Produces|Consumes)\(([^)]*)\)/g)) for (const v of m[2].split(',')) inc(mediaTypes, m[1] + ' ' + v.trim());
  // declarations
  const decls = parseDecls(src);
  let currentClass = null; let classPath = '';
  for (const d of decls) {
    const names = d.anns.map(a => a.name);
    if (d.kind === 'class' || d.kind === 'object' || d.kind === 'trait' || d.kind === 'case class') {
      currentClass = d.name;
      const p = d.anns.find(a => a.name === 'Path');
      classPath = p ? p.args : '';
      if (p) { classPaths.push({ file: rel(f), cls: d.name, path: p.args }); pathValues.push(p.args); }
      continue;
    }
    if (d.kind !== 'def') continue;
    const http = names.filter(x => httpMethods.has(x));
    const p = d.anns.find(a => a.name === 'Path');
    if (!http.length && !p) continue;
    const sig = readSignature(src, d.at);
    const params = splitParams(sig.params);
    const rec = { file: rel(f), cls: currentClass, name: d.name, http: http.join('+'), path: p ? p.args : '', classPath, params, ret: sig.ret, anns: names };
    if (p) pathValues.push(p.args);
    if (http.length) resourceMethods.push(rec); else locators.push(rec);
    for (const prm of params) {
      const kinds = [...prm.matchAll(/@(PathParam|QueryParam|FormParam|HeaderParam|CookieParam|MatrixParam|BeanParam|Context|Suspended|DefaultValue|Encoded|Valid|NotNull|NotBlank|Size|Min|Max|Pattern|Email|Positive|PositiveOrZero)\b/g)].map(x => x[1]);
      const tm = /:\s*([^=]+?)(\s*=.*)?$/.exec(prm.replace(/@\w+(\([^)]*\))?/g, ' ').trim());
      const t = tm ? tm[1].trim() : '?';
      if (kinds.includes('Valid')) validOnParams.count++;
      for (const k of kinds) if (!['Valid', 'DefaultValue', 'Encoded', 'PathParam', 'QueryParam', 'FormParam', 'HeaderParam', 'CookieParam', 'MatrixParam', 'BeanParam', 'Context', 'Suspended'].includes(k)) inc(constraintOnParams, '@' + k);
      const binding = kinds.filter(k => ['PathParam', 'QueryParam', 'FormParam', 'HeaderParam', 'CookieParam', 'MatrixParam', 'BeanParam', 'Context', 'Suspended'].includes(k));
      if (binding.length === 0) { inc(paramKinds, '(entity)'); inc(entityParamTypes, t); }
      for (const k of binding) {
        inc(paramKinds, '@' + k + (kinds.includes('DefaultValue') ? ' +@DefaultValue' : ''));
        if (k === 'Context') inc(contextTypes, t);
        if (k === 'PathParam' || k === 'QueryParam' || k === 'HeaderParam' || k === 'FormParam' || k === 'CookieParam') inc(paramKinds, `  ${k} type ${t.replace(/\s+/g, ' ')}`);
      }
    }
    const r = sig.ret.replace(/\s+/g, ' ');
    inc(returnTypes, r || '(none written)');
    const kind = /^Response\b/.test(r) ? 'Response' : /CompletionStage|CompletableFuture|Future/.test(r) ? 'asynchronous' : /^Unit$/.test(r) ? 'Unit' : /StreamingOutput/.test(r) ? 'StreamingOutput' : r === '' ? '(none written)' : 'entity type';
    inc(returnKinds, kind);
  }
}

for (const v of pathValues) {
  const vars = [...v.matchAll(/\{\s*(\w+)\s*(:[^}]*)?\}/g)];
  for (const x of vars) inc(pathTemplates, x[2] ? 'template variable with regex: ' + x[0] : 'template variable');
  if (!vars.length) inc(pathTemplates, 'no template variable');
}

log(`Root: ${root}`);
log(`Files read: ${files.length} (*.scala, *.java), of which test: ${files.filter(isTest).length}`);
log(`Files importing jakarta.ws.rs or org.jboss.resteasy: main ${impFiles.main.size}, test ${impFiles.test.size}`);
log('');
for (const where of ['main', 'test']) {
  log(`== Imports (${where}): symbol, number of import statements naming it ==`);
  for (const [k, v] of sorted(imp[where])) log(`${String(v).padStart(5)}  ${k}`);
  log('');
}
for (const where of ['main', 'test']) {
  log(`== Annotation occurrences (${where}, all files) ==`);
  for (const [k, v] of sorted(ann[where])) log(`${String(v).padStart(5)}  ${k}`);
  log('');
}
for (const where of ['main', 'test']) {
  log(`== Type names mentioned, number of files (${where}, files importing jakarta.ws.rs or resteasy only; a name can be another library's) ==`);
  for (const [k, v] of sorted(typeFiles[where])) log(`${String(v).padStart(5)}  ${k}`);
  log('');
}
log(`== Resource classes with a class-level @Path (main): ${classPaths.length} ==`);
log(`== Resource methods (an HTTP method annotation on a def, main): ${resourceMethods.length} ==`);
const byHttp = new Map(); for (const r of resourceMethods) inc(byHttp, r.http); for (const [k, v] of sorted(byHttp)) log(`${String(v).padStart(5)}  ${k}`);
log(`   with a method-level @Path: ${resourceMethods.filter(r => r.path).length}`);
log(`== Sub-resource locators (@Path on a def without an HTTP method, main): ${locators.length} ==`);
for (const l of locators) log(`       ${l.file} ${l.cls}.${l.name} @Path(${l.path}) : ${l.ret}`);
log('');
log('== Kinds of result of resource methods ==');
for (const [k, v] of sorted(returnKinds)) log(`${String(v).padStart(5)}  ${k}`);
log('');
log('== Result types as written (top 60) ==');
for (const [k, v] of sorted(returnTypes).slice(0, 60)) log(`${String(v).padStart(5)}  ${k}`);
log('');
log('== Parameters of resource methods by binding ==');
for (const [k, v] of sorted(paramKinds)) log(`${String(v).padStart(5)}  ${k}`);
log('');
log('== Types of @Context parameters ==');
for (const [k, v] of sorted(contextTypes)) log(`${String(v).padStart(5)}  ${k}`);
log('');
log('== Types of entity parameters (no binding annotation; top 60) ==');
for (const [k, v] of sorted(entityParamTypes).slice(0, 60)) log(`${String(v).padStart(5)}  ${k}`);
log(`   distinct entity parameter types: ${entityParamTypes.size}`);
log('');
log(`== @Valid on resource method parameters: ${validOnParams.count}; constraint annotations on them: ==`);
for (const [k, v] of sorted(constraintOnParams)) log(`${String(v).padStart(5)}  ${k}`);
log('');
log('== @Produces / @Consumes values ==');
for (const [k, v] of sorted(mediaTypes)) log(`${String(v).padStart(5)}  ${k}`);
log('');
log('== Path templates (class and method @Path values) ==');
for (const [k, v] of sorted(pathTemplates)) log(`${String(v).padStart(5)}  ${k}`);
log('');
log('== Providers and their kinds (main) ==');
for (const p of providers) log(`       ${p.file} ${p.cls}: ${p.kinds.join(', ')}`);
log('');
log('== org.jboss.resteasy imports ==');
for (const [k, v] of sorted(resteasyImports)) log(`${String(v).padStart(5)}  ${k}`);
log('');
log('== Resource methods, full list (file, class, method, HTTP, class path + method path, result) ==');
for (const r of resourceMethods) log(`${r.http.padEnd(7)} ${(r.classPath + ' ' + r.path).trim().padEnd(70)} ${r.cls}.${r.name} : ${r.ret.replace(/\s+/g, ' ')}   [${r.file}]`);

const text = lines.join('\n') + '\n';
if (out) fs.writeFileSync(out, text); else process.stdout.write(text);
