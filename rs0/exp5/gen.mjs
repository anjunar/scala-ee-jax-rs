// RS0, experiment 5 (docs/ARCHITECTURE.md 18.1): the corpus of matching, written once for both sides.
//
//   node exp5/gen.mjs                 (in rs0/)
//
// Input: the scenarios below, which are the specification's examples and the edge cases of docs/MATERIAL.md R1 to R5,
// and exp5/corpus/app.json, the application's templates as E-RS7 read them at 7ea314cd.
// Output:
//   exp5/corpus/corpus.json                                  every scenario with its classes and requests; rs0's exp5 reads it
//   ../spikes/resteasy-compare/src/generated/java/rc/**      the same classes with Jakarta's annotations, for RESTEasy
//   ../spikes/resteasy-compare/src/generated/requests.tsv    the requests, one per line
// Every request carries a label that both sides print, so that their logs compare line by line.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const spike = path.resolve(here, '..', '..', 'spikes', 'resteasy-compare');

// ---------------------------------------------------------------------------------------------------------------------
// A small language for scenarios

const scenarios = [];
const m = (id, http, p = null, media = {}) => ({ id, http, path: p, produces: media.produces || [], consumes: media.consumes || [], target: null });
const loc = (id, p, target) => ({ id, http: null, path: p, produces: [], consumes: [], target });
const cls = (id, p, methods, media = {}) => ({ id, path: p, produces: media.produces || [], consumes: media.consumes || [], methods });
const sub = (id, methods, media = {}) => cls(id, null, methods, media);
const req = (method, p, headers = {}) => ({ method, path: p, accept: headers.accept || '', contentType: headers.ct || '' });
const scenario = (name, source, classes, requests) => scenarios.push({ name, source, classes, requests });

// ---------------------------------------------------------------------------------------------------------------------
// The specification's examples (Jakarta REST 4.0, chapter 3)

scenario('spec-3.4-variable', 'Spec 3.4: @Path("widgets/{id}")',
  [cls('Widget', 'widgets/{id}', [m('get', 'GET')])],
  [req('GET', '/widgets/xxx'), req('GET', '/widgets'), req('GET', '/widgets/xxx/yyy')]);

scenario('spec-3.4-regex', 'Spec 3.4: @Path("widgets/{path:.+}"); "given the request path widgets/small/a the value of path would be small/a"',
  [cls('Widget', 'widgets/{path:.+}', [m('get', 'GET')])],
  [req('GET', '/widgets/small/a'), req('GET', '/widgets'), req('GET', '/widgets/')]);

scenario('spec-3.4-field', 'Spec 3.4: WidgetsResource with a resource method and the sub-resource method {id}',
  [cls('WidgetsResource', 'widgets', [m('getWidgets', 'GET'), m('findWidget', 'GET', '{id}')])],
  [req('GET', '/widgets'), req('GET', '/widgets/1')]);

scenario('spec-3.4-encoded-space', 'Spec 3.4: "The value of the annotation is automatically encoded": @Path("widget list/{id}")',
  [cls('Widget', 'widget list/{id}', [m('get', 'GET')])],
  [req('GET', '/widget%20list/1')]);

scenario('spec-3.4-encoded-escape', 'Spec 3.4: the equivalent @Path("widget%20list/{id}")',
  [cls('Widget', 'widget%20list/{id}', [m('get', 'GET')])],
  [req('GET', '/widget%20list/1')]);

scenario('spec-3.4.1-sub-resources', 'Spec 3.4.1: a sub-resource method and a sub-resource locator',
  [cls('WidgetsResource', 'widgets', [m('getDiscounted', 'GET', 'offers'), loc('findWidget', '{id}', 'WidgetResource')]),
   sub('WidgetResource', [m('getDetails', 'GET')])],
  [req('GET', '/widgets/offers'), req('GET', '/widgets/1'), req('GET', '/widgets')]);

scenario('spec-3.5-media', 'Spec 3.5 and 3.5.1: WidgetsResource with @Produces on the class, a method that overrides it, and @Consumes',
  [cls('WidgetsResource', 'widgets', [
    m('getAsXML', 'GET'),
    m('getAsHtml', 'GET', null, { produces: ['text/html'] }),
    m('addWidget', 'POST', null, { consumes: ['application/widgets+xml'] })
  ], { produces: ['application/widgets+xml'] })],
  [req('GET', '/widgets', { accept: 'text/html; q=1, application/widgets+xml; q=0.8' }),
   req('GET', '/widgets', { accept: 'application/widgets+xml' }),
   req('GET', '/widgets', { accept: 'text/html' }),
   req('GET', '/widgets'),
   req('GET', '/widgets', { accept: 'application/xml' }),
   req('POST', '/widgets', { ct: 'application/widgets+xml' }),
   req('POST', '/widgets', { ct: 'application/xml' }),
   req('PUT', '/widgets')]);

scenario('spec-3.5.1-without-qs', 'Spec 3.5.1: @Produces("application/xml", "application/json") and Accept application/*; q=0.5, text/html',
  [cls('WidgetsResource2', 'widgets2', [m('getWidget', 'GET', null, { produces: ['application/xml', 'application/json'] })])],
  [req('GET', '/widgets2', { accept: 'application/*; q=0.5, text/html' }),
   req('GET', '/widgets2', { accept: 'application/json, application/xml' })]);

scenario('spec-3.5.1-qs', 'Spec 3.5.1: with qs=1 and qs=0.75 an implementation is "REQUIRED to select the media type application/xml"',
  [cls('WidgetsResource2', 'widgets2', [m('getWidget', 'GET', null, { produces: ['application/xml; qs=1', 'application/json; qs=0.75'] })])],
  [req('GET', '/widgets2', { accept: 'application/*; q=0.5, text/html' }),
   req('GET', '/widgets2', { accept: 'application/json, application/xml' })]);

scenario('spec-3.7.2-example', 'Spec 3.7.2: widgets/1 through the locator getWidget to WidgetResource.findWidget',
  [cls('WidgetResource', 'widget', [m('findWidget', 'GET')]),
   cls('WidgetsResource', 'widgets', [loc('getWidget', '{id}', 'WidgetResource')])],
  [req('GET', '/widgets/1'), req('GET', '/widget')]);

// ---------------------------------------------------------------------------------------------------------------------
// Edge cases: where the specification and RESTEasy 7.0.5 were read to differ (MATERIAL.md R1 to R5), and the rules of
// step 3

scenario('edge-r1-reluctant', 'R1: a variable without a pattern is ([^/]+?) by 3.7.3, ([^/]+) in RESTEasy',
  [cls('Files', 'files', [m('byName', 'GET', '{name}.{ext}')])],
  [req('GET', '/files/a.b.c'), req('GET', '/files/a.b'), req('GET', '/files/abc')]);

scenario('edge-r1-groups-methods', 'R1: the secondary key, capturing groups, between two method templates with as many literal characters',
  [cls('T', 't', [m('one', 'GET', 'x{c}'), m('two', 'GET', 'x{a}{b}')])],
  [req('GET', '/t/xyz'), req('GET', '/t/xy')]);

scenario('edge-r1-groups-classes', 'R1: the secondary key between two class templates',
  [cls('C1', 'x{c}', [m('get', 'GET')]), cls('C2', 'x{a}{b}', [m('get', 'GET')])],
  [req('GET', '/xyz'), req('GET', '/xy')]);

scenario('edge-r2-step1-filter', 'R2: step 1 drops a class without sub-resource methods whose final group is neither empty nor "/"',
  [cls('Abc', 'abc', [m('get', 'GET')]), cls('AnyB', '{x}/b', [m('get', 'GET')])],
  [req('GET', '/abc/b'), req('GET', '/abc'), req('GET', '/zz/b')]);

scenario('edge-r4-literal-shadows', 'R4: step 2 keeps the best template only, RESTEasy every template that matches',
  [cls('C', 'c', [m('byId', 'GET', '{id}'), m('create', 'POST', 'new')])],
  [req('GET', '/c/new'), req('POST', '/c/new'), req('GET', '/c/7'), req('HEAD', '/c/new'), req('OPTIONS', '/c/new'), req('OPTIONS', '/c/7')]);

scenario('edge-r4-media-before-template', 'R4 and RESTEASY-1763: the template before the media types',
  [cls('Resource', 'resource', [m('get', 'GET', '{type}'), m('other', 'GET', 'other', { produces: ['application/xml'] })])],
  [req('GET', '/resource/other', { accept: 'application/xml;q=0.9' }),
   req('GET', '/resource/other', { accept: 'text/plain, application/xml;q=0.9' }),
   req('GET', '/resource/foo', { accept: 'text/plain' })]);

scenario('edge-r5-trailing-slash', 'R5 and 3.7.3: a trailing "/" of a template is dropped; one of a request goes into the final group',
  [cls('W', 'w', [m('list', 'GET'), m('one', 'GET', '{id}')]),
   cls('V', 'v/', [m('get', 'GET')]),
   cls('U', 'u', [m('one', 'GET', '{id}/')])],
  [req('GET', '/w/'), req('GET', '/w/1/'), req('GET', '/v'), req('GET', '/v/'), req('GET', '/u/1'), req('GET', '/u/1/')]);

scenario('edge-r5-matrix', 'R5: matrix parameters, which the specification does not mention for matching and RESTEasy removes',
  [cls('M', 'm', [m('list', 'GET'), m('one', 'GET', '{id}')])],
  [req('GET', '/m/1;color=red'), req('GET', '/m;x=1'), req('GET', '/m;x=1/2')]);

scenario('edge-r5-normalization', '3.7.1: the request URI is normalized by RFC 3986 6.2.2 before matching',
  [cls('N', 'n', [m('tilde', 'GET', '~a'), m('byId', 'GET', '{id}')])],
  [req('GET', '/n/%7Ea'), req('GET', '/n/%7ea'), req('GET', '/n/~a'), req('GET', '/n/./x'), req('GET', '/n/a/../x')]);

scenario('edge-r5-non-ascii', '3.4 and 3.7.1: a template outside ASCII is encoded; the request\'s escapes are normalized to upper case',
  [cls('Cafe', 'café', [m('get', 'GET')])],
  [req('GET', '/caf%C3%A9'), req('GET', '/caf%c3%a9')]);

scenario('edge-empty-segment', 'An empty segment in the request',
  [cls('W', 'w', [m('list', 'GET'), m('one', 'GET', '{id}')])],
  [req('GET', '/w//1'), req('GET', '//w')]);

scenario('edge-encoded-slash', 'An encoded "/" stays in its segment; the query is not part of the path',
  [cls('P', 'p', [m('one', 'GET', '{id}')])],
  [req('GET', '/p/a%2Fb'), req('GET', '/p/a%2fb'), req('GET', '/p/x?y=1')]);

scenario('edge-step3-statuses', 'Step 3: 405 with Allow, 415, 406; a request without Content-Type; a Content-Type with a parameter',
  [cls('Media', 'media', [m('read', 'GET', 'x', { produces: ['application/json'] }), m('write', 'POST', 'x', { consumes: ['application/json'] })])],
  [req('PUT', '/media/x'), req('POST', '/media/x', { ct: 'text/plain' }), req('GET', '/media/x', { accept: 'text/html' }),
   req('POST', '/media/x'), req('POST', '/media/x', { ct: 'application/json; charset=UTF-8' })]);

scenario('edge-step3-consumes', 'Step 3: the consumed type as the primary key, S(t,c) with its distance',
  [cls('Cs', 'cs', [m('star', 'POST', null, { consumes: ['*/*'] }), m('textStar', 'POST', null, { consumes: ['text/*'] }), m('plain', 'POST', null, { consumes: ['text/plain'] })])],
  [req('POST', '/cs', { ct: 'text/plain' }), req('POST', '/cs', { ct: 'text/html' }), req('POST', '/cs', { ct: 'application/json' }), req('POST', '/cs')]);

scenario('edge-step3-accept', 'Step 3: the produced type as the secondary key, with q',
  [cls('Acc', 'acc', [m('html', 'GET', null, { produces: ['text/html'] }), m('json', 'GET', null, { produces: ['application/json'] })])],
  [req('GET', '/acc', { accept: 'application/json;q=0.5, text/html;q=0.4' }),
   req('GET', '/acc', { accept: 'text/*' }),
   req('GET', '/acc', { accept: 'application/*;q=0.9, text/html;q=0.1' }),
   req('GET', '/acc', { accept: '*/*' }),
   req('GET', '/acc', { accept: 'text/html, application/json' })]);

scenario('edge-step3-specificity', 'Step 3 and 3.8: specificity n/m > n/* > */* before q',
  [cls('Rank', 'rank', [m('appStar', 'GET', null, { produces: ['application/*'] }), m('html', 'GET', null, { produces: ['text/html'] })])],
  [req('GET', '/rank', { accept: '*/*' }), req('GET', '/rank', { accept: 'text/html;q=0.5, application/*' }), req('GET', '/rank', { accept: 'application/json' })]);

scenario('edge-head-options', '3.3.5: HEAD by GET and an automatic OPTIONS where no method declares them',
  [cls('H', 'h', [m('get', 'GET', null, { produces: ['text/plain'] }), m('post', 'POST')]),
   cls('H2', 'h2', [m('get', 'GET'), m('head', 'HEAD'), m('options', 'OPTIONS')])],
  [req('HEAD', '/h'), req('OPTIONS', '/h'), req('DELETE', '/h'), req('HEAD', '/h2'), req('OPTIONS', '/h2')]);

scenario('edge-locator-and-method', 'Step 2: a sub-resource method before a locator of the same template',
  [cls('L', 'l', [m('get', 'GET', '{id}'), loc('sub', '{id}', 'Sub')]),
   sub('Sub', [m('get', 'GET'), m('x', 'GET', 'x')])],
  [req('GET', '/l/1'), req('POST', '/l/1'), req('GET', '/l/1/x'), req('GET', '/l/1/')]);

scenario('edge-class-tie', 'Two class templates with equal sort keys that both match',
  [cls('P', 'x/{a}', [m('get', 'GET')]), cls('Q', '{a}/x', [m('get', 'GET')])],
  [req('GET', '/x/x'), req('GET', '/x/y'), req('GET', '/y/x')]);

scenario('edge-ambiguous', 'Two methods of one template, HTTP method and media type: ambiguous',
  [cls('Amb', 'amb', [m('first', 'GET', 'x', { produces: ['application/json'] }), m('second', 'GET', 'x', { produces: ['application/json'] })])],
  [req('GET', '/amb/x')]);

scenario('edge-regex', 'Templates with patterns: the tertiary key, and a pattern over several segments',
  [cls('R', 'r', [m('byName', 'GET', '{name}'), m('byId', 'GET', '{id: \\d+}')]),
   cls('Tree', 'tree', [m('get', 'GET', '{path: .+}')])],
  [req('GET', '/r/42'), req('GET', '/r/abc'), req('GET', '/tree/a/b/c')]);

scenario('edge-empty-class-template', 'A class template that is empty, as the application\'s ApplicationController has',
  [cls('Root', '', [m('get', 'GET')]), cls('A', 'a', [m('get', 'GET')])],
  [req('GET', '/'), req('GET', '/a'), req('GET', '/zzz')]);

scenario('edge-shared-class-template', 'Classes that share a template are matched together (C\' of step 1), as four groups of the application are',
  [cls('One', 'shared', [m('a', 'GET', 'a')]), cls('Two', 'shared', [m('b', 'GET', 'b'), m('list', 'GET')])],
  [req('GET', '/shared/a'), req('GET', '/shared/b'), req('GET', '/shared')]);

scenario('edge-deeper-class', 'A longer class template wins step 1 even where the shorter one has the HTTP method',
  [cls('Posts', 'blog/posts', [m('byId', 'GET', '{id}'), m('remove', 'DELETE', '{id}')]), cls('Post', 'blog/posts/post', [m('get', 'GET')])],
  [req('DELETE', '/blog/posts/post'), req('GET', '/blog/posts/post'), req('GET', '/blog/posts/7')]);

// ---------------------------------------------------------------------------------------------------------------------
// The application: E-RS7's corpus, with requests made from its templates

const app = JSON.parse(fs.readFileSync(path.join(here, 'corpus', 'app.json'), 'utf8'));
const literalSegments = new Set();
for (const c of app.classes) for (const p of [c.path, ...c.methods.map(x => x.path)]) for (const s of p.split('/')) if (s && !s.includes('{')) literalSegments.add(s);
const value = name => { const v = `v-${name}`; if (literalSegments.has(v)) throw new Error(`value ${v} is a literal segment`); return v; };
const concrete = (...parts) => '/' + parts.map(p => p.replace(/^\/+|\/+$/g, '')).filter(Boolean).join('/')
  .replace(/\{\s*([\w.-]+)\s*(:[^{}]*(\{[^{}]*\}[^{}]*)*)?\}/g, (_, n) => value(n));
const key = p => p.replace(/^\/+|\/+$/g, '').replace(/\{\s*[\w.-]+\s*\}/g, '{}').replace(/\{\s*[\w.-]+\s*:\s*/g, '{:');

const seenClass = new Map();
const appClasses = app.classes.map(c => {
  const n = (seenClass.get(c.cls) || 0) + 1; seenClass.set(c.cls, n);
  const seenMethod = new Map();
  return cls(n === 1 ? c.cls : `${c.cls}${n}`, c.path, c.methods.map(x => {
    const k = (seenMethod.get(x.name) || 0) + 1; seenMethod.set(x.name, k);
    return m(k === 1 ? x.name : `${x.name}${k}`, x.http, x.path === '' ? null : x.path, { produces: x.produces, consumes: x.consumes });
  }), { produces: c.produces, consumes: c.consumes });
});
const appRequests = [];
const groups = new Map();   // the methods of one template (class template and method template, names irrelevant)
appClasses.forEach((c, ci) => c.methods.forEach(x => {
  const produces = x.produces.length ? x.produces : c.produces;
  const consumes = x.consumes.length ? x.consumes : c.consumes;
  const p = concrete(c.path, x.path || '');
  appRequests.push(req(x.http, p, { accept: produces[0] ? produces[0].replace(/\s*;.*$/, '') : '', ct: consumes[0] || '' }));
  const g = `${key(c.path)}|${key(x.path || '')}`;
  if (!groups.has(g)) groups.set(g, { path: p, verbs: new Set() });
  groups.get(g).verbs.add(x.http);
}));
for (const g of groups.values()) for (const verb of ['GET', 'POST', 'PUT', 'DELETE']) if (!g.verbs.has(verb)) appRequests.push(req(verb, g.path));
for (const g of groups.values()) appRequests.push(req('OPTIONS', g.path));
scenario('app', `The application at 7ea314cd: ${appClasses.length} classes and ${appClasses.reduce((n, c) => n + c.methods.length, 0)} methods (E-RS7); `
  + `one request per method, one per HTTP method a template lacks, one OPTIONS per template (${groups.size} templates)`, appClasses, appRequests);

// ---------------------------------------------------------------------------------------------------------------------
// Labels, and the corpus for rs0

for (const s of scenarios) s.requests.forEach((r, i) => {
  r.label = `${String(i + 1).padStart(4, '0')} ${r.method} ${r.path}${r.accept ? ` accept=${r.accept}` : ''}${r.contentType ? ` ct=${r.contentType}` : ''}`;
});
fs.writeFileSync(path.join(here, 'corpus', 'corpus.json'), JSON.stringify({ scenarios }, null, 1) + '\n');

// ---------------------------------------------------------------------------------------------------------------------
// RESTEasy's side: Java classes with Jakarta's annotations, a list of the scenarios' classes, and the requests

const gen = path.join(spike, 'src', 'generated');
fs.rmSync(gen, { recursive: true, force: true });
const javaString = s => '"' + [...s].map(ch => {
  if (ch === '\\') return '\\\\';
  if (ch === '"') return '\\"';
  const cp = ch.codePointAt(0);
  if (cp < 0x20 || cp > 0x7e) return cp > 0xffff ? [...String.fromCodePoint(cp)].map(u => '\\u' + u.charCodeAt(0).toString(16).padStart(4, '0')).join('') : '\\u' + cp.toString(16).padStart(4, '0');
  return ch;
}).join('') + '"';
const strings = xs => `{${xs.map(javaString).join(', ')}}`;
const verbAnnotation = { GET: '@GET', POST: '@POST', PUT: '@PUT', DELETE: '@DELETE', HEAD: '@HEAD', OPTIONS: '@OPTIONS', PATCH: '@PATCH' };

const index = [];
scenarios.forEach((s, si) => {
  const pkg = s.name === 'app' ? 'app' : `s${String(si + 1).padStart(2, '0')}`;
  const dir = path.join(gen, 'java', 'rc', pkg);
  fs.mkdirSync(dir, { recursive: true });
  const javaName = new Map(s.classes.map(c => [c.id, c.id.replace(/[^A-Za-z0-9_]/g, '_')]));
  for (const c of s.classes) {
    const lines = [`// Generated by rs0/exp5/gen.mjs from the scenario ${s.name}. Do not edit.`, `package rc.${pkg};`, '',
      'import jakarta.ws.rs.*;', 'import jakarta.ws.rs.core.Context;', 'import jakarta.ws.rs.core.Response;', 'import jakarta.ws.rs.core.UriInfo;', ''];
    if (c.path !== null) lines.push(`@Path(${javaString(c.path)})`);
    if (c.produces.length) lines.push(`@Produces(${strings(c.produces)})`);
    if (c.consumes.length) lines.push(`@Consumes(${strings(c.consumes)})`);
    lines.push(`public class ${javaName.get(c.id)} {`);
    c.methods.forEach((x, mi) => {
      lines.push('');
      if (x.http) lines.push(`    ${verbAnnotation[x.http]}`);
      if (x.path !== null) lines.push(`    @Path(${javaString(x.path)})`);
      if (x.produces.length) lines.push(`    @Produces(${strings(x.produces)})`);
      if (x.consumes.length) lines.push(`    @Consumes(${strings(x.consumes)})`);
      if (x.http) lines.push(`    public Response m${mi}(@Context UriInfo uriInfo) {`, `        return rc.Stub.ok(${javaString(`${c.id}.${x.id}`)}, uriInfo);`, '    }');
      else lines.push(`    public ${javaName.get(x.target)} m${mi}() {`, `        return new ${javaName.get(x.target)}();`, '    }');
    });
    lines.push('}', '');
    fs.writeFileSync(path.join(dir, `${javaName.get(c.id)}.java`), lines.join('\n'));
  }
  index.push(`        all.put(${javaString(s.name)}, new Class<?>[] {${s.classes.filter(c => c.path !== null).map(c => `rc.${pkg}.${javaName.get(c.id)}.class`).join(', ')}});`);
});
fs.writeFileSync(path.join(gen, 'java', 'rc', 'Scenarios.java'), [
  '// Generated by rs0/exp5/gen.mjs. Do not edit.', 'package rc;', '', 'import java.util.LinkedHashMap;', 'import java.util.Map;', '',
  '/** The root resource classes of each scenario of rs0/exp5/corpus/corpus.json, in the order the corpus declares them. */',
  'public final class Scenarios {', '    private Scenarios() {}', '',
  '    public static Map<String, Class<?>[]> all() {', '        Map<String, Class<?>[]> all = new LinkedHashMap<>();', ...index, '        return all;', '    }', '}', ''].join('\n'));
fs.writeFileSync(path.join(gen, 'requests.tsv'),
  scenarios.flatMap(s => s.requests.map(r => [s.name, r.label, r.method, r.path, r.accept, r.contentType].join('\t'))).join('\n') + '\n');

const total = scenarios.reduce((n, s) => n + s.requests.length, 0);
console.log(`${scenarios.length} scenarios, ${total} requests (the application: ${appRequests.length}, ${groups.size} templates); `
  + `${scenarios.reduce((n, s) => n + s.classes.length, 0)} classes written to ${path.relative(process.cwd(), gen)}`);
