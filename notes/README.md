# The notes

Kept current (rewritten, not appended to):

- `state.md`: where the work stands: each board's baseline, the defaults, the candidate switches, what waits for
  the user.
- `todo.md`: the numbered to-do list.
- `decisions.md`: the user's decisions and principles.
- `tried.md`: what was measured and taken out.
- `boards.md`: the large boards' origins and the scratch tools that run and measure them.

The journal (the evidence, by date; `01` to `05` are the sections of `CLAUDE.md` before 2026-11-22, moved word for
word, commit baa0a7c has the file whole). The scratch results they name are in `build/eval-2026-11-17/` (ignored by git, gone after `./gradlew clean`).

- `01-state-and-findings.md`: the mainboard runs of 2026-11-17 to 2026-11-21 in full (router's and KiCad's counts,
  DRC, open by ring of U1, causes), and the evaluation of the open issues of 2026-11-17.
- `02-plans.md`: the plans of 2026-11-18 (power layers, plane stubs, the wire's weight, plane vias first) and
  2026-11-20 (diagnosis, repair, rule violations and the drawing's faults, the reviewer's reading of them).
- `03-speed.md`: the profiles, the locating grid, threads, batches, the search window.
- `04-freerouting.md`: Freerouting 2.4.1 and 2.5.0 on the mainboard.
- `05-night-2026-11-21.md`: the night's 26 changes, runs R1 to R6, what was kept and taken out, the morning of
  2026-11-22 (the user's rule on widths).
- `06-todo.md`: the first full write-up of the todo items of 2026-11-21 (the BGA escape, width on branches,
  differential pairs, and later items); the list itself is `todo.md`.
- `07-night-2026-11-22.md`: the day's commits judged on the mainboard (runs n43, n44a to d), 220eda2 out, the night's changes;
  T1 on 2026-11-23 (the stage log, the subsets, the pad-edge fix 6167085); the night of 2026-11-23 to 24 (six
  convergence changes, none kept; where the mainboard's open come from by stage) and its morning report.
- `08-drawing.md`: why upstream gains do not reach the result (2026-11-24), and the night of 2026-11-24 to 25 on the drawing (the split, withdrawal, what was out; morning report): what drawing and repair add by stage,
  two kinds of drawn violation on a within-capacity topology (a missing disc; a corner touched with no gate
  crossed), how often on random boards, what the diagnosis says about routed vias, and the measurements in
  progress (`we.t1.viaBlame`, violations by partner). Pictures in `notes/img/` (made by `tools/pictures/`).
  Section 9: the corridor cap and `penLoad` (2026-11-25), the repair replay; section 10: the night of 2026-11-25
  to 26 (the mainboard with them, the `Slide` via bug and `viaToVia`, what the repair opens, 8 repair rounds,
  morning report 10.6); section 11: the night of 2026-11-26 to 27 (the router's repair, `repLegal=try`, a
  route's own vias kept apart).
- `09-stock-taking.md`: from 2026-11-27 on, in the order of the days. Faster tests and the main negotiation;
  the decision to make the common boards route fully first and PCBWorld-Bench as their test; exactness
  against the rule (T18: the exact step, `padArcs`, the margin 0.001, round pads turned, the corner cut,
  `grownBase`); `--fast`; T9 on one-second boards and the width family (`endsAlways`, `viaWideEnd`,
  `neckShut`, `wideNarrow`); the nights of 2026-11-28 to 12-03 with their morning reports (the mainboard,
  the perturbed bench, Glasgow, CPArti, PocketBeagle, ulx3s from its KiCad source); 2026-12-03: a passage
  exactly at the rule (`-Dwe.atRule`) and the routed via at the rule, pairs measured against the designers'
  boards, the plane nets counted as KiCad counts them and their groups joined (T24, `plan.Planes`,
  `-Dwe.planes.join`), trace lengths against the designers', T22, the layer rule for planes (tried), the
  long ways round and the wound traces (T26), and the mainboard as its source routes it (a direction per
  layer); the night of 2026-12-04 to 05 (`atRule`, `giveBack.drawn`, `planes.join`, `replan.more` on every
  board).
- `11-pairs.md`: the differential pairs phase (from 2026-12-03): what is there, the boards to test on, the steps,
  the questions for the user, and its journal.
- `12-review-fixes.md`: what was mended after the review of 2026-12-06 (`improvements-2.md`): the fixes by
  finding, their bench checks and perturbed sets, blinkSP1 on its own outline, the pairs' join timed.
- `13-kicad-plugin.md`: the KiCad plugin (`kicad-plugin/`, from 2026-12-08): how it routes, what was tried
  outside the editor and what not.
- `14-own-vias.md`: T10 (from 2026-12-09): the router's own vias (plane vias, dog-bones) giving way; what it
  can gain, counted, and the journal.
- `10-days-2026-11-22-to-12-03.md`: `CLAUDE.md`'s "Start here" entries of those days, word for word (the
  summary of each day as it was written), the mainboard's results table to 2026-11-27, and the memory
  measurements of 2026-11-19.
