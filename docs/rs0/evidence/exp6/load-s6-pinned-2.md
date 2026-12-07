# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     232.061 req/s  p50   262,0 µs  p90   493,0 µs  p99   1002,0 µs  p99.9   1600,0 µs  max    22,5 ms  errors 0
round 1 rs0-servlet string          64 conns     237.915 req/s  p50   260,0 µs  p90   495,0 µs  p99    935,0 µs  p99.9   1452,0 µs  max    23,1 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     269.792 req/s  p50   238,0 µs  p90   449,0 µs  p99    768,0 µs  p99.9   1211,0 µs  max     7,0 ms  errors 0
round 1 resteasy entity             64 conns     205.509 req/s  p50    82,0 µs  p90   385,0 µs  p99   6694,0 µs  p99.9  14947,0 µs  max    41,2 ms  errors 0
round 1 resteasy string             64 conns     202.666 req/s  p50    80,0 µs  p90   364,0 µs  p99   6335,0 µs  p99.9  11633,0 µs  max    30,3 ms  errors 0
round 1 undertow-servlet bare       64 conns     220.732 req/s  p50    82,0 µs  p90   396,0 µs  p99   5176,0 µs  p99.9  12444,0 µs  max    57,7 ms  errors 0
round 1 rs0-servlet-js entity       64 conns      20.760 req/s  p50  3046,0 µs  p90  3406,0 µs  p99   4151,0 µs  p99.9   5157,0 µs  max     7,7 ms  errors 0
round 1 rs0-servlet-js string       64 conns      25.742 req/s  p50  2407,0 µs  p90  2810,0 µs  p99   4015,0 µs  p99.9   7365,0 µs  max    17,7 ms  errors 0
round 1 scala-ee-servlet-js bare    64 conns      39.748 req/s  p50  1544,0 µs  p90  1767,0 µs  p99   2815,0 µs  p99.9   4525,0 µs  max     7,6 ms  errors 0
round 2 rs0-servlet entity          64 conns     233.366 req/s  p50   262,0 µs  p90   494,0 µs  p99    979,0 µs  p99.9   1614,0 µs  max    31,9 ms  errors 0
round 2 rs0-servlet string          64 conns     243.386 req/s  p50   257,0 µs  p90   472,0 µs  p99    916,0 µs  p99.9   1497,0 µs  max    30,2 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     274.000 req/s  p50   232,0 µs  p90   443,0 µs  p99    783,0 µs  p99.9   1312,0 µs  max    28,5 ms  errors 0
round 2 resteasy entity             64 conns     203.751 req/s  p50    80,0 µs  p90   361,0 µs  p99   6257,0 µs  p99.9  12341,0 µs  max    29,1 ms  errors 0
round 2 resteasy string             64 conns     210.817 req/s  p50    80,0 µs  p90   375,0 µs  p99   5737,0 µs  p99.9  11072,0 µs  max    31,5 ms  errors 0
round 2 undertow-servlet bare       64 conns     234.182 req/s  p50    80,0 µs  p90   383,0 µs  p99   4812,0 µs  p99.9  11046,0 µs  max    32,6 ms  errors 0
round 2 rs0-servlet-js entity       64 conns      19.944 req/s  p50  2910,0 µs  p90  3995,0 µs  p99   7601,0 µs  p99.9  16472,0 µs  max    53,8 ms  errors 0
round 2 rs0-servlet-js string       64 conns      25.748 req/s  p50  2434,0 µs  p90  2813,0 µs  p99   3496,0 µs  p99.9   5962,0 µs  max    13,4 ms  errors 0
round 2 scala-ee-servlet-js bare    64 conns      41.012 req/s  p50  1526,0 µs  p90  1693,0 µs  p99   2054,0 µs  p99.9   3129,0 µs  max     6,5 ms  errors 0
round 3 rs0-servlet entity          64 conns     227.240 req/s  p50   264,0 µs  p90   518,0 µs  p99   1011,0 µs  p99.9   1767,0 µs  max    32,1 ms  errors 0
round 3 rs0-servlet string          64 conns     240.153 req/s  p50   257,0 µs  p90   487,0 µs  p99    931,0 µs  p99.9   1586,0 µs  max    24,5 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     274.861 req/s  p50   227,0 µs  p90   444,0 µs  p99    776,0 µs  p99.9   1351,0 µs  max    20,7 ms  errors 0
round 3 resteasy entity             64 conns     204.433 req/s  p50    79,0 µs  p90   352,0 µs  p99   6379,0 µs  p99.9  12535,0 µs  max    30,5 ms  errors 0
round 3 resteasy string             64 conns     210.605 req/s  p50    78,0 µs  p90   348,0 µs  p99   6077,0 µs  p99.9  11503,0 µs  max    27,4 ms  errors 0
round 3 undertow-servlet bare       64 conns     238.004 req/s  p50    79,0 µs  p90   355,0 µs  p99   5015,0 µs  p99.9  12024,0 µs  max    34,1 ms  errors 0
round 3 rs0-servlet-js entity       64 conns      22.663 req/s  p50  2758,0 µs  p90  3098,0 µs  p99   3915,0 µs  p99.9   7116,0 µs  max    12,4 ms  errors 0
round 3 rs0-servlet-js string       64 conns      27.293 req/s  p50  2274,0 µs  p90  2550,0 µs  p99   3497,0 µs  p99.9   7677,0 µs  max    14,6 ms  errors 0
round 3 scala-ee-servlet-js bare    64 conns      40.630 req/s  p50  1533,0 µs  p90  1700,0 µs  p99   2225,0 µs  p99.9   3210,0 µs  max     6,2 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,129; string: 1,174; rs0 on the servlet / its bare servlet: 0,860; string: 0,882; RESTEasy / Undertow's bare servlet: 0,931; string: 0,918; the bare servlets, ours / Undertow's: 1,222; on Node.js, rs0 / its bare servlet: 0,522; string: 0,648; p99 rs0 1002 µs; p99 RESTEasy 6694 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,145; string: 1,154; rs0 on the servlet / its bare servlet: 0,852; string: 0,888; RESTEasy / Undertow's bare servlet: 0,870; string: 0,900; the bare servlets, ours / Undertow's: 1,170; on Node.js, rs0 / its bare servlet: 0,486; string: 0,628; p99 rs0 979 µs; p99 RESTEasy 6257 µs.
Round 3 (64 connections): rs0 on the servlet / RESTEasy: 1,112; string: 1,140; rs0 on the servlet / its bare servlet: 0,827; string: 0,874; RESTEasy / Undertow's bare servlet: 0,859; string: 0,885; the bare servlets, ours / Undertow's: 1,155; on Node.js, rs0 / its bare servlet: 0,558; string: 0,672; p99 rs0 1011 µs; p99 RESTEasy 6379 µs.
