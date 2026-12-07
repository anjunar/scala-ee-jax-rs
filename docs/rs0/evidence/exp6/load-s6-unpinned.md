# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors

Java 25.0.4.1 (Java HotSpot(TM) 64-Bit Server VM), v26.4.0, 28 processors, Windows 11; servers in processes of their own (JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up 8 s, measured 12 s; rounds with 64, 64, 64 kept-alive connections. The request: GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f, one path parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write the same bytes for every path. The budgets are judged on the first round.

```
round 1 rs0-servlet entity          64 conns     112.352 req/s  p50   364,0 µs  p90   721,0 µs  p99   8338,0 µs  p99.9  20440,0 µs  max   101,4 ms  errors 0
round 1 rs0-servlet string          64 conns     121.406 req/s  p50   342,0 µs  p90   654,0 µs  p99   7940,0 µs  p99.9  18510,0 µs  max   105,8 ms  errors 0
round 1 scala-ee-servlet bare       64 conns     133.058 req/s  p50   307,0 µs  p90   599,0 µs  p99   6265,0 µs  p99.9  21393,0 µs  max   201,8 ms  errors 0
round 1 resteasy entity             64 conns      93.798 req/s  p50   108,0 µs  p90   263,0 µs  p99  15157,0 µs  p99.9  82099,0 µs  max   239,0 ms  errors 0
round 1 resteasy string             64 conns      96.766 req/s  p50    98,0 µs  p90   214,0 µs  p99  23904,0 µs  p99.9  62512,0 µs  max   210,5 ms  errors 0
round 1 undertow-servlet bare       64 conns     124.891 req/s  p50    78,0 µs  p90   166,0 µs  p99   1744,0 µs  p99.9 103962,0 µs  max  1406,0 ms  errors 0
round 1 rs0-servlet-js entity       64 conns       6.717 req/s  p50  8105,0 µs  p90 20032,0 µs  p99  35063,0 µs  p99.9  66534,0 µs  max    73,3 ms  errors 0
round 1 rs0-servlet-js string       64 conns       8.068 req/s  p50  6605,0 µs  p90 16812,0 µs  p99  28050,0 µs  p99.9  37668,0 µs  max    63,2 ms  errors 0
round 1 scala-ee-servlet-js bare    64 conns      11.942 req/s  p50  4229,0 µs  p90 11794,0 µs  p99  19590,0 µs  p99.9  26705,0 µs  max    60,5 ms  errors 0
round 2 rs0-servlet entity          64 conns     117.988 req/s  p50   350,0 µs  p90   696,0 µs  p99   8358,0 µs  p99.9  18243,0 µs  max    45,8 ms  errors 0
round 2 rs0-servlet string          64 conns     127.312 req/s  p50   321,0 µs  p90   629,0 µs  p99   5480,0 µs  p99.9  18799,0 µs  max    56,9 ms  errors 0
round 2 scala-ee-servlet bare       64 conns     142.998 req/s  p50   289,0 µs  p90   546,0 µs  p99   2739,0 µs  p99.9  19535,0 µs  max    58,4 ms  errors 0
round 2 resteasy entity             64 conns      90.807 req/s  p50   104,0 µs  p90   223,0 µs  p99  24143,0 µs  p99.9  51980,0 µs  max   181,4 ms  errors 0
round 2 resteasy string             64 conns      92.471 req/s  p50    98,0 µs  p90   217,0 µs  p99  22714,0 µs  p99.9  47481,0 µs  max   221,7 ms  errors 0
round 2 undertow-servlet bare       64 conns     120.796 req/s  p50    78,0 µs  p90   173,0 µs  p99   2018,0 µs  p99.9  94551,0 µs  max   470,3 ms  errors 0
round 2 rs0-servlet-js entity       64 conns       6.342 req/s  p50  8394,0 µs  p90 22359,0 µs  p99  35635,0 µs  p99.9  45547,0 µs  max    67,0 ms  errors 0
round 2 rs0-servlet-js string       64 conns       7.768 req/s  p50  7159,0 µs  p90 17077,0 µs  p99  24099,0 µs  p99.9  39310,0 µs  max    76,9 ms  errors 0
round 2 scala-ee-servlet-js bare    64 conns      11.415 req/s  p50  4756,0 µs  p90 11723,0 µs  p99  17320,0 µs  p99.9  23767,0 µs  max    58,1 ms  errors 0
round 3 rs0-servlet entity          64 conns     109.954 req/s  p50   367,0 µs  p90   742,0 µs  p99   7854,0 µs  p99.9  22682,0 µs  max   103,7 ms  errors 0
round 3 rs0-servlet string          64 conns     111.791 req/s  p50   338,0 µs  p90   702,0 µs  p99   4144,0 µs  p99.9  28006,0 µs  max   189,6 ms  errors 0
round 3 scala-ee-servlet bare       64 conns     132.755 req/s  p50   297,0 µs  p90   596,0 µs  p99   2759,0 µs  p99.9  24414,0 µs  max   106,0 ms  errors 0
round 3 resteasy entity             64 conns      85.771 req/s  p50   108,0 µs  p90   252,0 µs  p99  23096,0 µs  p99.9  83747,0 µs  max   305,8 ms  errors 0
round 3 resteasy string             64 conns      84.725 req/s  p50    99,0 µs  p90   211,0 µs  p99  24608,0 µs  p99.9  50916,0 µs  max   152,8 ms  errors 0
round 3 undertow-servlet bare       64 conns     117.452 req/s  p50    80,0 µs  p90   176,0 µs  p99   1993,0 µs  p99.9 108533,0 µs  max   431,4 ms  errors 0
round 3 rs0-servlet-js entity       64 conns       6.326 req/s  p50  9789,0 µs  p90 15097,0 µs  p99  30065,0 µs  p99.9  61199,0 µs  max    84,9 ms  errors 0
round 3 rs0-servlet-js string       64 conns       8.024 req/s  p50  7062,0 µs  p90 16288,0 µs  p99  25811,0 µs  p99.9  34097,0 µs  max    46,8 ms  errors 0
round 3 scala-ee-servlet-js bare    64 conns      12.007 req/s  p50  4315,0 µs  p90 11731,0 µs  p99  18914,0 µs  p99.9  29162,0 µs  max    36,2 ms  errors 0
```

Round 1 (64 connections): rs0 on the servlet / RESTEasy: 1,198; string: 1,255; rs0 on the servlet / its bare servlet: 0,844; string: 0,912; RESTEasy / Undertow's bare servlet: 0,751; string: 0,775; the bare servlets, ours / Undertow's: 1,065; on Node.js, rs0 / its bare servlet: 0,562; string: 0,676; p99 rs0 8338 µs; p99 RESTEasy 15157 µs.
Round 2 (64 connections): rs0 on the servlet / RESTEasy: 1,299; string: 1,377; rs0 on the servlet / its bare servlet: 0,825; string: 0,890; RESTEasy / Undertow's bare servlet: 0,752; string: 0,766; the bare servlets, ours / Undertow's: 1,184; on Node.js, rs0 / its bare servlet: 0,556; string: 0,681; p99 rs0 8358 µs; p99 RESTEasy 24143 µs.
Round 3 (64 connections): rs0 on the servlet / RESTEasy: 1,282; string: 1,319; rs0 on the servlet / its bare servlet: 0,828; string: 0,842; RESTEasy / Undertow's bare servlet: 0,730; string: 0,721; the bare servlets, ours / Undertow's: 1,130; on Node.js, rs0 / its bare servlet: 0,527; string: 0,668; p99 rs0 7854 µs; p99 RESTEasy 23096 µs.
