# Improvements 2: a review of the code for correctness and performance

Written 2026-12-06, against commit c98c670 (`main`, the tree clean). It lists what a reading of all of
`src/main/java` (about 50 000 lines) and three profiled runs found. Nothing in the repository was changed.

**Since then** (the evidence: `notes/12-review-fixes.md`). The text below is the review as it was written; the
line numbers are c98c670's.

| State | Findings |
|---|---|
| Mended, the routing unchanged (bench byte-identical) | T3 (the check reports), B1, B2, B3, B4 (`--dogbone-depth=`), P1 (the pre-test and the half of the pairs; not yet the second whole-layer check), P3, P4, P5, C2, C3, the layer sets' order, `RR_WORKERS` |
| Mended, a result changed on purpose | I1 (blinkSP1 has its hexagon: 57/58 where the rectangle gave 58/58 with copper outside the board) |
| Mended, changes a run only with its switch | R5/N4 (the late via price; `ctx.narrowed` is not yet carried), X1's first part (the join of Glasgow's pairs 1075 s -> 115 s) |
| Mended | the exit status (3 for a result that breaks a rule) |
| Written, behind a switch that is off, being judged over perturbed sets | T1 (`we.x.hist`), N1 (`we.x.hold`), C1 (`we.x.paths`), C5 (`we.x.restore`), T5's `catchUp` (`we.x.catchUp`) |
| Open | everything else |

## Summary

No finding says the router's method is wrong, and the rules it sets itself (determinism, exact undo, copies
per variant, no time in a decision) hold nearly everywhere; the reviewers' lists of what they checked and
found sound are at the head of each section. What was found is of four kinds. The entries under each are the
ones to look at first; the rest is in the sections.

**1. Results that are judged on something else than was thought.** These come first because the judgements
of the last weeks and of tonight's runs rest on them.

| | What | Where |
|---|---|---|
| I1 | **blinkSP1 is routed inside its bounding rectangle, not its hexagonal outline**: in `Z5-def`'s base result 143 trace points and a via lie outside the board. It is the board the via price "loses on" | `io/Dsn.java:565-596` |
| B1, B2 | `Perturb --compare` decides by `routed` though the totals differ between the runs (plane joins), and drops boards or runs that are missing or failed on one side without a word | `bench/Perturb.java:570-607` |
| B3 | Perturb kills a run after 3600 s by default; `./gradlew perturb -Dwe.x=` compares the default with itself | `bench/Perturb.java:112`, `build.gradle:115-121` |
| R5, N4 | The via price is not carried by `adopt`: the diagnosis and the escapes of a `viaPitches.late` run are worked out with the early price; a short negotiation never switches. The routing of tonight's runs is not touched, their reasons and escapes are | `Router.java:2198-2223`, `plan/Ripup.java:132-135` |
| I3 | The independent check does not measure a via against pads, fixed copper, keepouts or the edge, nor a trace wholly outside the board | `io/Check.java` |
| R3 | With the defaults the number of raced variants is the machine's worker count, so the result differs between machines | `Router.java:2282-2289` |

**2. State that is not what the code believes.** All change the routing when mended, so each needs a
perturbed judgement.

| | What | Where |
|---|---|---|
| T3 | The local state check throws where it should report, and `commit` takes the throw for a refused plan: the corruption it exists to stop on passes silently, in every mainboard run | `topo/TopoState.java:408`, `plan/Context.java:1567` |
| C1 | `undo()` of a commit with a via leaves the stored gate paths of the wires that via moved stale (the barrier, `penalise` and `stuckGate` read them) | `plan/Context.java:1015-1020`, `1605-1621` |
| T1 | The history price stays on a via slot's edge numbers when another via, elsewhere, takes them | `topo/Sites.java:840-854` |
| T2 | A capacity lowered by the drawing's feedback is given back by any sleep, wake or move of the via at that gate | `topo/Sites.java:2023-2035` |
| N1 | `settle`'s first `legalise` ignores `hold`: the second settle's later tries place the same connections again | `plan/Ripup.java:739-740` |
| R1 | The "best try once more" of the second settle runs with another `broke` set than the try that was counted | `Router.java:3272-3339` |
| N2 | `replan` refuses every plan with a via while any gate anywhere is over-full | `plan/Ripup.java:1718-1734` |
| D1 | A teardrop is never tested against another net's teardrop | `realize/Teardrop.java:593-627` |
| X2 | With pairs, the wide net's via (about 1.0 mm on Glasgow) sets the distance between vias for **every** net: a likely part of "38 open at U8 with pairs, 2 without" | `plan/Paths.java:473`, `plan/PairNets.java:582` |

**3. Time.** Measured on three bench boards (section 2); every mend here is meant to be byte-identical and
must be shown so by the bench check.

| | What | Share today |
|---|---|---|
| P1 | The design-rule check measures each distance two or three times through unprepared JTS calls, and checks the whole layer twice a round | 17 to 23 % of km11g-small and km11g-big |
| P3 | `Paths.seeds` locates every via point before the cheap bound test | up to 10 % (ulx3s) |
| C2, C3 | A search on the last hop that can give nothing; a failed search repeated | one flood search in about ten per `find`; one per `bestRoute` of a walled-in connection (not measured) |
| P4, P5, P8 | `viaPoints` (the column scan, `roomy`'s square roots), what a search reads about its net | 5 to 7 % each |
| X1 | Pairs: about 17 minutes of one thread outside the race on Glasgow, most likely `PairNets.join`. **Time `join` alone first**: it needs no routing and is the short test the pairs work waits for | 1052 s against 42 s |
| T4 | The site log grows for the whole run (memory, not time): a candidate for a mainboard variant's growth | not measured |
| P2 | The heap's sift-up is the largest single cost and has no byte-identical mend | 17 to 29 % |

**4. Cases not handled and smaller matters**: a `string_quote` other than `"` (I2), comma-joined net classes
and unmatched areas in custom rules (I4), pads with an offset (I5), the limit of 4095 rings a layer in the
triangulation with a message that says otherwise (G1), `Set.copyOf` iterated in `neck` (section 13), a gate's
limit of 15 wires that nothing reports (T5), the exit status 0 with violations (B4), the application's
"Improve" after a change of rules (B5), and the lists of smaller ones in each section.

**What this review is not.** Nothing was fixed or tried; no test and no perturbed set was run; the mainboard
was not profiled. About half the findings were read again by me after the reviewer (marked **checked**); the
others are as the reviewers reported them, with the code quoted to them (marked **reported**), and a few
could not be settled by reading (**unsure**). A finding marked reported should be read in the code before
work is planned on it.

## 1. How this was made, and how far each finding can be trusted

- **Reading.** The sources were read package by package by nine reviewers (subagents), each given the
  architecture document, the determinism rules and the lists of what was tried before (`notes/tried.md`,
  `notes/03-speed.md`). Each finding below says how far it was checked:
  - **checked**: I read the code again myself after the reviewer and it is as described;
  - **reported**: the reviewer read all the code involved and quoted it, I did not read it again;
  - **unsure**: something could not be settled by reading; the entry says what.
- **Measuring.** Three bench boards were routed with today's jar under Java Flight Recorder
  (`-XX:StartFlightRecording=...,settings=profile`), with the bench command of `CLAUDE.md` (`--workers 4
  --portfolio 8`, `-Xmx6g`): km11g-small (71 s, 248 of 248), ulx3s (106 s, 206 of 590) and km11g-big
  (10:35, 394 of 396). Shares below are shares of the execution samples (about one per 20 ms a thread), so
  shares of CPU time over all threads. **The mainboard was not profiled** (it needs an agreed window); its
  last profile is the one of 2026-11-21 in `notes/03-speed.md`, from before `atRule`, `exact.early` and
  `planes.join`.
- **Not done.** No fix was tried, so "byte-identical" below is a claim from reading, to be proved by the
  bench check of `CLAUDE.md` before any of it is kept. No test was run. Line numbers are those of c98c670.
- Findings are numbered by area: `P` performance (measured first), `R` the pipeline in `Router`, `D` the
  drawing (`realize`), `T` the map and the search (`topo`), `C` the context and the planning phases, `N` the
  negotiation and the settle, `G` placement before routing and geometry, `X` differential pairs, `I` reading
  and writing, `B` the bench tools and the front ends.

## 2. Where the time goes today (measured)

Share of the samples in a method and what it calls ("in all"), or in the method itself ("self").

| What | km11g-small | ulx3s | km11g-big |
|---|---|---|---|
| `Kernel.Workspace.push` (self: the sift-up loop) | 16.5 % | 28.8 % | 28.9 % |
| `Kernel.astar` (self) and `Workspace.pop` | 8.2 + 2.1 % | 17.7 + 7.8 % | 6.0 + 4.0 % |
| `Drc.check` in all (from `Relax.realize` and from `Exact.mend`) | 23.1 % | 3.4 % | 16.9 % |
| of that `Spatial.Tree.dwithin` | 19.7 % | 5.5 % (2.1 % of it from `Room.refuser`) | 15.2 % |
| `Math.hypot` at the top of the stack (all of it inside JTS distance code) | 23.7 % | 6.0 % | 14.1 % |
| `Paths.locate` | 3.3 % | 9.6 % | 5.0 % |
| `Kernel.viaPoints` in all (with `searchSorted`) | 4.7 % | 5.3 % | 7.0 % |
| `Search.own` in all (`beside`, `far`, the pads by net) | 5.4 % | 1.8 % | 7.1 % |
| `Sites.*` in all (flip, delete, create, rewind) | 11.1 % | 2.2 % | 6.6 % |
| `Candidates.severed` in all (`Runs.crossCount`) | 2.4 % | 1.1 % | 3.9 % |
| `Slide.slide` in all | 7.6 % | 1.7 % | 6.1 % |

By phase, km11g-big: `Ripup.negotiate` 42.9 %, `Ripup.settle` 33.3 % (`replan` 16.1 %, `unvia` 10.4 %,
`untangle` 4.9 %), `Router.realize` 19.7 % (of which `Drc` 17.0 %, `Exact` 9.4 %), `commitAll` 2.2 %.
Garbage collection is not a cost: 2.7 s of pauses in the 71 s run, 1.3 s in the 106 s run.

So on the bench boards a fifth to a quarter of a run is the design-rule check, not the search; on
km11g-small the check costs more than the search's heap. That part is new since the scan of 2026-11-21.

## 3. Performance

### P1. The design-rule check measures every distance two or three times, and the whole layer twice a round (measured; checked)

`realize/Drc.java:216-351` (`check`), `geom/Spatial.java:60-68` (`Tree.dwithin`), `realize/Relax.java:2140-2144`,
`realize/Exact.java:66-90`. **15 to 20 % of a bench run** (`dwithin` under `Drc.check`: 19.7 % on km11g-small,
15.2 % on km11g-big, split evenly between lines 247 and 302 and between the two callers).

- **Trace against trace (line 302).** `tree.dwithin(piece, reach)` runs JTS's `isWithinDistance` for every
  candidate whose envelope is near, for `j < i` too, and only then is `i < j` asked: each pair is measured
  twice and one answer thrown away. The pairs kept are then measured a third time (`a.line().distance(b.line())`,
  line 343), after `crosses` (a full relate) has been asked of every pair, and only then are two wires of one
  net let go (line 336).
- **Trace against copper (line 247).** `dwithin` measures, then line 256/257 measures the same pair again.
- **The whole layer twice a round.** With `exact.early` (the default) `Exact.mend` first runs `Drc.checkExact`
  over the layer and `Relax.realize` then runs `Drc.check` over the same lines: the same candidates, the same
  distances, another threshold. `Drc.fixed(board, layer)` (every pad's `maskOf`, an STRtree) is built three times
  in that round: in `mend`, inside `checkExact` and inside `check`. `mend` also copies every polyline twice and
  builds a `Drc.Live` (an index of every segment) before it knows whether there is anything to mend.
- **`Math.hypot`.** All of this ends in JTS's `Coordinate.distance` and `Envelope.distance`, which call
  `Math.hypot` (in Java a slow, pure-Java routine: `FdLibm.Hypot`, with `Double.isFinite` at the top of 15 % of
  km11g-small's samples). `Geo.hypot` exists because of that cost; the JTS calls do not go through it.
- **Reach by the widest trace.** `reach = widestAny + 2 * widest - slack` uses the widest trace of the layer,
  and the candidates come from the envelope of a whole trace: one wide power trace, or one long diagonal one,
  makes candidates of everything.

What to do, cheapest first; each keeps the list of violations and their order, so the routing byte-identical:

1. In the pair loop take `tree.candidates(...)` (envelopes only), keep `j > i`, drop same wire and same net,
   then measure once: `dist = a.distance(b)`; a crossing is `dist == 0` (ask `crosses` only then). The
   `dwithin` prefilter adds nothing: a pair beyond `reach` cannot be nearer than `need - slack`.
2. In the copper loop likewise: candidates, the net test, one `distance`.
3. Make `Fixed` once per `Relax.realize` (the board does not change between its rounds) and hand it to `mend`,
   `checkExact` and `check`. In `mend` return at once when `checkExact` finds nothing within `most`, before
   the copies and the `Live`.
4. With `atRule` (the default) the plain check is a subset of the exact one (the same `need` and `circles`,
   the threshold `need - margin - GRID` against `need - margin`): when `mend` pushed nothing and its check
   found nothing, `Drc.check` cannot find anything and can be skipped. (To be confirmed on the bench: it holds
   only while `slack(rules)` is `margin + GRID`.)
5. The distances themselves by an own segment-to-segment routine on the `double[]` points with `Math.sqrt`,
   instead of JTS line strings. This one can differ in the last bit from `Math.hypot`, so it needs the bench
   check to show it byte-identical; it is where most of the 14 to 24 % of `Math.hypot` would go.
6. The outline test (`line.distance(boundary)` and `board.outline.contains(line)`, lines 276-289) runs
   unprepared against the whole outline for every piece: a `PreparedGeometry` of the outline and a segment
   index of its boundary, kept on the board.

`Teardrop.Fits.test`, `Room.refuser` (`plan/Room.java:263`, 2.1 % of ulx3s through `Fanout.fanout`),
`Exits.exitWindows` and `io.Check.measure` use `dwithin` followed by `distance` in the same way.
`Tree.dwithin` and `Tree.intersects` also box every hit into a `List<Integer>` and unbox through a stream.

### P2. The search's heap: a quarter of the time is the sift-up of `push` (measured; no byte-identical fix)

`topo/Kernel.java:98-125`. 16.5 / 28.8 / 28.9 % of the three runs in `push` itself, nearly all at the loop
(lines 112-121); `pop` is 2 to 8 %. On the mainboard of 2026-11-21 it was 39.9 %.

Why push and not pop: a popped node pushes several successors, the search stops with most of them still in
the heap, and with a weighted estimate a successor nearer the goal has a smaller `f` than what is in the
heap, so it climbs most of the heap's height. "The heap in one array" (tried, no gain) fits that: the cost is
the number of levels, not the three arrays.

Nothing here can be made faster and stay byte-identical, because the order in which equal `f` leave a binary
heap depends on the heap's shape: any other queue, a 4-ary heap, or leaving out entries that can never be
popped (`f >= bound` is tested only at the pop, line 440) changes the order among equals, and boards with
lattices of pads have many equals. Two things that would open it, both a change of the routing to be judged
over perturbed runs once:

- **A total order on heap entries** (`f`, then the node number): after that the queue is an implementation
  detail, and a queue made for keys that arrive near the minimum, or a test of `f >= bound` before the push,
  can be measured freely.
- **Fewer pushes.** The estimate is computed per push (`estimate`, a `sqrt` and a lookup in `far`) although it
  depends only on the edge: that part is byte-identical to cache per edge and search (a stamp per edge), but
  it is a small part.

### P3. `Paths.seeds` locates every via point before it asks the cheap question (measured; checked)

`plan/Paths.java:527-533` and `318-355`. `Paths.locate` is 3.3 / 9.6 / 5.0 %, nearly all of it from `seeds`
(`Paths.find:752`), at the walk along a cell's chain (lines 334-335).

```java
int[] tris = locate(pmap, px, py);                       // every point of the other layers
for (int k = 0; k < n; k++) {
  if (tris[k] >= 0 && cost[k] + onward * Geo.hypot(px[k] - goal[0], py[k] - goal[1]) < bound) {
```

- The bound test needs no triangle. Testing it first and locating only the points that pass gives the same
  `at` list (both conditions must hold either way): byte-identical. How much it saves depends on how often
  `bound` is finite; to be measured.
- The grid itself (`LocateGrid`, lines 153-315): a triangle is entered in every cell of its bounding box, and
  the cell size is from the average (`sqrt(2 * triangles)` cells a side). The free space of a board has long
  thin triangles across empty areas (every cell of their box gets them) and many small ones in a ball field
  (one cell gets many), so chains are long where points are asked. Entering a triangle only in the cells it
  really overlaps shortens them; `locate` still returns the lowest-numbered triangle that holds the point, so
  byte-identical.
- A via point comes with the triangle it was made in on its own layer (`Points.tri`); the layers' maps differ,
  so that does not help directly, but consecutive points of one source triangle are near each other: starting
  the chain test at the triangle found for the point before is a cheap first try.

### P4. `Kernel.viaPoints` tests each point against a whole column of vias (measured; checked)

`topo/Kernel.java:694-703`. `searchSorted` and the loop after it: 4.5 % of km11g-big (338 vias), 1.5 % of
ulx3s. The vias are sorted by x only, so for each of up to five points per triangle reached the loop walks
every via whose x lies within `apart`, over the whole height of the board. It grows with the number of vias
(the mainboard has about a thousand, with the dog-bones and plane vias more). A grid of cells of side `apart`
(or the sort by x with a second cut on y) answers the same question in constant time: byte-identical.

### P5. What a search reads about its net is kept for one net only, and the tables behind it are rebuilt at every change of the map (measured; checked)

`topo/Search.java:366-395` (`own`), `topo/TopoState.java:215-238` (`beside`), `topo/PlanarMap.java:980-1000`
(`vertexNets`). `Search.own` in all: 5.4 / 1.8 / 7.1 %; `vertexNets` 1.3 % of km11g-big.

- `_own` holds one entry (net, through, epoch, changes). The negotiation routes one connection after the
  other, each of another net, and every commit raises the epoch, so nearly every search works it out again:
  `beside` (a boxed map of the net's gates, with `IntList.index`, a linear search, per step: 0.8 % of
  km11g-big by itself), the coarse distance map `far` (two passes of `Edt`, 1.7 %), and the pads by net.
- `beside` then walks **every via site of the map** (`map.sites.values()`) to find those of the net: a list of
  sites per net would do.
- `_net_pads` (line 373) is rebuilt for all nets, through a `TreeSet` of all pads, whenever `pmap.changes`
  moved, that is after every via made, moved or taken out; `vertexNets()` loops over all pad edges on the same
  occasion. Both change only at the pads of the site that changed and can be kept up to date there
  (`Sites.createMap` / `deleteMap` / `setNet`).

All byte-identical (the same values, kept instead of made again). On the mainboard these grow with the pad
count (thousands) while a bench board has hundreds.

### P6. `Candidates.severed` counts crossings by building a boxed list per pair of paths (measured; checked)

`plan/Candidates.java:211-235`, `topo/Runs.java:108-125`. 2.4 / 1.1 / 3.9 %. For each loop the trial closes,
each open connection and each element of the loop, `crossCount` walks all entries of one path's `pos` map,
looks each up in the other's (`HashMap.containsKey`, 1.9 % of km11g-big at line 113 alone), boxes the shared
positions into a list and sorts it. Walking the shorter path's gate array against the other's map, and
returning at once when no gate is shared (the usual case), gives the same count.

### P7. Each change after the first drawing draws all layers again in full (reported, from the journal's times; not measured here)

`Router.java:3669-3691` (`realize`), called from each repair round (3203), each pass of `drop` (3529), each
try of the second settle (3282, 3338), `giveBack` (3352), `fillLast` and its loops (3571, 3595, **3626: once
per connection placed one at a time**, with a `ctx.snapshot()` each), `joinRescue` (2873), each pass of
`escape` (3434) and through `Slide.slide`. On the bench boards `Router.realize` is 20 to 29 % of a run
(above); `notes/09-stock-taking.md` has the mainboard's time from drawn to finished at about half the run.

Three things multiply it:

- `TopoState.restore` (`topo/TopoState.java:531-535`) stamps every gate, so every `ctx.restore` throws away
  the whole per-wire cache of `Relax` (D3 below): in `fillLast`'s one-at-a-time loop every refused trial costs
  a full sleeve and pull of all layers. Stamping only the gates whose row differs from the snapshot would keep
  the cache, but needs D3 mended first.
- `Relax.Run`'s constructor rebuilds per-map tables on every `relax` (5 to 13 a `realize`): the pads' rings as
  boxed sets, `own` per wire, `board.routedNets()` (the net table from all pads), the keys of the rules' view
  (`realize/Relax.java:310-363`). With `atRule`, `marginAt` (`455-505`) is worked out for every occupied gate
  of the layer in every `relax` that has one stale wire.
- A layer on which nothing changed is drawn again: skipping it is exact only if a second drawing of an
  unchanged layer equals the first, and it does not always (`Terminals.straighten` hops a "frozen" end there
  and back in every call, D6; the journal's "drawing the same state again moves 4 traces").

A first step that costs nothing: count the `realize` calls and their seconds per call site in the stage log,
on one mainboard run, to see which of these is worth the work.

### P8. Smaller ones

- **`Kernel.roomy`** (`topo/Kernel.java:602-613`) works out the triangle's three side lengths again for each
  of the five via points of a triangle (15 of about 38 square roots a triangle), and `viaPoints` has the same
  three as `sd`, `sa`, `sb` (lines 666-668; bit-equal, since `Geo.hypot` is the root of the same squares).
  Pass them in and keep the division as it is: byte-identical, about a quarter of `viaPoints`. (reported)
- **`Search.Reach.back`** (`topo/Search.java:147-156`): the first path read back from a search allocates
  `new int[largest touched node + 1]`, an array as large as the node table (2 x edges x 16), to map a node to
  its place in the record: a third of all allocation on km11g-small. A scratch array per thread with a stamp,
  or a sort of `touched` with a binary search, avoids it. Byte-identical. (checked)
- **`Room.stroke`** (`plan/Room.java:340`, through `Geo.stroke` and `Geo.union`): 1.3 % of ulx3s; a stub's
  outline is made by a union of buffers for every place tried. (measured)
- **`Planes.count`** (`plan/Planes.java:245`, the union of the fill): 1.1 % of ulx3s, run up to six rounds a
  variant from `Router.joinPlanes`. (measured; see G below)
- **`Board.padsOn` / `obstaclesOn` / `pad(id)` / `Pad.centre()`** (`board/Board.java:154-185`,
  `board/Pad.java:102-107`): each call filters all pads into a new list, scans linearly, or computes a JTS
  centroid; they are called inside loops (`Router.pinched` up to three times a pad, `Router.endZone`,
  `Drc.copper`, `Relax.realize`). Lists per layer and the centre kept on the pad. (reported)
- **The setup of `Router`** (`ends`, `endZone`, `rows`, `pinched`, `planeJoins`, `neckShut`;
  `Router.java:1224-1533`, `2977-2992`): loops over all pads inside loops over all pads (`others.contains(q)`
  on a list, line 1524; `partOf` rebuilt per call; for every pad of a plane net its net's whole pad list
  sorted to take the nearest three). Seconds on the mainboard, once a run. (reported)
- **A thread pool per call.** `Parallel.run` and `firstAccepted` make a new pool, and so new threads with new
  `Kernel.Workspace`s (the node tables grown again from nothing), for every call that is not inside a variant
  (`Parallel.java:104-119`, `145`, `191`): with `--portfolio 1` that is every batch and every `realize`.
  (checked)
- **Snapshots nobody reads.** Without `--quiet` the command line passes an event sink, so every variant builds
  a picture of the whole routing every 0.4 s (`plan/Context.java:2121-2229`: a thinned polyline per wire,
  `estimatedLength()`), and the progress bar drops all but variant 0's progress line (`cli/Cli.java:1219`,
  `ProgressEstimate.java:637-641`). The bench runs use `--quiet`; a user's run does not. (reported)

## 4. The pipeline (`Router`, `Parallel`, `Session`, settings)

### R1. The "best try once more" of the second settle is not the try that was judged (checked)

`Router.java:3272-3339` (`afterDrawn`), with `plan/Ripup.java:1086` (`rescue`).

The second settle makes up to `SETTLE_AGAIN` tries; a try the check objects to is taken back (`ctx.restore(before)`),
and at the end the best try is made again from its `held` set (line 3337). But a try's result depends on
`ctx.broke` too (`rescue` leaves alone every open connection in it), and `brokeBefore` grows after each try
that is given up (line 3325): the redo of try `best` runs with the entries added by that try and by every
later one, so it is not the try that was counted.

- Scenario: try 0 rescues connection Z cleanly, another trace breaks a rule and is dropped; fewer are open, so
  `best = 0`. In try 1 Z is placed again and this time named by the check: it goes into `brokeBefore`. The redo
  of try 0 then skips Z in `rescue` and ends with more open than `fewest` said.
- The redo's result is taken without a test against `fewest` or against the count before the settle.
- Mend: keep a copy of `ctx.broke` per try beside `held` and set it before the redo; and after the redo take
  `before` back if more are open than `fewest`. It changes the result only where the redo differed.
- The redo also repeats a whole settle, a drawing and a drop to get back to a state that existed (on the
  mainboard a settle is ten minutes and more). The comment says why ("the maps can be taken back, not forward
  to a state kept"); a snapshot with the map logs, as `Kept` and `adopt` use between contexts, would do it if
  `Sites.replay` works on a map that was rewound first (not used that way today; to be checked).

### R2. A variant that fails is seen late, the others run on, and nothing can stop them (checked)

`Parallel.java:192-219` (`firstAccepted`), `146-158` (`run`), `222-238` (`get`); `Router.java:2317-2330`.

- Results are taken in item order: if variant 2 throws ten minutes in (an `OutOfMemoryError`, an
  `IllegalStateException` of a state check), `get` reaches it only when variants 0 and 1 have finished, which
  on the mainboard is hours later; then the whole run fails and the finished variants' routings are lost.
- When `get` rethrows, the stop flag is not set; `shutdownNow()` only interrupts, and nothing in the sources
  looks at the interrupt flag. The remaining variants run to their end on daemon threads with their copies of
  the context. On the command line the JVM exits; in the application they keep sending events and holding
  memory, `job.running()` is false, and a second run can be started beside them.
- Mend: on any throwable set `stop`, shut the pool down and wait for it before rethrowing; take the futures as
  they complete (`ExecutorCompletionService`) while still merging in item order, so a failure shows at once.
  Results unchanged.

### R3. With the defaults, how many variants are raced depends on the machine (checked)

`Router.java:2282-2289`, `Parallel.java:38-44`. `Options.portfolio` is 0 by default, and then
`count = min(8, workers)` with `workers` the cores (at most 12) or `RR_WORKERS`: two cores race two variants,
eight race eight, `--workers 1` none. The help says so ("one per worker, up to 8"), but it is against section 5
of the architecture document ("the same input and settings give the same result with 1 or 8 workers") and
`routeBoard`'s Javadoc. The bench passes `--portfolio 8` and is not touched; a plain `rr board.dsn` and the
application are. Mend: the automatic count a constant (8, or `FAST_VARIANTS`), the workers deciding only how
many run at once. Related: the race passes `heat.size()` as the worker count (line 2325), so `--workers 1
--portfolio 8` still runs four threads with four copies of the context.

### R4. The application routes with other cost parameters than the command line (checked)

`Session.java:94` against `Router.java:425-426` and `cli/Cli.java:1214-1219`; `topo/CostParams.java:151-163`,
`topo/Costs.java:11-22`.

`Session.work` passes `Settings.costParams(settings, PlanarMap.build(design.board, 0))`: the parameters scaled
by the median pad pitch of layer 0 **of the board as read**. The command line passes none, and `routeBoard`
then scales them by the median pad pitch of layer 0 **of the board as routed**, after ways out, dog-bones,
plane vias with their stubs and bridges were added as pads. A via and a stub beside every plane pad and deep
ball change that median, and with it `lambdaX`, `lambdaSever`, `lambdaConf`, the crossing penalty and (with
`viaPitches`) the via price. So on a board with a BGA or planes the application's routing is not the one any
measurement was made of. (Not settled by reading: by how much the median moves on a real board.) Mend:
`Session` passes `.overrides(settings.costOverrides())` and no `params`, which also saves a triangulation of
layer 0 per run. The command line and the bench stay byte-identical.

### R5. `adopt` does not carry the via price, nor the list of narrowed gates (checked)

`Router.java:2198-2223` (`adopt`), `plan/Ripup.java:132-135`. With `-Dwe.viaPitches=46 -Dwe.viaPitches.late=8`
(tonight's candidate) each variant sets `params.viaCost` to the late price at round 8 on its own copy of the
parameters; the parent adopts `presFac`, the rounds and `broke`, not `viaCost`/`viaLate`. After the race
`Diagnosis.connections` and `Escape.make` search (`Paths.find`) with the early price: the reasons given for
what is open, and the escapes, are worked out with another via price than the routing ended with. A run that
goes on from a routing (`resume`) never switches at all (`maxRounds != null`). `ctx.narrowed` is likewise not
in `Kept`: a run that goes on from a routing whose narrowed gates were kept can never give that room back.
Mend: both into `Kept`. **Worth doing before the via default is judged from `night6`**: the routing itself is
not touched, the diagnosis and the escapes of those runs are.

### R6. Stop takes effect only at the next progress report (reported)

`Session.java:239-255`, `plan/Context.java:2114-2117`, `plan/Ripup.java:199` and `742`. The stop flag is read
only in `Context.report`: once a negotiation round, once at the start of `settle` (which then runs refine,
fill, untangle, unvia, replan and rescue without a report). `cancel()` waits 3 s on the event thread, says
"stopped", and the variants run on to their next report (a round, or a whole settle: 10 to 15 minutes on the
mainboard) with their memory; Route is offered again at once. Mend: look at the flag at each sweep of the
settle's passes and each connection of `fill`/`rescue` (it changes only when a stopped run stops), and keep
the job "stopping" until its threads have ended.

### R7. Smaller ones in the top level (reported unless said)

- **`Router.neck` has no test of the 64-area limit** (`Router.java:1146`; `neckShut`, `branches` and `ends`
  have one at 62 or 63, `board/Locals.java:216` throws at 64): a board whose rules already name close to 64
  areas and that has a few fine-pitch parts fails in the setup instead of leaving those parts their width.
  (checked)
- **A sink can cost a routing.** The progress bar measures durations with `currentTimeMillis`
  (`ProgressEstimate.java:86`); a clock stepped back gives a share over 1, the bar's rest
  `".".repeat(width - filled)` then has a negative count and throws, and `Context.report` lets it through: the variant dies (and by R2 the
  run, late). `nanoTime`, a clamp, and a `catch` round the sinks.
- **`RR_WORKERS=auto`** (or `4.0`) is a bare `NumberFormatException` from the first parallel call
  (`Parallel.java:41`). (checked)
- **`timings.json` and `settings.json` are rewritten in place** (`ProgressEstimate.java:170-218`,
  `Settings.java:461-470`): two instances lose each other's records, a crash leaves a cut file that is then
  read as "the defaults" without a word and overwritten at the next save. Write a temporary file and move it.
  `Settings.convert` lets `NaN` through for a double (`"margin": NaN` reaches the rules), and `save` then
  throws from Gson.
- **`--portfolio 1` makes a full copy of the context per worker thread in Phase 1** (`Parallel.java:144` with
  `Candidates.generateAll`): up to 12 copies alive, more than a heat of four.

## 5. The drawing (`realize`)

P1 and P7 above are the large ones here. Checked and sound: the per-wire cache is invalidated by gate stamps
on every insert, remove, restore and map change (but for D3 and D4); nothing in `realize` is written across
layers; `RelaxKernel` has no square root or arc function outside its domain and every loop is bounded.

### D1. A teardrop is never tested against another teardrop (checked)

`realize/Teardrop.java:593-627` (`Fits.test`). A teardrop is measured against pads, obstacles and the other
traces as centre line plus half width; the teardrops already accepted are not among them. Two pads of
different nets whose traces converge after leaving (a fan-in from large pads) each get a flank that bulges
towards the other; each passes its own test while the two flanks are nearer than the clearance. The first try
breathes by half a clearance, the later ones by none. Whether it occurs on a board was not shown; KiCad would
report it as a clearance error between two teardrops. Mend: keep the accepted teardrops' copper with its net
and test against those of other nets.

### D2. `Exact.mend` builds everything before it knows there is work, and acts on violations that are gone (checked for the first part)

`realize/Exact.java:66-98`, `224-229`. The cost is in P1. Correctness: the pushes of a round loop over the
violations as they were at its start; after an earlier push measured its wire again, a later violation of the
list may be gone, yet its wire is pushed by the old amount from the old place and kept if "not worse".
`worse` (line 224) refuses only a deeper deepest violation, or a larger count with more missing: a push that
trades a 3 um shortfall for a 25 um one at the same count is taken while a deeper one exists elsewhere.
The round-level comparison keeps the layer no worse than it came in, so the cost is lost pushes, not a wrong
drawing. (reported)

### D3. The order of `relax`'s result depends on what was in the cache (checked)

`realize/Relax.java:1539-1564`, `1608-1609`, `1640`. `lines`, `where` and `touch` are insertion-ordered maps;
the first loop puts the wires whose pulled line was kept in at once (line 1559) and the others only when they
are pulled (`pull(first, false)`), so the same state is returned in another order depending on which wires
were cached. That order is the order `Terminals.straighten` hops ends in (one hop can refuse the next), the
order of `Drc`'s violations (which decides ties in `cut()`), and the order `Smooth` and `Exact` take wires
in. A run is still reproducible. But **the cache is not transparent**: any change to what is cached (P7), and
any `restore`, changes the routing; and it may be the reason for the journal's "drawing the same state again
moves 4 traces" (`notes/09-stock-taking.md`, not established). Mend: give every wire its place in the first
loop (`lines.put(w, null)`), or build the result over `state.wirePath`. Not byte-identical with today's runs;
it is what later speed work on the cache needs first.

### D4. With `atRule` a kept sleeve does not see a change of the margin at its vertices (reported)

`realize/Relax.java:425-433`, `455-475`, `1697-1705`. A disc's radius at vertex `u` includes `vMargin[u]`,
the least room of every occupied gate ending at `u`; a kept sleeve goes stale only by the wire's own gates.
A wire routed through another gate at `u` that is exactly at the rule changes the margin there, and the first
wire is still drawn with the old one, by up to `rules.margin`. No rule violation was found to follow from it;
the drawing of one topology differs with the cache's history (as D3).

### D5. Counts of violations with local rules (reported)

`realize/Drc.java:243-271`, `327-348`. A trace cut at a rule area's edge is several pieces, so two traces too
close across such an edge give up to four violations for one pair of wires; the count decides the best repair
round (`Relax.java:2194`) and `Exact.worse`, and goes into the router's count. Keep the worst per pair.
Also line 336: two wires whose net is unknown (`-1`) count as one net and may cross unreported (the copper
test at line 249 asks `net >= 0`); whether a wire can be netless was not settled.

### D6. A "frozen" end hops there and back in every `straighten` (checked)

`realize/Terminals.java:177-207`. `seen` and `frozen` live for one call. An end that wants to sit on the
corner hops from edge E0 to E1 in the first round and back to E0 in the second, and is then frozen; the next
`Router.realize` of the unchanged layer does the same two hops. Each costs two remove/insert pairs (which
stamp the gates and make every wire on them stale), at least three detect-only `relax` rounds where one would
do, and moves the wire to the end of `state.wirePath` (which changes the order of all that is drawn after it,
D3). Mend: remember frozen ends on the state with the stamps of their gates.

### D7. Smaller ones (reported)

- `mergePressedEnds` without local rules tests each end against the other traces as they were before any end
  was straightened (`Relax.java:1866-1870`, `1950-1966`): two ends at facing corners can each pass. The check
  then finds it and the repair pays.
- `mergePressedEnds` with local rules builds a line string of every wire of the layer per pressed end
  (`clearHere`, `2002-2015`); `_free_prepared` (the prepared free space, line 1913) is made again for every
  variant's copy of the map although the geometry is shared.
- With local rules every trace is split and masked again in each check (`Drc.pieces`, `157-177`), three
  times a round.
- `RelaxKernel.reach` (`293-295`, `310-312`): the two `inside` returns are not guarded by `!last`, so a string
  whose last disc reaches over the pad's centre returns without the end point. It needs a gate so full that
  the check objects anyway. (unsure)
- `Kept.pulled` grows by one entry per distinct list of cuts and is never pruned (`Relax.java:1602`).
- `Smooth` tests each arc against the other wires' unsmoothed lines only; if two facing arcs ever fail,
  `Router.smoothTask` (`Router.java:3716-3722`) throws away the smoothing of the whole layer, as it does for
  any violation the unsmoothed layer already had. (unsure)

## 6. The negotiation and the settle (`Ripup`, `Slide`, `Diagnosis`, `Escape`)

`Ripup.negotiate` itself has no cost worth naming besides its searches: nothing per ripped wire scans all
gates or all connections, the best-state snapshot is taken only on a better round, the experiment switches are
read once a round at most. The undo of `untangle`, `unvia`, `rescue`, `tryLegalise` and `replan` is exact by
the order of `lift`/`record`/`undo`/`putBack` (but for the order of the maps, C below), every order ends on an
id, and every loop ends.

### N1. `settle` fills the held connections in its first `legalise` (checked)

`plan/Ripup.java:739-740`, with `565-597` and `781`; caller `Router.java:3279-3337`.

```java
public static void settle(Context ctx, Set<Integer> hold, boolean vias) {
  legalise(ctx);                  // legalise(ctx, Set.of()), which ends with fill(ctx, Set.of())
```

The Javadoc says the connections in `hold` are left exactly as they are; `legalise` always ends with a
`fill`, and this call passes no hold (line 781 does). In the second settle of `Router.afterDrawn` that is the
point of `hold`: try 0 places what the drop took out, the check names traces, those connections are held, the
state is taken back, and try 1's first fill places the same open connections again, from the same state in
the same order. Tries 1 and 2 then differ from try 0 only in what `refine` and the later passes skip, so the
violation most likely comes back, and two more settles with their drawings are spent on it (with R1, which
makes the redo differ again). The Python has the same line; the Java `legalise` got its `hold` on 2026-11-22
for line 781 only; no test calls `settle` with a hold. Mend: `legalise(ctx, hold)`. It changes the routing
only where the second settle's first try fails.

### N2. `replan` refuses every plan with a via while any gate anywhere is over-full (checked)

`plan/Ripup.java:1718-1734`, `1762`. A plan without joints is committed with no test, and that is the known
case in which a via goes, the triangles fall back and a gate is left over-full. From then until the
`legalise` at the settle's end, the predicate `better` is false for every plan with a joint, whatever it does
(`overflowedGates()` of every layer must be empty), and each such try costs a commit and its undo. `untangle`,
`unvia` and `rescue` compare with the gates that were over-full before (`over()`); `replan` does not. How
often a jointless replan leaves a gate over-full was not measured. Mend: compare with `over(ctx)` taken before
the lift.

### N3. The diagnosis says `FITS` for a connection that was refused without a note (checked)

`plan/Diagnosis.java:261-274`, `plan/Context.java:1169-1172`, `plan/Escape.java:462-476`. `Context.commit`
returns false for a prized net's plan that turns back at a via (`NO_TURN_BACK`, on with pairs) before
anything is added to `ctx.refusals`. If every plan is refused that way, `in` is false and `said` is empty, and
`fits` reports `FITS` ("it goes in now"): a pair's wide net whose only via places turn too sharply is reported
as having found room. `Escape.one` likewise says "none of the N places has room for a via". Mend: note a
refusal there, or return `FITS` only when `in`. It matters for reading the pairs' runs (T8).

### N4. The late via price is not applied on a run that goes on from a routing, nor after a short negotiation (reported; with R5)

`plan/Ripup.java:132-135`. `maxRounds == null` stands for "this is the main negotiation", but a resumed main
negotiation passes a number, so the whole resumed pass runs at the dear price although `ctx.rounds >= K`. A
negotiation that ends before round K (all routed, or the stall) never switches either, so the repair rounds
and fills after it use the dear price; the switch's page says "the cheap one after". Mend: an explicit flag
for the main negotiation, and the switch whenever `ctx.rounds >= K` at entry. Tonight's fresh runs are
touched only by the short-negotiation case.

### N5. `Slide` takes a via back without any test while its neighbours stay moved (reported; unsure)

`plan/Slide.java:141-144`. A forward move is tested (triangles keep 30 % of their area, no spoke over
capacity) against the other vias where they stand then; a take-back (`moveVia(pad, was, true)`) is tested
against nothing. Via A moves away from C, C moves towards where A stood, the check names a trace at A, A goes
back: the spoke between them is narrower than in either tested state and can be over capacity. The backstop
is the drawing's check; whether it always catches it needs a run. Mend: after the take-backs test their
spokes and triangles, and restore the round if one fails.

### N6. Repeated searches in the settle's passes (reported; the gain not measured)

- `unvia`, `rescue`, `untangle` (`plan/Ripup.java:849-1107`, `1303-1344`): a sweep is repeated while any try
  was kept, and each candidate costs a lift, a relaxed `Paths.find` and a put-back before the `failed` memo is
  asked. The last sweep, and the tail of each sweep after its last kept try, search again on a state identical
  to when the candidate was last looked at. A counter raised at each kept try, and its value per candidate when
  last examined, skips those: byte-identical for `unvia` and `rescue`. On km11g-big `replan` is 16.1 % and
  `unvia` 10.4 % of the run.
- `replan` (`1738-1767`) searches from the connection's pad again for every via count and every retry,
  although that search depends on neither (`Paths.place` reuses it through `first`; `replan` never passes it).
- `legalise` rebuilds the count from every layer's over-full gates after each single rip; `over(ctx)` scans
  all gates twice per try. A set of over-full gates kept by `TopoState` would make these constant.

### N7. Smaller ones (reported)

- `Ripup.same` (the check behind `RR_CHECK_UNDO`, `1452-1507`) does not compare capacities or history, nor
  the order of `wirePath`: an undo that leaves a spoke's capacity wrong passes.
- `Diagnosis.walls` (`358-406`) lists "gates too narrow with nothing on them" on the rim of a relaxed search
  that never stops at a narrow gate (it prices it): what it names for a `WALLED` connection is not what walls
  it in.
- A `RuntimeException` out of `Sites` in the middle of the diagnosis's trial commit is turned into
  `Cause.UNKNOWN` with the pieces possibly laid; the escapes are then made on that state
  (`Diagnosis.java:172-176`). (unsure whether reachable)
- `Escape.places` tests every via point the search reached with an unprepared `contains` on the array's hull
  (`Escape.java:365-375`); `Escape.giving` takes a full snapshot per try where `lift`/`record`/`undo` would do.
- `Cuts` (off by default) counts the two violating traces on cuts they do not cross, and its Javadoc and code
  disagree on the directions; `Cuts.DUMPED` is one static counter for all variants (debug pictures only).
- An empty gate with a capacity below zero would count as over-full for good (`overflowedGates`, `violations`):
  `legalise` has nothing to rip, `overFull` stays true, N2 refuses every via replan. Whether a capacity can be
  negative (`Router.penalise`'s `min(cap, load - 1)` with a share below 1) was not settled.

## 7. The context and the planning phases (`Context`, `Paths`, `Candidates`, `Select`, `Commit`)

Checked and sound: `Context.copy()` copies or safely shares every field of `Context`, `Layer` and
`Connection` (but for C6); `Legal` is as the architecture document says (synchronized, built from the shared
free space, the same whoever builds it); the locate grid is kept right through every way a triangle changes;
no hash order reaches a result in these files; the workers' results are merged in submission order.

### C1. `undo()` leaves the stored gate paths stale for wires the undone commit's via had moved (checked)

`plan/Context.java:1605-1621` (the trail of `commitPlan`), `1015-1020` (`backTo`), `1026-1040` (`mapsChanged`);
`topo/Sites.java:805-836`.

A commit with a new via runs `mapsChanged()`, which works out `layer.paths` again for every bystander wire
the via moved (those that cut the corner of its triangle, or lay on a flipped edge). When the trail undoes
that commit, `Sites.undo` puts those wires' `state.wirePath` back and **returns** their ids, but `backTo`
drops the return value, and `Sites.undo` ends with `pmap.movedWires.clear()`, so the `mapsChanged()` that
follows in the trail finds nothing to do. `layer.paths` of such a wire still lists the spoke edges of a site
that is gone. `putBack` does it right (it recomputes the paths of the wires `Sites.undo` returns).

- Where: every "kept if better, else undone" of `Ripup` (`untangle`, `unvia`, `rescue`, `replan`,
  `tryLegalise`) and `Diagnosis.fits`, whenever the try committed a via and was undone.
- What reads the stale path: `rebuildBarrier` (it welds every full gate on the path; a parked spoke is a wall
  and skipped, but once the slot is used again by another via the stale id is that via's spoke, and two
  unrelated obstacles are welded; the stale path is also what `Candidates.severed` counts crossings with),
  `Router.penalise` and `stuckGate` (which choose the gate to narrow from `layer.paths`), and the snapshots.
  It lasts until the wire is ripped, moved by a later site, or a `restore`.
- `RR_CHECK_UNDO` does not see it: `Ripup.same` compares the states, not `layer.paths`.
- Mend: `backTo` and `unlay` collect what `Sites.undo` returns, and the trail recomputes `layer.paths` for
  those still in `state.wirePath`. Not byte-identical where a stale path had an effect.

### C2. `Paths.find` runs a search that can give nothing on the last hop (checked)

`plan/Paths.java:748-792`. Every search of `find` is made with `.reach(true).target(goal)`, so `Search.search`
goes ahead on a layer the destination pad is not on (`topo/Search.java:464-469`). On the last hop
(`hop == changes`) the reach is thrown away (`hop < changes ? f.reach() : null`) and on such a layer no route
can end: that search has no goal to stop at and runs until its heap is empty or `f >= bound`, the dearest
kind, for nothing. With two trace layers and a surface pad as the destination that is one flood search in
about ten per `find` of a connection that goes through all hops (the stuck ones, tried every round). Skip the
layer on the last hop when the destination has no edge there, and ask for the reach only when `hop < changes`
(a reach copies the per-triangle tables, megabytes on the mainboard): byte-identical, the skipped entry is
never read.

### C3. `Candidates.layerRoutes` repeats a search that has just failed (checked)

`plan/Candidates.java:88-99`. The first search goes through pads of the net (`through(true)`); when it finds
no route, the plain search is run from scratch. `through` only adds moves, so if the first emptied its heap
without reaching the pad, the second must fail too, after flooding the layer again: the usual case for a
connection that needs a via, in every `bestRoute`. (`f.route()` is also null when the goal was reached and
the path refused; then the plain search must stay.) Let `Found` say whether the goal was reached, and return
at once when it was not: byte-identical.

### C4. An "exact" undo puts back the content, not the order (reported)

`plan/Context.java:1373`, `1619`, `1916-1920`, `2053-2095`. `putBack` re-inserts lifted pieces at the end of
`layer.paths`, `state.wirePath` and `conns`; the trail re-adds the connection at the end of `unrouted`;
`restore` rebuilds `unrouted` in `conns` order. These maps are insertion-ordered and their order reaches
results: `rebuildBarrier` welds in `layer.paths` order (which welds close a loop, so what `Candidates.severed`
sees), `copper()` and `estimatedLength()` sum in `wirePath` order (the negotiation's key, to the last bit),
and `Ripup.refine`, `replan` and `untangle` sort stably without an id as the last key (`Ripup.java:860`). The map
has the same: a flip rewound puts a spoke back at the end of its site's `spokes` (`topo/Sites.java:684-691`;
the order `legalise` fills its list in), and a site put back by rewinding a delete goes to the end of
`pmap.sites` and the pad tables, which `Paths.taken` and `Sites.viaPads` walk. So a
try that is refused and undone is not a no-op for what follows. The run is still reproducible; but this, D3
and D6 are why a change that only skips work can change a routing. Mend, if exactness is wanted: the sums and
the welds by wire id, an id as the last sort key. It changes results once.

### C5. `restore()` changes via nets without telling the caches (reported by two reviewers independently; how often is unsettled)

`plan/Context.java:2036-2041`. `Sites.setNet` raises `pmap.changes`; the loop in `restore` that gives each
site its net back does not, and `PlanarMap.vertexNets()` and `Search`'s pads by net are keyed on
`pmap.changes` alone. After a rip whose via could not be deleted on a layer (it stays, asleep) and a restore
that rewinds nothing there, the caches still say the via belongs to no net: searches of its net cannot go
through it and the own-gap test reads old nets, until the next site change on that layer. Mend:
`pmap.changes++` there.

### C6. Smaller ones (reported)

- `Commit.commitAll` (`plan/Commit.java:82-90`) marks regrets dirty from the plan first tried (`r`), not the
  one `Paths.place` committed after a refusal.
- `commitAll` copies and sorts all pending connections for every one it commits (n sorts of n; seconds on the
  mainboard); taking the minimum is the same order.
- `Context.copy()` leaves out `exp`, `repairViolators` and `repairOldOpen`; harmless today because no copy is
  taken while they are set.
- Marks held across `rebuildBarrier()` or `restore()` would go silently wrong (the journal is cleared and
  `Sites.undo` then rewinds the map without undoing the notes); no caller does it today. A throw there would
  keep it so.
- `spanningPairs` and the spanning tree box both triangles of the distance matrix (`Context.java:413-430`,
  `535-552`): a routed net of 2000 pads is four million boxed entries; `Router.planeJoins` runs it over all
  terminals of every poured plane net, with two or three n x n matrices of doubles.
- `Paths.taken` (`Paths.java:404-426`) collects and sorts all via sites and via pads again for every `find`.
- `Context.moveViaTo` (`961-990`) calls `rules.widestAny()` (a loop over the class clearances and the local
  rules) for every other via, and builds boxed lists of every site and pad per call; `Slide` calls it up to
  four times a via a round.
- `checkTouched("... " + id)` builds its message on every commit, rip, lift and put-back with the checks off.

## 8. Before the routing, and geometry (`Fanout`, `Dogbone`, `Breakout`, `Room`, `Planes`, `geom`)

Nothing of high severity. Checked and sound: `Geo`'s operations, `Inflate`, the triangulation's tolerances
and order, `Capacity`, `Edt` (exact), `Dogbone.assign` (ends, deterministic), the bookkeeping of `boned`,
`boneOf` and `stubEnd` (nothing is changed before the last test passes, so there is nothing to take back).

### G1. Two Tinfour constraints a ring: the limit is 4095 rings a layer, not 8190 (checked)

`geom/Triangulate.java:177-219`. For a plain ring the last step's end vertex is already in the chain, so the
chain is flushed as one constraint and the closing segment becomes a second. Tinfour's limit of 8190
constraints is real (`constraints.size() > 8190` throws "more obstacle boundaries than the triangulation can
take", with twice the real count in the message; the comment at 136-140 says one a ring). The reviewer's
estimate from the mainboard's statistics (135 726 triangles, 263 562 edges over four layers) is about 2000
rings a layer on average, so about half the limit, the densest layer higher: a board twice as dense fails
before routing. Mend: one closed chain a ring if Tinfour takes it (to be tried under `TriangulationTest`; the
maps must come out the same), or rings merged into chains another way; in any case the message and comment.

### G2. Under local rules `Room` ignores the caller's `need` (reported)

`plan/Room.java:261`, `293`, `307-311`; `plan/Dogbone.java:404`, `478-484`. `Dogbone` gives every ball the
board's smallest via and passes the right keep-off for it; with local rules `Room.fromHere` takes
`rules.viaClearance(net)` instead, the value of the class's larger via. Where a class has a larger via and
the hole clearance less the default via's ring exceeds the clearance, a dog-bone via is accepted nearer a
foreign ball than its hole clearance allows; `Drc` checks traces only, so KiCad would be first to say so. On
the mainboard's numbers the clearance dominates and nothing changes.

### G3. `Planes.count` is made again for a routing it has just counted (reported)

`Router.java:2785-2831`. `joinPlanes` counts at the top of each of its rounds; `fillLast` and `joinRescue`
return the same `Realized` when they keep nothing, and the next round counts the identical routing (3 to 7 s
a call on the large boards, by the journal). In `mb-n5-c0` variant 6 counted five times, four of them
repeats. Keep the counts with the `Realized` they were made of.

### G4. Tests that do the dear work first, or without an index (reported; small, once a run)

- `Fanout` (`plan/Fanout.java:304-339`): `room.viaApart` (with local rules two `maskOf` and a `Drc.need` per
  layer) for every via placed so far before the distance is looked at; a pad with no place does it for all its
  places, and the diagnosis does it again (it calls `tries` a second time).
- Unprepared `contains` of the outline or a fill per place tried: `Fanout.java:269`, `309`, `314`, `383`,
  `410`; `Dogbone.java:384`, `390`, `417`; `Breakout.java:105`; `Stitch.java:232`; `Exits.edgeAnchors`.
- `Room` (`plan/Room.java:183-226`) marks a layer's index stale at every addition and builds it again at the
  next question (about a thousand times on the mainboard); `refuser` measures each candidate twice.
- `Exits.exitWindows` (`geom/Exits.java:466-485`): an index query and two distance computations for each of 17
  samples per pad edge; one candidate query per edge would do.
- `Stitch.foreign` scans all vias for every place tried, with `Pad.centre()` (a centroid) twice each.

### G5. Cases not handled (reported)

- `Pours.through` (`plan/Pours.java:156-158`) takes every pad of a one-layer board for a through pad
  (`layers.size() >= board.layers.size()`), so a flood round other nets' pads is kept as a plane and its net
  not routed; `Room.java:112` guards the same test with `nlayers > 1`.
- An island of a net that also has a plane counts as that plane for `Fanout.covered`: nothing gives the
  island a via down. With `planes.join` (the default) the count finds it and routes a trace; without, it
  stays open.
- A true checkerboard array passes `Dogbone.lattice` as a lattice turned 45 degrees, and `Field.ring` then
  measures rings from the bounding box: only balls near the part's four corners are outer rings, the balls
  along its edges get dog-bones and no way out.
- `Geo.ofPolygons` drops the grid's precision model when the free space is in several pieces, so two later
  buffers of the same free space round differently (sub-micrometre).
- The plain JTS overlays in these files have no fallback (a `TopologyException` ends the run); known and left
  (`notes/10-days-2026-11-22-to-12-03.md`).

## 9. Differential pairs (`PairNets`, `PairTune`, `PairCheck`; `-Dwe.pairs`, off)

### X1. Why pairs cost the time they do: mostly a fixed cost outside the race (the figures checked in the run files)

From `glasgow-p0/glasgow.json` (pairs) and `glasgow-q0/glasgow.json` (none), both `--heat 8`:

| | no pairs | pairs |
|---|---|---|
| `time_total` | 10 874 s | 12 434 s |
| the slowest variant | 10 832 s | 11 382 s |
| total less the slowest variant | **42 s** | **1052 s** |
| sum of the eight variants | 64 745 s | 64 315 s |

The variants cost the same; pairs add about 17 minutes on one thread before or after the race. By reading,
the prime suspect is `PairNets.join` (`fanIn` 1047-1155, `lead` 1198-1266, `between` 1296-1319, `portIn`
869-1000; reported, not timed):

- one `fanIn` tries 16 directions x 17 distances with no early exit, each place up to 35 ways a lead, each way
  two buffers, a `covers`, a `difference` and in `between` a JTS `distance` to every pad within 8 mm with no
  envelope test: where nothing fits (an end inside a ball field) millions of distance computations a call;
- a pair whose end fails is searched in pass 0, deferred, and searched again in pass 1 with the same
  arguments before a port is tried; `portIn` adds 528 places a call, each with a union and two `portFree`.

Byte-identical mends: an envelope test (or an index of the near pads) in `between` and `portFree`; the buffer
of the own pad hoisted out of the loop over ways; a `null` of pass 0 remembered for pass 1. **To settle it
first, time `PairNets.join(board)` alone on Glasgow in a scratch tool: it needs no routing**, and it is the
test under 30 minutes the pairs work is waiting for. The rest of the corner's 40 minutes is the race itself
(35 connections open instead of 3, each searched again every round; X2 to X4).

### X2. The wide net's via enlarges the distance between vias for every net (checked)

`plan/PairNets.java:582`, `board/Rules.java:319-325`, `plan/Paths.java:473`, `topo/Kernel.java:695-702`.

`join` gives the wide net a via of `2 * viaHalf + viaD` (about 1.0 mm on Glasgow, whose own via is 0.45).
`Paths.viaPoints` keeps a new via of **any** net `(its diameter + rules.largestVia()) / 2 + ...` from every
via there is, because the list of vias taken has centres without radii: once one pair is joined,
`largestVia()` is the wide via, and an ordinary via must stand about 0.85 mm centre to centre from every
via, dog-bone via and plane via instead of 0.57 mm. That is a likely part of "38 open at U8 with pairs, 2
without" and of pairs costing the board's other nets, and the journal does not name it. Mend: a radius with
each taken point (search the band with the largest, test each with its own). Byte-identical where all vias
have one size; it changes boards with pairs or with a class's own via, for the better.

### X3. `Router.ends` gives the wide nets end areas that cannot narrow them (checked)

`Router.java:1650-1731` (no test of `rules.fixedWidth`; `reach` at 1827 has one). A wide net is wider than
its port and "pinched" at a connector's pins, so it gets an area; `Locals.width` returns early for a
fixed-width net, so the area changes no width, but it makes `Locals.active()` true (a board without local
rules then runs the whole pipeline in local-rules mode: the split and mask of every trace in every check,
D7) and takes one of the 62 area bits, the wide nets first. The pair runs log "necked: 10 nets end no wider
than the pads they end on", the controls none. Mend: skip fixed-width nets in `ends`.

### X4. A plan refused for turning back at a via costs up to eight plans, every round (reported)

`plan/Context.java:1170-1172`, `plan/Paths.java:598-622`, `viaTries = 8`. `place` strikes the plan's vias and
finds again, up to eight times, each a full set of hop searches; nothing is remembered, so a pair whose cheap
plans all turn back repeats the same eight plans in every round, fill and rescue (11 of 16 pairs were "routed
as a pair, open" in the corner run). Count the refusals per round first (and see N3: they are not noted).

### X5. Correctness of the pairs' copper (reported unless said)

- **A meander bump is not tested against the other stretches of its own wire** (`plan/PairTune.java:270-274`):
  the wire being lengthened is skipped whole. The shorter trace is usually the one inside the turns, and
  "outward" then points into the turn: a bump can run into its own previous stretch. No clearance error (one
  net), but the added length is shorted out and the skew is not what was computed.
- **Vias set apart are not tested against via keepouts** (`PairNets.java:1558-1569`): the wide via's centre
  was legal for its own radius; at spread 2 each via reaches further, and `clear` looks at traces, pads, vias,
  obstacles and the edge, not at `Board.viaKeepouts`, nor at hole-to-hole.
- **`viaHalf` is NaN for a wide gap** (`PairNets.java:574-578`, checked by the arithmetic): the root's argument
  is `4 R^2 - 2 half^2`, negative when `half > sqrt(2) R`; `Math.max(half, NaN)` is NaN and `netVia` gets NaN
  sizes. Take `turn = 0` then.
- **The report measures the lengths without the pair's own pads** (`PairNets.java:1827-1831`): it uses the
  joined board, where the P and N pads of an end are gone, so `CadLength` does not straighten what a trace
  does inside its pad; the reported skew is not what the tuning used or KiCad measures.
- An unguarded `subList` where a narrow lead is cut off a side (`PairNets.java:1720-1729`; `drawn` at 2141
  clamps): if reachable, `split` throws after the whole routing. (unsure)
- `chain` (`2424-2464`) does not check that the route arrives at the other end; `stats.completion` is not
  brought up to date after `split` changes the counts; an end's cluster can be empty for one net when P and N
  stand far apart (`301-309`).
- `Pair.named` takes only a trailing `_P`/`_N` or `+`/`-`; KiCad, as far as the reviewer remembers its
  `MatchDpSuffix`, also takes `USB_DP`/`USB_DN` and `TX_P1`/`TX_N1` (to be checked against KiCad's source).
  Supply rails named `V+`/`V-` are a pair by name.
- Performance, small: `PairTune.fits` buffers the board's outline for every 0.05 mm step (`PairTune.java:352`);
  `PairCheck` buffers every segment of other copper before it knows there are no local rules
  (`PairCheck.java:63`) and takes in every wire in the pair's bounding box on all layers.

## 10. Reading and writing (`Dsn`, `Kicad`, `Dru`, `Ses`, `Check`, `Locals`)

The search never calls `Rules` or `Locals`, so nothing here is hot. Checked and sound: back-side placement,
the SES's rounding and its splitting at width changes, `Rules.between` symmetric, `Locals.pair` (the last
rule first, both ways round, unknown takes the larger), the copies of rules, pads and board.

### I1. blinkSP1 is routed inside its bounding rectangle, not its outline (checked, and shown on a result)

`io/Dsn.java:565-596` ("the largest outline wins"). `boards/blinkSP1.dsn` has two boundaries:
`(boundary (rect pcb -818.402 -712.89 968.402 712.89))`, the bounding area, and `(boundary (polygon signal 0
...))`, a hexagon, the board. The rectangle is the larger and is taken. **In `build/perturb/Z5-def/blinkSP1__base.ses`
143 of 4835 trace points and 1 of 40 vias lie outside the hexagon**, and the edge clearance was measured
against the rectangle, so "OK". blinkSP1 is one of the nine bench boards and the one the via price is being
judged on (T26: "loses on blinkSP1"); its results so far are of a board 45 x 36 mm, not of the hexagon.
Mend: prefer a boundary that is not on `pcb`, and use the `pcb` one only when it is alone. KiCad's DSNs have
one boundary and are not touched; blinkSP1's results change and need a new baseline.

### I2. A `string_quote` other than `"` is not honoured (checked)

`io/Dsn.java:84-86`, `127-147`; `io/Ses.java:435-437`. `boards/blinkSP1.dsn` declares `(string_quote ')`.
Names keep their quote characters: the SES writes `(net "'IR-A1'"` (seen in the same result file) and
`(padstack "'DipViaStyle_0'"`, which the tool that made the DSN cannot match. A quoted name with a space
splits into atoms: `(net 'CLK A' ...)` and `(net 'CLK B' ...)` would both be `'CLK` and be merged into one
net silently (blinkSP1 has this only in `host_cad`). Mend: read the declared quote character.

### I3. What the independent check does not measure (reported)

`io/Check.java`.

- **Vias** (257-295, 403-419) are measured against via keepouts, other vias and their holes only: not against
  pads or fixed copper of other nets, plain keepouts, the board edge, or pad holes. A via 0.05 mm from a
  foreign pad passes `ok()`. (`Drc` checks traces only, too: G2, X5.) With I1 this is why a via outside the
  board was not seen.
- **The edge** (208, 318, 447) is the distance to the edge's lines: a trace wholly inside a cutout or wholly
  outside the board has a positive distance and passes. Ask `outline.covers(line)` too.
- **The width** (429-467): the least over the wire's segments is held against the wire's one width, so a
  wire from an area that allows 0.127 into one that asks 0.5 passes at 0.127; the writer starts a new wire
  only where the width it writes changes, so the two share the blind spot.

KiCad's check remains the measure that counts; these are what `measured ... -> OK` cannot be relied on for.

### I4. Custom rules: class tests and areas (reported; KiCad's side from memory, to be checked)

- **A net of several classes** (`io/Kicad.java:2182-2186`, `2255`, `2106`, `2116`): KiCad 9 and later write
  its class as one comma-joined name (`(class Power,Default +12V GND` in five of the bench DSNs), and
  `Dru.matches("Power", "Power,Default")` is false: `A.hasNetclass('Power')` fails where KiCad holds it, and
  `!A.hasNetclass(..)` holds where it should not, which can loosen a clearance. `Kicad.pairClass` already
  splits on commas. No sample has both such a class and a `.kicad_dru`; the mainboard's rules use
  `hasNetclass`.
- **An area or courtyard not found is false, so true under `!`** (`2188-2232`): names are compared exactly
  (KiCad matches with wildcards); with no match the rule is still used, and `!A.intersectsArea('X*')` is true
  everywhere, so the rule's clearance holds board-wide. A note is written; the rule should be dropped.
- **More than 64 areas** is an `IllegalStateException` that `locals()` does not catch (`Locals.java:216`,
  `Kicad.java:1852-1857`): the read fails instead of dropping the rule. (With R7's `neck`.)
- `Dru.matches` lower-cases both strings on every evaluation, twice per `Locals.pair`
  (`Dru.java:314-316`); `Locals.placeWithin` buffers a point to a 64-gon per call near an area
  (`Locals.java:324-351`), from `Relax` per gate end.

### I5. KiCad files other than version 10, and odd pads (reported; several unsure)

- **Pads whose copper is offset from their position get no KiCad data** (`Kicad.java:1493-1507`): pads are
  matched by the centroid of the DSN shape against the pad's `at`, within 2 mm; the mainboard's 144 edge
  fingers (`(drill (offset 0 5.842))`) are 5.8 mm apart and skipped: no local clearance, mask opening or hole
  clearance for them. No consequence there today (that footprint has none).
- **`F&B.Cu` and `*.Cu`** (`525-527`, `884`, `2195`): a zone on `"*.Cu"` becomes one zone with that literal
  layer and is never matched; a plated hole whose pad is `F&B.Cu` gets no hole obstacle on inner layers. All
  samples are KiCad 10, which lists layers one by one.
- **A zone whose net name reads as a number** (`+5`, `-12`, `+3.3`; `481-486`) has no net, so its fill
  settings, priority and rounding are lost.
- The hole of a pad with a shape offset is moved with the copper (`954-958`; in KiCad `at` is the hole).
  Drawn arcs and stroke ends are polygons inside the true copper (16 chords on the arc: a half circle of
  radius 5 mm falls 24 um short), and `Check` uses the same shapes.
- Rule areas inside footprints: image-level `via_keepout` and `wire_keepout` are not read, and an area that
  forbids neither tracks nor vias would become a hard obstacle (unsure what KiCad 10 writes for these).
  Open areas are matched to keepouts by bounding box only (`1330-1355`): a real track keepout over the same
  rectangle as a via-only area is dropped.
- **Failures that look like absence** (`398-421`, `cli/Cli.java:642-693`): an unreadable or unparsable
  `.kicad_pcb`, `.kicad_pro` or `.kicad_dru` is skipped without a word (the only sign is a missing "from ..."
  line), and the board is routed on the DSN's rules and defaults and reported OK; a mistyped `--kicad-pro
  FILE` is ignored. Conversely any `NullPointerException` or `IndexOutOfBoundsException` from the KiCad
  reader comes out of `readDsn` as "not a readable Specctra DSN file" (`Dsn.java:428-443`).

## 11. The map and the search (`topo`)

Checked and sound: the search's workspace (reset in `finally`, no stamps to wrap), the estimate (admissible
but for the own-pad case its comment names), `TopoState.insert`/`remove` against `tally`, the copies of the
state and the map, the journal (it covers every row that create, flip, delete and move change), the slot a
replay takes, the `_own` cache's key; no hash order and no shared mutable state in these files. In
`Kernel.astar` itself nothing was found that can be made faster while the order of expansion stays (P2).

### T1. The history price survives when a via slot's edge numbers are used again (checked)

`topo/Sites.java:840-854` (`clearFree`), `293-314` (`slot`); `TopoState.hist`.

`hist[e]` is written in two places only (`plan/Ripup.java:210`, `Router.java:3806`, both `+=`) and copied by
snapshot, restore and `adopt`. `clearFree` clears a freed slot's order, load, capacity, count and corners,
not its history; nor do `Sites.create`, `park` or `resize`. A deleted site's nine edge numbers go to the free
list and the next site made **anywhere on the board** takes them: a spoke that was over-full for ten rounds
at one via (or picked by `penalise`, which takes the gate nearest a violation, often a spoke) gives its
price to a spoke of a later via somewhere else, and every search that crosses it pays for congestion that
was never there. Mend: `hist[e] = 0` for a slot's edges when it is freed or taken. It changes the routing:
to be judged over perturbed runs.

### T2. Waking, sleeping or moving a via gives back a capacity the drawing had lowered (checked as a mechanism)

`topo/Sites.java:2023-2025` (`setNet`), `1419-1421` (`move`), `2033-2035` (`setCapacity`), against
`Router.java:3805` (`penalise`).

`penalise` sets `state.cap[g] = min(cap, load - 1)` on the gate nearest a violation, to stay "for the rest of
the pass". `setCapacity` writes `capacityOf(pmap, e)`, the geometric value, and runs for every spoke of a
site on every `setNet` and `move`. If the narrowed gate is a spoke, every lift and put-back of a connection
with that via (the undone tries of `untangle`, `unvia`, `rescue`, `replan`, `tryLegalise`: `rip` sleeps the
site, `putBack` wakes it) widens it again, though `putBack` says everything is as it was. `Ripup.same` does
not compare `cap` (nor `hist`), so `RR_CHECK_UNDO` cannot show it. Whether it is meant could not be settled;
with R5 (the list of narrowed gates is not carried by `adopt`) it means the feedback of the drawing on the
topology is weaker than the code says, exactly at vias, where most violations are. Mend: keep the narrowing
apart from the geometric capacity (an amount per gate that `setCapacity` applies). It changes the routing.

### T3. The check of a wire's path throws where it should report, and `commit` takes that for a refusal (checked)

`topo/TopoState.java:408`, `util/IntList.java:93-100`, `plan/Context.java:1567`.

```java
if (s.edge() >= 0 && s.edge() < gateOrder.size() && gateOrder.get(s.edge()).index(w) < 0) {
  return "wire " + w + " step " + k + ": edge " + s.edge() + " does not hold it";
```

`IntList.index` never returns a negative number: it throws `IllegalArgumentException`. The message is dead
code. `checkTouched` (on in every mainboard run, `-Dwe.check.local=true`) is called three times inside
`commit`'s `try`, which ends in `catch (Refused | IllegalArgumentException ex)`: **a wire whose step names a
gate that does not hold it, the corruption the check exists to stop on, is handled as "plan refused"** and
the run goes on. Use `indexOf(w) < 0`. The same `catch` also swallows the other internal errors thrown as
`IllegalArgumentException` (`Sites.indexOf`, `apex` "edge is not in triangle"); a `Refused` of its own type
only, or a `catch` only round `Sites.create` and `lay`, keeps refusals and bugs apart. Neither changes a
routing that is sound.

### T4. The site log is never shortened (reported; the size not measured)

`topo/PlanarMap.java:258`, `topo/Sites.java:101-121`, `656`, `1072`, `1378`, `1725`; `Router.java:2177`.

Every kept create, flip, move and delete since the map was built stays in `siteLog` for the whole run (only a
rewind takes entries off), as records of lists of records: by the reviewer's count about 0.8 kB a flip, 2.5 kB
a delete, 36 kB for one via's life on four layers. The journal's memory study (`notes/10-...md`, "Memory")
found these classes "as much as a variant at work" when four kept results held copies; that mend removed the
copies, not the growth. This is a candidate for why a mainboard variant grows over the hours. Mend without
effect on the routing: an entry as one flat `int[]`, and the prefix dropped where nothing can rewind past it
(after `adopt` at a heat's end; `Router.Saved`, resume and `Kept.logs` replay from 0 and must be looked at).
A heap histogram of a mainboard run in its third hour would say how much it is.

### T5. Smaller ones (reported)

- `Search.Reach.back` reads the transition table without `catchUp()` (`topo/Search.java:143-169`): after a
  refused commit `Paths.place` uses the first hop's reach again "since nothing has changed", but the table is
  brought up to date only by a search, and the corridor search during the refused commit wrote it for the map
  with the new site in. The effect is a step with a wrong triangle, which `commit` refuses: a spurious "a
  piece does not fit the map", not corruption. `pmap.catchUp()` at the top of `back`.
- `Sites.move` does not count the load again when the move changes a spoke's mix (`Sites.java:1418-1433`;
  with local rules only): until the next insert or remove there, an old-mix load is held against a new-mix
  capacity.
- `TopoState.insert` checks "a path must never cross the same gate twice" after it has written `epoch`, `net`,
  `weight` and `byNet` (`TopoState.java:340-354`). No caller can pass such a path today; if one did, `commit`
  would take the throw for a refusal (T3) and the next search of that net would meet a wire without a path.
- **A gate takes at most 15 wires** (`Kernel.SLOTS = 16`; `Kernel.java:429`, `471`, `506`; `Sites.java:1125`,
  `1849`), whatever its width: the sixteenth is refused without a word. A long gate across an open part of a
  board (a bus of 16 or more between two far obstacles) is where it would bite. Nothing in `docs/` names the
  limit, and the diagnosis cannot say it. (checked that it is so; not seen to bite)
- `Barrier`: a new site's obstacle id is the largest plus one, so the id of a via deleted in this round can
  go to a new via while the barrier still holds the old one's welds (until `rebuildBarrier`): the sever
  price within a round only.
- `Context.restore(snap, logs)` assumes this map's log is a prefix of `logs` and does not check it.
- `Ripup.alone` says "worked out once per run; the board does not change" but searches the maps as they are at
  its first call, with the vias of that moment.
- Performance, small and byte-identical: `Sites.clearFree` clears every free slot at every delete, undo and
  restore (only those just freed need it); `Sites.delete` runs `state.inconsistency(w)`, a walk of each
  wire's whole path, for every wire on the spokes at every delete, outside any check switch; `TopoState.tally`
  boxes into a `List<Double>` at every insert or remove at a via.

## 12. The bench tools and the front ends (`bench`, `cli`, `app`, `tools/`)

Checked and sound: no unseeded randomness, no time that reaches a routing decision, Swing components changed
on the event thread only.

### B1. `Perturb --compare` decides by a count whose total differs between the two runs (checked)

`bench/Perturb.java:596-607`. "More, the same, fewer" is decided by `routed`, but `stats.connections` is not
the same in the two runs: with `planes.join` (a default) the joins of plane groups are in it
(`Router.java:876-888`), and they differ with the routing. A run that routes one more of five more
connections counts as better. Compare the open ones (`connections - routed`), and print both totals. With
`state.md`'s own warning ("compare signals and KiCad's count") this is the tool every judgement of a routing
change goes through.

### B2. `--compare` drops what is missing or failed on one side without a word (checked)

`bench/Perturb.java:570-587`. A board or a perturbation that is absent or failed in one directory is left out
of the table; there is no column of violations, and the exit status is 0 with failed runs. A variant that
crashes on its hard cases compares well. Print what was dropped and why, and make it an error.

### B3. Perturb kills a run after an hour by default, and `./gradlew perturb -Dwe.x=` does not reach the runs (checked)

- `bench/Perturb.java:112` (`long timeout = 3600;`), `382-386`: a child run is destroyed after 3600 s and
  counted as failed, with the previous `.json` and `.ses` of that name left in the directory. This is the
  cap the user ruled out on 2026-12-06 ("never cap it with `timeout`"); km11g-big perturbed at `--heat 8`
  under load is the run that can reach it. Default it to none, and delete the old result before a run.
- `build.gradle:115-121`: the `perturb` task does not pass `-Dwe.*` of the Gradle command to its JVM, and
  `Perturb` forwards only its own JVM's (`Perturb.java:345-350`): an A/B started through Gradle compares the
  default with itself. (The scripts in `build/eval-2026-11-17` call `java` directly and are not touched.)
- `Perturb` never exits if a `runOne` throws (a pool of non-daemon threads, `188`, `222-227`). (reported)

### B4. The command line (reported unless said)

- **Exit status 0 for a result with violations** (`cli/Cli.java:1373-1374`): a script cannot tell a clean
  board from one with clearance errors.
- `--dogbone-depth=N` is refused: the option is missing from the list of those that take `=value`
  (`Cli.java:495`, `511-525`). (checked)
- A malformed `.kicad_pro` ends in a stack trace; a mistyped `--kicad-pro FILE` is ignored (I5).
- The SES is written in place: a run that fails leaves the previous one, with nothing to say it is old.
- `DumpRoute` (`bench/DumpRoute.java:87-91`) understands only `-o FILE`; `--output FILE` and `-oFILE` are
  overridden by its own temporary directory, of which one is left per run.
- Open connections of the wide and lead nets of pairs print as numbers (`Cli.java:1246-1258` names them from
  the design's net names, which lack them).
- `String.format` without a `Locale` in texts that reach files or logs (`Diagnosis.java:517`,
  `Triangulate.java:300`, `PairNets.java:1509`, `1962`, `Planes.java:312`): a decimal comma under a Dutch or
  German locale. Not in the SES (`Num.fixed`), so not a routing matter; awkward for scripts that read logs.
- `tools/export_dsn.py` exits 0 when the export failed; `tools/docs-check.sh` drops warnings.

### B5. The application (reported)

- **After a change of rules in Settings, "Improve" fails every time** (`app/MainWindow.java:611`, `633`,
  `1116-1117`; `Router.java:449-453`): the saved routing is of the old rules and going on from it is refused,
  with no way but to route anew.
- **Long work on the event thread**: reading a board, the check after a run, writing the SES
  (`MainWindow.java:486-489`, `523`, `555-559`, `1025-1029`, `1134-1139`): the window freezes for seconds to
  a minute on a large board.
- `rr` without arguments on a machine without a display hangs instead of printing the usage
  (`app/App.java:52-66`).
- The application routes with cost parameters from the board as read, the command line from the board as
  routed (R4): the same board gives two results.
- Net names go unescaped into the selection panel's HTML; the board is painted without culling.
- Unreadable settings give the defaults without a word (`Settings.java:359-373`).

## 13. Determinism and threads, across the code

The rules of section 5 of the architecture document hold nearly everywhere: no unseeded randomness, no time
in a decision (every `nanoTime` and `currentTimeMillis` feeds reports only), hash tables used for lookup or
sorted before use, results merged in submission order, the few mutable statics (`Ripup.checkUndo`,
`Paths.checkLocate`, `PairNets.SWAP`) set before the race. The exceptions found:

- **`Set.copyOf` has an iteration order that changes from one JVM start to the next** (the JDK salts its
  immutable sets), and `Pad.layers`, `Obstacle.layers` and the areas' layers are such sets
  (`board/Pad.java:82`, `board/Obstacle.java:39`, `board/Locals.java:77`). Where one is iterated and not just
  asked, the run is not reproducible: `Router.java:1119` (`neck`: `p.layers.iterator().next()` picks the layer
  whose rules judge a fine-pitch part's clearance, for a pad on two or more named layers but not all, such
  as F.Cu and B.Cu of a four-layer board). The other places that iterate are safe: `plan/Dogbone.java:242`
  and `plan/PairNets.java:886` take the first of a set they have already found to hold one layer, and
  `Router.java:2554` only counts. Surface-mount parts have one layer, which is why the bench has not shown
  it. Mend: an unmodifiable `TreeSet`, byte-identical on the bench. (checked)
- **R3**: the number of variants from the worker count.
- **D3, D4, D6, C4**: results that depend on the history of a cache or of a refused try. Reproducible, but
  they make speed work change routings.
- `Cuts.DUMPED` (debug pictures only).

