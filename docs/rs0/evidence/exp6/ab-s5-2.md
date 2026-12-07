# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     214.111 req/s  p50   291,0 µs  p90   528,0 µs  p99   1009,0 µs  p99.9   1950,0 µs  max    47,3 ms  errors 0
round 1 rs0-servlet string          64 conns     222.182 req/s  p50   282,0 µs  p90   512,0 µs  p99    978,0 µs  p99.9   1825,0 µs  max    54,4 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     260.982 req/s  p50   253,0 µs  p90   450,0 µs  p99    721,0 µs  p99.9   1281,0 µs  max    15,0 ms  errors 0
round 1 resteasy entity             64 conns     178.698 req/s  p50   199,0 µs  p90   654,0 µs  p99   2197,0 µs  p99.9  18503,0 µs  max   181,6 ms  errors 0
round 2 rs0-servlet entity          64 conns     218.307 req/s  p50   289,0 µs  p90   516,0 µs  p99    962,0 µs  p99.9   1709,0 µs  max    17,3 ms  errors 0
round 2 rs0-servlet string          64 conns     241.826 req/s  p50   270,0 µs  p90   452,0 µs  p99    742,0 µs  p99.9   1439,0 µs  max    50,5 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     253.388 req/s  p50   257,0 µs  p90   455,0 µs  p99    769,0 µs  p99.9   1515,0 µs  max    73,2 ms  errors 0
round 2 resteasy entity             64 conns     187.946 req/s  p50   169,0 µs  p90   626,0 µs  p99   2027,0 µs  p99.9  18988,0 µs  max   218,1 ms  errors 0
round 3 rs0-servlet entity          64 conns     198.158 req/s  p50   303,0 µs  p90   578,0 µs  p99   1240,0 µs  p99.9   3015,0 µs  max    60,7 ms  errors 0
round 3 rs0-servlet string          64 conns     235.635 req/s  p50   270,0 µs  p90   480,0 µs  p99    822,0 µs  p99.9   1504,0 µs  max    21,7 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     267.139 req/s  p50   247,0 µs  p90   429,0 µs  p99    679,0 µs  p99.9   1310,0 µs  max    35,8 ms  errors 0
round 3 resteasy entity             64 conns     170.829 req/s  p50   179,0 µs  p90   697,0 µs  p99   2608,0 µs  p99.9  18246,0 µs  max   215,9 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,198; rs0 on the servlet / its bare servlet: 0,820; string: 0,851; p99 rs0 1009 µs; p99 RESTEasy 2197 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,162; rs0 on the servlet / its bare servlet: 0,862; string: 0,954; p99 rs0 962 µs; p99 RESTEasy 2027 µs.
Round 3 (64 connections): rs0 on the servlet / RESTEasy: 1,160; rs0 on the servlet / its bare servlet: 0,742; string: 0,882; p99 rs0 1240 µs; p99 RESTEasy 2608 µs.
