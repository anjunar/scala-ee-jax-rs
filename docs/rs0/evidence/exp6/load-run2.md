# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 28 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     273.563 req/s  p50   220,0 µs  p90   366,0 µs  p99    670,0 µs  p99.9   1113,0 µs  max     5,4 ms  errors 0
round 1 rs0-servlet string          64 conns     283.004 req/s  p50   212,0 µs  p90   356,0 µs  p99    638,0 µs  p99.9   1060,0 µs  max     5,5 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     295.274 req/s  p50   205,0 µs  p90   351,0 µs  p99    599,0 µs  p99.9    943,0 µs  max     5,4 ms  errors 0
round 1 resteasy entity             64 conns     268.152 req/s  p50    96,0 µs  p90   542,0 µs  p99   2040,0 µs  p99.9   4890,0 µs  max   141,9 ms  errors 0
round 1 resteasy string             64 conns     274.058 req/s  p50    98,0 µs  p90   502,0 µs  p99   2061,0 µs  p99.9   4578,0 µs  max   103,0 ms  errors 0
round 1 undertow-servlet bare       64 conns     312.282 req/s  p50    87,0 µs  p90   453,0 µs  p99   1825,0 µs  p99.9   3457,0 µs  max    42,7 ms  errors 0
round 1 rs0-servlet-js entity       64 conns      22.219 req/s  p50  2844,0 µs  p90  3177,0 µs  p99   3705,0 µs  p99.9   5073,0 µs  max    10,4 ms  errors 0
round 1 rs0-servlet-js string       64 conns      27.423 req/s  p50  2300,0 µs  p90  2531,0 µs  p99   2927,0 µs  p99.9   4568,0 µs  max     8,8 ms  errors 0
round 1 scala-ee-servlet-js bare    64 conns      41.309 req/s  p50  1520,0 µs  p90  1673,0 µs  p99   1903,0 µs  p99.9   3069,0 µs  max     4,2 ms  errors 0
round 2 rs0-servlet entity          64 conns     275.031 req/s  p50   216,0 µs  p90   367,0 µs  p99    697,0 µs  p99.9   1157,0 µs  max    14,3 ms  errors 0
round 2 rs0-servlet string          64 conns     278.995 req/s  p50   216,0 µs  p90   362,0 µs  p99    639,0 µs  p99.9   1080,0 µs  max     6,7 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     294.799 req/s  p50   207,0 µs  p90   349,0 µs  p99    579,0 µs  p99.9    922,0 µs  max     4,5 ms  errors 0
round 2 resteasy entity             64 conns     273.259 req/s  p50    96,0 µs  p90   506,0 µs  p99   2150,0 µs  p99.9   4540,0 µs  max   174,0 ms  errors 0
round 2 resteasy string             64 conns     280.055 req/s  p50   102,0 µs  p90   505,0 µs  p99   1872,0 µs  p99.9   3797,0 µs  max    74,0 ms  errors 0
round 2 undertow-servlet bare       64 conns     305.430 req/s  p50    92,0 µs  p90   476,0 µs  p99   1710,0 µs  p99.9   3314,0 µs  max    88,0 ms  errors 0
round 2 rs0-servlet-js entity       64 conns      22.352 req/s  p50  2757,0 µs  p90  3187,0 µs  p99   5003,0 µs  p99.9   8859,0 µs  max    13,2 ms  errors 0
round 2 rs0-servlet-js string       64 conns      27.778 req/s  p50  2266,0 µs  p90  2484,0 µs  p99   2869,0 µs  p99.9   5072,0 µs  max    16,5 ms  errors 0
round 2 scala-ee-servlet-js bare    64 conns      41.528 req/s  p50  1510,0 µs  p90  1663,0 µs  p99   1895,0 µs  p99.9   3108,0 µs  max     6,0 ms  errors 0
round 3 rs0-servlet entity          64 conns     270.815 req/s  p50   218,0 µs  p90   375,0 µs  p99    733,0 µs  p99.9   1211,0 µs  max    17,0 ms  errors 0
round 3 rs0-servlet string          64 conns     276.094 req/s  p50   217,0 µs  p90   369,0 µs  p99    681,0 µs  p99.9   1137,0 µs  max    15,0 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     295.478 req/s  p50   205,0 µs  p90   352,0 µs  p99    602,0 µs  p99.9    951,0 µs  max     5,2 ms  errors 0
round 3 resteasy entity             64 conns     274.400 req/s  p50   100,0 µs  p90   462,0 µs  p99   2220,0 µs  p99.9   4766,0 µs  max   120,5 ms  errors 0
round 3 resteasy string             64 conns     277.030 req/s  p50   103,0 µs  p90   488,0 µs  p99   1911,0 µs  p99.9   4195,0 µs  max    84,7 ms  errors 0
round 3 undertow-servlet bare       64 conns     301.246 req/s  p50    89,0 µs  p90   481,0 µs  p99   1788,0 µs  p99.9   3767,0 µs  max    62,2 ms  errors 0
round 3 rs0-servlet-js entity       64 conns      21.144 req/s  p50  2842,0 µs  p90  3448,0 µs  p99   6886,0 µs  p99.9  11519,0 µs  max    16,1 ms  errors 0
round 3 rs0-servlet-js string       64 conns      27.687 req/s  p50  2263,0 µs  p90  2514,0 µs  p99   2947,0 µs  p99.9   4304,0 µs  max    13,8 ms  errors 0
round 3 scala-ee-servlet-js bare    64 conns      41.908 req/s  p50  1491,0 µs  p90  1652,0 µs  p99   1976,0 µs  p99.9   3353,0 µs  max     7,6 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet 1,020 of RESTEasy (string 1,033), 0,926 of its bare servlet (string 0,958); RESTEasy 0,859 of Undertow's bare servlet (string 0,878); the containers' bare servlets 0,946 (ours to Undertow's); on Node.js 0,538 of its bare servlet (string 0,664). p99 rs0 670 µs, RESTEasy 2040 µs.
Round 2 (64 connections): rs0 on the servlet 1,006 of RESTEasy (string 0,996), 0,933 of its bare servlet (string 0,946); RESTEasy 0,895 of Undertow's bare servlet (string 0,917); the containers' bare servlets 0,965 (ours to Undertow's); on Node.js 0,538 of its bare servlet (string 0,669). p99 rs0 697 µs, RESTEasy 2150 µs.
Round 3 (64 connections): rs0 on the servlet 0,987 of RESTEasy (string 0,997), 0,917 of its bare servlet (string 0,934); RESTEasy 0,911 of Undertow's bare servlet (string 0,920); the containers' bare servlets 0,981 (ours to Undertow's); on Node.js 0,505 of its bare servlet (string 0,661). p99 rs0 733 µs, RESTEasy 2220 µs.
