# RubberRouter (`rr`): notes for continuing work

The router's name is RubberRouter, `rr` for short (the user, 2026-12-03); before that it was "WeaveEngine
(Java)", which is the Python project's name and stays that in the journal. Package `to.etc.rr`, program `rr`,
jar `build/libs/rr-1.0.0-all.jar`, environment `RR_OPTS`, `RR_WORKERS`, `RR_CHECK_UNDO`. The `-Dwe.*` switches
keep their prefix, and the SES and DSN files still say `host_cad weaveengine` (the parity fixtures). **Jars
built before the rename (all of `build/eval-2026-11-17/`) have the classes as `to.etc.weaveengine.*`: the
scripts there name that package and work only with those jars.**

The README covers the router, its options and the benchmarks.
The documentation is in `docs/`, one directory with an `index.md` a page, because it is also published as part of
the author's website (sigeto, `~/git/fjalvingh.github.io`, by an `include.txt` there; check it with
`tools/docs-check.sh`; the site's section is `software/rubberrouter/`). Only how the router is used and how it works goes there; plans, notes and build or
developer documents stay out of `docs/`. `docs/using/` is how it is used (moved there from the README);
`docs/architecture/` covers the pipeline and the packages; `docs/routing-explained/` explains the ideas
step by step with pictures (the map, capacity, the search, vias, the drawing).
`DEVELOPMENT.md` explains how a change is judged.
`docs/switches/` lists every `-Dwe.*` switch by group, with its default and status (a page a group):
when a switch is added, or becomes a default, or is taken out, change its line there too.
`improvement-plan-1.md` records the route-quality work and the real boards (section 5; section 9 is the
short account of 2026-11-25 to 2026-12-03 with a table of where each board stands).
This file holds the working rules and where things stand; the journal of how it got there, with every
measurement, is in `notes/` (index: `notes/README.md`). Read the part you need, not all of it.
When something is learnt, put the conclusion here (a line) and the evidence in the journal.

## Start here (state on 2026-12-03, evening; the entries below are in the order of the days, the newest last)

- **Right now (2026-12-03, about 17:30, before the user reset the machine):** everything is committed (the last
  commit is the evening's update of the documents: README, `docs/architecture.md`, `docs/development.md`,
  `notes/README.md`, `improvement-plan-1.md` section 9, this entry); 280 tests; nothing is running. **The night's runs are
  prepared and wait for the user's word** (the last entry of this section). **A question is stored for the user
  for Saturday 2026-12-05** (the entry before it). Still for the user to decide, after the night: which of
  `atRule`, `planes.join`, `giveBack.drawn`, `replan.more` become defaults; `wideNarrow`; whether pairs become
  the next phase after the planes. The session's scratch folder (in `/tmp`, gone after a reset) is copied to
  `build/eval-2026-11-17/scratchpad-2026-12-03/`: where the notes say "the scratchpad", look there. Everything
  else the notes name is under `build/` (survives a reset, not `./gradlew clean`).

- **Committed on 2026-11-22:** the width rule (a38839e; the user's words: "Trace widths cannot be reduced except as
  defined earlier, as a single trace to a single component, or as part of a rule." and "Narrowing inside a
  courtyard is fine, as long as it ends in there; a 2mm trace should not narrow there, pass through, and widen to
  2mm."); two boards in `boards-large/` (Glasgow, PocketBeagle; CPArti is there too but not in git: its repository
  states no licence); **a via is its net class's own** (`Rules.netVia`; dog-bones fall back to the board's smallest
  where the class's does not fit); **fixed copper holds all of a trace's round ends** (`Geo.stroke`); **the pours on
  layers that carry traces sorted** (`plan.Pours`: island = its net's copper, a pad of it; flood = joins nothing;
  a net with islands only is routed as traces; `--pours-as-planes` for the old way). 250 tests.
  Patches and jars of each step: `build/eval-2026-11-17/vias/` (`we-vias.jar`, `we-stroke.jar`, `we-pours.jar`).
- **Later on 2026-11-22, committed:** 3e9dab6 (a pour round other nets' through-hole pads only is a plane: the
  first pour rule broke ulx3s's inner planes), 220eda2 (an end narrowed only where another net's copper is near:
  BUS_5V_F, SD_3V3, MGTAVCC lose their end areas), c7bcdcb (a dog-bone whose via touches a used pad of its net is
  kept: U1-H12's via on C1516-1 was dropped, the ball left bare and unreported), 93a753b (a power net's balls of
  an array each joined from outside it, the user's option (a); the 0.14 mm copper inside U1 stays ~58 mm: a
  0.6 mm trace fits neither between balls nor between dog-bone vias). 255 tests at 93a753b.
  **In the tree, not committed:** the report of how much of each such power net is drawn narrower than its class
  (`Router`, after `stats.powered`), and **220eda2 reverted** (254 tests).
- **All of it on the mainboard (`mainboard-n43`, 93a753b + report, 1:55): worse.** KiCad 46 open (44 / 2) against
  w2's 27; per variant 421 against 340 (more in 7 of 8); 4 pads unreachable (w2: 1); no clearance violation.
  220eda2 is the cause of the power-end failures (subset `ends43/`: 3e9dab6 routes all, 220eda2 leaves BUS_5V_F
  R26-1 -> Q2-5 open): a 2 mm trace leaving a small pad at an angle cuts the corner of the pad beside it (F1-2 ->
  R27 past F1-1), which `overhangs` does not see. The right rule: the trunk keeps its width, a branch to a single
  component necks along its own way (a width per end area, not per net). About 25 of the new opens are U1
  signals: runs `mainboard-n44a` (220eda2 reverted) and `mainboard-n44b` (also `Context.power` false, the
  power-ball rule off) started 18:35 to tell 93a753b from the class vias.
- **The night of 2026-11-22 to 23 (`notes/07-night-2026-11-22.md`, patches and jars in `build/eval-2026-11-17/night/`):**
  **One mainboard run moves by about 50 per variant between seeds** (E with seed 0 and 1: 395 and 345, KiCad 42
  and 39 open): every single-run comparison of the day (w2 340, A 382, B 370, C 353 all-default vias, D 398) is
  within that spread; compare versions over several `--seed`s. D (e3b6e4f reverted) brought its violation back:
  e3b6e4f stays. In the tree, not committed (256 tests; bench byte-identical with every step): **220eda2 reverted**;
  **a row of a net's pins is one pad to the ends, and each group of end areas has its own width** (`Router.rows`,
  `Router.ends`: BUS_5V_F 2 mm up to and along Q2's pins, 0.8 near F1/R26/R27; MPU_3V3 0.175 only near U1304);
  **more vias where a trace wider than its via changes layer** (`plan.Stitch`, `--one-via`; on the mainboard BUS_5V
  and +5V get theirs, measured clean); **a dog-bone's via is the board's smallest** (it carries what its ball does;
  the classes' 0.6 mm vias took U1's channels; the evidence, C against A, is within the noise).
  Tried and out: ways out drawn back where they fence the room in front of the next parts (PocketBeagle walled
  13 -> 1 but every variant worse over three seeds: `night/bo-only.patch`).
  Of the user's issues of 2026-11-22: 1c (R1401 -> C1719) one F.Cu trace now, BUS_5V_PRESENT has no via by C22 any
  more, R52 is joined by a via 1.3 mm away; 1a and the vias are done by the tree's changes.
  **Over seeds: w2 (a38839e) 348 per variant (340 / 381 / 324), KiCad 33.7; E (the tree) 374 (395 / 345 / 370 /
  385), KiCad 38.0.** E leans 25 behind (not significant, t ~1.3; no gain either). The opens are scattered (of five
  runs one connection is open in four, six in three).
  Glasgow routed once (`night/glasgow-E`): 1282 / 1336, KiCad 54 open, no DRC clearance error; 22 of its opens
  are "the via it needs does not fit". Our check's one "violation" there was a net tie: **`Obstacle.tied`, the
  check lets a net tie's nets touch its copper** (as KiCad does; the router unchanged). 256 tests.
- **2026-11-23, committed:** 6167085 (a pad edge takes every wire of its own net, `TopoState.ownPadEdge`: T1's first
  cause) and 2c2d4d7 (its notes). 258 tests.
- **The night of 2026-11-23 to 24 (T1, convergence; `notes/07-night-2026-11-22.md`, from "The night of 2026-11-23
  to 24" to the "Morning report"):** six changes to the negotiation and the repair, none kept (see T1 and "Measured
  and taken out"). **Committed on 2026-11-24, as experiment switches:** all off by default (`-Dwe.t1.judge`, `ripExcess`,
  `blockers`, `squeeze`, `cap`, `hist`, `dump` in `Ripup`; `we.t1.viaRoom` in `Kernel`; `we.t1.bestRepair`,
  `we.t1.kinds` in `Router`); 258 tests pass; with them off the SES is byte-identical to 6167085's on ALU, Micromouse2026PCB, Word of RAM,
  blinkSP1, km11g-small and omnibone-bareboard (the three long boards not re-run). All of them as
  one patch: `build/eval-2026-11-17/t1/night-t1-all.patch`; jars and the subset scripts in `t1/`.

- **The night of 2026-11-24 to 25 (T9, the drawing; `notes/08-drawing.md`, its "Morning report"):** of what the
  first drawing breaks on the BGA subset, 83 % could have been drawn (`we.t1.split`); the drawing's repair makes
  clearance and crossings as it mends spacing; added discs make it worse (the pull follows any disc). **Withdrawal
  (`-Dwe.t1.withdraw`, off):** a wire a repair round made worse loses the repair's discs; drawings a fifth cleaner,
  the bench alike (km11g-big better in 2 of 9), the mainboard 279 / 328 against 320 / 329 per variant (seeds 0, 1;
  KiCad 29 / 30 against 30 / 32); seed 2 (`mainboard-wd2`) 272 against 302, KiCad 26 against 29: over three seeds
  293 against 317, KiCad 28.3 against 30.3, fewer open in 17 of 24 variant pairs (more in 4).
  **Decided (the user, 2026-11-25): withdrawal stays off for now ("its effect seems to be marginal"); the work
  goes to the drawing itself** (T9: room is there, the drawing fails to use it). Nothing committed; 258 tests; with the switches
  off the SES byte-identical on seven bench boards. Patch: `build/eval-2026-11-17/draw/night-draw-all.patch`.
- **2026-11-25 evening and the night to 26 (T9 then the router's repair; `notes/08-drawing.md` section 9):**
  **the way of working (the user): a step that gets better is kept; then the next step is studied for why it does
  not do better with the better input** (memory `step-by-step-improvement`). In the tree, not committed, **both on
  by default**: (1) **the cap** (`Relax.corridorCap`, `-Dwe.t1.corridor=false` off): a disc the drawing's repair
  adds holds only as far as the trace's corridor lets it move; the first drawing a third cleaner on `level` (717
  against 1051 violations), the end the same (90 against 88), the perturbed bench the same (`P-corridor`).
  (2) **`penalise` narrows only a gate where the wires take room** (`Router.PEN_LOAD`, `-Dwe.t1.penLoad=false`
  off): it narrowed gates between two pads of the wire's own net (load 0), which moved nothing; the 23 violations
  that stood through every repair round were all of that kind. `level` finished **77 against 88** (18 / 37 / 22),
  violations after the repair 58 -> 10; the perturbed bench the same (`Q-penload`). **The repair replay**
  (`-Dwe.t9.replay=NAME:KEY=VALUE,...;...`, `Router.afterDrawn`, `Context.exp`): each variant runs everything
  after the first drawing once per configuration on the same saved input (checked exact but for one variant of
  24, `notes` 9.4). 258 tests. Measurements: `we.t1.splitAll`, `splitStuck`.
- **The night of 2026-11-25 to 26 (`notes/08-drawing.md` section 10):** the mainboard with the cap and `penLoad`
  (`mainboard-pl0/1/2`): **298 per variant against 317** over three seeds (fewer in 14 of 24 pairs), KiCad 32.3
  against 30.3 (noise), a fifth slower. **pl0 had two vias of two nets 0.107 mm apart (KiCad's clearance error);
  cause: `Slide` takes a via back untested beside one that moved next to its place, and neither check measured via
  against via.** Fixed in the tree (`Slide.goingBack`); the bench byte-identical on seven boards, km11g-small's old
  SES had such a pair too (0.183, rule 0.2). `io.Check` now measures via to via (`viaToVia`, local rules
  respected; agrees with KiCad on the mainboard runs). The router's `Drc` still does not. Debug: `-Dwe.check.vias`.
  The repair's opens are mostly the violators themselves (`-Dwe.t9.newOpen`); **8 repair rounds**
  (`-Dwe.t1.drcRounds=8`): `level` 71 against 77, every seed fewer, no slower; the perturbed set with the Slide fix
  (`R-slide-r8`) the same on every board: **8 rounds are now the default** (`-Dwe.t1.drcRounds=4` the old way).
  On the mainboard (`mainboard-r80`, `-r81`, fix + 8 rounds): 316 / 285 per variant against 310 / 288, KiCad 30 / 27
  against 30 / 33, no clearance error, via-via ok: the same within the noise (rounds 5 to 8 run in few variants).
  **Where it loses now:** settled 243 / 259 -> finished 310 / 285; the first repair round adds ~90 open, the
  refine gives back 60 to 90 (notes 10.5). Not committed; 261 tests; patch `draw/night3-all.patch`.
- **The night of 2026-11-26 to 27 (the router's repair; `notes/08-drawing.md` section 11):** **on the mainboard no
  repair negotiation round ever beats its round 0** (0 of 166 and more): the negotiation's best snapshot is the
  state after `penalise`, so there the repair is `penalise` + `legalise` (on `level` it does pay: without it 148 against 71 open over three seeds, with `repLegal=try` 116 against 66).
  Hence out or without effect on the mainboard: neighbours ripped before violators (`repRip=excess`), violators
  routed first (`repOrder=viol`; the union subset 205 -> 150 but the mainboard identical), the blockers only of
  what the repair opened (`repBlk=new`; `level` worse, mainboard byte-identical). **Kept candidate:
  `-Dwe.t9.repLegal=try` (`Ripup.tryLegalise`, off by default):** before `legalise` rips, each over-full gate's
  wires (in no violation first, shorter first) are tried elsewhere with room on every gate; the first that fits
  stays, a wire moves once a call. `level` 66 against 71, the union 49 against 56, the perturbed bench routed the
  same, km11g-big variant sum 217 against 257 (`T-trylegal`), 5 to 25 % slower there; **the mainboard over three
  seeds 280 per variant against 299 (286 / 276 / 278 against 316 / 285 / 297), KiCad 28.7 against 30.3, fewer in
  17 of 24 pairs**, no slower. tl0 had two vias of one route 0.176 mm apart (holes overlapping): **fixed in the
  tree, on (`Context.OWN_VIAS`, `-Dwe.t9.ownVias=false`):** commit refuses a plan whose new vias stand nearer than
  drill + `holeToHole` to each other (the search kept a via off standing vias only); six bench boards
  byte-identical. `mainboard-ov0` (fix + `repLegal=try`, seed 0): clean, 283 per variant, KiCad 25. Not committed.
- **2026-11-27 to 28 (`notes/09-stock-taking.md`): faster tests, the main negotiation, then the common boards first.**
  Fast tests: `-Dwe.stopAt=drawn` (stop after the first drawing; the mainboard's settled count in 75 min equals the
  full run's), `-Dwe.stageTimes=true`, PocketBeagle `--no-breakout` 3 seeds in ~95 s (`pbt/pbtest.sh`). **The price
  cap and stall limit together (`-Dwe.t1.cap=1000 -Dwe.neg.stall=40`, off):** PocketBeagle settled -25 % (153 / 157
  against 209 / 203 on seeds 0-2 / 3-5), full run 149 against 188; km11g-big better on the perturbed bench; **the
  mainboard no gain** (seed 0 settled 256 against 243; the negotiation ends with 73 to 141 gates over-full instead
  of 207 to 319, the settle gives it back), 2.5 to 4 times slower and out of 16 GB at `--heat 8`. So PocketBeagle is
  no stand-in for the mainboard's negotiation. The mainboard never gets under 73 over-full gates in any variant;
  every other board reaches 0 in some variant.
  **Decided (the user, 2026-11-28): make the common boards route fully first; what is known to make the mainboard
  (a lot) worse goes behind a switch; the mainboard is the next phase.**
  **The common-board test: PCBWorld-Bench** (109 small real boards, from `~/git/routing/examples/autorouter-bench`;
  clean pass = KiCad DRC without error and nothing unconnected; `build/eval-2026-11-17/pw/pw.sh JAR RUN PAR [ARGS]`,
  ~7 min): the tree before **D3-A 86 / 99, D3-B 8 / 10**; now **87 / 99 and 9 / 10** (Freerouting 0.75 / 0.64,
  DeepPCB 0.93 / 0.80 as published). Committed fixes: `Locals.parts` keeps an overlay's polygons and falls back to
  `OverlayNGRobust` where the classic overlay throws (two D3-B boards crashed); a copper text's box by KiCad's
  stroke-font advance per character (`Kicad.ADVANCE`; "AC_IN" was boxed 1.7 times its width and buried a pad;
  `-Dwe.oldText` the old way). Bench byte-identical with both. **ulx3s from its KiCad source** (`boards-large/ulx3s.*`):
  the old DSN's keepouts were pour-only rule areas; it routes 335 / 480, 135 of U1's balls walled in.
  **What is left points at exactness (T18):** designs routed at exactly the rule need the last micrometres the
  router's caution takes (0024: 4 um of slack; ulx3s: gap 0.400, a trace needs 0.381, with the 0.01 margin 0.401).
  `--margin 0`: D3-A 83 (4 won, 8 lost to KiCad clearance errors 0.5 to 4 um short); ulx3s 389 / 480 but violations.
  The shortfalls come from the drawing (simplification, the relaxation's tolerance, `Drc` accepting max(1 um,
  0.8 x margin)), not from the buffers (outward buffers tried: no gain).
- **The night of 2026-11-28 to 29 (T18 on the common boards; `notes/09-stock-taking.md`, "The night of 2026-11-28"):**
  in the tree, not committed, all off by default unless said: **`-Dwe.exact`** (the last step: every trace measured
  against the rules themselves and pushed where it is short by up to 20 um; a local push, a chain push for a trace
  squeezed between one that cannot move and a third, `Drc.Live` for speed: RAM Selector Tree 4643 s -> 374 s, SES
  byte-identical), **`-Dwe.padArcs`**, **`-Dwe.exitEdge`**, **`-Dwe.severity`** (a rule the project ignores is not kept;
  now also `solder_mask_bridge`), **`-Dwe.inflateRound=8 -Dwe.inflateRoundAll=true`** (the map's copper grown with round
  corners, convex shapes by hand with exact sides, `Inflate.tangent`: the limited mitres stand a tenth out at every
  corner and make every gate narrower than the copper leaves it). **On by default: `Exits` edge anchors** (a pad across
  the board edge is joined in the middle of its copper on the board; the bench byte-identical). `Perturb --margin M`.
  **PCBWorld: D3-A 96 / 99, D3-B 10 / 10, no DRC error** with all of them (margin 0 or 0.001; 0.001 leaves no
  sub-micrometre shortfall on the bench boards, margin 0 does); without round corners 93 + 9. The fails: 0024 and 0203
  have references that fail KiCad's DRC themselves (we route 0203 cleanly), 0045 (2.5 um, torn up by the repair), 0086.
  **Later that night: `-Dwe.exact.early=true -Dwe.exact.earlyMost=0.005`** (the exact step also right after each drawing,
  before the repair judges it, but only for what is at most 5 um short; at 20 um it trades 0045 for 0203):
  **PCBWorld 97 / 99 + 10 / 10 on seeds 0 and 1, no DRC error** (only 0024 and 0086 fail); the bench the same on eight
  boards, km11g-big within its spread (variant sums over two seeds 104 against 122).
  **`-Dwe.bridge`** (off): a pad no trace can leave (its same-net neighbour so near that the map merges them) joined
  by a straight trace at its net's width to the nearest pad of its net, where that keeps every clearance: blinkSP1
  58 / 58 (was 58 / 59), 0086's C2-1 reached (the board still 4 open).
  **The cost of round corners:** 2.5 times the map's triangles, the larger bench boards about twice as slow
  (RAM Selector Tree 732 s against 505 s side by side). Only where two mitres close a passage: no gain. **For the user to
  decide:** which become defaults (round corners perhaps not for the mainboard), margin 0.001.
  **The morning runs:** `mainboard-t18` (the set without round corners, margin 0.001, seed 0): 311 per variant
  against `ov0`'s 283, KiCad 28 against 25, no clearance error, a third slower: **no gain on the mainboard** (one
  seed, within the noise, leaning worse). Perturbed, all with margin 0.001: `W-t18` (the set with round corners)
  against `U-base` (defaults): km11g-big fewer in 4 of 5 (394 against 398), blinkSP1 fewer in 2, ulx3s more in 3;
  `X-em5b` (W's set + early exact 5 um + bridge): against W km11g-big more in 5 of 9 and fewer in 2, blinkSP1 58 / 58
  in all; against `U-base` ulx3s more in 3 of 5, **km11g-big still fewer in 4 of 5 (395 against 398)**, the larger
  boards 2 to 3 times slower. Which switch costs km11g-big is not measured apart yet.
  **Decided (the user, 2026-11-29): on by default `severity`, `bridge` and early exact at 5 um** (`=false` each the
  old way); `exact`, `padArcs`, `exitEdge`, round corners stay off; the margin stays 0.01, PCBWorld is run with
  `--margin 0.001` (the smaller margin decided later).
- **2026-11-30 (short runs; `notes/09-stock-taking.md`, its last section):** the new defaults alone: **PCBWorld
  94 / 99 + 9 / 10 at margin 0.01** (was 87 + 9), no DRC error; the perturbed bench the same as `U-base` in all 81
  runs (`Y-def-fast`, `Y-def-big`), no slower; the mainboard not run. **`--margin 0.001` needs `padArcs` /
  `exitEdge`:** without them (with `exact` or not) five boards get KiCad clearance errors (89 + 10); with them 93 + 10,
  with round corners too 97 + 10. At margin 0.01 round corners trade boards (94 + 10) and the other switches change
  nothing. Only round corners cost time (km11g-small 65 s -> 176 s); `exact` and `exitEdge` leave km11g-small's SES
  byte-identical, `padArcs` and the margin change it. Per-switch runs: `build/eval-2026-11-17/sw/sw.sh JAR OUT BOARD`.
- **The night of 2026-11-30 to 12-01 (runs only, no code changed; `notes/09-stock-taking.md`, "Morning report,
  2026-12-01"):** **the three defaults do not make the mainboard worse** (`mainboard-d10..d12`: 311 / 281 / 299 per
  variant against `r80..r82`'s 316 / 285 / 297, KiCad 29 / 27 / 28 against 30 / 27 / 34). **`padArcs` is what makes a
  smaller margin safe; `exact` and `exitEdge` add nothing beside it.** With `padArcs`, by margin: PCBWorld 105 of 109
  at 0.003 and 0.002, 104 at 0.0015, 103 at 0.001 (defaults 103; each the same on seeds 0 and 1); ulx3s from its
  KiCad source 336 / 480 down to 0.002 and **387 to 389 at 0.0015 and 0.001** (30 to 45 min against 2); PocketBeagle
  170 to 195 open per variant summed over three seeds against 215; the perturbed bench neutral (`Z-p3`, `Z-p15`,
  `Z-p1`; km11g-big 6 to 9 % more copper, not explained); **the mainboard the same within the noise** (`p30..p32` at
  0.003: 306 / 309 / 302, KiCad 25 / 37 / 25; `p10..p12` at 0.001: 278 / 324 / 275, KiCad 21 / 35 / 27; no clearance
  error). ulx3s's ball gaps are shut at 0.003 by the corners of the map's grown shapes (round corners open them, 389,
  in 2:58 h): **next, grow round pads exactly.** Scripts: `ulx3s/u.sh`, `pbt/pbfull.sh`, `draw/mb2.sh`.
  **Decided (the user, 2026-12-01): `padArcs` on by default (`-Dwe.padArcs=false` the old way) and the margin
  0.001 by default** (`Cli`, `Settings`, `Perturb.MARGIN`; `--margin 0.01` the old way). The new baseline sets:
  `build/perturb/Z-p1` (the perturbed bench), `mainboard-p10..p12`, `pw/d1-m1p` (PCBWorld 93 / 99 + 10 / 10).
  The parity tests read the pads the file's or the Python's way (`Dsn.readDsn(path, layers, heldArcs, flatOnAxes)`).
- **2026-12-01, in the tree, not committed (263 tests; `notes/09-stock-taking.md`, its last section): round pads
  turned (`Pad.FLAT_ON_AXES`, on; `-Dwe.roundPads=false` the old way).** A round pad's 16-gon had a corner on each
  axis, so two balls of a row faced each other corner to corner and the map measured their gap 15 um narrow (ulx3s);
  now a side lies there. **With it a boundary segment on several pads' boundaries goes to a pad a trace may end on**
  (`Inflate.preprocess`): a way out's stub end and the pad on it now coincide exactly, and the stub took the edge
  (nothing routed, no error). Switch off: the bench byte-identical. Measured (short runs): PCBWorld 105 at 0.001
  (was 103) and **107 at 0.003** (was 105; fails 0024, 0086; seeds 0 and 1); ulx3s from its KiCad source **392 / 479
  at 0.003** (was 336; 387 at 0.001 either way); PocketBeagle 150 open per variant over three seeds at 0.001 (was
  173), 159 at 0.003. **Not run with it: the perturbed bench and the mainboard.** (Run in the night of 2026-12-01 to 02 with all of the day's defaults.) Committed (ca7c5ac, 214da42).
  **Decided (the user, 2026-12-01): the margin stays 0.001;** 0.003 (PCBWorld 107 against 105 with the turned
  polygon) is revisited "with more proof": T21 first.
- **`--fast` (the user's idea, 2026-12-01; committed the same day with only its own test run, the full test
  run and the perturbed set still owed):** one switch for what costs most time for
  what it gains, in place of many `-D` switches to judge one by one: "-fast disables those slow optimizations and
  allows more traces open, while its absence indicates that the router needs to do its utmost". `Options.fast`
  (`Cli --fast`, `Settings.fast`): an automatic portfolio races at most `Options.FAST_VARIANTS` (2), and the repair
  does not try wires elsewhere (`Options.tries`). **So without `--fast` `repLegal=try` is now on** (`Router.repLegal`;
  `-Dwe.t9.repLegal=rip` the old way): the default routing changes, the baselines (`Z-p1`, `mainboard-p10..p12`) are
  of "rip". **A member of the full set must be slower but never worse.** **Round corners stay out of it (the user,
  2026-12-01), a `-D` switch as before:** re-measured with the turned polygon at margin 0.001 they give PCBWorld 105
  again (win 0034, 0044, lose 0048, 0092; `pw/d4-r`, `d4-rs1`) and PocketBeagle 157 open per variant against 150 in
  four to five times the time (`pbt/f-d4r`). Not in either: withdrawal (`Relax.WITHDRAW` is a static, to be threaded
  through), price cap 1000 with stall 40 (no gain on the mainboard, 2.5 to 4 times slower, out of memory at heat 8).
  The bench's speed and byte-identity checks in fast mode, quality judged in the default (proposed).
- **T9 on one-second boards (2026-12-01; `notes/09-stock-taking.md`, "T9 on one-second boards"):** 15 of PCBWorld's
  109 boards have violations after the first drawing; stop there (`-Dwe.stopAt=drawn`) and list the trace pairs too
  near. Causes so far: the merged-pad hop (0034, the bridge above) and **a wide trace's end standing out of a
  small pad: `Router.ends` did nothing on a board without local rules (`-Dwe.endsAlways`): 0045
  4 -> 0 violations in every variant, 0086 one more routed; PCBWorld with the three switches 107 again, 4 open in
  all (was 5), 13 boards with first-drawing violations (was 15).** The third cause, not fixed (0099): a 2.06 mm
  trace ends on its own 0.889 mm via at full width to 0.13 mm from the via's middle, and a trace passing the via is
  drawn into the 0.59 mm that stands out (`Router.ends` skips vias; kin of `rep/a1.patch`). Tool:
  `build/eval-2026-11-17/tools/near3.py SES CLEARANCE` (the trace pairs of a session drawn too near, each at its own width).
  **The fourth cause, fixed the same evening (`Relax.GUARD_ONWARD`, on; `-Dwe.t9.guardOnward=false` the old way):**
  a wire was kept off the point where a foreign wire leaves its pad although its own way does not pass that point
  (it ends on the pad next door), and the string wound 300 degrees round the point, through two pads (0090: 12
  violations after the first drawing -> 0; PCBWorld 106 as before, 60 -> 48 violations; PocketBeagle the same).
  Kin of the mainboard's "route winding round its own end" (T9). Owed: the perturbed bench and the mainboard. (Run in the night after: see below.)
  **A fifth cause, found and not solved (`-Dwe.endsLeast`, off, in the tree, not committed):** an end "no wider
  than its pad" stays at the board's own trace width where the pad is narrower than that (0071: 2 mm traces, a
  1.9 mm pad; `Router.endWidth`). With the bound at the board's least width 0071 is clean and PCBWorld's
  first-drawing violations go 48 -> 39, but 0203 loses 2 connections (a QFN, ends 0.2794 -> 0.25, VDD's pad no
  longer reached). **Explained and mended the same night (`-Dwe.grownBase`, off, in the tree, not committed;
  `PlanarMap.vBase`, `Inflate.Bases`, `Locals.View.capacity`, `Relax.beside`; `notes/09`, "Found the same night"):**
  near an area's edge (within the reach, "maybe" inside) the fixed copper is grown for the widest base width near
  it and a gate's room, and what a drawn wire keeps from a vertex, were counted for the narrowest base of the
  place: each gate there the difference too narrow (0203: 6 % of a trace round the whole QFN). Now the map keeps,
  per vertex, the base its copper was grown for. `endsLeast` + `grownBase`: 0203 36 / 36, PCBWorld 106 with 39
  first-drawing violations (`pw/d23-leastgrown`), PocketBeagle the same (46 / 35 / 42, `pbt/f-d23lg`);
  `grownBase` alone changes no PCBWorld board. **On the mainboard's map 2815 gates get more room (none less), 377
  take one more wire, 170 of them were shut: gaps between balls at the edge of U1's field.** 267 tests
  (`LocalRulesTest.theMapKnowsTheBaseItsCopperWasGrownFor`). Owed: the perturbed bench and the mainboard. (Run in the night after: see below.)
- **Decided (the user, 2026-12-01): a fix of a plain fault is on by default** ("fixed but … switched off by
  default, that does not seem proper"), the switch is the way back: **`bridge.merged` and `endsAlways` are on**
  (`=false` each the old way; 266 tests pass). A bridge gets no teardrops (`RouterTest.teardropsOnAShortTraceMeetInOneLine`
  moved its pads apart). `wideNarrow` stays off until the night's perturbed bench (the user). Owed tonight for all
  of the day's changes: the perturbed bench and the mainboard on three seeds. (Done: see below.)
- **0024 (2026-12-01; `notes/09-stock-taking.md`, "0024"): it can pass, not at its class's width.** MIC1's four
  signal pads lie in a ring of four ground pads; the ways out are the ring's corner gaps: left 0.5657 mm (a
  0.254 mm trace with 0.1524 either side needs 0.5588: 7 um to spare), right 0.5315 (the widest legal trace 0.227;
  the board's least is 0.1524). The reference keeps 0.254 through a right gap: KiCad's one error (0.1205 where
  0.1524). **Needs T7 (DVDD necked through a right gap) and T18 (CLK and OUT through the left gaps; round corners
  alone do not open them: the pads stay "unreachable", cause not found).** It stays in the count as a known fail.
  **The width family (the order agreed by the user, 2026-12-01: the via case, then necking):** another way exists:
  `wideNarrow`; ends on a small pad: `ends`; **ends on its own via: `-Dwe.viaWideEnd` (on; `Sites.keepOff`, the
  trial `rep/a1.patch` again): the via keeps a foreign trace as far off as its net's wider trace needs; 0099 2 -> 0
  violations in every variant, PCBWorld's first-drawing violations 76 -> 59;** **a part's pads shut at the default
  width: `-Dwe.neckShut` (on; `Router.neckShut`): the nets that end in its courtyard narrowed in there, halfway to
  the board's least width, else to it; 0024 "MIC1 to 0.2 mm", 8 / 9 routed (was 6 / 11), 1 open by KiCad (was 3);
  no other PCBWorld board changes.** PCBWorld now 107 with 2 connections open in all (0024, 0086). **Left of the
  family:** a wide trace through a gap on its way that only a narrower one fits, no pad shut (0086's C1-1 -> U1-4,
  the mainboard's MPU_3V3): neck along the way, not built. **0024's last open is its ground ring:** the four bars
  joined bar to bar across the ring's corners leave one corner for three nets; join the bars of a ring that shuts
  other nets' pads in from outside, as an array's power balls are (`Context.powerBalls`). Not built.

- **The baseline at the end of 2026-12-01 (plain defaults, `pw/d11-def`): PCBWorld 106 of 109 at margin 0.001**
  (fails 0024, 0044, 0086, one connection open each; no DRC error; 107 with `-Dwe.wideNarrow=1`); `--fast` the
  same; PocketBeagle 123 open per variant over three seeds. `viaWideEnd` and `neckShut` are on by default (266
  tests pass). **The night window (the user, 2026-12-01): from about 21:30, and the whole of 2026-12-02 until
  17:00 "if all goes as planned"; the user confirms it when the night's run starts.** **Confirmed and started
  2026-12-01 21:55 ("Start the night run, you can continue until 17:00 tomorrow"): step 1 is `mainboard-g0`, `-g1`
  (the defaults at 4f0a8de, seeds 0 and 1; `night2/step1.out`).** Next: what the two "keepouts" beside 0086's U1 are (its last open), then necking
  along the way, then 0024's ground ring.
- **2026-12-01 evening, the corners (T18; `notes/09-stock-taking.md`, "The corner cut"):** a square corner of a
  grown shape is cut a tenth of the growth outside the round offset (`Inflate.MITRE_LIMIT` 1.1), so the gap between
  two pads' corners is measured two tenths of the growth narrow (0086: 0.108 mm of 0.976). **`-Dwe.cornerCut` (off;
  `Inflate.cut`): a square corner cut where the round offset is, a round pad's shallow corners left whole; the map
  as large as now. PCBWorld 107 on seeds 0 and 1 (fails 0024, 0086), 0044 routes without `wideNarrow`.**
  `-Dwe.mitreLimit=1.0` (every corner cut, the map half as large again) 108 with one lucky variant on 0086; round
  corners everywhere 107 with other fails. **0086's last open is the drawing:** a 0.635 mm trace drawn 0.12 mm over
  the board's edge just below its own pad L1-1 (`exitEdge` does not mend it). **0024's ring is not solved**
  (`-Dwe.ringApart`, off: the pairs change, the routes still run bar to bar along the net's own copper; and DVDD's
  way out has 13 um and needs the corner cut). T22: the report's "VIOLATIONS" on 0054 is the check, not the routing.
- **The night of 2026-12-01 to 02 and the day after (the window to 17:00; runs only, but for two crash fixes;
  `notes/09-stock-taking.md`, from "The night of 2026-12-01 to 02" to its end). Nothing of it is committed and no
  default changed: the decisions are the user's.** Per variant = open connections summed over the eight variants.
  - **The day's defaults (4f0a8de) do not make the mainboard worse:** `mainboard-g0..g2` 280 / 248 / 260 per variant
    against the controls `p10..p12` 278 / 324 / 275 (mean 263 against 292), KiCad 27 / 23 / 20 open against 21 / 35 /
    27; no clearance error. One `starved_thermal` in g1 (T23). The perturbed bench (`build/perturb/Z2-def`) neutral
    against `Z-p1`. **The new baselines: `mainboard-g0..g2` and `Z2-def`.**
  - **`endsLeast` + `grownBase` (off): the mainboard the same within the noise** (`lg0..lg2` 260 / 240 / 303, mean
    268; KiCad 19 / 23 / 30, mean 24.0 against 23.3; fewer in 12 and more in 10 of 24 variant pairs), **but its first
    drawing breaks more rules on every seed (787 against 678 a run).** `endsLeast` changes nothing there (`gb0`,
    `grownBase` alone, is byte-identical to `lg0`). The perturbed bench byte-identical in all 81 sessions (`Z2-lg`).
    The U1 subset (`t1/union.nets`, three seeds) with `grownBase`: 64 open per variant at the end against 97.
    **Where the extra violations are (seed 2 stopped after the first drawing, `mainboard-dg2` and `-dlg2`,
    `tools/diag.py dg2 dlg2`): at U1's rim half as many (21 against 43); 119 of the 204 more at one place, the top
    of J1603 in the rule area NECK_M1_ETH, where the defaults break rules too (53 against 172, one variant each
    time, verdict "room": the drawing's fault).** J1603's nets alone draw cleanly (`t1/j1603.nets`): no small test
    for that place yet.
  - **Of the defaults' first-drawing violations on the mainboard, 640 of 683 are not at U1** (`dg2`): 487 have
    room, 452 are trace against trace, 524 on F.Cu, 34 to 151 a variant. T9 on the mainboard is a whole-board
    matter, not a BGA one.
  - **`-Dwe.grownSites` (new, off; a via site's vertices given the board's base): out.** PCBWorld byte-identical,
    the U1 subset worse (121 open per variant against 64). The code stays behind its switch.
  - **`wideNarrow=1` on the perturbed bench (`Z2-wn`): nothing more or less routed** (km11g-big 10 -> 9 open over
    nine runs); RAM Selector Tree 12 % more vias (583 -> 653), the rest within 2 %; no violation.
  - **The corner cut (`Z2-cc`): km11g-big 10 -> 6 open over nine runs (more routed in 5, fewer in 2),** ulx3s 3453
    against 3455 with 3 % more copper, ALU 49 -> 36 vias, RAM Selector Tree 583 -> 660; no violation.
  - **The corner cut + `wideNarrow=1` on the mainboard (`cw0..cw2`): 256 / 287 / 262 per variant against 280 / 248 /
    260 (mean 268 against 263), KiCad 24 / 25 / 28 against 27 / 23 / 20; fewer in 13 and more in 11 of 24: not
    worse, no gain;** no clearance error.
  - **`--fast` on the perturbed bench (`Z2-fast`): what it says.** km11g-big in 369 s against 838 with 33 open
    over nine runs against 10; ulx3s 66 s against 128; blinkSP1 1 -> 11 open, km11g-small 0 -> 4; the other five
    boards complete either way; no violation. **On the mainboard (`mainboard-fast0`, seed 0): KiCad 37 open
    against `g0`'s 27 in 1:30 against 2:19;** its two variants end as the full run's first two (44 + 36 against
    46 + 34): it loses the choice among eight, and saves a third of the time since the eight run side by side.
  - **Two crashes found by the corner cut and mended (in the tree, on, no switch; a run that ended before cannot
    change by either):** `Exact.local` falls back to the robust overlay where the classic one throws
    (`mainboard-cw0` ended after 50 min in a `TopologyException`); `Triangulate.cdt` runs again with its vertices
    moved by at most 0.1 nm where Tinfour's Delaunay restore does not end (five of nine ulx3s runs ended in a
    `StackOverflowError`: a round pad's 16 corners lie exactly on one circle and a cut corner stood 7 um outside one
    side; `TriangulationTest.aRoundOutlineWithAVertexJustOutsideASideEnds`). Some twenty other plain JTS overlay
    calls can throw the same way (`Router`, `plan.Fanout`, `plan.Stitch`, `Breakout`, `Dogbone`, `Inflate`,
    `Locals`, `Exits`): left as they are.
  - **268 tests pass on the tree** (11:51). Jars: `night2/we-n.jar` (4f0a8de), `we-lg.jar` (the tree with
    `grownBase`, before the fixes), `we-n2.jar` (+ the `Exact` fix), `we-n3.jar` (+ the triangulation fallback).
    Tools: `night2/pair2.sh "NAME|SEED|PROPS|ARGS|JAR" ...` (mainboard runs side by side; two at `--heat 8` take up
    to 18 GB each), `night2/pt.sh NAME "PROPS"` (`W=JAR`, `JOBS=N`), `tools/psum.py A B` (two perturbed sets
    summed per board), `tools/diag.py RUN [RUN2]` and `tools/cell.py` (a diagnostic run's violations by kind, place
    and verdict; the run: `-Dwe.stopAt=drawn -Dwe.t1.kinds=true -Dwe.t1.split=true -Dwe.t1.splitList=3000`, 75 min).
  - **The margin 0.003 on the mainboard with today's defaults (`mainboard-m30`, `-m31`): 286 / 274 per variant
    against `g0`, `g1`'s 280 / 248, KiCad 25 / 28 against 27 / 23; more open in 11 of 16 variant pairs:** no gain
    there, leaning worse, within the noise. The perturbed bench at 0.003 was not run again.
- **Decided (the user, 2026-12-02 evening): `grownBase`, `endsLeast` and `cornerCut` on by default** (`=false` each
  the old way; 268 tests pass; jar `night2/we-d3.jar`; not committed yet); **the margin stays 0.001;** `wideNarrow`
  to be discussed. **The user's principle: a change that is more precise should give better results; where it does
  not, "either the change is wrong or the change exposes another problem. It is better to know what."** Open under
  it: why 0.003 routed more than 0.001 on PCBWorld and ulx3s (PCBWorld's two boards were 0034 and 0044, T21: faults
  of their own that any small change flips, mended since; **with the new defaults PCBWorld is 107 at 0.001 and 105 at 0.003 on seeds 0 and 1**, `pw/d30-*`:
  the smaller margin routes more, as it should; ulx3s 392 against 387 is one run each, three seeds of both
  running, `ulx3s/d30-*`), T19 (more copper at a smaller margin), the first drawing at
  J1603 with `grownBase`.
  - **`SitesTest.randomOperationsKeepTheInvariants` failed with the cut on; the fault was the test's** (a sleeping
    via site made within a pitch of another with a wire between them leaves the wire no room; `Sites.create` does
    not look, the router's commit does; the test passed by the luck of its sequence). It now takes such a site
    away and checks for over-full gates after every operation.
  - **RAM Selector Tree's "13 % more vias" with the cut (12 % with `wideNarrow`) is not shown by the data:** the
    kept result is the fewest-vias variant of four that differ widely (62, 95, 62, 132 in one run), and `Z2-def`
    is the lowest of the seven sets on disk (583 kept vias; the others 636 to 681; over all complete variants 84
    against 89 and 87, one standard error). Compare perturbed sets over all variants, not the kept ones. What it
    shows: T2 (needless vias).
  - **Next (the user, 2026-12-02): ulx3s** (from its KiCad source, `boards-large/ulx3s.*`; 387 / 479, all 92 open
    at U1, the drawing clean). **First cause found the same evening: the FPGA was not taken for an array**
    (`Dogbone.fields` wants every pad of the part on one lattice; the footprint has eight net-less corner marks),
    so it had no dog-bones, no ways out and no power balls. **Fixed, on (`Dogbone.withoutMarks`,
    `-Dwe.arrayMarks=false` the old way): 138 of 162 dog-bones**; of the other boards only the bench's ulx3s
    changes. 269 tests; jar `night2/we-d4.jar`; not committed. The designers route 3339 mm on In2.Cu (their main
    signal layer) and stand 167 dog-bone vias under U1. **A second blocker, found before any run: the copy's
    hole clearance of 0.25 (KiCad's default, written by pcbnew; the board came with a KiCad 5 `.pro`) is not the
    designers' rule: their traces pass 0.2365 from the hole at 191 vias, and with it no trace fits between two
    dog-bone vias (0.1 mm left). Without it the channel is exact (0.419 + 0.127 + 2 x 0.127 = 0.8, the pitch): no
    slack, any margin shuts it (T18: capacity at the rule itself).** **Decided (the user, 2026-12-02):
    `boards-large/ulx3s.kicad_pro` says hole clearance 0.2** (set through pcbnew; not committed yet; every ulx3s
    run before 21:20 on 2026-12-02 read 0.25, `d40-m1s0` among them). Running: `ulx3s/d40-m1s0..2`, `d40-m3s0..2` (both margins,
    three seeds), then PocketBeagle with and without `wideNarrow=1` (`pbt/f-d40`, `f-d40wn`). `wideNarrow=1` on
    PCBWorld with the new defaults: 107, as without.
- **The night of 2026-12-02 to 03 (runs only; `notes/09-stock-taking.md`, "The night of 2026-12-02 to 03").**
  - **ulx3s: with the via channels open every signal routes.** Margin -0.0005 (a diagnostic: the copper is drawn
    against a rule half a micrometre too small): **461, 461 and 462 of 462** on seeds 0 to 2 (`ulx3s/d41-n05s*`),
    against 423 to 425 of 463 at the default margin with both fixes; the hole clearance alone gains nothing (the
    channel is then exactly the rule and the margin shuts it); 0.003 against 0.001: 427 / 426 / 427 against 423 /
    424 / 423 on seeds 0 / 1 / 2 (three or four more at 0.003 each time; KiCad's count the same). So the exact
    channel (T18) is what keeps ulx3s's signals open. Of the diagnostic's clearance shortfalls (most 0.5 to 1 um) nine in
    ten are not at U1: a negative margin puts the whole board under the rule.
  - **ulx3s after the channel: the planes are cut by our traces (T24).** KiCad still counts 27 to 34 open in
    those runs, nearly all plane nets in pieces: In1.Cu carries the +3V3 pour, KiCad calls the layer "signal",
    and we route 1811 mm of signals over it (the designers 659 mm, mostly power): 21 to 27 pieces against their 3.
    (1811 from the router's own lines; "2684", written first, had the teardrops' tracks in it.)
    With In1.Cu declared a power layer (a scratch DSN, `ulx3s/pl1/`, `ulx3s/u2.sh`; `d42-pl-n05s0`) **all 462
    signals route on three layers and +3V3 is whole, but then GND, poured on the three routing layers only, is in
    23 unjoined groups** (22 connections open by KiCad's count; the designers' board: 0 open; its GND is cut up too, half as much, and joined by 144 vias).
    Seeds 1 and 2: 458 of 462 each, +3V3 whole, GND in 16 and 18 groups. **Every unjoined GND group but one has a
    via** (`tools/grp.py BOARD NET`): the via ends in a piece of the pour that reaches nothing else; the same balls
    of U1 on every seed (G4, C19, H19, J2, M2, D4), and the board in two to four large parts. Where their pour does
    not reach, the designers draw GND as a trace from the ball's via (J2, B14: `tools/ball.py`).
    PocketBeagle with the defaults: 115 open per variant over three seeds (was 123); `wideNarrow=1` changes
    nothing on it (`pbt/f-d40`, `f-d40wn`).
    **Of the five BGA boards only ulx3s has via channels exactly at the rule** (`ViaChannel -Dpitch=P`: Glasgow
    capacity 1.30, CPArti 1.13, the mainboard 1.12 to 1.22, PocketBeagle 1.57).
  - **The perturbed bench with today's defaults (`build/perturb/Z3-def`) is byte-identical to `Z2-cc` in all 81
    sessions:** nothing new; over all variants (`tools/pall.py SET...`) km11g-big better (301 open against 334,
    6 complete variants against 3), km11g-small 23 complete variants of 36 against 29 (every kept result
    complete), RAM Selector Tree's vias 89 against 84 (1.5 standard errors).
  - **The mainboard with the three new defaults (`mainboard-d30..d32`, `night2/mb4.sh`: `--heat 4`, `-Xmx8g`,
    3:43 a seed): seed 0 251 per variant against `g0`'s 280, KiCad 25 against 27, fewer in 6 of 8 variants;
    seed 1 248 against `g1`'s 248, KiCad 25 against 23, fewer in 3 and more in 4.** The first drawing breaks fewer
    rules with them on every seed (612 against 688, 585 against 658, 668 against 687 violations:
    `tools/stages.py RUN...`). **Seed 2: 258 against `g2`'s 260, KiCad 27 against 20. Over three seeds 252 per
    variant against 263, KiCad 25.7 against 23.3, fewer in 13 and more in 9 of 24 variant pairs: not worse, no
    gain out of the noise.**
  - **Glasgow with the defaults (`glasgow-d40`, seed 0, heat 4, 5:23; `night2/brd2.sh JAR NAME BOARD SEED XMX
    "PROPS"`): 1300 of 1330 routed, KiCad 31 open of 1959** (2026-11-22: 1282 of 1336, 54 open); 39 open a variant
    against 57, every variant under the old run's best; no clearance error. One run each. KiCad counts 90
    `starved_thermal` (the designers' board 18: T23).
  - **A crash found and mended (in the tree, on, no switch; 270 tests; jar `night2/we-d5.jar`):** CPArti's run
    ended after 66 min in `Check.readSession`: its layers are named `In1(GND).Cu` and `In2(VCC).Cu`, and the
    session file wrote a layer's name bare (`Ses.layerName` now quotes a name with a parenthesis, a quote or white
    space; any other name is written as before: blinkSP1 and ALU byte-identical).
  - **CPArti routed in full for the first time (`cparti-d60`, 54 min): 424 of 488, 471 per variant, KiCad 79 open
    of 1097 in 59 nets; no clearance error.** Found by it and **mended (in the tree, on, no switch; 271 tests; jar
    `night2/we-d6.jar`): the DSN's `wire_keepout` was not read** (KiCad 10 writes a rule area that forbids tracks
    and not vias so; 15 of our tracks ran under CPArti's crystal, KiCad's `items_not_allowed`). On a layer traces
    are routed on it is now a keepout (vias kept out too: T25); on a power-plane layer it is left out
    (`Board.planeTraceKeepouts`; `--route-power-layers` takes it in). No other board has one. Not mended: our
    check says "VIOLATIONS" there (classes with a clearance under the default's: T22), and KiCad counts 49
    `starved_thermal` against the designers' 4 (pads in the pours on F.Cu whose spokes our traces take: T23, T24).

- **2026-12-03, T18, a passage exactly at the rule (`-Dwe.atRule`, off; in the tree, not committed;
  `notes/09-stock-taking.md`, "T18: a passage that is exactly the rule").** Committed first: 6779b2b (the two
  fixes, ulx3s's hole clearance, the night's notes). The switch (`Rules.atRule`, a field, so a test can set it):
  **the map's copper and the board's edge grown by the rule less 0.5 um (`Rules.OPEN`), not by the rule and the
  margin** (`Inflate.preprocess`), so two items exactly a trace apart are two shapes with a gate between them;
  **a gate's capacity counted with that opening taken off** (`PlanarMap.atRule`: exactly the rule = width 0 = one
  trace); **the drawing keeps the opening from a vertex of grown copper, and the margin where the gates at that
  vertex have room for it** (`Relax.keep`, `marginAt`: one figure per vertex, 0 in a gate with no slack);
  **the router's check accepts a trace at the rule itself to 0.1 um** (`Drc.slack`, `Drc.GRID`). Clearances, the
  checks' rules and all copper the router lays itself stay at rule + margin.
  **ulx3s at the default margin, four variants: 461 / 463, 463 / 463, 463 / 463 on seeds 0 / 1 / 2 in 8 to 15 min,
  our check OK, KiCad's clearance errors only the board's own solder jumpers** (was 423 to 424 with 39 to 47 open
  a variant; KiCad still counts 31 to 38 open: the planes, T24). **PCBWorld 107 either way, no DRC error: 0024
  routes in full for the first time (both seeds); 0054 and 0086 each lose a connection at the opening 0.5 um,
  0099 at 0.1 um** (all "the via it needs does not fit"; the losses move with the opening's size, the search
  does not find a routing that still fits: T21's and T17's kind, not explained further). Six small bench boards
  complete and clean either way; switch off byte-identical (blinkSP1, ALU, km11g-small). 272 tests
  (`RouterTest.aGapThatIsExactlyTheRuleTakesATrace`). **Owed before it can be a default: the perturbed bench and
  the mainboard.** Not done: a gate with two or more wires counted at the rule (the second wire's pitch still
  has the margin). (Passages at a routed via and the repair's corner radius: done, below.) **Next (agreed by the user, 2026-12-03): the routed-via case.**
  **Done the same day (in the tree, not committed; `notes/09`, "The routed via at the rule"), all under the
  switch:** a routed via kept 4.1 um (its polygon's corner radius, for a 0.419 mm via), 2 um (its hole in the
  map) and the margin more than the rule: now it is kept off and checked as its circle (`Sites.keepOff`,
  `Drc.check` with circles), the hole's radius is out of the capacity and the drawing (`Sites.atRule`,
  `Relax.keep`), and the margin is given up where a gate at the via has no room, as at copper. A gate between
  two pieces of copper more than 0.1 um under the rule is a wall (`PlanarMap.build`; `PlanarMap.SNAP` = 0.1 um =
  `Drc.GRID`, the resolution of the files: four gaps on ulx3s's B.Cu are 0.1 um short of the rule by rounding
  and count as at it). **PCBWorld 108 of 109 on both seeds, no DRC error (the defaults 107): 0024 and 0054 in
  full, 0086 with 2 open against 1.** **0086 does not judge the switch:** it routes 10 to 12 of 13 by any
  sub-micrometre change; without the switch it is 11 at any margin under 0.001 and 12 from 0.001 on, with the
  switch 11 up to 0.001 and 12 from 0.0012 on (what turns it is not found; the places: the gap between the two
  keepouts beside U1, a via between a GND trace and a keepout, the trace over the edge at L1-1: T17, T21). **ulx3s, `t18/we-b3.jar` (= the tree): the normal eight variants 463 of 463 on seeds 0 and 2 in 23 min; four
  variants 462 / 463 / 462 on seeds 0 / 1 / 2 (before the walls 463 on all three: one connection, inside the
  noise); KiCad's clearance errors only the jumpers; KiCad still counts 23 to 35 open, the planes (T24).** One PCBWorld board six times slower (0316, a variant with 37
  violations to repair), the rest 8 % slower. 273 tests (`RouterTest.aRoundPadIsCheckedAsItsCircleAtTheRule`).
  **The long runs (the user, 2026-12-03): the night "will start late, estimated 0:00", then probably until
  Saturday 2026-12-05 10:00; the user confirms it that day before anything long starts.**
  Tools: `t18/drawn.sh`, `t18/one.sh`, `t18/pwcmp.py`; jars `t18/we-a3.jar`, `we-a4.jar` (the tree, tested).

- **2026-12-03, pairs (T8), measured, not built (`notes/09-stock-taking.md`, "How far our routing is from routing
  pairs as pairs"; `tools/pairs.py BOARD.kicad_pcb [-v]`, a line of it in every `kicad_check.sh` run):** the share
  of the pairs' length that runs at the pair gap: **ulx3s 5 % (the designers 44 %), Glasgow 19 % (78 %), CPArti
  47 % (77 %), the mainboard 10 %.** **Our pair nets are as long as the designers', not longer** (ulx3s 179 mm a
  net against 193, Glasgow 587 against 594): "nearly twice as long", written first, was a measuring error: a
  board of ours read through pcbnew has every teardrop as a fan of tracks. **For our runs measure lengths from
  the run's JSON** (`pairs.py RUN.json tools/names/BOARD.txt BOARD.kicad_pcb`; `tools/lens.py REF RUN.json NAMES`:
  net by net against the designers: ulx3s 0.91 times theirs in all, Glasgow 1.13 with a tail of detours).
  Every count of ours has a pair as two free
  signals: boards with pairs are easier for us than they are. **The user agreed to this measurement
  (2026-12-03); whether pairs become the next phase after T24, ahead of the mainboard, is still to be decided,
  on these figures.** The day's plan after it (the user: "proceed with the day's plan as you see fit"): 0086,
  T24's count of plane groups, the night's runs with `-Dwe.atRule`.

- **2026-12-03, T24 step one, in the tree, not committed (`notes/09-stock-taking.md`, "T24, step one"):
  `plan.Planes`, a report at the end of every run of what the routing leaves of each plane net that has a pour,
  counted as KiCad counts it** (on by default, `-Dwe.planes.count=false` off; the routing byte-identical:
  blinkSP1, ALU, km11g-small). A pour's fill = its outline less every other net's copper grown by the clearance,
  less what is narrower than the zone's least width; a pad joined through a thermal relief by the spokes that
  are left; the pads then in groups. **The zone's settings come with the pour (`Pour.Fill`, read by `io.Kicad`:
  clearance, least width, thermal gap and spoke, how pads are joined); a keepout cuts no fill; a rule of the
  board's own goes before the zone's clearance (`Locals.ruled`: the mainboard's U1 escape rule).** **Against
  KiCad's count of the same routings: Glasgow, CPArti and the mainboard the same on every net (seven runs),
  ulx3s within one to four connections (eleven runs).** It names the pads cut off. **km11g-small, "complete"
  on the bench, leaves its GND in 11 groups (10 open) by this count.** 276 tests (`PlanesTest`). Tools:
  `t24/planes.sh RUNDIR BOARD JAR | python3 t24/cmp.py` (the count of an existing session beside KiCad's),
  `tools/zoneclr.py BOARD` (the clearance a KiCad fill really keeps), `t24/we-c4.jar` (the tree).
  **Step two is to design with the user:** what is in more than one group routed as an ordinary connection of
  the net; other nets' traces kept off a plane's only layer where they can go elsewhere.
- **2026-12-03, T24 step two, in the tree, not committed (`notes/09-stock-taking.md`, "T24, step two"):
  `-Dwe.planes.join` (`Options.planeJoin`, off): a group of a plane net's pads that the routing has cut off is a
  connection to route.** Joins wait (`Context.joins`: the spanning tree over the net's pads and vias, ids set
  aside); at the end of each variant (`Router.joinPlanes`) the planes are counted, the joins that bridge two
  groups are made connections and placed by `fillLast`, and it is counted again (three rounds); one without a
  place stays open. The routed count has them in it. **ulx3s with `atRule` + `planes.join` + `giveBack.drawn`,
  four variants: KiCad 5 open on seed 0 and 1 on seed 1 (of 831; 25 to 27 with `atRule` alone, 50 yesterday),
  488 / 490 and 488 / 488 routed (463 signals and the joins), no clearance error of ours.** Three of those six
  are pads our count calls joined (J4-2 / C46-1 of +3V3, LCD1-1 of GND): one cause, KiCad's fill stops the
  spokes of LCD1-1 and LCD1-2 0.2 mm short of the pad, on the designers' board too (they draw a track to each);
  why is not found, the count is left as it is (`tools/thermals.py BOARD`). km11g-small: GND joined (was 11
  groups). PCBWorld unchanged (no plane net with a pour there).
  **Found by it: after `Router.giveBack` (narrowed gates get their room back before the last fill) nothing was
  drawn, and in some variants the state then draws with a violation the drawing in hand does not have, so the
  last fill could keep nothing, signals or joins (km11g-small, 3 variants of 8). `-Dwe.giveBack.drawn` (off):
  drawn then, and the room stays given back only if the drawing is clean.** Debug: `-Dwe.asDrawn` (the state
  drawn again at six points and compared with the drawing in hand). 277 tests; switches off byte-identical
  (blinkSP1, ALU, km11g-small). Jar `t24/we-j5.jar`. Owed: the perturbed bench and the large boards for both
  switches (`giveBack.drawn` changes the routing of signals too).
- **2026-12-03, afternoon, in the tree, not committed (`notes/09-stock-taking.md`, "T22 done", "The plane joins
  made stronger"):** **T22 done:** `io.Check` holds a pair to the larger of its two classes' clearances also
  where that is under the default's, and a pad with a clearance of its own in its file to that (`Pad.override`,
  set by `io.Kicad`; the router unchanged): CPArti and PCBWorld 0054 are "OK" now, the other boards' figures the
  same. **The plane joins stronger (under `-Dwe.planes.join`):** each pad also has waiting joins to its three
  nearest (`Router.JOIN_NEAR`); the rounds go on (six at most) while another join between two groups is left
  to try; a join with no way is given one by `Ripup.rescue` if the board then draws clean
  (`Router.joinRescue`). **km11g-small with `giveBack.drawn`: 247 of 247 (238 signals, 9 joins), GND joined,
  clean, 70 s. ulx3s seed 0 with `atRule` too: 489 of 490, every plane net joined by our count, KiCad 4 open
  (one signal, and the three at LCD1 that are KiCad's fill).** 279 tests; switches off byte-identical. Jars
  `t26/we-s5.jar` = `night3/we-f.jar`.
- **2026-12-03, afternoon, the layer rule for planes, tried, in the tree, not committed
  (`notes/09-stock-taking.md`, "The layer rule for planes, tried"): `-Dwe.planes.dear=K` (off):** on a layer
  that carries a plane net's only pour over half the board, another net's trace counts K times its length in
  every search (`PlanarMap.dear`, `Router.planeLayers`, `Kernel.astar`). Of our boards only ulx3s has such a
  layer (In1.Cu). **ulx3s, K = 2, three seeds of four variants, beside the joins: a third less trace on In1.Cu
  and the +3V3 fill in fewer pieces, but the end no better: KiCad open 2 / 3 / 6 against 4 / 1 / 3, signals open
  0 / 0 / 3 against 1 / 0 / 1, and slower (27 min against 11 and 16 on two seeds).** The traces go to In2.Cu
  and cut GND there instead. The switch stays off; the night has it once more with eight variants
  (`ulx3s/t26-k-p8s*`). 280 tests (`RouterTest.aPlanesOnlyLayerIsDearForOtherNets`); jar `t26/we-d2.jar` =
  `night3/we-f.jar`.
- **2026-12-03, afternoon, the long ways round (T26; in the tree, not committed; `notes/09-stock-taking.md`,
  "Glasgow's long ways round"):** on Glasgow 24 nets are 1.5 times the designers' length or more
  (`tools/detour.py REF RUN.json NAMES OUTDIR` lists and draws them; the designers' boards are in
  `build/eval-2026-11-17/ref/`). Where the designers go straight, with a via at each end if need be, ours stays
  on its layer and goes round a field of parts, or loops on an inner layer round another trace's end.
  `Ripup.replan` gave a connection no more vias than it had and skipped those with none.
  **`-Dwe.replan.more=N` (off; `-Dwe.replan.worth=P`, 30): N more vias allowed, each only where it saves P
  pitches of trace; connections without a via over 1.25 times their straight line are planned again too.**
  One run each: km11g-small 220 vias and length ratio 1.079 (223, 1.118), ALU 33 vias and 1.088 (2, 1.156),
  PocketBeagle the same; Glasgow not run (the night, `glasgow-r0`). Whether that trade is wanted is the user's.
- **2026-12-03, late afternoon, investigations, no code (`notes/09-stock-taking.md`, "Investigations, late
  afternoon"):** km11g-big's first drawing breaks 34 to 44 rules a variant, four in five by more than 30 um;
  **a specimen of the drawing's repair making a loop** (wire 11083 at U3-5: clean without the repair, wound 300
  degrees with it; `-Dwe.t1.withdraw` removes it, first drawing 32 / 33 / 41 / 41 violations against 34 / 37 /
  44 / 43); its "no room" violations are a narrowest place that is no gate (5 traces in room for 4.81).
  **`tools/wound.py RUN.json...`: a trace's swing (largest less smallest of the running sum of its turns) finds
  wound traces:** in finished results the mainboard has 47 over 270 degrees, Glasgow 23, km11g-big 8, ulx3s 6,
  CPArti 5 (40, 14, 6, 4, 5 without the micrometre curls at trace ends). **They are ways round fields of
  parts, not small loops (`tools/round.py`): 47 traces of the mainboard are more than twice the straight line
  between their ends, 2054 mm beyond it, 6 % of all its trace; MEM-START-L goes round the whole board, 597 mm
  for 183 (`t27/mb/long3.png`). Each stays on one layer.** **But the big ones are not for want of a via
  (`tools/hops.py`): MEM-START-L's straight line is crossed by 69 traces on F.Cu and 80 on B.Cu, 56 changes of
  layer to follow it; by that measure `-Dwe.replan.more=2` can reach 12 of the mainboard's 47 detours (a tenth
  of their excess) and 8 of Glasgow's 16. The mainboard's are a matter of order (T11), the night runs the
  switch there all the same (`mainboard-r0`, `-r1`).** km11g-big with `atRule` + joins + `giveBack.drawn`, one run: 394 of 396 in 891 s against 396 in
  435 s (the night's bench judges). `tools/look.py` draws a window of a routed board to scale.
- **TO ASK THE USER ON SATURDAY 2026-12-05 (asked by the user on 2026-12-03: "Can you store that question and
  ask me Saturday? I have no time today."):** how would they route MEM-START-L by hand on the mainboard (the
  net our routing takes round the whole board, 597 mm for 183 straight, because 69 and 80 traces cross its
  straight line on the two layers): does it go round, does it get a channel planned up front, or something
  else? The answer decides whether the router should treat such long nets specially (T11, the mainboard
  phase). **The user added: "A partial answer could perhaps be found in the mainboard's source; that actually
  contains a routed pcb."** and gave its path: `~/hobby/git/omnibone/kicad/mainboard/` (never written to; a
  copy is in `build/eval-2026-11-17/ref/mainboard-designers.*`). **What the copy shows (`notes/09-stock-taking.md`,
  "The mainboard as its source routes it"): there MEM-START-L is 213 mm with 5 vias (ours 624 mm), and the
  layers have directions: F.Cu 57 % across and 15 % up and down, B.Cu 7 % and 38 %; ours 31 / 25 and 28 / 19.
  Our traces run every way on both layers and wall each other in. Ours has 1.13 times the source's trace on
  the nets both route, with 1930 vias against 2728.** So the question for Saturday becomes: should the router
  give each layer a preferred direction (a cost per layer and direction in the search), for boards like this
  one? To discuss, not built.
- **The night's runs are prepared, not started (`build/eval-2026-11-17/night3/night.sh [UNTIL]`, jar
  `night3/we-f.jar` = the tree of 2026-12-03):** three sets of switches: A = `atRule` (names `-e`), G =
  `giveBack.drawn` (`-g`), J = `atRule` + `planes.join` + `giveBack.drawn` (`-j`). In this order: PCBWorld,
  PocketBeagle and ulx3s (eight variants, three seeds); the perturbed bench three times (`Z4-atrule`,
  `Z4-giveback`, `Z4-join`, and `Z4-replan` for `replan.more=2` alone, against `Z3-def`; ulx3s also with the
  layer rule, `t26-k-p8s*`); the mainboard
  (`mainboard-j0..j2`, `-e0..e2` against `d30..d32`, then `-r0`, `-r1` with `replan.more=2`); Glasgow and CPArti (`-j0`, `-r0` = J with
  `replan.more=2`, `-e0`, against `glasgow-d40`, `cparti-d60`, with the lengths against the designers'); then
  `giveBack.drawn` alone on the mainboard. No step starts after UNTIL (default Saturday 08:30): about 37 hours
  of work in that order, so the last steps fall off. With the joins the
  count of open connections has the plane groups in it, the controls' has not: compare signals and KiCad's
  count. **To start only when the user confirms the window** (said 2026-12-03: about 0:00, to Saturday 10:00).

## Working rules

- **Commits:** commit only when asked. Put a blank line after the subject.
  End the message with the attribution lines the session gives.
- **Determinism:** the router must stay deterministic, with no cut-offs that depend on timing.
  A change meant only for speed must give byte-identical SES on every bench board.
  A change of the routing is judged over perturbed runs (`bench.Perturb`), never on one run.
- **Long runs:** ask before starting anything that runs for more than 30 minutes.
  That includes the mainboard and Perturb sets.
- **Memory while the user works (the user, 2026-12-01):** all runs together "not more than about 16GB"; the browser
  and IntelliJ need the rest. That is two 6 GB runs, or PCBWorld at 4 jobs (`pw.sh JAR RUN 4`); no perturbed set, no
  mainboard, no `bench2.sh` (5 x 6 GB) without asking. Nights and agreed windows are as agreed then.
- **Memory:** the machine has 60 GB, and the IDE and browsers take 30 to 42 GB.
  Every run gets at most `-Xmx8g` (the user's instruction, 2026-11-19); the subset runs do with `-Xmx4g`.
  Check `free -g` first and start a mainboard run only with about 12 GB available.
  Claude Code stops background commands when memory runs low.
  **Measured 2026-11-19:** the 22 GB is the JVM filling the 20 GB of `-Xmx20g`, not data.
  One variant on the full board holds 0.35 to 0.55 GB live in its first five minutes and ran under `-Xmx4g`
  with 3.1 GB resident and 1 % of the time in garbage collection (`build/eval-2026-11-17/mem/`).
  **The full run under `-Xmx8g` (2026-11-19, `mainboard-local-weight/gc.log`): it fits, but only just.**
  No out-of-memory and no full collection; 9.4 GB resident at most; 81 s of pauses in 2:04 (1 %), the same wall time as under 20 GB.
  But in the second heat of four variants (minute 60 to 120) the heap after a collection never drops below 6.4 to 7.1 GB,
  against 3.3 to 4.0 GB in the first heat, and 1433 collections ran out of room to copy into (`Evacuation Failure`).
  So about 3 GB more is held while the second heat runs.
  **With the plane vias first (f1e08d2, `mainboard-planes-first/gc.log`) it is tighter still:** the map has 137 000 triangles (was 96 000),
  the first heat holds 4.7 to 4.9 GB, the second 6.9 to 7.0 GB; 45 full collections, 3226 `Evacuation Failure`, 142 s of pauses in 2:48, no out-of-memory.
  **What the second heat holds (found 2026-11-19, `step5/histo/`):** the first heat's four results. `Router.routePortfolio` kept every
  variant's `Outcome` until all heats had ended, and a `Router.Kept` holds the states' snapshots and a copy of each map's log of
  via-site changes (`Sites$EdgeRow`, `TriRow`, `EdgeTris`, `TriAt`, `TriNbrs`, `FlipEntry`, `SpokeChange`, and `int[]`):
  as much as a variant at work. Measured on the rings 1 and 2 subset with a live histogram every 40 s: 4 `Router$Kept` alive through the
  second heat, 2.28 GB live at its peak against 1.83 GB in the first, the difference all in those classes.
  (The histograms scheduled with the mainboard run failed: `jmap` was given the pid of `/usr/bin/time`, not the JVM's.
  For a histogram start `java` directly with `&` and use `$!`.)
  **Fixed (aa94ba8, `Router.routePortfolio`):** only the best outcome so far is kept between heats
  (the same choice: of two alike the earlier). Checked: 212 tests; the nine bench boards byte-identical (blinkSP1 and ulx3s race both heats),
  their recorded race lists too; the subset's SES identical, and its second heat now peaks at 1.87 GB live with one `Router$Kept`
  (was 2.28 GB with four; first heat 1.81 GB) (`mem2/`). On the mainboard that should take the second heat from about 7 GB to about 5.5 GB; not run.
  The heap cap cannot change the result, and too small a cap fails with OutOfMemoryError.
  `heap_peak_mb` in the JSON sums the pools' peaks and overstates (31.8 GB under a 20 GB cap).
- **Heap dump on out-of-memory (the user's requirement, 2026-11-19):** every test and every routing run is started with
  `-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=DIR`, so that an out-of-memory can be investigated afterwards.
  DIR must exist; the dump is `java_pid<n>.hprof` and as large as the heap in use (up to 8 GB), so keep it out of git and delete it when done.
  The Gradle test tasks have it (`build/heapdumps`), `bench.Perturb` gives it to its child JVMs (the run's directory),
  and so do `tools/bench.sh` and `step4/some.sh` in `build/eval-2026-11-17/`. Add it by hand to any other `java` command, scratch tools included.
- **KiCad files:** never hand-edit them, and work on copies with the `.kicad_pro` beside them.
  Never touch the omnibone source repository.
  `boards-large/` holds the mainboard's DSN together with its `.kicad_pcb`, `.kicad_pro` and `.kicad_dru`.
  It holds Glasgow revD1 as well (added 2026-11-22: `glasgow.dsn`, `.kicad_pcb`, `.kicad_pro`; 0BSD), made by
  `tools/export_dsn.py` from `~/git/routing/examples/glasgow/hardware/boards/glasgow/revD1` (7211 tracks and 1532
  vias taken off the copy): 6 layers (In1, In4 planes), 2557 pads, a BGA-256 at 0.8 mm and two BGA-24, 29 pairs,
  one net class, set on the copy to 0.09 / 0.1 mm (the class said 0.2; the original routing is mostly 0.09:
  4501 segments, 841 at 0.2). The second BGA board of the Todo. Not in `boards/`: `DsnParityTest` wants a Python
  dump of every DSN there, and the perturbed sets would change.
  And CPArti (`cparti.dsn`, `.kicad_pcb`, `.kicad_pro`, `.kicad_dru`; the files renamed from "CPArti FPGA dev board";
  its repository states no licence): from `~/git/routing/examples/CPArti-FPGA-Development-Board` (6487 tracks, 1785
  arcs, 1149 vias taken off): 4 layers (In1, In2 planes) like the mainboard, 1535 pads, an Artix-7 FTG256 at 1.0 mm,
  six net classes (Default 0.15 / 0.127), 10 plane nets, skew rules only in the `.kicad_dru`.
  And PocketBeagle (`pocketbeagle.dsn`, `.kicad_pcb`, `.kicad_pro`; CC-BY-4.0): `KiCAD/PocketBeagle.kicad_pcb` of
  github.com/beagleboard/pocketbeagle (KiCad 4 format, 2017), loaded and saved by pcbnew 10, then `export_dsn.py`
  (1297 tracks, 171 vias off). Its class had clearance 0 (from the EAGLE conversion); on the copy the class is set to
  what the original routing used: 0.1524 mm trace and clearance, vias 0.635 / 0.381; layer DigitalGND made a power
  plane (2 tracks on it; Top, Bottom and VDD carried the traces). 4 layers, 484 pads, the OSD335x SiP (256 balls at
  1.27 mm), 12 plane nets (most are pours on Top).

## Build and check

- `./gradlew -q test fatJar` runs the tests (280 on 2026-12-03, all passing; about 7 minutes) and builds `build/libs/rr-1.0.0-all.jar`.
- **Copy the jar before a long run.** A rebuild during the run would otherwise replace it.
- **Scratch tools:** the `javac` on the PATH is Java 21, but the jar is built for Java 25.
  Compile scratch tools with `~/.gradle/jdks/eclipse_adoptium-25-amd64-linux.2/bin/javac`.
  A tool that needs package-private API (for example `Dogbone.lattice`) must be declared in that package.
- **Bench check (byte-identical SES):** route each board of `boards/` with the old and the new jar, then compare the `.ses` files.
  The boards are ALU, Micromouse2026PCB, "RAM Selector Tree", "Word of RAM", blinkSP1, km11g-big, km11g-small, omnibone-bareboard and ulx3s.
  The command for one board:

  ```
  java -Xmx6g -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=OUT -cp JAR to.etc.rr.bench.DumpRoute OUT/NAME.json "boards/NAME.dsn" \
       -o OUT/NAME.ses --workers 4 --portfolio 8 --quiet > OUT/NAME.log 2>&1
  ```

- **Mainboard run** (about 2 h; heap capped at 8 GB from 2026-11-19 on, it took 22 GB only because it was given 20):

  ```
  /usr/bin/time -v java -Dwe.check.local=true -Xmx8g -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=OUT -Xlog:gc:file=OUT/gc.log -cp JAR to.etc.rr.bench.DumpRoute \
       OUT/mainboard.json boards-large/omnibone-mainboard.dsn -o OUT/mainboard.ses \
       --workers 4 --portfolio 8 [--dogbone-depth N] > OUT/mainboard.log 2>&1
  ```

  **`--heat N` (2026-11-21, committed; `Options.heat`, default 4 = `Router.HEAT`):** the variants
  raced at once. The 3:29 of the last run are two heats of four (variants 4300 to 6250 s each, one thread each, on 48 cores).
  `--heat 8` races all eight at once: the same result on a board no variant completes (the mainboard), about half the wall
  time, about twice the heap: give it `-Xmx16g` (the user, 2026-11-21: "memory is free now"; the 8 GB cap was for when the
  IDE and other jobs held 30 to 42 GB: check `free -g` first). On a board the first heat completes, a larger heat lets
  more variants compete and the result can differ, so the bench comparisons keep the default.
  Checked: 223 tests (new: `RouterTest.theSizeOfAHeatDoesNotChangeWhatIsKept`); blinkSP1 byte-identical with heat 4 and 8
  (16.8 s and 12.5 s; 1.4 and 1.8 GB resident).
  The last lines of the log give routed/open, the dog-bone line, the plane pads not reached and the SES measure.
  A line `local state check on: 1 wires checked ...` comes from `-Dwe.check.local` and is not an error.

- **Tools** (all in `build/eval-2026-11-17/`, ignored by git and gone after `./gradlew clean`):
  `tools/mbeval.sh RUNDIR [CONTROLDIR]` (a mainboard run's figures beside a control's), `tools/kicad_check.sh DIR SES`
  (KiCad's fill, open count and DRC), `tools/exits.py SES rings...` (how U1's signal balls leave the array),
  `RouteSome out.ses nets.txt board.dsn [options]` (a few nets on the real board; nets files such as `rep/rule.nets`,
  `step4/ring12-plus2.nets`, `level.nets`, `rep/three.nets`, `rep/five.nets`), `step4/classes` (`Phases`).

## Mainboard results (KiCad's count of 2358 connections, zones filled; one run each unless seeds are given)

Per variant is the sum of open connections over the eight variants of the portfolio: the fairer comparison, since
the kept result is the best variant and moves by up to 18 between runs. The full tables: `notes/01-state-and-findings.md`
and `notes/05-night-2026-11-21.md`.

| Run (directory under `build/eval-2026-11-17/`) | Code | Routed | KiCad open (signals / planes) | Per variant |
|---|---|---|---|---|
| `mainboard-d3-planes-closed` | baseline 2026-11-18 (f816f9f) | 1133 / 1231 | 213 (98 / 115) | |
| `mainboard-local-weight` | d1042be, a wire's weight where it is | 1177 / 1231 | 194 (53 / 141) | |
| `mainboard-planes-first` | f1e08d2, plane vias before routing | 1145 / 1231 | 106 (85 / 21) | |
| `mainboard-drawing` | 9dd2507, the repair and nine drawing fixes | 1178 / 1231 | 71 (52 / 19) | 562 |
| `mainboard-heat8` | 0946b42 control, `--heat 8` (SES identical to 9dd2507's) | 1178 / 1231 | 71 (52 / 19) | 558 |
| `mainboard-breakout` | bac98b1 with the ways out (committed as 0d8b3b0) | 1180 / 1231 | 69 (50 / 19) | 475 |
| `mainboard-n16` (R2) | the night's changes 2 to 15, eight via tries | 1212 / 1251 | 40 (35 / 5) | 394 |
| `mainboard-n33-noback` (R5) | nearest to HEAD (had change 25 too, which is out) | 1219 / 1251 | 33 (33 / 0) | 328 |
| `mainboard-n36` (R6) | R5's with 26 (out) and without 25 | | 31 (31 / 0) | 362 |
| `mainboard-w2` | a38839e, the width rule (`--heat 8`); one clearance error (fixed by e3b6e4f) | 1225 / 1251 | 27 (26 / 1) | 340 |
| `mainboard-pe0`, `-pe1`, `-pe2` | 6167085, the pad-edge fix, seeds 0 / 1 / 2 (`--heat 8`) | 1220 / 1219 / 1222 of 1252 | 30 / 32 / 29 (signals 30 / 29 / 29) | 320 / 329 / 302 |
| `mainboard-sq0`, `-sq1`, `-sq2` | 6167085 + `squeeze` 3 (out), seeds 0 / 1 / 2 | 1224 / 1219 / 1224 of 1252 | 27 / 33 / 27 (signals 27 / 32 / 27) | 288 / 359 / 316 |
| `mainboard-wd0`, `-wd1`, `-wd2` | 6167085 + `withdraw` (the night of 2026-11-24), seeds 0 / 1 / 2 | 1221 / 1221 / 1225 of 1252 | 29 / 30 / 26 (signals 29 / 27 / 22) | 279 / 328 / 272 |
| `mainboard-pl0`, `-pl1`, `-pl2` | the cap + `penLoad` (tree, 2026-11-25), seeds 0 / 1 / 2; pl0 has two vias 0.107 apart (`Slide`, fixed) | 1220 / 1218 / 1222 of 1252 | 30 / 33 / 34 (signals 30 / 30 / 30) | 310 / 288 / 295 |
| `mainboard-r80`, `-r81`, `-r82` | pl + the `Slide` fix + 8 repair rounds (tree, 2026-11-26), seeds 0 / 1 / 2 | 1220 / 1224 / 1217 of 1252 | 30 / 27 / 34 (signals 30 / 24; r82 not split) | 316 / 285 / 297 |
| `mainboard-tl0`, `-tl1`, `-tl2` | r8 + `repLegal=try` (2026-11-27), seeds 0 / 1 / 2; tl0 has one route's two vias overlapping (fixed after) | 1222 / 1224 / 1220 of 1252 | 28 / 27 / 31 | 286 / 276 / 278 |

From R2 on the routed count holds the 20 branch connections to plane pads. KiCad's DRC from the routing in the
late runs: only `skew_out_of_range` (skew is left to KiCad), `track_dangling` (ways out of open connections, by
design) and `via_dangling`. Freerouting 2.5.0 on the same board (`notes/04-freerouting.md`): 149 signal connections
open on signals alone, 664 on the whole board.

## Measured and taken out (each kept as a patch in `build/eval-2026-11-17/`; the journal has the measurements)

- The drawing fixes B and D: `rep/draw2.patch` with `rep/guard.json`; lose on top of the ways out (R1).
- A violation held against the connection instead of narrowing the gate: `rep/shut/shut.patch`; loses on the bench.
- The search window (`--cost window=1`): `rep/window.patch`; a fifth faster, somewhat worse on the mainboard.
- Searches of a batch on idle cores: `rep/share.patch`, `rep/grid-and-share.patch`; gain nothing with batches of one.
- The search's heap in one array; no gain. Larger batches (`--cost batch=N`); no gain.
- A via keeping off as far as the trace ending on it needs: `rep/a1.patch`; became the ends of wide traces, and
  is back as `-Dwe.viaWideEnd` (on, 2026-12-01).
- A via's keep-off taken off the gates beyond its own spokes: `t9/viareach.patch` (2026-12-01; `notes/09`, "0086's
  trace over the board's edge"); PocketBeagle 190 to 204 open per variant against 35 to 46, PCBWorld 105 against 106.
  The fault it aimed at is real (0086: a via's circle reaches 0.28 mm into the channel beside it, the map counts the
  channel's gate in full, a 0.635 mm trace is drawn over the board's edge); it needs the width of the way through
  the triangle beside the via, which the capacity model does not have (T17).
- An open connection made between other pads of its two pieces: `brk/retarget.patch`; no effect.
- A plan's piece found again beside its own new vias: `brk/commit-research.patch`; loses, a crossing.
- Plane vias that close no passage: `brk/planevias-open-passages.patch`; mixed.
- Two end areas a net: `brk/two-end-areas.patch`; costs BUS_5V_F a connection.
- The negotiation ripping a via's connection: `brk/rip-vias.patch`; loses on the bench.
- The ways out on the far layer: in the tree, off by default (`--breakout-back`); lose on the mainboard (R4 against R5).
- Pairs routed coupled (a sub-agent's first stage): `pairs2/pairs2.patch`; postponed by the user.
- Trace code for the drawing: `rep/broke/trace.patch` (`-Dwe.trace.pass=true`, `-Dwe.trace.wire=N`).
- T9, the night of 2026-11-24 to 25 (`draw/night-draw-all.patch`, switches off; `notes/08-drawing.md` 8.3 to 8.11):
  near discs, outline-neighbour discs, apex discs, `cutCap`, `cutRoom`, `portal` (each worse: the pull follows any
  disc it is given); the gentle repair, the repair without blockers, ripped wires first in the repair (worse); more
  repair rounds (no change); no drawing repair (much worse).
- T1, the night of 2026-11-23 to 24 (`t1/night-t1-all.patch`, switches off in the tree): each negotiation round
  judged by its settle (`judge`: worse on three subsets, slower); a gate's excess ripped only, blockers only when
  nothing is over-full (`ripExcess`, `blockers`: worse on the union); a via kept a wire's room from every corner
  (`viaRoom`: level 29 -> 13, but the perturbed bench loses, km11g-big 225 -> 284); the repair going back to its
  best round (`bestRepair`: the bench loses on km11g-big); a via ripped that squeezes a wire alone on a gate under
  one trace wide for 3 rounds (`squeeze`: the bench a little better, level 32.7 -> 24.7, but the mainboard over
  three seeds 321 against 317, a quarter slower); the price cap at 100 and history 3x (`cap`, `hist`: the
  negotiation ends with fewer open, the end result does not follow).

## Todo (agreed with the user; details in `notes/06-todo.md` and `notes/02-plans.md`)

The goal is a router that can route boards like the mainboard, not the mainboard itself: a mainboard problem gets a
general fix from geometry or capacity, never a default tuned to one board. The router itself recognises what is open
(`plan.Diagnosis`) and acts on it.

Each item has a fixed number (the user, 2026-11-23: "we should start to number todo/postponed items so we can more
easily refer to them"). A new item takes the next free number; a done or dropped item keeps its number, marked so,
and no number is used twice. Next free: **T27**.

- **T1. First: results that do not jump between runs** (the user, 2026-11-23: "Lottery wise it would be ok if the run
  time would vary with the seed, but one would hope the results would be more similar."). The mainboard's kept
  result moves 27 to 42 open (KiCad) and the variant sum by about 25 (sd) on a new seed or an unrelated change.
  Run time may vary with the board and seed; a stop decided by the routing itself (settled, not a clock) is
  deterministic. Start by finding at which stage the variants part (after selection, the negotiation's best, the
  drawing and repair): the stage log (`Context.stages`, `race[i].stages` in the JSON), run `mainboard-stages`.
  The negotiation already has history costs, a stall limit and a price cap (`Ripup.negotiate`, `CostParams`); on
  the mainboard it stops after 60 rounds of at most 100 (a stall limit: no better key for a while) with 400 to 600
  gates over-full.
  **First cause found and fixed (2026-11-23, `TopoState.ownPadEdge`):** a pad's own edge carrying several wires of
  its net (a power net's pad joined by several connections) counted as over-full in every round, so the
  negotiation ripped them for ever; the stall and price-cap knobs made it worse. Mainboard seeds 0 / 1: 320 / 329
  per variant (E 395 / 345), KiCad 30 / 32 open (E 42 / 39), a third faster; the perturbed sets fewer open on
  every board that leaves any (km11g-big 329 -> 225 summed). Still open: on the `level` subset one net's wire
  alone on gates of capacity under 1 between the rows of RN203 / RN1003 / RN902 (ends perhaps vias).
  Evidence: `notes/07-night-2026-11-22.md`, "T1 on subsets"; patches in `build/eval-2026-11-17/t1/`.
  **The night of 2026-11-23 to 24 (same journal, "Morning report"):** six changes to the negotiation and repair
  (judge rounds by their settle, rip only the excess, via room, the repair's best round, ripping squeezing vias,
  price cap / history) all out or neutral on the mainboard over seeds (base 302 / 320 / 329, KiCad 29 to 32).
  Better negotiation ends and settled states are taken back by the drawing and its repair, which add a quarter of
  the final open (70 to 136 a variant sum) and as much spread: **T1 now goes through T9.** The switches are in the
  tree, off by default (`we.t1.*`; `t1/night-t1-all.patch`).
- **T2. A cleanup pass** (the user, 2026-11-23, looking at `mainboard-n45s3`): traces that meander where a straight
  line would do, and vias a trace no longer needs, straightened and taken out at the end ("some simple cleanup pass
  which checks whether it can straighten tracks or remove vias"). See what `Slide` and `redundant` already do first.
- **T3. Later: `Stitch`'s count by equal copper cross-section** (the user, 2026-11-23): trace width x copper
  thickness against pi x drill x plating, from the stackup; `width / diameter` where none is given.
- **T4. Later: a separate stitching pass for planes** (the user, 2026-11-23): a pad of a wide class joined to its
  plane by as many vias as its width asks (today one each).
- **T5. C54 / the power switching FETs (EXT_5V):** a copper plane there looks out of place, and the high-current line
  round the FETs is still narrow in places (the user, 2026-11-23). Not looked at yet.
- **T6. Every signal ball of a ball-grid part leaves its footprint** (the user, 2026-11-21). The escape of an open
  connection (3b6cbcf) and the ways out laid before routing (0d8b3b0) are done; R2 to R5 leave no signal ball of
  rings 1 to 3 of U1 without copper out of the array. The ways out are for finishing the open connections by
  hand, not for the count (the user, 2026-11-23): on by default, `--no-breakout` per board (PocketBeagle routes
  about 7 open without them against 30 with them; not adaptive, by the user's choice).
- **T7. Width gives way on branches, not on the trunk** (the user's rule, 2026-11-22, see "Start here"). Narrow ends
  are done (`Router.ends`, `pinched`, `squeezed`, `endZone`, rows and end groups, the branches to plane pads).
  Not built: a connection to a single component necked down along its way where its class's width does not fit,
  reported (/mpu/MPU_3V3 loses two or three connections without it).
- **T8. Differential pairs routed as pairs:** recognised and reported (0946b42); routed as pairs postponed by the user.
- **T9. The drawing:** a wire is not told what its neighbour in the row bends round when that is no end of its own
  gates (the "missing discs"; `notes/02-plans.md`, the reviewer's reading and the experiment after it). The
  realizer's own repair is no foundation. Also open: a route winding round its own end via (kind C); J1603-78 ->
  J1603-84 drawn through the pad between them.
  **Now the way to T1 (2026-11-24):** on the mainboard the drawing turns a settled state with no gate over-full
  into 80 to 140 violations a variant (spacing, clearance and crossings, at every shortfall, none from rounding;
  `-Dwe.t1.kinds`), and the repair turns them into 70 to 136 more open a variant sum (a quarter of the final
  count, and as much spread between seeds as the whole result). Next: on the union subset (`t1/union.nets`, 40
  min, 8 GB) list each drawn violation of one variant with its gate and wire, to see whether most are the
  missing discs. Until the drawing keeps what the settle gives, judge negotiation changes by the settled count
  (`stats.race[i].stages`, "settled open N").
  **Measured 2026-11-24 to 25 (`notes/08-drawing.md`):** 83 % of the first drawing's violations on the BGA subset
  have room (the drawing's fault); the drawing's repair trades spacing for clearance and crossings; adding discs to
  the pull makes it worse. Withdrawal of harmful repair discs helps a little (above). The real fix: a pull that keeps
  to its corridor as hard and takes added discs as wishes.
- **T10. The router's own vias give way** (plane vias, dog-bones): not built; prove first that a via with a stub can
  be carried as routed vias are (`topo.Sites`).
- **T11. Bus nets** with 10 to 30 traces across their only way (SB*, DBG*).
- **T12. Later: a trace takes the long way round a pad beside its line** (the search costs gate middles).
- **T13. A real second BGA board:** Glasgow (and PocketBeagle) in `boards-large/`; Glasgow routed once
  (`night/glasgow-E`, 3 h). To be measured with the mainboard (the user agreed, 2026-11-23); for the day's work a
  subset round U8. Not a bench board.
- **T14. Later: `RouteSome` and the KiCad count as bench tools.**
- **T15. Later: junction replan** (improvement plan 2.4).
- **T16. Only if needed: an end not narrowed where nothing is near** (220eda2 done right, decided 2026-11-23): test
  the trace's real shape leaving the pad (round end, direction, as `Geo.stroke`) against the pads beside it, not
  `overhangs`; only if a needless narrowing shows that the rows / end groups do not cover.
- **T17. The via-site cases on Glasgow** (agreed 2026-11-23): 22 of its 54 open are "the via it needs does not fit"
  (8 of 40 on the mainboard); 7 of them "no room for a via site at this point of the triangle", which comes from
  the map's via sites (`topo.Sites`), not from the board: find whether the router misses room that is there. The
  rest stand beside the router's own plane vias and dog-bones (T10).
- **T18. Exact against the rule** (2026-11-28): maps and capacity at the rule itself, the drawing aiming at rule +
  margin where there is room and at the rule where not, and a last check with no tolerance against the board's rule
  that mends what falls short. Cases: PCBWorld 0024, 0049 to 0051, 0100; ulx3s's ball gaps (`notes/09`, section 13).
  **2026-12-03: `-Dwe.atRule` (off) does the map, the capacity of a one-trace gate and the drawing** (see "Start
  here"; ulx3s 462 to 463 of 463, PCBWorld 108, 0024 9 / 9), and routed vias. Left: gates of several wires,
  0086, the perturbed bench and the mainboard.
- **T19. Unexplained: a smaller margin draws more copper** (2026-12-01): on km11g-big every set with `padArcs` and
  a margin of 0.003, 0.0015 or 0.001 has 6 to 9 % more copper and some 15 more vias than margin 0.01, with as many
  connections routed (`build/perturb/Z-p3`, `Z-p15`, `Z-p1` against `Y-def-big`); km11g-small alone: length ratio
  1.090 -> 1.141 with `padArcs`, 1.172 with margin 0.001 (`sw/km11g-small`). Find which variant is kept and why
  (the key puts vias before length), and whether `padArcs` or the margin does it.
- **T20, measured 2026-12-01 (`notes/09-stock-taking.md`, "T20"):** of a variant's 972 s the main negotiation is
  59 % (20 rounds of 28 s, stalled with 1300 to 3000 gates over-full) and the repairs' negotiation rounds 29 % (5
  rounds each, every one thrown away: each takes up the 89 open connections again). PocketBeagle's repair
  replayed without those rounds: 121 open against 123, a fifth less time. **`--fast` leaves them out**
  (`Options.repairRounds`; in the tree, not committed). To try: a repair negotiation that leaves alone what was
  open before the drawing: **tried the same evening (`repOld=skip`, off), not a candidate:** PocketBeagle 122
  against 123 and as fast as no rounds, but `level` 29 open against 16 (no rounds: 39): the repair's rounds also
  route what the settle opened, where that is little. No measure found that tells the two cases apart. The item
  as written:
- **T20. Unexplained: ulx3s takes 30 to 45 min once its ball gaps are open** (2026-12-01; 2 min with them shut,
  2:58 h with round corners; `ulx3s/d1-p1`, `d1-p15`, `d1-p3r`): variants of 8 to 22 min with some 95 connections
  open. Where the time goes (`-Dwe.stageTimes=true`, `-Dwe.negLog`), and whether the negotiation should end sooner.
- **T21, found 2026-12-01 (`notes/09-stock-taking.md`, its last section): not the margin** (each board is open at
  some margins and not at others between 0.0005 and 0.01, on every variant alike). 0044: a 0.5 mm trace laid by the
  first search, which prices no room, through seven gates that take only a base trace, and never moved off them:
  **`-Dwe.wideNarrow=4` (off; `Search.WIDE_NARROW`): a wider wire pays 4 x `presCap` for each such gate; PCBWorld
  96 / 99 + 10 / 10 on seeds 0 and 1 (was 95 + 10), only 0044 changes; PocketBeagle the same.** On the bench it
  touches only the boards with wide nets, which stay fully routed with more vias or copper (km11g-small 219 vias
  at 0, 230 at K = 1, 239 at K = 4; blinkSP1 length ratio 1.344 / 1.370 / 1.457): **K = 1 is the candidate** (it
  routes 0044 as well). To judge: the perturbed bench and the mainboard. 0034: two pads of one net 0.4 mm apart
  are one obstacle in the map, so their hop is a loop out and back that the drawing cannot pull tight beside
  another trace. **`-Dwe.bridge.merged` (`Exits.bridgesMerged`, `BridgeTest`): such a pair joined
  before routing by a straight trace, only where it lies within what the two pads shut already** (anywhere else it
  costs: 0054). **With `wideNarrow=1`: PCBWorld 107 of 109 at margin 0.001 on seeds 0 and 1 (fails 0024, 0086; 5
  open in all, was 11), PocketBeagle 123 open per variant over three seeds (was 150).** To judge both: the
  perturbed bench and the mainboard.
  The item as written:
- **T21. PCBWorld 0034 and 0044 at margin 0.001** (2026-12-01): each one connection open at 0.001 on both seeds,
  none at 0.0015 or 0.003 (`pw/d1-m1p` against `d1-m15p`). 0034: D2-1 -> D2-2, "narrowed after a rule was broken
  there", between a keepout and pad D2-2; 0044: BT1-1 -> R1-2, "7 gaps too narrow for its trace with nothing in
  it", the first between C1-2 and C1-1. Round corners route both. Also still failing: 0054, 0086, 0092 (and 0024,
  whose reference fails KiCad's DRC).
- **T22 (done 2026-12-03, in the check: `io.Check`, `Pad.override`; the router still keeps the larger).** As written:
- **T22. The check and a pad's own clearance that is smaller than its class's** (2026-12-01): KiCad takes a pad's
  local clearance override in place of the class's clearance (PCBWorld 0054: a /SCL trace 0.1456 mm from JMP2-2, a
  solder jumper's pad with an override of 0.05: KiCad's DRC is clean); `io.Check`, `Rules.apart` and `Drc.need` take
  the larger of the two. So the router is only more careful than it need be, but its own report says
  "-> VIOLATIONS" on such a board (0054, in every run since the turned polygon made it route). To do: carry the
  override apart from what the hole clearance needs (`KicadPad.clearance` holds both), and measure as KiCad does.
  **The same with a net class whose clearance is under the default class's** (2026-12-03, CPArti: SRAM and
  50_ohm_narrow 0.1, default 0.127): `io.Check` counts only what a class asks beyond the default
  (`Math.max(0.0, classWant - cl)`), so two SRAM traces 0.1005 apart are "VIOLATIONS" where KiCad has no error.
- **T23. A via beside a plane's through-hole pad starves its thermal relief** (2026-12-02, `mainboard-g1`): KiCad's
  `starved_thermal`, J2-1 on GND at (195, 159) with one spoke where the zone asks two. The first time in some
  thirty mainboard runs. Find what stands in the spokes (a via's antipad on the plane layer, most likely) and keep
  vias off a plane pad's spokes, or count it as KiCad does. **Common on a board with pours on the routed layers**
  (2026-12-03, CPArti: 49 against the designers' 4, surface pads of GND, GNDA and +5V in the F.Cu pours, our
  traces in their spokes; Glasgow 90 against 18, GND pads on B.Cu; ulx3s 40 to 48): there it is part of T24. The
  pads are joined (by the router's stub and via); another net's trace passes where a spoke would be
  (`tools/starved.py RUNDIR/kicad BOARD`: 89 of Glasgow's 90 have one within 0.6 mm).
- **T24. A plane that shares its layer with traces is cut by them, and the router does not see it** (2026-12-03,
  ulx3s; `notes/09-stock-taking.md`, "ulx3s after the channel"): a pad of a plane net counts as joined once it
  has its via or lies in the pour, and other nets' traces are routed through the pour as if it were not there.
  ulx3s with every signal routed: +3V3 (In1.Cu) in 21 to 27 pieces, or, with In1.Cu kept free, GND (pours on
  F.Cu, In2.Cu, B.Cu) in 23 unjoined groups; the designers' board has 0 open. Boards whose planes have layers of
  their own are not touched by it. To design with the user: count as KiCad does first (the pieces of a plane's
  fill given our traces, each piece's pads), then keep the plane whole: a plane's only layer as a last resort for
  traces, and the pieces joined at the end by vias (the designers' 144 GND vias; kin of T4) or, as the designers
  do at U1's balls J2 and B14, by a trace of the plane's net: what is in more than one group is an ordinary
  connection to route. Having its via does not make a pad joined: on ulx3s every unjoined GND group has one.
  **Step one done 2026-12-03: `plan.Planes` counts it; step two the same day: `-Dwe.planes.join` (off) routes
  each group cut off as a connection** (see "Start here"; ulx3s 1 and 5 open by KiCad). The layer rule (other
  nets' traces last on a plane's only layer, `-Dwe.planes.dear`) was tried the same day: no gain beside the
  joins. Left: the estimate's misses, the large boards.
- **T26. Long ways round where a straight line with a via at each end would do** (2026-12-03, Glasgow;
  `notes/09-stock-taking.md`, "Glasgow's long ways round"): 24 nets at 1.5 times the designers' length or more,
  a tenth of all nets over 1.6 times; ulx3s has no such tail (0.91 times the designers' in all). Kinds seen: a
  trace kept on its layer round a field of parts; a loop on an inner layer round the end of another trace of
  ours; out and back beside itself. `-Dwe.replan.more` (off) is a first try at the first kind, not judged yet.
  Kin of T2 (needless vias and meanders) and T12.
- **T25. An area that forbids traces and not vias, taken exactly** (2026-12-03, CPArti; `notes/09-stock-taking.md`,
  "CPArti routed in full"): the DSN's `wire_keepout` is read as a keepout on the layers traces are routed on,
  which keeps vias out of it too. KiCad lets a via stand there. Needs an obstacle that holds traces and not vias
  (`plan.Room`, `topo.Sites` and the checks take every obstacle of a layer for both). Small: CPArti's one such
  area is 7 x 6 mm under a crystal.

