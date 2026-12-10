---
menu:
  title: Routing
  sort: 40
---
# Routing: the search, the negotiation and the settle

[All switches](../index.md)

Each variant of the race routes the whole board in four phases ([how the router routes](../../routing-explained/index.md), section 9): candidates
and selection, commit, negotiate (over-full gates priced up round by round, their wires ripped and searched
again), settle (no gate over capacity, then refine, fill, untangle, unvia, replan, rescue). Most switches here
are experiments of to-do item T1, results that jump between runs: all measured, none kept. They are listed so
that a later change can be measured against them again.

| Switch | Default | Status | What it does |
|---|---|---|---|
| <a id="we-neg-stall"></a>`we.neg.stall` | 8 | default | The main negotiation stops after this many rounds without a better state. 40, with `t1.cap=1000`: PocketBeagle settled a quarter fewer open, the mainboard no gain and 2.5 to 4 times slower. `plan.Ripup`. |
| <a id="we-neg-longfirst"></a>`we.neg.longFirst` | off | out | The main negotiation reroutes the longer connections first. PocketBeagle 172 open over three seeds against 153. |
| `we.holesApart` | on | default | A via's hole keeps the hole-to-hole distance from the holes of other nets' vias, where their rings are so narrow that the copper's clearance does not ([see below](#we-holesapart)). |
| <a id="we-t9-ownvias"></a>`we.t9.ownVias` | on | default | A plan's new vias keep the hole-to-hole distance between each other (a route went down and up again with its two vias 0.176 mm apart, the holes overlapping). `plan.Context`. |
| `we.pairs` | off | candidate | Differential pairs are routed as pairs: each pair as one wide trace, laid afterwards as its two traces at the gap. See below. |
| <a id="we-pairs-loose"></a>`we.pairs.loose` | off | knob | With `pairs`: a pair that cannot be routed as one (its pads not side by side at both ends) is routed as two nets by themselves instead of being left open. |
| `we.pairs.short` | 5 | default | With `pairs`: a pair that cannot be laid as one, all of whose pads lie within this many mm of each other, is routed as two loose nets with a warning instead of being left open (0: never). See below. |
| <a id="we-pairs-fan"></a>`we.pairs.fan` | on | knob | With `pairs`: an end whose pads are not side by side with a clear way out is fanned in (see below); off, such a pair is left out. |
| <a id="we-pairs-ports"></a>`we.pairs.ports` | on | knob | With `pairs`: an end that no straight way out or fan-in serves, or with more pads of the pair's nets near it, starts at a port (see below); off, such a pair is left out. |
| <a id="we-pairs-portreach"></a>`we.pairs.portReach` | 8 | knob | With `pairs`: mm past an end's pads a port is looked for. |
| <a id="we-pairs-tune"></a>`we.pairs.tune` | on | knob | With `pairs`: the shorter trace of a pair over its skew limit is lengthened by a meander (see below). |
| <a id="we-pairs-tune-high"></a>`we.pairs.tune.high` | 1.0 | knob | With `pairs.tune`: mm, the highest bump of a meander. |
| `we.pairs.tune.round` | on | default | With `pairs.tune`: a meander's corners are quarter circles, its tops and turns half circles ([see below](#we-pairs-tune-round)); off: square bumps. |
| `we.pairs.swap` | off | knob | With `pairs`: where it lets a pair's two ends face each other better, P and N change places at a connector's end (a part J, P, X, CN or CON and a number, its two pins near each other). The routing cannot change the netlist: P's trace ends on the connector's N pin, and the pair's report says to swap them there. |
| `we.pairs.startTurn` | -0.5 | knob | With `pairs`: a route that leaves its end within this (a cosine; -0.5 is 120 degrees) of the end's facing and swings back behind the pads more than a pitch beyond them goes round the end, not across it ([see below](#we-pairs-startturn)). |
| `we.pairs.wayOn` | on | default | With `pairs`: a fanned-in pair does not meet at a place shut in by gaps the pair cannot pass ([see below](#we-pairs-wayon)). |
| `we.pairs.turn` | off | candidate | With `pairs`: a trial. Where a fanned-in end's pads stand in the other order than the pair asks there, one lead goes round the other net's pad ([see below](#we-pairs-turn)). |
| `we.pairs.turnSide` | 6 | knob | With `pairs.turn`: how many steps of 0.25 mm to either side of the line out of the middle of the two pads the turned end's place is looked for. |
| `we.pairs.fanExit` | 1.0 | knob | With `pairs`: how far ahead of a fan-in place the way must be free for the wide trace, in its width (was 0.5; at 1.0 mainboard ETH_TRD0 no longer faces the 0.74 mm gap between two pins of the jack's next row). |
| `we.pairs.check` | on | default | With `pairs`: a pair's copper as it will be drawn is measured against all other copper by the rules where it is (the custom rules, the classes) before the pair is kept; a pair that breaks one is left open and reported. |
| `we.pairs.locals` | on | default | With `pairs`: the nets made for the routing of a pair (its wide net, the leads to its ports) are to the custom rules of the class and name of the net they stand for (mainboard: a pair's leads keep the pairs' 0.2 mm in the U1 escape area, where every other net may come to 0.15). |
| `we.pairs.noTurnBack` | on | default | With `pairs`: a pair's route may not turn by more than 90 degrees at a via (the sharpest turn its two vias are spaced for), judged by the trace pulled taut through the route's gates; the search plans again without that via. |
| `we.pairs.again` | off | candidate | With `pairs`: where pairs routed as one wide net stay open, the board is routed again with those pairs as two loose nets each, and the routing with the fewest connections open is kept. |
| <a id="we-pairs-again-passes"></a>`we.pairs.again.passes` | 2 | knob | With `pairs.again`: at most N further routings ([see below](#we-pairs-again)). |
| `we.pairs.boneFirst` | off | candidate | With `pairs`: an end of a pair whose balls lie in a ball array, one of them three rings deep or more, starts at a port on a layer below, and both balls get a dog-bone; the lead-ins run from the dog-bones' vias to the port. |
| `we.pairs.viaAhead` | off | candidate | With `pairs`: COS (-1 to 1) keeps the search from offering a pair's wide net a via point at which the straight way in from its pad and the straight way on to the goal turn sharper than that cosine, so that fewer plans are made only to be refused by `pairs.noTurnBack`. |
| `we.pairs.faceApart` | off | out | Taken out on 2026-12-09: it changed no routing. It was: with `pairs`, K (in widths across of the pair) keeps a pair's ends from facing another pair's end straight across within K widths, where the other way serves ([see below](#we-pairs-faceapart)). |
| `we.pairs.neck` | off | candidate | With `pairs`: inside a rule area whose custom rules let the pair's traces be narrower or closer together (the mainboard's `NECK_*`), the pair is routed and drawn narrower there ([see below](#we-pairs-neck)). |
| `we.pairs.wrap` | on | default | With `pairs`: where a pair turns at a via, the side on the outside of the turn, which passes the other net's via, is bent round that via at the clearance. |
| `we.pairs.joinNear` | on | default | With `pairs`: a port's lead left open whose two ends lie at most 1 mm apart is joined by a straight piece where that keeps the clearance (see below). |
| `we.pairs.keepExits` | on | default | With `pairs`: the vias to the planes, placed on the empty board, keep out of the way the pair's trace leaves each end (its width, as far as its width), else no trace could leave a fanned end among ground pins. |
| <a id="we-pairs-first"></a>`we.pairs.first` | off | candidate | With `pairs`: a pair's connection is placed and routed again before those of single nets; one run of the whole mainboard laid fewer pairs with it (4 of 9, 7 without). |
| `we.pairs.trimVia` | on | default | With `pairs`: where a piece of the pair starts or ends at a via, its line is taken straight from the via's centre to its first point outside the via before the two traces are offset from it. |
| <a id="we-pairs-debug"></a>`we.pairs.debug` | off | tool | With `pairs`: where a pair's two traces could not be laid, where and how much of a trace left the room of the wide one. |
| `we.replan.more` | 0 | knob | N > 0: a connection the settle plans again may take N more vias than it has, each only where it saves `replan.worth` pitches of trace; one without a via that is over 1.25 times its straight line is planned again too. See below. |
| <a id="we-replan-worth"></a>`we.replan.worth` | 30 | knob | With `replan.more`: what each added via must save, in pitches of trace. At 0 a board with no need of vias gets dozens, each for a millimetre or two (ALU 2 -> 55 vias for 8 % less copper). |
| `we.viaPitches` | 46 | default | A via costs N median pad pitches of trace in every search; 0: 170 pitches, the price before 2026-12-07. See below. |
| <a id="we-viapitches-late"></a>`we.viaPitches.late` | 0 | out | Taken out on 2026-12-08: it no longer gained anywhere. It was: K > 0, with `viaPitches`: the dear via (170 pitches) for the first routes and the first K rounds of the negotiation (or all of it, when it ends sooner), the cheap one for everything after. See below. |
| `we.layerDir` | 0 | out | K > 0: each routed layer gets a direction (across or up and down, alternating, or as `we.layerDir.layers` names them), and a millimetre a search moves across it costs K more. See below. |
| <a id="we-layerdir-layers"></a>`we.layerDir.layers` | (alternate) | knob | With `layerDir`: `F.Cu:h,B.Cu:v`; h across, v up and down, - none. |
| <a id="we-t9-settlelegal"></a>`we.t9.settleLegal` | `rip` | out | `try`: before the settle rips an over-full gate's wires, each is tried elsewhere with room on every gate. Finds little to do (PocketBeagle 201 against 188). The repair does it instead ([`t9.repLegal`](../drawing/index.md)). |
| <a id="we-t1-cap"></a>`we.t1.cap` | 0 | out | The main negotiation's price cap, in crossing penalties (0: as the cost parameters say). At 100: the negotiation ends with fewer open, the end result does not follow. |
| <a id="we-t1-hist"></a>`we.t1.hist` | 0 | out | The main negotiation's history step (0: as the cost parameters say). Tried at 3 times, with `t1.cap`; as above. |
| <a id="we-t1-judge"></a>`we.t1.judge` | 0 | out | N > 0: every N rounds the negotiation's state is judged by legalising it, and the best judged is kept. Worse on three subsets, slower. |
| <a id="we-t1-judgestall"></a>`we.t1.judgeStall` | off | out | With `t1.judge`: the stall counts rounds without a better judged one. |
| <a id="we-t1-ripexcess"></a>`we.t1.ripExcess` | off | out | An over-full gate loses only as many wires as it is over by, not all. Worse on the union subset. |
| <a id="we-t1-blockers"></a>`we.t1.blockers` | 0 | out | When what blocks an open connection is ripped: 0 always, 1 not in the repair's negotiations, 2 only when no gate is over-full. Worse. |
| <a id="we-t1-squeeze"></a>`we.t1.squeeze` | 0 | out | N > 0: a via that squeezes a wire alone on a gate under one trace wide for N rounds has its connection ripped. The bench a little better, the mainboard over three seeds 321 per variant against 317, a quarter slower. |
| <a id="we-t1-viaroom"></a>`we.t1.viaRoom` | 0 | out | N > 0: a via keeps room for N wires from each corner of its triangle. A subset better (29 -> 13), the perturbed bench worse (km11g-big 225 -> 284). `topo.Kernel`. |
| `we.wideNarrow` | 0 | knob | A price in the search for a wide trace in a narrow gate: see [widths](../widths/index.md). |
| `we.planes.dear` | 1 | candidate | A price in the search for a trace on a plane's only layer: see [planes](../planes/index.md). |

The evidence for the `t1` switches: `notes/07-night-2026-11-22.md`, from "The night of 2026-11-23 to 24"; all
of them as one patch in `build/eval-2026-11-17/t1/night-t1-all.patch`.

## <a id="we-replan-more"></a>A via where it saves a long way round: `replan.more`

![replan.more: two vias in place of a long way round](sw-replan.svg)

The negotiation prices a via above anything an over-full gate ever costs, so that a connection does not change
layer before its own layer is sorted out. The settle's `Ripup.replan` plans connections again afterwards, but
it gave a connection no more vias than it had, and skipped those with none. So a connection that went round a
field of parts on its layer stayed there, where the designers drop to an inner layer and go straight (Glasgow:
48 mm for 23; 24 nets at 1.5 times the designers' length or more). With `replan.more=N` a replanned plan may add
up to N vias, and is kept only if it has less copper, each via counted at its worth plus `replan.worth` pitches.
One run each: km11g-small 220 vias, length ratio 1.079 (was 223, 1.118); ALU 33 vias, 1.088 (2, 1.156). Whether
the trade is wanted is the user's to say. The mainboard's long detours are not for want of a via (69 and 80
traces cross MEM-START-L's straight line), so this reaches few of them.

## <a id="we-layerdir"></a>A direction per layer: `layerDir`

![A trace that crosses a bundle by changing layer, where each layer runs one way](sw-layerdir.svg)

Many designers and routers give each layer a main direction: on one layer the traces run across, on the next
up and down, and a trace that must go both ways changes layer at the corner. A bundle on one layer then never
blocks a trace on the other, which crosses it at right angles. The mainboard's designers routed it so: of the
trace on F.Cu 57 % runs across and 15 % up and down, on B.Cu 38 % up and down and 7 % across. The router's
traces ran every way on both layers, and a long net that came last met walls on both: MEM-START-L's straight
line is crossed by 69 traces on F.Cu and 80 on B.Cu, and it went round the whole board (597 mm, where the
designers have 213 mm with 5 vias).

The search does not count a via cheaply either: a via costs as much as 170 times the board's median pad pitch
of trace (`viaCost`, below; 110 mm on the mainboard), so that a connection does not change layer before its
own layer is sorted out, and a connection takes at most 4 (`maxVias`). A way of 5 vias, or of one via for
less than 110 mm saved, is never found; a long way round on one layer is cheaper.

With `layerDir=K` each layer that carries traces gets a direction, and a step of a search on it pays K times
its move across that direction on top of its length: a trace on an across layer that runs up and down for 10
mm pays for 10 + 10 K. The directions alternate over the routed layers in board order, the first across
(the mainboard: F.Cu across, B.Cu up and down, as its designers have it), or as `layerDir.layers` names them.
A layer named `-` has none.

On the mainboard (seed 0, 2026-12-05) directions at K = 1 made the copper tidier (B.Cu 31 % up and down, 6 %
less trace, 3 traces wound round something against 14) but left more open: 320 open a variant against 246, and
276 with a via at 30 mm. The search pays for every turn. Off; a smaller K is untried.

## <a id="we-viapitches"></a>The price of a via: `viaPitches`

![A route that changes layer twice against one that goes round on its layer](sw-viapitches.svg)

!v Since 2026-12-07 a via costs 46 median pad pitches by default; `-Dwe.viaPitches=0` gives the 170 pitches
!v described first below, the price before.

At 170 median pad pitches a via was priced so that a connection stays on its layer while the negotiation sorts
that layer out (`viaCost`, below). But every search pays it, the first and the last: on the mainboard a via
counts as 110 mm of trace, so any way round on one layer up to that much longer wins, on every net. The board
fills both layers with long one-layer traces that run every way, and the nets that come late find walls on
both.

`-Dwe.viaPitches=N` prices a via at N pitches of the board's median pad pitch instead, so that it scales with
the board. On the mainboard `--cost viaCost=30` (30 mm, 46 pitches) over three seeds, against the defaults of
the time:

| | Without | A via at 30 mm |
|---|---|---|
| Open, the eight variants summed (seeds 0, 1, 2) | 246, 240, 248 | **227, 217, 203** |
| The worst variant of the 24 | 47 open | 35 open |
| KiCad's open connections (mean) | 25.0 | 23.0 |
| Vias | 1904 | 1932 (+1.5 %) |
| Trace length | 32118 mm | 31948 mm |
| Traces more than twice their straight line | 47.7 | 40.0 |

3.6 fewer open a variant, 2.45 standard errors. The night of 2026-12-05 to 06, at 46 pitches against the
defaults of that evening:

| | Without | 46 pitches |
|---|---|---|
| Mainboard seed 0: open (eight variants summed), KiCad open | 236, 20 | **216, 18** |
| Mainboard seed 1 | 287, 28 | **195, 16** |
| Glasgow | 269, KiCad 25 | **247, KiCad 19** |
| CPArti | 549, KiCad 61 | 556, KiCad 61 |
| ulx3s | 494 of 494, KiCad 2 | 488 of 488, KiCad 1 |
| PCBWorld, 108 boards | 108 clean | 108 clean |

On the perturbed bench 30, 46 and 70 pitches all save copper (2 to 9 % on most boards), and km11g-big completes
in 14 of 40 variants against 3 of 64. **blinkSP1 loses at every price**: 8 of 64 variants complete against 14
of 40, and one run of nine leaves a connection open. Its negotiation reaches a round with nothing open in
nearly every variant, but with the cheap via it stalls sooner (19.5 rounds against 23.4), and the round it
keeps holds 2.3 open connections a variant against 1.1: connections change layer in the first rounds, before
the layers are sorted out, which is what the dear via was for.

**`viaPitches.late=K`** keeps the dear via for the first routes and the first K rounds of the main negotiation,
then makes it cheap. A negotiation that ends before round K makes it cheap at its end, so that every step after
the negotiation searches with the cheap via, whichever round the variant got to, and the steps that follow the
race on the result it kept do so too. (Until 2026-12-06 a variant that ended before round K kept the dear via
to its end, and the steps after the race always had it; the figures below were measured so.) On blinkSP1 at 46 pitches, K = 8 gives 12 of 36 variants complete and 1.17 open a variant
at the end (the dear via: 14 of 40 and 1.10), every run complete; K = 4: 10 of 60 and 1.53. Under the default of 46 it
lost its reason: the mainboard was undecided against the plain 46, Glasgow and blinkSP1 came out worse, and it
was **taken out on 2026-12-08** (the user).

## <a id="we-holesapart"></a>Holes apart where the rings are narrow: `holesApart`

Two vias of different nets keep the clearance between their copper. With rings of ordinary width that
keeps their holes apart as well. With narrow rings it does not: a via of 0.3 mm with a hole of 0.2 has a
ring of 0.05, and two of them at a clearance of 0.1 stand with their holes 0.2 mm apart, where a
hole-to-hole rule of 0.25 asks their centres 0.45 mm apart and not 0.4.

With `holesApart` (on) a via may not stand where its hole would be nearer than the hole-to-hole rule to
the hole of a via that is on the board already (a dog-bone's, a plane via, a routed one of another net).
The rule is applied only between via sizes for which the holes ask more than the copper does; a board
whose vias all have wider rings is routed exactly as before (the nine bench boards give the same result
byte for byte).

It was found on Glasgow routed with the via its designers used, 0.3 / 0.2 mm under a hole-to-hole rule of
0.25: a routed via stood 0.443 mm from a plane via, their holes 0.243 apart. `-Dwe.holesApart=false`
gives the old behaviour.

## <a id="we-pairs"></a>Differential pairs as pairs: `pairs`

!w Off while it is being tried on more boards: without it each net of a pair is
!w routed by itself, and only reported on as a pair.

A pair whose two nets each join two pads, the pads of P and N at each end sharing a layer traces are
routed on and at most 3 mm apart, is routed as one net: one trace as wide as
the pair (two traces and the gap), with its own clearance, and vias as wide as two vias side by side. Each end
is a pad of that net: the hull of the two pads and the short way out of them straight ahead, on the side that
keeps P on the left of the way (so P and N are not swapped; the map's edges behind the end are walls). After
the routing the wide trace is laid as the pair: each trace leaves its pad straight out, turns to the pair's
pitch, and follows the wide trace at half the pitch to its side; at a change of layer the wide via becomes two
vias side by side.

Where the two pads of an end are not side by side with a clear way out ahead (a pin between them, as
a connector's ground pin; another pad ahead; more than 1.5 mm apart), the end is **fanned in**
(`pairs.fan`, on): the pair meets at a free place near the pads, at its pitch, and each net reaches it by a
short lead of its own: straight, with one bend, or across to a lane, out along it and across (between the
balls of a grid). Where no place is found at the pair's width, the leads are necked down to the nets' own
width, and where that does not fit either, to the width of the narrower pad less the margin (a connector's
pins as narrow as the gaps between them); a lead's copper on its own pad counts as pad. The end and the way on from it must leave the wide trace room to start. The end's pad is then the two pads, the two leads and the
start of the pair, so a pin between them stays outside it. Which of P and N runs on the left is chosen for
the whole pair, preferring the side that needs fewer fanned ends.

Where neither serves, and where a net of the pair has more than two pads (a protection diode, a termination,
two pins of a part), an end **starts at a port** (`pairs.ports`, on). The two ends are the two places where a
pad of P and the nearest pad of N lie farthest apart; every other pad belongs to the end it is nearer. At a
port end the pair starts at a free place up to 8 mm past those pads (`pairs.portReach`), as a short rectangle at its pitch, with one
clearance behind it a small pad for P and one for N where their traces leave the pair. The routing joins each
net's pads of that end to its port by traces of their own, through vias where need be, as any net; afterwards
each trace of the pair runs on across the clearance to its port. A port is placed once the other end is
made: it faces that end's start, which faces it in turn, with room for the wide trace between; where the
wide trace starts it keeps out of the pin field (the hull of the pads) of its own part. The pairs that need
no port are made first,
and a port keeps out of the room between the ends of a short one (less than 8 mm), and the clearance round
it. An end whose P and N pads are more than 8 mm apart is not an end of a pair. A port is placed before the
ways out of a ball grid are made; where a ball's way out then ends a little beside its port, the routing's
map sees the two as one piece of copper with no passage between them, and that lead stays open. After the
routing such a lead, its ends at most 1 mm apart, is joined by a straight piece where that keeps the
clearance from all other copper and from the pair's other trace (`pairs.joinNear`, on).

**The skew** (`pairs.tune`, on): where the two traces of a pair of two pads a net differ in length by more
than the pair's limit (the fan-in of an end, a bend), the shorter gets a meander on a straight stretch of it:
bumps outward, away from its partner, as many as needed (at most 1 mm high, `pairs.tune.high`; none
lower than 0.1 mm), each as high as makes the two lengths equal. A meander goes only where its copper keeps
the clearance from all other copper of the finished routing (traces, teardrops, pads, vias, keepouts, the
board's edge), and off the net's own pads and vias (KiCad measures a trace inside them straight from
their centre, so a bump there would not count); where no stretch has the room, the skew stays and is reported. The pair's line then says
"tuned".

<a id="we-pairs-tune-round"></a>**Round meanders** (`pairs.tune.round`, on, 2026-12-06): a square bump has
sharp corners, which look poor and which a designer would round by hand. Now each of a bump's four corners is a
quarter circle of radius half the legs' pitch (the trace's width and its clearance), so a bump's top and the turn
between two bumps are each a half circle; a bump lower than that pitch gets corners of half its height, a soft
wave. The SES carries no arcs, so a quarter circle is drawn in 8 straight pieces. The arcs cut off length, so the
bumps are made that much higher (solved exactly from the drawn pieces: the skew is as before). On the
mainboard's nine pairs alone, seed 0, round against square: the same 7 pairs laid and tuned, skew 0.00 by KiCad,
no clearance error. `-Dwe.pairs.tune.round=false` gives the square bumps back.

![A meander on MPU_PCIE_CLK_P of the mainboard, round (left) and square (right): the same place, the same length.](sw-meander-round.svg)
![](sw-meander-square.svg)

In the negotiation a pair counts for more than a single net: where a gate has more than room for, the
connections of other nets are taken out first. To route a pair's connection before the others as well, in
the first placing, in each round and in the last fill, is a switch (`pairs.first`, off).

Where the route turns sharply at a change of layer, the two vias are set farther apart (up to twice), and
where a side leaves the room the routing kept, it is still laid if it keeps the clearance from all other
copper as routed. A route that turns back at a via cannot be laid as a pair.

A pair that cannot be laid is left open, both nets, and said why (unless it is short, below): its pads at an end too far apart, no place
near an end (unless `pairs.loose`), its two ends too near to lay a pair between them (where they share no
layer, too near for a pair of vias), the wide route open, or the two traces not fitting where the wide
one turns tighter than half the pitch (round its own end, or back at a via, where P and N would otherwise
cross). After the routing each pair's line
says how it came out, the skew against the limit (0.13 mm where the board gives none, with a warning), and
the share of its length at the gap (coupled) and within five gaps (together).

PCBWorld 0316 (one pair, USB): routed in full, KiCad no error, the pair 97 % at its gap, the two lengths 0.001
mm apart; without it 7 % and 2.48 mm. ulx3s, its 13 pairs alone: 11 laid (the four HDMI pairs fanned in
past the connector's ground pins, two at the FPGA's balls with a necked lead between them, one from a port in
front of the balls, a USB pair of six pads a net from ports at both ends), four of them tuned from skews of
0.6 to 2.1 mm to 0.000, KiCad no error from them (FPDI_CLK, laid from a port in front of the balls at one
stage, is not laid now: its port finds no place); not
laid: one whose diodes at the far end lie 15 mm apart, and two USB pairs 3 mm and 0.4 mm long between a
connector on the front and resistors on the back. The traces of a pair are written at the pair's width (`diff_pair_width`), not the net's.

### The pair's other switches, one by one

Each of these answers a way a pair went wrong on the mainboard's or ulx3s's pairs. The ones marked on are
defaults with `pairs`; they do nothing without it.

<a id="we-pairs-fanexit"></a>**`pairs.fanExit` (1.0): the room ahead of a fan-in.** A fanned-in pair meets at a place near its pads and
starts there as the wide trace. That place must have the way free ahead of it, or the wide trace has nowhere
to go. At half a width ahead (the first value), ETH_TRD0's place on the mainboard faced a pin of the
Ethernet jack's next row 0.85 mm ahead and the route could not leave. At a whole width the place is chosen
past the row.

<a id="we-pairs-wayon"></a>**`pairs.wayOn` (on): a fan-in place must not be shut in.** `pairs.fanExit` looks one width ahead of the place
where a fanned-in pair meets. Among the balls of an array that is not enough: a place between two columns of
balls has the room for the pair to start and the width ahead of it free, and every gap round it may still be
too narrow for the pair. On Glasgow (a ball grid of 0.8 mm with pads of 0.32 mm: 0.48 mm between two pads,
where a pair of 0.09 mm traces with a gap of 0.1 and its clearance asks 0.483) the pair Z10 met at such a
place, 4 mm inside the array, and stayed open: "no room in 7 gaps on its way". Its two lead-ins, laid along
the array's edge to that place, also stood in front of two other pairs' ends, which then had no way out at
all ("no trace can leave an end of it").

With `pairs.wayOn` the room that all other copper leaves the pair's trace is worked out round the two pads
(as far as the fan-in looks, and 3 mm more), and a place is taken only where the pair can get from it to
the rim of that room. A place that is shut in is refused and the next best is taken; where none is left
the end starts at a port, as an end deep in the array does. On a board smaller than that reach nothing is
refused.

On Glasgow's 29 pairs routed alone at the sizes its designers used, of the 16 pairs of the FPGA 12 were
laid as pairs without it and 16 with it (15 of them whole, one with a lead-in to a ball left open). The
mainboard's nine pairs alone are laid byte for byte as before.

<a id="we-pairs-turn"></a>**`pairs.turn` (off, a trial): a pair turned at an end.** A pair is routed as one wide
trace, and that trace keeps P on the same side from one end to the other. Where the pads of the two ends
stand in the other order (P above N at one end, below it at the other, as seen along the way the pair
runs), the pair must change sides somewhere. On one layer two traces can do that only where one of them
goes round an end of the other: round the other net's pad. So the turn belongs at an end, and the wide
trace can stay as it is.

Without the switch the fan-in's two leads are straight or have one bend, and where the order is wrong they
would cross: the end is then started at a place facing away from the other end (which the pair cannot be
laid from) or at a port whose two lead-ins cross, one of them left open. On Glasgow the pair Z6 goes from
two balls of the FPGA, P above N, to two pins of a connector where P is below; its designers laid P out of
its ball, down the channel between the first and second column of balls and round the lower side of N's
ball:

![Glasgow's pair Z6 as its designers laid it: P (red) goes round N's ball at the FPGA.](pairs-turn-designers.png)

With `pairs.turn`, where the fan-in finds no place, or only one facing away from the other end, it is tried
once more: one lead may go round the other net's pad, behind it (on the side away from the way the pair
leaves) and past its far side, keeping its clearance from it; and the place where the pair starts may
also lie to one side of the line out of the middle of the two pads (`pairs.turnSide`), beyond the pad it
goes round. Places facing away from the other end come after all others. A single lead passes between two
balls where the pair cannot: on Glasgow 0.09 mm with 0.1 on each side is 0.29 mm, the gap 0.48.

![Glasgow's pair Z6 laid by the router with pairs.turn, alone on the board: N (blue) goes round P's ball.](pairs-turn-router.png)

!i On Glasgow's 29 pairs routed alone at the sizes its designers used (seed 0), Z6 and Z10 are laid whole
!i as pairs with a turned lead and no vias, where without it Z6 had a lead-in left open and Z10 two pairs of
!i vias. But Z11, Z9 and Z8 are then left open, their way to the connector taken: 191 of 205 connections
!i routed against 197 of 206. With the switch off the routing is byte for byte as before. It stays a trial
!i until the pairs are routed first on their own (T8), where a pair that cannot be laid stops the run.

<a id="we-pairs-locals"></a>**`pairs.locals` (on): the custom rules for the nets a pair is made of.** For the routing a pair becomes a
wide net, and an end at a port gets lead nets. Those nets did not exist when the board's custom rules were
read, so to the rules they were of no class and no name. On the mainboard the rule "U1 escape area" lets
every net but the DiffPair-100 class come to 0.15 mm, so a pair's lead came 0.151 mm from a ground pad where
its class asks 0.2. With `pairs.locals` the made nets are of their pair's class and name for every rule.

<a id="we-pairs-check"></a>**`pairs.check` (on): the pair measured as it will be drawn.** Before a pair is kept, its copper as it will
be written (both traces by their parts, the leads at their widths, the vias, the port leads) is measured
against all other copper by the rules where each stretch lies. A pair that breaks a rule is left open and
reported, for example "its copper comes 0.1510 mm from pad C40-1 where the rules ask 0.2000". It is the last
safety net. Since the rules were fixed (`pairs.locals` above) it has found nothing on the mainboard.
It measures as KiCad does: a round pad or via by its circle (the router's own shape for one is a 16-gon round
the circle, up to 4.4 um wider at a 0.45 mm via, which made four mainboard pairs fail by 3.4 um where copper
lay exactly at the rule, 2026-12-06), and a stretch of trace in a rule area if its copper touches the area.

<a id="we-pairs-noturnback"></a>**`pairs.noTurnBack` (on): no sharp turn at a via.** At a change of layer the wide via becomes two vias side
by side, set for the turn the route makes there. Past a quarter turn (90 degrees) the two traces cannot pass
each other's via without crossing: MPU_PCIE_CLK turned back at its via and its sides came too near. With this
switch the search does not keep a pair's route that turns more than that at a via. The turn is judged by the
trace pulled taut through the route's gates, and the search plans again without that via. ETH_TRD3 on the
mainboard finds no route without such a turn, and stays open.

<a id="we-pairs-again"></a>**`pairs.again` (off): a pair that finds no way is routed as two nets.** A pair joined into one wide net
needs a way of its whole width from end to end: on Glasgow two traces of 0.2 mm and a gap of 0.25 mm, where a
single trace is 0.09 mm. In a dense corner there is no such way for every pair, and a pair that finds none stays
open, though its two nets by themselves would have been routed; what it did lay (ports, lead-ins, vias) stands in
the way of the rest. With the switch the board is routed a second time when a routing leaves joined pairs open:
those pairs are two loose nets from the start, the pairs that were laid stay pairs. If that routing opens other
pairs it is done once more; of the routings the one with the fewest connections open is the result. The report
says of each such pair "routed as two loose nets, a warning: as a pair it stayed open in a first routing". In the
corner of Glasgow at U8 (16 pairs, with `pairs.boneFirst`, one seed): 3 connections open, the same three as without
pairs, against 34; three pairs laid as pairs and thirteen as loose nets; the time 1610 s against 1444 s.

!w The result does not get worse than the first routing, but the time can double or triple: every further
!w routing is a whole one. Not yet judged over perturbed runs or on a whole board.

`pairs.again.passes=N` (2) sets how many further routings there may be. Each is a whole routing, and the best
result so far is kept in memory beside it: the whole mainboard with `pairs.again` at `--heat 8` ran out of an 8 GB
heap in its third routing; under `-Xmx20g` it took 22.6 GB of memory. With 1 a board takes about
twice the time of one routing, not three times; what it gives up are the pairs that open only in the second routing
(the mainboard, seed 0: MPU_PCIE_CLK, open as a pair in the routing that was kept).

<a id="we-pairs-bonefirst"></a>**`pairs.boneFirst` (off): a pair leaves a ball array as a ball does.** A ball three rings deep in
an array leaves through a dog-bone: a via in the gap beside it, put there before the routing, and a trace from
the via on a layer below. A pair whose balls lie that deep was nevertheless brought out on the balls' own layer:
fanned in to a spot outside the array, or by two lead-ins to a port there. On that layer one trace fits between two
balls, and every pair of a corner wants the same few gaps; the leads fanned in also stood where the other balls'
vias belong. In the corner of Glasgow at U8 (16 pairs), 18 of the 20 lead-ins stayed open and the pairs' balls
had 4 dog-bones where they have 18 without pairs. With the switch such an end starts at a port on a layer the
balls are not on (of the layers traces run on, the one with the fewest such ports so far, the farthest first), and
both its balls get a dog-bone whatever their ring. The lead-ins run from the two vias to the port, the pair from
the port, and it comes up by a via pair where its other end is on top. In that corner, one seed: 34 connections
open against 36 and three pairs laid whole against one, in half as much time again.

!w A first trial: the corner without pairs has 3 open. Ten of the sixteen pairs still do not get from their
!w port to the connector; the ports stand close together at the array's corner.

<a id="we-pairs-viaahead"></a>**`pairs.viaAhead=COS` (off): no via point behind the pad.** The rule above is tested when a plan is
placed, on the trace pulled taut through its gates. A plan that fails it is refused and planned again without that
via point, eight plans at most, and where a pair leaves a crowded array most of them fail in turn: in the corner
of Glasgow at U8 (50 nets, 16 of them pairs) 12 229 of the 14 626 refused plans of the pairs were refused for
turning back, and making them was 58 % of the run's time. With the switch the search is not offered such a via
point in the first place. It cannot know the routes yet, so it takes the straight line from the connection's own
pad to the via point and the straight line on to the goal, and leaves the point out when the turn between them is
sharper than COS (the cosine: 0 is a quarter turn, -0.5 allows 120 degrees, -1 leaves nothing out). The test at
placing stays, since a route may bend where the straight line does not. In that corner, one seed: the plans
refused for turning back fell to 2102 (COS 0) and 3386 (COS -0.5), the run took 64 % and 56 % of the time, and the
result stayed where it was (158 of 194 routed against 159, 35 and 36 open against 37, 6 and 7 pairs laid against 5).

!i One corner on one seed: it is not judged yet over perturbed runs, and the corner still loses more with pairs
!i than without, for another reason.

<a id="we-pairs-faceapart"></a>**`pairs.faceApart=K` (taken out): no end facing another pair's end.** A pair's two ends face
one side or the other of the line through their pads, both turned together, so that P stays on the left; of the
two ways the router tries first the one whose ends face each other more, and the other where an end's way out is
blocked. Each pair chooses by itself. On a connector of two columns of pins with a channel between them, two pairs
on opposite pins can both face into the channel, and the one made first stands in the way the other needs. On the
mainboard's J1603 (columns 3.08 mm apart, a channel 2.4 mm wide) ETH_TRD3 on pins 3 and 5 and ETH_TRD1 on pins 4
and 6, straight across, both faced into it, ETH_TRD1's end in the mouth of the only way ETH_TRD3 has: ETH_TRD3
stayed open in 6 of 8 whole runs and in every run of the pairs alone. The designers lead ETH_TRD1 out the other
way. With the switch, of the two ways the one that turns no end towards another pair's end goes first. An end
faces another where the other's middle lies ahead of it, at most K times the wider pair's width across (both
traces and the gap) ahead and at most that width to either side, with its two pads across the same line (so that
it may face back, whichever way its own pair goes). Neighbours in a row of pins do not count: the magjack's pairs
stand 1.01 mm to the side of each other, where a pair is 0.613 mm across. The test looks at the pads alone,
before any end is made, so the order in which the pairs are made does not change it. With K 8 it turns ETH_TRD1
on the mainboard (and ETH_TRD0, to the way it took anyway), seven of the pairs at Glasgow's U8 (ends facing each
other across rows of the ball array) and two of ulx3s's.

On the mainboard's nine pairs alone and on a part of the board round J1604 (51 nets), three seeds each, the
routing came out the same byte for byte with K 8 as without: the way it put first for ETH_TRD1 was the one the
router took first anyway, and where ETH_TRD3 was lost at J1603 the cause was not the facing of the ends (`pairs.neck`
lays it). It was **taken out on 2026-12-09** (the user).

<a id="we-pairs-neck"></a>**`pairs.neck` (off): a pair narrows where the rules let it.** Custom rules may give a pair's
traces another width and gap inside a rule area: the mainboard's `NECK_M1_ETH`, `NECK_M1_PCIE`, `NECK_U1` and
`NECK_JACK` let a trace of the class DiffPair-100 be 0.1 mm wide and 0.1 mm from the other, where it is 0.205 mm
and 0.203 mm apart elsewhere, so that a pair can reach pins at a 0.4 mm pitch. A pair routed as one wide net kept
its full width there, 0.614 mm, where the rules would let it be 0.301. Those areas are where the mainboard's pairs
are lost: J1603 lies in `NECK_M1_ETH`, J1604 in `NECK_M1_PCIE`.

With the switch, for each such area the router takes the width and the clearance the rules give the pair's two
nets there, and where that makes the pair narrower it shrinks the area by a band (as deep as each side moves in,
plus a trace's width) and routes the wide net at the narrow width inside what is left, the core. When the pair is
drawn, each side keeps its pitch up to the band, moves in at 45 degrees in the band and runs at the narrow pitch
in the core; it is drawn narrow from the area's edge on, so the area's rules hold wherever the side is narrow or
close to the other. The way out of the core is the same, the other way round. The meanders that tune the skew go
only on the stretches at the full width. A route narrowed so can go round its own end closer than a full one
(the magjack J1601, 1 mm beyond a pad at a 2 mm pitch); with the switch such a route counts as going round the end
when it crosses the line of the two pads beyond them, not a pitch beyond the outer pad as otherwise.

![A pair entering a neck-down area, to scale: the sides narrow at the area's edge, move in at 45 degrees in the band, and keep the narrow pitch in the core](sw-pairs-neck.svg)

!w Not yet judged: no routing has been run with it. On the mainboard each of the nine pairs is 0.301 mm wide in
!w the four areas' cores (the join alone, no routing). The ends of a pair are still made at the full pitch: an end
!w inside a core has its sides move in from the pads.

<a id="we-pairs-wrap"></a>**`pairs.wrap` (on): the outer side round the inner via.** At a turn the side on the outside passes the other
net's via. The spacing of the two vias keeps that clear only up to about 53 degrees: at PCIE_MPU_TX's
62-degree turn the outer side came 0.013 mm too near. Spreading the vias further put them into other copper.
With `pairs.wrap` the outer side is bent round that via at the clearance.

<a id="we-pairs-keepexits"></a>**`pairs.keepExits` (on): the plane vias keep out of a pair's way out.** The vias that join pads to the
ground and supply planes are placed on the empty board, before the routing. Placed without regard to the
pairs, they buried ETH_TRD2 and ETH_TRD0 in front of their pins on the Ethernet jack J1603: "no trace can
leave an end". With this switch the plane vias keep out of the strip where a pair's trace leaves each end
(its width wide, and as long as its width). On the mainboard both pairs were laid after it.

<a id="we-pairs-trimvia"></a>**`pairs.trimVia` (on): a side starts at its via's centre.** Where a piece of the pair starts or ends at a via,
the routed line inside the via can carry a tiny bend (a few micrometres of the taut string round the via).
Offset to the two sides, that bend turned the start of each side, and ETH_TRD1's two sides came 0.19 mm apart
where they should have been at the gap. The line is now taken straight from the via's centre to its first
point outside the via before the sides are offset. KiCad measures a trace inside a via from its centre
anyway.

<a id="we-pairs-swap"></a>**`pairs.swap` (off): P and N exchanged at a connector.** A pair whose two ends face each other the wrong way
round must turn round itself to keep P on P's pin, and often cannot. On a connector the two pins can often be
swapped in the schematic instead. With `pairs.swap`, an end on a connector (reference J, P, X, CN or CON and
a number) is made with P's place on N's pin where that lets the two ends face each other better. The routing
cannot change the netlist: the pair's report says "P and N swapped at J1: swap them there in the netlist",
and until that is done KiCad reports a short there. Off by default (the user, 2026-12-03).

<a id="we-pairs-startturn"></a>**`pairs.startTurn` (-0.5): a route that goes round its end does not cross.** Whether P and N would
cross at an end is judged from where the route is a little way along (twice the pitch plus the lead): in
front of the pads, P is on the side it should be; behind them, the route arrived from the wrong side. A route
can also leave an end forward or sideways and then swing back behind the pad row, past the outer pad: the
leads still reach round the trace's start, and P is on the outer side of the turn. Such a route was taken for
a crossing (mainboard ETH_TRD1 at the magjack J1601, 2026-12-06: it leaves eastwards, then turns south 3.7 mm
beyond N's pad). Now a route whose first heading, 0.2 mm out, lies within 120 degrees of the end's facing
(the cosine -0.5) and that crosses the pads' line at least a pitch beyond the outer pad counts as leaving
forward. A tighter turn round the end still counts as a crossing: there the sides have no room. On the
mainboard's pairs alone, with the next fix, 8 of 9 pairs laid on three seeds (7 before), KiCad no error.

The last check of a pair's copper (`pairs.check`) puts each stretch of a side in the rule areas its copper
touches, at its width, as KiCad's `intersectsArea` does; before, a stretch's middle decided. ETH_TRD1's first
stretch lay on the edge of NECK_JACK, 0.02 mm outside by its middle, its copper inside: the full clearance
was asked where KiCad asks the neck-down's.

<a id="we-pairs-short"></a>**`pairs.short` (5 mm): a pair too short to need coupling is routed as two nets.** Some pairs are only a few
millimetres long. On ulx3s, /usb/FTD runs 2.8 mm from a connector on the front to its series resistors on
the back, /usb/FPD 0.4 mm, and FPDI_CLK 2 mm from its balls to the coupling capacitors beside the FPGA. Such a
pair has no room to be laid as one: the two ends' ways out overlap and leave no room for a pair of vias, or
no place is left near the pads for the pair to start. By the rule for pairs ("not routed but reported") it
stayed open. Over a few millimetres coupling and skew matter little, so now such a pair is routed as two
ordinary nets. Its report line says "routed as two loose nets, a warning: a pair this short (its pads within
5.0 mm) is not coupled", followed by why it could not be laid as a pair. The test is that every pad of each
net lies within `pairs.short` mm of that net's other pads. A pair that cannot be laid and is longer stays
open and reported, as before (`pairs.loose` routes those as two nets too).

<a id="we-pairs-joinnear"></a>**`pairs.joinNear` and `pairs.first`** are explained above, with the ports and with the negotiation.

## <a id="we-x"></a>Corrections being judged: `x.*`

!i Six corrections from the code review of 2026-12-06, each behind a switch that is off until its perturbed
!i runs are in. Each then becomes plain code or goes; the switches are not meant to stay.

The review found places where the router's state is not what the code believes. Mending one changes the
routing, so each is judged by itself over the perturbed bench before it is let in:

| Switch | Default | Status | What it does |
|---|---|---|---|
| <a id="we-x-hist"></a>`we.x.hist` | off | candidate | A new via site's gates start without the history price of the site that had their numbers before (T1). |
| <a id="we-x-hold"></a>`we.x.hold` | off | candidate | The settle's first legalising leaves the connections it was told to hold open too (N1). |
| <a id="we-x-paths"></a>`we.x.paths` | off | candidate | Undoing a commit that made a via works out again the stored gate paths of the other wires that via had moved (C1). |
| <a id="we-x-restore"></a>`we.x.restore` | off | candidate | A restore that gives a via site another net counts as a change of the map, for the caches kept by that count (C5). |
| <a id="we-x-catchup"></a>`we.x.catchUp` | off | candidate | A route read back from an earlier search's reach first brings the map's transitions up to date (T5). |
| <a id="we-x-viaapart"></a>`we.x.viaApart` | off | candidate | A new via keeps from each via there is by that via's own size, not by the largest via of any net (X2). |

- **`x.hist`**: the history price of a gate lives in a table by edge number. A via site that is taken out
  gives its nine edge numbers back, and the next site made anywhere on the board takes them, with the price
  the old site's gates had earned: a search then pays for congestion that was never at that place.
- **`x.hold`**: the settle after a repair is told which connections to leave open, and its filling and
  refining do; its first step, which takes over-full gates apart and places what fits, did not.
- **`x.paths`**, **`x.restore`**, **`x.catchUp`**: three places where something kept beside the state went
  stale: the gate paths of bystander wires after a commit with a via is undone (the barrier and the choice
  of a gate to narrow read them), the pads-by-net caches after a restore that changes a sleeping via's net,
  and the transition table when a route is read back from an earlier search.
- **`x.viaApart`**: a new via is kept from every via there is by its own radius and that of the *largest*
  via of any net. With `pairs` the wide net of a joined pair has a via of about twice the default, and from
  then on every net's vias stand as far apart as if all were wide. With the switch each via counts by its
  own size. It changes nothing where all vias have one size. On Glasgow's corner at U8 with pairs it moved
  two connections of 194 in one run: not the cause of that corner's loss.

## The cost parameters: `--cost NAME=VALUE`

The search's and the negotiation's numbers are fields of `topo.CostParams`. Only the
bench program takes them: `bench.DumpRoute ... --cost maxRounds=200 --cost viaTries=4` (the names written with
underscores, `pres_fac`, work too). They are the defaults below, but four are scaled by the board's median pad pitch
(`CostParams.forMap`), and `viaCost` follows from them.

| Parameter | Default | What it is |
|---|---|---|
| `presFac` | 0.5 | weight of a gate's present over-use |
| `presGrowth` | 1.5 | multiplied in per negotiation round (the variants race with different values) |
| `histInc` | 1.0 | history added per unit of over-use and round |
| `wD` | 0.5 | weight of demand |
| `lambdaX`, `lambdaSever`, `lambdaConf` | 2, 50, 5 x pitch | per air-wire crossing, per severed net, per crossing of two candidates (selection) |
| `crossPenalty` | 10 x pitch | per crossing in the relaxed search; `presCap` = 10 x this is the most an over-full gate ever costs |
| `viaCost` | 1.7 x `presCap` | per via: more than an over-full gate ever costs |
| `K`, `kReroute`, `alpha` | 6, 2, 0.5 | candidates per connection, per reroute, and their cost slack over the shortest |
| `maxRounds` | 100 | the main negotiation's round limit (the stall ends it sooner) |
| `restarts` | 3 | random restarts of the selection |
| `hWeight` | 1.0 | the A* heuristic's weight (the variants race with different values) |
| `batch` | 1 | connections rerouted against one snapshot, in parallel (larger: no gain) |
| `maxVias`, `viaTries` | 4, 8 | vias a connection may take; plans per placement (one more each time its via did not fit) |
| `unviaSweeps`, `unviaTrade` | 3, 10 | sweeps of `Ripup.unvia` per settle, and the copper it may pay per via taken away, in via worths |

`DumpRoute --race-all` races every variant to its end instead of stopping at the first heat that connects all.
