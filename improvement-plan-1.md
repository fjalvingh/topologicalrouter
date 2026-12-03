# Improvement plan 1: route quality and vias

An assessment of where the Java port loses route quality and takes vias it
does not need, and what to do about it. It rests on the design document of the
Python (`../WeaveEngine/docs/design.md`, sections 11 to 13), the Java pipeline
(`Router.routeOnce`, `plan.Ripup`, `topo.CostParams`) and the Java-against-Python
bench (`bench/results-java.md`, removed on 2026-12-03; in git history). Written 2026-11-08, against commit 23c374a.

**Status (2026-11-08):** 2.1 and 2.3 are done and on main; 2.2 and 2.6 were
measured and not built; next is 2.4. Three real boards joined the bench, and
a fourth, too large for it, sits in `boards-large/` (section 5). Two fixes
came out of them: `Slide` no longer hands back a routing with violations,
and the design-rule check lets a trace into half the routing margin, which
completes km11g-big for the first time (section 5).

**Status (2026-11-22):** since 2026-11-10 the work has been on boards with a
BGA and plane layers, measured on omnibone-mainboard: from 402 of its 2358
connections open by KiCad's count to 33. Section 5 is the record of it,
section 6 says where it stood on 2026-11-21 and section 7 what was done to
it since; section 8 (2026-11-24) is the work on results that converge. 2.4 to 2.6 and section
3.2 are as they were.

**Status (2026-12-03):** section 9 says in short what was done from
2026-11-25 on (the drawing and the repair, the common boards first,
exactness against the rule, planes cut by traces) and where each board
stands; the evidence is in `notes/08-drawing.md` and
`notes/09-stock-taking.md`, the state and the switches in `CLAUDE.md`.

The Java is a faithful port, so it inherits the Python's quality ceiling. Every
change below is to be measured as the design document measures: over perturbed
runs (small changes of the margin, the search weighting and the price growth),
median and range, copper compared only where completion is equal, and never a
single run. The Java is deterministic, which makes A/B runs exact.

## 1. Where quality is lost today

The design document's own measurements name four causes, in order of weight.

1. **Vias are a constant price inside a process that is not choosing** (12.6,
   12.7). A via costs 1.7 times the cap on an over-full gate
   (`CostParams.viaCost = 1.7 * presCap()`), a value found on one board. The via
   count is governed by where rip-up happens to stop, not by the price: small
   perturbations swing blinkSP1 between 32 and 48 vias at the same completion.
2. **The layer question is never posed globally** (12.6). Choosing one way per
   connection with the whole board in view removed 233 of 238 crossings on
   blinkSP1 before any wire was laid. Carrying the choice out failed: a way
   through vias cannot be replayed once vias have changed the map, and making
   the chosen vias first choked the board (300 over-full gates). The code was
   removed.
3. **The search's cheapest path is often no route** (8.4, 12.7a). A third of
   the ways found on RAM Selector Tree cross a gate twice (along one side of a
   wire, round its end and back) and cannot be inserted. The connection then
   floods via points and takes two vias where a moved neighbour would do. The
   exact fix (a walk back along the path) made every board 1.3 to 3 times
   slower with mixed results and was not kept.
4. **Open connections have no standing in negotiation** (12.8). A routed wire
   loads gates; an open one loads nothing, so nothing makes way for it.
   Reserving room for them gave 4 more connections on RAM Selector Tree for a
   quarter more time and was not kept.

Two things are specific to the Java and cheap.

- **The racing key ignores vias.** `Router.Key` ranks a routing by
  (open, violations, copper). A variant with 19 vias beats one with 8 if its
  copper is a millimetre less. The bench shows it: ALU 19 vias in Java against
  7 in Python, Word of RAM 2 against 0, at equal completion. The Java's
  triangulation (Tinfour) breaks ties between diagonals differently from
  Triangle, so its variants are different draws; the key then picks the wrong
  one among them.

  *Corrected (2026-11-08):* on a board that is routed completely the key was
  never consulted. The race took the first variant, in index order, that
  connected everything, and stopped the others (`Parallel.firstAccepted`);
  the key decided only when no variant completed. ALU's 19 vias were variant
  0's on Tinfour's maps, not a wrong choice. The numbers above are also
  stale: the working tree after 23c374a routes ALU with 9 vias and RAM
  Selector Tree with 149.
- **The Java has time to spend.** Wall time is about half the Python's on the
  large boards, with threads instead of forked processes:

  | Board | Python wall | Java wall |
  |---|---|---|
  | blinkSP1 | 29.7 s | 9.1 s |
  | ulx3s | 37.0 s | 17.4 s |
  | RAM Selector Tree | 471 s | 238 s |

  That headroom buys deterministic breadth. The eight raced variants
  (`Router.VARIANTS`) differ only in search weighting and price growth; the
  seed changes nothing (22). Variants that differ in via price along the
  measured plateau (130 to 170 mm), in `K`, or in the spanning tree would
  explore different routings instead of repeating one.

## 2. Fewer vias

Ranked by expected gain against effort.

### 2.1 Vias in the racing key (done, 2026-11-08)

Proposed: rank a routing by open, violations, then copper plus vias times
`Ripup.viaWorth` (about 2.4 mm), and let the key choose among complete
variants, not only among incomplete ones.

Measured first, before building: `bench.Perturb --race-all` (every variant of
every run raced to its end, 6 boards x 9 perturbations) and every selection
rule replayed on its records. The replay of the old rule matched the real
runs in all 54. Copper plus vias at 2.4 mm chooses on copper: the variants
differ by hundreds of millimetres of copper and a handful of vias, so ALU got
3 % less copper and one via more. Vias drop only at about 30 times that worth
or more; vias ranked before copper was as good as any weight.

Built: `Router.Key` is (open, violations, vias, copper); each heat of four
variants is raced to its end, the race stops after the first heat in which one
connected everything, and the best of all raced is kept. Racing all eight
gained almost nothing for nearly twice the time. A cut-off by time would save
most of the cost but make the routing depend on the machine, so there is none.

Measured against the old rule (`Perturb --compare`, 9 perturbations each,
median and range; completion equal in all 54 runs, every SES checks as
before; the same SES with 1 thread as with 4):

| Board | Vias before | Vias after | Copper change | Wall before | Wall after |
|---|---|---|---|---|---|
| ALU | 10 (9 to 13) | 7 (5 to 9) | -0.3 % (-7.3 to +2.5) | 27.8 s | 26.5 s |
| Micromouse2026PCB | 2 (0 to 2) | 0 (0 to 1) | -1.9 % (-3.9 to +8.8) | 5.0 s | 4.8 s |
| RAM Selector Tree | 115 (85 to 149) | 99 (85 to 133) | 0.0 % (-6.1 to +0.2) | 290 s | 345 s |
| Word of RAM | 0 (0 to 2) | 0 | -0.3 % (-0.9 to +1.7) | 4.7 s | 4.6 s |
| blinkSP1 | 43 (35 to 49) | 39 (35 to 49) | 0.0 % (0.0 to +8.8) | 12.5 s | 11.9 s |
| ulx3s (with 33 to planes) | 71 (66 to 74) | 68 (65 to 74) | 0.0 % (0.0 to +8.8) | 55.7 s | 55.4 s |

(Wall times with ten runs sharing the machine.) The cost is RAM Selector
Tree's time, a fifth more: the heat's slowest variant is waited for.

### 2.2 A layer-aware spanning tree (measured, not kept)

`Context.decompose` and `spanningPairs` pair a net's pads by distance alone.
On blinkSP1, 30 connections cannot be routed on the top layer as decomposed,
and each then needs two vias (12.4, "part of the via count is structural").
The file's own routing joins more pins through through-hole pads, which are
free layer changes.

Weight a pair whose pads share no layer with a penalty of about one via's
worth (`Rules`: via diameter plus clearance; or `viaWorth` once the map is
built). A net with surface pads on top and a through-hole pad then joins
through that pad rather than across the board. `Context.sharesLayer` exists
already for touching pads.

Expected: fewer forced vias on surface-mount boards, no change on through-hole
boards (ALU, Word of RAM, RAM Selector Tree), where every pair shares both
layers. Measure the Steiner-tree length as well: the design (11, `any-target`)
found the drawn copper is 12 to 46 % above the spanning tree, so a slightly
longer tree costs little.

*Measured, not kept (2026-11-08).* Where the vias are, over 9 perturbed runs
(each connection through vias, by the layers of its two pads):

| Board | Pairs sharing no layer | Their vias | Top-to-top pairs through vias | Their vias |
|---|---|---|---|---|
| blinkSP1 | 3 of 58 | 3 | 23 (18 to 28) | 44 of 50 |
| ulx3s | 28 of 213 | 27 of 44 | 7 (5 to 10) | 12 |
| ALU, Word of RAM, RAM Selector Tree, Micromouse | 0 (all through-hole) | 0 | 0 | 0 |

So on blinkSP1 the decomposition is not where the vias come from: they are
top-to-top connections that run under the board through two vias, and only 4
of those nets have a through-hole pad at all. That is 2.3's target, not 2.2's.
On ulx3s a penalty on pairs that share no layer can take 7 of the 28 out of
the tree for 8.6 mm more (20 remain at any penalty: nets with pads on top and
underneath and none through). Built as a cost parameter
(`layer_pair_penalty`, in via worths, applied in `Context.spanningPairs`) and
measured against 2.1 over the same perturbations: at 1 worth, ulx3s 69 vias
(65 to 76) against 68 (65 to 74), completion 3 more / 5 same / 1 fewer; at 5
worths, ulx3s 69 and blinkSP1 42 against 39, completion slightly worse. The
7 vias the tree could save are lost in how differently each run ends.
Removed again; the patch is not in the repository.

### 2.3 Untangle for vias (done, 2026-11-08)

`Ripup.replan` lifts one connection and plans it with fewer vias while every
neighbour stays fixed, so a via whose via-free route is blocked by one wire is
never removed. `Ripup.untangle` has the machinery to move neighbours: the
relaxed search names the wires in the way (at most `MOST_MOVED`), they are
lifted with the connection (`Context.lift`), the connection goes in by its
short way under hard capacity, the moved wires are put back where they fit
(`fill`), and the try is undone exactly (`Context.undo`) if the copper of the
nets involved does not fall by a pitch.

Run the same loop with the goal "one via fewer": for each connection through
vias, plan the via-free (or one-via-fewer) route relaxed, lift its blockers,
place, fill, keep if copper plus vias at worth falls. Order: most vias first.
Three sweeps, in settle, after `untangle` and before `replan`. The check
`WEAVEENGINE_CHECK_UNDO` (`Ripup.checkUndo`) verifies the exact undo.

This is what Freerouting's optimizer does by shoving, done topologically.

*Built* as `Ripup.unvia`, in settle after `untangle` and before `replan`
(`CostParams.unviaSweeps`, 3; 0 switches it off and gives 2.1's routing byte
for byte). For each connection with vias of its own, most first, the relaxed
search with fewer new vias names what is in the way; the try is kept if
nothing more is open, no gate is over-full that was not, the board has fewer
vias, and the copper of the nets involved grew by less than
`CostParams.unviaTrade` via worths per via gone. The undo is exact
(`WEAVEENGINE_CHECK_UNDO` on blinkSP1, ALU and ulx3s, and `PlanTest`).

*What a via may cost.* At 1 worth, the measure the rest of settle uses,
almost nothing is kept: the wires moved out of the way come back 10 to 20 mm
longer per via (blinkSP1: 22 to 45 mm for two). Measured against 2.1 over the
same 9 perturbations (median, and per run the change, where completion is
equal):

| Board | 2.1 | trade 1 | trade 10 (default) | trade 30 |
|---|---|---|---|---|
| ALU | 7 vias | 6, -1 per run | 4, -3 (-7 to -1), copper +0.0 % | 3, -5 (-7 to -4), -0.2 % |
| RAM Selector Tree | 99 | 101, -8 (-27 to +10) | 77, -31 (-48 to +6), +0.3 % | 68, -39 (-63 to -27), +2.1 % |
| blinkSP1 | 39 | 38, -1 | 38, -6 (-8 to -1), -0.2 % | 37, -6, +0.3 %; one run routes one fewer |
| ulx3s | 68 | 68, 0 | 66, -3 (-4 to 0), +0.5 % | 67, -3, +3.9 % |
| Micromouse, Word of RAM | 0 | 0 | 0 | 0 |

At trade 10 no run routes fewer connections (blinkSP1 and ulx3s one more each)
and every SES checks as before; time is up by 3 to 10 % on the large boards,
a third on blinkSP1 (12 to 16 s). Trade 30 takes more vias off the
through-hole boards for 2 % copper and a fifth more time on RAM Selector
Tree, costs ulx3s copper for nothing, and lost a connection once: 10 is the
default.

### 2.4 Junction replan (a few days)

About a fifth of vias have their traces meeting at under 90 degrees, mostly
where several connections of a net meet on one via (13.3a). Re-planning one
connection cannot move or remove a via others end on, so `replan` and the
shelved `reseat` passes could not touch them. Lift every connection that has a
piece on the via together (`Connection.sites`), delete the via, and plan them
as a group: first the longest, then the others starting from the copper the
first laid (11, "its net's copper"). Keep if copper plus vias at worth falls.
The same pass is the only way to straighten the shared sharp vias the board
review flagged.

### 2.5 The layer choice as a bias, not a plan (a week or more)

Rerun the 12.6 selection: Phase 1 offers, besides its single-layer ways, one
way underneath per other layer, and the selection chooses one per connection
with a price per via and per crossing. Then hand the result to the commit and
rip-up phases not as a plan to replay but as a per-connection layer
preference: a discount on the chosen layer's gate costs and a surcharge on the
others, passed into `Paths.find` and `Kernel.astar` as a per-layer factor on
length. The live search still decides, so a via that does not fit is not
forced and the map is never planned against. The two earlier failures
(replaying ways through vias; making vias first) are avoided by construction.

This is where the large via reductions are (238 crossings to 5 on blinkSP1,
53 vias against 63 then, with a price that acts because it is paid where the
choice is made). Build it only after 2.1 to 2.3 have set a new baseline, and
sweep the discount: too strong, and it is the failed plan again.

### 2.6 Reservation for open connections (re-measured, not needed)

The trial of 12.8 (full gates on each open connection's cheapest route made
one wire tighter for five rounds, then given back) gave 386 of 400 against
382 on RAM Selector Tree for a quarter more time, and was not kept. With the
Java's time budget and vias in the key, it is worth re-measuring as it stands.

*Re-measured: nothing left for it (2026-11-08).* With 2.1 and 2.3 in, over 9
perturbed runs, no connection that can be reached is open on ALU,
Micromouse, RAM Selector Tree or Word of RAM; blinkSP1 has one open in one
run, ulx3s 1 to 2 of 213 (the rest of its 462 are pads inside keepouts). The
trial's gain came from RAM Selector Tree with an edge clearance of 1.5 mm,
where 18 stayed open: routed so now, it is 400 of 400 in all 9 runs (110 vias,
83 to 140, every check clean, 490 to 970 s). Single variants still leave 1 to
10 open there, but every heat has one that completes and the race keeps it.
Reserving room could only make more variants complete, giving the race more
to choose from; not built.

### 2.7 Not recommended

- **Raising `viaCost` further.** Swept properly (12.6): outside the plateau
  the result is worse in both directions.
- **Vias only after single-layer routing has settled.** Measured (12.7): 46
  against 48 connections, 44 vias. Connections with no legal single-layer
  route sit on over-full gates for good.
- **The exact search** (ways that cross each gate once, branch
  `simple-search`). The right thing in principle, but on RAM Selector Tree one
  run in two doubled the vias. Return to it only as part of one search over
  all layers (12.7a, "the lever is the search"), which is a change of the
  router, not a speed-up.

## 3. Interleaving routing mechanisms

### 3.1 Inside one pass: no

The topological state has no coordinates until realisation, and a
push-and-shove step reorders wires on gates. So a shove cannot run between two
topological steps, and Freerouting's maze search cannot be given the
topological state. The seam is at pass boundaries, with the board handed over
as copper. Inside WeaveEngine the interleaving already exists and is where to
add more: `settle` alternates refinement, filling, undoing detours and
re-planning vias; 2.3 and 2.4 add two more passes to that loop, and 2.5
couples the global selection to the local search through costs.

### 3.2 With Freerouting: three seams, in order of value

1. **WeaveEngine as Freerouting's router stage, Freerouting's optimizer after
   it.** Freerouting's pipeline (`autoroute.pipeline.RoutingPipeline`) has two
   named algorithm types, `ROUTER` and `OPTIMIZER`. WeaveEngine's result goes
   into the `RoutingBoard` as traces and vias (through the SES it writes
   already, or as items directly), and `BatchOptimizer` rips up one connection
   at a time and reroutes it with a high via cost, moving neighbours where
   `replan` cannot. Its pre-flight guards already skip boards with no vias to
   remove. The cost is mixed geometry: the connections the optimizer touches
   come back as Freerouting's 45-degree traces beside WeaveEngine's arcs.
   Teardrops must be added last, after the optimizer, since Freerouting does
   not know them (a teardrop written as a fan of traces is dangling copper to
   it).
2. **Freerouting for what WeaveEngine leaves open.** WeaveEngine writes its
   traces as fixed wiring; Freerouting routes the remaining airwires with
   shove, around copper it may not move. Gains on the bench boards are small
   (the leftovers are mostly pads no router can reach, 4.1), but it would
   close boards such as RAM Selector Tree with the user's settings, where 2 to
   6 of 400 stay open.
3. **Freerouting's fanout before WeaveEngine.** For fine-pitch and BGA parts
   (`BatchFanout`): a stub and via per pin, locked, then exported. WeaveEngine
   treats a via of a net as a free layer change (11), so the topological
   search gains exactly the escape it is bad at making itself (RP2040 on
   Corne: 950 s instead of 85, 4.1). This works today with no code, provided
   the fixed wiring is written as plain `path`s: fixed `polyline_path`s are
   not read (4, open).

### 3.3 What the integration needs from the port first

- A `RoutingBoard` to `Board` reader and a `RoutingResult` to items writer, so
  that no SES round trip is needed inside one process.
- `Router.Args.stop` and `Parallel.StopFlag` already fit Freerouting's rule
  that a timeout may stop work but not change it.
- Progress and events (`plan.Events`, `plan.Progress`) mapped to Freerouting's
  `StageListener` and board-updated events.

## 4. Order of work

1. Vias in the racing key (2.1). Done.
2. The layer-aware spanning tree (2.2). Measured, not kept: blinkSP1's vias
   are blocked top-to-top connections (2.3), ulx3s's mostly structural.
3. Untangle for vias (2.3). Done: `Ripup.unvia`, trade 10.
4. Re-measure the reservation (2.6) and run a baseline over all six boards,
   perturbed, with the new key. Done: the baseline is `build/perturb/E-unvia10`;
   nothing is left open for a reservation to win, even at edge clearance 1.5 mm.
   Real boards added to the bench since (section 5); the baseline over all
   nine is `build/perturb/G-base`; with the `Slide` fix and the check's
   margin slack (section 5) it is `build/perturb/I-slack`.
5. Junction replan (2.4).
6. The layer choice as a bias (2.5).
7. Freerouting seams (3.2), optimizer first.

Each of 1 to 3 is a day or two, measured with `bench.Perturb` (A/B over
perturbed runs, `./gradlew perturb`), and attacks one of the two structural via sources the
design document names: the decomposition, and a via that one fixed neighbour
keeps in place.

## 5. Real boards on the bench

Boards from the owner's own projects were added on 2026-11-08, exported
from KiCad 10 unrouted by `tools/export_dsn.py` (tracks removed from a copy,
the `.kicad_pro` beside it). One run each, as the race gives it, at commit b036735
(`--workers 4 --portfolio 8`):

| Board | Layers | Routed | Vias | Copper | Wall | Heap |
|---|---|---|---|---|---|---|
| km11g-small | 2 | 238 / 238 | 162 | 5.26 m | 61 s | 2.8 GB |
| km11g-big | 2 | 398 / 399 | 321 | 11.86 m | 553 s | 5.1 GB |
| omnibone-bareboard | 2 | 33 / 33 | 12 | 1.02 m | 4 s | 1.1 GB |
| kmdisp (not added: nothing to learn) | 2 | 27 / 27 | 0 | 0.59 m | 2 s | 0.6 GB |
| omnibone-mainboard (`boards-large/`, first export) | 4 | 923 / 1236 | 961 (454 fanout) | 18.1 m | 3393 s | 14 GB |
| omnibone-mainboard (second export, rule areas freed; commit 40884ca) | 4 | 1030 / 1235 | 1142 (570 fanout) | 21.9 m | 6640 s | 17.7 GB |
| omnibone-mainboard (per-class clearance and custom rules, no dog-bones) | 4 | 1086 / 1235 | 1302 (680 fanout) | – | 14 649 s | 22.1 GB |
| omnibone-mainboard (dog-bones at depth 3) | 4 | 1145 / 1231 | 1454 (227 dog-bones) | – | 8512 s | 22.2 GB |
| omnibone-mainboard (dog-bones at depth 2) | 4 | 1187 / 1231 | 1507 (266 dog-bones, 552 fanout) | – | 5349 s | 22.1 GB |

(The last three rows give no copper: the logs of those runs do not print it.)

The perturbed baseline over all nine boards (`build/perturb/G-base`, 9
perturbations each, commit b036735; the six old boards give exactly what
`E-unvia10` gave, run for run):

| Board | Routed | Vias | Copper (m) | Wall (s) |
|---|---|---|---|---|
| km11g-small | 238 / 238 in all 9 | 159 (150 to 173) | 5.12 (4.79 to 5.40) | 69 (63 to 78) |
| km11g-big | 393 (389 to 398) / 399 | 323 (317 to 356) | 11.76 (11.45 to 12.31) | 676 (600 to 751) |
| omnibone-bareboard | 33 / 33 in all 9 | 12 | 1.01 | 4 |

In that baseline km11g-big was the first board no run completed: every run
raced all eight variants, and the best left 1 to 10 connections open
(median 6). The opens are not structural. Followed through one run, every
variant's topology after settle leaves 1 to 15 open; its first geometry has
34 to 68 violations, design-rule repair clears them by tearing connections
up (8 to 20 open after it), and the settle-again tries that bring the opens
down again are refused for the few violations they leave. Of variant 0's 37
first violations, 22 were near misses inside the routing margin (0.409 mm
from a trace's centre line where 0.410 was needed with the margin, beside
the DIP pins of U5, U2, U12), every one clear of the board's rule; about a
dozen were real (0.05 of 0.335, one crossing).

**The check lets a trace into half the margin** (`Drc.MARGIN_SLACK`, 0.5:
with the default margin of 0.01 mm a gap is a violation only if it is more
than 5 µm short of rule plus margin, instead of 1 µm). The margin is there
so that nothing is written on a rule; the realised geometry falls short of
its aim by a few micrometres (the relaxation's tolerance), and repair should
not tear connections up for that. Measured over the nine boards
(`build/perturb/I-slack` against `H-slide`, the same code without it):

| Board | Routed before | Routed after | After more / same / fewer | Vias before | Vias after | Wall before | Wall after |
|---|---|---|---|---|---|---|---|
| km11g-big | 393 (389 to 398) | 395 (391 to 399) | 6 / 2 / 1 | 323 (317 to 356) | 328 (303 to 346) | 635 s | 533 s |

Two of the nine runs route all 399 (in 233 s and 298 s: the race stops at
the first heat that connects everything). The other eight boards route as
many in every perturbation; blinkSP1, ulx3s, ALU, Word of RAM, Micromouse
and omnibone-bareboard give the same vias and copper (one blinkSP1 run
4.5 % less copper), km11g-small and RAM Selector Tree differ run by run
with a median change of 0 vias and 0.0 % copper. All 81 written files check
clean against the board's own rules; the smallest gap seen is 0.2061 mm
trace to trace on a rule of 0.2, still above rule plus half the margin.
km11g-big is still the board to judge completion on; its vias and
km11g-small's are the next targets for 2.4.

The baseline also showed something older, in every set since `A-current`:
one blinkSP1 run in nine (`base`) wrote a routing with violations (smallest
gaps -0.075 mm trace to pad, -0.087 trace to trace). It was not the race's
ranking: variant 6 left settle clean and came back from `Slide.slide` with
three violations. A round of `Slide` that did not help moved its vias back
with `moveVia`, but a move and its reverse do not leave the map as it was
(the flips of the move stay), so the traces realised differently and worse.
A round that does not help is now undone from a `Context.snapshot` and
`Slide` returns what it was given (`H-slide` against `G-base`: the one
failing run is clean, every other run is identical;
`RouterTest.slidingViasLeavesTheCheckClean` races blinkSP1 and requires
every variant clean). The race's ranking (open connections before
violations, as in the Python) can stay as it is while no variant hands it
a violation it did not have to.

omnibone-mainboard is too large for nine perturbations at a time (an hour and
14 GB a run on the first export, nearly two hours and 18 GB on the second:
no variant connects everything, so both heats of the race run, about 55
minutes each) and lives in `boards-large/`. On the second export it routes
1030 of 1235, clean; of the 205 left open, 59 are pads no trace reaches at
the global clearance (fine-pitch parts routed in KiCad under `.kicad_dru`
rules), 146 are left by the best variant (the eight leave 146 to 172). Its first export walled off 239
pads: KiCad's `ExportSpecctraDSN` writes every rule area as a full keepout,
whatever it forbids, and the board scopes its `.kicad_dru` rules (the
FPGA's 0.15 mm escape clearance, the diff-pair neck-downs, the Power-5V
exemptions) with rule areas that forbid nothing. The export now removes
those from the copy first; the real keepouts stay. The rules themselves did
not reach WeaveEngine then (it did not read `.kicad_dru`), so some fine-pitch
pads stayed out of reach at the global clearance. Since 2026-11-09 it keeps
each class's clearance and reads the custom rules (`board.Locals`), and necks
traces down inside the FPGA's courtyard; measured below.

**Per-class clearance and custom rules on the mainboard** (2026-11-10, no
dog-bones). The board routes 1086 of 1235 connections, 56 more than on the
second export. It places 1302 vias, 680 of them in the fanout to the planes. The run took
4:04 h and 22.1 GB. One commit was refused because its piece did not fit the map, and the run
went on. The SES shows one violation: a trace-to-trace gap of 0.0907 mm on a rule
of 0.15. The fanout reaches no plane at 233 pads of plane nets, and no via
fits beside them. Two pads (C54-1, U10-6) are out of reach of any trace under the rules. Inside
U1 the traces neck down to 0.14 mm. Of the open U1 connections, 46 are on ring 2,
26 on ring 3 and 54 on rings 4 to 11, and 23 are not at U1. The balls inside the BGA cannot get out,
so the plan went to dog-bone vias (`plan.Dogbone`).

**Dog-bones at depth 3 on the mainboard** (2026-11-11). The board routes 1145 of
1231 connections, 59 more than without dog-bones. It places 1454 vias, and the run took 2:22 h and
22.2 GB. U1 gets 227 dog-bone vias, 157 for plane balls and 70 for signal
balls, which is every ball they were wanted for. The SES checks clean: the smallest gaps
are 0.159 and 0.155 mm on a rule of 0.15. The run crashed after it had written the SES, because an open
connection ended at a dog-bone via that had been dropped. Since e315589 such a dog-bone is kept,
so hand routing can start from it (`RouterTest.theDogboneOfAnOpenConnectionIsKept`).
Because of the crash, the run printed neither the full list of open connections nor the count of plane pads
not reached. Of the 55 open connections it did list, 1 is on ring 1, 34 on ring 2, 1 on ring 3 and 2 deeper,
and 17 are not at U1. Ring 2 is now the bottleneck. A run at `--dogbone-depth 2`
tests whether vias on ring 2 recover those balls, and its result sets the
default depth.

**Dog-bones at depth 2 on the mainboard** (2026-11-17, e315589,
`--dogbone-depth 2`). The board routes 1187 of 1231 connections, 42 more than
at depth 3, and leaves 44 open. It places 1507 vias: 266 of 267 dog-bones
under U1, all kept, and 552 fanout vias. The run took 1:29 h and 22.1 GB. The
SES checks clean: the smallest gaps are 0.160 mm trace to pad and 0.1565 mm
trace to trace, on a rule of 0.15. Of the 42 open connections the log lists,
15 end at U1. By their outermost U1 ball, 2 are on ring 1, 1 on ring 2, 4 on
ring 4, 4 on ring 5, 2 on ring 6 and 2 on ring 9, and 27 are not at U1. Ring 2
went from 34 open to 1. What is left at U1 is mostly the transceiver corner
(balls D6 to F10: MGTAVCC, the PCIe reference clock, MGTRREF). The other two
open connections are C54-1 and U10-6, which no trace can reach. One count got
worse: 275 plane pads are not reached by their plane, against 233 in the run
without dog-bones. Depth 3 never printed this count.

**The default depth stays 3** (`Dogbone.DEPTH`). The depth-2 result owed its
count to traces on the two plane layers (13.4 m of its 31.3 m of copper), which
the board declares as power planes; with those closed to traces (b4ee89a) the
comparison no longer holds.

**The mainboard since then** (2026-11-18 to 2026-11-20, depth 3, one run each;
counted by KiCad with the zones filled: connections open of 2358, where the
router's own count leaves the plane pads out):

| Step | Open | Signals / planes | Routed by the router's count | Wall |
|---|---|---|---|---|
| depth 2, traces on the plane layers (the run above) | 402 | 44 / 358 | 1187 of 1231 | 1:29 |
| plane layers closed to traces (b4ee89a), plane stubs no wider than their pad (40c0325), vias out of no-via areas and hole spacing (f816f9f) | 213 | 98 / 115 | 1133 | 2:04 |
| a wire weighs on a gate what its trace takes there (d1042be) | 194 | 53 / 141 | 1177 | 2:04 |
| plane vias placed before the routing (f1e08d2) | 106 | 85 / 21 | 1145 | 2:48 |
| zone priority (f6ebe7a), wires give way to an open connection (08df8b8) | 75 | 56 / 19 | 1174 | 3:37 |
| nine faults of the drawing mended (9dd2507) | 71 | 52 / 19 | 1178 | 3:29 |

KiCad's check of the last result reports 9 `skew_out_of_range` (skew is left to
KiCad) and 15 `via_dangling`, nothing else from the routing. The router gives a
cause for each thing left open (dabda63): of the 51 open signal connections 19
have no room in a gap, 12 were taken off for a rule their trace broke, 12 have
no place for their via, 4 fit at the end and were not tried again (what the last
fill, a5a672e, is for; not run on this board yet), 4 other. The heap is capped
at 8 GB since 2026-11-19 (9.5 GB resident); the two heats of four variants take
about 1.75 h each, and `--heat 8` races them at once.

**The mainboard on 2026-11-21** (one run each, `--heat 8 --workers 24`, `-Xmx16g`,
18 GB resident):

| Code | Open | Signals / planes | Routed by the router's count | Wall |
|---|---|---|---|---|
| 0946b42: with the last fill (a5a672e), the heats (7747e36), the locating grid (07133f0) | 71 | 52 / 19 | 1178 | 1:42 |
| the same with the search held to a window round its connection (not kept, below) | 80 | 61 / 19 | 1169 | 1:20 |
| 3b6cbcf (the way out of the array for open balls) with two drawing fixes that are not committed (below) | 70 | 51 / 19 | 1179 | 1:43 |
| bac98b1 (the second fill after the vias are slid) with the ways out laid before routing (`plan.Breakout`, section 6) | 69 | 50 / 19 | 1180 | 1:55 |
| 2026-11-22: 0d8b3b0 with the work of section 7, its first eleven items, eight via tries | 40 | 35 / 5 | 1212 of 1251 (20 of them branches to plane pads) | 1:57 |
| the same with items 12 to 15 | 38 | 37 / 1 | 1214 of 1251 | 2:05 |
| the same with item 16 (and two end areas a net, not kept) | 36 | 36 / 0 | 1214 of 1251 | 2:02 |
| that code without item 12 (the ways out on the far layer) | 33 | 33 / 0 | 1219 of 1251 | 2:08 |

The first row's SES is 9dd2507's byte for byte: eight variants at once give
the result of two heats of four in half the time, the grid changes nothing,
and the last fill does not change the kept variant here (it closed one
connection in four of the other seven). Per variant the eight leave 68, 51,
83, 72, 65, 82, 69 and 68 open. Its causes: 19 with no room in a gap, 13 taken off for
a rule, 12 with no place for their via, 3 that fit at the end, 4 other.

**The way out for open balls** (`plan.Escape`, 3b6cbcf; third row): 19 balls
of U1 are ends of open connections. 6 got a trace to a via outside the array;
9 have no gap with room left, 3 no place for the via, 1 would break a rule.
What it cannot do is what `plan.Breakout` is for (section 6).

**Judged over perturbed runs** (nine boards, nine perturbations, 81 runs a
set; no run of any set has a violation; km11g-big is the board that moves):

| Change | km11g-big: more / same / fewer | Routed over its nine runs | The other eight boards |
|---|---|---|---|
| wires give way to an open connection, the new end of a pass (08df8b8) | 6 / 2 / 1 | 3555 -> 3564 (median 395 -> 396, worst 391 -> 394) | blinkSP1 one more in 1 run, the rest the same |
| nine faults of the drawing (9dd2507) | 5 / 3 / 1 | 3564 -> 3570 (median 396 -> 397); vias 329 -> 320, wall 705 -> 585 s | ulx3s one more in 1 run, km11g-small one fewer in 1 run |
| the last fill (a5a672e) | 80 of the 81 results byte-identical | 3570 both | one blinkSP1 run: as many routed, 2 vias fewer |

**The second fill, and two more fixes of the drawing** (2026-11-21). On the
mainboard 7 connections were open that fit ("there is room for it now"): the
vias are slid straight after the last fill, a via that has moved leaves room,
and nothing tried again. `fillLast` now runs once more after `Slide.slide`.
By itself it changes none of the nine boards' unperturbed results (nothing
fits there after the slide); on a 119-net part of the mainboard it places the
one such connection, with a clean check.
The two fixes (a patch, not committed): a disc for a via that stands just
beyond a side of a triangle the wire runs along, and the guard for the point
where another wire leaves its pad put at the corner nearest that point (with
a rule of the kernel for a disc that reaches over one the string leaves).
With them a drawn line hardly ever runs through a disc it was given (32
cases over the 68 drawings of a run, 227 before). Over perturbed sets, against
the committed code:

| Set | km11g-big: more / same / fewer | Routed over its nine runs | Other boards |
|---|---|---|---|
| the two fixes with one fill | 2 / 4 / 3 | 3570 -> 3568 | blinkSP1 one fewer in 1 run |
| the two fixes with both fills | 4 / 3 / 2 | 3570 -> 3573; vias 320 -> 308 | blinkSP1 one fewer in 1 run, ulx3s one more in 1 run |

The second fill alone, on top of the fixes: more in 3 runs of km11g-big, one
of ulx3s, fewer in none; no connection is left open that fits (2 before).
On the mainboard the fixes take
two rule cases away (13 -> 11) for one connection more: a wash in what is
routed, on both. (An earlier version of this text said they halve the gaps
"narrowed for good after a rule was broken": that count was a fault of the
diagnosis, see the correction of 2026-11-22 in section 6. On top of the ways
out laid before the routing the two fixes lose on the mainboard: open per
variant 475 -> 505 in sum, more in five of eight. They stay a patch.) The gross rule cases that are left are the wide trace's end
(section 6, item 3).

**Measured and not kept** (each is a patch outside the repository; the numbers
are what stops the experiment being run twice):

- *A rule violation held against the connection instead of the gap.*
  `Router.penalise` lowers the capacity of the gate nearest a violation to its
  load less one, for good and for every net; on the mainboard 11 of the 19
  connections open for want of room pass such a gap. Tried: keep the
  connection whose trace broke the rule out of that gate and route it another
  way, lowering the capacity only when a second connection fails there. Over
  the perturbed set fewer were routed in 9 runs and more in none (km11g-big
  3570 -> 3562). The gaps stay open as intended, but the violation moves with
  the connection (the drawing's faults are everywhere), and the repair no
  longer converges.
- *A via keeps off as far as the trace that ends on it needs.* A 2.0 mm
  trace ends on a 0.45 mm via or a 0.6 mm pad and stands out of it; the gaps
  beside are counted as if the pad were all the copper. With the larger
  keep-off the first drawing of a 119-net part of the mainboard has 22
  violations instead of 33 and one connection fewer. The fault is the wide
  trace's end, at a pad as at a via: a trace should be no wider than what it
  ends on, near its end (section 6).
- *The search held to a window round its connection* (a search floods the
  layer: 137 000 triangles for a trace of 2 mm). Three versions over perturbed
  sets: the best routes more on km11g-big in 6 of 9 runs (3570 -> 3580) in two
  thirds of the time and fewer on blinkSP1 in 3 of 9. On the mainboard (second
  row above) a variant takes 17 % less time, and the eight leave 571 open in
  sum against 558, the kept one 9 more; twice as many balls of U1 are shut in.
  A fifth faster and somewhat worse.
- *The first searches of a batch on idle cores, the search's heap in one
  array, batches of more than one connection.* No gain: a batch is one
  connection (each search must see the commit before it), and batches of four
  route fewer in more time.
- *The realizer's own repair of a violation* (a disc cut for the wire that
  came too near) was measured, not changed: over the 68 drawings of a layer in
  one run of the 119-net part it leaves 109 violations at 96, makes 10 drawings
  clean and 7 worse in every round. A cut disc mostly asks for room that is not
  there (of the 309 cut discs a line ran through, 237 had a disc of the wire's
  other side reaching into them).

**Against Freerouting 2.5.0** (2026-11-21; the mainboard, its DSN prepared for
Freerouting: rule-scope areas dropped, keepouts for the holes; eight passes at
most, one thread; counted by KiCad as above):

| | Open of 2358 | Signals | Planes | Wall | CPU |
|---|---|---|---|---|---|
| WeaveEngine (0946b42) | 71 | 52 | 19 | 1:42 | 17.6 h |
| Freerouting, signals only (plane nets out of the network, no fan-out) | – | 149 in 69 nets | not attempted | 3:14 | 3.2 h |
| Freerouting, whole board (plane nets in, its fan-out on) | 664 | 348 in 239 nets | 316 | 7:18 | 7.7 h |

Freerouting carries a handicap here that is not its router's: the DSN has no
area rules, so it cannot use the 0.15 mm clearance inside the BGA's escape
area or the neck-downs, which WeaveEngine reads from the `.kicad_dru` beside
the board. Of its 149 open signal connections 120 are in nets with a ball on
U1; of U1's 117 signal balls in the outer three rings 34 have no way out
(WeaveEngine 8). With the planes in its network the fan-out vias take the
room and it does much worse. It uses a fifth of the CPU time.

## 6. Where the work on BGA boards stands (2026-11-21)

What is open on the mainboard, by cause, and what each needs. The aim is a
router that routes boards like it, so each item is a mechanism, not a setting.

1. **Balls shut in on their own layer.** The second ring can leave only
   between two balls of the outer row, one trace to a gap, and the
   negotiation does not solve that matching: 8 or 9 such balls stay open in
   every run, and they are the hardest to finish by hand. `plan.Breakout`
   (2026-11-21) lays their ways out before routing: on the mainboard's
   preparation all 40 get one, and nine power balls of the outer row then get
   their plane via from the general fanout instead of a dog-bone.
   The full run (fourth row of the table in section 5, one run): per variant
   the eight leave 54, 66, 64, 59, 72, 61, 49 and 50 open, 475 in sum against
   the control's 558, fewer in six and more in two. All 40 balls of the
   second ring have copper out of the array; ten of their connections are
   still open, each from its way out on. What it costs: seven connections of
   the outer row are open (none before) and six of those balls have no copper
   out. Their way is through gaps just outside the array, beside the ends of
   the ways out, that are full: a via of another net stands at the gap's end.
   **Correction (2026-11-22):** this text said those gaps were "narrowed for
   good after a rule was broken" and that 19 of the 49 open connections pass
   such a gap. That was a fault of the diagnosis: it took what a gap lost
   against its width, and a gap with a via at an end has its room less the
   via's keep-off, so every full gap beside a routed via was reported as
   narrowed. 18 of the 19 are that (9 of the control's 13). The diagnosis
   goes by the gap's own room now.
   Next: the outer row gets its way out as well, so that every
   ball out to the dog-bone depth leaves by construction.
2. **Traces drawn too near what they have no disc for** (about a quarter of
   what is open: "taken off for a rule"). A
   wire is pulled taut round discs at the corners of the map it passes. With
   the nine faults mended it honours its discs; what is left is copper it is
   given no disc for: what its neighbour in the row bends round when that is
   no end of its own gates, a trace leaving a pad or ending on a via, a rule
   that changes along a straight stretch. Two more fixes of this kind exist
   as a patch and are judged above. Next: a wire told of what its row
   neighbours go round.
3. **Width gives way at an end and on a branch.** A wide class's trace ends
   on a small pad (2.0 mm on 0.6 mm) and stands out of it; a branch to one
   part is routed at the trunk's width or not at all. Within about a pad's
   size of its end a trace should be no wider than what it ends on
   (`Rules.cappedIn` does this for plane stubs), and a branch to one pad may
   be narrowed where the class width does not fit, reported with its width
   and length. Nine open signal connections and all 20 open plane pads are of
   the wide classes.
4. **Plane pads with no plane within reach** (13 of the 20): a connection to
   a via in the plane or to joined copper, routed as a trace, which puts the
   plane nets among the routed ones. With it the result counts every
   connection as KiCad does (2358, not 1231).
5. **Vias that contend for one place** (8 to 12 open): the vias of
   neighbouring nets and the plane vias cannot move for a via that has no
   place. The router's own plane vias and dog-bones are pads of the board
   today; they would have to be carried as routed vias are.
6. **Differential pairs routed as pairs.** They are recognised and reported;
   none of the nine is within its skew limit. A first stage (the two nets of
   a pair laid side by side through the same gaps on one layer) was built
   and measured, and is not merged: on the 18 pair nets alone 6 of 9 pairs
   are laid as one with 70 to 90 % of their length at the gap and the skews
   fall (7.06 to 0.63 mm, 45.0 to 2.9 mm), but on a part of the board with 135
   nets only 3 of 9 are, two connections fewer are routed and it takes a third
   longer. It needs pairs of vias, the neck gap inside rule areas and
   lengthening for skew before it is judged on the whole board.
7. **A trace takes the long way round a pad beside its straight line.** The
   search measures from the middle of one gate to the middle of the next, so
   long gates pull routes towards parts (design, risks, item 3). A candidate:
   cross each gate at the point nearest the line to the goal. It changes
   every board's routing and needs a full perturbed comparison.

## 7. The work of 2026-11-22 (committed as 934483a to cbbce22)

Section 6's items 1, 3 and 4 and part of 5, taken up one by one from what the
diagnosis said of the connections that stay open in every run. One mainboard
run has the first eleven (the table in section 5): KiCad counts 40 of 2358
open where it counted 69, signals 35 (50) and plane nets 5 (19); each of the
eight variants leaves fewer open than its control (475 -> 394 in sum, with the
20 new branch connections counted in); every signal ball of the three outer
rings of U1 has copper out of the array (6 had none); KiCad's check has no
clearance and no width error from them, and one thermal relief with a spoke
too few (a trace beside a through-hole ground pad: the router knows nothing of
spokes). On the bench boards the perturbed sets show a small gain on
km11g-big and no change elsewhere for those that reach them.

1. **The outer row gets its way out too** (`Breakout.ways`), so every ball out
   to the dog-bone depth leaves the array by construction.
2. **The way out of an open ball is tried at its next place** when the drawing
   of the first breaks a rule, and **with the wires in its way lifted** where
   no gap has room (`Escape.giving`).
3. **The settle ends with no gate over capacity.** `Ripup.replan` could leave
   one: the via it takes out goes to sleep, the triangles fall back, and an
   edge nobody measured before holds two wires.
4. **A narrowed gate gets its room back before the last fill**
   (`Router.giveBack`).
5. **A trace needs no room between two pads of its own net.** Four
   connections of one supply were open in every run, each "1 gap too narrow
   for its trace with nothing in it": the gap between the connection's own
   two pads.
6. **A connection ends on a pad a trace reaches**: not on one that lies under
   another pad of its net (a net tie), nor on one no trace gets away from (a
   dog-bone's via standing on a capacitor's pad).
7. **A wide trace is no wider than the pad it ends on, near that pad**
   (`Router.ends`; section 6, item 3, its first form).
8. **Fixed copper is inflated by what a trace still owes it**, where a rule
   lets some nets closer than the item asks of the rest: the difference was
   counted twice, and the gaps between the vias of the transceiver corner
   had no room for any default trace.
9. **More plans for a via that does not fit** (`CostParams.viaTries`, 3 ->
   8): the level-shifter cells go from 522 to 529 of 531 with it (one run),
   and over the perturbed bench km11g-big routes more in 5 of 9 runs, as
   many in 2 and fewer in 2 (median 397 -> 399 of 399), blinkSP1 one fewer
   in 1 run, ulx3s more in 2 and fewer in 1, the other six the same; no
   violation in any run.
10. **The diagnosis measures a narrowed gap against its own room.** It had
    taken every full gap with a via at an end for one narrowed after a broken
    rule; what section 6 said of those gaps was wrong and is corrected there.
11. **A plane pad no via can serve is joined to its plane by a trace**
    (`Router.branches`; section 6, item 4): 14 of the 20 on the mainboard run.

Built after that run. Items 12 to 15 were in a second run and item 16 in a
third (the table in section 5), and a fourth run is the third's code without
item 12: KiCad counts 38, then 36, then 33 open, the plane
nets going from 5 open to 1 to none (19 of the 20 plane pads no via can
serve are joined by a trace; the twentieth touches its pour) while the
signals stand at 35, 37, 36 and 33. The signals gained little because item 12
costs some (below) and because one supply
net changed sides: with item 14 the 0.6 mm net of the module's 0.4 mm-pitch
connector can leave its pin at 0.175 mm, so it is no longer narrowed to
0.127 mm all along (which every run before did, and which routed all of
it); at its class's width with narrow ends three of its connections stay
open and three signals beside them. That is the honest width, and it shows
what is missing: a trace narrowed along its way where its class's width
does not fit, not only at its ends. KiCad's check has no clearance and no
width error in either run.

12. **Ways out on the far layer from the dog-bones' vias** (`Breakout.back`),
    only for a via whose net has nothing else to join under the array: 33 of
    51 on the mainboard; the capacitors on the back shut the rest. **Off by
    default after a run with and one without them on the same code:** KiCad
    counts 36 open with them and 33 without, and the eight variants leave
    375 and 328 open in sum (fewer without in five, more in three). The
    stubs take room on the far side that the router uses better itself.
    `--breakout-back` turns them on.
13. **The in-loop check lets a trace four fifths into the routing margin**
    (it was a half): connections were dropped for 0.353 mm where the board
    asks 0.35.
14. **The end of a trace on a pinched pad is narrower than the pad**
    (`Router.pinched`): a pin at exactly its class's clearance from its
    neighbours leaves a pad-wide trace nothing for the margin. With it 19 of
    the 20 plane pads are joined on the three supply nets alone; the last is
    forbidden by the board's own minimum width.
15. **The connections whose vias stand at the ends of a full gap give way**
    (`Ripup.viasAtEnds`; section 6, item 5, for routed vias): 12 of the 26
    connections open for want of room had another net's via at the end of
    their first such gap.
16. **The area of a narrowed end reaches over the foreign copper beside the
    pad** (`Router.endZone`): just outside the pad's own surroundings the
    full-width trace stood too near the pin next to the one it left (a 0.6 mm
    supply at a 0.4 mm-pitch connector; the 2.0 mm one past a resistor).

Measured and not kept: the negotiation ripping the connection whose via
makes a gap over-full, with the wires on the gap (a gap at a via has its room
less what the via keeps, and the via's own connection is not on it, so only
the wire through it was ripped: the level-shifter cells route 549 of 551 with
it against 546, one run, but over the perturbed bench km11g-big routes fewer
in 5 of 9 runs and more in 2, ulx3s fewer in 5, and two boards take more
vias); two end areas a net (its narrowest pads, and the
rest: a wider end comes too near the next pad and costs the 2.0 mm supply a
connection, on the subset and on the board); plane vias that prefer a place
which closes no passage (four connections fewer on rings 1 and 2, two more
on the level-shifter cells, a plane pad lost on both); a piece of a plan found again beside the plan's own
new vias instead of the plan being refused (the level-shifter cells route 545
of 551 with it and 550 without, with a crossing among the losses); the two drawing fixes held back in section 5 lose on
top of the ways out (open per variant 475 -> 505 in sum, more in five of
eight); an open connection made between other pads of the two pieces of its
net changes nothing (a search already runs along its own net's copper for
next to nothing, so which pads a connection names hardly matters).

What is left open on that run (39 by the router's count): bus nets with ten
to thirty traces across their only way (9); vias with no place (9, four of
them plans the commit refuses for the way their own pieces lie at a new via); gaps with another net's via at their end
(10; item 15); traces taken off for a rule (6: the 2.0 mm supply past the end
of its narrowed stretch, two crossings, two near misses); the four branches
at fine-pitch pins (item 14 answers three).

**The rule on widths (2026-11-22, the owner's; in the working tree, not yet
committed, no mainboard run yet).** A trace keeps the width of its class
except where it ends on a single part or where a rule of the board says
otherwise. Three consequences in the code: the neck inside a fine-pitch
part holds only for the nets that have a pad inside its courtyard (no trace
narrows there, passes through and widens again; measured on five mainboard
results, none did: the only two nets without a ball on the BGA that have
copper in its courtyard end on parts under it); a net is narrowed all along
to reach a pad only with `--narrow-nets` (the one net the mainboard still
narrowed so, a 0.2 mm signal at 0.16 mm, now gets a narrowed end at its
pin instead); and an end is narrowed for any net at a pad it cannot leave
at its width, not only for the wide classes. Rings 1 and 2 of the BGA route
251 of 252 with it (250 before), one run. What it leaves open is the case
of section 6, item 3's second form: a wide trunk that does not fit along
its way stays at its width and its connection stays open.

## 8. Results that converge (2026-11-23 and 24)

The mainboard's result moved by 27 to 42 open (KiCad) between seeds of the
same code. The first cause was a bug: a pad's own edge carrying several
wires of its net (a power net's pad joined by several connections) counted
as over-full in every round, so the negotiation ripped those wires for
ever (fixed in 6167085, `TopoState.ownPadEdge`). With it the mainboard
leaves 30 / 32 / 29 open over seeds 0 to 2 (320 / 329 / 302 summed over the
eight variants; 395 / 345 before), a third faster, and the perturbed bench
leaves fewer open on every board that leaves any.

Six further changes to the negotiation and the repair were measured on
subsets, the perturbed bench and the mainboard over seeds, and none was kept
(`notes/07-night-2026-11-22.md`, the morning report of 2026-11-24): each
round judged by what its settle leaves open; fewer wires ripped a round; a
via keeping a wire's room from every corner; the repair going back to its
best round; a via ripped when it squeezes another net's wire for several
rounds; and the negotiation's price cap and history raised. Better ends of
the negotiation and better settled states did come of some of them, but the
end result did not follow: the drawing turns a settled state with no gate
over-full into 80 to 140 rule violations a variant, and the repair turns
those into 70 to 136 more open connections over the eight variants, a
quarter of the final count and as much spread between seeds as the whole
result. So the next step for convergence is the drawing (the "missing
discs": a wire is not told what its neighbour in the row bends round; `notes/02-plans.md`), not the negotiation.

## 9. The common boards first (2026-11-25 to 2026-12-03)

In short; `CLAUDE.md` ("Start here") has each step with its switch, and
`notes/08-drawing.md` (sections 9 to 11) and `notes/09-stock-taking.md` the
measurements.

**The drawing and the repair (to 2026-11-27).** A disc the drawing's repair
adds holds only as far as the trace's corridor lets it move; a gate is
narrowed after a broken rule only where wires take room; eight repair
rounds; a via taken back beside one that moved is tested, and vias are
measured against vias; a wire of an over-full gate is tried elsewhere before
it is ripped; a route's own vias keep their holes apart. The mainboard went
from 317 open connections summed over the eight variants to about 280 over
three seeds.

**Decided on 2026-11-28: the common boards route fully first; the mainboard
is the next phase and must not get worse.** Their test is PCBWorld-Bench (109
small real boards; a board passes when KiCad's DRC has no error and nothing
is unconnected): 96 passed then, 107 pass with today's defaults, 108 with
`-Dwe.atRule`.

**What that took.** Nearly all of it is exactness: a board designed at
exactly its rules needs the last micrometres the router's caution took.
The margin 0.01 became 0.001, which pads with rounded corners taken at
their true size made safe; a round pad's polygon lies with a side towards
its neighbours; a square corner of grown copper is cut where the round
offset is; a gap's room near a rule area's edge is counted for the width
its copper was grown for; the drawing is mended where it is at most 5 um
short. Then the width family (a wide trace's end on a small pad or on its
own via, a part whose pads are shut at the normal width), two pads of one
net too near for a trace between them, and plain faults the boards showed
(a copper text's box, overlays that throw, a layer name with parentheses,
the DSN's `wire_keepout`, a BGA with corner marks not taken for an array).
`--fast` is the one switch for what costs most time for what it gains.

**Where each board stands (one run or a few seeds each; KiCad's count):**

| Board | Result | What is left |
|---|---|---|
| PCBWorld-Bench | 107 of 109 (0024, 0086 one connection each) | 0024 routes in full with `-Dwe.atRule`; 0086 flips on any sub-micrometre change, cause not found |
| the bench (`boards/`) | the boards without planes complete, km11g-big not in every run | km11g-small's GND pour is cut in 11 groups by its own traces (joined with `-Dwe.planes.join`) |
| ulx3s from its KiCad source | 423 of 463 signals; with `-Dwe.atRule` 462 or 463 | then the planes, cut by our traces: 23 to 35 open; with `-Dwe.planes.join` 1 to 5 |
| PocketBeagle | 115 open per variant over three seeds (215 at the end of November) | |
| Glasgow | 1300 of 1330, KiCad 31 open of 1959, no clearance error | 24 nets 1.5 times the designers' length or more; 90 starved thermal reliefs |
| CPArti | 424 of 488, KiCad 79 open of 1097 | planes on the routed layers, 49 starved thermal reliefs |
| the mainboard | 252 open summed over the variants, KiCad about 25 of 2358 | not worse by any of it, no gain out of the noise: the next phase |

**Three switches wait for the long runs** (off; the night's runs are
prepared, `CLAUDE.md`): `-Dwe.atRule` (a passage exactly as wide as the rules
ask takes its trace), `-Dwe.planes.join` (a group of a plane net's pads cut
off by the routing is a connection to route; `plan.Planes` counts the groups
as KiCad will) and `-Dwe.giveBack.drawn`.

**Measured against the designers' own boards (2026-12-03), and not built:**
pairs run at their gap for 5 to 47 % of their length in ours and 44 to 78 %
in theirs (we route a pair as two free signals); our nets are about as long
as theirs in all, with a tail of long ways round. On the mainboard 47 traces
are more than twice the straight line between their ends (6 % of all its
trace), one of them round the whole board: there both layers are crossed
dozens of times along the straight line, so more vias cannot mend it. The
mainboard's own source routes the same nets nearly straight, and it gives
each layer a direction (F.Cu across, B.Cu up and down) where ours runs every
way on both. A preferred direction per layer is the question for the
mainboard phase.
