# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     230.322 req/s  p50   267,0 µs  p90   484,0 µs  p99    965,0 µs  p99.9   1720,0 µs  max    27,3 ms  errors 0
round 1 rs0-servlet string          64 conns     239.286 req/s  p50   260,0 µs  p90   470,0 µs  p99    840,0 µs  p99.9   1607,0 µs  max    12,0 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     272.302 req/s  p50   242,0 µs  p90   411,0 µs  p99    652,0 µs  p99.9   1278,0 µs  max    39,6 ms  errors 0
round 1 resteasy entity             64 conns     194.631 req/s  p50   124,0 µs  p90   507,0 µs  p99   1999,0 µs  p99.9  33187,0 µs  max   178,7 ms  errors 0
round 2 rs0-servlet entity          64 conns     232.023 req/s  p50   268,0 µs  p90   462,0 µs  p99    866,0 µs  p99.9   1678,0 µs  max    26,7 ms  errors 0
round 2 rs0-servlet string          64 conns     240.889 req/s  p50   259,0 µs  p90   457,0 µs  p99    835,0 µs  p99.9   1659,0 µs  max    24,9 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     273.147 req/s  p50   241,0 µs  p90   413,0 µs  p99    654,0 µs  p99.9   1302,0 µs  max    26,7 ms  errors 0
round 2 resteasy entity             64 conns     194.217 req/s  p50   132,0 µs  p90   510,0 µs  p99   1805,0 µs  p99.9  32539,0 µs  max   211,0 ms  errors 0
round 3 rs0-servlet entity          64 conns     233.517 req/s  p50   271,0 µs  p90   462,0 µs  p99    848,0 µs  p99.9   1590,0 µs  max    33,3 ms  errors 0
round 3 rs0-servlet string          64 conns     242.814 req/s  p50   266,0 µs  p90   448,0 µs  p99    761,0 µs  p99.9   1498,0 µs  max    45,8 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     269.750 req/s  p50   246,0 µs  p90   425,0 µs  p99    681,0 µs  p99.9   1210,0 µs  max    37,9 ms  errors 0
round 3 resteasy entity             64 conns     187.409 req/s  p50   116,0 µs  p90   553,0 µs  p99   2025,0 µs  p99.9  34800,0 µs  max   216,1 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,183; rs0 on the servlet / its bare servlet: 0,846; string: 0,879; p99 rs0 965 µs; p99 RESTEasy 1999 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,195; rs0 on the servlet / its bare servlet: 0,849; string: 0,882; p99 rs0 866 µs; p99 RESTEasy 1805 µs.
Round 3 (64 connections): rs0 on the servlet / RESTEasy: 1,246; rs0 on the servlet / its bare servlet: 0,866; string: 0,900; p99 rs0 848 µs; p99 RESTEasy 2025 µs.
