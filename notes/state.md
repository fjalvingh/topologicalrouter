# Where the work stands

Rewritten when something changes; not a diary (the journal is). State of 2026-12-08, evening. Run directories are
under `build/eval-2026-11-17/` unless they start with `build/perturb/`; they survive a reset, not `./gradlew clean`.
"Per variant" is the sum of open connections over the eight raced variants, the fairer comparison; "KiCad" is
KiCad's count of open connections with the zones filled.

## The phase

The common boards route fully first; the mainboard is the next phase and must not get worse (`decisions.md`).
**Now: differential pairs routed as pairs** (T8, the user's decision of 2026-12-03; `-Dwe.pairs`, off; the plan,
the answers and every measurement in `11-pairs.md`). `pairs` stays off until it does not cost the board's other
nets.

Built: a pair as one wide net split into its two traces, pairs of vias, fan-in at ends whose pads are not side by
side, ports, the skew tuned by round meanders, a last check of each pair's copper as KiCad measures it
(`pairs.check`), and the trial switches of 2026-12-07 (`pairs.again`, `pairs.boneFirst`, `pairs.viaAhead`; with
`pairs.again.passes`, in the tree since 2026-12-08). Where it stands:

| Test | Without pairs | Pairs alone | Pairs and the three |
|---|---|---|---|
| The mainboard's nine pairs alone (`round/mb18.nets`, plane vias) | | 36 / 39, 8 of 9 laid, KiCad no error | all nine laid |
| The whole mainboard, seed 0 | `mb-n6-l0` 1225 / 1243, 193 a variant, KiCad 15 | `mb-n6-p0` 1220, 255, KiCad 21, 7 of 9 laid | `mb-n7-pa0b` 1223, 196, KiCad 19, 5 of 9 laid |
| Glasgow whole | `glasgow-n6-l` 1308 / 1334, KiCad 24 | `glasgow-p0` 1216, KiCad 118, 2 of 29 laid | `glasgow-n7-pa` 1287, KiCad 45, none laid; with `loose`, the plain via (`glasgow-n8-p4`) 1302 / 1338, KiCad 30, 1 of 29 laid |
| Glasgow's LVDS corner at U8 (`u8/corner.nets`, 50 nets) | 3 open | 34 open | 3 open, 3 of 16 laid (older jar) |
| Glasgow's ADC nets (`u8/adc.nets`) | 192 / 193 | | 182 / 195; with `pairs.loose` 192 / 193 |

(Those whole-board runs are of the via at 46 with `late=8`, heat 8, and one further routing, not two.) **On whole
boards the pairs lose to the other nets**: the three bring the board's count most of the way back but lay fewer
pairs, and on Glasgow none. Two causes are known: a pair is 0.65 mm wide where Glasgow's trace is 0.09 mm, so in
the LVDS corner most pairs have no way as one net; and pairs with no end (Glasgow's ADC) are left out unless
`pairs.loose` is on. **The causes, run by run** (`11-pairs.md`, 2026-12-08): on the mainboard ETH_TRD3 at J1603 (6 of 8
whole runs, every subset run; not the facing of the ends: `faceApart` changed nothing and is out), and the drawing
of two wide traces side by side at J1604 (6 cases). **Glasgow with the four** (`glasgow-n8-p4`, 2026-12-08): KiCad 30 open
against 19 without pairs, 1 pair laid: not a gain. **`pairs.neck`** (2026-12-08 night): the J1604 subset 117/118 with all 9 laid
against 115/118 and 8 (ETH_TRD3 at J1603 laid narrowed), every seed, KiCad no error; off unchanged byte for byte.
**The whole mainboard with it** (pairs alone, `mb-n8-p0`…`-p4` against `mb-n8-k0`…`-k4`, 2026-12-09): ETH_TRD3 laid in
5 of 5 (0 of 5 without), 37 pairs laid of 45 against 35, KiCad no clearance error; **but** routed 1218.4 against
1221.2, KiCad 23.8 open against 20.8: the loss moves to the PCIe pairs. Not a gain yet. In two seeds ETH_TRD2 was
refused by a false clearance error of the pair check (another pair's wide net drawn at its full width in its
neck), mended (d4a894c): seeds 1 and 3 again (`mb-n8-f1`, `-f3`) lay ETH_TRD2, +2 routed and -2 KiCad open
each. **Five seeds with the mend:** 1219.2 routed, KiCad 23.0, 39 pairs laid, against 1221.2, 20.8, 35 without the
neck: the gap is 2 connections and 2.2 open a seed. **The loss is of plain nets at U1, not of the pairs**
(2026-12-09, by cause over the ten runs: pairs' connections open 6 against 10; plain connections with an end at
U1 33 against 15, elsewhere none lost; the ways out laid before the routing the same). **Without the neck in
`NECK_U1` the loss is gone** (the night of 2026-12-09, five seeds, `mb-n9-x0`…`-x4`, a scratch jar with
`-Dwe.x.neckNot=NECK_U1`; `11-pairs.md`): routed 1221.4, KiCad 20.4 open, 38 pairs laid, ETH_TRD3 in all five,
against 1221.2, 20.8, 35 without any neck. The neck at the connectors is a gain by itself; what to make of it
(the neck only where it helps a pair reach its pads, or `NECK_U1`'s made harmless) is open. `PairTune.near` draws
another pair's wide net narrow in its neck too (T30, done; it was latent). `faceApart`
(no effect on any test, the SES the same) was taken out on 2026-12-09 (the user; `tried.md`).

## The baselines, at today's defaults

| Board | Run | Result |
|---|---|---|
| The perturbed bench (`boards/`, 9 boards x 9 perturbations) | `build/perturb/N-def` (2026-12-07) | km11g-big 396 of 396 on all nine, blinkSP1 58 (57 to 58) of 58, the others complete but ulx3s's bench copy (205 of 590, as ever); no violation. With pairs: `N-pairs`, `N-pairs3`. Compare over all variants (`tools/pall.py`) |
| PCBWorld-Bench (109 small real boards) | `pw/n5-v46` | 108 clean, 2 open (0024, 0086) |
| The mainboard | `mb-n7-d0`, `mb-n7-d1` (`night7/base.sh`: `--heat 8`, `-Xmx16g`, 1:41 a seed) | 1224 / 1225 of 1243, 216 / 195 a variant, KiCad 18 / 16 open of 2358; KiCad's only errors the pairs' skew (8, 9: the pairs routed as single nets) |
| ulx3s from its KiCad source (`boards-large/ulx3s.*`) | `ulx3s/n5-v46` | 488 of 488 (463 signals and the plane joins), KiCad 1 open, 14 min |
| Glasgow | `glasgow-n5-v` (seed 0, heat 4) | 1313 of 1334, 247 a variant, KiCad 19 open; 95 starved thermal reliefs (T23) |
| CPArti (not in git) | `cparti-n5-v` | 443 of 513, 556 a variant, KiCad 61 open |
| PocketBeagle | `pbt/f-d40` (`pbt/pbfull.sh`, three seeds) | 115 open per variant (before the recent defaults) |

The mainboard's and Glasgow's runs at 46 with `late=8` (`mb-n6-l0`, `-l1`, `glasgow-n6-l`) are the controls of the
pairs runs above. Not a board of its own but known: km11g-small is complete and clean, yet leaves its GND pour in 11
groups (joined with `planes.join` + `giveBack.drawn`: 247 of 247 in 70 s).

## The defaults

What is on, with its switch to go back, is in `docs/switches/` (a page a group): the margin 0.001, `padArcs`,
round pads turned, `cornerCut`, `grownBase`, `endsLeast`, `endsAlways`, `viaWideEnd`, `neckShut`, `bridge`,
`bridge.merged`, `severity`, early exact at 5 um, the corridor cap, `penLoad`, 8 repair rounds, `repLegal=try`
(not with `--fast`), `guardOnward`, `ownVias`, `arrayMarks`, `planes.count`; since 2026-12-05 (the user)
`giveBack.drawn`, `planes.join` and `atRule`; since 2026-12-06 `tieDeclared`; since 2026-12-07 `viaPitches=46`
(a via at 46 median pad pitches in every search, not 170; 0 goes back).

## Candidates: off, waiting to be judged

| Switch | What it does | Measured | Owed |
|---|---|---|---|
| `-Dwe.pairs` | differential pairs routed as pairs (T8) | above | not a gain on whole boards yet |
| `-Dwe.pairs.again` (`.passes=N`, 2) | with pairs: pairs left open are routed as two loose nets in a further routing; the routing with the fewest open is kept. **Needs more heap** (it keeps the best result: the mainboard at heat 8 ran out of 8 GB, took 22.6 GB under `-Xmx20g`) | above; the perturbed ulx3s (`N-pairs3` against `N-pairs`) more routed in 4 of 9, fewer in none, 2.3 times the time | Glasgow with `pairs.loose` too (running); further mainboard seeds |
| `-Dwe.pairs.boneFirst` | with pairs: an end deep in a ball array starts at a port on a layer below, its balls get dog-bones | the corner with `again`, two seeds: 3 pairs laid against 1 to 2, never more open | as `again` |
| `-Dwe.pairs.viaAhead=COS` | with pairs: no via point behind the pad (a turn sharper than COS) | the corner: time down 36 to 44 %, the result as before | as `again` |
| `-Dwe.pairs.loose` (knob) | with pairs: a pair that cannot be routed as one is routed as two nets | Glasgow's ADC: 192 / 193 as without pairs (182 without it) | the whole Glasgow with the four switches: not a gain (KiCad 30 open against 19, 2026-12-08 night) |
| `-Dwe.pairs.neck` | with pairs: inside a rule area whose rules give the pair a narrower width or gap (the mainboard's `NECK_*`), the wide net is routed narrow (0.301 against 0.614) in the area less a band, the sides move in at 45 degrees in the band and are drawn narrow inside the area | the J1604 subset: all 9 laid against 8, +2 routed a seed; the whole mainboard, five seeds: ETH_TRD3 laid in all, but 2 fewer routed and 2.2 more open by KiCad with the check mended (above); without the neck in `NECK_U1` (a scratch property) the board counts are those of no neck and ETH_TRD3 stays laid | the neck taken only where it helps (not in the FPGA's area), as a feature; then five seeds again |
| `-Dwe.pairs.first` | with pairs: a pair's connection placed before single nets | the whole mainboard, one run: 4 pairs laid, KiCad 33 (without: 7, 26) | more runs if it is to be judged |
| `-Dwe.replan.more=N` | N more vias where each saves `replan.worth` (30) pitches | ALU 36 vias for 10 % less copper, omnibone-bareboard -8 vias for +31 %, km11g-big worse; the mainboard not worse | a knob, off (the user, 2026-12-08): no runs planned |
| `-Dwe.wideNarrow=1` | a wide wire pays for gates that take only a base trace | PCBWorld 107 either way; bench neutral; mainboard no gain | a knob, off (the user, 2026-12-08): no runs planned |
| `we.x.hist`, `x.hold`, `x.paths`, `x.restore`, `x.catchUp`, `x.viaApart` | the review's corrections (`12-review-fixes.md`) | the bench: `x.hist` gains on blinkSP1 and km11g-big, the others byte-identical; the mainboard, two seeds: 4 fewer routed, 4 to 6 more open by KiCad | they stay switches (the user, 2026-12-07); Glasgow not run |

With `planes.join` the count of open connections has the plane groups in it and older controls' have not: compare
signals and KiCad's count.

## Waiting for the user

- **Glasgow's figures are of the wrong sizes** (found 2026-12-10, `11-pairs.md`): the router took the net
  class's via (0.45 / 0.3) and pair (0.2 wide, gap 0.25), the designers used 0.3 / 0.2 for 1500 of 1532 vias and
  pairs 0.09 wide (0.28 mm over all, which is what passes between two balls of U8). The baseline
  `glasgow-n5-v` and every pairs result on Glasgow are to be measured again with the designers' sizes before
  anything is concluded from that board. The copy with those sizes: `day10/glv` (`glpv` with the designers'
  29 pairs locked); `boards-large/` is as it was. **Its 29 pairs alone at those sizes** (2026-12-10, four
  mends: `11-pairs.md`): all 16 pairs of the FPGA laid as pairs (15 whole, Z6 a lead-in open), 197 of 206,
  measured clean; 12 before the mends, 3 with the class's sizes. Left: Z6's lead-in, Vin of banks A and C
  ("P and N would cross at an end").
- **Pairs, the bar** (the user, 2026-12-10): the pairs phase is judged against the pairs laid by hand and
  locked with the rest routed, not against each net routed by itself (which no board with pairs can use).
  The mainboard with the designer's nine pairs locked (`day10/mbp/`), seed 0, `mb-n10-h0`: **1209 of 1226,
  KiCad 16 open** (all in signal nets), the nine pairs as laid by hand, against 18 at the defaults with no
  pair and 20.4 with the pairs phase (`11-pairs.md`, 2026-12-10 19:05; 2:17 at heat 4). With the router's
  own nine pairs of seed 0 locked instead (`day10/own/mb0`, `mb-n10-o0`): **1202 of 1227, KiCad 23 open** (22 in
  signal nets, 1 in a plane net; 2:33 at heat 4; 21:45). One seed each: the router's pairs leave the rest
  seven connections worse than the designer's. A kept trace joins its pads since that day (it was routed a
  second time before). Owed: more seeds of both (`mb-n10-h1` at heat 4 from 21:47, the rest in the night),
  Glasgow's the same way (`day10/night10.sh`).
- **T10 is parked** (the user, 2026-12-10: "Park T10, without any more runs"; `14-own-vias.md`). What is known:
  with no plane via on the board the mainboard's signals route far better (`--fanout-last`, two seeds: the best
  of 8 variants 2 and 4 open, the median 17 and 10, against 17 / 27 and 16 / 22 with the vias first), but 157 and
  161 plane pads then find no room. The trial (`-Dwe.planes.stubs=true` with `--fanout-last`; `plan.PlaneStubs`,
  `Router.planeStubs`; 7e699b3) lays each plane pad's via when a variant has routed: on the whole mainboard
  (`mb-n9-s0`, one seed, 5:25) KiCad 6 open in signal nets against 18, but 56 in plane nets (81 pads) against
  none. It stays in the tree, off. Why parked: a third of the pads left are at the FPGA and the MPU's
  connectors, where the defaults lose their signals too; on a small part, the contested pads' vias placed first
  moved the loss to other pads (3, 3, 2 left over three passes); and a default would be a week or more away,
  for 8 to 10 connections at best and a run two to three times as long. A whole-board test of the contested
  pads' vias first was prepared and not run (`day9/first.sh`, `day9/first/s0-left.txt`).
- **The night of 2026-12-09 is read** (`day9/night9.out`): the baseline with the day's jar is `mb-n7-d0` /
  `-d1` byte for byte (`12-review-fixes.md`); the neck without `NECK_U1` over five seeds has the board counts
  of no neck and keeps ETH_TRD3 (above, `11-pairs.md`); `mb-n9-k0` is `mb-n8-k0`'s routing but for one tuned
  trace's meander.

## Owed, not urgent

- From 2026-12-09 (`12-review-fixes.md`): the argument errors `commit` takes for a refused plan are one kind
  on every whole run of the night ("no room for a via site at this point of the triangle", 6800 to 9300 a run):
  T3's catch can be narrowed to it (make it a `Refused`; a speed-only change, the bench to compare). With pairs,
  the note "a pair routed as one would turn back at it" was in none of the five neck runs: still unseen.
  Whether a pair's reported lengths move (now measured with the given board's pads) is not looked at.
- The router's own drawing check and an area's edge: the independent check now takes a trace's areas from its
  copper, as KiCad does (2026-12-09); whether the drawing check takes them by the centre line is not looked at (it
  matters only where an area asks more than elsewhere).

- The bench's times old against new on a quiet machine (`fix1/quiet1.sh`; the run of 2026-12-08 had a mainboard
  beside it: large boards 11 to 31 % faster, every SES identical).
- The review's state check (its T3, `-Dwe.check.local`): done. Four whole mainboard runs had it on (`mb-n6-a0`,
  `mb-n7-d0`, `-d1`, `mb-n7-pa0b`), and it never fired.
