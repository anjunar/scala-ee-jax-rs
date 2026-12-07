# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     230.345 req/s  p50   265,0 µs  p90   499,0 µs  p99   1004,0 µs  p99.9   1598,0 µs  max    18,9 ms  errors 0
round 1 rs0-servlet string          64 conns     242.101 req/s  p50   254,0 µs  p90   479,0 µs  p99    952,0 µs  p99.9   1555,0 µs  max    16,2 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     274.346 req/s  p50   228,0 µs  p90   443,0 µs  p99    794,0 µs  p99.9   1325,0 µs  max     7,4 ms  errors 0
round 1 resteasy entity             64 conns     201.807 req/s  p50    78,0 µs  p90   343,0 µs  p99   6588,0 µs  p99.9  12018,0 µs  max    29,0 ms  errors 0
round 2 rs0-servlet entity          64 conns     232.416 req/s  p50   265,0 µs  p90   492,0 µs  p99    980,0 µs  p99.9   1627,0 µs  max    38,1 ms  errors 0
round 2 rs0-servlet string          64 conns     232.880 req/s  p50   263,0 µs  p90   505,0 µs  p99   1004,0 µs  p99.9   1688,0 µs  max    21,0 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     255.547 req/s  p50   236,0 µs  p90   488,0 µs  p99    937,0 µs  p99.9   1719,0 µs  max    32,7 ms  errors 0
round 2 resteasy entity             64 conns     193.978 req/s  p50    80,0 µs  p90   345,0 µs  p99   6861,0 µs  p99.9  12791,0 µs  max    29,1 ms  errors 0
round 3 rs0-servlet entity          64 conns     221.500 req/s  p50   281,0 µs  p90   518,0 µs  p99    982,0 µs  p99.9   1625,0 µs  max    32,4 ms  errors 0
round 3 rs0-servlet string          64 conns     241.928 req/s  p50   265,0 µs  p90   465,0 µs  p99    750,0 µs  p99.9   1387,0 µs  max    18,3 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     273.712 req/s  p50   246,0 µs  p90   418,0 µs  p99    620,0 µs  p99.9   1025,0 µs  max     4,2 ms  errors 0
round 3 resteasy entity             64 conns     188.000 req/s  p50   136,0 µs  p90   677,0 µs  p99   2140,0 µs  p99.9  14389,0 µs  max   235,6 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,141; rs0 on the servlet / its bare servlet: 0,840; string: 0,882; p99 rs0 1004 µs; p99 RESTEasy 6588 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,198; rs0 on the servlet / its bare servlet: 0,909; string: 0,911; p99 rs0 980 µs; p99 RESTEasy 6861 µs.
Round 3 (64 connections): rs0 on the servlet / RESTEasy: 1,178; rs0 on the servlet / its bare servlet: 0,809; string: 0,884; p99 rs0 982 µs; p99 RESTEasy 2140 µs.
