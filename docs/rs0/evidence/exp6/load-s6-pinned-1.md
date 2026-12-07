# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     230.515 req/s  p50   265,0 µs  p90   497,0 µs  p99    992,0 µs  p99.9   1621,0 µs  max    39,6 ms  errors 0
round 1 rs0-servlet string          64 conns     240.954 req/s  p50   256,0 µs  p90   481,0 µs  p99    922,0 µs  p99.9   1566,0 µs  max     4,7 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     272.919 req/s  p50   229,0 µs  p90   447,0 µs  p99    805,0 µs  p99.9   1345,0 µs  max    37,2 ms  errors 0
round 1 resteasy entity             64 conns     202.054 req/s  p50    79,0 µs  p90   360,0 µs  p99   7100,0 µs  p99.9  15023,0 µs  max    34,3 ms  errors 0
round 1 resteasy string             64 conns     208.856 req/s  p50    81,0 µs  p90   366,0 µs  p99   5933,0 µs  p99.9  12347,0 µs  max    29,8 ms  errors 0
round 1 undertow-servlet bare       64 conns     234.270 req/s  p50    78,0 µs  p90   370,0 µs  p99   5001,0 µs  p99.9  11338,0 µs  max    27,9 ms  errors 0
round 1 rs0-servlet-js entity       64 conns      21.940 req/s  p50  2845,0 µs  p90  3226,0 µs  p99   4279,0 µs  p99.9   7950,0 µs  max    16,9 ms  errors 0
round 1 rs0-servlet-js string       64 conns      27.207 req/s  p50  2285,0 µs  p90  2574,0 µs  p99   3429,0 µs  p99.9   7919,0 µs  max    13,6 ms  errors 0
round 1 scala-ee-servlet-js bare    64 conns      40.236 req/s  p50  1549,0 µs  p90  1727,0 µs  p99   2198,0 µs  p99.9   3739,0 µs  max     4,9 ms  errors 0
round 2 rs0-servlet entity          64 conns     227.043 req/s  p50   267,0 µs  p90   510,0 µs  p99   1024,0 µs  p99.9   1829,0 µs  max    32,1 ms  errors 0
round 2 rs0-servlet string          64 conns     234.472 req/s  p50   260,0 µs  p90   500,0 µs  p99    997,0 µs  p99.9   1737,0 µs  max    19,3 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     273.615 req/s  p50   230,0 µs  p90   445,0 µs  p99    786,0 µs  p99.9   1323,0 µs  max    32,5 ms  errors 0
round 2 resteasy entity             64 conns     198.629 req/s  p50    77,0 µs  p90   357,0 µs  p99   8015,0 µs  p99.9  17201,0 µs  max    42,3 ms  errors 0
round 2 resteasy string             64 conns     207.315 req/s  p50    78,0 µs  p90   348,0 µs  p99   6308,0 µs  p99.9  12189,0 µs  max    30,5 ms  errors 0
round 2 undertow-servlet bare       64 conns     227.541 req/s  p50    82,0 µs  p90   392,0 µs  p99   4983,0 µs  p99.9  11025,0 µs  max    28,8 ms  errors 0
round 2 rs0-servlet-js entity       64 conns      22.130 req/s  p50  2828,0 µs  p90  3252,0 µs  p99   4047,0 µs  p99.9   7141,0 µs  max    15,4 ms  errors 0
round 2 rs0-servlet-js string       64 conns      26.094 req/s  p50  2421,0 µs  p90  2738,0 µs  p99   3290,0 µs  p99.9   4058,0 µs  max     7,5 ms  errors 0
round 2 scala-ee-servlet-js bare    64 conns      40.675 req/s  p50  1532,0 µs  p90  1725,0 µs  p99   2189,0 µs  p99.9   2997,0 µs  max     5,4 ms  errors 0
round 3 rs0-servlet entity          64 conns     232.115 req/s  p50   257,0 µs  p90   505,0 µs  p99    959,0 µs  p99.9   1662,0 µs  max    20,3 ms  errors 0
round 3 rs0-servlet string          64 conns     245.118 req/s  p50   251,0 µs  p90   470,0 µs  p99    919,0 µs  p99.9   1612,0 µs  max    35,5 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     277.165 req/s  p50   223,0 µs  p90   441,0 µs  p99    776,0 µs  p99.9   1348,0 µs  max    26,8 ms  errors 0
round 3 resteasy entity             64 conns     202.903 req/s  p50    80,0 µs  p90   357,0 µs  p99   6229,0 µs  p99.9  11980,0 µs  max    31,0 ms  errors 0
round 3 resteasy string             64 conns     201.605 req/s  p50    82,0 µs  p90   368,0 µs  p99   6280,0 µs  p99.9  11821,0 µs  max    35,2 ms  errors 0
round 3 undertow-servlet bare       64 conns     235.163 req/s  p50    77,0 µs  p90   388,0 µs  p99   4453,0 µs  p99.9  14338,0 µs  max    38,1 ms  errors 0
round 3 rs0-servlet-js entity       64 conns      20.857 req/s  p50  3020,0 µs  p90  3419,0 µs  p99   4289,0 µs  p99.9   6717,0 µs  max    11,5 ms  errors 0
round 3 rs0-servlet-js string       64 conns      27.493 req/s  p50  2273,0 µs  p90  2539,0 µs  p99   3271,0 µs  p99.9   6833,0 µs  max    12,9 ms  errors 0
round 3 scala-ee-servlet-js bare    64 conns      40.736 req/s  p50  1520,0 µs  p90  1714,0 µs  p99   2224,0 µs  p99.9   3328,0 µs  max    14,0 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,141; string: 1,154; rs0 on the servlet / its bare servlet: 0,845; string: 0,883; RESTEasy / Undertow's bare servlet: 0,862; string: 0,892; the bare servlets, ours / Undertow's: 1,165; on Node.js, rs0 / its bare servlet: 0,545; string: 0,676; p99 rs0 992 µs; p99 RESTEasy 7100 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,143; string: 1,131; rs0 on the servlet / its bare servlet: 0,830; string: 0,857; RESTEasy / Undertow's bare servlet: 0,873; string: 0,911; the bare servlets, ours / Undertow's: 1,202; on Node.js, rs0 / its bare servlet: 0,544; string: 0,642; p99 rs0 1024 µs; p99 RESTEasy 8015 µs.
Round 3 (64 connections): rs0 on the servlet / RESTEasy: 1,144; string: 1,216; rs0 on the servlet / its bare servlet: 0,837; string: 0,884; RESTEasy / Undertow's bare servlet: 0,863; string: 0,857; the bare servlets, ours / Undertow's: 1,179; on Node.js, rs0 / its bare servlet: 0,512; string: 0,675; p99 rs0 959 µs; p99 RESTEasy 6229 µs.
