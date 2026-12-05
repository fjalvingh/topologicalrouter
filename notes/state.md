# Where the work stands

Rewritten when something changes; not a diary (the journal is). State of 2026-12-05, evening. Run directories are
under `build/eval-2026-11-17/` unless they start with `build/perturb/`; they survive a reset, not `./gradlew clean`.
"Per variant" is the sum of open connections over the eight raced variants, the fairer comparison; "KiCad" is
KiCad's count of open connections with the zones filled.

## The phase

The common boards route fully first; the mainboard is the next phase and must not get worse (`decisions.md`). The
work of the last days: exactness against the rule (T18, `-Dwe.atRule`), planes cut by traces (T24,
`-Dwe.planes.join`), long ways round (T26). **Now: differential pairs routed as pairs** (T8, the user's
decision of 2026-12-03; `-Dwe.pairs`, off; the plan, the answers and every measurement in `11-pairs.md`).
Done: a pair as one wide net split into its two traces, pairs of vias, fan-in at ends whose pads are not side
by side (necked leads), ports for nets of more pads and ends nothing else serves, the skew tuned by meanders,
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
Open: PCIE_MPU_TX and ETH_TRD3 on the whole board (lost to other nets: a pair is not yet routed first),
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
`giveBack.drawn`, `planes.join` and `atRule`. The baselines above are of the defaults before these three: the
next runs of each board are the new baselines.

## Candidates: off, waiting to be judged

| Switch | What it does | Measured | Owed |
|---|---|---|---|
| `-Dwe.viaPitches=N` | a via costs N median pad pitches in every search, not 170 (`--cost viaCost=30` on the mainboard = 46) | mainboard three seeds with `viaCost=30`: 215.7 per variant against 244.7 (z -2.45), KiCad 23.0 against 25.0, vias +1.5 % (2026-12-05) | the night of 2026-12-05 to 06 (`night5/night.sh`): PCBWorld at 30, 46, 70; perturbed bench at the same; mainboard seeds 0, 1 at 46; ulx3s, Glasgow, CPArti at 46 |
| `-Dwe.tieDeclared` | a footprint's copper between pads of two nets is a net tie only where the footprint declares one; else whole, of no net (T27) | IoTest, RouterTest | ulx3s whole run after the night (`night5/after.sh`): KiCad's errors at RP1 to RP3 gone? |
| `-Dwe.replan.more=N` | N more vias where each saves `replan.worth` (30) pitches; long via-free connections planned again | perturbed bench: ALU 36 vias for 10 % less copper, RAM Selector +54 vias for -9 %, omnibone-bareboard -8 vias for +31 %, km11g-big worse; with J on the mainboard 238 / 270 (two seeds), KiCad 21 / 21; Glasgow KiCad 21 (J 25) | whether the trade is wanted (the user) |
| `-Dwe.pairs` | differential pairs routed as pairs (T8) | ulx3s and the mainboard's pairs alone, the whole mainboard once (above, `11-pairs.md`) | the perturbed ulx3s, Glasgow (the whole mainboard with all fixes: `mainboard-pairs3`, above) |
| `-Dwe.pairs.first` | with pairs: a pair's connection placed before single nets (commit, reroute, fill) | the whole mainboard, one run: 4 pairs laid, KiCad 33 (without: 7, 26) | more runs if it is to be judged; the pairs' losses first |
| `-Dwe.wideNarrow=1` | a wide wire pays for gates that take only a base trace | PCBWorld 107 either way; bench neutral; mainboard not worse, no gain | the user's decision |

With `planes.join` the count of open connections has the plane groups in it and the controls' has not: compare
signals and KiCad's count.

## Waiting for the user

- **The via price (T26):** `-Dwe.viaPitches=N` (2026-12-05) prices a via in pad pitches. The night of
  2026-12-05 to 06 measures it at 30, 46 and 70 (`night5/night.sh`); then the choice of a default.
- **T27 (the solder jumpers):** the teardrops' fault mended (always on, bench byte-identical); `tieDeclared`
  waits on its ulx3s run (`night5/after.sh`, after the night).
- **The pairs phase (T8):** next is Glasgow's escape at U8 with pairs (53 of its 108 open there); `pairs` stays
  off until it does not cost the board's other nets.
- **The site:** `main` is pushed and the site rebuilt by the user (2026-12-05).
- `replan.more` (a trade of vias for copper) and `wideNarrow`: the user's decision, no hurry.
