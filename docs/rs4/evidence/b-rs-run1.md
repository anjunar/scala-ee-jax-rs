# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 4 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     233.220 req/s  p50   265,0 µs  p90   492,0 µs  p99    929,0 µs  p99.9   1578,0 µs  max    21,9 ms  errors 0
round 1 rs0-servlet string          64 conns     242.414 req/s  p50   257,0 µs  p90   486,0 µs  p99    891,0 µs  p99.9   1451,0 µs  max    42,9 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     264.306 req/s  p50   241,0 µs  p90   456,0 µs  p99    795,0 µs  p99.9   1253,0 µs  max    22,6 ms  errors 0
round 1 resteasy entity             64 conns     197.977 req/s  p50    78,0 µs  p90   334,0 µs  p99   6902,0 µs  p99.9  12988,0 µs  max    32,2 ms  errors 0
round 1 resteasy string             64 conns     204.099 req/s  p50    82,0 µs  p90   386,0 µs  p99   6294,0 µs  p99.9  14289,0 µs  max    36,5 ms  errors 0
round 1 undertow-servlet bare       64 conns     231.824 req/s  p50    78,0 µs  p90   383,0 µs  p99   4765,0 µs  p99.9  13680,0 µs  max    39,1 ms  errors 0
round 1 rs0-servlet-js entity       64 conns      21.275 req/s  p50  2955,0 µs  p90  3320,0 µs  p99   4218,0 µs  p99.9   7447,0 µs  max    12,1 ms  errors 0
round 1 rs0-servlet-js string       64 conns      26.354 req/s  p50  2393,0 µs  p90  2664,0 µs  p99   3212,0 µs  p99.9   4251,0 µs  max     7,4 ms  errors 0
round 1 scala-ee-servlet-js bare    64 conns      39.815 req/s  p50  1579,0 µs  p90  1733,0 µs  p99   2033,0 µs  p99.9   2415,0 µs  max     4,4 ms  errors 0
round 2 rs0-servlet entity          64 conns     236.395 req/s  p50   260,0 µs  p90   488,0 µs  p99    932,0 µs  p99.9   1572,0 µs  max    24,4 ms  errors 0
round 2 rs0-servlet string          64 conns     246.558 req/s  p50   249,0 µs  p90   481,0 µs  p99    890,0 µs  p99.9   1534,0 µs  max    20,2 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     269.654 req/s  p50   235,0 µs  p90   449,0 µs  p99    787,0 µs  p99.9   1296,0 µs  max    28,6 ms  errors 0
round 2 resteasy entity             64 conns     196.576 req/s  p50    80,0 µs  p90   354,0 µs  p99   6679,0 µs  p99.9  12516,0 µs  max    29,2 ms  errors 0
round 2 resteasy string             64 conns     203.110 req/s  p50    80,0 µs  p90   355,0 µs  p99   6281,0 µs  p99.9  11880,0 µs  max    26,9 ms  errors 0
round 2 undertow-servlet bare       64 conns     228.780 req/s  p50    80,0 µs  p90   388,0 µs  p99   5008,0 µs  p99.9  11102,0 µs  max    29,1 ms  errors 0
round 2 rs0-servlet-js entity       64 conns      21.223 req/s  p50  2981,0 µs  p90  3317,0 µs  p99   4204,0 µs  p99.9   5827,0 µs  max    12,4 ms  errors 0
round 2 rs0-servlet-js string       64 conns      26.852 req/s  p50  2348,0 µs  p90  2583,0 µs  p99   3092,0 µs  p99.9   4250,0 µs  max     6,3 ms  errors 0
round 2 scala-ee-servlet-js bare    64 conns      40.262 req/s  p50  1558,0 µs  p90  1710,0 µs  p99   2087,0 µs  p99.9   2845,0 µs  max     4,1 ms  errors 0
round 3 rs0-servlet entity           4 conns     106.853 req/s  p50    36,0 µs  p90    44,0 µs  p99     59,0 µs  p99.9     85,0 µs  max     2,0 ms  errors 0
round 3 rs0-servlet string           4 conns     114.197 req/s  p50    34,0 µs  p90    41,0 µs  p99     53,0 µs  p99.9     78,0 µs  max     1,9 ms  errors 0
round 3 scala-ee-servlet bare        4 conns     123.917 req/s  p50    31,0 µs  p90    38,0 µs  p99     48,0 µs  p99.9     97,0 µs  max     2,3 ms  errors 0
round 3 resteasy entity              4 conns     108.522 req/s  p50    36,0 µs  p90    42,0 µs  p99     58,0 µs  p99.9     81,0 µs  max     1,8 ms  errors 0
round 3 resteasy string              4 conns     112.694 req/s  p50    35,0 µs  p90    40,0 µs  p99     56,0 µs  p99.9     80,0 µs  max     1,9 ms  errors 0
round 3 undertow-servlet bare        4 conns     133.524 req/s  p50    29,0 µs  p90    35,0 µs  p99     46,0 µs  p99.9     78,0 µs  max     2,0 ms  errors 0
round 3 rs0-servlet-js entity        4 conns      22.624 req/s  p50   167,0 µs  p90   192,0 µs  p99    359,0 µs  p99.9    583,0 µs  max     3,0 ms  errors 0
round 3 rs0-servlet-js string        4 conns      27.888 req/s  p50   137,0 µs  p90   150,0 µs  p99    282,0 µs  p99.9    436,0 µs  max     2,2 ms  errors 0
round 3 scala-ee-servlet-js bare     4 conns      43.248 req/s  p50    89,0 µs  p90    96,0 µs  p99    179,0 µs  p99.9    277,0 µs  max     2,1 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,178; string: 1,188; rs0 on the servlet / its bare servlet: 0,882; string: 0,917; RESTEasy / Undertow's bare servlet: 0,854; string: 0,880; the bare servlets, ours / Undertow's: 1,140; on Node.js, rs0 / its bare servlet: 0,534; string: 0,662; p99 rs0 929 µs; p99 RESTEasy 6902 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,203; string: 1,214; rs0 on the servlet / its bare servlet: 0,877; string: 0,914; RESTEasy / Undertow's bare servlet: 0,859; string: 0,888; the bare servlets, ours / Undertow's: 1,179; on Node.js, rs0 / its bare servlet: 0,527; string: 0,667; p99 rs0 932 µs; p99 RESTEasy 6679 µs.
Round 3 (4 connections): rs0 on the servlet / RESTEasy: 0,985; string: 1,013; rs0 on the servlet / its bare servlet: 0,862; string: 0,922; RESTEasy / Undertow's bare servlet: 0,813; string: 0,844; the bare servlets, ours / Undertow's: 0,928; on Node.js, rs0 / its bare servlet: 0,523; string: 0,645; p99 rs0 59 µs; p99 RESTEasy 58 µs.
