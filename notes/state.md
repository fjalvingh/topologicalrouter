# Where the work stands

Rewritten when something changes; not a diary (the journal is). State of 2026-12-04, early morning. Run directories are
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
Open: ETH_TRD3 (no route without a sharp turn at its via), FPDI_CLK on ulx3s; the whole mainboard with all
of it to run. The whole mainboard on 25a93c2 (`mainboard-pairs4`): 1206/1243,
KiCad 1 skew error (PCIE_FPGA_TX) and no other; PCIE_MPU_TX lost there to the board's other nets (pairs3 laid it).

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
(not with `--fast`), `guardOnward`, `ownVias`, `arrayMarks`, `planes.count`.

## Candidates: off, waiting to be judged

| Switch | What it does | Measured | Owed |
|---|---|---|---|
| `-Dwe.atRule` | a passage exactly as wide as the rules ask takes its trace; routed vias at the rule | ulx3s 462 to 463 of 463; PCBWorld 108 (0054, 0099 lose at other openings); one PCBWorld board six times slower | the perturbed bench, the mainboard |
| `-Dwe.planes.join` | a group of a plane net's pads cut off by the routing is routed as a connection | ulx3s KiCad 1 to 5 open (was 25 to 27); km11g-small GND joined | the perturbed bench, the large boards |
| `-Dwe.giveBack.drawn` | after `giveBack` the state is drawn, and the room stays given back only if clean | km11g-small: the last fill could keep nothing in 3 variants of 8 without it | the perturbed bench, the large boards (it changes signal routing too) |
| `-Dwe.replan.more=N` | N more vias where each saves `replan.worth` (30) pitches; long via-free connections planned again | km11g-small 220 vias, length ratio 1.079 (223, 1.118); ALU 33 vias, 1.088 (2, 1.156) | whether the trade is wanted (the user); Glasgow |
| `-Dwe.pairs` | differential pairs routed as pairs (T8) | ulx3s and the mainboard's pairs alone, the whole mainboard once (above, `11-pairs.md`) | the perturbed ulx3s, Glasgow (the whole mainboard with all fixes: `mainboard-pairs3`, above) |
| `-Dwe.wideNarrow=1` | a wide wire pays for gates that take only a base trace | PCBWorld 107 either way; bench neutral; mainboard not worse, no gain | the user's decision |

With `planes.join` the count of open connections has the plane groups in it and the controls' has not: compare
signals and KiCad's count.

## Waiting for the user

- **The night's runs, started 2026-12-04 0:00** as agreed (`night3/night.sh [UNTIL]`, jar `night3/we-f.jar`, the tree of
  2026-12-03 before the rename): sets A = `atRule` (names `-e`), G = `giveBack.drawn` (`-g`), J = `atRule` +
  `planes.join` + `giveBack.drawn` (`-j`). In order: PCBWorld, PocketBeagle and ulx3s (eight variants, three
  seeds; ulx3s also with `planes.dear`, `t26-k-p8s*`); the perturbed bench (`Z4-atrule`, `Z4-giveback`,
  `Z4-join`, `Z4-replan` against `Z3-def`); the mainboard (`mainboard-j0..j2`, `-e0..e2` against `d30..d32`,
  then `-r0`, `-r1` with `replan.more=2`); Glasgow and CPArti (`-j0`, `-r0`, `-e0`); then `giveBack.drawn`
  alone on the mainboard. About 37 hours in that order; no step starts after UNTIL (default Saturday 08:30).
  `mainboard-j2` was killed (signal 9, 2026-12-04 10:32, after 19 min; no result): with it and `-e2` (2 x 16 GB)
  ran the pairs work's ulx3s, tests and subset beside them, too much at once. Runs again (the same `mb2.sh`,
  jar and switches) beside the night's `mainboard-g2`, when that starts. After the night: Glasgow and CPArti
  with and without `-Dwe.pairs` on 4474f68 (`night4/after.sh`: `glasgow-p0`/`-q0`, `cparti-p0`/`-q0`), the
  first runs of those boards with pairs.
- **The pairs phase, a question:** a pair only a few millimetres long (ulx3s /usb/FTD 2.8 mm, /usb/FPD, FPDI_CLK
  from its balls to the coupling capacitors beside U1, 2 mm) cannot be laid as a pair and stays open by the rule
  "not routed but reported": should such a pair be routed as two loose nets instead (`11-pairs.md`, "Too
  short to be laid")?
- **After the night:** which of `atRule`, `planes.join`, `giveBack.drawn`, `replan.more` become defaults;
  `wideNarrow`.
- **The pairs phase:** the questions are answered (`11-pairs.md`); left to confirm: the default skew 0.13 mm
  (the stricter of the mainboard's two limits).
- **To ask on Saturday 2026-12-05** (the user: "Can you store that question and ask me Saturday?"): how would they
  route MEM-START-L by hand on the mainboard (ours goes round the whole board, 597 mm for 183, crossed by 69 and
  80 traces on the two layers)? The mainboard's routed source (`ref/mainboard-designers.*`) routes it in 213 mm
  with 5 vias and gives its layers directions (F.Cu 57 % across, B.Cu 38 % up and down; ours runs every way on
  both). So the question is: should the router give each layer a preferred direction, for boards like this one?
  ("The mainboard as its source routes it", `notes/09-stock-taking.md`.) Measured on all four designers'
  boards ("Which way the traces run on each layer, on four boards", the same file): Glasgow gives its inner
  pair a direction each (In2.Cu 87 % across, In3.Cu 81 % up and down), ulx3s and CPArti none; ours never
  separates two layers, and is longest against theirs on exactly the two boards that do.
