# Porting WeaveEngine from Python to Java

The Java version is a port of the Python WeaveEngine in `../WeaveEngine`
(commit 083a910). The Python is the reference: its behaviour, its comments and
its design document (`../WeaveEngine/docs/design.md`) say what the Java must
do. Where the Java differs on purpose, the difference is written down here.

The aim after the port is to bring WeaveEngine into Freerouting
(`../freerouting`). So the code follows Freerouting's style (Google Java
Format: 2 spaces, 100 columns) and keeps its routing engine free of UI.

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
- Not covered by a parity test yet: anything with via sites (round vias as one disc, via
  keep-offs, clamped ends at a via), since sites cannot be made in Java yet.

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

## Status

See the table at the end of this file, kept up to date as packages are ported.

| Python module | Java | Ported | Tests |
|---|---|---|---|
| `io/dsn.py` | `io.Dsn`, `io.Design` | yes | `io.IoTest`, `io.DsnParityTest` (all six boards identical) |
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
