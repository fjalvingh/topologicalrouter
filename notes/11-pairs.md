# Differential pairs: the phase (from 2026-12-03)

The user, 2026-12-03, late evening: "I think I would actually like better to start working on the differential
pairs. A lot of board already route pretty well, and routing differential pairs by hand is actually hard. It
would be a good addition that adds real value to the existing router."

This file is the plan of the phase and, below it, its journal. What was there before it: T8 in `todo.md`, the
first write-up in `06-todo.md` (T8), the recognition (0946b42), the first coupled stage that was not merged
(`06-todo.md`, "Pairs routed coupled, first stage"; `tried.md`), the distance measured
(`09-stock-taking.md`, "How far our routing is from routing pairs as pairs").

## What is there

- **Recognition and report** (0946b42, in the tree): `board.Pair` (two nets that differ only in a trailing
  `_P`/`_N` or `+`/`-`), the gap, width and skew limit from the `.kicad_pro` and `.kicad_dru` (also a gap inside
  rule areas, the mainboard's neck-downs), `plan.Pairs.report` after the routing, `pairs` in `DumpRoute`'s JSON.
  Nothing in the routing reads them.
- **The measure** (`build/eval-2026-11-17/tools/pairs.py RUN.json tools/names/BOARD.txt BOARD.kicad_pcb`): the
  share of a pair's length at the gap (coupled, within 1.5 gaps) and side by side (within 5), the skew, the
  layers and vias. Ours 5 to 19 % coupled, the designers' 44 to 78 %.
- **The first coupled stage** (`build/eval-2026-11-17/pairs2/pairs2.patch`, 2026-11-21, against 0946b42; not
  merged): `plan.Coupling` finds the mates (one connection each, pads close at both ends); the second net rides
  the first through the same gates (`TopoState.rider`, `Connection.mate/carries/rides`, a corridor search with
  a per-gate mask, `Kernel.Query.only`); a pair goes in as one only on one layer and if no longer than 1.25
  times the own way plus two pitches; `realize.Coupled` draws the rider as the other's offset where the check
  passes; `--no-pairs`. On the mainboard's 19-net subset 6 of 9 pairs laid as one, 5 of them 70 to 90 %
  coupled; skews shrank (CLK 7.06 to 0.63 mm) but none within its limit; on a 135-net subset only 3 of 9, and a
  third more time.
- **The patch against today's tree (checked 2026-12-03):** 101 commits and the rename later, `git apply -3`
  (with the package path rewritten) fails on 7 of its 29 files (`Diagnosis`, `Pairs`, `Relax`, `TopoState`, three
  tests) and conflicts in 6 (`Cli`, `Connection`, `Options`, `Paths`, `Drc`, README). Its new files (`Coupling`,
  `Coupled`, `CouplingTest`, `PairRoutingTest`) would come over nearly whole; the joins into `Paths`,
  `TopoState`, `Relax` and `Drc` have to be done again by hand against the escape, the ends, the repair and the
  exact step of the last two weeks.

## Boards to test on

| Board | Pairs | Size | Use |
|---|---|---|---|
| Synthetic (`CouplingTest`, `PairRoutingTest` of the patch, and new ones) | 1 to 3 | seconds | each step, as a unit test |
| PCBWorld 0316 (kicad-workshop fancyboard) | 1 (USB_D, gap 0.25) | 54 connections | the one PCBWorld board with a pair; seconds |
| The mainboard's 19-net subset (`RouteSome`, `pairs2/f19-*`) | 9 | 19 nets | the stage's first figures, with the patch's as reference |
| ulx3s (`boards/`, the bench) | 13 (USB, GPDI) | bench board | the bench and the perturbed set |
| Glasgow (`boards-large/`) | 29 | large, 5 min | the designers have 78 % coupled, 22 pairs over 80 % |
| CPArti | 2 | 54 min | late |
| The mainboard | 9 (PCIe, Ethernet; neck-downs at the pins, skew 0.13 and 0.15 mm) | 3:45 | the phase's end |

Every other board has no pair: with pairs routed as pairs they stay byte-identical, which is the first check of
any step.

## The steps, as proposed

1. **The measure in the router itself.** `plan.Pairs.report` gets what `pairs.py` measures: the coupled share
   of each pair at its gap (on the drawn lines), the side-by-side share, the skew against the limit, the vias of
   each net. `io.Check` checks the gap (no closer than the gap minus the margin where coupled) and, where a
   custom rule gives them, the uncoupled length and the skew. Then the routing can be judged on every run
   without KiCad and without `pairs.py`.
2. **The coupled route on one layer, ported.** The first stage onto today's tree, read again line by line (the
   agent's doubts of 2026-11-21: nothing proven between the two except on shared gates; a held mate moved by the
   re-laying in `commit`; `Ripup.total` not counting the rider's copper; `Slide` and `Terminals.straighten` not
   looked at). The pair is one wire in the map that weighs what both take, drawn as two.
3. **The ends: fan-in at the pads.** The two pads of a pair are seldom at the gap: each net leaves its pad by
   itself and meets the other within a short, symmetric stretch, the same at both ends. At a ball-grid part this
   is the escape (T6) for two balls at once. The mainboard's neck-downs (gap 0.1 inside `NECK_*`) belong here, as
   the narrow ends of T7 do for single traces.
4. **A change of layer as a pair of vias**, side by side at the pair's pitch (`diff_pair_via_gap` where a rule
   gives it), both nets through the same two-via site. Without it a pair that needs a via falls apart (the first
   stage's "one layer only" is why 3 of 9 coupled on the 135-net subset).
5. **The skew.** The shorter net lengthened to within the limit: a meander (serpentine) near the end where the
   mismatch arises, inside the room the pair has. The limits are in the `.kicad_dru` (`skew` with
   `within_diff_pairs`); without one, the default is to be asked.
6. **Judged** as every routing change: the boards without pairs byte-identical, the pair boards over perturbed
   runs, the mainboard over seeds; the coupled share, the skews and KiCad's errors per pair beside routed/open.

Steps 1 and 2 can start at once; 3 and 4 decide how many pairs couple on full boards; 5 is a stage of its own.

What the answers below change in the steps: the first stage's fallback (a pair that does not fit routed as two
loose nets) goes; a pair that cannot be laid as one stays open where it does not fit, keeps what was laid, and
is reported (step 2). In the negotiation a pair outranks a single net (step 2, and the repair). Step 5 takes the
default limit with a warning where the board gives none. An option `--pair-swap` (name to be settled) lets P and
N change places at a connector.

## The user's answers (2026-12-03, late evening)

The questions asked, then the answers, in the user's words where quoted (also in `decisions.md`):

1. **A pair that cannot be laid as a pair** is "not routed but reported. Partial routing could remain": no
   fallback to two loose nets; what was laid as a pair may stay, the rest of the pair is left open and reported.
2. **A pair before a single net**: "Yes, keeping a pair routed is more important than having a net routed." A
   pair may take room a single net then lacks.
3. **Which nets are pairs**: "For now use the names. Later we'll add some flexible way to make them be
   recognized."
4. **Skew without a rule**: "Take the skew limit for mainboard as default. Routing should give a warning when the
   default must be used because of absence of a real spec." The mainboard has two, 0.13 mm (PCIe) and 0.15 mm
   (Ethernet): the default is the stricter, 0.13 mm (my reading; to be confirmed).
5. **P and N swapped at a connector**: "By default no, but add an option that allows it; it is quite commonly
   possible."

## Journal

### 2026-12-03, late evening: preparation

The plan above. The patch checked against today's tree (above). The test boards found: of the bench only ulx3s
has pairs (13), of PCBWorld's 109 only 0316 (one); no other board of `boards/` has any (`perturb/Z3-def` JSON).
