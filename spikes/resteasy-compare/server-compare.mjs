// The comparison of the server's conformance program with RESTEasy 7.0.5 (docs/ARCHITECTURE.md 18.3), request by request:
// RS2's corpus (rc.rs2.Rs2Compare: providers, filters, mappers, variants, preconditions, the response builder) and RS6's
// (rc.rs6.Rs6Compare: resources, negotiation, shadowing, parameters, the constructor, results, exceptions, bodies,
// AsyncResponse, streams, a reader's exceptions).
//
//   node server-compare.mjs <our log or golden directory> <RESTEasy's log>
//
// Ours is the output of `sbt serverTests/run`, or server-tests/golden/ (one file per scenario); only the scenarios
// RESTEasy's log names are compared, and only the requests it sends. Both sides are normalized: content-length is dropped
// (the mock does not set it), headers compare as a multiset, Allow and Vary as sets, and the mock's Last-Modified
// (Date.toString) as an HTTP date. In `async-response` our answers are the lines `  <name> -> ...` of the scenario's
// steps, the last for each name, compared with RESTEasy's `GET /rs3/async/<name>`. A difference listed in `known` is a
// decision of ours or a trait of the mock, with its reason; any other difference fails the run, and so does a listed one
// of a compared scenario that no longer differs.

import fs from 'fs'

const [ours, theirs] = process.argv.slice(2)
if (!ours || !theirs) {
  console.error('usage: node server-compare.mjs <our log> <RESTEasy log>')
  process.exit(2)
}

/** Differences we keep, by scenario and request, with the reason (docs/rs2/report.md 4 and docs/rs6/report.md have the longer story; docs/differences-from-resteasy.md lists them all). */
const known = {
  'providers-entities|GET /rs2/entities/point [Accept: text/html]':
    'DR-14 3.8: no writer for text/html, so the type is never chosen and the answer is 406; RESTEasy chooses it and fails with 500',
  'providers-entities|GET /rs2/entities/shape':
    'DR-15 7.5: the writer is chosen for the declared type Shape; RESTEasy takes the runtime class Circle',
  'providers-entities|GET /rs2/entities/built-shape':
    'DR-15 7.5: a GenericEntity[Shape] is written as a Shape; RESTEasy takes the runtime class Circle',
  'providers-entities|POST /rs2/entities/point [Content-Type: text/x-point] <1 bytes>':
    'DR-17 7.3: a reader that fails with anything but a WebApplicationException is a 400 the client caused; RESTEasy answers 500',
  'providers-entities|POST /rs2/entities/number [Content-Type: text/plain] <9 bytes>':
    'DR-17 7.3: a number that does not parse is 400; RESTEasy answers 500',
  'providers-mappers|GET /rs2/mappers/checked':
    'DR-18 7.6: an unmapped exception goes to the container, which reports it and answers 500 bare (Spec 3.3.4); RESTEasy writes its message as the entity',
  'providers-mappers|GET /rs2/mappers/arithmetic':
    'DR-19 7.6: a mapper that throws gives 500 bare and is reported; RESTEasy throws to the container',
  'variants|GET /rs2/variants [Accept: text/plain;q=0.5, application/json;q=0.4] [Accept-Language: fr, de-CH;q=0.5]':
    'DR-21 RFC 4647 3.3.1 basic filtering, as Jersey has it: de-CH does not match the variant de; RESTEasy matches the prefix',
  'preconditions|GET /rs2/doc [If-None-Match: W/"v1"]':
    'DR-22 RFC 9110 13.1.2: If-None-Match compares weakly, so W/"v1" matches "v1" and the answer is 304; RESTEasy compares strongly',
  'preconditions|GET /rs2/doc [If-Modified-Since: Wed, 15 Nov 2023 00:00:00 GMT]':
    'DR-23 RFC 9110 15.4.5: a 304 carries the ETag a 200 would have; RESTEasy sends none',
  'preconditions|GET /rs2/doc [If-Unmodified-Since: Mon, 13 Nov 2023 00:00:00 GMT]':
    'DR-24 412 carries the entity tag where there is one; RESTEasy sends Last-Modified (RFC 9110 asks for neither)',
  'preconditions|GET /rs2/doc [If-None-Match: "v2"] [If-Modified-Since: Wed, 15 Nov 2023 00:00:00 GMT]':
    'DR-25 RFC 9110 13.2.2: If-Modified-Since is ignored when If-None-Match is present, so the answer is 200; RESTEasy answers 304',
  ...rs6(),
}

/** RS6's kept differences (docs/rs6/report.md 2), by kind, numbered as in docs/differences-from-resteasy.md: each kind's reason, then the requests that show it. */
function rs6() {
  const kinds = [
    [
      'DR-12 the runtime names what failed: a parameter that does not convert gets the status RESTEasy gives too (404 for a path, query or matrix parameter, 400 for a header, a cookie or a form field, Spec 3.2), with a plain-text message that names the parameter, the value and the type; RESTEasy answers bare and logs',
      [
        'resources|GET /widgets/abc',
        'parameters-converted|GET /params/path/1/x/123e4567-e89b-12d3-a456-426614174000/s',
        'parameters-converted|GET /params/path/1/2/not-a-uuid/s',
        'parameters-converted|GET /params/query?n=x',
        'parameters-converted|GET /params/header [X-Count: three]',
        'parameters-converted|GET /params/cookie [Cookie: session=s1; theme=light; n=two]',
        'parameters-converted|GET /params/matrix/car;n=one',
        'parameters-converted|POST /params/form [Content-Type: application/x-www-form-urlencoded] <14 bytes>',
        'parameters-converted|GET /params/money?price=12',
        'parameters-bean|GET /beans?page=zz',
        'constructor|GET /made/x',
      ],
    ],
    [
      'DR-10 required parameters (ADR-RS11): a parameter of a type that is not an Option, a collection or a default value must be in the request, or the answer is 400 with a message; RESTEasy passes 0 or null to the method',
      [
        'parameters-converted|GET /params/required',
        'parameters-converted|GET /params/header',
        'parameters-converted|GET /params/cookie [Cookie: theme=light]',
        'parameters-converted|POST /params/form [Content-Type: application/x-www-form-urlencoded] <3 bytes>',
      ],
    ],
    [
      'DR-11 a value converts or is the client\'s error: a Boolean is true or false in any case, a Char one character (7.2); RESTEasy takes Boolean.valueOf, which makes "yes" false, and passes null for a Character it cannot convert',
      ['parameters-converted|GET /params/query?b=yes', 'parameters-converted|GET /params/query?c=zz'],
    ],
    [
      'DR-5 matching by the literal characters first (6, RS0\'s R4): /widgets/count matches the method of the path count before the template {id}; RESTEasy lets every matching template of the class compete and sorts by the produced type before the template (R4), so {id} with its @Produces("text/plain") wins and answers 404 when the value does not convert',
      [
        'resources|GET /widgets/count',
        'resources|GET /widgets/ratio',
        'resources|GET /widgets/flag',
        'resources|GET /widgets/any?kind=int',
        'resources|GET /widgets/any?kind=text',
        'negotiation|GET /widgets/plain',
        'negotiation|GET /widgets/plain [Accept: text/*]',
        'negotiation|GET /widgets/count [Accept: text/*]',
        'exceptions|GET /widgets/any?kind=other',
      ],
    ],
    [
      'DR-20 a header that does not parse is the client\'s error: 400 with a message for an Accept or a Content-Type that is no media type (RFC 9110 12.5.1, 8.3); RESTEasy fails with 500 or throws to the container',
      ['resources|GET /widgets/7 [Accept: text]', 'resources|POST /widgets [Content-Type: text] <1 bytes>'],
    ],
    [
      'DR-26 OPTIONS answers with Allow and no body (RFC 9110 9.3.7); RESTEasy writes the methods as a text/plain body too (R4)',
      ['resources|OPTIONS /widgets/7'],
    ],
    [
      'DR-9 ties in negotiation: where two acceptable types have the same q and qs, the client\'s order decides, then the server\'s (D9, as in experiment 5); RESTEasy takes the order of @Produces',
      ['negotiation|GET /widgets/json [Accept: text/plain, application/json]'],
    ],
    [
      'DR-14 3.8 with the writers (F-RS2-2, as in RS2\'s corpus): no writer writes an Int as application/json, so the type is not chosen and the answer is 406; RESTEasy chooses it and fails with 500',
      ['negotiation|GET /widgets/count [Accept: application/json]'],
    ],
    [
      'DR-18 7.6, as in RS2\'s corpus: an unmapped exception is reported and answered 500 without an entity (Spec 3.3.4); RESTEasy 7.0.5 writes its message as the entity, which may say more than an answer should (R7)',
      [
        'exceptions|GET /results/broken',
        'exceptions|GET /results/crash',
        'async-response|GET /rs3/async/unmapped',
        'async-response|GET /rs3/async/throws',
      ],
    ],
    [
      'DR-17 7.3, as in RS2\'s corpus: what a reader throws goes to the exception mapper for it first (F-RS5-1, C117; equal to RESTEasy above), a WebApplicationException is answered as it is, and anything else, an IOException included, is a body that does not read: 400 with a message that names the type, not the exception\'s text; RESTEasy answers 500 with the exception\'s message',
      ['rs6-readers|POST /rs6/notes [Content-Type: text/x-note] <6 bytes>', 'rs6-readers|POST /rs6/notes [Content-Type: text/x-note] <2 bytes>'],
    ],
    [
      'DR-4 the parse of a companion (C19, rule 3) is this project\'s addition to valueOf, fromString and a constructor of one String; RESTEasy refuses the class at deployment, so no request reaches it',
      [
        'parameters-converted|GET /params/described?slug=s1&code=ab&span=1-3&color=Green&size=s',
        'parameters-converted|GET /params/described?color=Blue',
        'parameters-converted|GET /params/described?span=13',
      ],
    ],
    [
      'DR-13 UriInfo.path is relative to the base URI without a leading slash, as its documentation says and Jersey does; RESTEasy starts it with a slash',
      ['constructor|GET /made/5?v=true', 'constructor|GET /made/6'],
    ],
    [
      'DR-16 a value resumed without a type is written as application/octet-stream (3.8 turns */* into it); RESTEasy sends the wildcard */* as the Content-Type, which is no media type (RFC 9110 8.3)',
      ['async-response|GET /rs3/async/now', 'async-response|GET /rs3/async/value', 'async-response|GET /rs3/async/handled'],
    ],
    [
      'DR-27 the mock\'s trait, not RESTEasy\'s on a server: a stream that fails before anything is committed is answered 500 (8.5, the response buffer); the mock\'s response has no buffer and commits at its first byte, so its 200 with the byte written is what no container sends',
      ['streams|GET /rs3/streams/fails-early'],
    ],
  ]
  const out = {}
  for (const [why, keys] of kinds) for (const k of keys) out[k] = why
  return out
}

const headerName = /^(?:retry-after|content-type|content-language|content-length|vary|etag|last-modified|location|allow|cache-control|x-[a-z0-9-]+)$/
const setValued = new Set(['allow', 'vary'])

function sections(file) {
  const out = new Map()
  let current = null
  for (const line of fs.readFileSync(file, 'utf8').split(/\r?\n/)) {
    const m = /^=== (.+)$/.exec(line)
    if (m) {
      current = []
      out.set(m[1].trim(), current)
    } else if (current) current.push(line)
  }
  for (const [name, lines] of out) out.set(name, requestLines(name, lines))
  return out
}

function httpDate(value) {
  const zoned = value.replace(/ CEST /, ' GMT+0200 ').replace(/ CET /, ' GMT+0100 ')
  const t = Date.parse(zoned)
  return Number.isNaN(t) ? value : new Date(t).toUTCString()
}

function parse(line) {
  const arrow = line.indexOf(' -> ')
  const request = line.slice(0, arrow)
  let rest = line.slice(arrow + 4)
  let body = ''
  const bar = rest.indexOf(' | ')
  if (bar >= 0) {
    body = rest.slice(bar + 3)
    rest = rest.slice(0, bar)
  }
  if (rest.startsWith('thrown ') || rest.startsWith('refused ') || rest === 'waiting') return { request, status: rest, headers: [], body: '' }
  const space = rest.indexOf(' ')
  const status = space < 0 ? rest : rest.slice(0, space)
  const headers = []
  if (space >= 0) {
    // A header starts where a known name is followed by '='; values may hold spaces and '=' of their own.
    const words = rest.slice(space + 1).split(' ')
    for (const w of words) {
      const eq = w.indexOf('=')
      if (eq > 0 && headerName.test(w.slice(0, eq))) headers.push([w.slice(0, eq), w.slice(eq + 1)])
      else if (headers.length > 0) headers[headers.length - 1][1] += ' ' + w
    }
  }
  const normal = headers
    .filter(([n]) => n !== 'content-length')
    .map(([n, v]) => {
      if (setValued.has(n)) v = v.split(',').map((s) => s.trim()).sort().join(', ')
      if (n === 'last-modified') v = httpDate(v)
      return `${n}=${v}`
    })
    .sort()
  return { request, status, headers: normal, body }
}

const show = (a) => `${a.status} ${a.headers.join(' ')}${a.body ? ' | ' + a.body : ''}`

/** Scenarios whose answers are printed by name in the steps, `  <name> -> ...`, with the request each name stands for. */
const answeredByName = { 'async-response': (name) => `GET /rs3/async/${name}` }

/** A scenario's lines as requests: the unindented `request -> answer` lines, and for `answeredByName` the last answer of each name. */
function requestLines(scenario, lines) {
  const plain = lines.filter((l) => l.includes(' -> ') && !/^\s/.test(l))
  const byName = answeredByName[scenario]
  if (!byName) return plain
  const last = new Map()
  for (const l of lines) {
    const m = /^ {2}([a-z]+) -> (.+)$/.exec(l)
    if (m) last.set(m[1], `${byName(m[1])} -> ${m[2]}`)
  }
  return [...plain, ...last.values()]
}

function goldenSections(dir, names) {
  const out = new Map()
  for (const n of names) {
    const f = `${dir}/${n}.log`
    if (fs.existsSync(f)) out.set(n, requestLines(n, fs.readFileSync(f, 'utf8').split(/\r?\n/)))
  }
  return out
}

const resteasy = sections(theirs)
const mine = fs.statSync(ours).isDirectory() ? goldenSections(ours, [...resteasy.keys()]) : sections(ours)
let same = 0
let kept = 0
let failed = 0
const lines = []
for (const [scenario, theirLines] of resteasy) {
  const ourLines = mine.get(scenario)
  lines.push(`=== ${scenario}`)
  if (!ourLines) {
    lines.push('  MISSING in our log')
    failed++
    continue
  }
  const byRequest = new Map(ourLines.map((l) => [parse(l).request, parse(l)]))
  for (const l of theirLines) {
    const t = parse(l)
    const o = byRequest.get(t.request)
    const key = `${scenario}|${t.request}`
    if (!o) {
      lines.push(`  MISSING ${t.request}`)
      failed++
    } else if (show(o) === show(t)) {
      same++
      lines.push(`  same     ${t.request} -> ${show(o)}`)
    } else if (known[key]) {
      kept++
      lines.push(`  kept     ${t.request}`, `             ours:     ${show(o)}`, `             RESTEasy: ${show(t)}`, `             why:      ${known[key]}`)
    } else {
      failed++
      lines.push(`  DIFFERS  ${t.request}`, `             ours:     ${show(o)}`, `             RESTEasy: ${show(t)}`)
    }
  }
}
const unused = Object.keys(known).filter((k) => {
  const [scenario, request] = k.split('|')
  if (!resteasy.has(scenario)) return false
  const o = (mine.get(scenario) || []).map(parse).find((a) => a.request === request)
  const t = (resteasy.get(scenario) || []).map(parse).find((a) => a.request === request)
  return !o || !t || show(o) === show(t)
})
for (const k of unused) lines.push(`stale known difference: ${k}`)
lines.push(`${same} same, ${kept} kept differences, ${failed} unexplained`)
console.log(lines.join('\n'))
process.exit(failed > 0 || unused.length > 0 ? 1 : 0)
