# T10: the router's own vias give way

The vias the router places before it routes (the plane vias of `plan.Fanout`, the dog-bones of `plan.Dogbone`)
stay where they were put. T10: let them give way to a connection that has no other way. Started 2026-12-09 (the
user: "Yes").

## 2026-12-09, 14:20: what it can gain, counted from the stored runs (no run)

From each run's `why` (the JSON of `DumpRoute`), every open connection that is not a plane pad: whether a plane
via or a dog-bone is among what is named in its way (`blockers`), and whether **every** gap on its way that is
too narrow with nothing in it has one at a side (then nothing but the router's own placed vias closes its way).

| Run | Open | A plane via or dog-bone among the blockers | Every empty narrow gap beside one |
|---|---|---|---|
| `mb-n7-d0` (mainboard, defaults) | 17 | 7 | 2 |
| `mb-n7-d1` | 16 | 4 | 1 |
| `mb-n8-p0` to `-p4` (with pairs) | 20, 19, 19, 19, 21 | 5, 6, 3, 6, 6 | 1, 0, 0, 0, 3 |
| mainboard, the seven | 131 | 37 (28 %) | 7 (5 %) |
| `glasgow-n5-v` | 26 | 9 | 2 (one net's two connections) |
| `cparti-n5-v` | 71 | 27 | 4 |

Of "the via it needs does not fit" (10 on the seven mainboard runs, 8 on Glasgow) a plane via or dog-bone stands
beside the refused via in 2 and 2. Over all blockers named on the seven mainboard runs: traces 289, pads 223,
routed vias 77, plane vias 72, ways out 9, dog-bones 7, fixed copper 2.

**The cases, read one by one:**

- *A plane via beside a routed via, the gap between them too narrow* (the level-shifter cells: MD11-L at Q803-1,
  0.45 mm where 1.0 is needed; F-L at Q1103-1, 0.30; Glasgow's /ADC/INTB at U7-37, 0.72 of 1.0). Here either via
  could move: the routed one already can.
- *A gap narrowed after a rule was broken there*, with a plane via at one side (FPGA_ALIVE and SB15 at U1's first
  row, 0.80 of 0.9; /mpu/MPU_3V3 at J1603): the gap is closed by `penalise`, not by where the via stands.
- *CPArti: the gap between two dog-bones of the lattice, 1.167 where 1.194 is asked* (4 of 4): the lattice's pitch
  against the trace's need, a matter of 0.03 mm, not of a via in a wrong place.

So the count of what a plane via that moves would open by itself is **about 3 of 131 on the mainboard** (one
connection in two or three runs) and one net on Glasgow; with a plane via among several things in the way, at
most 28 %. This is as `08-drawing.md` 11.1 found on 2026-11-28 (2 of 151). What the count cannot see: a gap with
traces in it that a plane via makes narrower (it is listed as full, not as too narrow), and the plane pads that
get no via at all because a routed via or a trace took the place (`NO_PLACE`: CPArti 9).

## 2026-12-09, 14:15: the proof asked for first: a via with a stub is carried as a routed via is

**It is in the router already.** A way out (`plan.Escape`, since 2026-11-21) is a connection of its own whose
plan is one piece that ends in a new via: `Escape.one` commits `new Plan(part.routes, joints, ...)` with a last
joint `Plan.Joint.via(x, y)` and no route after it. `Context.commitPlan` takes such a plan as it is: the loop is
over the routes, the site of the via a piece ends on is made on every layer and woken (`Sites.create`, `setNet`),
the piece is laid up to it (`Sites.arrive`), and the connection gets `pieces` (one) and `sites` (one). So the map
and the state hold "a via with one trace on it" by the same means as a routed via's half.

**What a way out does not show** (it is made when the routing is done, on the context the race handed back, and
never lives through a routing): whether such a via is lifted and put back exactly, moves with its stub on it, is
taken up by another copy of the maps from a snapshot (how the race's winner comes back), and is ripped clean.
New test `ContextTest.aViaWithAStubIsCarriedAsARoutedViaIs`, on `PlanBoards.crossingBoard(6)` routed, a stub of
net 0 from its pad (the plan made as `Escape.one` makes it: `Search.search` with `reach`, `Paths.viaPoints`,
`routeTo`): the stub is 2.3 mm long on F.Cu, the via a site on both layers with a trace on one;
`lift` / `putBack` leave everything as it was (`everything`: gate orders, corners, paths, capacities, loads,
lengths); `Router.realize` draws it from the pad to the via's centre with no violation; `Context.moveVia` moves
the via 0.05 mm with the stub on it and it is drawn to the new centre; `snapshot` and the maps' logs restored on
the context it was copied from (`restore(snap, logs)`, the connection put in that context's `conns` first) give
the same everything, the site active at the moved centre, the piece with its ends; `rip` of the piece takes the
trace and the site out on both, every other connection still routed, the drawing clean. **It passed as written:
nothing in `topo.Sites` or `Context` had to change.**

**What a plane via needs beyond that** (none of it built):

1. *It must be a site from the start.* A plane via and its stub are pads of the board (`Fanout.before`, before
   the maps are built): corners of the triangulation. A pad cannot be taken out of a map; only a site can
   (`Sites.delete`). So "gives way" means every plane via that may have to move is put in as a stub connection
   after the maps are built, at the place `Fanout` chose, and stays a pad only where that is refused. A site is a
   point with a keep-off on the gates round it, a pad a shape in the map: **every routing changes**, on every board
   with planes. A switch, judged over the perturbed bench and mainboard seeds.
2. *A connection of a third kind* (beside `parent` and `escapeOf`): from a pad to "its plane", with no other
   end. The routing's stages must know it: it is not open when it has no way to a second pad, the negotiation
   does not rip it as a trace to be searched again from pad to pad, `Ripup.unvia` and `Router.redundant` leave
   it, the count of vias in the race's key leaves it out or counts it in every variant alike, the planes' groups
   (`plan.Planes`) take the via as joined, the session writes via and stub.
3. *Giving way:* where an open connection's diagnosis names a plane via (`Diagnosis.Kind.PLANE_VIA`), the rescue
   lifts the stub, puts the connection in, and searches a new place for the stub (as `Escape.places` does, kept
   to the plane's copper and `Fanout`'s reach); kept if both are in and nothing new is open, else put back
   (`Context.lift` / `putBack`, exact by the test above).
4. *A dog-bone* is a different case: its via stands for the ball in the net's connections, with their traces on
   it. It moves (`Sites.move`, small steps, nothing rejoined) but is not taken out without them; as a connection
   of its own it is the ball's connection routed with a via near the ball.

**What it could gain at most can be measured before it is built:** the whole mainboard with `--fanout-last` (no
plane via on the board while the signals are routed; placed afterwards where the traces left room). The signals
then open are the best any giving way could reach; the plane pads then without a via are what it must not lose.
The last such pair of runs is of 2026-11-19 (53 signals open against 85 with the vias first, 138 plane pads
without a via against 14; `01-state-and-findings.md`), before the repair and everything since.
**Started 2026-12-09, 14:44** (the user: "Can we not start them now within the daytime memory limit?"):
`day9/fanlast.sh`, seeds 0 and 1 as `mb-n9-l0` / `-l1`, `day9/rr-h.jar` (34a6330), `--heat 4` under `-Xmx8g`
(as `mb-n6-a0`: 3:03, 9.4 GB resident), one after the other, about 6 hours; its output `day9/fanlast.out`, its
end `day9/fanlast.end`. Against `mb-n7-d0` / `-d1` (heat 8: the same routing as long as no variant of the first
heat connects everything; if one does, say so when reading).

**2026-12-09, 22:00: the run is far slower than one with the vias first.** At 22:01 `mb-n9-l0` had run 7:17
(140 994 s of processor time, 9.07 GB resident; heap 5.0 GB live of 8 after a collection, pauses of 8 ms: not
short of heap). Its threads (`jcmd Thread.print`): the four workers were started 2:18 before, so the first heat
of four variants took 5 hours (14:44 to 19:43), against 1:30 for a heat with the vias first; all four were in
`routeOnce` → `joinPlanes` → `fillLast` → `realize` (the whole board is realized to see where the traces left
room for the plane vias). A run of two heats is then about 10 hours: `-l0` to about 00:40, `-l1` (started by
the script when `-l0` ends) to about 10:40 on 2026-12-10, one run of 9.5 GB, within the day's limit. Not
stopped, not changed (a run is never stopped).

## 2026-12-09, 23:30: the ceiling, seed 0 (`mb-n9-l0`): the signals route almost completely without the plane vias

`mb-n9-l0` ended at 23:29 after 8:45:31 (31 512.7 s of routing; 9.51 GB resident; `--heat 4`, `-Xmx8g`,
`--fanout-last`, `day9/rr-h.jar`). The measure of its session: OK. `mb-n9-l1` started at 23:31 (to about 08:20).

**The count is not that of a run with the vias first.** With the vias last the plane nets' pads have no via
when the routing ends, so the plane joins (`Router.joinPlanes`, T24's step two) find 831 groups cut off and make
611 joins connections: 1815 connections against 1243, of which the run reports 1664 routed. By kind, from the
log's `unrouted:` lines and KiCad's list by net (`kicad/conn.txt`):

| | `mb-n7-d0` (vias first) | `mb-n7-d1` | `mb-n9-l0` (vias last) |
|---|---|---|---|
| signal connections open, the router's count | 17 | 16 | 18 |
| open by KiCad in signal nets | 18 (16 nets) | 16 (15 nets) | 20 (15 nets) |
| open by KiCad in plane nets | 0 | 0 | 96 |
| open by KiCad in all | 18 | 16 | 116 (21 nets) |
| plane vias placed | 704 | | 559 |
| plane pads with no room for a via | 16, all 16 joined by a trace | | 157 |
| vias, tracks | 1941, 61 383 | | 2000, 77 774 |
| time (heat 8 / heat 4) | 1:41 (heat 8) | | 8:45 (heat 4) |

**But the variant kept is not the one with the fewest signals open.** The race keeps the fewest open in all,
the plane joins among them (variant 5: 149). The signals alone, each variant at `finished` (before the plane
joins), from `stats.race` of the JSON:

| variant | `mb-n7-d0` settled / finished | `mb-n7-d1` | `mb-n9-l0` settled / finished | `-l0` open at the end, joins among them |
|---|---|---|---|---|
| 0 | 30 / 36 | 16 / 20 | 4 / **2** | 153 |
| 1 | 13 / 20 | 26 / 31 | 24 / 29 | 163 |
| 2 | 20 / 26 | 25 / 30 | 14 / 14 | 179 |
| 3 | 27 / 28 | 13 / 19 | 1 / 16 | 168 |
| 4 | 12 / **17** | 15 / 34 | 15 / 22 | 158 |
| 5 | 34 / 35 | 16 / **16** | 13 / 18 | **149** (kept) |
| 6 | 13 / 20 | 17 / 24 | 10 / **3** | 156 |
| 7 | 26 / 34 | 17 / 20 | 16 / 22 | 177 |
| best, median | 17, 27 | 16, 22 | **2**, 17 | |

Two connections stay open on every run (U10-5, U10-6: pads no trace reaches under the rules), so variant 0 of
`-l0` routed every signal that can be routed, and variant 6 all but one. No variant of 16 with the vias first
ends under 16. In the negotiation three variants of `-l0` (0, 3, 6) had a round with nothing open; with the vias
first the least in any round is 5.

**What the plane vias then cost:** in the kept variant 559 vias found a place among the drawn traces and 157
pads did not ("N places would be free but for the router's own, a trace of ..."); the plane joins placed 457 of
611 over four rounds and 131 found none (101 with no way, 30 drew badly). The rescue of a join moved what was
in its way and was put back every time (175, 136, 143, 138 violations).

**Reading.** The count of this afternoon (a plane via among the blockers of 28 % of the open connections, about
3 real cases) looked only at what the open connections of a finished run named. It missed what this run shows:
the 704 plane vias, standing as pads before anything is routed, shape the whole negotiation, and without them
the signals of this board fit. The ceiling for the signals is about 15 of the 17 open (one seed, the best of 8
variants; `-l1` will give the second seed). The price as the router stands is the plane pads: the vias are
placed last among drawn copper, where nothing moves any more, and 157 pads find no room. What T10 has to build
is therefore the middle: the plane vias put in while the traces can still move (in the maps, as sites with a
stub, which the proof above showed is carried as a routed via is), not before everything and not after the
drawing.


## 2026-12-10, 03:00: the trial: the plane vias laid in the maps when a variant has routed (`we.planes.stubs`)

**What it is** (`plan.PlaneStubs`, `Router.planeStubs`; off, `-Dwe.planes.stubs=true` with `--fanout-last`). No
plane via stands on the board while the signals route. When a variant has routed and drawn clean, each pad of a
plane net that its plane does not reach gets a connection of its own, as a way out of an array is one: one piece
from the pad, through gaps with room, to a new via at a place inside a plane of its net (the pour's outline less
half a via). The via is a site of the maps and the piece a trace like any other, so the board is drawn with them
and the traces beside them lie where the gaps leave them room. A stub whose drawing breaks a rule is taken out,
its place barred, and the pads tried again (`we.planes.stubs.rounds`, 4; then the pad is given up). Such a
connection counts as none (`Connection.plane`); the race keeps the stubs of the kept variant (`Kept.stubs`); a
routing gone on with loses them first (`PlaneStubs.clear`). After the race the vias placed among the drawn
copper (`Fanout.fanout`) pass the pads that have their stub, and the dead-end removal keeps the stubs' vias.

The search has no pad to go to: it starts at the pad with the pad itself as the goal and a bound of three times
the reach (`we.planes.stubs.reach`, 3 mm from the pad's centre), so it looks round the pad. Of the points a via
may stand at, those within the reach and inside a plane are tried in order of cost plus distance, at most
`we.planes.stubs.tries` (8) of them.

**Small board** (`RouterTest.aPlaneViaIsLaidInTheMapsWhenTheSignalsAreRouted`): the pad in the open gets its
stub and via; the pad at the edge, whose only place is in a triangle a straight trace runs along, gets none (no
room for a site there: a trace along an edge is not pushed off it). The five plane-via tests pass.

**A part of the mainboard** (the nine pairs' nets, `scratch-2026-12-06/round/mb18.nets`, 39 connections, seed 0,
`RouteSome` with the plane vias, 2 workers, `-Xmx4g`; `day9/stubs/`). 1011 pads of plane nets are not reached by
their plane when no via stands.

| Run | Jar | What | Routed | Plane vias | Plane pads left | Time, memory |
|---|---|---|---|---|---|---|
| `f0` | `rr-i` | defaults, the vias first | 38 / 39 | 697 first | 0 (16 joined by a trace) | 201 s, 4.3 GB |
| `l0` | `rr-i` | `--fanout-last` | 600 / 620 | 689 after | 19 | 8823 s, 3.4 GB |
| `s0b` | `rr-i` | the trial, first version | 179 / 184 | 593 to 618 stubs, 200 after | 18 | 304 s, 5.1 GB |
| `s1` | `rr-m` | the trial with the two mends below | 112 / 116 | 720 to 730 stubs, 145 after | 3 | 461 s, 4.7 GB |

(The routed counts have the plane joins and the traces of pads without a place in them: `--fanout-last` alone
makes 581 joins of this part and takes 2 h 27 min for them; with the stubs the pads are in their plane and the
joins are few.) Every run measures OK and the state check is silent. A round of stubs draws with 4 to 14
violations naming 4 to 9 stubs; the second or third round is clean.

**Why a pad got no stub, first version** (`w0`, one variant; 396 of 1011): no other pad of its net in its map
186, no point for a via found 125, no point within reach 41, the plan refused 29, no point inside a plane 12, no
place where the via fits 3. Two mends followed.

1. *The search went to the nearest other pad of the net and stopped there*, so it saw little (a capacitor's
   neighbour is half a millimetre away). With no pad to go to and a bound (`w1`): 728 stubs, 283 without (186 in
   no map, 61 no point within reach, 16 none inside a plane, 9 refused, 8 no point found, 3 no fit).
   The 186 "in no map" are pads that fixed copper of their net joins to a neighbour (+5V and BUS_5V mostly): the
   map holds them as one obstacle under another pad's name. They are the business of the later steps, as before.
2. *The pads that have no place for a via on the empty board* (no copper of the plane within reach, mostly) get
   a trace to copper of their net with the vias first (`Router.branches`), and `--fanout-last` skipped that step
   with the vias: 16 of the 18 pads left were exactly the 16 that `f0` joins by a trace. The trial now runs
   the first placing on the empty board without keeping its vias: a pad with no place there gets its trace
   as before, and a trace may end on a pad that had a place (it is to get its via). `w5`: 16 of 16 joined, 2 left.

**What is left** on this part (`s1`, 8 variants, the kept one): U8-25 (a trace of +3V3 in its way), J1604-180 and
J1604-186 ("36 places would be free but for the router's own": the pairs' traces). With the vias first those
vias stood before the traces came. These are the cases the trial cannot serve as it is: the trace would have to
be taken out and routed again round the via. 62 pads get no stub for want of a point within reach (35 of
connector J1) and are served by the vias placed after the drawing.

**More vias than with the vias first:** 729 stubs and 145 after against 697, since every pad gets its own stub
where the first placing lets pads share a via.

## 2026-12-10, 03:25: a denser part shows the rounds do not end (`j4s`), and the mend

The 51 nets round connector J1604 (`night8/j1604.nets`, seed 0, one variant, `rr-m.jar`): 716 stubs laid, 284
pads without a place (182 in no map, 62 no point within reach, 23 refused, 11 no point found, 4 none inside a
plane, 2 no fit). The drawing with the stubs takes 2.5 minutes a round here (the exact mending of the drawing,
`Exact.mend`; seconds on the nine pairs' part), and the rounds went: 13 violations naming 9 stubs, then "4
violations naming 2" in every round from the second to at least the seventh, with 2 more pads given up in each
round from the fifth. The 4 violations are between traces that a stub pushed aside; they name no stub, the
round laid them to the nearest stub, that stub was moved and then given up, and the next round laid them to the
next nearest. With 700 stubs that can go on for hours. (The run was left to go on, as every run is.)

**Mend** (`rr-o.jar`): a violation that names no stub is laid to the nearest stub in the first round only (it is
tried at another place); from the second round every stub within 1 mm times the rounds done
(`we.planes.stubs.near`) is given up at once. And a cap: eight rounds after `we.planes.stubs.rounds` no stub is
kept and the variant goes on without. The debug line now says each violation's kind, layer and place and
whether it is a stub's own.

## 2026-12-10, 06:20: the rounds on the denser part again, and the bench boards with the trial

**The 51 nets round J1604, one variant, the three rules for a violation that names no stub** (`day9/stubs/`):

| Run | Jar | A violation that names no stub is laid to | Rounds | Stubs kept | Given up |
|---|---|---|---|---|---|
| `j4s` | `rr-m` | the nearest stub, a round each | 22 (2.5 min each) | 678 | 39 |
| `j4p` | `rr-q` | every stub within 1 mm times the rounds done of the place; a cap of 12 rounds | 12, then none kept | 0 | all |
| `j4r` | `rr-r` | every stub whose via stands within 1 mm times the round of a trace the violation names | 5 | 653 | 64 |

`j4s` did end by itself, at its 22nd round. With the distance from the place (`j4p`) no stub was within 1, 2 or
3 mm of the four violations ("0 near"), the nearest was given up each round as before, and the cap took all the
stubs away. The four are spacing between two traces on B.Cu, at (125.9, -170.8) and (137.4, -159.7) in the
second round, and they move along the traces as stubs go ((125.9, -162.1) and (137.4, -158.2) in the fourth): a
trace that goes round a new via lies differently all along, so the stub at fault stands beside the trace, far
from the place. Laid to the stubs beside the named traces (`j4r`) the rounds went 13 violations naming 19, 11
naming 31, 4 naming 23, 4 naming 12, clean. That costs 64 stubs where one or two are at fault; which, would take
a drawing each to find. **The whole-board run that started at 05:35 has `rr-q`'s rule** (the cap may leave a
variant without stubs); `rr-r`'s is in the tree.

**After the stubs the plane joins are slow on this part**: `j4s` has been in `joinPlanes` (the last fill, a
drawing of the board each time) since 05:33 and is not done at 06:20; the nine pairs' part did not show it.

**The nine bench boards** (`day9/bench9.sh`, `rr-q.jar`, one at a time, `-Xmx6g`, `--workers 4 --portfolio 8`;
the defaults `d`, `--fanout-last` `l`, the trial `s`). Seven boards place no plane via and their SES is the
same with the trial as at the defaults, byte for byte (ALU, Micromouse2026PCB, RAM Selector Tree, Word of RAM,
blinkSP1, km11g-big, omnibone-bareboard). The two with plane vias:

| Board | Defaults | `--fanout-last` | The trial |
|---|---|---|---|
| km11g-small | 244 / 244, 70 vias first, no plane pad left, 68 s | 281 / 282 (a plane join open), 45 vias, 12 pads without room, 186 s | 252 / 252, 74 stubs and 2 vias after, no plane pad left, 80 s |
| ulx3s (the bench form, no project file) | 206 / 590, 115 vias, 38 pads without room, 108 s | 237 / 488, 100 vias, 203 pads without room, 95 s | 210 / 595, 117 stubs and 14 vias after, 44 pads without room, 104 s |

Every run measures OK. ulx3s's stubs drew clean in the first round in all eight variants (117 to 124 laid).
On km11g-small the trial is as good as the defaults; on the bench ulx3s (which no mode routes) it is near the
defaults and far from `--fanout-last` alone. The whole test suite: 324 tests, all passing (05:45).

**08:13:** the three runs on the part round J1604 (`j4s`, `j4p`, `j4r`) were stopped on the user's word ("Yes,
kill them"): all three had been in the plane joins for 1.5 to 2.5 hours (6.5 GB together), with the day's
memory limit coming at 09:00. Their stub rounds are in the table above; their end counts were not had, and the
run at the defaults that was to follow `j4s` (`j4f`) was not started.

## 2026-12-10, 09:30: the ceiling, seed 1 (`mb-n9-l1`): the same picture

`mb-n9-l1` ended at 09:27 after 9:55:27 (9.48 GB resident; `--heat 4`, `-Xmx8g`, `--fanout-last`,
`day9/rr-h.jar`; the night's other runs beside it). The measure: OK. 1670 / 1815 routed, 1853 vias, 73 062 tracks.

| | `mb-n9-d1` (vias first) | `mb-n9-l1` (vias last) |
|---|---|---|
| signal connections open, the router's count | 16 | 13 |
| open by KiCad in signal nets | 16 (15 nets) | 14 (14 nets) |
| open by KiCad in plane nets | 0 | 89 |
| open by KiCad in all | 16 | 103 (20 nets) |
| plane vias placed | 704 | 549 |
| plane pads with no room for a via | 16, all joined by a trace | 161 |

**Signals open by variant** (settled / finished, before the plane joins; `day9/variants.py`):

| Variant | `mb-n7-d1` finished | `mb-n9-l1` settled / finished | End, with the joins open |
|---|---|---|---|
| 0 | 20 | 6 / 18 | 168 |
| 1 | 31 | 1 / 6 | **143** (kept) |
| 2 | 30 | 7 / 13 | 143 |
| 3 | 19 | 0 / 7 | 144 |
| 4 | 34 | 2 / **4** | 168 |
| 5 | **16** | 14 / 24 | 146 |
| 6 | 24 | 0 / **4** | 160 |
| 7 | 20 | 19 / 24 | 194 |
| best, median | 16, 22 | **4**, 10 | |

Two variants settle with nothing open and two finish with 4 (the two pads no trace reaches, and two more). Over
both seeds: with no plane via on the board the best variant finishes with 2 and 4 signal connections open
against 17 and 16, the median with 17 and 10 against 27 and 22; and 157 and 161 plane pads then find no room
(KiCad: 96 and 89 open in the plane nets). The ceiling of seed 0 stands on the second seed. (`day9/kiopen.py`
splits KiCad's count by the kind of net.)

## 2026-12-10, 11:05: the whole mainboard with the trial (`mb-n9-s0`): the signals gain, the plane pads lose less

`mb-n9-s0`: seed 0, `--fanout-last -Dwe.planes.stubs=true`, `--workers 8 --heat 8`, `-Xmx16g`, the jar
`day9/rr-q.jar` (the rule of `j4p`: a violation that names no stub is laid to the stubs within 1 mm times the
round of its place, 12 rounds at most; the tree has `rr-r`'s rule since). Started 05:34:55, ended 11:00:29:
5:25:34, 18.21 GB resident. The measure of its session: OK. `day9/stubs9.out`; the user at 08:25, with the day's
limit coming: "Let it run."

| | `mb-n9-d0` (the defaults) | `mb-n9-l0` (`--fanout-last`) | `mb-n9-s0` (the trial) |
|---|---|---|---|
| routed, the router's count | 1224 / 1243 | 1664 / 1815 | 1359 / 1433 |
| signal connections open, the router's count | 17 | 18 | 6 |
| open by KiCad in signal nets | 18 (16 nets) | 20 (15 nets) | **6** (6 nets) |
| open by KiCad in plane nets | 0 | 96 | 56 (5 nets) |
| open by KiCad in all | **18** | 116 | 62 (11 nets) |
| plane vias: laid with the signals routed (stubs) | | | 561 |
| plane vias placed on the board (before / after) | 704 before | 559 after | 173 after |
| plane pads with no room for a via | 16, all joined by a trace | 157 | 81 (and the 16 joined by a trace) |
| vias, tracks | 1941, 61 383 | 2000, 77 774 | 2002, 71 315 |
| time | 1:52 (heat 8) | 8:45 (heat 4) | 5:25 (heat 8) |

The six signals open: MA5-L, SB1, /mpu/ETH_TRD3_N, /mpu/MPU_FPGA_DONE, /mpu/MPU_JTAG_TDO and one of the two no
trace reaches (/power/EXT_5V at U10-6; the router counts /mpu/MPU_3V3 too, which KiCad finds joined). Of the
15 nets open at the defaults only /mpu/MPU_3V3 is open here. By KiCad's list the plane nets' 56: +3V3 21, GND
17, +5V 10, BUS_5V 6, MGTAVTT 2, +1V0 none.

**By variant** (`day9/variants.py`; settled / finished are signals open before the stubs):

| Variant | settled / finished | Stub rounds | Stubs kept | Given up | Open at the end | Minutes |
|---|---|---|---|---|---|---|
| 0 | 17 / 13 | 7 | 579 | 15 | 74 | 134 |
| 1 | failed: the drawing check threw (below) | | | | | |
| 2 | 12 / 18 | 12, the cap | none | all | 149 | 321 |
| 3 | 15 / 24 | 6 | 590 | 12 | 80 | 123 |
| 4 | 13 / 16 | 7 | 578 | 17 | 81 | 135 |
| 5 | 16 / 18 | 9 | 569 | 33 | 95 | 133 |
| 6 | 15 / 21 | 6 | 577 | 18 | 87 | 124 |
| 7 | 8 / **6** | 10 | 561 | 32 | **72** (kept) | 143 |

What it shows:

- **The signals keep most of the ceiling's gain**: 6 open by KiCad against 18 at the defaults. But these
  variants are not `-l0`'s (its variant 0 finished with 2, here with 13): the 16 pads with no room on the empty
  board get their trace before the routing, as at the defaults, and that moves every variant. The median of
  `finished` here is 18, against 17 in `-l0` and 27 at the defaults; the best is 6 against 2 and 17. One seed.
- **The plane pads left are halved against `--fanout-last`, and are still the loss**: 81 pads without a via
  (KiCad: 56 connections) where the defaults leave none. In all, 62 open by KiCad against 18: **as a whole the
  board is worse with the trial than at the defaults.**
- **Where the pads without a stub come from** (the kept variant, of 1008 pads): 182 are in no map (merged with
  a neighbour by fixed copper: served by the neighbour's via); 101 find no point for a via from the pad (the
  traces round it leave no triangle with room); 69 where the plan refused the site; 49 with no point within
  3 mm; 8 where the via does not fit; 6 with no point inside a plane; 32 given up in the rounds. The old
  placing among the drawn traces then finds 173, and 81 stay: at U1 18, J1604 5, J1603 3, and by ones and twos
  at the level shifters' transistors (Q501, Q503, Q701, Q803), U801, U1302, U4, C64, C1606, RN1002.
- **The rounds end on the whole board**, in 6 to 10, at about a minute each, with 12 to 33 stubs given up; one
  variant of seven hit the cap and kept none, which also made it the slow one (321 minutes against 123 to 143:
  its plane joins had 600 pads to place among drawn traces, as in `-l0`). Without it the run would have taken
  about 2:25 against 1:52 at the defaults.

**A variant failed on an old fault of the drawing check, mended.** Variant 1 ended in
`IllegalStateException: getX called on empty Point` at `Drc$Live.check`, from the drawing after the
negotiation (`Router.afterDrawn`), not from the stubs: two pieces the predicate calls crossing, for which the
overlay gives no intersection, so the violation had no place to report. Both checks (`Drc.check` and
`Drc.Live.check`) have had that line since the first version; none of the night's ten other runs met it. Mended
(`Drc.crossingAt`: where the overlay gives nothing, the middle of the shortest line between the two, as for a
spacing violation). The race left the variant out with its `WARNING:` line, as decided on 2026-12-09.

**What this says for T10.** Laying the plane vias after the signals gets the signals routed; the plane pads
that then have no room are the price, and taking a stub out is not enough for them. What is not tried yet, in
the order it looks worth: (1) a stub as a connection of the negotiation, which can ask a trace to move (now a
stub takes only what is free, and 101 pads find nothing free); (2) the pads left given their via first in a
second routing (`we.planes.stubs.first` does that by hand: on the nine pairs' part it moved the loss to three
other pads); (3) the cap's fall-back should be the old placing with the stubs that drew clean kept, not none.

**11:22, the tree at the defaults is the last commit's routing.** The whole test suite on the tree with the
wire rule and `Drc.crossingAt`: 324 tests, all passing (11:11). The nine bench boards at the defaults with the
jar of 34a6330 (`day9/rr-h.jar`) and the tree's (`day9/rr-s.jar`), `day9/bench10.sh`: every SES the same byte
for byte, every run measuring OK. `tools/docs-check.sh`: OK (11:05).

## 2026-12-10, 11:50: T10 parked

**A third pass on the nine pairs' part** (`stubs/w7`, `day9/rr-s.jar`, one variant, the five pads left by the
two passes before given their via first, `stubs/first5.txt`): 111 / 117, 2 plane pads left (U8-25 again, which
the switch does not reach, and J1603-1, a new one), 253 s. Over three passes 3, 3, 2 pads left, each time
others: the part is too thin to judge by.

**The test that was prepared and not run**: the whole mainboard, seed 0, with the 80 pads `mb-n9-s0` left
(`day9/first/s0-left.txt`) given their via before the routing and the others after it (`day9/first.sh
mb-n10-a0 0 LIST 4 8g`: about 5 hours at heat 4, 9.5 GB). The rule for reading it, by KiCad's count against the
defaults' 18: 12 or fewer open in all, it works and what remains is the router finding the contested pads
itself; the signals back at 15 or more, or 30 or more open in plane nets, park; in between, one more pass with
both lists.

**Parked** (the user: "Agreed. Park T10, without any more runs"). My estimate when asked: one in three that
the test passes, one in five that T10 ends as a default that holds over seeds and Glasgow; a week or more of
work past the test; at best 8 to 10 connections of the mainboard's 18, for a run two to three times as long.
Against it: of the pads left, 18 are at U1 and 8 at J1603 / J1604, where the defaults lose signals too (U1 3,
J1603 3 of `mb-n9-d0`'s 17); the passes on the small part move the loss and do not end it; one seed. The trial
stays in the tree, off.
