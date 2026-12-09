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
`day9/night9b.sh` runs it on seeds 0 and 1 (`mb-n9-l0` / `-l1`), after `night9.sh`: not agreed, to be asked.
