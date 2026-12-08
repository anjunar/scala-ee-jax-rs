// RS1: the application's resource classes as Scala source against the real API, for the server's conformance program
// (the deployment of the application) and for B-RS5. RS0's budget/gen.mjs, from the corpus that experiment 5 read out of
// anjunar-stack (corpus/app.json): 117 classes, 486 resource methods with their templates, HTTP methods, media types
// and parameters, and the 59 bean parameter classes they name.
//
// What the corpus does not hold, or what is the mapper's and not this layer's, is replaced:
//   * a path parameter of an entity class (the mapper's binder resolves it, experiment 7) becomes a java.util.UUID, the
//     entities' identifier; String, Int, Long and UUID stay;
//   * a query parameter becomes an Option of its type (Q-RS14: a String the application may leave out);
//   * an entity parameter and a result other than Unit become String: the entity classes are the mapper's to describe
//     (JM's J5 report, F-J5-1), not this layer's;
//   * a bean parameter class gets the fields of the application's AbstractSearch (sort, index, limit) and two of its
//     own (q, status), as BlogPostSearch has: the corpus names the class only;
//   * the application's method annotations become name bindings (Public, AdminOnly, ...), EntityGraph an annotation
//     with an argument marked @reflect; HEAD is the API's;
//   * a method body returns an empty String or Unit.
// Names: a class or method name that repeats gets a number (as exp5/gen.mjs does), an unknown method name ("?") m1, m2...
//
// Writes src/main/scala/.../tests/server/app/Resources.scala, and for B-RS6 bench/size/serverApp and serverFirst. Run in
// server-tests/: node gen-app.mjs

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const app = JSON.parse(fs.readFileSync(path.join(here, 'corpus', 'app.json'), 'utf8'));

const keywords = new Set(('abstract case catch class def do else enum export extends false final finally for given if implicit ' +
  'import lazy match new null object override package private protected return sealed super then throw trait true try ' +
  'type val var while with yield').split(' '));
const ident = n => (keywords.has(n) || !/^[A-Za-z_][A-Za-z0-9_]*$/.test(n) ? `\`${n}\`` : n);
const str = s => JSON.stringify(s);
const variables = t => [...t.matchAll(/\{\s*([A-Za-z_][\w.-]*)\s*(?::[^}]*)?\}/g)].map(m => m[1]);

const bindings = ['Public', 'RateLimited', 'AdminOnly', 'MembersOnly', 'SignedIn', 'PendingConfirmation', 'AnonymousOnly'];
const simple = t => t.split('.').pop().replace(/\[.*$/, '');

function pathType(t) {
  if (t === 'String') return 'String';
  if (t === 'Int') return 'Int';
  if (t === 'Long') return 'Long';
  return 'UUID';
}

function queryType(t) {
  if (t === 'JavaBoolean' || t === 'Boolean') return 'Option[Boolean]';
  if (t === 'Int') return 'Option[Int]';
  if (t === 'Long') return 'Option[Long]';
  return 'Option[String]';
}

function render(pkg, firstOnly) { // pkg: the full package name
  const out = [];
  const notes = [];
  const classNames = new Map();
  const beans = new Map(); // corpus type -> Scala class name
  const usedBeans = new Set();
  const counts = { classes: 0, methods: 0, path: 0, query: 0, entity: 0, bean: 0, added: 0 };

  const beanName = t => {
    if (!beans.has(t)) {
      let n = simple(t);
      while ([...beans.values()].includes(n) || app.classes.some(c => c.cls === n)) n += 'Bean';
      beans.set(t, n);
    }
    return beans.get(t);
  };

  const body = [];
  for (const c of app.classes) {
    const n = (classNames.get(c.cls) || 0) + 1;
    classNames.set(c.cls, n);
    const name = n === 1 ? c.cls : `${c.cls}${n}`;
    const methods = firstOnly ? c.methods.slice(0, 1) : c.methods;
    counts.classes++;
    const header = [];
    for (const a of c.annotations || []) if (bindings.includes(a)) header.push(`@${a}`);
    header.push(`@Path(${str(c.path)})`);
    if (c.produces.length) header.push(`@Produces(${c.produces.map(str).join(', ')})`);
    if (c.consumes.length) header.push(`@Consumes(${c.consumes.map(str).join(', ')})`);
    body.push('', `${header.join(' ')}`, `class ${name}:`);
    const methodNames = new Map();
    let unknown = 0;
    for (const m of methods) {
      counts.methods++;
      let base = m.name === '?' || !m.name ? `m${++unknown}` : m.name;
      const k = (methodNames.get(base) || 0) + 1;
      methodNames.set(base, k);
      const mname = k === 1 ? base : `${base}${k}`;
      const anns = [`@${m.http}`];
      if (m.path) anns.push(`@Path(${str(m.path)})`);
      if (m.produces.length) anns.push(`@Produces(${m.produces.map(str).join(', ')})`);
      if (m.consumes.length) anns.push(`@Consumes(${m.consumes.map(str).join(', ')})`);
      for (const a of m.annotations || []) {
        if (bindings.includes(a)) anns.push(`@${a}`);
        else if (a === 'EntityGraph') anns.push(`@EntityGraph(${str(`${name}.${mname}`)})`);
      }
      const vars = [...variables(c.path), ...variables(m.path || '')];
      const params = [];
      const names = new Set();
      const pname = n => {
        let p = n, i = 1;
        while (names.has(p)) p = `${n}${++i}`;
        names.add(p);
        return ident(p);
      };
      const named = new Set();
      for (const p of m.params) {
        switch (p.kind) {
          case 'PathParam':
            if (!vars.includes(p.name)) { notes.push(`${name}.${mname}: path parameter '${p.name}' has no variable in ${c.path} ${m.path}; left out`); break; }
            named.add(p.name);
            counts.path++;
            params.push(`@PathParam(${str(p.name)}) ${pname(p.name)}: ${pathType(p.type)}`);
            break;
          case 'QueryParam':
            counts.query++;
            params.push(`@QueryParam(${str(p.name)}) ${pname(p.name)}: ${queryType(p.type)}`);
            break;
          case 'BeanParam': {
            counts.bean++;
            const b = beanName(p.type);
            usedBeans.add(p.type);
            params.push(`@BeanParam ${pname(p.name || 'search')}: ${b}`);
            break;
          }
          case 'Entity':
            counts.entity++;
            params.push(`${pname(p.name || 'entity')}: String`);
            break;
          default:
            notes.push(`${name}.${mname}: parameter kind ${p.kind} left out`);
        }
      }
      for (const v of vars) if (!named.has(v)) {
        named.add(v);
        counts.path++;
        counts.added++;
        notes.push(`${name}.${mname}: template variable '${v}' had no parameter in the corpus; a String parameter added`);
        params.push(`@PathParam(${str(v)}) ${pname(v)}: String`);
      }
      const result = m.result === 'Unit' ? 'Unit = ()' : 'String = ""';
      body.push(`  ${anns.join(' ')}`, `  def ${ident(mname)}(${params.join(', ')}): ${result}`);
    }
  }

  out.push(`package ${pkg}`, '',
    '// Generated by server-tests/gen-app.mjs from corpus/app.json (anjunar-stack\'s resource classes). Do not edit.', '',
    'import java.util.UUID', '', 'import scala.annotation.StaticAnnotation', '',
    'import com.anjunar.scalaee.reflection.annotation.reflect', 'import com.anjunar.scalaee.rs.*', '',
    '// The application\'s own annotations.');
  for (const b of bindings) out.push(`@NameBinding final class ${b} extends StaticAnnotation`);
  out.push('@reflect final class EntityGraph(val value: String) extends StaticAnnotation');
  out.push('');
  out.push('// Bean parameter classes: the fields of the application\'s AbstractSearch and two of their own.');
  const beanLines = [];
  for (const [t, n] of beans) if (usedBeans.has(t))
    beanLines.push(`final class ${n}(@QueryParam("sort") val sort: Seq[String], @QueryParam("index") val index: Option[Int], @QueryParam("limit") val limit: Option[Int], @QueryParam("q") val q: Option[String], @QueryParam("status") val status: Option[String])`);
  out.push(...beanLines);
  out.push('', '// Resource classes.', ...body, '');
  return { source: out.join('\n'), notes, counts: { ...counts, beanClasses: beanLines.length } };
}

{
  const { source, notes, counts } = render('com.anjunar.scalaee.rs.tests.server.app', false);
  const target = path.join(here, 'src', 'main', 'scala', 'com', 'anjunar', 'scalaee', 'rs', 'tests', 'server', 'app');
  fs.mkdirSync(target, { recursive: true });
  fs.writeFileSync(path.join(target, 'Resources.scala'), source);
  console.log(`server-tests app: ${JSON.stringify(counts)}`);
  for (const n of notes) console.log(`  ${n}`);
}

// RS6, B-RS6: the same classes for the size programs of bench/size, every method (serverApp) and each class with its
// first method only (serverFirst), as RS0's budget/gen.mjs wrote them for its prototype.
for (const [id, firstOnly] of [['serverApp', false], ['serverFirst', true]]) {
  const { source, counts } = render(`com.anjunar.scalaee.rs.bench.size.${id.toLowerCase()}`, firstOnly);
  const target = path.join(here, '..', 'bench', 'size', id, 'src', 'main', 'scala', 'com', 'anjunar', 'scalaee', 'rs', 'bench', 'size', id.toLowerCase());
  fs.mkdirSync(target, { recursive: true });
  fs.writeFileSync(path.join(target, 'Resources.scala'), source.replace('Generated by server-tests/gen-app.mjs', 'Generated by server-tests/gen-app.mjs for B-RS6'));
  console.log(`bench/size/${id}: ${JSON.stringify(counts)}`);
}
