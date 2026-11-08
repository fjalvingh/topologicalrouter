# End-to-end results: Java against Python

Each board of `boards/` routed by the Python's command line and by the Java's, with the same
settings (the defaults: seed 0, raced variants one per worker, so 8; `--workers 8` for both), on
one machine (48 cores, Linux; Python 3.13 with numba 0.68, Java 25). "Check of the SES" is the
independent check of the written session file (`io/check.py` `measure`, the line the CLI prints):
OK or VIOLATIONS, and the smallest gaps it measured (rule 0.2 mm; blinkSP1 0.150012). Copper is
`stats["copper"]` (traces that coincide counted once). Wall time is the whole command, from the
shell (the JVM's start included). Made with `tools/dump_route.py`, `bench.DumpRoute` and
`tools/compare_routes.py`.

| Board | | routed | vias | copper (mm) | check of the SES | smallest gap trace-pad / trace-trace (mm) | wall (s) |
|---|---|---|---|---|---|---|---|
| Word of RAM | Python | 85/85 | 0 | 1933.3 | OK, 0 crossings | 0.2099 / 0.2096 | 4.7 |
| | Java | 85/85 | 2 | 1965.3 | OK, 0 crossings | 0.2099 / 0.2096 | 5.5 |
| ALU | Python | 409/409 | 7 | 10460.4 | OK, 0 crossings | 0.2099 / 0.2095 | 46.5 |
| | Java | 409/409 | 19 | 10673.2 | OK, 0 crossings | 0.2099 / 0.2096 | 29.5 |
| ulx3s | Python | 211/462 | 74 | 1548.5 | VIOLATIONS, 0 crossings | 0.2099 / 0.2096 (keepout -0.1000) | 37.0 |
| | Java | 211/462 | 71 | 1690.4 | VIOLATIONS, 0 crossings | 0.2100 / 0.2096 (keepout -0.1000) | 17.4 |
| blinkSP1 | Python | 57/59 | 34 | 1136.4 | OK, 0 crossings | 0.1600 / 0.1596 | 29.7 |
| | Java | 58/59 | 39 | 1073.8 | OK, 0 crossings | 0.1600 / 0.1596 | 9.1 |
| RAM Selector Tree | Python | 400/400 | 104 | 23262.8 | OK, 0 crossings | 0.2099 / 0.2094 | 470.6 |
| | Java | 400/400 | 103 | 23837.5 | OK, 0 crossings | 0.2100 / 0.2095 | 238.2 |
| Micromouse2026PCB | Python | 69/69 | 0 | 1610.0 | OK, 0 crossings | 0.2099 / 0.2096 | 3.7 |
| | Java | 69/69 | 0 | 1696.1 | OK, 0 crossings | 0.2099 / 0.2097 | 4.4 |

| Board | Java, 1 worker (8 variants) against 8 workers: the SES | wall, 1 worker (s) |
|---|---|---|
| Word of RAM | identical | 4.9 |
| ALU | identical | 30.0 |
| ulx3s | identical | 17.3 |
| blinkSP1 | identical | 8.5 |
| RAM Selector Tree | identical | 240.3 |
| Micromouse2026PCB | identical | 4.8 |

**The two route the same boards to the same standard, not in the same way.** The Java builds its
maps with Tinfour, the Python with Triangle; they choose differently between the two diagonals
where four points lie on a circle (a few percent of the edges, PORTING.md), and how a pass ends
depends strongly on small differences early on. Both complete the same connections (the Java one
more on blinkSP1), both pass the check with the same smallest gaps (the margin of 0.01 mm kept),
with no crossings; copper differs by -6 % to +9 %, vias by a handful (ALU: 19 against 7). That is
the size of the routing's own sensitivity: RAM Selector Tree routed by the Python itself with only
the order of two tied gates changed (a stable sort in `airwire_path`, see below) gives 110 vias and
22,325.9 mm of copper instead of 104 and 23,262.8.

ulx3s fails the check in both, identically: a trace 0.1 mm inside a keepout (258 of its pads lie
inside keepouts, and their connections are counted as open; `--ignore-keepouts` routes them).

**Routed on the Python's maps the Java's routing was the Python's** (at commit 23c374a, before the Java went its own way: PORTING.md, "Developed on its own"). `RouteParityTest`, since removed, built
every layer's map from the Python's triangulation (dumped by `tools/dump_route.py`) and runs the
whole command line, raced variants and all, with 8 threads and again with 1:

| Board | Python's routing | Java on the Python's maps |
|---|---|---|
| Word of RAM | 85/85, 0 vias, 12 rounds of rip-up | identical (every wire through the same points to 1e-6, the same vias, rounds, corners rounded, teardrops, length; copper to 4e-5), 8 and 1 threads |
| blinkSP1 | 57/59, 34 vias | identical, 8 and 1 threads |
| ulx3s (4 layers, planes) | 211/462, 74 vias, 37 fanout vias | identical, 8 and 1 threads (two fanout stubs into a plane end 0.3 µm apart: JTS against GEOS) |
| ALU | 409/409, 7 vias, 9 rounds, design-rule repair | identical, 8 and 1 threads |
| RAM Selector Tree | 400/400, 110 vias (with `WEAVEENGINE_STABLE_AIRWIRES=1`) | identical, 8 threads |
| Micromouse2026PCB | 69/69, 0 vias | not comparable: the Java's free space differs from the Python's at 18 vertices, by up to 7 µm (the arcs round two board cutouts, JTS's buffer against GEOS's), so the Python's triangulation does not fit it |

Found and fixed on the way (all in code ported earlier, below the router): Python's `sum()` is
compensated and four sums of `realize` were plain (ulx3s kept the other of two equal traces);
Python sets of ints iterate in an order of their own, which decided the design-rule repair's gate
(ALU), the order of rerouting and the order gate paths are stored in after a flip (RAM Selector
Tree): now `util.PySet`, CPython's set laid out as CPython lays it out. Left as it is: numpy's
`argsort` in `airwire_path` is not stable, and orders two gates crossed at exactly the same point
by its SIMD sort's whim (RAM Selector Tree: 104 vias that way, 110 with a stable sort; the Java
sorts stably).

**The result does not depend on the number of threads.** The Java's SES with 1 worker (and the
same 8 raced variants, `--portfolio 8`) is the same file, byte for byte, as with 8 workers, on
every board. (With 1 worker and the default portfolio only the plain variant is raced, in the
Python too.)

**Speed.** The Java takes about half the Python's time on the large boards (ALU 30 s against 47,
RAM Selector Tree 238 against 471, blinkSP1 9 against 30, ulx3s 17 against 37) and about a second
more on the small ones (the JVM's start and warming up); with 1 thread it is as fast as with 8,
the four raced variants of a heat being threads either way.
