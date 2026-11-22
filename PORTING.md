# Porting WeaveEngine from Python to Java

The Java version is a port of the Python WeaveEngine in `../WeaveEngine`
(commit 083a910). The Python is the reference: its behaviour, its comments and
its design document (`../WeaveEngine/docs/design.md`) say what the Java must
do. Where the Java differs on purpose, the difference is written down here.

The aim after the port is to bring WeaveEngine into Freerouting
(`../freerouting`). So the code follows Freerouting's style (Google Java
Format: 2 spaces, 100 columns) and keeps its routing engine free of UI.

## Developed on its own since 2026-11

From commit 23c374a on, the Java is developed independently of the Python. The notes below record
how the port was made and are kept as history; the rules they state for keeping the two in exact
agreement no longer hold. What was taken out, and why:

- **`util.PySet`** (a CPython set of ints, laid out as CPython lays it out so that it iterated in
  the Python's order). Every place whose result depended on that order now orders by something
  named: `Context.unrouted` and `PlanarMap.movedWires` are `LinkedHashSet`s (insertion order),
  rip-up's sort of what to reroute ends in the connection id, the gates near a violation are taken
  by gate number, the vias `Slide` takes back by pad number.
- **`geom.PyMath`** (Python's two hypotenuses, bit for bit). `Geo.hypot` is `sqrt(x*x + y*y)`:
  within an ulp or two, with none of `Math.hypot`'s overflow guards, which cost a hundred
  nanoseconds a call in the search kernel.
- **`io.Py`** (Python's `float()` grammar, `%g` and `%.Nf`, `round`, float `%`, a 60-digit
  `atan2`, Neumaier's compensated `sum()`). Now `util.Num` with Java semantics: a plain decimal
  grammar, `String.format`, `Math.rint`, `Math.atan2` (the one count that an ulp could change, the
  steps of an arc in `Kicad`, takes a hair under), plain sums.
- **`util.PyRandom`** (CPython's Mersenne Twister). Now `util.Rng`, a seeded `java.util.Random`,
  whose algorithm the language specifies: a seed gives the same sequence on every JVM.
- **`util.PyJson`** (Python's `json.dump` byte for byte). Settings and timings are written with
  Gson; the Python reads them as before, and `Settings.load` reads either.
- **The walk-back buffer** of 8192 nodes (`Search.CHAIN`), beyond which a route was not read:
  gone, a route of any length is read.
- **Comments** that explained a Python order or quirk at a place that no longer has it.

What this changed: the routings are not the Python's any more in detail, since ties in the
search fall the other way (a last bit of a length, a random restart of the selection). Measured on
the six boards of `boards/` with the defaults, against the same code before the change (one run
each, 8 workers; copper where completion is equal):

| Board | Routed before / after | Vias | Copper (length ratio) | Wall |
|---|---|---|---|---|
| Word of RAM | 85/85 both | 2 / 0 | 1.093 / 1.072 | 5.0 / 4.5 s |
| Micromouse2026PCB | 69/69 both | 0 / 2 | 1.103 / 1.122 | 4.5 / 5.2 s |
| blinkSP1 | 58/59 both | 39 / 39 | 1.334 / 1.334 | 8.7 / 8.9 s |
| ALU | 409/409 both | 19 / 9 | 1.217 / 1.240 | 29.4 / 21.2 s |
| ulx3s | 211/462 both | 74 / 66 | 1.128 / 1.145 | 53.7 / 40.7 s |
| RAM Selector Tree | 400/400 both | 103 / 149 | 1.280 / 1.339 | 242 / 203 s |

Every result checks clean from the written file, with the same smallest gaps. The one large
difference, RAM Selector Tree's vias, is that board's own sensitivity, measured over four margins
(0.0099, 0.01, 0.0101, 0.0102 mm; 8 workers; all 400 of 400, all clean):

| | Vias | Length ratio | Wall |
|---|---|---|---|
| Before | 103, 105, 152, 174 | 1.226 to 1.347 | 205 to 353 s |
| After | 85, 98, 115, 149 | 1.200 to 1.339 | 188 to 227 s |

blinkSP1 over the same four margins routes identically before and after (58, 58, 58, 57 of 59;
47, 39, 38, 43 vias). The time is down on the large boards.

The tests that compared the Java with the Python decision by decision on the Python's own
triangulation of boards made with the Python's random numbers (`PlanParityTest`,
`SearchParityTest`, `PlanarMapParityTest`, `RelaxParityTest`, `RouteParityTest`, `PythonMaps`)
cannot hold any more and are gone with their fixtures; the behaviour they also checked lives on
in `plan.PlanTest` (determinism over workers and batches, exact undo), `topo.SitesTest` and
`topo.CopyTest` on Tinfour's own maps, and `RouterTest`. The fixture tests that compare geometry
and files within a tolerance (`io.DsnParityTest`, `IoTest.sessionParity`, `realize.*ParityTest`
on given inputs) still hold and stay. `tools/dump_route.py` and `tools/compare_routes.py` remain
as the way to compare the two routers end to end.

Changed since, on purpose:

- **The raced variants are factors on the given settings** (`Router.variantTask`): the search
  weighting multiplied by the variant's, the price growth scaled by the variant's over the plain
  1.5. The Python sets them outright, so a heuristic weight set in the app's settings was dropped
  whenever more than one variant raced. With the defaults nothing changes (the six boards route
  to the same SES, byte for byte).
- **What every raced variant gave is kept** (`RoutingResult.Stats.race`: key, vias, seconds), and
  `Options.raceAll` races every variant to its end instead of stopping at the first that connects
  everything. `bench.Perturb` (`./gradlew perturb`) runs the boards over perturbations in parallel
  child JVMs and compares two such sets.
- **The race keeps the best of its first heat, and counts vias** (`Router.routePortfolio`,
  `Router.Key`). The Python takes the first variant, in index order, that connects everything,
  and ranks the others by open connections, violations and copper. The Java races each heat of
  four to its end, stops after the first heat in which one connects everything, and keeps the
  best by open connections, violations, vias, then copper. (Since 2026-11-21 the size of a heat
  is `Options.heat`, `--heat`: see below.) Chosen over pricing a via as the trace
  it is worth (`Ripup.viaWorth`, 2.4 mm), which left the choice to copper: see
  `improvement-plan-1.md`, 2.1.
- **Vias that a wire in the way keeps are taken out** (`Ripup.unvia`, in settle after `untangle`):
  the connection goes in with fewer vias, the wires in its way are moved, and the try is kept if
  nothing is lost and the copper grows by less than ten via worths per via
  (`improvement-plan-1.md`, 2.3). Not in the Python.
- **A round of `Slide` that does not help is undone from a snapshot** (`Context.snapshot`,
  `restore`) instead of moving its vias back, which does not leave the map as it was: one
  blinkSP1 run in nine wrote three violations that way (`improvement-plan-1.md`, section 5).
- **The design-rule check lets a trace into half the routing margin** (`Drc.MARGIN_SLACK`):
  repair no longer tears connections up for gaps a few micrometres short of rule plus margin.
  km11g-big routes 395 of 399 instead of 393 (median over nine perturbations), two runs all
  399; the other boards route as many, every result checks clean against the board's rules
  (`improvement-plan-1.md`, section 5). The Python checks to 1 µm.
- **Each net class keeps its own clearance** (`Rules.netClearance`, read from the DSN's classes).
  The Python routes every net at the largest class clearance of the board, which on
  omnibone-mainboard (Default 0.15 mm, Power and DiffPair-100 0.2) shut the FPGA's ball field. Two
  items of different nets keep the larger of their classes' clearances, as KiCad checks it; an item
  of no net (a keepout, text on copper) asks the default. The planar map is built for the smallest
  clearance (`baseClearance`); a pad or via asks its own class's of foreign copper (`apart`, which
  inflates it by that much more), and a trace of a stricter class carries the difference with it
  (`clearanceExtra`: in its capacity weight, and in the relaxation's spacing, which takes the larger
  of two neighbours' extras). The geometry checks (`Drc`, `Smooth`, `Teardrop`, `Exits`, `Fanout`)
  and the measure of the written file (`Check`) are exact per pair; the capacity counts the extra
  of two strict-class items that meet twice, and the region where a via may stand (`Legal`) is
  drawn for the strictest via. The edge clearance, where no KiCad project gives one, stays the
  largest clearance. `--clearance` sets one clearance for every net. On a board whose classes all
  keep the same clearance nothing changes (the nine boards of `boards/` route to the same SES,
  byte for byte).
- **Custom design rules and neck-downs** (`board.Locals`, read by `io.Dru` and `io.Kicad`). The
  `.kicad_dru` beside the board gives clearances and track widths that hold in rule areas or
  courtyards, for some net classes, net names, kinds of copper or layers; as KiCad checks them, the
  last rule that holds for a pair (either way round) gives its clearance, replacing the classes',
  and a track width rule clamps the class's width. `Router.neck` adds neck-downs inside fine-pitch
  parts (a BGA whose balls are too close for a default trace, not for the board's minimum). The
  checks (`Drc`, `Check`, `Exits`, `Smooth`, `Teardrop`, `Fanout`) take each stretch of trace with
  the rules of the place it is in, exactly, the traces being cut where they cross an area's edge
  (`Locals.split`); the plans take places as a range of what an item and the copper near it may be
  in (`Locals.Place`), the rules being true, false or unknown there, and keep the larger clearance
  where unknown: the map inflates each fixed item by what it asks where it is, part by part where
  that changes (`Locals.parts`); a gate's capacity is scaled by the room a wire takes there
  (`Locals.View.capacity`); the relaxation spaces traces by the widths and clearances at each
  vertex. A via's keep-off and the region where a via may stand stay those of the classes. Without
  local rules every answer is the classes': the nine boards of `boards/` route to the same SES,
  byte for byte. Not in the Python.

From 2026-11-10 on the work was on a four-layer board with a 484-ball BGA and two plane layers
(omnibone-mainboard, `boards-large/`). None of what follows is in the Python. How each works is
in `docs/architecture.md`; what each measured, on that board and over perturbed runs of the nine
boards of `boards/`, is in `improvement-plan-1.md`, section 5. Unless said otherwise the nine
boards route to the same SES, byte for byte, with and without the change.

- **A commit whose piece does not fit the map is refused** (`Context.commitPlan`,
  `TopoState.pathWrong`; feeb493), and the plan is made again, instead of an exception that
  ended the run. Stubs to plane vias are drawn at the width they were checked at.
- **Dog-bone vias under area arrays** (`plan.Dogbone`, e315589): before routing, each ball of a
  BGA from the third ring in, and each ball of a plane net, gets a via in a gap between the
  balls, joined by a stub; the via stands for the ball in its net's connections (`Pad.boned`,
  `Pad.terminal`). `plan.Room` holds the clearance bookkeeping it shares with `Fanout`.
  `--no-dogbone`, `--dogbone-depth`.
- **No trace on a power-plane layer** (`Board.powerLayers`, read from the DSN's `(type power)`;
  b4ee89a). Vias pass and planes lie there. `--route-power-layers` routes on them as before.
- **A plane stub is no wider than its pad** (`Rules.cappedIn`, 40c0325), where the board's
  minimum width is known; `io.Check` holds a trace to a local rule's minimum width.
- **No via in an area that forbids vias, and via holes keep their distance** (`Board.viaKeepouts`
  from the DSN's `via_keepout`, `Rules.holeToHole`; f816f9f). `io.Check` counts both.
- **A wire puts on a gate what its trace takes there** (`Locals.View.shares`, `PlanarMap.edgeMix`,
  `PlanarMap.on`; d1042be). A net's weight was one number for the whole board; where local rules
  make a net narrower than its class (the neck inside a BGA) it was charged too much, and a
  gap with room for one necked trace refused every normal net. Changes only boards with local
  rules.
- **Plane vias are placed before the routing** (`Fanout.before`, f1e08d2), on the empty board,
  as pads the traces go round; the fanout after the routing serves the pads that had no place.
  `--fanout-last` for the old order. km11g-small and ulx3s route differently.
- **Only the best variant's routing is kept between heats** (`Router.routePortfolio`, aa94ba8):
  the same choice with a third less heap in the second heat. **The size of a heat is an option**
  (`Options.heat`, `--heat`, default 4; 7747e36): the same result on a board no variant
  completes, in half the time with eight at once and twice the heap.
- **A plane does not count where a zone of higher priority lies over it** (`Kicad.Zone`,
  `Kicad.overlaid`, f6ebe7a), as KiCad fills zones; needs the `.kicad_pcb`.
- **The router says why what is open is open** (`plan.Diagnosis`, dabda63): per open connection
  and per plane pad left a cause and what stands in the way, the router's own or the board's;
  `RoutingResult.why`, the `unrouted:` lines and the summary of the command line. It changes
  nothing in the routing.
- **The wires in the way of an open connection give way to it** (`Ripup.rescue`, the last step
  of `Ripup.settle`), **and a pass no longer ends all or nothing** (`Router.routeOnce`,
  `Router.drop`: of the settles after the rule repair the one with fewest open is kept, what
  breaks a rule taken out of it; 08df8b8). Judged over perturbed runs.
- **Nine faults of the drawing mended** (`realize.RelaxKernel`: `behind`, `held`, `reach`;
  `realize.Relax`: `keep`, the cuts, `arc`, `mergePressedEnds`, `cutAll`; 9dd2507): a trace
  through a via or across its neighbours where the gap had room. The first four are in the pull
  kernel, a port of the Python's, which has them too; `RelaxKernelParityTest` holds the Java to
  the Python where the new rules do not apply. Judged over perturbed runs.
- **What is open at the end of a pass and fits goes in** (`Router.fillLast`, a5a672e), if its
  trace keeps the rules; since 2026-11-21 once more after the vias are slid, since a via that
  has moved leaves room.
- **The grid for locating a point is kept up to date** (`Paths.LocateGrid`, 07133f0) instead of
  being sorted afresh after every change of a map (17 % of the time on the large board).
  For speed only.
- **Differential pairs are recognised and reported on** (`board.Pair`, `Kicad.pairs`,
  `plan.Pairs`, 0946b42): by name, with the gap, width and skew limit from the KiCad files, and
  after the routing each pair's lengths against its limit. Nothing in the routing reads them
  yet.
- **The ball of an open connection gets a trace out of its array** (`plan.Escape`, 3b6cbcf):
  to a via just outside, for finishing by hand. `--no-escape`.
- **The ways out of an area array are laid before routing** (`plan.Breakout`, 2026-11-21): a
  ball of the second ring, which can leave only between two balls of the outer row, gets a
  stub into a channel and out along it, one stub to a channel, and is routed from its end
  (`Pad.stubEnd`). `--no-breakout`. Since 2026-11-22 the balls of the outer row get a stub
  straight out as well; with `--breakout-back` the vias of the dog-bones get one on the far
  layer (`Breakout.back`; off by default, it routed worse on the mainboard).
- **The way out for an open ball is tried again** (`Escape`, `Router.escape`, 2026-11-22): at
  the ball's next place where the drawing of the first broke a rule, and with the wires on
  the full gaps of its way lifted and placed again where no gap has room (`Escape.giving`).
- **A trace needs no room between two pads of its own net** (`PlanarMap.gapNet`,
  `TopoState.ownGap`, 2026-11-22): a gate between two pads or vias of one net that holds
  only that net's wires is never full, the search does not charge it, and the drawing keeps
  nothing from either pad there. The Python charges such a gate as any other.
- **A connection ends on a pad a trace can reach** (`Context.decompose`, `Context.shutIn`,
  2026-11-22): of pads of one net that touch, not on one that lies under another or that no
  trace gets away from.
- **The ends of wide traces** (`Router.ends`, `Router.pinched`, `Locals.ends`, 2026-11-22):
  near a pad narrower than its trace a net is as wide as the pad, and narrower still where
  the pad's neighbours leave no room for the routing margin; "near" reaches over the foreign
  copper beside the pad (`Router.endZone`). `--no-ends`. Needs the KiCad
  board, so the Python's boards are not touched.
- **Fixed copper is inflated by what a trace still owes it** (`Locals.View.owed`,
  2026-11-22), not by all the item asks, where a rule lets some nets closer: the difference
  was counted twice (in the item's keep-off and in the trace's weight).
- **A plane pad no via can serve is joined to its plane by a trace** (`Router.branches`,
  2026-11-22): a connection to the nearest via or pad of its net in the plane, routed with
  the signals. `--no-branches`. The Python leaves such a pad open.
- **The repair** (2026-11-22): `Ripup.settle` ends with no gate over capacity (a via taken
  out by `replan` could leave one); a gate narrowed after a broken rule gets its room back
  before the last fill (`Router.giveBack`); `Ripup.rescue` also lifts the connections whose
  vias stand at the ends of the gaps without room.
- **A trace keeps its class's width but for where it ends** (2026-11-22): the neck inside a
  fine-pitch part holds for the nets that have a pad in its courtyard only (`Router.neck`); an end is
  narrowed for any net at a pad it cannot leave at its width (`Router.ends`); and a net is
  narrowed all along to reach a pad (`Router.reach`, which the Python always does) only
  with `--narrow-nets` (`Options.narrowNets`).
- **A connection whose via does not fit is planned eight times, not three**
  (`CostParams.viaTries`, 2026-11-22); judged over perturbed runs.
- **The in-loop check lets a trace four fifths into the routing margin** (`Drc.MARGIN_SLACK`
  0.5 -> 0.8, 2026-11-22): connections were dropped for 0.353 mm where the board asks 0.35
  and the routing aims at 0.36.
- **The diagnosis measures a narrowed gap against its own room** (`Diagnosis.tight`,
  `Sites.capacityOf`, 2026-11-22): it took every full gap with a via at an end for one
  narrowed after a broken rule.

## Layout

| Python | Java |
|---|---|
| `weaveengine/board.py` | `to.etc.weaveengine.board` (`Board`, `Rules`, `Pad`, `Obstacle`, `Component`) |
| `weaveengine/geom/*` | `to.etc.weaveengine.geom` |
| `weaveengine/io/*` | `to.etc.weaveengine.io` |
| `weaveengine/topo/*` | `to.etc.weaveengine.topo` |
| `weaveengine/plan/*` | `to.etc.weaveengine.plan` |
| `weaveengine/realize/*` | `to.etc.weaveengine.realize` |
| `weaveengine/viz/*` | `to.etc.weaveengine.viz` |
| `router.py`, `session.py`, `settings.py`, `progress.py`, `parallel.py`, `accel.py` | `to.etc.weaveengine` (top level) |
| `cli.py` | `to.etc.weaveengine.cli` |
| `app.py` (PySide6) | `to.etc.weaveengine.app` (Swing) |
| `tests/test_x.py` | `src/test/java/to/etc/weaveengine/.../XTest.java` |

One Python module usually becomes one Java class named after it
(`topo/planar_map.py` -> `topo/PlanarMap.java`, `plan/ripup.py` ->
`plan/Ripup.java`). Its module functions become static methods with the same
names in camelCase (`exit_windows` -> `exitWindows`). Every class's Javadoc
starts by naming the Python file it ports.

## Libraries

| Python | Java |
|---|---|
| shapely (GEOS) | JTS 1.20 (GEOS is the C++ port of JTS, so results agree closely) |
| triangle (Shewchuk) | Tinfour 2.2 (`geom.Triangulate`) |
| numpy | primitive arrays |
| scipy `cKDTree`, `minimum_spanning_tree`, `ndimage.distance_transform_edt` | small own implementations (`geom.Spatial`) |
| numba kernels | plain Java: the kernels already work on flat arrays |
| multiprocessing (forked workers) | threads (`Parallel`): workers read a shared snapshot, results are merged in submission order |
| PySide6 | Swing |
| json | Gson |

### shapely -> JTS, things that differ

- **Buffer resolution.** shapely's default is 16 segments per quarter circle,
  JTS's 8. Always pass the quadrant segments shapely would use (`Geo.buffer`
  does). `Point.buffer(r, quad_segs=4)` is 4.
- **Mitre joins.** `buffer(d, join_style="mitre", mitre_limit=m)` is
  `BufferParameters` with `JOIN_MITRE` and `setMitreLimit(m)`.
- **set_precision(g, eps)** is `Geo.setPrecision`: a `GeometryPrecisionReducer` that also gives the
  result the grid as its precision model (`setChangePrecisionModel(true)`), as GEOS does.
- **segmentize(g, d)** is `Geo.segmentize`, GEOS's Densifier loop: each segment is split into
  `ceil(len / d)` equal parts, and the new points are rounded to the geometry's precision grid.
  JTS's own `Densifier` does not round them, which moved 80 vertices of a small board by up to
  0.5 µm.
- **STRtree.query(geoms, predicate="dwithin", distance=d)**: query the
  envelope grown by `d`, then test `isWithinDistance`. Results must be put in
  the order shapely returns them (by input index, then tree index) wherever
  the order matters.
- **contains_xy** is an `IndexedPointInAreaLocator` (or a prepared geometry).
- **Overlays.** GEOS (3.9 and later) does union, difference, intersection and
  symmetric difference with OverlayNG; JTS's `Geometry.union()` etc. still use
  the old overlay. Use `Geo.union(list)` (`unary_union`), `Geo.difference`,
  `Geo.intersection`, `Geo.symDifference`.
- **affinity.rotate** is `Geo.affinityRotate`: shapely's matrix, with a cosine
  or sine below 2.5e-16 taken as 0, so a quarter turn is exact (`Geo.rotate`
  is not). Without an origin it turns about the centre of the bounding box.
- **bounds** of an empty geometry are NaN in shapely: `Geo.bounds`.
- Coordinates of rings come out in the same order as GEOS gives them in
  nearly every case. Code must not depend on a ring's start point.
  But not always: after the overlay that makes the free space, JTS gives the
  rings in another order, and with other start points, than GEOS. So the
  vertices and obstacle ids of a planar map are numbered differently from the
  Python's even where the geometry is identical (all 212 vertices of the demo
  board). A test that compares with the Python on the Python's map must take
  its whole triangulation (vertices, triangles, segments, neighbours) as a
  `Triangulate.Result`, as `RelaxParityTest.state` does; its raw triangles
  alone do not fit the Java vertex numbers.

### Triangle -> Tinfour

`Triangle` with switch `p` gives the constrained Delaunay triangulation of the
segments with no extra vertices. Tinfour gives the same triangulation except
where four or more vertices lie on one circle (the corners of a rectangle):
there the choice between the two diagonals is a tie, and the two libraries
break ties differently (measured: 162 of about 7,000 edges on Word of RAM,
1,371 of 35,000 on ALU; the triangle count is always the same). Both results
are correct; routing results can therefore differ from the Python's in detail,
not in kind.

Tinfour's limit is 8,190 constraints, so each obstacle ring is passed as one
constraint, not each segment (ALU: 646 rings).

For tests that must match the Python exactly, a triangulation dumped from
Python (`tools/dump_pslg.py`) can be loaded instead (`Triangulate.fromFixture`).

## Translating the code

- **Trigonometry.** Python's `math.atan2` is glibc's, nearly always correctly
  rounded; Java's (fdlibm) is an ulp off in about one case in five. Where a count
  depends on it (the steps of an arc of a right angle), use `io.Py.atan2`.
  `io.Py` also has Python's `float()`, `:g` and `:.4f` formats, `round(x, n)`
  and float `%`.
- **Numbers.** Millimetres as `double`, as in Python. `EPS = 1e-6`.
  Python `int()` of a float is `(int)` (truncation); `//` and `%` on values
  that can be negative are `Math.floorDiv` / `Math.floorMod`; `round()` is
  `Math.rint` (both round halves to even); `math.inf` is
  `Double.POSITIVE_INFINITY`; `math.hypot` and `math.dist` are `Geo.hypot`
  (= `PyMath.hypot`, bit for bit); `np.hypot`, and hypot in numba-compiled
  code, is `PyMath.npHypot`. Not `Math.hypot`.
  *Measured while porting topo:* `Math.hypot` (fdlibm) is within an ulp but
  gives another last bit than `math.hypot` in about one case in eight, and
  the Python has two hypotenuses: `math.hypot`/`math.dist` (CPython's
  `vector_norm`, correctly rounded in practice) and `np.hypot` (numpy, and
  numba-compiled code: glibc's `hypot`, which is not). `geom.PyMath.hypot`
  and `geom.PyMath.npHypot` are ports of the two, bit for bit (checked on
  200,000 random pairs; fixture `parity/hypot.txt`). A last bit decides which
  of two equally dear ways an A* takes, so `topo` uses them; elsewhere
  `Geo.hypot` is now `PyMath.hypot`; the `Math.hypot` calls the earlier
  ports made (io, realize, fanout) are still to be checked against which
  hypot their Python calls.
- **numpy arrays** become primitive arrays. A `[N, k]` table is a flat array
  indexed `a[k * i + j]` where the code is hot (search, relaxation), else
  `int[][]`.
- **Order.** Python dicts keep insertion order and much of the code relies on
  it: a dict that is iterated is a `LinkedHashMap`. Iterating a Python `set`
  of ints gives an order that depends on the values; where such an order
  decides a result the Java sorts, and says so in a comment `(py: set order)`.
- **Set order, exactly.** Where a set's order decides between equals and sorting will not do,
  `util.PySet` is a CPython 3.13 set of ints, laid out as CPython lays it out (probing, growth,
  dummies left by removal, of which `add` takes the *last* it passes, merges of one set into
  another), so it iterates in the Python's order (`util.PySetTest`: random sets against CPython).
  It is used for `Context.unrouted` (rip-up reroutes in a stable sort of it by
  (ripped, fails, airwire length), and on a regular board many airwires are equally long; once
  `restore` has made the set anew, or the ids pass its table's size, its order is not that of the
  ids), `PlanarMap.movedWires` and the wires of a flip (the order gate paths are stored in, which
  is the order the barrier is welded in), the router's `_penalise` (the first of the gates nearest
  a violation, which often lies on a vertex two gates share), the wires the router drops and the
  vias `slide` takes back. Found by the router's parity: on ALU the repair took another gate (7
  rounds of rip-up against 9); on RAM Selector Tree (wire ids into the thousands, 100 vias) the
  order of two gate paths after a flip and the order of rerouting parted the routings.
- **numpy's `argsort` is not stable.** `topo.runs.airwire_path` sorts the gates an airwire
  crosses by where it crosses them; where it passes through a vertex two gates are crossed at
  exactly the same parameter, and numpy's quicksort (a SIMD sort on this machine) puts them in an
  order that depends on its implementation and the processor. The Java keeps them in edge order
  (a stable sort). This decides RAM Selector Tree from the first phase on: the Python routes it
  with 104 vias, and with a stable sort with 110 (`tools/dump_route.py` with
  `WEAVEENGINE_STABLE_AIRWIRES=1`); the Java's parity is against the latter.
- **Python's `sum()` is compensated** (Neumaier, 3.12 and later), and that includes the
  `realize` package: `polyline_length`, the spacing summed in `relax`, the key of `realize`'s
  repair and a teardrop's share of its trace were plain sums in the first port, found by the
  router's parity on ulx3s (a wire and its reverse differed in the last bit of their length, and
  `_redundant` kept the other of two traces between the same pads). Fixed; every sum the Python
  makes with `sum()` is now `io.Py.Sum`.
- **Ties in heaps.** `heapq` on tuples compares element by element; the Java
  comparator compares the same fields in the same order.
- **Random numbers.** `random.Random(seed)` is `PyRandom`, a port of
  CPython's Mersenne Twister with its `random()`, `shuffle()` and
  `randrange()`, so a seed gives the same sequence as in Python.
- **Dataclasses** become classes with public fields (records where the
  Python never changes them). Properties become methods of the same name.
- **Tuples in hot loops** become `int[]` / `double[]` or small records.
- **Errors.** `ValueError` -> `IllegalArgumentException`, `RuntimeError` ->
  `IllegalStateException`, a file that cannot be read -> `IOException`.
- **Tests that compare dicts.** A Python test's `==` of two dicts ignores their order (the
  `everything()` of test_router.py, after a connection is lifted and put back, its wires come
  last in `wire_path`); its port must compare them as maps, not as lists.
- **Comments.** The Python's comments and docstrings explain why the code is
  as it is; keep them (as Javadoc on methods), adjusted to the Java names.
  Keep the references to the design document's sections.

## Determinism

The same input and settings give the same result, whatever the number of
threads and however long a time budget is. Workers never decide the order of
anything: their results are put together in the order the work was handed out.

## Realisation (`realize`)

- `tools/dump_realize.py` writes the fixtures (`src/test/resources/parity/realize_*.json`). The
  boards are routed by the Python; the Java builds the map from the Python's whole triangulation
  (vertices, triangles, segments), not only Triangle's triangles: the Java numbers the vertices
  (and the obstacles) of the free space in another order where a ring starts elsewhere or the
  rings come in another order, and the wires are given by edge and triangle ids.
- `Drc.check` lists the violations by trace, then by the copper or trace it is too close to, in
  index order. The Python lists them in the order its STRtree returns matches (the tree's order,
  not the index order). The set is the same. The repair (`realize`) keeps, for each disc it adds, the largest
  radius asked whatever the order (only two asks within 1e-9 of each other keep the first one's
  place on the trace).
- `copper_length` differs by up to 4e-5 of the length: JTS's buffer merges two offset points at a
  slight outside turn when nearer than 5 % of the distance, GEOS only below 0.1 %
  (`OffsetSegmentGenerator.OFFSET_SEGMENT_SEPARATION_FACTOR`). The router rounds it to 3 decimals
  as the last key of a routing's quality.
- Pairs the Python returns become records or small arrays: `RelaxKernel.heading` writes to a
  scratch array, `RelaxKernel.reach` packs (n, m) in a long; the report dict is `Relax.Report`.
- Via sites (round vias as one disc, via keep-offs, clamped ends at a via) are covered by
  `plan.PlanParityTest`: the geometry of the boards it routes through vias, before and after
  sliding them, is the Python's to 1e-9 (the last bit of some coordinates differs).

## Topology (`topo`)

- `kernel.py`'s `astar` is `Kernel.astar` on the map's own flat transitions
  (`PlanarMap.tr`, so there is no `Tables` copy to keep up to date) and a
  per-thread `Kernel.Workspace` (g, parent, heap, ride, own: sized from
  `PlanarMap.edgeRoom()`, grown with the map, reset through the touched
  list). The heap is the Python's own binary heap on `f` alone, replicated
  push for push, so ties go the same way. Where the Python's heap is full it
  gives up (-2) and searches again with one four times as large; the Java
  grows the heap in place, which is the same search. numba's fallback
  machinery has no counterpart (`Kernel.AVAILABLE` is always true).
- `search.route` is `Search.search(pmap, state, src, dst, options)` (returns
  route and reach) and `Search.route(...)` (the route); keyword arguments are
  `Search.Options`. `blocking` and `undo`'s result are `TreeSet`s (py: set
  order). The `_own` cache is keyed as in the Python, without the state:
  two states on one map at one epoch share it.
- `ndimage.distance_transform_edt` is `geom.Edt` (exact, Felzenszwalb and
  Huttenlocher); `cKDTree.query(k=2)` is `geom.Spatial.nearestOther`.
- `sites.py`'s `pmap.__dict__` entries are fields: `PlanarMap.siteLog`,
  `freeSlots`, `movedWires`, `siteOfVertex`; the state's journal is
  `TopoState.journal` (null until `Sites.journal` asks for it, as in the
  Python). Log entries and journal notes are records, not dicts.
- Python's `sum()` of floats is compensated (Neumaier, since 3.12):
  `io.Py.sum` / `io.Py.Sum`, used where the Python sums floats
  (`TopoState.tally`, `Route.length`, the centroids `sites` writes).
- Workers are threads: `PlanarMap.copy()` and `TopoState.copy(mapCopy)` make
  fully independent copies (sites copied, and the copy's `sites`,
  `siteOfVertex` and log pointing at the copies; the free space's obstacle
  map copied, its geometries shared; caches not copied).
- `Triangulate.fromKept(fs, verts, tris, tol)` builds a map from the
  Python's own vertices and kept triangles: the Python's vertex numbering
  follows its rings' order and start points, which differ from the Java's,
  so `fromTriangles` cannot be given the Python's triangles directly.
- Parity (`topo.SearchParityTest`, fixture from `tools/dump_search.py`): on
  the maps of the 11 synthetic boards and the demo board, built from the
  Python's triangulation, 728 searches one after another (normal, hard
  capacity, through pads of the net, relaxed, with reach, with penalties,
  from seeds; 415 inserted) give the same routes: costs and lengths to 1e-9,
  the same steps, blocking wires, reach; then on 7 of them sites made, woken,
  routed to, moved and deleted, and more searches: the same map and state,
  every id and every number (bar edge widths, which come from
  `geom.Capacity`'s distances, JTS against GEOS, in the last bit).
  `SitesTest.randomOperationsKeepTheInvariants` (10,000 random operations, on
  the Python's map) ends with exactly the Python's counts.

## Planning (`plan`)

- Names. `path.py` is `Paths` (its functions `find`, `place`, `locate`; their keyword arguments
  are `Paths.How`), its class `Path` is `Plan` (java.nio has a `Path`) with `Plan.Joint` for a
  joint (a pad id, or the point of a via to be made: the Python's int or tuple), and `Legal` is a
  file of its own. `context.py` is `Context`, `Connection`, `Layer`, `Options`;
  `candidates.py` `Candidates` (`Candidates.Candidate`); `commit.py` `Commit.commitAll`;
  `select.py` `Select.select`; `ripup.py` `Ripup`; `slide.py` `Slide`. `route_batch`, a
  generator, takes the commit as a callback. `Context.snapshot` and `lift` return records
  (`Context.Snapshot`, `Context.Lifted`), not dicts.
- **Workers are threads** (design 22). `Context.copy()` is a fork: every layer's map and state
  (`PlanarMap.copy`, `TopoState.copy`, `Barrier.copy`), the demand map, the airwire index, the gate
  paths, the connections, the unrouted set and the parameters are copied; the board, the options,
  `Legal` (made once, `exactly` synchronized) and the cache of `Ripup.alone` are shared, and so are
  the sinks of progress and events, which must therefore be thread-safe. Every `Parallel.run` of
  the package (`generateAll`, `routeBatch`, the batches of `commitAll`) passes `Context::copy`,
  since a search changes its map (transitions brought up to date, caches in `attached`). A `Plan`
  made in a worker holds in `first` the searches of the worker's copy; they are read (`find` from
  them again, after a refused commit) only before anything has been put in, when the copy is the
  original's twin, as the Python's pickled `Reach` carries a copy of the forked worker's map.
- The thread pool in which `candidates.py` searches the layers of one connection side by side is
  not ported: the layers are searched one after another (each search touches only its layer, so
  the results are the same).
- **Events.** `plan.Events` (`void send(Map<String, Object>)`) is the Python's `ctx.events`, with
  the keys and values of the Python (session.py lists them); a snapshot's `wires` are
  `Events.Wire` records, `open` pad-centre pairs (`double[2][2]`), `vias` centres. `plan.Progress`
  is `ctx.progress`. `Context.report` throws `Parallel.Stopped` once `stop` is set. The picture's
  polylines are thinned with JTS's `DouglasPeuckerSimplifier` (shapely's `simplify` without
  preserving topology); they are for drawing only.
- `commit`'s `ValueError` is a private `Refused`, and `IllegalArgumentException`, which is what
  `Sites.create`, `leave`, `arrive` and `TopoState.insert` throw where the Python raises
  `ValueError`.
- Set orders. `Context.unrouted` and `PlanarMap.movedWires` are `util.PySet`s, which iterate in
  the Python's order (see "Set order, exactly" above). They were first a `TreeSet`, in order of
  id, which is the Python's while a set's table is larger than its largest id; that held on the
  synthetic boards of the parity test, not on RAM Selector Tree (after `restore` makes the set
  anew, and once the ids of pieces pass the table's size). The touching pads of `spanningPairs`
  and the nets whose copper `untangle` adds up are still taken in order (py: set order): the
  first only decides between equally near pads, the second only the order of a compensated sum.
- scipy's `minimum_spanning_tree` is `Context.minimumSpanningTree`: its Kruskal (entries in
  row-major order, stably sorted by weight, union by rank, paths compressed), kept entries in
  row-major order, so ties go as in scipy.
- `slide._wanted`'s `line.interpolate(line.project(point))` is GEOS's `LengthIndexedLine`
  arithmetic written out (projection factor, then the fraction along the segment).
- `WEAVEENGINE_CHECK_UNDO` is read into `Ripup.checkUndo` (a test may set it).
- Added elsewhere for it: `topo.Barrier.copy` (for `Layer.copy`) and `board.Board.shallowCopy`
  (`copy.copy(board)`, for `Context.boardWithVias`).
- Parity (`plan.PlanParityTest`, fixture from `tools/dump_plan.py`): on ten synthetic boards
  (crossing connections that need vias, on 4 and 6 pairs; `smd_two_layer` at 6 and 10; nets of
  four and five pads; a random grid; an escape array that takes 26 rounds of rip-up; a channel;
  and the via-sharing and pad-at-the-wall boards of test_own_copper.py) and two runs with three
  connections placed at a time, the maps built from the Python's triangulation, the
  decomposition, every candidate (score, cost, length, gates), the selection, the commit,
  rip-up, settling (refinement, filling, undoing detours, planning vias again), the geometry and
  sliding the vias decide the same: every connection's layer, pieces and vias, every wire's steps
  and the order of the gate paths, the via sites and their centres, what is open, every metric
  and every progress event. Costs and lengths are bit-identical; only edge capacities (from
  `geom.Capacity`'s widths, JTS against GEOS) and some realised coordinates differ in the last
  bit. The same runs with 1 and 4 workers are identical (also in batches of three), and with
  `checkUndo` every undone try of `untangle` leaves the routing exactly as it was.

## Routing (`router.py`, `settings.py`, `session.py`, `progress.py`, `accel.py`, `cli.py`)

- Names. `router.py` is `Router` (`route_board` is `Router.routeBoard`, `_route_once`
  `Router.routeOnce`, `_realize` `Router.realize`), its `Result` is `RoutingResult` (it implements
  `io.Ses.Routed`; `stats` is the typed `RoutingResult.Stats`, its keys in camelCase), the `kept`
  dict is `Router.Kept` and `_key`'s tuple `Router.Key`. `route_board`'s keyword arguments are
  `Router.Args` (`Router.args().options(o).workers(1)...`), with two additions: `stop`, a
  `Parallel.StopFlag` that stops the routing at its next report (`Parallel.Stopped`; the Python's
  front end kills the routing process instead), and `maps`, how a layer's map is built (default
  `PlanarMap::build`; the parity test builds them from the Python's triangulation).
  `progress.py` is `ProgressEstimate` (`plan.Progress` is the sink of progress reports), with
  `Timings`, `Estimator` and `ProgressBar` nested; `session.py` is `Session` with `Session.Job`;
  `settings.py` `Settings`; `accel.py` `Accel`; `cli.py` `cli.Cli`.
- **Raced variants are threads.** Each variant routes a `Context.copy()` of the context, made in the
  variant's own thread (as the Python's forked worker has its copy of the process), so it does not
  matter which thread runs which variant; `Parallel.firstAccepted` runs a heat with as many threads
  as it has variants, as the Python's pool. Once a result is accepted the stop flag is set and the
  abandoned variants are given `Parallel.GRACE` (6) seconds to notice it and return, as in the
  Python; then the pool is torn down. A heat's flag has the run's `stop` as parent
  (`Parallel.stopFlag(parent)`), so cancelling a run stops every variant.
- `_realize` runs each layer in a thread on the layer's own state (nothing else touches it
  meanwhile): the Python's forked worker hands back a snapshot of the state with the straightened
  ends; here there is nothing to hand back. `board_with_vias()` is made once and shared by the layers
  (the Python makes the same board in each task).
- `_penalise` picks, of the gates nearest a violation, the first in gate order where the Python takes
  the first in its set's order (py: set order); it decides only between gates at exactly the same
  distance.
- `_print` (the name of a map as built, which `resume` checks) is a SHA-1 of the Java's tables; it
  is not the Python's digest (a kept routing never travels between the two).
- `Kept` holds copies of the lines, violations and nets (the Python's dict shares its `wire_net` with
  the result, which then gains the fanout traces).
- `Session.Job` routes on a daemon thread; events go through a `ConcurrentLinkedQueue`, with the
  Python's types, keys and values (`"result"` a `RoutingResult.summary()`, `"design"` the
  `io.Design`, `"want"` a `double[]`). `cancel()` sets the job's stop flag and waits up to 3 s
  for the thread (measured: well under a second on a board in rip-up); the thread ends at its next
  report, without an error event, and nothing it sends after the cancel is kept. The Python's
  `wait` is `waitFor` (`Object.wait` is final, and `wait(120)` would call it).
- `Accel.check()` runs the search and the relaxation once on the self-test board and reports
  "compiled kernels ready (Java 25)"; there is no fallback to switch to (a failure is reported as
  not compiled, with the error).
- `Settings` reads and writes the Python's file: the same keys (the Python's names, `Settings.NAMES`),
  the values converted as Python's `int()`, `float()`, `bool()` would (a bad value keeps its
  default), and written byte for byte as `json.dump(asdict(self), indent=2)` writes it
  (`util.PyJson`, with Python's `repr` of floats: `1e-05`, `0.0001`). Checked: the same settings
  give the same file in both, and `Timings.key` and `timings.json` are the Python's too.
  `defaultPath()`: beside `settings.gradle` when run from the build's classes (the Python: beside
  `main.py`), else in the folder of the installed application (above the `lib/` holding the jar, or
  beside the jar), else the user's configuration folder, as the Python.
- `ProgressBar` draws in place when the console is a terminal (`System.console().isTerminal()`).
  Its `event` is synchronized: the raced variants' threads all send to it.
- The CLI parses its arguments as argparse does (options anywhere, long options by a unique prefix,
  `--opt=value`, the same messages and exit status 2); `--help` lists the same options. A DSN that
  cannot be read is reported as `weaveengine: error: ...` with exit status 1 (the Python ends with a
  traceback). Its part before routing is `Cli.prepare` and the routing `Cli.route` (which returns
  the result: `bench.DumpRoute` uses it). `to.etc.weaveengine.Main` runs the CLI when it is given
  arguments, and the application with none, with `--app` or with `--self-test` (see "App").
- Running it: `./gradlew run --args='"boards/Word of RAM.dsn" -o out.ses'`;
  `./gradlew installDist` and then `build/install/weaveengine/bin/weaveengine board.dsn`; or
  `./gradlew fatJar` and `java -jar build/libs/weaveengine-1.0.0-all.jar board.dsn`.
- `bench/run.py` and `bench/perf.py` are `bench.Run` and `bench.Perf` (perf's `--write` is not
  ported; run's `--write` writes `bench/results-run-java.md`); `bench.DumpRoute` and
  `tools/dump_route.py` dump a routing of the CLI from both, and `tools/compare_routes.py` makes the
  table below.
- Added elsewhere for it: `Parallel.StopFlag(parent)`, `Parallel.stopFlag(parent)` and the grace
  of `firstAccepted`; `viz.Svg.exportResult` (`export_result`); `testSlow` given the test classes
  (under Gradle 9 it found none); `plan.PlanBoards` public; `ContextTest.routed` now calls
  `Router.routeOnce`, as the Python's `routed` calls `router._route_once`.
- Parity (`RouteParityTest`, slow; fixtures from `tools/dump_route.py`): Word of RAM, blinkSP1,
  ulx3s, ALU and RAM Selector Tree routed by the command line with 8 workers, every map built from
  the Python's triangulation: the Python's routing exactly, raced variants and all (see
  "End-to-end results").

## App (`app.py`)

`app.py` is the package `to.etc.weaveengine.app`: `App` (`main`: the settings, the graphics card,
the look, then the window or the self-test), `MainWindow` (`MainWindow`: the tool bar, the job and
its timer, opening, routing, stopping, export, settings, About, the graphics-card guard),
`RoutingPanel` (`_build_panel`: the "Routing" dock), `BoardView` (`BoardView`), `Picked` (the
selection dict), `SettingsDialog` (`SettingsDialog`) and `SelfTest` (`self_test`, `picture`).
`Theme`, `Gpu`, `RowsPanel`, `WrapLabel`, `HeightForWidth` and `Ui` are Swing's side of things Qt
has itself. The texts (labels, tips, messages, notes, the self-test's lines) are the Python's; the
CLI's notes (narrowed, plane left, unreachable) are `cli.Cli`'s, as the Python's app imports them
from cli.py.

Where Swing has no direct equivalent of what the Python uses:

- **The look.** Qt draws with the desktop's style (here KDE's Breeze, dark) and the app's own
  colours (the board, the selection box, the banners) assume a dark window. Swing cannot follow
  the desktop (its GTK look does not know KDE), so `Theme` makes Nimbus in Breeze's dark colours,
  whatever the desktop, with Qt's 13 px font. Nimbus draws a disabled tool bar button's text as
  bright as an enabled one's in these colours, so the tool bar buttons draw themselves (flat, text
  only, a frame under the mouse, as Breeze); so does the progress bar (flat, as Breeze; no text
  until it is first set, as a reset `QProgressBar`). There are no menus in the Python, only the
  tool bar; the same here. Qt shows an action's text in a tool bar without its "…" (its `iconText`):
  so does `MainWindow.Act`.
- **The graphics scene.** `QGraphicsScene` and its items are `BoardView.Item`s (shape, pen, brush,
  z, visible) that `BoardView` paints itself in z order (the later of two at one z on top, as Qt),
  with antialiasing (off while the picture moves, on 140 ms after it stops, as the Python). Qt's
  cosmetic pen (width 0: one pixel at any zoom; dashes in pixels) is a stroke of 1/scale mm. A
  part's name (`QGraphicsSimpleTextItem`, scaled to its height in mm) is drawn with the transform.
  The colours and pen widths are the Python's; `QColor.lighter(150)` is ported bit for bit
  (`BoardView.lighter`, checked against PySide6). The scene rectangle (41 board sizes, room to pan)
  is not kept: the picture pans without limit.
- **Zoom and pan.** `zoomAt` keeps the scene point under the cursor exactly where it is, `panBy`
  moves by whole pixels (the self-test's 0.00 px). Swing does not tell a trackpad's pixel deltas
  from a wheel's notches: both zoom by `ZOOM_PER_WHEEL_UNIT` per 1/120 notch (a trackpad's small
  steps come as fractions of a notch). Qt's pinch gestures have no Swing counterpart: not ported.
  The cursor while panning is `MOVE_CURSOR` (Swing has no closed hand).
- **The dock.** `QDockWidget` without features is the right side of a `JSplitPane` (the divider can
  be dragged, as Qt's dock separator). Labels that wrap (`setWordWrap`) and the form and grid
  layouts are `WrapLabel` and `RowsPanel` (Qt's height-for-width, which Swing's layouts lack); a
  label that does not wrap is one line, and a window grows to show it, as in Qt. The selection,
  which the Python makes selectable with the mouse, is a read-only `JEditorPane`. The log
  (`QPlainTextEdit`, 2000 lines) is a `JTextArea`; scrolled to its end, it stays at its end.
- **Timers.** `QTimer`s are `javax.swing.Timer`s: the job's events are drained every 40 ms on the
  event thread, as the Python drains them; the kernel check runs on a thread of its own and the
  timer shows it once it is in.
- **Dialogs.** `QFileDialog` is `JFileChooser` (with "Specctra DSN (*.dsn)" and all files; a save
  asks before it replaces a file, as Qt's save dialog does); `QMessageBox` is `JOptionPane`. The
  settings editor's content is made at once and its `JDialog` only when it is shown (`exec()`:
  modal, true for Save), so it can be filled, read and drawn without a display. Its spin boxes
  behave as Qt's: clamped to their range, decimals rounded to three places, whole numbers without
  grouping.
- **The graphics card.** Qt gives one view an OpenGL viewport whenever it is asked. Java2D picks
  its pipeline once, before the first window: `App` sets `sun.java2d.opengl=true` when the settings
  ask for the graphics card (or the self-test is given `--gpu`), and `BoardView.drawOnGpu` says
  whether the window is drawn by it (`Gpu.why`: "" for OpenGL or, on a Mac, Metal). The marker file
  that switches the setting off after a crash is kept as in the Python. Switched on in the
  settings, it takes effect at the next start (said in the usual note: "not available here
  (Java2D takes its OpenGL pipeline when the program starts; it is used from the next start)").
  `picture` draws the window again the ordinary way whatever draws it on screen, as Qt's `grab`.
- **Without a display.** The window's content (`MainWindow.root`) is made at once and the `JFrame`
  only when it is shown; without a display (`java.awt.headless`) `show()` lays it out off screen at
  1400 by 900, which is what Qt's offscreen platform gives the Python's test. So the self-test runs
  in the headless test task, pictures and all, and again in a real window in `testApp`.
- **The self-test** runs on the main thread and looks at the window through `invokeAndWait`, where
  the Python's loop calls `processEvents`; its lines, its flags (`--ses`, `--screenshot`, `--gpu`,
  `--improve`, `--restart`, `--live-shot`, `--live-after`) and its exit statuses are the Python's.
  The routing itself differs from the Python's in detail (see "End-to-end results"), and so do the
  figures it prints: on Word of RAM the third pick (inside a part's outline, near a corner) finds
  no part, because the Java's traces pass within five pixels of each corner where the Python's do
  not (with no traces drawn it picks the part, as the Python).
- **Starting it.** `weaveengine board.dsn` is the command line, as before (the Python's `main.py
  board.dsn` opens the app; its CLI is `python -m weaveengine.cli`); the app with a board is
  `weaveengine --app board.dsn`. `settings.json` and `timings.json` are where `Settings.defaultPath`
  says (beside `settings.gradle` from the build, beside `lib/` or the jar when installed).
- `safe_output` is `Version.safeOutput` (a Java print stream replaces what it cannot encode
  already; the app makes both streams print streams in the console's encoding that flush each
  line). Added elsewhere for the app: `Session.Job.finished()` (the Python's `finished`
  attribute, which the self-test waits on).

Running it: `./gradlew run` (no arguments: the app; `./gradlew run --args='--app "boards/Word of
RAM.dsn"'` opens a board); `./gradlew installDist` and then `build/install/weaveengine/bin/weaveengine`
(or `... --app board.dsn`); `./gradlew fatJar` and `java -jar build/libs/weaveengine-1.0.0-all.jar`.
The self-test: `weaveengine --self-test "boards/Word of RAM.dsn" --ses app.ses --screenshot
shot.png` (exit status 0: routed completely, the SES measured clean). Tests: `app.AppTest` runs
headless in `./gradlew test`; `./gradlew testApp` runs the tests tagged `app` in a real window (it
needs a display).

## End-to-end results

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
| ulx3s | Python | 212/462 | 72 | 1520.4 | OK, 0 crossings | 0.2099 / 0.2096 (keepout 0.2100) | 92 |
| | Java | 211/462 | 74 | 1527.8 | OK, 0 crossings | 0.2099 / 0.2096 (keepout 0.2100) | 52.5 |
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
where four points lie on a circle (a few percent of the edges, above), and how a pass ends
depends strongly on small differences early on. Both complete the same connections (the Java one
more on blinkSP1, one fewer on ulx3s), both pass the check with the same smallest gaps (the margin of 0.01 mm kept),
with no crossings; copper differs by -6 % to +9 %, vias by a handful (ALU: 19 against 7). That is
the size of the routing's own sensitivity: RAM Selector Tree routed by the Python itself with only
the order of two tied gates changed (a stable sort in `airwire_path`, see below) gives 110 vias and
22,325.9 mm of copper instead of 104 and 23,262.8.

ulx3s failed the check in both, identically, until the anchors (see "Changes made after the port"):
a teardrop's fill 0.1 mm inside a keepout that covers the far end of a pad (L2-2). Its row above is
measured since then (before: Python 211/462, 74 vias, 1548.5 mm, 37.0 s; Java 211/462, 71 vias,
1690.4 mm, 17.4 s; both VIOLATIONS, keepout -0.1000). 258 of its pads lie in keepouts; 254 lie
wholly inside them or have no legal way out, and their connections are counted as open
(`--ignore-keepouts` routes them). Both now race all eight variants on it (one connection or two
stay open among the reachable ones), hence the longer times.

**Routed on the Python's maps the Java's routing is the Python's.** `RouteParityTest` (slow) builds
every layer's map from the Python's triangulation (dumped by `tools/dump_route.py`) and runs the
whole command line, raced variants and all, with 8 threads and again with 1:

| Board | Python's routing | Java on the Python's maps |
|---|---|---|
| Word of RAM | 85/85, 0 vias, 12 rounds of rip-up | identical (every wire through the same points to 1e-6, the same vias, rounds, corners rounded, teardrops, length; copper to 4e-5), 8 and 1 threads |
| blinkSP1 | 57/59, 34 vias | identical, 8 and 1 threads |
| ulx3s (4 layers, planes) | 212/462, 72 vias, 35 fanout vias (since the anchors: 211/462, 74, 37 before) | identical, 8 and 1 threads (two fanout stubs into a plane end 0.3 µm apart: JTS against GEOS) |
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

## Changes made after the port, in both

The Python and the Java are changed together, the Java a port of the Python's change, and kept
in exact agreement.

- **Pads whose centre lies in a keepout: the anchor** (design 13.1). A trace ended on its pad's
  centre, and the stubs from the centre to the ring were what `exit_windows` tested; a pad whose
  centre lies in a keepout (the gold fingers of an edge connector, in a rule area that forbids
  tracks and allows pads) therefore had every edge dead and could not be reached (km11g-big: 70
  fingers). Now `geom.Exits.anchors` (`exits.anchors`) gives such a pad, per layer, a point of its
  copper clear of the keepouts (the largest piece of the pad drawn in by half the trace, less
  the keepouts inflated by their clearance plus half the trace; its centroid, else
  `getInteriorPoint`, GEOS's `point_on_surface`), held in `PlanarMap.padAnchor` (`pad_anchor`,
  copied by `copy()`). `PlanarMap.padEnd`/`padEnds` (`pad_end`/`pad_ends`: the centres, in their
  order, with the anchors in place of theirs, `{**pad_centre, **pad_anchor}`) are where a trace
  ends; `padCentre` stays where the pad is (airwires, the search's estimates, `Context.padCentre`).
  Used by: `Exits.exitWindows` (stubs from the anchor), `Relax` (the ends of every trace,
  `endPad`), `Teardrop.teardrops` (a new last argument, the layer's anchors: an anchored pad's
  teardrop is `polygonal` from its anchor, round pads too), `Fanout.fanout` (a new overload with
  the anchors per layer: the stub starts there), passed by `Router`. Also: a teardrop is kept out
  of a keepout over its own pad too (`ownCopper`, the Python's `own_copper`: the pad less the
  keepouts within their clearance of it, inflated by that clearance), which was ulx3s's one
  violation of the check; and `Cli.whyBuried` measures the edge on the part of a pad outside the
  keepouts of its layers. Pads with no anchor and not within a keepout's clearance are not
  touched: of the boards of `boards/` only ulx3s routes differently (19 pad-layers anchored, 514
  near a keepout). Tests: `RouterTest.aPadWhoseCentreLiesInAKeepoutIsJoinedWhereItsCopperIsFree`,
  `RouterTest.aTeardropKeepsOutOfAKeepoutOverItsPad`,
  `io.IoTest.aPadInAKeepoutNearTheEdgeIsToldItIsTheKeepout` (the Python's
  `test_a_pad_whose_centre_lies_in_a_keepout_is_joined_where_its_copper_is_free`,
  `test_a_teardrop_keeps_out_of_a_keepout_over_its_pad`,
  `test_a_pad_in_a_keepout_near_the_edge_is_told_it_is_the_keepout`); `assertClean` takes a
  trace's end at the pad's anchor where it has one. The fixture `route_ulx3s.json` is made again.

## Status

See the table at the end of this file, kept up to date as packages are ported.

| Python module | Java | Ported | Tests |
|---|---|---|---|
| `io/dsn.py` | `io.Dsn`, `io.Design` | yes | `io.IoTest`, `io.DsnParityTest` (every board of `boards/` identical) |
| `io/kicad.py` | `io.Kicad` | yes | `io.IoTest` |
| `io/check.py` | `io.Check` | yes | `io.IoTest.sessionParity` |
| `io/ses.py` | `io.Ses` | yes | `io.IoTest.sessionParity` (SES identical) |
| `realize/kernel.py` | `realize.RelaxKernel` | yes | `realize.RelaxKernelParityTest` (generated discs, and `pull` on the arrays relaxation gives it: identical) |
| `realize/relax.py` | `realize.Relax` | yes (no numba fallback: none needed) | `realize.RelaxParityTest` (7 routed boards: relax, touched discs, repair discs, realize, to 1e-9; `copper_length` to 1e-4 relative, see above) |
| `realize/drc.py` | `realize.Drc` | yes (violations in another order, see above) | `realize.SmoothDrcParityTest`, `realize.RelaxParityTest` |
| `realize/smooth.py` | `realize.Smooth` | yes | `realize.SmoothDrcParityTest` (incl. `test_corner_is_left_alone_where_an_arc_would_break_a_rule`), `realize.RelaxParityTest` |
| `realize/terminals.py` | `realize.Terminals` | yes | `realize.RelaxParityTest` (straighten, and every end hopped round its pad: same results, paths, traces) |
| `realize/teardrop.py` | `realize.Teardrop` | yes | `realize.TeardropParityTest` (helpers; `test_a_teardrop_fill_met_from_a_long_pads_side_ends_on_the_pad`), `realize.RelaxParityTest` (teardrops of 7 boards) |
| `topo/kernel.py` | `topo.Kernel` | yes (`astar`, `estimate`, `walk_back`, `cells`, `locate`, `roomy`, `rooms`, `via_points`; no numba fallback) | `topo.SearchParityTest` |
| `topo/search.py` | `topo.Search` (`Route`, `Reach`, `Seeds`, `Options`) | yes | `topo.SearchTest` (all of test_search.py), `topo.SearchParityTest` (728 searches identical) |
| `topo/sites.py` | `topo.Sites`, `topo.Site` | yes | `topo.SitesTest` (test_sites.py but the two tests that need `locate` and `realize`; the random-operations test without its realised-geometry oracle), `topo.SearchParityTest` (sites on 7 boards: identical map and state) |
| `topo/state.py` | `topo.TopoState` (+ `copy`, `journal`) | yes | `topo.TopoStateTest` (all of test_topo_state.py) |
| `topo/costs.py` | `topo.CostParams`, `topo.Costs` | yes | `topo.SearchParityTest` (parameters of each map) |
| `topo/barrier.py` | `topo.Barrier` | yes | `topo.RunsTest` |
| `topo/runs.py` | `topo.Runs` | yes | `topo.RunsTest` (all of test_runs.py) |
| (copies for worker threads) | `PlanarMap.copy`, `TopoState.copy`, `Site.copy` | yes | `topo.CopyTest` |
| scipy `distance_transform_edt`, `cKDTree.query(k=2)`; `math.hypot`, `np.hypot` | `geom.Edt`, `geom.Spatial.nearestOther`; `geom.PyMath` | yes | `geom.PyMathTest` |
| `plan/path.py` | `plan.Paths`, `plan.Plan` (`Path`), `plan.Legal` | yes | `plan.PlanParityTest`, `plan.ContextTest` |
| `plan/context.py` | `plan.Context`, `plan.Connection`, `plan.Layer`, `plan.Options`; `plan.Events`, `plan.Progress` (the sinks) | yes (+ `Context.copy` for worker threads) | `plan.PlanParityTest`, `plan.ContextTest` (the tests of test_router.py and test_own_copper.py that need no router; see below) |
| `plan/candidates.py` | `plan.Candidates` | yes (the layers of a connection searched one after another, not in a thread pool) | `plan.PlanParityTest` |
| `plan/select.py` | `plan.Select` | yes | `plan.PlanParityTest` |
| `plan/commit.py` | `plan.Commit` | yes | `plan.PlanParityTest` (also in batches of three) |
| `plan/ripup.py` | `plan.Ripup` | yes | `plan.PlanParityTest` (with `checkUndo` too) |
| `plan/slide.py` | `plan.Slide` | yes | `plan.PlanParityTest` |
| `plan/fanout.py` | `plan.Fanout` | yes (earlier) | `RouterTest.aPadItsPlaneDoesNotReachGetsAViaDownToIt`, `RouteParityTest` (ulx3s: 35 fanout vias, the same; two stubs into a plane end 0.3 µm apart, JTS against GEOS) |
| `router.py` | `Router`, `RoutingResult` (`Result`), `Router.Kept`, `Router.Args` | yes | `RouterTest` (test_router.py), `OwnCopperTest` (the routing tests of test_own_copper.py), `RouteParityTest` (5 real boards identical, see "End-to-end results") |
| `settings.py` | `Settings` | yes (the same file, byte for byte) | `SessionTest`, `io.IoTest` |
| `session.py` | `Session`, `Session.Job` (a thread, not a process) | yes | `SessionTest` (test_session.py) |
| `progress.py` | `ProgressEstimate` (`Timings`, `Estimator`, `ProgressBar`) | yes | `VizTest` (test_viz.py) |
| `accel.py` | `Accel` (status and self-check only: no fallback) | yes | `RouterTest.kernelSelfCheck` |
| `cli.py` | `cli.Cli`; `Main` dispatches (no arguments, `--app`, `--self-test`: the app) | yes | `io.IoTest` (the CLI tests of test_io.py) |
| `parallel.py` | `Parallel` (threads) | yes (earlier; + stop flags with a parent, grace for abandoned workers) | `ParallelTest` (test_parallel.py, for threads) |
| `viz/svg.py` | `viz.Svg` (+ `exportResult`) | yes | `VizTest` |
| `bench/run.py`, `bench/perf.py` | `bench.Run`, `bench.Perf` | yes (perf's `--write` not) | |
| Python's set order (where it decides) | `util.PySet` | yes | `util.PySetTest` (400 sets against CPython 3.13) |
| `app.py` | `app.App`, `app.MainWindow`, `app.RoutingPanel`, `app.BoardView`, `app.Picked`, `app.SettingsDialog`, `app.SelfTest` (+ Swing helpers `Theme`, `Gpu`, `RowsPanel`, `WrapLabel`, `HeightForWidth`, `Ui`) | yes (see "App") | `app.AppTest` (test_app.py but the fallback test; headless, the window off screen; `selfTestInAWindow` in a real window, `./gradlew testApp`) |
| `__init__.py` (`safe_output`) | `Version.safeOutput` | yes | |

Tests of test_router.py and test_own_copper.py, in `plan.ContextTest` (no router needed):

- `test_a_via_plan_that_does_not_fit_leaves_no_trace` (the plan is refused by `within` once its
  vias are settled, where the Python makes `sites.legalise` fail: more to take out again);
- `test_a_search_takes_the_detour_that_leads_to_its_nets_trace`;
- the decomposition halves of `test_multi_pin_net_uses_a_spanning_tree`,
  `test_pads_whose_copper_touches_are_joined_already` and
  `test_a_pad_no_trace_can_reach_leaves_its_connection_open_and_counted`;
- `test_a_connection_lifted_is_put_back_exactly`, `test_a_shared_via_stays_while_a_trace_is_on_it`
  and `test_pieces_that_share_a_gate_are_put_back_as_they_were`, on a board routed by
  `Router.routeOnce`, as the Python's tests route it with `router._route_once`.

The tests deferred to the port of router.py are in `RouterTest` and `OwnCopperTest`; those of
test_io.py that need the CLI or the settings at the end of `io.IoTest`; the two of test_sites.py
that need `locate` and `realize` (and the crossing oracle of its random operations) in
`topo.SitesTest`, on Tinfour's maps. Not ported: `test_racing_without_fork_routes_as_with_it`
(threads only), `test_python_fallback_without_numba` and most of
`test_kernel_self_check_never_crashes_and_falls_back` (there is no fallback), the test of
test_parallel.py on workers that outlive their parent process (threads cannot), and
`test_app_warns_when_kernels_are_unavailable` of test_app.py (no fallback either; the rest of
test_app.py is `app.AppTest`). `RouterTest.viasSlideToWhereTheirTracesRunStraighter` routes on the
Python's map of the crossing board: on Tinfour's the board routes another way (shorter, 122.5 mm
against 127.8) and its vias are already where sliding gains nothing.
