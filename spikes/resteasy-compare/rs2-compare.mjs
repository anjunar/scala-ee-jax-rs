// RS2's comparison corpus (docs/ARCHITECTURE.md 18.2): the conformance program's answers (serverTests/run) next to
// RESTEasy 7.0.5's (rc.rs2.Rs2Compare), request by request.
//
//   node rs2-compare.mjs <our log or golden directory> <RESTEasy's log>
//
// Ours is the output of `sbt serverTests/run`, or server-tests/golden/ (one file per scenario); only the scenarios
// RESTEasy's log names are compared. Both sides are normalized: content-length is dropped (the mock does not set it), headers compare
// as a multiset, Allow and Vary as sets, and the mock's Last-Modified (Date.toString) as an HTTP date. A difference
// listed in `known` is a decision of ours, with its reason; any other difference fails the run.

import fs from 'fs'

const [ours, theirs] = process.argv.slice(2)
if (!ours || !theirs) {
  console.error('usage: node rs2-compare.mjs <our log> <RESTEasy log>')
  process.exit(2)
}

/** Differences we keep, by scenario and request, with the reason (docs/rs2/report.md has the longer story). */
const known = {
  'providers-entities|GET /rs2/entities/point [Accept: text/html]':
    '3.8: no writer for text/html, so the type is never chosen and the answer is 406; RESTEasy chooses it and fails with 500',
  'providers-entities|GET /rs2/entities/shape':
    '7.5: the writer is chosen for the declared type Shape; RESTEasy takes the runtime class Circle',
  'providers-entities|GET /rs2/entities/built-shape':
    '7.5: a GenericEntity[Shape] is written as a Shape; RESTEasy takes the runtime class Circle',
  'providers-entities|POST /rs2/entities/point [Content-Type: text/x-point] <1 bytes>':
    '7.3: a reader that fails with anything but a WebApplicationException is a 400 the client caused; RESTEasy answers 500',
  'providers-entities|POST /rs2/entities/number [Content-Type: text/plain] <9 bytes>':
    '7.3: a number that does not parse is 400; RESTEasy answers 500',
  'providers-mappers|GET /rs2/mappers/checked':
    '7.6: an unmapped exception goes to the container, which reports it and answers 500 bare (Spec 3.3.4); RESTEasy writes its message as the entity',
  'providers-mappers|GET /rs2/mappers/arithmetic':
    '7.6: a mapper that throws gives 500 bare and is reported; RESTEasy throws to the container',
  'variants|GET /rs2/variants [Accept: text/plain;q=0.5, application/json;q=0.4] [Accept-Language: fr, de-CH;q=0.5]':
    'RFC 4647 3.3.1 basic filtering, as Jersey has it: de-CH does not match the variant de; RESTEasy matches the prefix',
  'preconditions|GET /rs2/doc [If-None-Match: W/"v1"]':
    'RFC 9110 13.1.2: If-None-Match compares weakly, so W/"v1" matches "v1" and the answer is 304; RESTEasy compares strongly',
  'preconditions|GET /rs2/doc [If-Modified-Since: Wed, 15 Nov 2023 00:00:00 GMT]':
    'RFC 9110 15.4.5: a 304 carries the ETag a 200 would have; RESTEasy sends none',
  'preconditions|GET /rs2/doc [If-Unmodified-Since: Mon, 13 Nov 2023 00:00:00 GMT]':
    '412 carries the entity tag where there is one; RESTEasy sends Last-Modified (RFC 9110 asks for neither)',
  'preconditions|GET /rs2/doc [If-None-Match: "v2"] [If-Modified-Since: Wed, 15 Nov 2023 00:00:00 GMT]':
    'RFC 9110 13.2.2: If-Modified-Since is ignored when If-None-Match is present, so the answer is 200; RESTEasy answers 304',
}

const headerName = /^(?:content-type|content-language|content-length|vary|etag|last-modified|location|allow|cache-control|x-[a-z0-9-]+)$/
const setValued = new Set(['allow', 'vary'])

function sections(file) {
  const out = new Map()
  let current = null
  for (const line of fs.readFileSync(file, 'utf8').split(/\r?\n/)) {
    const m = /^=== (.+)$/.exec(line)
    if (m) {
      current = []
      out.set(m[1].trim(), current)
    } else if (current && line.includes(' -> ') && !/^\s/.test(line)) current.push(line)
  }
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
  if (rest.startsWith('thrown ')) return { request, status: rest, headers: [], body: '' }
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

function goldenSections(dir, names) {
  const out = new Map()
  for (const n of names) {
    const f = `${dir}/${n}.log`
    if (fs.existsSync(f)) out.set(n, fs.readFileSync(f, 'utf8').split(/\r?\n/).filter((l) => l.includes(' -> ') && !/^\s/.test(l)))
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
  const o = (mine.get(scenario) || []).map(parse).find((a) => a.request === request)
  const t = (resteasy.get(scenario) || []).map(parse).find((a) => a.request === request)
  return !o || !t || show(o) === show(t)
})
for (const k of unused) lines.push(`stale known difference: ${k}`)
lines.push(`${same} same, ${kept} kept differences, ${failed} unexplained`)
console.log(lines.join('\n'))
process.exit(failed > 0 || unused.length > 0 ? 1 : 0)
