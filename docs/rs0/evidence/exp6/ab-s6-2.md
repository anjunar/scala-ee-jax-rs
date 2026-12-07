# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     210.804 req/s  p50   286,0 µs  p90   522,0 µs  p99   1095,0 µs  p99.9   2667,0 µs  max    72,5 ms  errors 0
round 1 rs0-servlet string          64 conns     194.080 req/s  p50   290,0 µs  p90   538,0 µs  p99   1281,0 µs  p99.9   8300,0 µs  max   141,8 ms  errors 0
round 1 scala-ee-servlet bare       64 conns      90.018 req/s  p50   408,0 µs  p90  1167,0 µs  p99   7179,0 µs  p99.9  31441,0 µs  max   131,8 ms  errors 0
round 1 resteasy entity             64 conns     183.211 req/s  p50   165,0 µs  p90   616,0 µs  p99   2034,0 µs  p99.9  21986,0 µs  max   239,0 ms  errors 0
round 2 rs0-servlet entity          64 conns     230.199 req/s  p50   273,0 µs  p90   486,0 µs  p99    922,0 µs  p99.9   1554,0 µs  max    24,9 ms  errors 0
round 2 rs0-servlet string          64 conns     222.185 req/s  p50   285,0 µs  p90   503,0 µs  p99    949,0 µs  p99.9   1973,0 µs  max    43,8 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     257.684 req/s  p50   254,0 µs  p90   442,0 µs  p99    730,0 µs  p99.9   1560,0 µs  max    93,7 ms  errors 0
round 2 resteasy entity             64 conns     144.078 req/s  p50   155,0 µs  p90   711,0 µs  p99   3467,0 µs  p99.9  31388,0 µs  max   366,8 ms  errors 0
round 3 rs0-servlet entity          64 conns      81.602 req/s  p50   409,0 µs  p90  1295,0 µs  p99   9181,0 µs  p99.9  33007,0 µs  max   109,7 ms  errors 0
round 3 rs0-servlet string          64 conns     231.463 req/s  p50   269,0 µs  p90   476,0 µs  p99    903,0 µs  p99.9   2243,0 µs  max    61,3 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     271.796 req/s  p50   248,0 µs  p90   421,0 µs  p99    625,0 µs  p99.9   1037,0 µs  max     7,3 ms  errors 0
round 3 resteasy entity             64 conns     182.524 req/s  p50   188,0 µs  p90   629,0 µs  p99   2081,0 µs  p99.9  18999,0 µs  max   226,3 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,151; rs0 on the servlet / its bare servlet: 2,342; string: 2,156; p99 rs0 1095 µs; p99 RESTEasy 2034 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,598; rs0 on the servlet / its bare servlet: 0,893; string: 0,862; p99 rs0 922 µs; p99 RESTEasy 3467 µs.
Round 3 (64 connections): rs0 on the servlet / RESTEasy: 0,447; rs0 on the servlet / its bare servlet: 0,300; string: 0,852; p99 rs0 9181 µs; p99 RESTEasy 2081 µs.
