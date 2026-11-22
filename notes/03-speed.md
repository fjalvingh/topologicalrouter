# Speed

Moved word for word from `CLAUDE.md` on 2026-11-22 (the whole file as it was is commit baa0a7c).
Where the text says "above", "below", "under State" or "under Next", it may mean another file of `notes/` (see `notes/README.md`).

## Speed (scan of 2026-11-21, asked by the user; `build/eval-2026-11-17/perf/`)

Measured, not read off the code: Java Flight Recorder (`-XX:StartFlightRecording=filename=X.jfr,settings=profile,dumponexit=true`;
`jfr view hot-methods X.jfr`; scratch scripts in the session's scratchpad attribute the samples to phases) on the 119-net subset
(whole run, 5 min, `perf/sub.jfr`) and on the first 16 minutes of a full mainboard run (`perf/main/main.jfr`: the first
heat's four variants, all in the negotiation). The sampler takes about one sample per 10 ms of wall time, so counts are
shares of time, not CPU seconds.

- **Where the time goes.** *Mainboard, first 16 min:* `Ripup.negotiate` 86.5 % (the batch's first search of each connection,
  `Candidates.bestTask`, 43.7 %; placing them, `Paths.place`, 36.5 %, of which 24.5 % is planning again after a commit that
  did not fit and 11.9 % the commits), `Commit.commitAll` 9.5 %, building the maps 2.5 %. By method: the heap push of the
  search 39.9 %, `Kernel.cells` 17.4 %, `Kernel.viaPoints` 9.1 %, `Kernel.astar` 6.7 %, `Kernel.locate` 4.5 %, the pop 4.3 %.
  A search pushes in the order of 10^5 entries: it floods much of the board (137 000 triangles on four layers).
  *Subset, whole run:* negotiate 24.5 %, `unvia` 23.3 %, `untangle` 11.7 %, `replan` 11.6 %, the maps 6.4 %, the drawing
  5.0 %, `commitAll` 4.1 %, `fill` 3.9 %. Garbage collection 2 s of 5 min.
- **1. The heats (done, 7747e36, `--heat`):** each variant is one thread; two heats of four take 2 x 1.75 h on a machine with
  48 cores. `--heat 8 -Xmx16g` halves the wall time.
- **2. The grid for locating a point was sorted afresh after every change of a map (in the working tree, not committed).**
  `Paths.locate` kept the triangles sorted into cells and `Kernel.cells` sorted all of them again whenever `pmap.moved`
  was set, that is after every via made, moved or taken out: 17 % of the time on both profiles (22 % with the lookups).
  Now the cells are chains of nodes kept up to date triangle by triangle (`Paths.LocateGrid`): the triangles of the edges
  changed since (`PlanarMap.movedEdges`, filled by `Sites.refresh`; over 4096 of them, or on a copy of a map, every edge's
  `edgeChanged` is looked at), those an edge had and those it has now. `locate` gives the lowest-numbered triangle that
  holds the point, as the sorted cells did. `-Dwe.check.locate=true` (`Paths.checkLocate`) compares the cells with a fresh
  sorting after every update: all 223 tests pass with it on, and km11g-small and blinkSP1 route with it on.
  The first version (every edge looked at on each update) was byte-identical on the nine bench boards (`rep/bench-loc`)
  but no faster on the subset. **The second (`rep/we-loc2.jar`): the nine bench boards byte-identical (`rep/bench-loc2`);
  the subset identical and 4:36 -> 4:03 with nothing else running (`rep/tA`, `rep/tB`); km11g-big 522 -> 395 s and
  RAM Selector Tree 372 -> 322 s in the bench script (three boards at a time, both times).**
- **3. The search's heap in one array (TRIED AND TAKEN OUT: no gain on the full board, see the timing below; `rep/we-heap.jar`, `rep/we-par.jar` have it, `rep/we-par2.jar` has 2 and 4 without it).** f, cost and
  node lay in three arrays, so every step up or down the heap touched three places in memory; now three words to an entry
  in one `long[]` (`Kernel.Workspace.heap`), the same binary heap and the same comparisons, so the same order. 223 tests
  pass. Gain not measured yet.
- **4. The searches of a batch on idle cores (the user, 2026-11-21: "We should definitely invest in using more cores;
  having cores idle while work is pending is a waste. It does need to stay reasonable, of course, code wise." In the
  working tree, not committed; `rep/we-par.jar` has 2, 3 and 4).** A batch's first searches (`Candidates.routeBatch`, and
  Phase 1's `generateAll`) only read the context but for four things they fill in on the way; they ran on one thread
  inside a raced variant (`Parallel.run` is serial inside a worker) and, at the top, on a copy of the whole context per
  worker and batch. Now: `Context.ready()` brings up to date what is filled in lazily (the transitions of changed edges,
  `PlanarMap.catchUp`; the locating grid, `Paths.ready`; the legal via places); `PlanarMap.attached` is a concurrent map
  and the search's cache of what it reads about its net (`Search.own`) is kept per thread; `Parallel.share(fn, shared,
  items, threads)` runs read-only work on up to that many threads with the caller as one of them (so it can be called
  inside a worker and never waits for a thread; helpers come from one pool of daemon threads); a raced variant gets
  `workers / heat size` threads (`Context.share`, set in `Router.routePortfolio`; `Context.batchThreads()`).
  With `--workers 4 --portfolio 8` (Perturb's and the bench's call) the share is 1 and nothing changes; the mainboard
  wants `--workers 48 --portfolio 8 --heat 8` (6 threads a variant). 223 tests pass (they hold the result to be the same
  for 1 and 4 workers). Being checked: the nine boards with `--workers 16` against the committed results (`rep/bench-par16`).
- **Full-board timing of fixed work (2026-11-21, `perf/full/`: `Phases`, six negotiation rounds, the plain variant; the logs
  agree but for the times, so the same work):** the commit, one thread 399 s; the grid 366 s (-8 %); the grid and the heap in
  one array 371 s (**the heap change gains nothing: taken out again**); all of it with 6 threads 338 s, with 12 threads
  339 s. By phase: candidates 7 s -> 3 s with the threads; the six rip-up rounds 180 s with one thread and 177 s with six.
  **The threads gain nothing in the negotiation because a batch is one connection: `CostParams.batch` is 1.** The profile's
  "first search of each connection, 43.7 %" is time, not parallel work: each search sees the commit before it.
  So item 4 is right and byte-identical (the nine boards with `--workers 16`, `rep/bench-par16`; three with 4 workers)
  but worth only Phase 1's candidates today. It pays only with batches of more than one, and "the outcome depends on
  the batch size": that is a change of the routing, to be judged over perturbed runs (`-- --cost batch=N`).
  A search cannot be run ahead and kept either: it floods much of the board, so the commit before it nearly always
  touches what it read. First look at batches: `rep/batch/` (km11g-big with batch 1, 4 and 8).
  The bench boards with 16 workers: no faster than with 4 (km11g-big 397 s against 395 s).
- **Committed 2026-11-21: the grid (07133f0; `Kernel.cells` and `Kernel.locate`, which it replaces, are gone).** The thread
  sharing (item 4) is out of the tree: `rep/share.patch` (Parallel, Context, Candidates, Router, Search) and
  `rep/grid-and-share.patch` (the whole diff before the split: it also has `PlanarMap.attached` as a concurrent map and
  `Paths.ready`, which `share.patch` needs). The user agreed that the threads gain nothing as things are.
- **The order of routing (the user asked 2026-11-21).** Not random. Phase 2 commits in regret order (`Commit.commitAll`).
  A negotiation round rips what is on over-full gates and what blocks the open ones, then routes again: the connections
  that were open before the round first, then the ripped ones; within each, most failures first, then the shortest
  airwire, then the id (`Ripup.negotiate`). `fill` and `rescue` take the shortest first.
- **The user's idea (2026-11-21): traces are local, so route groups that do not overlap in parallel.** It needs the search
  to be local first: today a search floods the layer (for a route through vias `Search.Reach` works out the cost from
  the pad to everywhere, to price every via point), so every search reads what the one before changed. With a search
  held to a window round its connection (and the whole board only when the window has no way), two connections whose
  windows do not meet cannot affect each other: their searches can run at once (read-only, `Parallel.share` of the
  patch) and their commits follow in order, with exactly the result of routing them one after the other. A wave is
  then the connections, in order, whose windows are clear of every earlier one still waiting.
  *Measured on the routed mainboard (`mainboard-drawing`, its 3292 wires, shortest first):* the median trace is 2.2 mm,
  three quarters are under 8.8 mm, a tenth over 31 mm; a window of the trace's box grown by half its size (3 mm at least)
  is 0.1 % of the board for the median wire; waves hold 7.4 wires on average (largest 82), 2.8 if a wave must be an
  unbroken stretch of the order. The window itself is the larger gain (a search of a 2 mm connection no longer floods
  137 000 triangles) and it is a change of the routing: to be judged over perturbed runs before the waves are built.
- **Larger batches do not pay (2026-11-21, `rep/batch/`, km11g-big, `rep/we-par2.jar`):** batch 1 with 4 workers 372 s,
  398 of 399 (identical to the committed result); batch 4 with 16 workers 429 s, 397 of 399, a quarter more CPU time
  (the routes an earlier commit of the batch spoiled are searched for again). Batch 8 was stopped.
- **5. The window (in the working tree, not committed; `rep/we-win.jar`; off by default, `--cost window=1`).**
  `CostParams.window` (how far beyond the box of its two pads a connection is searched for, as a part of the box's larger
  side; 0 = the whole board, the default) and `windowMin` (the least, in pitches: 30). `Paths.window(ctx, conn)` makes
  the box; `Kernel.Query.window` / `Search.Options.window`: the search passes only gates whose middle lies in it (beside
  the corridor test, three places in `Kernel.astar`). `Paths.find` and `Candidates.bestRoute` search in the window
  first and on the whole board if that gives nothing (`Connection.window` holds the box, or `Connection.WHOLE`, while
  the connection is searched for; every search option is built from it: `Paths.search`, `Candidates.plain`).
  223 tests pass (the window off); blinkSP1 with it off is byte-identical. First trial, one run each:
  blinkSP1 58 of 59 in 9.5 s (15.9 s without), km11g-small 238 of 238 in 40 s (60 s), both clean.
  **Six rounds on the full mainboard, the three at once (`perf/full/W*`; `Phases` takes `-Dwindow=`): off 383 s, window 1
  278 s (-28 %), window 0.5 253 s (-34 %).** The six rip-up rounds: 184 s, 104 s, 82 s; the first commit 52 s, 32 s, 31 s;
  the settle after them 80 s in all three. Ring 2 open at that cut: 19, 24, 21 (one run, not a verdict).
  **Perturbed set, first version (`rep/pW`, `rep/we-win.jar`, `-- --cost window=1`, against `rep/pG`; `rep/compareGW.txt`;
  no violation in any run): km11g-big more in 5, the same in 3, fewer in 1 (3570 -> 3578), 14 vias fewer and 7.9 % less
  copper where as many are routed, 674 -> 486 s; km11g-small as many, 4.3 % less copper, 72 -> 58 s; ulx3s 1 / 6 / 2;
  ALU and RAM Selector Tree as many but more vias (3 -> 6, 81 -> 97); blinkSP1 fewer in 5 of 9 (58 -> 57);
  omnibone-bareboard fewer in 9 of 9 (33 -> 31).** The bareboard's two: GND from a finger on the front to the finger on
  the back; the via in the window does not fit (the board's edge, a trace of +5V) and the plans made again after the
  refusal stayed in the window. **Mended (`rep/we-win2.jar`): a plan that `commit` refuses is planned again on the whole
  board (`Paths.place`).** Then, one run each: bareboard 33 of 33 (2.8 s), blinkSP1 58 of 59.
  **Second perturbed set (`rep/pW2`, `rep/compareGW2.txt`, against `rep/pG`; no violation in any run): km11g-big more in
  6, the same in 1, fewer in 2 (3570 -> 3580; 5.5 % less copper; 674 -> 455 s); ulx3s more in 2, the same in 7
  (1906 -> 1908); omnibone-bareboard, km11g-small (2.9 % less copper, 72 -> 60 s), RAM Selector Tree (vias 81 -> 78, but
  429 -> 487 s), Micromouse and Word of RAM as many in every run; ALU as many but vias 3 -> 7 (3.2 % less copper);
  blinkSP1 fewer in 3 of 9 (58 -> 57: in those runs no variant of the portfolio ends complete; per variant its open
  are about as before).** So: a gain on the two largest boards, a small loss on one small board and more vias on ALU.
  Not a clean pass; the parameter stays off by default.
  **Third version (`rep/we-win3.jar`, in the working tree): a window's plan with a new via between two pads that share a
  layer (`Paths.spared`) is set against a plan on the whole board and the cheaper is taken** (a via costs as much as
  170 mm of trace, so the whole-board search would have preferred a way round). 227 tests; with the window off blinkSP1
  is byte-identical; one run each: ALU 409 of 409 with 5 vias, blinkSP1 58 of 59.
  **Third perturbed set (`rep/pW3`, `rep/compareGW3.txt`): the via rule loses. km11g-big more in 3, the same in 2, fewer
  in 4 (3571, against 3580 with the second version and 3570 with no window) and 732 s (455 s; 674 s); RAM Selector Tree
  661 s (487 s; 429 s); blinkSP1 still fewer in 3; ALU's vias 5 (7; 3). TAKEN OUT AGAIN.** (The two Freerouting runs
  were on the machine during this set, so its times are not clean; the routed counts are.)
  **The tree holds the second version: `rep/window.patch`, `rep/we-win4.jar` (HEAD 0946b42 with it; km11g-small with
  `--cost window=1` byte-identical to `rep/pW2`'s).**
  **Mainboard run with it (agreed with the user; started 2026-11-21, the time in `mainboard-window/start.txt`):
  `--workers 24 --portfolio 8 --heat 8 --cost window=1`, `-Xmx16g`, `mainboard-window/`.** It also has the last fill
  (a5a672e), the grid (07133f0) and the pair report (0946b42), none of which has had a mainboard run. For the result:
  `tools/kicad_check.sh build/eval-2026-11-17/mainboard-window build/eval-2026-11-17/mainboard-window/mainboard.ses`,
  and set beside `mainboard-drawing` (9dd2507: 1178 of 1231, KiCad 71 open, 3:29 with heats of four). A run of HEAD
  without the window (`--heat 8`) is still owed, to tell the window's effect from the others'.
  **Result (one run, `mainboard-window/`; the two Freerouting runs were on the machine): 1169 of 1231 routed (1178), KiCad
  80 of 2358 open (71): signals 61 (52), plane nets 19 as before (the same pads); DRC 8 `skew_out_of_range`, 23
  `via_dangling` (15), nothing else from the routing; length ratio 1.226 (1.269); wall 1:20 (3:29), CPU 51 800 s
  (74 600 s, -31 %); 18.0 GB resident under `-Xmx16g`, no full collection, 1392 `Evacuation Failure`.**
  *Per variant of the portfolio, the fair comparison (the same eight, in order):* open 69, 51, 84, 72, 66, 83, 69, 68
  (sum 562, median 69) -> 79, 60, 66, 71, 71, 75, 69, 80 (sum 571, median 71): more open in 4, fewer in 3, the same in 1.
  Copper per variant 31 704 -> 31 317 mm on average (-1.2 %), vias 940 -> 973 (+3.6 %), seconds 5325 -> 4293 (-19 %, with
  eight at once instead of four). **So per variant the window is a wash in what is routed and a fifth to a third faster;
  the kept result is nine worse because the best variant (1 in both) ended at 60 instead of 51, which one run cannot
  tell from chance (a variant moves by up to 18 between the two runs).**
  *Causes of the 60 open:* `CHANNEL` 33 (was 19: 18 through a gap narrowed by `penalise`, was 11; 7 taken, was 2; 8 too
  narrow when empty, was 6), `RULE` 10 (12), `VIA` 7 (12), `CROSSING` 6 (2), `FITS` 2 (4), `WALLED` 2.
  *U1's signal balls of rings 1 to 3 with no way out: 17 (was 8)*: AA21, AA8, AB3, B15, B22, C2, D21, D22, E21, G21, N2,
  N22, P21, T21, U2, U21, U22; trace out 77 (85), via inside 23 (24). At U1 16 connections open (10).
  *Pairs (first mainboard report):* 7 of 9 routed in full, none within its skew limit (0.24 to 21.7 mm apart);
  /mpu/ETH_TRD2_N and /mpu/ETH_TRD3_P open (taken off for a rule at J1601).
  **The control run (2026-11-21, `mainboard-heat8/`: the same jar with the window off, which is HEAD's behaviour,
  `--workers 24 --portfolio 8 --heat 8`, `-Xmx16g`): 1178 of 1231, KiCad 71 of 2358 open (signals 52, planes 19),
  the SES byte-identical to 9dd2507's (`mainboard-drawing`); 1:42 wall (3:29 with heats of four), CPU 63 200 s,
  18.1 GB resident.** So `--heat 8` halves the wall time with the same result, the grid changes nothing, and the last
  fill does not change the kept result here (it closed one connection in four of the other variants:
  open per variant 68, 51, 83, 72, 65, 82, 69, 68, sum 558; 562 before). Causes: `RULE` 13, `CHANNEL` 19, `VIA` 12,
  `FITS` 3, `CROSSING` 2, `WALLED` 2.
  **The window's verdict on the mainboard, against this control (both with eight variants at once): open per variant
  558 -> 571 in sum (more in 5, fewer in 2, the same in 1), the kept result 1178 -> 1169 (KiCad 71 -> 80), U1 balls with
  no way out 8 -> 17, `CHANNEL` 19 -> 33; a variant's time 5198 -> 4293 s (-17 %), wall 1:42 -> 1:20, CPU -18 %; copper
  per variant -1.5 %, vias +3.5 %. A fifth faster and somewhat worse in what is routed: not worth keeping on as it is.**
  **TAKEN OUT OF THE TREE (the user, 2026-11-21: "Take the window out."). It is `rep/window.patch` (against 0946b42;
  `git apply` it), beside `rep/share.patch`, for when the routing of groups that do not meet is taken up.**
  Thought through and not built: letting a window's route stand only if it costs no more than a way out of the window
  and back is long. A via costs 170 (mm of trace), so every route with a via it could have done without would go to the
  whole board; to be taken up only if the second set still loses somewhere.
  Not done: the window does not grow when a connection keeps being ripped (a way round outside it is found only when
  there is none inside); the waves (searches of connections whose windows do not meet, in parallel: `rep/share.patch`).
- **Looked at and left:** *the searches done again in `Paths.place`* (a quarter of the mainboard's time) are what the
  router does when a plan made on the batch's snapshot no longer fits; taking them out changes the routing.
  *`Commit.commitAll`* (9.5 % of the mainboard's first minutes) still copies its shared state per worker (`Shared::copy`)
  and runs on one thread inside a variant; *`Router.realize`* runs its layers one after the other inside a variant.
  *`Math.hypot`* (5 to 7 % on the subset) is JTS's `Coordinate.distance` in the map building, not ours.
  A full-board timing of fixed work: `Phases U1 - board.dsn --workers 4` with `-Drounds=6 -Dstop=true` (6.5 min, 4 GB).

