---
menu:
  title: Architecture
  sort: 40
---
# Architecture

How the code is put together: the packages, the pipeline a board goes
through, the data it is carried in, and how work is spread over threads.
The ideas behind it (the map, capacity, the search, vias, the negotiation,
the drawing) are explained with pictures in [how it routes](../routing-explained/index.md)
and, shorter, in [the mathematics](../mathematics/index.md); this page says
where each of them is in the code. Why a piece of code is as it is stands in
its Javadoc.

## 1. One picture

```
 board.dsn  (+ board.kicad_pcb, board.kicad_pro)
    │  io.Dsn.readDsn, io.Kicad.readKicad/apply
    ▼
 io.Design { board.Board: outline, layers, Rules, Pads, Obstacles, Pours, nets }
    │  Router.routeBoard
    │     plan.Pours.sort: zones on layers that carry traces taken for islands (their net's copper,
    │                      a pad of it) or floods (joining nothing for certain); off: --pours-as-planes
    │     Router.neck: traces necked down inside fine-pitch parts
    │     Router.ends: wide traces no wider than the pads they end on, near those pads
    │     plan.Breakout.place: the ways out of BGAs for the balls of the outer rings
    │     plan.Dogbone.place: vias in the gaps of BGAs for deep balls and plane balls
    │     plan.Breakout.back: ways out on the far layer from the dog-bones' vias (off by default)
    │     plan.Fanout.before: vias from pads to their net's plane, on the empty board
    │     Router.branches: a connection to the plane's copper for each plane pad no via serves
    │     Router.reach: with --narrow-nets, nets narrowed all along to reach fine-pitch pins
    │     per layer: geom.Inflate/FreeSpace → geom.Triangulate → topo.PlanarMap (+ geom.Capacity, geom.Exits)
    │               topo.TopoState (the wires on the gates)
    │     plan.Context: the layers, the connections (Context.decompose: spanning tree per net),
    │                   the airwires, the demand map, the barrier
    │     Router.routePortfolio: raced variants, each Router.routeOnce on a Context.copy()
    │        Phase 1  plan.Candidates.generateAll → plan.Select.select         (a plan for every connection)
    │        Phase 2  plan.Commit.commitAll                                    (the plans put on the map)
    │        Phase 3  plan.Ripup.negotiate                                     (rip up and route again)
    │        Phase 4  plan.Ripup.settle: legalise, refine, fill, untangle, unvia, replan, rescue
    │        geometry Router.realize: realize.Terminals, Relax (with Drc); repair rounds
    │        Router.giveBack: gates narrowed after a broken rule get their room back
    │        Router.fillLast: what is open and fits now goes in, if its drawing keeps the rules
    │        plan.Slide.slide: vias moved where traces run straighter
    │        Router.fillLast again: a via that moved leaves room
    │        Router.joinPlanes: plan.Planes counts each plane net's groups; with -Dwe.planes.join a
    │          group cut off is made a connection and placed (on by default)
    │     plan.Diagnosis: why each connection left open is open, and what stands in its way
    │     plan.Escape: a trace out of an area array for each ball whose connection is open
    │     Router.redundant: what to draw of each net (a tree)
    │     realize.Smooth, realize.Teardrop: corners rounded, teardrops, per layer
    │     plan.Stitch: more vias where a trace wider than its via changes layer
    │     plan.Fanout.fanout: the same once more, among the traces, for the pads left
    │     (the diagnosis of the plane pads left, from the fanout)
    │     plan.Pairs: what became of each differential pair (with -Dwe.pairs routed as pairs: plan.PairNets)
    │     plan.Planes: what the routing leaves of each plane net that has a pour (a report)
    ▼
 RoutingResult { polylines per wire, vias, teardrops, violations, unrouted, why, pairs, Stats, Kept }
    │  io.Ses.writeSes, viz.Svg.exportResult, io.Check.measure
    ▼
 board.ses
```

## 2. Packages

All under `to.etc.rr`. Most classes are a group of static methods on the
data of `board` and `topo` (`Ripup.negotiate(ctx)`, `Paths.find(ctx, conn)`):
what a step needs is passed to it, and the state of a routing is in one
object, `plan.Context`.

### `board`: the board model

| Class | Role |
|---|---|
| `Board` | outline (JTS polygon with holes for cutouts), layer names, the layers declared power planes (`powerLayers`), `Rules`, pads, obstacles, the areas that forbid vias only (`viaKeepouts`), pours, nets, components, the differential pairs (`pairs`); `Board.rectangle` for synthetic boards |
| `Rules` | trace width, clearance, via diameter, drill and clearance, edge clearance, the routing margin, per-net widths and clearances of the nets in other classes (`netWidth`, `netClearance`; two items keep the larger of their classes' clearances, `between`, `against`, `apart`; the map is built for the smallest, `baseClearance`, and a stricter class's traces carry the difference, `clearanceExtra`), the board's minimum track width from the KiCad project (`minWidth`), the narrowest a trace may be written in a place (`leastIn`) and a width capped by a pad (`cappedIn`), the distance between via holes (`holeToHole`), the width a narrowed net is drawn at (`netDrawn`), the rules that hold only in places or for some items (`locals`; `pair`, `widthIn`, `maskAt`, `split`, `view` answer with them, and as the classes without); the built-in defaults live here |
| `Locals` | custom design rules and neck-downs: the areas they name (rule areas, courtyards) as bits, the rules in file order (the last that holds wins, tested both ways round), a condition being true, false or unknown for an item (`Side`: what it surely and maybe is in); `pair` and `width` exactly for laid copper, `View` for plans: what an item asks at a `Place`, the base width and clearance there, the scale of a gate's capacity and how much of its weight each kind of net puts on a gate there (`shares`); `split` cuts a trace where it crosses an area's edge. `ends`: areas in which named nets are no wider than a given width (`End`; the ends of wide traces, `Router.ends` and `Router.branches`), each such net a kind of its own for the view. `View.owed`: what fixed copper is inflated by, the most any routed kind of net still owes it beyond what the trace carries itself (less than `ask` where a rule lets some nets closer than the item asks of the others) |
| `Pad` | a pad or via: shape per layer, net, hole, local and hole clearance, component; what the router put down before routing is pads too: a ball's dog-bone via or the end of its way out stands for it (`boned`), the stub between them belongs to it (`boneOf`), and `terminal()` says which of them its net's connections are made to |
| `Obstacle` | copper that is not a pad: keepout, fixed trace, text, drawing; with its net (or none) and layers |
| `Pour` | a zone: its outline, net and layer; a net with a pour is not routed as traces |
| `Pair` | a differential pair: its two nets, the name they share, and what the input asks of it (gap, width, skew limit, the gap inside named rule areas; NaN where it says nothing). `named` finds the pairs by the nets' names (a trailing `_P`/`_N` or `+`/`-`). Read for the report of `plan.Pairs`, and with `-Dwe.pairs` for the routing (`plan.PairNets`) |
| `Component` | a placed part: reference, position, rotation, outline, its pads |

Units are millimetres as `double`, epsilon 1e-6.

### `io`: reading and writing

| Class | Role |
|---|---|
| `Dsn` | the Specctra DSN reader (s-expressions, `parseSexpr`): structure, placement, library, network, wiring; rule defaults when a DSN leaves them out; `writeDsn` for tests |
| `Design` | what `readDsn` returns: the `Board`, the DSN's name, unit and resolution, net ids and names, placements, via shapes, what was defaulted |
| `Kicad` | reads the `.kicad_pcb`, `.kicad_pro` and `.kicad_dru` beside a DSN for what the DSN leaves out: local and hole clearances, drills, text and drawings on copper, custom pad outlines, mask openings, project minimums, named rule areas, courtyards, the copper zones (priority, clearance, rounded corners), the custom rules and the net classes' pair gap and width (`projectPairs`); `apply` puts them on the `Design` (the rules as `Rules.locals`; what the differential pairs ask on `Board.pairs`, `pairs`: the class's gap and width, a rule's `diff_pair_gap` for the board or inside the rule areas its condition names, a rule's `skew` within pairs, the last rule that holds for both nets counting), rounds a pour's corners as its zone's fill has them and takes out of a pour what a zone of another net and higher priority covers (`overlaid`: KiCad fills that one there) |
| `Dru` | the `.kicad_dru` reader: rules, their layers and constraints (values with units, as KiCad reads them; a constraint's words without a value, such as `within_diff_pairs`, as `flags`), and the conditions understood (`parseCondition`) |
| `Ses` | the Specctra session writer: wires as polyline paths, vias, teardrops as fans of short traces (`teardropTracks`) |
| `Check` | the independent check of a written SES against the rules: reads the session back and measures every trace against pads, keepouts, fixed copper and the board edge, and every via against the pads and fixed copper of other nets, the keepouts, the board edge, the areas that forbid vias and the holes of the other vias; it counts the traces and vias off the board, holds a trace to an area's rule where its copper is in the area, and gives the place of a gap that breaks a rule |

### `geom`: geometry

| Class | Role |
|---|---|
| `Geo` | the geometry operations on JTS the router uses: buffers at 16 segments per quarter circle, overlay with OverlayNG (`union`, `difference`), precision, `segmentize`, exact quarter-turn `affinityRotate`, a fast `hypot` |
| `Inflate`, `FreeSpace` | obstacles inflated by clearance plus half a trace (with local rules: by what a trace there still owes the item, `Locals.View.owed`), merged; the outline shrunk; the free space of a layer with obstacle ids |
| `Triangulate` | constrained Delaunay triangulation of the free space (Tinfour); `fromTriangles` builds the same tables from triangles made elsewhere |
| `Capacity` | the width of each gate and how many traces fit through it |
| `Exits` | per pad edge, the window a trace may leave through so that its stub keeps its clearance (used by `realize.Terminals`); the anchor of a pad whose centre lies in a keepout or across the board edge; `bridges`: a pad no trace can leave (its same-net neighbour so near that the map merges them) joined by a straight trace to the nearest pad of its net where every clearance holds (on, `-Dwe.bridge=false` off) |
| `Edt`, `Spatial` | exact distance transform, nearest-neighbour queries, the small pieces of scipy the router uses |

### `topo`: the planar map and the topological search

This is the core: the map of a layer, how many traces fit through each of
its gates, the wires as an order at every gate, the search that finds a wire
a way, and the vias as holes in the map ([how it routes](../routing-explained/index.md),
sections 4 to 8).

| Class | Role |
|---|---|
| `PlanarMap` | a layer's triangulation as flat arrays: vertices, edges, triangles, neighbours, per-half-edge transitions (`tr`), edge kinds (gate, wall, pad terminal), owners, capacities, where local rules hold the gate's mix (`edgeMix`: what a wire of each kind of net puts on it, `on`), pad centres and anchors. Mutable: via sites add and flip edges; every change is logged (`siteLog`) and stamped per edge (`edgeChanged`) |
| `TopoState` | the wires: per gate the ordered wires crossing it (`gateOrder`), per triangle corner the count of wires cutting it, each wire's steps; `insert`, `remove`, `tally` (load, with same-net runs counted once), history prices, stamps, `checkInvariants`, `copy`, `journal`; `fits`, `overflow` and `overflowedGates` take a gate between two pads or vias of one net that holds only that net's wires as never full (`ownGap`, `PlanarMap.gapNet`: a trace keeps no clearance from its own net's pads) |
| `Step` | one step of a wire: gate, triangle, corner, slot |
| `Kernel` | the A* over `(half-edge, slot)` nodes (`astar`), its estimate of the way still to go, which never says too much and knows the net's own copper (`estimate`), reading a path back (`walkBack`), and the via points a search may change layer at (`viaPoints`, `roomy`). Hot loops on flat arrays and a per-thread `Workspace` |
| `Search` | one search on one layer with its options (normal, hard capacity, relaxed, through pads of the net, with seeds and reach): `Search.search` returns the `Route` and what was reached; the cache of own-copper distance maps |
| `Sites`, `Site` | via sites in the map: create, legalise (flip), wake, sleep, move, delete, with log, rewind, replay and journal undo; `capacityOf`: a gate's room by its width less what the vias at its ends keep clear |
| `Barrier` | what a wire would shut in: every routed wire joins the two obstacles it ends on, every full gate the two at its ends, kept as a union-find over the obstacles. A wire that joins two obstacles already joined closes a loop, and the connections still open that the loop would cut off are what the wire is charged for (the closure cost of `Candidates`). A union-find cannot take a join back, so it is built again from what is routed whenever wires have been taken out (`Context.rebuildBarrier`: in each round of the negotiation after its rip-up, and in the settle's passes) |
| `Runs` | airwire paths and `crossCount`: how often two gate paths cross |
| `CostParams`, `Costs` | the cost model's parameters, scaled by the median pad pitch; `viaTries`: how many plans `Paths.place` makes for a connection whose via does not fit (8) |

### `plan`: routes across layers and the phases

| Class | Role |
|---|---|
| `Context` | the whole routing of one board: layers (`Layer`: map, state, barrier, capacities, history), connections, the unrouted set, airwire index, demand map, parameters, options. `decompose` and `spanningPairs` make the connections (a spanning tree per net over groups of touching pads; a pad that lies under another of its net, or that no trace gets away from, `shutIn`, is never the end of a connection where its group has another); `commit` (with pairs: a pair's plan that turns more than a quarter at a via is refused, `turnsBack`, the way into and out of the via seen along the string pulled taut through its gates, `leaves`), `rip`, `lift`, `putBack`, `record`, `undo`, `snapshot`, `restore`; `wireCopper` (what a wire adds, a ride beside its net's copper counted as the search counts it); `copy` for a worker thread |
| `Connection` | a connection, or a piece of one through vias (`parent`, `pieces`, `sites`), with its marks of failure |
| `Paths`, `Plan`, `Legal` | the route of a connection across layers (`Paths.find`: a chain of searches, one per layer, seeded at via points), committing it with retries (`place`), finding the triangle a point lies in (`locate`: the triangles sorted into cells, kept up to date triangle by triangle from the edges a map change touched, `PlanarMap.movedEdges`; `-Dwe.check.locate=true` compares the cells with a fresh sorting after every update), the legal positions of vias (`Legal`: free on every layer, outside `Board.viaKeepouts`), the result in pieces with joints (`Plan`) |
| `Candidates` | Phase 1: K diverse candidates per connection on the empty map, scored (`generateAll`); `routeBatch`, the reroute of a batch of connections used by every later phase |
| `Select` | Phase 1: one candidate per connection for all at once (iterated conditional modes: each connection in turn takes the candidate that is best given what the others hold now, until nothing changes; from several random starts, the best kept) |
| `Commit` | Phase 2: commit in regret order, replaying the chosen candidate, then a corridor search, then a free one |
| `Ripup` | Phase 3 `negotiate` (negotiated congestion), and Phase 4 `settle`: `legalise`, `refine`, `fill`, `untangle` (undo long detours), `unvia` (vias that a wire in the way keeps: the wire is moved), `replan` (vias where a trace would do), `rescue` (the wires in the way of an open connection give way to it; failing that, the connections whose vias stand at the ends of the gaps without room), `viaWorth`. The settle ends with no gate over capacity (`overFull`, `legalise`: `replan` can leave one where a via it took out let the triangles fall back) |
| `Slide` | vias moved towards the line between their traces' corners, with the geometry checked |
| `Fanout` | a via beside each pad its net's pour does not reach, or a trace to a via of its net that stands in the pour already: before routing on the empty board (`before`: the vias and stubs become pads of the board, as a dog-bone's do), and after it among the traces for the pads that had no place (`fanout`; a pad with a branch, `Router.branches`, is left to that) |
| `Breakout` | before routing, the way out of an area array for each ball shut in on its own layer that gets no dog-bone: a stub into a channel between the balls outside it and along it to past the outer row, the channels given out by `Dogbone.assign` (as many balls as can be, then turned towards their nets), every stub clear of the board by `Room`; the stub and the round at its end are pads, the end standing for the ball (`Pad.stubEnd`). A ball of the outer row gets a stub straight out to the same line. `back`: the same on the far layer from the via of a dog-bone, between two columns of vias, for a via whose net has nothing else to join under the array (`within`); the via is then boned to the stub's end |
| `Dogbone` | before routing, a via in a gap of an area array (BGA) for each deep ball and each ball of a plane net, joined by a stub: the lattice of the array (`lattice`), the gaps by a least-cost assignment (`assign`, the gap away from the array's middle cheapest), each via and stub kept clear of everything (`Room`); the stub is a pad of the ball's net, the via stands for the ball in its connections (`Pad.boned`, `Pad.boneOf`, `Pad.terminal`) |
| `Room` | what a via and stub put down by themselves keep clear of, per layer, and the test of it (`Fanout`, `Dogbone`): clearances, the distance between drilled holes (within a net too), the areas that forbid vias |
| `Stitch` | more vias beside a via where traces of its net wider than it change layer: one per via's width of the narrowest, at most four, each with its hole in the copper of every layer it joins and clear of everything else (`Room`); only where they fit, so it costs no connection |
| `Diagnosis` | why what should be joined is not, found on the finished routing and leaving it as it is. Per open connection: taken off for a rule its trace broke that no repair mended (`RULE`, from `Context.broke`, which `Router.routeOnce` fills in); else its cheapest way with ever more allowed: room everywhere (it is put in as `Ripup.fill` would and taken out again exactly: it goes, `FITS`, or the via it needs does not fit, `VIA`, with what `Context.commit` refused it for, `Context.Refusal`), through gates with no room (`CHANNEL`), across other wires (`CROSSING`), none (`WALLED`). The gates on that way with no room (`Tight`: where, what stands at its two ends, the wires on it, whether it is too narrow by itself or was narrowed by the rule repair), and all that is in the way (`Blocker`), each known as the router's own (a wire, a via, a plane via, a dog-bone: it could give way) or the board's (a pad, fixed copper, the edge). Per plane pad left (from `Fanout`, through `Room.refusers`): no copper of its plane within reach and how far it is (`NO_PLANE`), or what refuses each place its via could stand at, and how many places only the router's own refuse (`NO_PLACE`, `Open.free`). `issues` puts the open things together by the part in their way |
| `Escape` | when the routing is done, the way out of an area array for each ball an open connection ends on: `make` plans and commits them (a search from the ball through gaps with room, `Paths.viaPoints` for where a via may stand, the place of the least length plus half the distance to the connection's other end), `Made` and `Left` say what went in and which balls have no way out and why, `undo` takes them out again. Drawn and checked by `Router.escape`, which bars a place whose drawing broke a rule so that the ball is tried at its next place (three at most). `giving`: where no gap on the way out has room, the wires on the full gates are lifted, the escape goes in and they are placed again; kept if all are back and nothing else is open |
| `Pairs` | the report on the board's differential pairs after the routing, which it leaves as it is: per pair (`Report`) and for each of its two nets (`Half`) whether it is routed in full, the length of its traces as drawn, its layers and its vias; `differ` and `over` hold the two lengths against the pair's skew limit |
| `PairNets` | with `-Dwe.pairs`: `join` makes each pair one wide net (its ends direct, fanned in by a lead per net, or at a port in front of the part with the pads routed to it by lead nets of their own; the pairs that need no port first, the others with the room of those kept), `split` makes the routed wide net back into the pair's two traces and pairs of vias (their axis the bisector of the two pieces' normals, seen from along each piece; the side outside a turn bent round the other net's via, `wrapped`), reports why a pair is not laid, and has the skew tuned, the lengths as KiCad measures them (`CadLength`); a laid pair keeps no teardrops |
| `PairTune` | the meander on a pair's shorter trace: square bumps outward, as many and as high as the skew asks and the room beside the trace allows, checked against all other copper |
| `PairFit` | before the routing: the pairs that start among the pads of an array and are wider, with their clearance, than two of those pads stand apart (`tight`), and the warning that says it with the figures (`notes`) |
| `Planes` | what the routing leaves of each plane net that has a pour, counted as KiCad will count it once the zones are filled: per pour the fill (the outline inside the edge clearance, less every other net's copper grown by the clearance the zone, the classes or a rule of the board ask (`Locals.ruled`), less what is narrower than the zone's least width; a keepout cuts no fill), the pads in it joined solid or by the thermal spokes that are left (`Pour.Fill`: clearance, least width, thermal gap and spoke, how pads are joined, read by `io.Kicad`), vias and traces of the net joining the pieces; `Count` per net: pads, groups, the largest, the pads alone, `groupOf`. `count` is the report (`RoutingResult.planes`, `-Dwe.planes.count=false` off) and what `Router.joinPlanes` works from |
| `Options` | the feature switches (phases, vias, slide, smooth, untangle, rescue, narrow and narrowNets, planes, fanout and fanoutFirst, breakout and breakoutBack, ends, branches, giveBack, dogbone and dogboneDepth, escape, teardrops and their sizes, portfolio, raceAll, heat) |
| `Events`, `Progress` | the sinks a routing reports into: snapshots of the routing as it stands, progress per phase |

### `realize`: topology to coordinates

| Class | Role |
|---|---|
| `Relax`, `RelaxKernel` | the rubber band with thickness: each wire pulled taut against discs at the vertices it passes, radii from the wires between; kept per wire while nothing on its gates changed; repair discs after the check (a disc added or widened where the check found copper too near). The kernel is the funnel algorithm with discs for points, kept as two taut strings from the start, one to the last disc met on each side, each free to touch discs of either side (a disc, unlike a point, reaches into the other side's string anywhere along it). It has four rules of its own, each met on a real board: a disc is not dropped while the string that would leave runs through it (`held`, `cuts`, `drops`: the limit on the turn round a disc is an estimate); a disc that shows only behind the one the string is on is not touched (`behind`); a string that still has discs of its own is blocked by a disc of the other string only where it runs through it; and a string hung from a new disc does not go back to an earlier disc of that side. What the wires of a gate keep from a vertex is worked out for the local rules of everything within that distance (`Locals.placeWithin`), not of the vertex alone. A repair disc at a vertex of the wire's own route only widens the wire's disc there, and the wires on the far side of a repaired wire get the disc with it (`cutAll`). An arc held beyond the disc's limit is drawn as it is, up to `HELD_MOST`, not as a chord, and an end straightened into its pad keeps the wire's own extra clearance too (`mergePressedEnds`, `besides`) |
| `Exact` | the drawing measured against the board's own rules with no tolerance: a trace short by a few micrometres pushed off (locally, or as a chain where it is squeezed between one that cannot move and a third), kept only if the layer is no worse; on by default right after each layer's drawing for what is at most 5 um short (`-Dwe.exact.early`, `earlyMost`), and as a last step up to 20 um with `-Dwe.exact` (off) |
| `Terminals` | where a trace leaves its pad: ends pressed against a corner moved to the next edge, ends at via sites |
| `Drc` | the check of the realised geometry: trace to foreign copper, trace to trace, to the edge, to vias; a trace may come four fifths into the routing margin before it objects (`MARGIN_SLACK`) |
| `Smooth` | sharp corners rounded into arcs where the rules leave room |
| `Teardrop` | teardrops on pads and vias, shortened, narrowed or left out where there is no room; pairs made together on short traces |

### Top level

| Class | Role |
|---|---|
| `Router` | the pipeline: `routeBoard` (neck, ways out of arrays, dog-bones, plane vias first, maps, context, raced variants, smoothing and teardrops, fanout, diagnosis, result), `routeOnce` (Phases 1 to 4, realisation, repair, `drop` of violators, settle again, `fillLast`, slide), `realize`, `penalise` (DRC feedback into prices), `redundant` (what to draw), `Key` (how good a routing is: open, violations, vias, copper), `Raced` (what each raced variant gave), `Kept` and `adopt` (a routing carried to another copy of the maps: raced variants, Improve) |
| `RoutingResult` | the result: polylines, nets and layers per wire, vias, teardrops, violations, unrouted, `why` (the `Diagnosis.Open` of each thing left open), `escapes` and `stuck` (the `Escape.Made` and `Escape.Left` of the balls of open connections), `pairs` (the `Pairs.Report` of each differential pair), `wireCap` (traces written narrower than their net: plane stubs), `Stats`, the `Kept` routing to go on from |
| `Parallel` | the thread pool: `run` a batch (results merged in submission order), `firstAccepted` (a heat of tasks that can stop the rest when one is accepted; the race accepts none, so every heat runs to its end), `StopFlag` with a parent, `Stopped` |
| `Settings` | the application's settings file (plain JSON, `settings.json`; unknown keys ignored, missing ones at their defaults), descriptions for the editor, rules detected in a board, the cost parameters it sets by name (`costOverrides`) |
| `Session` | the router on a background thread for a front end: `Session.Job`, events as maps through a queue, cancel |
| `ProgressEstimate` | the time left: a middle figure with its range, from the run's own measured rounds and the time the same run took before (`timings.json`) |
| `Accel` | the start-up self-check: it runs the search's and the relaxation's inner loops (`Kernel`, `RelaxKernel`) once on a tiny board and reports in a `Status` with a message for the front end; it never throws |
| `Version`, `Main` | version and home page; the entry point choosing command line, application or self-test |

### `cli`, `app`, `viz`, `bench`, `util`

- `cli.Cli`: the command line (an option may be shortened to a prefix no other has, and written `--opt=value`); `prepare` (read, apply
  KiCad, rules, notes), `route`, the notes about narrowed nets, planes left
  and unreachable pads (`whyBuried`), and why each open connection or plane
  pad is open (`whyNote`), summed up by what is in the way (`whyNotes`); the
  differential pairs with the rules (`pairsNote`, and `plan.PairFit`'s warning
  where they do not fit between the pads they start among) and one line for
  each after the routing (`pairNote`).
- `app`: the Swing desktop application. `App` (start, look, graphics card),
  `MainWindow` (tool bar, job, timer, dialogs), `RoutingPanel` (the numbers),
  `BoardView` (the board, zoom, pan, selection, live routing), `SettingsDialog`,
  `SelfTest` (drives the window without a person), Swing helpers. The window
  never routes: `Session.Job` does, on its thread.
- `viz.Svg`: an SVG of a result or of a map.
- `bench`: `Run` (the metrics on every board, and the same boards with one
  part of the method switched off at a time: the order by regret, the choice
  of all plans at once, the look-ahead of airwires and closure, the demand
  map, the rip-up),
  `Perf` (performance targets), `DumpRoute` (a routing written as JSON: the
  statistics, every wire's polyline, net and layer, the vias, what is open,
  the violations, and what every raced variant gave), `Perturb` (every board over nine
  perturbations in parallel child JVMs, summarised, and two such sets
  compared), `Generators` (synthetic boards: grids, escape, channel, two-layer SMD).
- `util`: `Rng` (a seeded `java.util.Random` with the few draws the router
  and the synthetic boards need), `Num` (parsing, `%g` and fixed formatting,
  rounding, `floorMod` of doubles), `IntList`.

## 3. The pipeline in detail

`Router.routeBoard`:

0. **Power layers.** A layer the DSN declares `(type power)` is in
   `Board.powerLayers`: it keeps its map, so that vias through it are checked
   and its planes are joined to their pads, but no search runs on it
   (`Board.traces`, asked in `Context`, `Context.decompose` and `Paths.find`).
   `Options.planes` off (`--route-power-layers`) clears the set.
   **Widths.** A trace keeps its class's width but for where it ends on a
   single part, or where a rule of the board says otherwise.
   **Neck.** `Router.neck` necks traces down inside the courtyards of
   fine-pitch parts (needs the KiCad board: courtyards and the minimum
   width), those of the nets that have a pad inside the courtyard only
   (the part's own, or of a part that stands in it; a `Locals.End` for those
   nets): a trace of another net keeps its width there and so does not
   narrow, pass through and widen again.
   **Ends.** `Router.ends` gives each routed net whose trace is wider than
   some of its pads, or cannot leave one at its width for the pads beside
   it, an area round those pads (each grown by the trace's
   width) in which the net is as wide as the narrowest of them: a trace that
   stands out of the pad it ends on takes room beside the pad that no gate
   counts. Only where the trace is a quarter wider than the pad at least
   (`Router.ENDS`), never under the board's trace width, and the rules' own
   minimum widths still hold by place. Where the copper beside a pad stands
   nearer than a trace of its net may come to it with the routing margin
   (`Router.pinched`: a fine-pitch pin at exactly its class's clearance), the
   end is narrower than the pad by twice that, down to the board's minimum
   width (`Router.endWidth`). The area reaches over the foreign copper within
   the trace's width of the pad, as far as the full-width trace keeps from
   it, and on along those parts' rows of pads (`Router.endZone`): where the
   full width begins it is clear of the pins beside the one it left.
   `Options.ends`, `--no-ends`.
   **Ways out.** `Breakout.place` gives each ball of an area array that is
   shut in on its own layer and gets no dog-bone (the second ring at the
   default depth) a stub between the balls outside it: half a step diagonally
   into a channel on its nearest side and straight out to a pitch past the
   outer row, one stub to a channel, by an assignment that serves as many
   balls as can be and turns the stubs towards where their nets go. The round
   at the stub's end (`Pad.stubEnd`) is the ball's end in its net's
   connections. A ball of the outer row gets a stub straight out to the same
   line. It runs first: what follows has more places to choose from
   and keeps clear of the stubs (`Options.breakout`; off, `--no-breakout`).
   After the dog-bones, `Breakout.back` lays ways out on the far layer from
   their vias if asked (`Options.breakoutBack`, off; `--breakout-back`): along the nearer
   edge's direction in the channel either side of the via, a line between two
   columns of vias, one stub to a channel; not for a via whose net has another
   ball of the part or a pad of another part under the array.
   **Dog-bones.** `Dogbone.place` puts vias in the gaps of area arrays for
   their deep balls and their plane balls, each joined to its ball by a stub;
   the via is the ball's end in its net's connections.
   **Plane vias.** `Fanout.before` gives each pad of a plane net its plane
   does not reach a via beside it (or a stub to a via of its net that stands
   in the plane), while the board is empty and nearly every pad has room: the
   via and the stub are pads of the board that is routed, so the traces go
   round them (`Options.fanoutFirst`; off, `--fanout-last`: only step 5).
   **Branches.** `Router.branches` makes a connection for each plane pad that
   `Fanout.before` leaves (no copper of its plane within reach, no place for a
   via): to the nearest copper of its net that is in the plane, a via the
   fanout placed or a dog-bone's, or a pad the plane reaches. They are added
   after the routed nets' connections and routed with them, at the class's
   width and no wider than the pad and the via near those (areas as `ends`
   makes them). `Board.branchNets` names the nets (`Board.routedNets()` for
   the local rules' view); the final fanout leaves a pad with a branch alone;
   `Stats.branched` says which were joined (`Options.branches`,
   `--no-branches`).
1. **Reach.** Only with `Options.narrowNets` (`--narrow-nets`; off):
   `Router.reach` builds the layers, finds pads no trace can reach
   at their class's width, and narrows those nets all along, step by step
   down to the board's minimum (`Rules.netDrawn`), rebuilding the maps each
   step. Without it such a pad is left, and reported as one no trace can
   reach.
2. **Decompose.** `Context.decompose`: pads of one net that touch are one
   piece of copper; a minimum spanning tree over the pieces gives the
   connections; pads with no legal exit on any layer that takes traces are
   "buried". Within a piece the connection ends on a pad a trace reaches by
   itself: not on one that lies under another pad of its net, nor on one no
   trace gets away from (`Context.shutIn`: fewer than 64 triangles reached
   through gaps with room on the empty map).
3. **Race.** `routePortfolio`: up to eight variants (`Router.VARIANTS`:
   search weighting and price growth), in heats of `Options.heat`
   (`--heat`, four unless told otherwise), each `routeOnce` on its own `Context.copy()`; the
   variants are factors on the given search weighting and price growth.
   Every heat runs to its end; after the first heat in which a variant
   connects everything, no more are raced (`Options.raceAll`: all of them).
   The best of all raced by `Router.Key` (open, violations, vias, copper)
   is kept: the parent adopts its routing (`adopt`) through the `Kept`
   snapshot and the map log. What each variant gave is in `Stats.race`.
4. **One pass** (`routeOnce`):
   - Phase 1: `Candidates.generateAll` (K ways per connection on the empty
     map, each layer searched), `Select.select` (one per connection, all at
     once).
   - Phase 2: `Commit.commitAll` in regret order.
   - Phase 3: `Ripup.negotiate`: raise the price of over-full gates, rip the
     wires on them and the blockers of open connections (the relaxed search
     names them), reroute through `Candidates.routeBatch` and `Paths.place`,
     keep the best state, stop on a stall.
   - Phase 4: `Ripup.settle`: `legalise` (nothing over capacity), then
     `refine` and `fill` alternating, `untangle`, `unvia` (a connection
     rerouted with fewer vias, the wires in its way moved; kept if nothing is
     lost and the copper grows by less than `unviaTrade` via worths per via,
     else undone exactly), and `replan` of vias (three times at most), each
     followed by `refine` and `fill`. Last, `rescue`: for each connection
     still open, shortest first, the wires on its cheapest way through full
     gates (or across it) are lifted, it is placed with room, and they are put
     back where they fit; kept if it is in, nothing else is open for it and no
     gate is newly over-full, else undone exactly. Where it has room and its
     via is refused, a second try also lifts the wires beside the via and the
     owners of the vias at the corners of the place (`Context.Refusal`). If
     it still has no way, a last try lifts the connections whose vias stand at
     the ends of the gates without room (`Ripup.viasAtEnds`): a gate at a via
     has its room less what the via keeps, so it can be empty and too narrow.
     (It comes last: earlier it takes room `untangle`, `unvia` and `replan`
     use.)
   - Geometry: `Router.realize` per layer in threads; DRC feedback
     (`penalise` lowers capacities and raises history at the violation,
     then up to five rounds of rip-up and `legalise`), up to `drcRounds`
     times; what still violates is dropped (`Router.drop`, which notes the
     rule in `Context.broke`). If the repair disturbed anything, a settle
     again, three tries at most: a try the check passes is taken; from one
     it objects to, what breaks a rule is dropped, and the try that leaves
     fewest open is taken if that is fewer than before the settle (the
     connections that broke a rule are held out of the next try). Then a gate
     that `penalise` narrowed gets the room back that its width gives it
     (`Router.giveBack`, `Context.narrowed`): the last fill keeps only what is
     drawn clean, so it needs no closed gates. Then the
     last fill (`Router.fillLast`): taking out what breaks a rule leaves
     room, so every open connection that fits with no gate over capacity is
     placed (`Ripup.fill`; one in `Context.broke` is left alone), the board
     is drawn, and a placed one whose trace the check names is taken out
     again; kept if fewer are open. If the check names traces that were
     there before, all of it is undone and they go in one at a time, each
     kept only if the drawing with it is clean. Then `Slide.slide`, and the
     last fill once more: a via that has moved leaves room where it stood.
   **The way out of an area array** (`Escape.make`, from `Router.escape`,
   after the diagnosis of the open connections and the routing kept for going
   on from): a connection is drawn whole or not at all, so a ball whose
   connection fails anywhere has no trace, and getting out from between the
   balls is the hardest part of finishing a board by hand. Each ball of an
   area array (or its dog-bone's via) that an open connection ends on, and
   that no trace leaves the array from yet, gets a trace to a via outside
   the array (its balls' hull, a pitch wider): the cheapest way through gaps
   with room only, to the nearest place where a via fits on every layer, of
   places about as near the one towards the connection's other end. It is a
   connection of its own (`Connection.escapeOf`), one piece ending on the via
   made for it; the open connection stays open in every count. The board is
   drawn again with the escapes in; one whose trace the check names is taken
   out and the rest made afresh until the drawing is as clean as it was (the
   place is barred, not the ball: it is tried at its next place, three at
   most). A ball with no way out through gaps with room is tried once more
   with the wires on the full gates of its cheapest way lifted
   (`Escape.giving`); they are placed again afterwards, and it stands only if
   all of them are back and nothing else is open or over-full.
   `redundant` leaves the escape's via alone (it is where routing by hand
   starts, not a dead end). `Options.escape`, `--no-escape`.
   **The plane nets' groups** (`Router.joinPlanes`, at the end of each
   variant; `-Dwe.planes.join`, `Options.planeJoin`, on by default): a pad of
   a plane net counts as joined once it has its via or lies in its pour, yet
   other nets' traces through a pour on a routed layer can cut it in pieces.
   Joins wait from the start (`Context.joins`: the spanning tree over each
   such net's pads and vias and each pad's three nearest, their wire ids set
   aside by `reserve`). `Planes.count` gives the groups; the waiting joins
   that bridge two groups (`Router.wanted`) are made connections
   (`Context.activate`) and placed by the last fill, one with no way gets one
   from `Ripup.rescue` if the board then draws clean (`joinRescue`); counted
   again, six rounds at most. A join with no place stays open and is in the
   count of connections.
5. **What to draw, smoothing, teardrops.** `redundant` chooses what to draw
   of each net (see step 8); then per layer `Smooth.smooth` rounds the corners
   within the rules and `Teardrop.teardrops` adds the teardrops.
6. **Fanout** (`Fanout.fanout`): vias from pads to their plane once more, among
   the traces, for the pads that found no place before the routing. A pad beside
   a via of its net that stands in the plane already (a dog-bone, a fanout via)
   is joined to that one.
7. **Diagnosis** (`Diagnosis.connections`, made before the escapes of step 4
   go in, and `Fanout`'s for the plane pads it leaves): why each open thing
   is open and what is in its way. For a pad
   that had no place on the empty board, what refused it there stands (the
   board's doing), not what the traces added. It works on the states as the
   routing left them and leaves them so (a connection with room is put in and
   taken out again, `Context.record` and `undo`); the traces and the routing
   kept for going on from are taken before it.
   The report on the differential pairs is made here too (`Pairs.report`),
   from the traces as drawn, their layers, the vias kept and what is open. The
   pairs are known from the nets' names when the board is read (`Pair.named`
   in `Dsn`, their rules in `Kicad.pairs`); no step before this one looks at
   them, so the two nets of a pair are routed as any two nets are.
8. **Result.** `redundant` chose what to draw of each net (a tree over
   pads and vias, shortest wires first; a dog-bone's ball, stub and via are one
   piece, and its via is no dead end; so are a ball, its way out and its end); a dog-bone of a routed net that no trace
   ends at is left off, the stubs of the others, of the ways out and of the plane vias are written as traces; `RoutingResult` with `Stats`, the diagnosis (`why`), the pairs' report (`pairs`) and the
   `Kept` routing.

**Going on from a routing** (`Args.resume`): the maps are built
afresh, the kept routing put on them exactly, and everything from Phase 3 on
runs again. The result is kept only if it is better by `Key`.

## 4. The data a connection lives in

- A **connection** is a wire from pad to pad on one layer, or a parent with
  **pieces**, each a wire from pad or via to via or pad, and **sites**, the
  vias it has pieces on. Ripping any piece rips the whole.
- A **wire** is a sequence of `Step`s: the gates it crosses, in which triangle,
  cutting which corner, at which slot in the gate's order. `TopoState` holds
  the orders and keeps one rule that makes the set of wires planar: at every
  corner of every triangle, the wires that cut the corner are the first on
  both of its gates counted from that corner, the same wires in the same
  order, and every wire on a gate cuts one of the two corners at its ends
  (`TopoState.checkInvariants`).
- A **via** is a `Site`: a tiny triangular hole at the same point on every
  layer (`Sites.SITE_RADIUS`), dormant or owned by a net with a keep-off.
  Creating, flipping, moving and deleting are logged (`PlanarMap.siteLog`) so
  that a snapshot restores the map and a variant's sites travel to the parent.
- **Prices**: per gate, the capacity (lowered by DRC feedback), the history
  (`TopoState.hist`), and the present-congestion factor in `CostParams`.
- **Weight and load**: a connection's weight (`Connection.weight`) is the room
  of its class in traces of the board's narrowest net, and a gate's capacity is
  counted in the same unit. What a wire adds to a gate's load is its weight,
  except where local rules make nets narrower than their class (the neck
  inside a ball field): there it adds what its trace takes at that gate
  (`PlanarMap.on`, from `Locals.View.shares`). The search, the loads of
  `TopoState` and every test of room use that; the Phase 1 estimates (the
  demand map, `Select`) keep the whole weight.
- **Copper** (`Context.wireCopper`): a wire's length through the middles of
  its gates, a stretch beside its own net's wire counted at `Kernel.RIDE`
  (5 %). Refinement, untangle, unvia, replan and the routing's key compare this.

## 5. Threads and determinism

All work that runs in parallel (the raced variants, the building of the
layers' maps, the searches of a batch, the placing of the first plans, the
layers of a drawing and of the finishing) runs on the threads of one pool
(`Parallel`).
The rules, kept by every use:

- **A worker never decides the order of anything.** Batch results are merged
  in submission order; a heat's variants all run to their end and the best
  is chosen by `Key`, ties by variant order, whatever finishes first. How many variants are raced is a setting (8
  by default), not the machine's cores: the workers decide how many of a heat run at once. The same input and
  settings give the same result with 1 or 8 workers (`plan.PlanTest` checks it for the planning phases,
  `RouterTest.theRaceIsTheSameWithAnyNumberOfWorkers` for the race).
- **A worker routes on its own copy.** `Context.copy` copies every layer's
  map, state and barrier, the connections, the unrouted set and the
  parameters; the board, options, `Legal` and the cache of `Ripup.alone` are
  shared read-only (or synchronized). A search changes its map (transitions
  brought up to date, caches), so even a read-only task gets a copy.
- **Stopping changes nothing but when.** `Parallel.StopFlag` is looked at
  where progress is reported; a stopped run throws `Parallel.Stopped` and the
  caller keeps what it had. No decision depends on elapsed time.
- **Ties are broken by something named.** Where equals have to be ordered
  (connections to reroute, gates near a violation, vias to take back), the
  order is by an id or a sorted set, never by a hash table's iteration. Sets
  whose order matters are `LinkedHashSet` (insertion order) or `TreeSet`.
  Floating point is Java's own (`Math.sqrt`, `Math.atan2`, plain sums), so a
  result is the same on any JVM and any machine with the same number of
  raced variants (`--portfolio`).

## 6. Where to add things

- **A new pass in settle** (a tidy-up over the finished topology): a static
  method in `Ripup`, called from `settle`, built on `Context.lift`, the
  searches of `Paths.find`, `Context.commit`, and `Context.record`/`undo` for
  an exact rollback; judge by `Context.wireCopper` plus vias at
  `Ripup.viaWorth`. `untangle` is the model. Verify the rollback with
  `Ripup.checkUndo`.
- **Something new the router puts down by itself** (as plane vias and
  dog-bones are): give it a `Diagnosis.Kind` whose `own()` is true and name it
  where it enters `Room` (`Thing.from`) and the map (`Diagnosis.of` for a pad),
  so that what it stands in the way of can say so.
- **A new cost**: in-search costs go into `Kernel.astar` through
  `CostParams` (keep the estimate admissible: it may never say more than the way on will cost, or the search stops being exact); whole-path costs
  into `Candidates`' scoring.
- **A new setting**: a field in `Settings` with a `Description` (group, label,
  tip) and its name in `Settings.NAMES` (the keys of the file, in the order they are
  written); carry it into `Options` or `CostParams` in
  `Session.work` and `Cli`.
- **A new CLI option**: `Cli.parse` (the option table, `HELP`, the cases) and
  `Cli.Args`.
- **A new event for a front end**: `plan.Events`, documented in `Session`'s
  Javadoc; the application reads them in `MainWindow`.
