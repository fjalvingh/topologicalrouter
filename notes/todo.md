# To do

The numbered list, agreed with the user; the only copy. A new item takes the next free number; a done or dropped
item keeps its number, marked so, and no number is used twice. **Next free: T32.** Each item says what it is,
where it stands and what is next; the journal has the evidence (the first full write-ups of T6, T7, T8 and T12 to
T15 are in `notes/06-todo.md`, the plans behind T9 in `notes/02-plans.md`).

## Open

- **T1. Results that do not jump between runs.** The mainboard's kept result moves 27 to 42 open (KiCad) and the
  variant sum by about 25 between seeds. First cause found and fixed (6167085, `TopoState.ownPadEdge`); six
  further changes to the negotiation and repair were out (`tried.md`). The drawing and its repair add a quarter of
  the final open and as much spread: **T1 now goes through T9.** Judge negotiation changes by the settled count
  (`stats.race[i].stages`).
- **T2. A cleanup pass** (2026-11-23): straighten traces that meander where a straight line would do, and take out
  vias a trace no longer needs. See what `Slide` and `redundant` do first. Kin of T26.
- **T3. Later: `Stitch`'s count by equal copper cross-section**: trace width x thickness against pi x drill x
  plating, from the stackup.
- **T4. Later: a stitching pass for planes**: a pad of a wide class joined to its plane by as many vias as its width
  asks.
- **T5. C54 and the power FETs (EXT_5V)** on the mainboard: a copper plane there looks out of place, the
  high-current line is narrow in places. Not looked at.
- **T6. Every signal ball of a ball-grid part leaves its footprint.** Escape (3b6cbcf) and the ways out (0d8b3b0)
  done; rings 1 to 3 of U1 all leave. Open for other boards: ulx3s's balls once the channels opened.
- **T7. Width gives way on branches, not on the trunk.** Narrow ends done (`Router.ends`, `pinched`, `squeezed`,
  `endZone`, rows and end groups, `endsAlways`, `viaWideEnd`, `neckShut`). **Not built: a connection to one
  component necked along its way** where its class's width does not fit (0086's C1-1 -> U1-4, the mainboard's
  MPU_3V3). Next in the width family.
- **T8. Differential pairs routed as pairs. The current phase (the user, 2026-12-03; the goal of the coming
  period, 2026-12-10: pairs laid acceptably first, then T8b).** Recognised and reported
  (0946b42); measured against the designers' boards (ours 5 to 19 % at the gap, theirs 44 to 78 %); a first
  coupled stage not merged (`pairs2.patch`, stale: to be ported). Plan, test boards and questions:
  `11-pairs.md`. Done since: steps 1 to 5 (laid as one wide net, vias in pairs, fan-in, ports, the skew by
  round meanders), the last copper check (`pairs.check`, as KiCad measures: copper in areas, circles).
  Mainboard's pairs alone 36/39, 8 of 9 (2026-12-06). 2026-12-07: `pairs.again` (`.passes`), `boneFirst`,
  `viaAhead`: the corner at U8 back to 3 open, the mainboard's pairs alone all nine. **On whole boards the pairs
  lose to the other nets** (2026-12-08: the mainboard 5 of 9 laid and KiCad 19 against 15; Glasgow none laid, 45
  against 24; `state.md`). Glasgow with `pairs.loose` as well: not a gain (2026-12-08 night, KiCad 30 open against 19). **`pairs.neck`**
  lays ETH_TRD3 on every seed and four more pairs over five, but costs 2 connections a seed, **all of them plain
  nets at U1** (2026-12-09, `11-pairs.md`: with an end at U1 33 open against 15 over five runs; elsewhere none
  lost). Next, when wanted: the neck in every area but `NECK_U1` (a scratch property), five whole seeds, a night.
  **2026-12-10, the design (the user, `decisions.md`):** pairs first on the nearly empty board; a pair that
  cannot be laid ends the run with a message that says which, where and why (a switch turns that off), the
  pairs that worked going back to KiCad; a pair too short to be laid as one is routed as two nets and the run
  still fails; a laid pair may be moved but never left open. The locked form is measured first (the night of
  2026-12-10). Built that evening: the warning before any routing for pairs wider than the balls they start
  among stand apart (`plan.PairFit`), the pair's width and gap from the command line (`--pair WIDTH GAP`).
  To build after the night: the two stages, the stop and its message. Known and open: a lead-in of a
  fanned-in end laid in front of another end's way out (Glasgow's Z10 before `pairs.wayOn`); **a pair
  twisted between its ends** (Glasgow's Z6): the trial `pairs.turn` (off, 2026-12-10) turns one lead round
  the other's pad at a fanned-in end; Z6 and Z10 laid whole, but Z11, Z9, Z8 then open on the 29 pairs alone
  (`notes/11-pairs.md` 22:20); to judge with the pairs-first stage, and its join time to cut (687 s against
  324). Vin of Glasgow's banks A and C: "P and N would cross at an end".
- **T8b. A negotiation in which a pair is changed only if it reconnects properly** (the user, 2026-12-10: after
  T8 has the pairs at an acceptable state). In the routing of the rest a laid pair may be moved (ripped up and
  laid again) only where it is whole and coupled again afterwards; otherwise it stays as it is.
- **T9. The drawing.** On the mainboard the first drawing turns a settled state into 600 to 700 violations a run,
  640 of 683 not at U1, most with room (the drawing's fault). Done: the corridor cap, `penLoad`, 8 repair rounds,
  `repLegal=try`, `guardOnward`, the ends. Open: the "missing discs" (a wire not told what its row neighbour bends
  round), a route winding round its own end via, J1603's top in NECK_M1_ETH (no small test for it yet), a specimen
  of the repair making a loop (km11g-big wire 11083 at U3-5). 2026-12-09: an open connection whose
  trace broke a rule says where (the log's note, the JSON's `why[].at`): next, minute-sized subsets round those
  places on the baselines (20 of 58 causes over four runs).
- **T10. The router's own vias give way** (plane vias, dog-bones): **parked** (the user, 2026-12-10;
  `notes/14-own-vias.md`, `notes/state.md`). The ceiling is high (the whole mainboard with `--fanout-last`: the
  best variant 2 and 4 signals open against 17 and 16, but 157 and 161 plane pads without room); the proof is
  done; the trial `-Dwe.planes.stubs=true` stays in the tree, off (the whole mainboard: KiCad 6 open in signal
  nets against 18, 56 in plane nets against none). If it is taken up again: first the whole-board test of the
  contested pads' vias placed first (`day9/first.sh`, prepared, not run; the rule for reading it is in the
  journal), then a stub as a connection of the negotiation.
- **T11. Bus nets** with 10 to 30 traces across their only way (SB*, DBG*); the mainboard's long ways round
  (MEM-START-L, 597 mm for 183) are a matter of order: the question for the user on 2026-12-05 (`state.md`).
- **T12. Later: a trace takes the long way round a pad beside its line** (the search costs gate middles).
- **T13. A real second BGA board**: Glasgow, PocketBeagle, CPArti and ulx3s from source are in `boards-large/`;
  measured with the mainboard. Not bench boards.
- **T14. Later: `RouteSome` and the KiCad count as bench tools.**
- **T15. Later: junction replan**: lift every connection with a piece on a via, delete the via, plan them as a group.
- **T16. Only if needed: an end not narrowed where nothing is near** (220eda2 done right): test the trace's real
  shape leaving the pad against the pads beside it.
- **T17. The via-site cases**: on Glasgow 22 of 54 open were "the via it needs does not fit", 7 of them "no room for
  a via site at this point of the triangle" (`topo.Sites`). Also 0086: a via's circle reaching into the channel
  beside it, which the capacity model cannot see (`tried.md`, viareach).
- **T18. Exact against the rule.** Done: `exact.early`, `padArcs`, the margin 0.001, round pads turned, the corner
  cut, `grownBase`; **`-Dwe.atRule` (off)** for a passage exactly the rule and routed vias at the rule (ulx3s 462 to
  463 of 463, PCBWorld 108). Left: gates of several wires at the rule, 0086, the perturbed bench and the mainboard
  for `atRule`.
- **T19. Unexplained: a smaller margin draws more copper** (km11g-big 6 to 9 % more with `padArcs` at 0.003 to
  0.001). Find which variant is kept and why, and whether `padArcs` or the margin does it.
- **T20. Unexplained: ulx3s takes 30 to 45 min once its ball gaps are open** (8 to 22 min variants). Where the time
  goes (`-Dwe.stageTimes=true`, `-Dwe.negLog`). `--fast` leaves out the repair's negotiation rounds.
- **T21. Boards that flip on any small change**: 0034 (`bridge.merged`, done), 0044 (`wideNarrow`, a knob, off; K = 1 the
  candidate), 0086 (routes 10 to 12 of 13 by any sub-micrometre change, cause not found). `wideNarrow` stays a
  knob, off (the user, 2026-12-08).
- **T23. A via or trace in a plane pad's spokes starves its thermal relief** (KiCad's `starved_thermal`): Glasgow
  90 against the designers' 18, CPArti 49 against 4, ulx3s 40 to 48. Keep traces off a plane pad's spokes, or
  count them as KiCad does (`tools/starved.py`). Part of T24 where the pours share the routed layers.
- **T24. A plane that shares its layer with traces is cut by them.** Step one done: `plan.Planes` counts the groups
  as KiCad does. Step two: `planes.join` routes each group cut off as a connection, a default since 2026-12-05
  (KiCad's open count down on every board with planes). The layer rule (`planes.dear`) tried, no gain. Left: the
  count's misses (LCD1's spokes).
- **T25. An area that forbids traces and not vias, taken exactly.** Done for the vias the router puts down by
  itself (fan-out, dog-bones, stitching: `Obstacle.tracesOnly`, `Room.TRACES_OUT`, 2026-12-03). Left: the
  routing's own vias still keep out of it, copper included (the planar map has the area as a hole). On CPArti
  no via before the routing changes (the crystal's GND pads are reached by the F.Cu pour); after it not measured.
- **T26. Long ways round where a straight line with a via at each end would do** (Glasgow: 24 nets at 1.5 times
  the designers' length or more). `-Dwe.replan.more=N` (off) is a first try, not judged. On the mainboard the big
  detours are not for want of a via (T11). 2026-12-05: in every search a via costs 170 median pad pitches of
  trace (`CostParams.viaCost` = 1.7 x `presCap`; the mainboard: 110 mm), and a connection takes at most 4: the
  designers' MEM-START-L (213 mm, 5 vias) could not be found, its 597 mm way round costs less. Next: the price of
  a via, and a direction per layer (the user: "why don't we experiment with it?").
  **2026-12-05: the price of a via.** A via costs 170 median pad pitches in every search (110 mm on the
  mainboard). `--cost viaCost=30` over three seeds: 215.7 open per variant against 244.7 (z -2.45), vias +1.5 %,
  copper the same, fewer detours (`09-stock-taking.md`). Next: other prices, the price in pitches in
  `CostParams.forMap`, then the bench, PCBWorld, Glasgow, CPArti, ulx3s. Layer directions (`layerDir=1`) lose
  (320 and 276 against 246): off.
- **T27. Copper of a footprint between two pads of different nets that is no declared net tie** (every whole
  ulx3s run: 11 to 20 KiCad clearance errors and up to 3 shorts at RP1 to RP3, `09-stock-taking.md`, "`atRule`
  becomes a default". **2026-12-05 evening:** the errors are teardrops, met from the pad's side, filling the pad
  up to the strip of the bridge we cut away. Mended: a teardrop's pad part leaves out foreign copper within the
  clearance (`Teardrop`, always), and `-Dwe.tieDeclared=true` keeps the bridge whole where the footprint
  declares no tie (`Kicad.apply`). **Done 2026-12-06:** ulx3s with both (`ulx3s/t27-tie`): the same routing,
  0 KiCad errors of traces or teardrops at the jumpers (were 11 and 1 short); `tieDeclared` on by default. Left:
  the footprints' own pad-to-bridge errors (6), not ours. Older notes follow. ulx3s: the
  normally-closed solder jumpers RP1 to RP3, an `fp_poly` on B.Cu bridging P3V3 and +3V3). `Kicad.apply` takes it
  as a net tie: the pads cut out of it, and the check lets the two nets touch it. KiCad has a net tie only where
  the footprint says so (`net_tie_pad_groups`); else the polygon is copper of no net, measured whole. The joins
  of +3V3 and +1V1 (now a default) came 0.085 to 0.112 mm from it where 0.127 is asked (ulx3s pairs alone,
  2026-12-05: 6 KiCad clearance errors). Its pads overlap the polygon (8 KiCad errors of the board's own).
  **Where (2026-12-05, `scratchpad/u4/kc11/kicad/drc.json`):** RP3's polygon (0.8 x 1.0 with a 0.1 stroke,
  read with it) overlaps pad 2 by 0.13 mm (pad y 78.63 to 79.92, polygon to 78.76). We cut the pads out, so the
  router never sees that strip; the +3V3 join lands in pad 2 at its corner (y 78.74 to 78.88): inside its own
  pad to us, 0.085 mm from the strip to KiCad. `tied` matters only to our check (`Check.java`), not to routing.
  So reading `net_tie_pad_groups` alone is not the fix: a trace that lands on such a pad must keep clearance from
  the whole polygon inside the pad too, i.e. the pad needs a landing area smaller than its copper (pad minus the
  polygon grown by the clearance), which touches the pad, exit and check code; the pads' own overlap stays the
  board's error. Taking the polygon whole as an obstacle of no net would make the pads "closer to other copper
  than the clearance" and leave them open.

- **T28. The KiCad plugin** (the user, 2026-12-08; `kicad-plugin/`, `13-kicad-plugin.md`). A first version: an
  action plugin that writes the board, exports the DSN in a Python of its own, runs the router and imports the
  session; tried outside the editor (a small board the whole way, KiCad no error). Next: the user tries it in
  the editor; then Windows and macOS (finding Python and Java), the manager's install, undo.

## Done or dropped

- **T30. Another pair's wide trace, narrow in its neck, in `PairTune.near`** (done 2026-12-09: `near` and
  `clear` draw a wide net not yet split narrow in its necks' cores; `12-review-fixes.md`). The fault was latent
  (no wide wire is left when the skew is tuned) and is not why `mb-n8-f3`'s ETH_TRD2 is "not tuned": that message
  stands without the neck too.
- **T31. A night that evaluates itself** (2026-12-10, the user's idea to save tokens). The night's script, when a
  pair of runs ends, writes the report (`nightreport.py`) and starts a fresh non-interactive session (`claude -p`
  with a brief, `--allowedTools` limited to the scratch tools, the run script and the journal) that evaluates it,
  writes the journal and may queue the next runs; it exits. Continuity in a night log; a lock so one session at
  a time; the script enforces memory and the end time; no commits, no pushes; code changes only after a first
  night has shown it behaves. About half a day; try it on a short run in the day first.
- **T29. `--ses PATH` for the router's window** (done 2026-12-09: `MainWindow.sesPath`, the plugin passes it;
  `13-kicad-plugin.md`). Still open from it: the window's settings when run from the plugin (`settings.json`
  beside the jar, lost on a reinstall through the manager).
- **T22. The check and a pad's or class's own clearance under the default's** (done 2026-12-03, `io.Check`,
  `Pad.override`).
