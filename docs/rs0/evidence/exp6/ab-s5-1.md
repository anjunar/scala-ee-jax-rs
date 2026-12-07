# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     204.856 req/s  p50   280,0 µs  p90   594,0 µs  p99   1283,0 µs  p99.9   2454,0 µs  max    60,8 ms  errors 0
round 1 rs0-servlet string          64 conns     235.743 req/s  p50   257,0 µs  p90   506,0 µs  p99    966,0 µs  p99.9   1555,0 µs  max    12,7 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     266.843 req/s  p50   232,0 µs  p90   466,0 µs  p99    818,0 µs  p99.9   1287,0 µs  max    24,9 ms  errors 0
round 1 resteasy entity             64 conns     196.195 req/s  p50    80,0 µs  p90   352,0 µs  p99   6802,0 µs  p99.9  12750,0 µs  max    32,6 ms  errors 0
round 2 rs0-servlet entity          64 conns     221.998 req/s  p50   271,0 µs  p90   535,0 µs  p99   1058,0 µs  p99.9   1788,0 µs  max    25,2 ms  errors 0
round 2 rs0-servlet string          64 conns     239.029 req/s  p50   264,0 µs  p90   475,0 µs  p99    884,0 µs  p99.9   1465,0 µs  max    31,6 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     264.089 req/s  p50   240,0 µs  p90   454,0 µs  p99    773,0 µs  p99.9   1385,0 µs  max    48,1 ms  errors 0
round 2 resteasy entity             64 conns     205.066 req/s  p50    82,0 µs  p90   375,0 µs  p99   6053,0 µs  p99.9  12063,0 µs  max    27,2 ms  errors 0
round 3 rs0-servlet entity          64 conns     234.386 req/s  p50   259,0 µs  p90   487,0 µs  p99   1012,0 µs  p99.9   1606,0 µs  max    13,1 ms  errors 0
round 3 rs0-servlet string          64 conns     242.575 req/s  p50   255,0 µs  p90   475,0 µs  p99    935,0 µs  p99.9   1551,0 µs  max    24,2 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     276.286 req/s  p50   227,0 µs  p90   441,0 µs  p99    790,0 µs  p99.9   1309,0 µs  max    31,6 ms  errors 0
round 3 resteasy entity             64 conns     202.262 req/s  p50    78,0 µs  p90   341,0 µs  p99   6482,0 µs  p99.9  11799,0 µs  max    28,6 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,044; rs0 on the servlet / its bare servlet: 0,768; string: 0,883; p99 rs0 1283 µs; p99 RESTEasy 6802 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,083; rs0 on the servlet / its bare servlet: 0,841; string: 0,905; p99 rs0 1058 µs; p99 RESTEasy 6053 µs.
Round 3 (64 connections): rs0 on the servlet / RESTEasy: 1,159; rs0 on the servlet / its bare servlet: 0,848; string: 0,878; p99 rs0 1012 µs; p99 RESTEasy 6482 µs.
