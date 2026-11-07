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
- Coordinates of rings come out in the same order as GEOS gives them in
  nearly every case. Code must not depend on a ring's start point.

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

- **Numbers.** Millimetres as `double`, as in Python. `EPS = 1e-6`.
  Python `int()` of a float is `(int)` (truncation); `//` and `%` on values
  that can be negative are `Math.floorDiv` / `Math.floorMod`; `round()` is
  `Math.rint` (both round halves to even); `math.inf` is
  `Double.POSITIVE_INFINITY`; `math.hypot`, `np.hypot` and `math.dist` are
  `Geo.hypot` (which is `Math.hypot`: as exact as Python's; do not replace it
  by `sqrt(x*x + y*y)` without measuring that results do not change).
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

## Status

See the table at the end of this file, kept up to date as packages are ported.

| Python module | Java | Ported | Tests |
|---|---|---|---|
