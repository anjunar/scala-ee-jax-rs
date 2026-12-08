# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 4 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet-js entity       64 conns      18.820 req/s  p50  3051,0 µs  p90  4639,0 µs  p99   8211,0 µs  p99.9  17427,0 µs  max    45,7 ms  errors 0
round 1 rs0-servlet-js string       64 conns      22.001 req/s  p50  2658,0 µs  p90  3991,0 µs  p99   6489,0 µs  p99.9  13236,0 µs  max    23,7 ms  errors 0
round 1 scala-ee-servlet-js bare    64 conns      40.300 req/s  p50  1538,0 µs  p90  1765,0 µs  p99   2363,0 µs  p99.9   3821,0 µs  max    13,9 ms  errors 0
round 2 rs0-servlet-js entity       64 conns      18.867 req/s  p50  3103,0 µs  p90  4144,0 µs  p99   7820,0 µs  p99.9  23715,0 µs  max   118,3 ms  errors 0
round 2 rs0-servlet-js string       64 conns      25.783 req/s  p50  2453,0 µs  p90  2770,0 µs  p99   3347,0 µs  p99.9   3874,0 µs  max     5,7 ms  errors 0
round 2 scala-ee-servlet-js bare    64 conns      41.634 req/s  p50  1509,0 µs  p90  1647,0 µs  p99   1959,0 µs  p99.9   2406,0 µs  max     3,9 ms  errors 0
round 3 rs0-servlet-js entity        4 conns      22.500 req/s  p50   163,0 µs  p90   202,0 µs  p99    418,0 µs  p99.9    850,0 µs  max     2,6 ms  errors 0
round 3 rs0-servlet-js string        4 conns      26.559 req/s  p50   132,0 µs  p90   175,0 µs  p99    394,0 µs  p99.9   1024,0 µs  max    37,9 ms  errors 0
round 3 scala-ee-servlet-js bare     4 conns      41.924 req/s  p50    91,0 µs  p90   101,0 µs  p99    211,0 µs  p99.9    298,0 µs  max     1,8 ms  errors 0
```

Round 1 (64 connections): on Node.js, rs0 / its bare servlet: 0,467; string: 0,546.
Round 2 (64 connections): on Node.js, rs0 / its bare servlet: 0,453; string: 0,619.
Round 3 (4 connections): on Node.js, rs0 / its bare servlet: 0,537; string: 0,634.
