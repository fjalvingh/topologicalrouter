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
| `we.neg.stall` | 8 | default | The main negotiation stops after this many rounds without a better state. 40, with `t1.cap=1000`: PocketBeagle settled a quarter fewer open, the mainboard no gain and 2.5 to 4 times slower. `plan.Ripup`. |
| `we.neg.longFirst` | off | out | The main negotiation reroutes the longer connections first. PocketBeagle 172 open over three seeds against 153. |
| `we.t9.ownVias` | on | default | A plan's new vias keep the hole-to-hole distance between each other (a route went down and up again with its two vias 0.176 mm apart, the holes overlapping). `plan.Context`. |
| `we.pairs` | off | candidate | Differential pairs are routed as pairs: each pair as one wide trace, laid afterwards as its two traces at the gap. See below. |
| `we.pairs.loose` | off | knob | With `pairs`: a pair that cannot be routed as one (its pads not side by side at both ends) is routed as two nets by themselves instead of being left open. |
| `we.pairs.fan` | on | knob | With `pairs`: an end whose pads are not side by side with a clear way out is fanned in (see below); off, such a pair is left out. |
| `we.pairs.ports` | on | knob | With `pairs`: an end that no straight way out or fan-in serves, or with more pads of the pair's nets near it, starts at a port (see below); off, such a pair is left out. |
| `we.pairs.portReach` | 8 | knob | With `pairs`: mm past an end's pads a port is looked for. |
| `we.pairs.tune` | on | knob | With `pairs`: the shorter trace of a pair over its skew limit is lengthened by a meander (see below). |
| `we.pairs.tune.high` | 1.0 | knob | With `pairs.tune`: mm, the highest bump of a meander. |
| `we.pairs.swap` | off | knob | With `pairs`: where it lets a pair's two ends face each other better, P and N change places at a connector's end (a part J, P, X, CN or CON and a number, its two pins near each other). The routing cannot change the netlist: P's trace ends on the connector's N pin, and the pair's report says to swap them there. |
| `we.pairs.fanExit` | 1.0 | knob | With `pairs`: how far ahead of a fan-in place the way must be free for the wide trace, in its width (was 0.5; at 1.0 mainboard ETH_TRD0 no longer faces the 0.74 mm gap between two pins of the jack's next row). |
| `we.pairs.check` | on | default | With `pairs`: a pair's copper as it will be drawn is measured against all other copper by the rules where it is (the custom rules, the classes) before the pair is kept; a pair that breaks one is left open and reported. |
| `we.pairs.locals` | on | default | With `pairs`: the nets made for the routing of a pair (its wide net, the leads to its ports) are to the custom rules of the class and name of the net they stand for (mainboard: a pair's leads keep the pairs' 0.2 mm in the U1 escape area, where every other net may come to 0.15). |
| `we.pairs.noTurnBack` | on | default | With `pairs`: a pair's route may not turn by more than 90 degrees at a via (the sharpest turn its two vias are spaced for), judged by the trace pulled taut through the route's gates; the search plans again without that via. |
| `we.pairs.wrap` | on | default | With `pairs`: where a pair turns at a via, the side on the outside of the turn, which passes the other net's via, is bent round that via at the clearance. |
| `we.pairs.joinNear` | on | default | With `pairs`: a port's lead left open whose two ends lie at most 1 mm apart is joined by a straight piece where that keeps the clearance (see below). |
| `we.pairs.keepExits` | on | default | With `pairs`: the vias to the planes, placed on the empty board, keep out of the way the pair's trace leaves each end (its width, as far as its width), else no trace could leave a fanned end among ground pins. |
| `we.pairs.first` | off | candidate | With `pairs`: a pair's connection is placed and routed again before those of single nets; one run of the whole mainboard laid fewer pairs with it (4 of 9, 7 without). |
| `we.pairs.trimVia` | on | default | With `pairs`: where a piece of the pair starts or ends at a via, its line is taken straight from the via's centre to its first point outside the via before the two traces are offset from it. |
| `we.pairs.debug` | off | tool | With `pairs`: where a pair's two traces could not be laid, where and how much of a trace left the room of the wide one. |
| `we.replan.more` | 0 | candidate | N > 0: a connection the settle plans again may take N more vias than it has, each only where it saves `replan.worth` pitches of trace; one without a via that is over 1.25 times its straight line is planned again too. See below. |
| `we.replan.worth` | 30 | knob | With `replan.more`: what each added via must save, in pitches of trace. At 0 a board with no need of vias gets dozens, each for a millimetre or two (ALU 2 -> 55 vias for 8 % less copper). |
| `we.t9.settleLegal` | `rip` | out | `try`: before the settle rips an over-full gate's wires, each is tried elsewhere with room on every gate. Finds little to do (PocketBeagle 201 against 188). The repair does it instead ([`t9.repLegal`](../drawing/index.md)). |
| `we.t1.cap` | 0 | out | The main negotiation's price cap, in crossing penalties (0: as the cost parameters say). At 100: the negotiation ends with fewer open, the end result does not follow. |
| `we.t1.hist` | 0 | out | The main negotiation's history step (0: as the cost parameters say). Tried at 3 times, with `t1.cap`; as above. |
| `we.t1.judge` | 0 | out | N > 0: every N rounds the negotiation's state is judged by legalising it, and the best judged is kept. Worse on three subsets, slower. |
| `we.t1.judgeStall` | off | out | With `t1.judge`: the stall counts rounds without a better judged one. |
| `we.t1.ripExcess` | off | out | An over-full gate loses only as many wires as it is over by, not all. Worse on the union subset. |
| `we.t1.blockers` | 0 | out | When what blocks an open connection is ripped: 0 always, 1 not in the repair's negotiations, 2 only when no gate is over-full. Worse. |
| `we.t1.squeeze` | 0 | out | N > 0: a via that squeezes a wire alone on a gate under one trace wide for N rounds has its connection ripped. The bench a little better, the mainboard over three seeds 321 per variant against 317, a quarter slower. |
| `we.t1.viaRoom` | 0 | out | N > 0: a via keeps room for N wires from each corner of its triangle. A subset better (29 -> 13), the perturbed bench worse (km11g-big 225 -> 284). `topo.Kernel`. |
| `we.wideNarrow` | 0 | candidate | A price in the search for a wide trace in a narrow gate: see [widths](../widths/index.md). |
| `we.planes.dear` | 1 | candidate | A price in the search for a trace on a plane's only layer: see [planes](../planes/index.md). |

The evidence for the `t1` switches: `notes/07-night-2026-11-22.md`, from "The night of 2026-11-23 to 24"; all
of them as one patch in `build/eval-2026-11-17/t1/night-t1-all.patch`.

## A via where it saves a long way round: `replan.more`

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

## Differential pairs as pairs: `pairs`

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
square bumps outward, away from its partner, as many as needed (at most 1 mm high, `pairs.tune.high`; none
lower than 0.1 mm), each as high as makes the two lengths equal. A meander goes only where its copper keeps
the clearance from all other copper of the finished routing (traces, teardrops, pads, vias, keepouts, the
board's edge), and off the net's own pads and vias (KiCad measures a trace inside them straight from
their centre, so a bump there would not count); where no stretch has the room, the skew stays and is reported. The pair's line then says
"tuned".

In the negotiation a pair counts for more than a single net: where a gate has more than room for, the
connections of other nets are taken out first. To route a pair's connection before the others as well, in
the first placing, in each round and in the last fill, is a switch (`pairs.first`, off).

Where the route turns sharply at a change of layer, the two vias are set farther apart (up to twice), and
where a side leaves the room the routing kept, it is still laid if it keeps the clearance from all other
copper as routed. A route that turns back at a via cannot be laid as a pair.

A pair that cannot be laid is left open, both nets, and said why: its pads at an end too far apart, no place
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

## The cost parameters: `--cost NAME=VALUE`

The search's and the negotiation's numbers are fields of `topo.CostParams` (design sections 9 and 20). Only the
bench program takes them: `bench.DumpRoute ... --cost maxRounds=200 --cost viaTries=4` (the Python's names,
`pres_fac`, work too). They are the defaults below, but four are scaled by the board's median pad pitch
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
