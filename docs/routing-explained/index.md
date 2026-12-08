---
menu:
  title: How it routes
  sort: 30
---
# How the router routes, step by step

This explains what the router does to a board, in the order it does it, with pictures. The pictures were made by
running the router's own code on small test boards (the programs are in the repository's `tools/pictures/`). The rules on all of them are the
built-in defaults: trace 0.2 mm, clearance 0.2 mm, so one "pitch" (trace plus clearance) is 0.4 mm.

[The architecture](../architecture/index.md) lists every class and step in full; this document is for understanding the ideas. It is written
to be extended: the negotiation and the settle are only sketched so far.

## 1. The idea in one paragraph

The router does not draw traces while it routes. It first decides only the **topology**: which way round each
obstacle every trace goes, and in what order traces lie beside each other in each narrow place. A topology like
that can be changed cheaply (taking a trace out and putting it back elsewhere costs almost nothing), and it can
never contain two traces that cross. Only at the end are the traces given coordinates, by pulling each one taut
like a rubber band. Whether everything fits is judged during routing by **counting**: each narrow place has a
capacity, the number of traces that fit through it. The drawing at the end is the real test of that count.

## 2. The whole pipeline

![The pipeline](pipeline.svg)

Steps 1 to 3 run once. Step 4 runs eight times, in parallel, with slightly different settings; the best result
is kept. Step 5 runs once on the kept result.

## 3. Preparing the board

Before any routing, `Router.routeBoard`:

- **Settles the widths.** A net keeps its class's width, except inside the courtyard of a fine-pitch part it
  ends on (`neck`) and close to a pad narrower than the trace (`ends`).
- **Sorts the copper zones** (`plan.Pours`). A zone on a power layer is a plane. A zone on a signal layer is
  either an island of its net (treated as a pad of that net) or a flood that is ignored.
- **Puts down copper of its own**, which from then on is treated exactly like pads of the board:
  - *ways out* of a BGA for the balls of its outer rings (`Breakout`),
  - *dog-bones*: a via in a gap of the BGA for each deep ball and each plane ball (`Dogbone`),
  - *plane vias*: a via beside each pad of a plane net that the plane does not reach (`Fanout.before`).
- **Adds branches**: a connection to the plane's copper for each plane pad that got no via.

## 4. The map

Each layer gets a map of where traces may go (`topo.PlanarMap`, built by `geom.Inflate` and
`geom.Triangulate`).

![The map of one layer](map.svg)

**What goes in.** Every pad on the layer, every via, everything the router put down in step 3, fixed traces,
keepouts and text on copper. Routed traces are never part of the map.

**Growing the copper.** Each piece of copper is grown by the clearance plus half the narrowest trace (0.3 mm
here; the grey areas). After that, a trace can be treated as a line of zero width: a centre line that stays
outside every grey area keeps its clearance. The board edge is pulled in the same way, by the edge clearance
plus half a trace. A pad or class that asks for more clearance is grown by more.

**Corners of a pad.** A pad is a polygon, and its corners are the map's points on that pad:

- a round pad is a 16-sided polygon drawn just outside the circle (the middle pads);
- a rectangle grows into an octagon: each sharp corner is cut off by a short flat side (the left pad), so the
  grown shape still contains the true rounded offset;
- a side longer than two pitches (0.8 mm here) gets extra points along it, at equal spacing (the middle of the
  left pad's top and bottom, and every 0.8 mm along the board edge). Without them a pad facing a long wall would
  only "see" the wall's far corners.

**Merging.** Pads whose grown shapes overlap become one obstacle with no gap between them, since no trace fits
there (the two small pads on the right).

**Triangles.** The free space (light blue) is cut into triangles (a constrained Delaunay triangulation). Every
corner of every triangle lies on a grown outline or on the board edge; no point is added in open space. The
triangles cover the free space exactly once, with no overlap and no gaps. The inside of a grey area is a hole.

**Three kinds of edge.**

- A **gate** (blue) goes from one piece of copper to another, across free space. Any trace may cross it. Since
  both its ends lie on copper, every gate is a real narrow place between two obstacles.
- A **pad edge** (red) is a side of a grown pad. Only a trace of that pad's net crosses it, and only to end on the
  pad. Each pad edge has a window: the part a trace may leave from without cutting into a neighbour. A pad edge
  with no window becomes a wall.
- A **wall** (black) is never crossed: the board edge, keepouts, fixed traces.

## 5. Capacity: how many traces fit through a gate

![Gate capacities and two wires](route.svg)

**Width.** A gate's width is the smallest of its own length and the distance from each of its ends to the copper
at the other end (`geom.Capacity`). That is an estimate: it looks only at the two ends of the gate.

**Capacity** is `width / pitch + 1`: room for that many centre lines a pitch apart. The "+1" is there because one
centre line needs no width at all. The numbers in the pictures are rounded down. The router keeps the value
unrounded (`TopoState.cap`), so that wider traces, which count for a fraction more, add up exactly.

Example: the two round pads in the middle are about 0.48 mm apart once grown, so the gates between them have
capacity `0.48 / 0.4 + 1 = 2.2`: two traces.

**What a trace counts for.** A trace of the board's narrowest class counts 1. A wider one counts
`1 + 2 × (extra width + extra clearance) / pitch` (`Context`), so a 0.4 mm trace counts 1.5 here. Traces of one
net side by side count once, since they owe each other no clearance.

**Capacity changes during routing.** A via at a gate's end takes room from it (section 8). Custom rules (a neck
inside a BGA) change what a trace counts for there. After a failed drawing, the repair can lower a gate's
capacity where a violation was found.

**What capacity does not check.** It checks each gate on its own. "Every gate within capacity" does not
guarantee that the traces can be drawn: room taken at a point that no gate measures is not counted.
`notes/08-drawing.md` shows where that goes wrong.

## 6. Connections

Each net is turned into two-point **connections** (`Context.decompose`): pads that touch count as one piece of
copper, and a minimum spanning tree over the pieces gives the connections. A net of five pads gives four
connections. From here on the router routes connections, not nets.

## 7. A wire, and the search that finds it

A routed connection on one layer is a **wire**: the list of gates it crosses and, at each gate, its place among
the wires already there. It has no coordinates.

**Why wires cannot cross.** A wire that passes through a triangle enters by one edge and leaves by another, so it
cuts off one corner of that triangle. Along each edge, the wires that cut one corner come first, nested, then
those that cut the other.

![How wires share a triangle](corners.svg)

A new wire keeps its rank among the wires that cut the same corner, from one edge of the triangle to the next.
If that holds in every triangle, no two wires cross anywhere. Taking a wire out leaves the order of the others
as it was, which is why rip-up is cheap.

**The search** (`topo.Kernel`, A\*) walks from triangle to triangle. Its state is "just crossed gate *e*, at slot
*p*". It starts on every pad edge of the source pad and ends on crossing a pad edge of the target. Each step
crosses one of the two other sides of the current triangle, which means choosing the corner it cuts. The rule
above decides which slot on the next gate that gives. So the search can only produce wires that cross nothing.

**What a step costs:**

- the length (a twentieth of it beside copper of the wire's own net: running alongside costs almost nothing);
- if the gate would be over capacity: the present price times how far over;
- the gate's history price (it grows every negotiation round the gate is over-full);
- any extra penalty a phase puts on a gate.

In the second picture, wire A (green) was searched on the empty map. Wire B (purple) was searched with A in
place. A runs from pad to pad, so B cannot cross it and has to go round one end of A. The dashed lines only
sketch each wire through the middle of its slot on each gate (shaded): the real trace is drawn at the end
(section 10).

## 8. Vias

A via enters the map as a **site**: a hole 2 µm across, cut into every layer's map at the same point
(`topo.Sites`). Its three sides are pad edges owned by the via, so to its own net a via is just another pad.

![A via entering the map](via.svg)

1. **The triangle is split in six** round the hole. Each old corner gets two spokes to the hole (drawn as one).
   The wires that passed through the triangle are carried over without any search: the site is placed in the
   part of the triangle no wire has cut off, so each wire now simply also crosses the spokes at the corner it
   cuts.
2. **Edges are flipped until the triangulation is Delaunay again** (`legalise`). The triangle a via lands in is
   usually long and thin, and its first spokes run to far corners. After the flips the via has a spoke to every
   point that is really its neighbour (11 here). Without this step traces in the next triangle ran straight
   through vias, because no gate knew the via was there.
3. **It is made a via of its net.** Every foreign trace keeps its **keep-off** from the via: via radius plus
   clearance plus half a trace (0.61 mm here). A spoke's capacity becomes `(width − keep-off) / pitch + 1`. The
   spokes to the left pad's corners are 0.63 mm wide, which leaves capacity 1.04: one trace between the via and
   the pad. Wire A crosses one of them.

A via may only stay if no spoke on any layer is over capacity (`Sites.fits`). A trace may over-fill a gate for
the negotiation to sort out; a via may not.

### Where vias go

The search decides, by the cost of the whole route (`plan.Paths.find`):

1. The route is a chain of searches, one per layer. The first starts at the source pad on each layer.
2. In every triangle a search reached, five points are tried as places to change layer: the centre of the
   triangle, its centroid, and one towards each corner (`Kernel.viaPoints`). A point is kept if a via is legal
   there (clear of fixed copper on every layer, outside via keepouts), if it has room among the wires that cut
   the triangle's corners (`roomy`), if it keeps its distance from other vias, and if it could still give a
   cheaper route than the best found so far.
3. The search on the next layer starts from all kept points at once, each at its cost so far plus the price of
   a via. It may also go on from a pad of its net that is on both layers, for nothing.
4. This repeats for up to four layer changes. The cheapest arrival wins; the via is where that route changed
   layer.

**A via is dear.** It costs 170 × the board's median pad pitch in the same units as length: on a board with a
0.5 mm pitch, as much as 85 mm of trace. The price of crossing an over-full gate is capped at 100 × the pitch, so
one via costs more than any single over-full gate. That is on purpose: a connection should stay on its layer
while the negotiation sorts that layer out. So a connection changes layer when it cannot reach its target on one
layer, when the way round is longer than the via's price, or when in the negotiation its route crosses enough
full gates.

**After the search:** if a planned via turns out not to fit when it is put in, everything is undone and the route
is planned again without that point (up to eight times). The settle later takes vias out where a trace would do
(`replan`, `unvia`), and `Slide` moves vias to where the traces run straighter.

**Vias that are not sites.** Dog-bones, plane vias and the board's own vias are pads in the map from the start.
They never move or give way (Todo T10).

**What the via price does not see.** It is the same everywhere: a via in the middle of a BGA's channels costs the
search what one in open space costs. The room it takes from the gates round it, which later connections need, is
not in the price.

## 9. The phases of one variant

All of these use the search of section 7, with different prices. One variant, from the empty map to the
traces it hands to the race:

```plantuml title="One variant: the phases of section 9, then the drawing and repair of section 10."
start
:Candidates: six routes for every connection,
each searched on the empty map;
:Selection: one candidate per connection,
chosen for all together;
:Commit: put in one by one,
those that lose most by waiting first;
repeat
  :prices of over-full gates go up;
  :rip the wires on over-full gates
  and those in the way of open connections;
  :search them again;
repeat while (something open or over-full, and a better key in the last 8 rounds?) is (yes) not (no)
:restore the best state;
:Settle: legalise, then fill, refine, untangle,
unvia, replan, rescue (each kept only if better);
:Draw each wire, check against the rules;
:Repair what breaks a rule;
stop
```

![The negotiation round by round, and one variant's open count by stage](negotiation.svg)

### 9.1 Candidates, selection and commit (Phases 1 and 2)

1. **Candidates** (`Candidates.generateAll`): several different routes for every connection (six by default),
   each searched on the empty map. They are scored by length and by how much they get in others' way: the
   airwires they cross, the pads they cut off, the demand of other connections for the same gates.
2. **Selection** (`Select`): one candidate per connection, chosen for all connections together, so that the
   chosen routes conflict as little as possible.
3. **Commit** (`Commit`): they are put in one by one, those that would lose most by waiting first. Each takes
   its chosen route if that still fits with the earlier ones in place; otherwise it is searched again near that
   route, and then anywhere, as wire B was in section 7.

On the mainboard this leaves about 175 connections open a variant and more than 5000 gates over-full: most
connections took the way that was best for them alone.

### 9.2 Negotiate (Phase 3, `Ripup.negotiate`)

A wire may cross a full gate, at a price. Each round:

1. **Prices go up.** The price of crossing an over-full gate (per unit it is over) is multiplied by 1.5, up to a
   cap (100 × the median pad pitch). Each over-full gate's history price grows by how far over it is. The present price reaches its cap
   after about a dozen rounds; after that only the history keeps growing.
2. **Wires are ripped:** every wire on every over-full gate, and for each open connection, the wires that stand
   in its cheapest way if it may cross them (a search that allows crossings at a price names them). A connection
   through vias is ripped whole.
3. **They are searched again** with the new prices, one by one: those that were open before first, then those
   that failed most often, then the shortest.

The state is scored by a **key**: open connections plus how far over all over-full gates are, together. The
best state so far is kept as a snapshot. The negotiation stops when every connection is in and no gate is
over-full; or after 8 rounds without a better key (3 once no gate is over-full); or after 100 rounds. At the end
the best state is restored.

**What it does on the mainboard** (the chart above): the key falls from about 10 000 to about 500 in ten rounds,
then swings between about 300 and 700. It never reaches a state with no gate over-full; it stops on the
8-round limit after 19 to 42 rounds, and the round that happened to be best is kept. Each round rips every wire on
several hundred over-full gates, so each round reshuffles a large part of the board.

### 9.3 Settle (Phase 4, `Ripup.settle`)

The settle turns the negotiation's best state into a legal one and then improves it. Every step except the first
is a try that is kept only if it is better, and otherwise undone exactly, so the settle never makes things worse.

1. **Legalise:** while any gate is over-full, rip the connection that sits on the most over-full gates.
2. **Fill:** put in every open connection that fits with no gate over capacity, shortest first, and repeat while
   any goes in (a new via can be a new place for another to change layer).
3. **Refine:** take each connection without vias out and put it back by its cheapest legal route, if that uses
   less copper. Refine and fill alternate while fill places anything.
4. **Untangle:** for the longest detours, the wires that force them are taken out with them; the detour is put in
   by its short way and the wires are put back where they now fit.
5. **Unvia:** for connections with vias, the wires that force a via are moved in the same way, if that saves vias
   for a small price in copper.
6. **Replan:** each connection through vias is planned again as a whole, with the board as it is now (three
   times at most).
7. **Rescue:** for each open connection, shortest first, the wires (and if needed the vias) on its cheapest way
   are lifted, it is put in, and they are put back where they fit.
8. If replanning has left a gate over-full, legalise once more.

On the mainboard the settle takes the negotiation's best (61 open, 189 gates over-full, variant 0 in the chart)
to 28 open and none over-full: it does a large part of the work.

The drawing that follows (section 10) is where that variant went from 28 open to 41. The repair runs short
negotiations of five rounds each; they start from a nearly legal state and get worse every round, so what they
keep is their starting point.

## 10. Drawing the traces

![Two wires drawn as traces](relax.svg)

Each wire is drawn **on its own**, like a rubber band pulled tight inside its own corridor of triangles
(`realize.Relax`):

- At every corner of the triangles a wire crosses there is a **disc**. Its radius is the spacing of the wires that
  lie between this wire and that corner: 0.4 mm per wire here; wires of the same net count nothing. The radius
  follows from the gate order alone.
- The trace is the shortest line through the corridor that stays outside those discs: straight runs between them
  and arcs round them.
- In the picture, purple lies nearer the round pad on the gates they share, so it is pulled against the pad's
  corner itself (radius 0). Green has purple between it and that corner, so it is pulled against a disc of
  0.4 mm there (dashed). Green ends up exactly one spacing outside purple, without the two ever being compared.
- A via is one disc at its centre. Each trace leaves its pad through the window of the pad edge it crossed.

Then the **check** (`realize.Drc`) measures the drawn traces against each other, the pads, other copper, the vias
and the board edge.

**Repair.** Where two traces come out too close, each is given the discs the other is pulled against at that
spot, and the layer is drawn again, up to four times; the best round is kept. If violations remain, the router
narrows the gates near them, rips the wires there, re-legalises and draws again. What still breaks a rule is
taken out and left open. Afterwards anything open that now fits and draws clean is put in, and vias are slid to
straighten the traces.

!i **A known limit.** A wire only gets discs at the corners of its own triangles. When a neighbour bends round a
!i corner outside them, the drawing does not know, and the traces come out too close; the repair then has to
!i undo it, and what it cannot undo is left open.

## 11. The race

`Router.routePortfolio` runs the whole of section 9 and 10 eight times, as **variants** that differ only in two
numbers: how strongly the search heads for its target, and how fast prices grow. Each runs on its own copy of
the maps. The best result by `Key` (fewest open, then fewest violations, vias, copper) is kept. Variants run in
heats (four at a time unless `--heat` says otherwise); after a heat in which a variant connects everything, no
more are run.

!v **Deterministic.** The result does not depend on the number of threads or the speed of the machine: nothing
!v is decided by which variant finishes first, and nothing is cut off by time. The same board and settings give
!v the same session file.

## 12. Finishing

On the kept result:

- **Diagnosis**: why each open connection is open, and what is in its way.
- **Escape**: a trace out of the BGA, to a via, for each ball whose connection is open, so it can be finished by
  hand.
- **What to draw** of each net (`redundant`), corners rounded (`Smooth`), teardrops.
- **Stitch**: more vias where a trace wider than its via changes layer.
- **Fanout**: plane vias among the traces for the plane pads that found no place on the empty board.
- The report on differential pairs, and the session file (SES) is written.

## 13. Differential pairs

!i Routing a pair as a pair is being tried and is off by default (`-Dwe.pairs=true`, [the
!i switches](../switches/routing/index.md#differential-pairs-as-pairs-pairs) of the pairs). Without it, each net of a pair is
!i routed by itself, and the report says how far apart the two came.

The two nets of a differential pair must run side by side at a fixed gap, change layer together, and end
up the same length. Routed one by one, each net takes its own way. So the router routes a pair as one net,
and only after the routing makes two traces of it.

```plantuml title="A pair from the board to its two traces: before, during and after the routing."
start
:Join: each pair becomes one wide net,
as wide as its two traces and the gap;
:Ends: at each end of the pair, a place
where the wide trace starts;
:Route the board, the wide nets among the others
(sections 4 to 11);
:Split: the two traces drawn inside
the wide trace and its vias;
:Check the pair's copper against
all other copper, by the rules where it is;
:Tune the skew: a meander on the shorter trace;
:Report each pair: how it was laid, or why not;
stop
```

**One wide net.** Before the routing, each pair becomes one net whose trace is as wide as the pair: two
traces and the gap between them (on the omnibone mainboard 0.205 + 0.204 + 0.205 = 0.614 mm). Where it
changes layer it takes one via as large as the pair's two vias side by side. The router knows nothing more
of it: the map, the search, the negotiation and the drawing route it as any wide net, except that where a
pair and a single net compete for room, the pair wins.

**Its ends.** Where the two pads of an end lie side by side, the wide trace starts in front of them. Where
they do not (a pin between them, two balls of a grid), each net gets a short lead of its own from its pad to
a place where the two meet. Where no such place is found, or a net has more than two pads, the pair starts
at a **port** in front of the part, and the pads are routed to the port as nets of their own. Each end faces
one way or the other across the line through its pads, both ends chosen together, so that the positive net
leaves one end on the left and arrives at the other on the right: the two traces never cross.

**The split.** After the routing, the wide trace's centre line gives the two traces: each half the pair's
pitch to one side of it, round every bend. At an end they run on to their own pads. At a via the pair gets
two vias side by side across the line, and where the route turns there, the trace on the outside of the
turn bends round the other net's via. Everything drawn lies inside the copper the wide trace and its via
were routed with, so it keeps the clearances they kept from everything else.

![A pair as routed and as drawn, to scale: the grey wide trace and via of the routing, the red and blue traces of the pair drawn inside them, changing layer through two vias side by side.](pair-split.svg)

**The last check, and the skew.** Before a pair is kept, its two traces, their leads and vias are measured
as they will be written against all other copper, by the rules that hold where each piece is (the custom
rules as well as the net classes). A pair that breaks one is left open, and the report says where. Then the
shorter trace of a pair whose two lengths differ by more than the skew allows gets a meander of round bumps
where there is room beside it, the lengths measured as KiCad measures them.

**When a pair cannot be laid.** The report gives the reason: its pads not side by side and no place to meet,
the two traces crossing at an end, no room for the wide trace, a rule broken. A pair short enough not to need
coupling (its pads within 5 mm) is routed as two nets with a warning. Longer ones are left open, unless
switches say otherwise: `pairs.loose` routes them as two nets as well, and `pairs.again` routes the board once
more with the pairs that stayed open as two nets each, and keeps whichever routing leaves fewer open. Where
the custom rules let a pair be narrower inside a rule area (a neck-down at a part's pins), `pairs.neck` routes
and draws it narrower there ([the switch](../switches/routing/index.md#we-pairs-neck)).
