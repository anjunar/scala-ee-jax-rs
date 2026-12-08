# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 16 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 4 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     249.995 req/s  p50   257,0 µs  p90   438,0 µs  p99    744,0 µs  p99.9   1407,0 µs  max    20,3 ms  errors 0
round 1 rs0-servlet string          64 conns     260.475 req/s  p50   253,0 µs  p90   420,0 µs  p99    674,0 µs  p99.9   1398,0 µs  max    34,0 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     276.559 req/s  p50   243,0 µs  p90   405,0 µs  p99    627,0 µs  p99.9   1095,0 µs  max    24,3 ms  errors 0
round 1 resteasy entity             64 conns     209.063 req/s  p50    77,0 µs  p90   334,0 µs  p99   6263,0 µs  p99.9  11657,0 µs  max    28,1 ms  errors 0
round 1 resteasy string             64 conns     213.473 req/s  p50    79,0 µs  p90   351,0 µs  p99   5941,0 µs  p99.9  11337,0 µs  max    27,5 ms  errors 0
round 1 undertow-servlet bare       64 conns     240.191 req/s  p50    77,0 µs  p90   373,0 µs  p99   4652,0 µs  p99.9  12267,0 µs  max    33,7 ms  errors 0
round 1 rs0-servlet-js entity       64 conns      22.274 req/s  p50  2793,0 µs  p90  3315,0 µs  p99   4371,0 µs  p99.9   6603,0 µs  max    13,6 ms  errors 0
round 1 rs0-servlet-js string       64 conns      27.800 req/s  p50  2232,0 µs  p90  2609,0 µs  p99   3513,0 µs  p99.9   6040,0 µs  max    20,0 ms  errors 0
round 1 scala-ee-servlet-js bare    64 conns      40.057 req/s  p50  1550,0 µs  p90  1778,0 µs  p99   2210,0 µs  p99.9   3539,0 µs  max     9,6 ms  errors 0
round 2 rs0-servlet entity          64 conns     247.896 req/s  p50   256,0 µs  p90   449,0 µs  p99    783,0 µs  p99.9   1391,0 µs  max    14,6 ms  errors 0
round 2 rs0-servlet string          64 conns     260.070 req/s  p50   264,0 µs  p90   410,0 µs  p99    581,0 µs  p99.9   1288,0 µs  max    29,2 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     260.458 req/s  p50   260,0 µs  p90   424,0 µs  p99    688,0 µs  p99.9   1361,0 µs  max    67,5 ms  errors 0
round 2 resteasy entity             64 conns     182.531 req/s  p50   172,0 µs  p90   631,0 µs  p99   2265,0 µs  p99.9  17627,0 µs  max   229,3 ms  errors 0
round 2 resteasy string             64 conns     195.812 req/s  p50   154,0 µs  p90   609,0 µs  p99   2055,0 µs  p99.9  15342,0 µs  max   197,7 ms  errors 0
round 2 undertow-servlet bare       64 conns     185.019 req/s  p50   130,0 µs  p90   732,0 µs  p99   3295,0 µs  p99.9   9483,0 µs  max   112,1 ms  errors 0
round 2 rs0-servlet-js entity       64 conns      18.692 req/s  p50  3143,0 µs  p90  4631,0 µs  p99   8061,0 µs  p99.9  11863,0 µs  max    16,6 ms  errors 0
round 2 rs0-servlet-js string       64 conns      21.164 req/s  p50  2849,0 µs  p90  3974,0 µs  p99   6572,0 µs  p99.9  12385,0 µs  max    23,6 ms  errors 0
round 2 scala-ee-servlet-js bare    64 conns      37.117 req/s  p50  1599,0 µs  p90  2159,0 µs  p99   3819,0 µs  p99.9   5858,0 µs  max     9,0 ms  errors 0
round 3 rs0-servlet entity           4 conns      99.687 req/s  p50    38,0 µs  p90    51,0 µs  p99     75,0 µs  p99.9    125,0 µs  max     2,1 ms  errors 0
round 3 rs0-servlet string           4 conns     100.640 req/s  p50    36,0 µs  p90    52,0 µs  p99     79,0 µs  p99.9    146,0 µs  max    17,1 ms  errors 0
round 3 scala-ee-servlet bare        4 conns     123.196 req/s  p50    31,0 µs  p90    39,0 µs  p99     56,0 µs  p99.9     95,0 µs  max     2,1 ms  errors 0
round 3 resteasy entity              4 conns     107.015 req/s  p50    36,0 µs  p90    45,0 µs  p99     64,0 µs  p99.9    104,0 µs  max     2,5 ms  errors 0
round 3 resteasy string              4 conns     100.128 req/s  p50    36,0 µs  p90    52,0 µs  p99     79,0 µs  p99.9    136,0 µs  max    23,1 ms  errors 0
round 3 undertow-servlet bare        4 conns     127.968 req/s  p50    29,0 µs  p90    39,0 µs  p99     55,0 µs  p99.9     99,0 µs  max     2,7 ms  errors 0
round 3 rs0-servlet-js entity        4 conns      22.900 req/s  p50   162,0 µs  p90   190,0 µs  p99    403,0 µs  p99.9    703,0 µs  max     2,9 ms  errors 0
round 3 rs0-servlet-js string        4 conns      28.647 req/s  p50   129,0 µs  p90   151,0 µs  p99    326,0 µs  p99.9    593,0 µs  max     2,5 ms  errors 0
round 3 scala-ee-servlet-js bare     4 conns      42.614 req/s  p50    88,0 µs  p90    97,0 µs  p99    206,0 µs  p99.9    338,0 µs  max     1,3 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,196; string: 1,220; rs0 on the servlet / its bare servlet: 0,904; string: 0,942; RESTEasy / Undertow's bare servlet: 0,870; string: 0,889; the bare servlets, ours / Undertow's: 1,151; on Node.js, rs0 / its bare servlet: 0,556; string: 0,694; p99 rs0 744 µs; p99 RESTEasy 6263 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,358; string: 1,328; rs0 on the servlet / its bare servlet: 0,952; string: 0,999; RESTEasy / Undertow's bare servlet: 0,987; string: 1,058; the bare servlets, ours / Undertow's: 1,408; on Node.js, rs0 / its bare servlet: 0,504; string: 0,570; p99 rs0 783 µs; p99 RESTEasy 2265 µs.
Round 3 (4 connections): rs0 on the servlet / RESTEasy: 0,932; string: 1,005; rs0 on the servlet / its bare servlet: 0,809; string: 0,817; RESTEasy / Undertow's bare servlet: 0,836; string: 0,782; the bare servlets, ours / Undertow's: 0,963; on Node.js, rs0 / its bare servlet: 0,537; string: 0,672; p99 rs0 75 µs; p99 RESTEasy 64 µs.
