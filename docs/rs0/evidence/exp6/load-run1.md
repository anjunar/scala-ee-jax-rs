# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 28 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 4 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     267.031 req/s  p50   223,0 µs  p90   380,0 µs  p99    703,0 µs  p99.9   1131,0 µs  max     5,1 ms  errors 0
round 1 rs0-servlet string          64 conns     273.150 req/s  p50   220,0 µs  p90   372,0 µs  p99    651,0 µs  p99.9   1087,0 µs  max     6,0 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     300.831 req/s  p50   201,0 µs  p90   343,0 µs  p99    582,0 µs  p99.9    895,0 µs  max     4,5 ms  errors 0
round 1 resteasy entity             64 conns     271.165 req/s  p50   109,0 µs  p90   503,0 µs  p99   1878,0 µs  p99.9   3875,0 µs  max   144,2 ms  errors 0
round 1 resteasy string             64 conns     288.877 req/s  p50    94,0 µs  p90   495,0 µs  p99   1946,0 µs  p99.9   4025,0 µs  max   124,4 ms  errors 0
round 1 undertow-servlet bare       64 conns     314.594 req/s  p50    88,0 µs  p90   419,0 µs  p99   1895,0 µs  p99.9   3845,0 µs  max    72,5 ms  errors 0
round 1 rs0-servlet-js entity       64 conns      22.719 req/s  p50  2785,0 µs  p90  3091,0 µs  p99   3516,0 µs  p99.9   4949,0 µs  max     7,1 ms  errors 0
round 1 rs0-servlet-js string       64 conns      27.268 req/s  p50  2309,0 µs  p90  2549,0 µs  p99   2907,0 µs  p99.9   4173,0 µs  max    10,4 ms  errors 0
round 1 scala-ee-servlet-js bare    64 conns      41.575 req/s  p50  1509,0 µs  p90  1666,0 µs  p99   1900,0 µs  p99.9   2710,0 µs  max     4,1 ms  errors 0
round 2 rs0-servlet entity          64 conns     273.775 req/s  p50   219,0 µs  p90   364,0 µs  p99    691,0 µs  p99.9   1193,0 µs  max    17,5 ms  errors 0
round 2 rs0-servlet string          64 conns     282.659 req/s  p50   212,0 µs  p90   357,0 µs  p99    649,0 µs  p99.9   1117,0 µs  max    14,7 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     293.194 req/s  p50   206,0 µs  p90   357,0 µs  p99    621,0 µs  p99.9    964,0 µs  max     4,6 ms  errors 0
round 2 resteasy entity             64 conns     272.777 req/s  p50    99,0 µs  p90   385,0 µs  p99   2527,0 µs  p99.9   6044,0 µs  max   158,2 ms  errors 0
round 2 resteasy string             64 conns     282.897 req/s  p50    99,0 µs  p90   514,0 µs  p99   1887,0 µs  p99.9   3822,0 µs  max    56,4 ms  errors 0
round 2 undertow-servlet bare       64 conns     313.810 req/s  p50    91,0 µs  p90   467,0 µs  p99   1572,0 µs  p99.9   3239,0 µs  max    75,4 ms  errors 0
round 2 rs0-servlet-js entity       64 conns      22.374 req/s  p50  2829,0 µs  p90  3140,0 µs  p99   3610,0 µs  p99.9   5063,0 µs  max     7,8 ms  errors 0
round 2 rs0-servlet-js string       64 conns      27.614 req/s  p50  2277,0 µs  p90  2523,0 µs  p99   2941,0 µs  p99.9   4263,0 µs  max     7,4 ms  errors 0
round 2 scala-ee-servlet-js bare    64 conns      39.500 req/s  p50  1577,0 µs  p90  1799,0 µs  p99   2292,0 µs  p99.9   3630,0 µs  max     4,9 ms  errors 0
round 3 rs0-servlet entity           4 conns      99.385 req/s  p50    37,0 µs  p90    51,0 µs  p99     73,0 µs  p99.9    122,0 µs  max     4,0 ms  errors 0
round 3 rs0-servlet string           4 conns     102.096 req/s  p50    35,0 µs  p90    50,0 µs  p99     83,0 µs  p99.9    158,0 µs  max     2,6 ms  errors 0
round 3 scala-ee-servlet bare        4 conns      89.438 req/s  p50    41,0 µs  p90    64,0 µs  p99     95,0 µs  p99.9    167,0 µs  max     5,8 ms  errors 0
round 3 resteasy entity              4 conns     104.346 req/s  p50    35,0 µs  p90    49,0 µs  p99     82,0 µs  p99.9    133,0 µs  max     2,0 ms  errors 0
round 3 resteasy string              4 conns     112.476 req/s  p50    33,0 µs  p90    44,0 µs  p99     70,0 µs  p99.9    125,0 µs  max     1,9 ms  errors 0
round 3 undertow-servlet bare        4 conns     126.444 req/s  p50    29,0 µs  p90    42,0 µs  p99     57,0 µs  p99.9    105,0 µs  max     2,2 ms  errors 0
round 3 rs0-servlet-js entity        4 conns      23.485 req/s  p50   161,0 µs  p90   180,0 µs  p99    328,0 µs  p99.9    483,0 µs  max     2,3 ms  errors 0
round 3 rs0-servlet-js string        4 conns      29.207 req/s  p50   130,0 µs  p90   145,0 µs  p99    259,0 µs  p99.9    378,0 µs  max     2,0 ms  errors 0
round 3 scala-ee-servlet-js bare     4 conns      42.985 req/s  p50    89,0 µs  p90    95,0 µs  p99    178,0 µs  p99.9    267,0 µs  max     2,0 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet 0,985 of RESTEasy (string 0,946), 0,888 of its bare servlet (string 0,908); RESTEasy 0,862 of Undertow's bare servlet (string 0,918); the containers' bare servlets 0,956 (ours to Undertow's); on Node.js 0,546 of its bare servlet (string 0,656). p99 rs0 703 µs, RESTEasy 1878 µs.
Round 2 (64 connections): rs0 on the servlet 1,004 of RESTEasy (string 0,999), 0,934 of its bare servlet (string 0,964); RESTEasy 0,869 of Undertow's bare servlet (string 0,901); the containers' bare servlets 0,934 (ours to Undertow's); on Node.js 0,566 of its bare servlet (string 0,699). p99 rs0 691 µs, RESTEasy 2527 µs.
Round 3 (4 connections): rs0 on the servlet 0,952 of RESTEasy (string 0,908), 1,111 of its bare servlet (string 1,142); RESTEasy 0,825 of Undertow's bare servlet (string 0,890); the containers' bare servlets 0,707 (ours to Undertow's); on Node.js 0,546 of its bare servlet (string 0,679). p99 rs0 73 µs, RESTEasy 82 µs.
