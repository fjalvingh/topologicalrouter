# Tried and not kept

What was measured and taken out, so that it is not tried again without a new reason. One line or two an idea:
what it was, what it gave, where the patch and the evidence are. The patches are in `build/eval-2026-11-17/`
(ignored by git); "in the tree" means the code is there behind an experiment switch that is off. Journal files
are in `notes/`; "plan 2.x" is `improvement-plan-1.md`, removed on 2026-12-03 (git has it, e.g. at 445c0ca).

## Vias and the plan (2026-11-08)

- **A layer-aware spanning tree** (a penalty on pad pairs that share no layer): blinkSP1's vias are top-to-top
  connections under the board, not the tree; ulx3s 69 vias against 68. Removed; no patch (plan 2.2).
- **Room reserved for open connections** (the Python's 12.8): with vias in the key and `unvia`, nothing is left
  open that a reservation could win, even at edge clearance 1.5 mm (plan 2.6).
- **A higher `viaCost`**: outside the measured plateau worse both ways (the Python's 12.6).
- **Vias only after single-layer routing has settled**: 46 against 48 connections (the Python's 12.7).
- **The exact search** (each gate crossed once): on RAM Selector Tree one run in two doubled its vias; only as
  part of one search over all layers (plan 2.7).
- **Racing all eight variants** on a board the first heat completes: almost no gain for twice the time (plan 2.1).

## The search and its speed (2026-11-19 to 21)

- **The search held to a window round its connection** (`--cost window=1`): a fifth faster, somewhat worse on the
  mainboard (571 open per variant against 558; twice as many balls of U1 shut in). `rep/window.patch`.
- **Searches of a batch on idle cores; the search's heap in one array; batches of more than one connection**
  (`--cost batch=N`): no gain; a batch is one connection. `rep/share.patch`, `rep/grid-and-share.patch`
  (`notes/03-speed.md`).

## The repair and the drawing, before the ways out (2026-11-20 to 22)

- **A violation held against the connection instead of narrowing the gate**: fewer routed in 9 runs of the bench,
  more in none; the violation moves with the connection. `rep/shut/shut.patch`.
- **The drawing fixes B and D** (a disc for a via just beyond a side; the guard for a foreign wire's pad exit at
  the nearest corner): lose on top of the ways out (475 -> 505 open per variant). `rep/draw2.patch` with
  `rep/guard.json`.
- **The realizer's own repair of a violation** (a cut disc): measured, 109 violations left at 96, 10 drawings
  clean and 7 worse a round; a cut disc mostly asks for room that is not there.
- **Trace code for the drawing**: `rep/broke/trace.patch` (`-Dwe.trace.pass=true`, `-Dwe.trace.wire=N`), a tool.

## The BGA work (2026-11-21 to 23)

- **An open connection made between other pads of its two pieces**: no effect (a search runs along its own net's
  copper for next to nothing). `brk/retarget.patch`.
- **A plan's piece found again beside its own new vias**, instead of the plan refused: loses, with a crossing.
  `brk/commit-research.patch`.
- **Plane vias that prefer a place closing no passage**: mixed (four fewer on rings 1 and 2, two more on the
  level-shifter cells, a plane pad lost on both). `brk/planevias-open-passages.patch`.
- **Two end areas a net** (its narrowest pads, and the rest): costs BUS_5V_F a connection.
  `brk/two-end-areas.patch`. The right form came later: a row of pins is one pad, each group of end areas its own
  width (`Router.rows`, `Router.ends`).
- **The negotiation ripping a via's connection** with the wires of the gap the via makes over-full: loses on the
  bench (km11g-big fewer in 5 of 9, ulx3s fewer in 5). `brk/rip-vias.patch`.
- **The ways out on the far layer**: in the tree, off (`--breakout-back`); lose on the mainboard (KiCad 36 against
  33 open, 375 against 328 per variant).
- **An end narrowed only where another net's copper is near** (220eda2, reverted): a 2 mm trace leaving a small pad
  at an angle cuts the corner of the pad beside it. Done right only if a needless narrowing shows (T16).
- **Ways out drawn back where they fence the room in front of the next parts**: PocketBeagle walled 13 -> 1, but
  every variant worse over three seeds. `night/bo-only.patch` (`notes/07-night-2026-11-22.md`).
- **Pairs routed coupled, a first stage** (two nets side by side through the same gaps): on the 18 pair nets 6 of 9
  laid as one, on a 135-net part 3 of 9 and two connections fewer. Postponed by the user (T8). `pairs2/pairs2.patch`.

## Convergence: the negotiation and the repair (2026-11-23 to 27)

In the tree, off (`we.t1.*`, `we.t9.*`); all of them as one patch, `t1/night-t1-all.patch`
(`notes/07-night-2026-11-22.md`, "Morning report"):

- **Each negotiation round judged by its settle** (`judge`): worse on three subsets, slower.
- **A gate's excess ripped only; blockers only when nothing is over-full** (`ripExcess`, `blockers`): worse on the
  union subset.
- **A via keeping a wire's room from every corner** (`viaRoom`): `level` 29 -> 13, but the perturbed bench loses
  (km11g-big 225 -> 284).
- **The repair going back to its best round** (`bestRepair`): the bench loses on km11g-big.
- **A via ripped that squeezes a wire alone on a gate for 3 rounds** (`squeeze`): the bench a little better, the
  mainboard over three seeds 321 against 317 per variant, a quarter slower.
- **The price cap at 100 and history 3x** (`cap`, `hist`): the negotiation ends with fewer open, the result does
  not follow. **Cap 1000 with stall 40** (2026-11-28): PocketBeagle settled -25 %, the mainboard no gain, 2.5 to 4
  times slower, out of memory at heat 8 (`notes/09-stock-taking.md`).

The drawing, the night of 2026-11-24 to 25 (`draw/night-draw-all.patch`, switches off; `notes/08-drawing.md` 8.3
to 8.11): **near discs, outline-neighbour discs, apex discs, `cutCap`, `cutRoom`, `portal`** (each worse: the pull
follows any disc it is given); **the gentle repair, the repair without blockers, ripped wires first in the repair**
(worse); **more repair rounds** (then no change); **no drawing repair** (much worse). **Withdrawal**
(`-Dwe.t1.withdraw`): a little better (293 against 317 per variant over three seeds), kept off by the user as
marginal.

The router's repair, the night of 2026-11-26 to 27 (`notes/08-drawing.md` section 11), out or without effect on
the mainboard: **neighbours ripped before violators** (`repRip=excess`), **violators routed first**
(`repOrder=viol`), **the blockers only of what the repair opened** (`repBlk=new`). **A repair that leaves alone what
was open before the drawing** (`repOld=skip`, 2026-12-01): PocketBeagle 122 against 123, `level` 29 against 16.

## Exactness, widths and the map (2026-11-28 to 12-03)

- **`--margin 0`**: D3-A 83 against 86 (8 lost to KiCad clearance errors 0.5 to 4 um short). **Outward buffers**:
  no gain. **Round corners only where two mitres close a passage**: no gain (`notes/09-stock-taking.md`).
- **Round corners everywhere** (`-Dwe.inflateRound=8 -Dwe.inflateRoundAll=true`, in the tree, off): with the
  turned polygon PCBWorld 105 either way (other boards fail), PocketBeagle 157 against 150 open per variant in four
  to five times the time. Kept out of the defaults and of `--fast` by the user.
- **The exact step and `exitEdge`** (`-Dwe.exact`, `-Dwe.exitEdge`, off): add nothing beside `padArcs`; the early
  form at 5 um is on.
- **A via's keep-off taken off the gates beyond its own spokes**: PocketBeagle 190 to 204 open per variant against
  35 to 46, PCBWorld 105 against 106. The fault it aimed at (0086) needs the width of the way through the triangle
  beside the via (T17). `t9/viareach.patch`.
- **A via site's vertices given the board's base** (`-Dwe.grownSites`, in the tree, off): the U1 subset 121 open
  per variant against 64.
- **`-Dwe.mitreLimit=1.0`** (every corner cut): the map half as large again, PCBWorld 108 with one lucky variant.
- **The ground ring joined apart** (`-Dwe.ringApart`, off): 0024's routes still run bar to bar.
- **The margin 0.003 on the mainboard** (`m30`, `m31`): 286 / 274 against 280 / 248 per variant, leaning worse.
- **`wideNarrow=1`** with the corner cut on the mainboard (`cw0..cw2`): not worse, no gain; on the perturbed bench
  nothing more or less routed. Still for the user to decide (T21).
- **The layer rule for planes** (`-Dwe.planes.dear=K`, off): on ulx3s a third less trace on In1.Cu, but the end no
  better and slower; the traces cut GND on In2.Cu instead. The night of 2026-12-03 has it once more.

## The price of a via (2026-12-05 to 08)

- **`-Dwe.viaPitches.late=K`** (the dear via of 170 pitches for the first K rounds of the main negotiation, then the
  default of 46; taken out 2026-12-08, the user: "Take it out"). Made for blinkSP1, which lost with the cheap via
  from the start (K 8: 12 of 36 variants complete, 1.17 open a variant, against 14 of 40 and 1.10 with the dear via).
  Under the default of 46: the mainboard undecided against plain 46 (`mb-n6-l0`, `-l1` against `mb-n7-d0`, `-d1`),
  Glasgow and blinkSP1 worse. The code (`CostParams.late`, `viaLate`, `VIA_LATE_ROUND`, `Router.Kept.viaLate`, the
  calls in `Router` and `Ripup`) is in git before the commit that takes it out (5deaa20). The bench check of the
  removal (`night8/bench.sh`, 2026-12-08): the nine bench boards' SES the same byte for byte.

## Differential pairs (2026-12-08 to 10)

- **`-Dwe.pairs.faceApart=K`** (of a pair's two ways, the one that turns no end towards another pair's end straight
  across goes first; made for J1603, where ETH_TRD1's end faced into the channel ETH_TRD3 needs; taken out
  2026-12-09, the user: "Yes, take it out"). With K 8, on the nine pairs alone (`face.sh`, `fc`/`fk`) and the J1604
  subset (`face2.sh`, `jp`/`jf`), seeds 0 to 2: the SES the same byte for byte; the way it put first was the one the
  router took first anyway. ETH_TRD3 at J1603 is laid by `pairs.neck` instead. The code (`FACE_APART`, `Nominal`,
  `nominals`, `facingOthers`, the reordering in `PairNets.join`) and `PairFaceTest`: in git at 1eb2bb9 to 8002e55,
  and `night8/face-apart.patch` (applied, it puts them back). The removal leaves the code as before 1eb2bb9 there.

- **`-Dwe.pairs.portUncrossed=true`** and **`-Dwe.pairs.portWay=true`** (two trials of 2026-12-10 for a port
  whose lead-in stays open, made for Glasgow's Z6, a pair twisted between its ends; both taken out the same
  evening). The first put a port's places whose two lead-ins, drawn straight from each pad to its port, do not
  cross before the others; the second also put places to which a pad has no way on the port's layer last
  (`wayIn`). On Glasgow's 29 pairs alone at the designers' sizes, seed 0 (`glown/gu` and `gw` against `gy`), both
  the same: Z6 laid whole, Z10's port moved to a place its lead-in cannot reach; 21 of 29 as pairs and 197
  routed in all three. Neither sign tells a working place beforehand (a ball with a dog-bone is reached from
  its via, not along the layer). The patches: `day10/port-uncrossed.patch` (12 lines in `PairNets.portOn`) and
  `day10/port-way.patch` (95 lines, `wayIn` too). What is left to try is by the outcome: a lead-in open after
  the routing, then another place (`notes/11-pairs.md`, 2026-12-10 19:15).
