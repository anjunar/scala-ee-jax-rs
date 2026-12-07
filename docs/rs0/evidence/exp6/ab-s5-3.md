# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     231.320 req/s  p50   275,0 µs  p90   472,0 µs  p99    843,0 µs  p99.9   1469,0 µs  max    24,6 ms  errors 0
round 1 rs0-servlet string          64 conns     231.515 req/s  p50   269,0 µs  p90   481,0 µs  p99    941,0 µs  p99.9   1830,0 µs  max    39,2 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     266.488 req/s  p50   249,0 µs  p90   431,0 µs  p99    680,0 µs  p99.9   1177,0 µs  max    36,2 ms  errors 0
round 1 resteasy entity             64 conns     190.545 req/s  p50   127,0 µs  p90   532,0 µs  p99   2093,0 µs  p99.9  30793,0 µs  max   169,2 ms  errors 0
round 2 rs0-servlet entity          64 conns     233.576 req/s  p50   271,0 µs  p90   465,0 µs  p99    847,0 µs  p99.9   1506,0 µs  max    42,5 ms  errors 0
round 2 rs0-servlet string          64 conns     240.970 req/s  p50   266,0 µs  p90   459,0 µs  p99    783,0 µs  p99.9   1427,0 µs  max    20,7 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     273.855 req/s  p50   246,0 µs  p90   414,0 µs  p99    628,0 µs  p99.9   1089,0 µs  max    19,8 ms  errors 0
round 2 resteasy entity             64 conns     194.932 req/s  p50   129,0 µs  p90   510,0 µs  p99   1845,0 µs  p99.9  32056,0 µs  max   215,0 ms  errors 0
round 3 rs0-servlet entity          64 conns     227.282 req/s  p50   274,0 µs  p90   480,0 µs  p99    925,0 µs  p99.9   1694,0 µs  max    40,4 ms  errors 0
round 3 rs0-servlet string          64 conns     239.363 req/s  p50   261,0 µs  p90   461,0 µs  p99    854,0 µs  p99.9   1648,0 µs  max    43,1 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     271.907 req/s  p50   244,0 µs  p90   411,0 µs  p99    652,0 µs  p99.9   1216,0 µs  max    23,4 ms  errors 0
round 3 resteasy entity             64 conns     192.933 req/s  p50   121,0 µs  p90   510,0 µs  p99   1916,0 µs  p99.9  33335,0 µs  max   211,4 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,214; rs0 on the servlet / its bare servlet: 0,868; string: 0,869; p99 rs0 843 µs; p99 RESTEasy 2093 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,198; rs0 on the servlet / its bare servlet: 0,853; string: 0,880; p99 rs0 847 µs; p99 RESTEasy 1845 µs.
Round 3 (64 connections): rs0 on the servlet / RESTEasy: 1,178; rs0 on the servlet / its bare servlet: 0,836; string: 0,880; p99 rs0 925 µs; p99 RESTEasy 1916 µs.
