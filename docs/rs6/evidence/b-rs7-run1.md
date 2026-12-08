# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 4 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet-js entity       64 conns      15.395 req/s  p50  3774,0 µs  p90  6063,0 µs  p99  11002,0 µs  p99.9  22447,0 µs  max    47,4 ms  errors 0
round 1 rs0-servlet-js string       64 conns      22.759 req/s  p50  2478,0 µs  p90  3912,0 µs  p99   7744,0 µs  p99.9  16622,0 µs  max    46,9 ms  errors 0
round 1 scala-ee-servlet-js bare    64 conns      41.060 req/s  p50  1525,0 µs  p90  1687,0 µs  p99   2015,0 µs  p99.9   2438,0 µs  max     3,1 ms  errors 0
round 2 rs0-servlet-js entity       64 conns      22.012 req/s  p50  2793,0 µs  p90  3361,0 µs  p99   5396,0 µs  p99.9  11611,0 µs  max    16,9 ms  errors 0
round 2 rs0-servlet-js string       64 conns      27.575 req/s  p50  2252,0 µs  p90  2623,0 µs  p99   3426,0 µs  p99.9   5407,0 µs  max    13,2 ms  errors 0
round 2 scala-ee-servlet-js bare    64 conns      40.836 req/s  p50  1526,0 µs  p90  1715,0 µs  p99   2175,0 µs  p99.9   2701,0 µs  max     3,6 ms  errors 0
round 3 rs0-servlet-js entity        4 conns      23.880 req/s  p50   160,0 µs  p90   176,0 µs  p99    311,0 µs  p99.9    476,0 µs  max     2,5 ms  errors 0
round 3 rs0-servlet-js string        4 conns      29.235 req/s  p50   130,0 µs  p90   144,0 µs  p99    282,0 µs  p99.9    440,0 µs  max     1,8 ms  errors 0
round 3 scala-ee-servlet-js bare     4 conns      42.357 req/s  p50    89,0 µs  p90    99,0 µs  p99    208,0 µs  p99.9    351,0 µs  max     1,2 ms  errors 0
```

Round 1 (64 connections): on Node.js, rs0 / its bare servlet: 0,375; string: 0,554.
Round 2 (64 connections): on Node.js, rs0 / its bare servlet: 0,539; string: 0,675.
Round 3 (4 connections): on Node.js, rs0 / its bare servlet: 0,564; string: 0,690.
