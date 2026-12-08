# Where the work stands

Rewritten when something changes; not a diary (the journal is). State of 2026-12-06, evening. Run directories are
under `build/eval-2026-11-17/` unless they start with `build/perturb/`; they survive a reset, not `./gradlew clean`.
"Per variant" is the sum of open connections over the eight raced variants, the fairer comparison; "KiCad" is
KiCad's count of open connections with the zones filled.

## The phase

The common boards route fully first; the mainboard is the next phase and must not get worse (`decisions.md`). The
work of the last days: exactness against the rule (T18, `-Dwe.atRule`), planes cut by traces (T24,
`-Dwe.planes.join`), long ways round (T26). **Now: differential pairs routed as pairs** (T8, the user's
decision of 2026-12-03; `-Dwe.pairs`, off; the plan, the answers and every measurement in `11-pairs.md`).
Done: a pair as one wide net split into its two traces, pairs of vias, fan-in at ends whose pads are not side
by side (necked leads), ports for nets of more pads and ends nothing else serves, the skew tuned by meanders (round since 2026-12-06, `pairs.tune.round`),
pairs prized in legalising, P/N swap at a connector (`pairs.swap`, off), a last check of each pair's copper by
the rules where it is (`pairs.check`, on). ulx3s, its 13 pairs alone: 10 laid (9 in full), KiCad no error from
them; the whole ulx3s 413/464 with pairs (423/463 without; the difference is the pairs left out by rule).
Mainboard, its nine pairs alone: 17/23 connections (0c2db66; KiCad on that session: no clearance error, one
skew error, PCIE_FPGA_TX, a pad not reached). The whole mainboard with pairs: `mainboard-pairs0` 1207/1253 with
52 KiCad clearance errors; after the fixes (`mainboard-pairs2`, e8027ad) 1205/1243, **no clearance error**, 36
of 2358 open, 3 skew errors. Two of those (tuned pairs) came from KiCad measuring a side inside its via
straight from the centre; the tuner and the report now measure as KiCad does (`CadLength`, 2930652). A way
out's dangling tail on a pair's lead is cut (`cutBones`, 96dd26d, bench byte-identical). With both
(`mainboard-pairs3`): 1205/1243 as before, KiCad **1 skew error** (PCIE_FPGA_TX, a pad not reached, not tuned),
no other error. Then (25a93c2) the via pair's axis judged along the pieces, no turn sharper than a quarter at
a pair's via (`pairs.noTurnBack`, now on, judged by the taut string), the outer side bent round the other via
(`pairs.wrap`, on), no teardrops on a laid pair's leads: the pairs alone 19/23 (17; MPU_PCIE_RX laid), KiCad one
skew error (PCIE_FPGA_TX). A lead whose port and way-out end stand too near for the routing's map is joined
straight after the routing (`pairs.joinNear`): PCIE_FPGA_TX laid and tuned, the pairs alone 20/23 on three seeds,
KiCad no error. With the plane vias made (`RouteSome -Dfanout=true`, as on the whole board) ETH_TRD2/TRD0
were buried by ground vias in front of their J1603 ends: the vias now keep out of a pair end's way out
(`pairs.keepExits`), a side starts straight from its via's centre (`pairs.trimVia`), a meander keeps off
its own pads (`PairTune`), a way out joined only at its ball is left out (`cutBones.whole`, bench
byte-identical): the subset with plane vias 36/39 on three seeds (32), 8 of 9 pairs, KiCad no error.
The whole mainboard on 4f62b3e (`mainboard-pairs5`): 1216/1243, **7 of 9 pairs laid** (pairs4: 4), KiCad
26 open (pairs4 36, the control 25), one error: ETH_TRD2's skew (laid, "not tuned: no room for its meander").
On 2026-12-06 ETH_TRD1, lost on the subset since `planes.join` (a wrong "would cross" and a stretch on NECK_JACK's edge judged by its centre), laid again: 36/39, 8 of 9, three seeds, KiCad no error. With `planes.join` off and `atRule` on most pairs failed on GND vias at 0.1966 of 0.2 (the check measured the via's 16-gon, KiCad the circle): fixed, 35/39. Glasgow's U8 escape with pairs reproduced on U8's nets (45 open at U8 against 9; 115 min, too slow) and its LVDS corner (50 nets, 6 min without pairs). Open: PCIE_MPU_TX and ETH_TRD3 on the whole board (lost to other nets: a pair is not yet routed first),
ETH_TRD3 on the subset (a sharp turn at its via), FPDI_CLK on ulx3s. Routing a pair first (`pairs.first`,
off) laid 4 on the whole mainboard, one run: no gain seen. **Glasgow with pairs (first run, `glasgow-p0`):
1216/1333 against 1300/1330, KiCad 118 open against 31; 2 of 29 pairs laid, 17 wide nets not routed; 53 of
the 108 open at U8, whose ways out and dog-bones lose room to the pair ends placed first** (the next step). CPArti with pairs: 1 of its 2 USB_D laid, otherwise as without (421 to 424 of 488, KiCad 78
to 83); a left-out pair's pads lost their class's clearance (6 KiCad clearance errors, fixed: none).

## The baselines, with today's defaults

| Board | Run | Result |
|---|---|---|
| The perturbed bench (`boards/`, 9 boards x 9 perturbations) | `build/perturb/Z3-def` (byte-identical to `Z2-cc`) | complete but km11g-big (301 open over all variants), every SES clean. Compare over all variants (`tools/pall.py`), not the kept results |
| PCBWorld-Bench (109 small real boards) | `pw/d30-*`, margin 0.001, seeds 0 and 1 | 107 of 109 (0024, 0086 one connection each); 108 with `-Dwe.atRule` |
| The mainboard | `mainboard-d30`, `-d31`, `-d32` (`night2/mb4.sh`: `--heat 4`, `-Xmx8g`, 3:43 a seed) | 251 / 248 / 258 per variant, KiCad 25 / 25 / 27 of 2358, no clearance error |
| ulx3s from its KiCad source (`boards-large/ulx3s.*`) | `ulx3s/d41-*` | 423 to 425 of 463 signals; with `atRule` 462 or 463, KiCad still 23 to 35 open (the planes, T24); with `atRule` + `planes.join` + `giveBack.drawn` KiCad 1 to 5 |
| Glasgow | `glasgow-d40` (seed 0, heat 4, 5:23) | 1300 of 1330, KiCad 31 open of 1959, 39 open a variant; 90 starved thermal reliefs (T23) |
| CPArti (not in git) | `cparti-d60` (54 min) | 424 of 488, 471 per variant, KiCad 79 open of 1097; 49 starved thermal reliefs |
| PocketBeagle | `pbt/f-d40` (`pbt/pbfull.sh`, three seeds) | 115 open per variant |

Not a board of its own but known: km11g-small is complete and clean, yet leaves its GND pour in 11 groups (joined
with `planes.join` + `giveBack.drawn`: 247 of 247 in 70 s).

## The defaults

What is on, with its switch to go back, is in `docs/switches/` (a page a group): the margin 0.001, `padArcs`,
round pads turned, `cornerCut`, `grownBase`, `endsLeast`, `endsAlways`, `viaWideEnd`, `neckShut`, `bridge`,
`bridge.merged`, `severity`, early exact at 5 um, the corridor cap, `penLoad`, 8 repair rounds, `repLegal=try`
(not with `--fast`), `guardOnward`, `ownVias`, `arrayMarks`, `planes.count`; since 2026-12-05 (the user)
`giveBack.drawn`, `planes.join` and `atRule`; since 2026-12-06 (the user) `tieDeclared`; since 2026-12-07 (the user)
`viaPitches=46` (a via at 46 median pad pitches in every search, not 170; without `late`; 0 goes back: the
mainboard 1224 / 1225 routed against 1222 / 1214 on seeds 0 and 1, KiCad 18 / 16 open against 20 / 28; Glasgow 19
against 25; CPArti, PCBWorld, ulx3s the same; the perturbed bench's copper -2 to -9 %). The baselines above are
of the defaults before these: the controls of the night of 2026-12-05 to 06 (`night5`: `pw/n5-def`,
`build/perturb/Z5-def`, `mainboard-n5-c0`, `-c1`, `glasgow-n5-c`, `cparti-n5-c`) are the new baselines, less
`tieDeclared`, which changes only boards with copper of a footprint between pads of two nets (ulx3s: the same
routing, the teardrops at RP1 to RP3 clear). **Since `viaPitches=46` the control of the perturbed bench is `build/perturb/N-def`** (2026-12-07 night, `12-review-fixes.md`: km11g-big 396 of 396 on all nine runs, blinkSP1 58 (57 to 58) of 58, ulx3s 205 (204 to 206) of 590; with pairs `N-pairs` and `N-pairs3`); the mainboard's baselines at the default are `mb-n7-d0` and `mb-n7-d1` (heat 8: 1224 / 1225 of 1243, KiCad 18 / 16 open, 216 / 195 open a variant); Glasgow's nearest is `glasgow-n6-l` (46 with `late=8`: 1308 / 1334, KiCad 24).

## Candidates: off, waiting to be judged

| Switch | What it does | Measured | Owed |
|---|---|---|---|
| `-Dwe.viaPitches.late=K` | with `viaPitches`: the dear via until round K of the main negotiation, or its end when sooner; cheap for all after it (mended 2026-12-06 evening: it used to stay dear after a short negotiation and after the race). **On blinkSP1's own outline (`R-v46l8` against `R-def`, `notes/12-review-fixes.md`) it gains: 58 (57 to 58) of 58 against 57 (55 to 58), 2.0 open a variant against 3.9; the earlier figures of blinkSP1 here are of its bounding rectangle. And 46 from the first round does better still there (8 of 9 runs complete, 1.5 open a variant): `late` has lost the reason it was made for** | blinkSP1 at 46, K 8: 12 of 36 complete, 1.17 open a variant (the dear via 14 of 40, 1.10); the perturbed bench (`Z5-v46l8`): every kept result complete, km11g-big 13 of 36 variants complete (def 3 of 64), RAM Selector 36 of 36 | the mainboard (two seeds) and Glasgow: `night6/night.sh` |
| `-Dwe.replan.more=N` | N more vias where each saves `replan.worth` (30) pitches; long via-free connections planned again | perturbed bench: ALU 36 vias for 10 % less copper, RAM Selector +54 vias for -9 %, omnibone-bareboard -8 vias for +31 %, km11g-big worse; with J on the mainboard 238 / 270 (two seeds), KiCad 21 / 21; Glasgow KiCad 21 (J 25) | whether the trade is wanted (the user) |
| `-Dwe.pairs` | differential pairs routed as pairs (T8) | ulx3s and the mainboard's pairs alone, the whole mainboard once (above, `11-pairs.md`) | the perturbed ulx3s, Glasgow (the whole mainboard with all fixes: `mainboard-pairs3`, above) |
| `-Dwe.pairs.again` | with pairs: pairs left open are routed as two loose nets in a further routing; the routing with the fewest open is kept. **It needs more heap than a routing without it** (it keeps the best result: the mainboard ran out of 8 GB, `mb-n7-pa0`) | the corner at U8: 3 open (as without pairs) against 34. With the two below, 2026-12-08 (`11-pairs.md`): **the mainboard** (`mb-n7-pa0b`, seed 0) 1223 / 1243, 196 open a variant, KiCad 19, against pairs alone 1220, 255, 21, but 5 pairs laid against 7; **Glasgow** (`glasgow-n7-pa`) 1287 / 1334, KiCad 45 open against 118 with pairs alone and 24 without pairs, no pair laid; the perturbed ulx3s (`N-pairs3` against `N-pairs`) more routed in 4 of 9, fewer in none, 2.3 times the time | Glasgow with `pairs.loose` as well (the ADC pairs with no end are ten of its open connections: `adc-l` 192 / 193 as without pairs); further mainboard seeds; its heap |
| `-Dwe.pairs.boneFirst` | with pairs: an end deep in a ball array starts at a port on a layer below, its balls get dog-bones | the corner at U8 with `again`, two seeds: 3 pairs laid against 1 to 2, never more open; the whole boards: as `again` | as `again` |
| `-Dwe.pairs.viaAhead=COS` | with pairs: the search is offered no via point behind the pad (the turn sharper than COS) | the corner: the time down 36 % (0) to 44 % (-0.5), the result as before; the whole boards: as `again` | as `again` |
| `-Dwe.pairs.first` | with pairs: a pair's connection placed before single nets (commit, reroute, fill) | the whole mainboard, one run: 4 pairs laid, KiCad 33 (without: 7, 26) | more runs if it is to be judged; the pairs' losses first |
| `-Dwe.wideNarrow=1` | a wide wire pays for gates that take only a base trace | PCBWorld 107 either way; bench neutral; mainboard not worse, no gain | the user's decision |

With `planes.join` the count of open connections has the plane groups in it and the controls' has not: compare
signals and KiCad's count.

## Waiting for the user

- **The review's fixes (2026-12-06 evening, `notes/12-review-fixes.md`), uncommitted:** the speed fixes and the
  corrections that change no routing (the perturbed bench byte-identical on eight boards), blinkSP1 read with
  its own outline (**its baseline is now `build/perturb/R-def`: 57 of 58, 2 of 9 runs complete; the control of
  the bench is `R-def`, the eight other boards as `Z5-def`**), the exit status, the pairs' join, and fixes
  behind switches being judged (`we.x.hist`, `we.x.hold`, `we.x.paths`, `we.x.restore`, `we.x.catchUp`,
  `we.x.viaApart`). Committed as 8e0a897. The switches' sets on the bench (2026-12-06 evening): `x.hist`
  gains on blinkSP1 and km11g-big and harms no kept result; `x.hold` and the three of `x.paths` leave all 81
  runs byte-identical. **Waiting: let the five that change nothing on the bench in as plain code, or first a
  mainboard night (seeds 0, 1) with all six against tonight's `mb-n6-l0/l1`?**
- **The state check now reports (T3):** no mainboard run has been made with it yet. A subset first, then the
  whole board with `-Dwe.check.local=true`: if it fires, that comes before everything else.
- **Pairs, the corner at U8 (2026-12-07):** with `pairs.again`, `pairs.boneFirst` and `pairs.viaAhead=-0.5` the
  corner ends as without pairs (3 open) with three of sixteen pairs laid, in 25 to 27 min (9 without pairs).
  The pair there is 0.65 mm wide where a trace is 0.09 mm: most pairs have no way as one net. To decide: these
  three as defaults of `pairs`, after a whole board each (running: the mainboard with pairs).

- **The night of 2026-12-06 to 07** (`night6/night.sh`, waiter started again): its results to read and journal
  (CLAUDE.md, "Now"), with the whole mainboard with pairs (`mb-n6-p0`) beside the via runs.
- **The five `we.x.*` corrections stay switches** (the user, 2026-12-07): on the mainboard, seeds 0 and 1, they
  gain nothing (4 fewer routed, 4 to 6 more open by KiCad both times; `notes/12-review-fixes.md`). Glasgow with
  them is not run.
- **The pairs phase (T8):** next is Glasgow's escape at U8 with pairs (53 of its 108 open there), reproduced on
  U8's LVDS corner (`scratch-2026-12-06/u8/corner.nets`, 38 open at U8 against 2) but 46 min a run with pairs
  (6 without): first the time, or a smaller set. The join's part of that time is mended (1075 s -> 111 s on
  the whole board); the corner is still 40 min, in the race (`notes/11-pairs.md`, the last entry). `pairs` stays off until it does not cost the board's other nets.
- **The site:** `main` is pushed and the site rebuilt by the user (2026-12-05).
- `replan.more` (a trade of vias for copper) and `wideNarrow`: the user's decision, no hurry.
