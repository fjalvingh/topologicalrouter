# Todo in full (agreed with the user)

The numbers (T1, T2, ...) are those of the Todo in `CLAUDE.md`, fixed from 2026-11-23; the list there has every item.

Moved word for word from `CLAUDE.md` on 2026-11-22 (the whole file as it was is commit baa0a7c).
Where the text says "above", "below", "under State" or "under Next", it may mean another file of `notes/` (see `notes/README.md`).

## Todo (agreed with the user; pick each up when it is the best time for it)

- **T6. Every signal ball of a ball-grid part leaves its footprint (asked 2026-11-21).** The user's words: "The most difficult thing
  to fix after routing on the mainboard is routing manually from the bga footprint. At the very least fanout should make all
  signals escape that footprint." State on 9dd2507 (`mainboard-drawing`, `tools/exits.py SES ring ...`): 155 of U1's 163 signal
  balls leave (ring 1: 53 of 53 by a trace; ring 2: 32 of 40; ring 3: 24 of 24 and deeper 46 of 46 by their dog-bone via or a
  trace); the 8 that do not are all ring 2: C2, D21, E21, N2, P21, U2, U21, W2. Four are blocked at the footprint (the gap
  between two outer balls taken, or narrowed after a rule was broken: U2, C2, N2, U21), four fail elsewhere on their way
  (a via that does not fit: D21, E21, W2; at the far end: P21) and have no escape only because a connection is drawn whole or not at all.
  1. *The escape of a connection that stays open is drawn* (at the end: from the ball to just outside the footprint where a
     gap is free; like the dog-bone that is kept for an open connection). Changes nothing in the routing. The fallback of 2.
     **Built 2026-11-21 (the user: "yes"); COMMITTED as 3b6cbcf on the user's word ("Commit, then continue") after the
     mainboard run below (`rep/we-escape.jar`; 228 tests pass).** `plan.Escape` (new): for each open
     connection, each end that is a ball of an area array (`Router.array`, as `Dogbone` finds them) or the via of its
     dog-bone, from which no trace leaves the array yet (the pieces of copper by the laid wires and the bones; the
     array is its balls' hull, a pitch wider) and whose other end lies outside it: a search from the pad under the
     hard cap with `reach`, `Paths.viaPoints` for where a via may stand, the places outside the array in order of
     cost so far plus half the distance to the other end, room on the other trace layers asked (`Kernel.rooms`),
     up to 64 commits tried. The escape is a `Connection` of its own (`escapeOf` = the open connection; id from
     `ctx.nextWire`), committed with a plan of one route and one new via (`Context.commit` takes a plan that ends on a
     via as it is), put in `ctx.conns`; the open connection stays in `ctx.unrouted`. `Router.escape` (from
     `routeBoard`, after `keep` and after `Diagnosis.connections`, which moved up to before it): `Escape.make`,
     `realize`, an escape whose wire the check names is barred and all are made afresh after `Escape.undo`
     (`ctx.conns.remove` of the escapes, then `restore`: a restore would otherwise take an escape for an open
     connection), until the drawing has no more violations than before. `redundant` is not given the escapes' vias
     (else the trace to a via only it ends on is dropped as a dead end). `RoutingResult.escapes` / `stuck`
     (`Escape.Made`, `Escape.Left` with the reason), `Cli.escapeNotes` (two kinds of line after the `unrouted:` lines),
     `DumpRoute` writes `escapes` and `stuck`, `Options.escape` (on), `--no-escape`, README and architecture.
     Test: `RouterTest.theBallOfAnOpenConnectionGetsATraceOutOfTheArray`; 228 tests pass.
     *Checked:* the nine bench boards byte-identical (`rep/bench-esc1` against `rep/bench-loc2`; none has an open
     connection at an array). Rings 1 and 2 subset, plain variant (`rep/esc-r12b.log`; `RouteSome` prints the notes
     now): 228 of 232; of the three open balls U1-AA1 got its trace and via, the check is ok; U1-E1 "its trace gets
     out, but no place it reaches has room for a via on every layer"; U1-E2 "no way out through gaps with room"
     (its gaps are too narrow for its trace: the MPU_UART_RXD width case).
     *Limits seen:* an escape ends on a via, and a via needs room on every layer just outside the array, where the
     back has the decoupling capacitors: a trace end without a via would need an end point that is no via in the
     maps (a site on one layer), not built. A ball whose gap is taken has no escape: that is step 2.
     *Not run yet: the full mainboard.* **The user agreed (2026-11-21, "yes") to start, as soon as the control run
     `mainboard-heat8` has ended, a mainboard run with the escape and B and D: `rep/we-esc-draw.jar` (the tree with
     `draw2.patch` applied; 229 tests pass), the window off, `--workers 24 --portfolio 8 --heat 8`, `-Xmx16g`, into
     `mainboard-escape/`. To be compared with the control variant by variant (open per variant, causes, U1's balls
     with no way out, KiCad's count). STARTED at the time in `mainboard-escape/start.txt`.**
     **Result (2026-11-21, one run, `mainboard-escape/`, checked with `tools/kicad_check.sh`): 1179 of 1231 (control 1178),
     KiCad 70 of 2358 open (71): signals 51 (52), plane nets 19 (the same pads); DRC 9 `skew_out_of_range`, 23 `via_dangling`
     (15: the six escape vias are dangling by design), 1 `copper_sliver` warning, nothing else from the routing; length
     ratio 1.266; 1:43 wall, CPU 64 400 s, 18.2 GB.**
     *B and D, per variant against the control (the escape runs after the race and changes none of this):* open
     68, 51, 83, 72, 65, 82, 69, 68 (558) -> 75, 50, 72, 66, 69, 79, 67, 77 (555): fewer in 5, more in 3. Causes of the kept
     result: `RULE` 13 -> 11, `CHANNEL` 19 -> 18 (**through a gap narrowed by `penalise` 11 -> 5**, too narrow when empty
     6 -> 7), `VIA` 12 -> 8, `CROSSING` 2 -> 4, `WALLED` 2 -> 2, **`FITS` 3 -> 7**. A wash in what is routed, as on the bench:
     fewer rule cases and fewer gaps closed for good, but the gross rule cases stand (0 mm against pads R21-2 and Q3-1:
     the wide trace's end, kind A; 0.006 at J1601-16; 0.024 against a plane via; 0.09 against CFG_CCLK).
     *The escape:* 19 balls of open connections at U1; **6 got a trace out to a via** (H22, K21, AA5, M20, P19, R19),
     13 did not: 9 "no way out through gaps with room" (U2, D21, B2, K10, AA3, M21, N2, P21, U21), 2 reach no place where a
     via may stand (N12, F19), 1 whose via fits at none of 3 places (B1), 1 whose trace out would break a rule (N3).
     `tools/exits.py` on rings 1 to 3: trace out 85, via inside 23, none 9 (AA3, B1, B2, D21, M21, N2, P21, U2, U21; the
     control's 8 were other balls in part: the routing differs through B and D). So the escape after the routing serves
     a third; the nine with their gap taken need step 2 (the exits planned before the routing).
     *Found on the way: the last fill leaves connections that fit.* 7 are open with "there is room for it now" (3 in the
     control; /level/Q-S7-5, /level/G-S2-5 and /level/G-S1-2 in both). `fillLast` records in `Context.broke` what it
     places and the check names, so these were not placed by it: either the room came after it (it only rips, it never
     fills again after taking one out; `Slide.slide` runs after it), or it was skipped. The 119-net subset shows one
     such case with HEAD's code (`rep/tA.log`): the quick test.
     **Looked into (2026-11-21, `rep/fill-trace.patch`: a temporary trace, `-Dwe.trace.fill=true`; `rep/tf1.log`,
     `rep/tf2.log`, `rep/we-tf2.jar`): the room comes from `Slide.slide`, which runs after `fillLast`.** On the subset
     the last fill places none of the four open ones; after the vias are slid the same four are open and
     /level/Q-F4-1 fits. With a second `fillLast` after the slide (temporary switch `-Dwe.fill.after=true`) it goes in,
     the drawing is clean, the check ok: 272 of 275 instead of 271.
     **Built (2026-11-21, the user: "Commit, then continue"); COMMITTED as 65d628f on the user's word ("Commit, then run
     mainboard"; the documents as bac98b1, without what concerns `plan.Breakout`): `Router.routeOnce`
     calls `fillLast` once more after `Slide.slide`; a line each in the method's comment and `docs/architecture.md`;
     no new test: no small board is known on which the slide frees room).** 228 tests; the nine bench boards
     byte-identical to the committed code's (`rep/bench-fill2` against `rep/bench-esc1`; `rep/we-fill2.jar`).
     Perturbed set of it with B and D on top (`rep/we-fill2-draw.jar`, `rep/fill2-and-draw.patch`, 229 tests):
     `rep/pH`, compared with `rep/pF` (B, D and one fill) and `rep/pG` (the fill alone, which is the commit's routing)
     in `rep/compare-pF-pH.txt` and `rep/compare-pG-pH.txt`.
     **Result (2026-11-21; no violation in any run).** *The second fill on top of B, D and one fill (pF -> pH):*
     km11g-big more in 3, the same in 6, fewer in none (3568 -> 3573); ulx3s more in 1 (1906 -> 1907); the other
     seven the same in every run; "has room now" among km11g-big's and blinkSP1's open 2 -> 0.
     *B, D and both fills against the commit's routing (pG -> pH):* km11g-big more in 4, the same in 3, fewer in 2
     (3570 -> 3573, median 397 both, range 394..399 -> 395..398; vias 320 -> 308); blinkSP1 fewer in 1 (522 -> 521);
     ulx3s more in 1; the rest the same. Causes of what is open on km11g-big and blinkSP1: traces across 10 -> 8,
     no room 5 -> 5, via 4 -> 3, rule 2 -> 3, fits 0 -> 0.
     **So the second fill gains and never loses; with it B and D are no longer a loss on the bench (a wash, +3 of
     6000) and a wash on the mainboard (1179 against 1178, gaps narrowed for good 11 -> 5). My recommendation to the
     user: commit the second fill; B and D may go in with it (correct by the disc measurement, harmless in what is
     routed) or stay a patch until the missing discs are built. NOT DECIDED BY THE USER YET.** The user declined an extra subset run while the control was going: nothing
     else is to be started on the machine during a mainboard run that is being timed.
  2. **BUILT 2026-11-21 as `plan.Breakout` (the user: "Commit, then continue"; IN THE WORKING TREE, NOT COMMITTED, NOT YET
     RUN ON A REAL ROUTING; the full test suite not run with it yet).** Runs first in `Router.routeBoard` (after `neck`,
     before `Dogbone.place` and `Fanout.before`: they have more places to choose from and keep clear of the stubs).
     Per area array (`Dogbone.fields`, the detection factored out of `Dogbone.place`: part, balls, layer, lattice, extent,
     `ring(k)`): each ball of a routed net with a pad outside the array, in ring 2 or deeper and below the dog-bone
     depth (every ring from 2 when dog-bones or vias are off), not boned: on each of its nearest sides the channel
     either side of it; a way = ball centre, half a step diagonally into the channel (the middle of four balls),
     straight out to `BEYOND` = 1.0 pitch past the outer row. `Room.stub` / `Room.clear` say whether it may lie there
     (as `Dogbone`'s stub); `Dogbone.assign` gives the channels out: as many balls as can be, cost = how far the way
     turns from the line to the net's nearest pad outside the array (0 to 200) plus 1000 per ring deeper than 2.
     The stub is a pad (`boneOf`), its end a round of the trace's width on the ball's layer with the new
     `Pad.stubEnd` (a terminal though no via: `Pad.terminal`), the ball's `boned`; a `Dogbone.Bone` with the three
     points. In `Router`: `broken` beside `boned`; its bones go to `redundant` and to the bones drawn as traces;
     `stats.brokenOut` (the line "ways out laid before routing at U1 40 of 40"), printed by `Cli` and the app.
     `Escape.make` takes a ball with a stub end as out already. `Options.breakout` (on), `--no-breakout`; README,
     architecture, PORTING.md. Tests: `plan.BreakoutTest` (three), `RouterTest.aBallOfTheSecondRingIsRoutedFromItsWayOut`
     (a 6 x 6 array routed in full and clean from the stub ends); they and `DogboneTest` and the escape test pass.
     **Mainboard preparation only (`brk/` : `Prep6`, `brk/we-brk1.jar`): 40 of 40 ring-2 balls get their way out;
     dog-bones 227 -> 218 of 227: the nine are outer-row plane balls (A7, AA22, AB19, L22, V1 GND; C1, F22, N1, T22 +3V3),
     which the fanout before routing then serves (plane stubs 913 -> 922, plane vias 721 -> 729; plane pads with no
     place 20 both). The other order (dog-bones first) gives 34 of 40.**
     **Checked (2026-11-21):** 232 tests pass (two older dog-bone tests adjusted: a second-ring ball is boned to its
     stub end now; `stats.dogbones` counts the kept dog-bones only, it had subtracted all ways out, kept or not:
     a way out whose ball's connection is unreachable is left off like an unused dog-bone). The nine bench boards
     byte-identical (`brk/bench` against `rep/bench-esc1`, `brk/we-brk2.jar`; ulx3s gets none).
     **Rings 1 and 2 subset, plain variant (`rep/brk-r12.log` against `rep/esc-r12b.log`): 229 of 232 (228), check ok;
     every ball of rings 1 and 2 leaves the array (E1 and E2 were shut in; MPU_UART_RXD at E2, "3 gaps too narrow for
     its trace", is routed); open: SB7 twice (a rule, at U702, away from U1) and FPGA-TS2-L (its via does not fit;
     its ball AA5 has its way out); 535 s (568 s).**
     **Mainboard run STARTED on the user's word ("Commit, then run mainboard"; the time in
     `mainboard-breakout/start.txt`): `brk/we-brk2.jar` = HEAD bac98b1 with the ways out (`brk/breakout.patch` is
     the tree's diff; `brk/full/` a copy of every file of it), so the second fill and the escape are in it, B and D
     are not; `--workers 24 --portfolio 8 --heat 8`, `-Xmx16g`, into `mainboard-breakout/`. When it ends:
     `tools/kicad_check.sh`, `tools/exits.py SES 1 2 3`, and against the control `mainboard-heat8` variant by variant
     (open 68, 51, 83, 72, 65, 82, 69, 68; KiCad 71: signals 52, planes 19; 8 balls shut in; causes RULE 13,
     CHANNEL 19, VIA 12, FITS 3, CROSSING 2, WALLED 2). The run differs from the control by the second fill too.
     Nothing else is to be started on the machine while it runs.**
     **RESULT (2026-11-21, one run, `mainboard-breakout/`, checked with `tools/kicad_check.sh`): 1180 of 1231 (control 1178),
     KiCad 69 of 2358 open (71): signals 50 (52), plane nets 19 (the same pads); DRC 9 `skew_out_of_range`, 18 `via_dangling`
     (15), 7 `track_dangling` (the ways out of seven second-ring balls whose connection is open: SB15 M2, DBG14 B16, LED8 E21,
     LED12 F21, LED15 G21, FPGA-SOURCE M21, FPGA-TP1-H N2; there by design, to route on from), 1 `copper_sliver` warning;
     length ratio 1.269; 1:55 wall (one variant took 6792 s; the others 4100 to 4950 s, the control's 4360 to 6020 s),
     CPU 56 950 s (63 200 s), 18.0 GB.**
     *Per variant against the control:* open 68, 51, 83, 72, 65, 82, 69, 68 (558) -> 54, 66, 64, 59, 72, 61, 49, 50 (475):
     fewer in 6, more in 2 (the control's best, variant 2, 51 -> 66; the best is now variant 7 with 49). -15 % in sum; the
     second fill is in it too, but it had 3 to place in the control's kept variant, so most of the 83 is the ways out.
     Copper per variant 31 740 -> 33 071 mm (+4 %), vias 941 -> 955, a variant's time 5198 -> 4752 s.
     *Causes of the kept result (49 open):* `RULE` 13 -> 6, `CHANNEL` 19 -> 14, `VIA` 12 -> 13, `CROSSING` 2 -> 14, `FITS` 3 -> 0,
     `WALLED` 2 -> 2. **19 of the 49 pass a gap narrowed by `penalise` after a rule was broken there (13 in the control):
     that is now the largest single thing in the way.**
     *U1 (`tools/exits.py` rings 1 to 3):* trace out 89 (85), via inside 22 (24), none 6 (8). **All 40 balls of the second
     ring have copper out of the array (8 were shut in). The six without are all of the OUTER row: A21, AB3, D22, E22, P22,
     Y22 (none of the outer row was shut in before).** Open connections by ring: ring 1: 7 (0 in the control), ring 2: 10 (10),
     deeper 10. So ring 2 has as many open as before, but each now starts outside the array; and seven outer-row
     connections are lost. What the diagnosis says of them: LED6 (D22), LED8 (E21), LED9 (E22) all "no room in 6 to 11 gaps,
     all narrowed after a rule was broken there, the first between the way out of U1-F21 and a via of LED4";
     USB_UART_TXD (A21) the same beside the way out of B21; CFG_MOSI (P22) beside that of P21; TP4-H (AB3) beside AA3's.
     So rule violations of the first drawings just outside the array, beside the stub ends, get their gaps closed for
     good, and the outer ball beside them has no other way.
     *Escape:* 13 balls of open connections without copper out; 2 made (Y3, Y9); 6 no way out through gaps with room
     (P4, K10, AB3, P19, P22, U12), 2 would break a rule (Y22, Y8), 2 reach no place for a via (A21, E22), 1 whose via
     fits at none of 3 places (D22).
     *Wording mended after the run (in the tree, 232 tests pass):* the diagnosis called a way out's stub "the dog-bone of";
     now `Diagnosis.Kind.WAY_OUT`, "the way out of U1-F21" (`Diagnosis.of`, `Cli.said`). The jar with it is `brk/we-brk3.jar`.
     **My reading: the ways out do what they are for and every variant but two gains; commit them. Not met yet: "all signals
     escape" (6 outer-row balls). Two general next steps, for the user to choose: (a) the outer row gets its way out too
     (straight out to the same line: then every ball of rings 1 to depth has copper out by construction, and the routing
     starts from a row of ends outside the array); (b) `penalise`'s narrowing given back when what broke the rule there
     has gone (19 of 49 open). NOT DECIDED BY THE USER YET.** **The ways out are COMMITTED as 0d8b3b0 on the user's word ("Commit the exits"), with `Kind.WAY_OUT`, the tests and the documents' parts on them.**
     The original note: *The escapes are planned before the routing:* every signal ball of rings 1 and 2 matched to a gap between outer balls on
     the empty board (gaps towards each ball's target; 78 of the 84 outer gaps have room for a trace, ring 2 needs 40), the
     stubs laid first and carried as the dog-bones are (`Pad.boned`, `Dogbone.Bone`), the routing starting outside the
     footprint. Fixes the order of the exits early: needs a mainboard run to see what that costs further out.
  Best time: after the drawing work in hand is settled (the last fill's verdict; the repair of the drawing), since four of
  the eight are the gap issue; and before the next full mainboard run, so that one run measures it.

- **T7. Width gives way on branches, not on the trunk (the user's idea, 2026-11-21; the form step 5 of the plan above should take).**
  **State 2026-11-22:** form (a) is built and committed (`Router.ends`, `pinched`, `endZone`; the branches to plane
  pads); the user's rule of that day (see "Start here") is in the working tree: the neck only for nets that end in
  the courtyard, no net narrowed all along unless `--narrow-nets`. Form (b), a connection narrowed along its way
  where its class's width does not fit, is not built; it must stay within the rule (a single trace to a single
  component, reported).
  The user's words: "the main body of the trace needs to keep its width. But individual end points, i.e. feeding one
  component, can be less wide." On 9dd2507's mainboard run 9 of the 51 open signal connections are of the wide classes
  (BUS_5V_F; +1V8 two; MGTAVCC; /power/MGT_1V8 five, each "1 gap too narrow for its trace with nothing in it" at a pad),
  and all 20 open plane pads are (13 of them a resistor's or capacitor's pad 3 to 78 mm from its plane: a branch to one
  part, to be routed at 2.0 or 0.6 mm today). Two forms:
  (a) *at an end:* within about the pad's size of the pad or via it ends on, a trace is no wider than that pad or via
  (never under the minimum width; `Rules.cappedIn` does this for plane stubs). Always sound: the pad is the narrow place
  anyway. Takes kind A of the rule cases away and the five MGT_1V8 gaps.
  (b) *a whole branch:* a connection of the net's tree that ends on a pad with no other connection (a leaf) may be as
  narrow as that pad all the way, where the class width does not fit; the connections between (the trunk) keep the class
  width. Not sound by geometry alone: the leaf may be the source of the rail (a regulator's pin), whose branch carries
  everything, and a net of two pads has only one connection. So: narrowed only where needed, never on the trunk, every
  narrowed branch reported with its width and length (the user's `power_width.py` classifies thin runs the same way:
  branch, parallel, path), and a way to name the parts that source a rail if it is needed.
  Rests on the drawing keeping neighbours off a trace's real shape (a width that changes along the way).

- **Differential pairs, first part: recognised and reported (2026-11-21, done by a sub-agent in a worktree, reviewed
  (`Pair.java`, `Kicad.pairs`) and merged on the user's word: committed as 0946b42; 227 tests. The worktree
  `.claude/worktrees/agent-a49185b2e188ca926` and the untracked `.claude/` directory in the repository are the agent's;
  `rep/pairs/` has the patch).** `board.Pair` (name, the two nets, gap, width, skew limit,
  the gap per rule area; `Pair.named`: nets that differ only in a trailing `_P`/`_N` or `+`/`-`), `Board.pairs` (set in
  `io.Dsn`), `io.Kicad.projectPairs` (the class's `diff_pair_gap`, `diff_pair_width`) and `Kicad.pairs` (the `.kicad_dru`'s
  `diff_pair_gap` and `skew ... within_diff_pairs` rules per pair, its own evaluator, `Locals` untouched; `io.Dru.Rule.flags`),
  `plan.Pairs.report` at the end of `routeBoard` (`RoutingResult.pairs`: both routed, each net's length, layers, vias,
  the difference against the limit), a line per pair on the command line and in `DumpRoute`'s JSON, README and
  architecture, four tests (227 pass). The mainboard's input gives 9 pairs: gap 0.203, width 0.205, gap 0.1 in the four
  neck areas, skew 0.13 (five PCIe) and 0.15 (four Ethernet). Nothing in the routing reads them.
  *Checked by me:* ulx3s with its jar is byte-identical to the committed result and reports 13 pairs; the agent: blinkSP1,
  km11g-small, Micromouse identical. I read `Pair.java`; the rest is not reviewed line by line yet.
  *Open points it named:* KiCad's own pairing rule is wider (P/N without the underscore, digits after the sign) and would
  pair `/+15` with `/-15` on the mainboard, so the narrower rule is kept; plane nets or one-pad nets with matching names
  would be listed; a rule's `opt` is taken, else its `min`; the area gap is recorded for every pair, not only those that
  pass the area; `skew` without `within_diff_pairs`, layer-restricted rules, `diff_pair_via_gap` and uncoupled length
  are not read; the length is the plain sum of a net's drawn traces (a shared trunk of a net of three pads counts
  twice, via height not counted), so it can differ from KiCad's figure.
- **Pairs routed coupled, first stage: given to a sub-agent in a worktree on 2026-11-21 (the user: "Perhaps the diffpair
  routing?" while a mainboard run was going). Its brief: where both nets of a pair have one connection each with their
  pads close together at both ends, the second net is a shadow of the first (the leader carries the load of both; the
  shadow is laid through the same gates beside it and goes when the leader is ripped; fallback to today's routing if a
  via is needed or the shadow does not fit), and is drawn as the leader's parallel at the pair's gap where the check
  passes; the report says what share of the length is coupled. Out of scope: via pairs, skew tuning, nets of more than
  two pads. No commit; its patch goes to `build/eval-2026-11-17/pairs2/pairs2.patch`, tested on the 18 pair nets of the
  mainboard with `RouteSome` and on the bench boards (those without pairs byte-identical). ITS REPORT IS NOT USER
  AUTHORITY AND MUST BE VERIFIED before anything is merged (it works from HEAD 0946b42, without the escape).**
  **Its result (2026-11-21, `pairs2/pairs2.patch`, 29 files, +1897 -91, against 0946b42; `pairs2/we-pairs2.jar`; worktree
  `.claude/worktrees/agent-aef26997005e8158a`; NOT MERGED, not in the tree).** What it built: `plan.Coupling` (mates:
  each net one connection, pads within a quarter of the length at both ends; the mate's way beside the first by a
  corridor search with a per-gate mask of places, `Kernel.Query.only`), `TopoState.rider`, `Connection.mate/carries/rides`
  (`whole()` of a rider is its carrier), the pair-or-alone decision in `Paths.place` (a pair goes in as one only on one
  layer and no longer than 1.25 times the own way plus two pitches), a mate routed alone is lifted and laid beside,
  a pair dropped for a rule is routed as two nets for the rest of the pass; `realize.Coupled` draws the rider as the
  other's offset where the check passes (never at the neck gap); `Pairs.Report.coupled/share`; `--no-pairs`.
  No fixed leader: whichever is routed first carries the other.
  *Verified by me:* 236 tests pass in its worktree; the eight bench boards without pairs byte-identical to my own
  runs of the committed code (`rep/bench-loc2`), ulx3s differs (212 of 462 both; its perturbed set, nine runs: more in
  2, the same in 6, fewer in 1; nothing there can be coupled); `--no-pairs` byte-identical to the baseline on the 19-net
  subset; two runs identical. **19-net subset (the 18 pair nets and one default-class net, plain variant): 19 of 19
  both; 6 of 9 pairs laid as one, 5 of them with 70 to 90 % of their length at the gap (0 to 10 % before); through
  KiCad (`pairs2/f19-base/kicad`, `f19-new/kicad`): no clearance or gap error in either, 9 skew errors in both, but the
  skews shrink: CLK 7.06 -> 0.63, TRD3 45.0 -> 2.9, TRD1 3.9 -> 2.3, TRD0 2.3 -> 1.9, TX 0.89 -> 0.17 (KiCad's CLK
  figure is 0.63, not the report's 0.047: no pair is within its limit by KiCad's measure).**
  *The 135-net subset (rule.nets and the pairs), one run:* 284 of 291 against 286, 3 of 9 laid as one, 248 s against
  187 s: fewer couple once the board fills, and it costs a third more time there. Not perturbed, no mainboard run.
  *The agent's own doubts:* nothing between the two is proven only on shared gates (near the pads something can lie
  between); a held mate can be moved by the re-laying in `commit`; `Ripup.total` does not count the rider's copper;
  `Slide` and `Terminals.straighten` not looked at; the 18-net subset alone is no measure (`RouteSome` with only
  wide-class nets: the map is built for 0.16, the view takes 0.21).
  *Next stage would need:* both traces slanted and the shorter lengthened (skew), via pairs, the neck gap inside rule
  areas, a mainboard run and a perturbed judgement.
- **T8. Differential pairs routed as pairs (asked 2026-11-21).** Today the two nets of a pair are two unrelated signals: each
  finds its own way (other routes, layers, lengths), the pair gap is not read, and skew is left to KiCad (the 9
  `skew_out_of_range` of every mainboard check).
  *What the input gives:* the DSN only a class (`DiffPair-100`: 18 nets, width 0.205, clearance 0.2); the pairs are found by
  name, as KiCad finds them: two nets that differ only in a trailing `_P`/`_N` (or `+`/`-`): 9 pairs on the mainboard (four
  /mpu/ETH_TRDn, /mpu/MPU_PCIE_CLK, /mpu/MPU_PCIE_RX, PCIE_FPGA_TX, PCIE_MPU_TX, PCIE_REFCLK); a net with no partner is no
  pair (PCIE_PERST_N, three /level/*_N). The gap is in the `.kicad_pro` per class (`diff_pair_gap` 0.203, `diff_pair_width`
  0.205); the `.kicad_dru` has the neck-down at the pins (0.1 wide, gap 0.1, clearance 0.1 inside NECK_M1_ETH,
  NECK_M1_PCIE, NECK_U1, NECK_JACK: `diff_pair_gap` is not read by `io.Kicad` today) and the skew limits
  (`skew` with `within_diff_pairs`: 0.13 mm PCIe, 0.15 mm Ethernet).
  *What it takes:* the two nets planned as one route of double width with the gap inside it (one wire in the map that
  weighs what both take, drawn as two), split only at the pins; both through the same gaps and, where a layer is changed,
  through a pair of vias side by side; then the shorter one lengthened to the skew limit. The AC capacitors split two PCIe
  links into two pairs each. On 9dd2507 one pair net is open (/mpu/MPU_PCIE_CLK_N at J1604, taken off for a rule).
  Best time: after the drawing keeps neighbours off a trace's real shape and width can change along a trace (the neck at
  the pins is the same mechanism); it is a feature of its own, to be judged on the mainboard.

Later:
- **T12. A trace takes the long way round a pad beside its straight line** (found 2026-11-19, `step5/src/.../Detour.java`):
  two pads at (6.2, 2) and (6.2, 18) on an empty 30 x 20 board and a third pad 1.0 x 1.4 at (5, 10): the trace passes the third pad
  on its far side (16.6 mm, not 16.0), with or without smoothing, plane or no plane.
  **Cause:** the search measures a route from the middle of one gate to the middle of the next (`PlanarMap.edgeMid`, `Kernel.astar`).
  The gates on the pad's near side run from its corners to the far board edge, 24 mm long, so their middles are 12 mm off the trace's line
  and that side is costed at about 26 mm against 18 mm for the far side. The design names it (risks, item 3: "Length estimate in search
  is crude (midpoint to midpoint) ... consider a funnel-based correction if the gap is large"; also its line 935 on vias in large triangles).
  It pulls traces out of open space towards short gates, that is towards parts. A candidate for later: cross each gate at the point
  nearest the line from the last crossing to the goal. It changes every board's routing, so it needs a full Perturb comparison.
  May be part of the mainboard's length ratio of 1.25.
- **The 14 plane pads with no place on the empty mainboard** (`step5/src/.../Left5.java`):
  no plane of their net within 2 mm (7: F1-1 at 78 mm, R29-1 and C55-1 at 9 mm, R24-1, R41-1, R43-1, R1401-2 at 3 to 5.5 mm);
  plane beneath or within 2 mm but no legal via (5: U1304-8, J1603-77, J1603-87, C1510-1, R46-1);
  plane on the pad's own layer 0.4 mm away and the stub into it refused (C52-1); U10-5 touches its pour and KiCad counts it joined.
  These need routing, not a via beside the pad: a connection from the pad to a via in its plane, or to a pad of its net that is joined.
  That puts plane nets among the routed ones (`Board.nets()` leaves them out; `Rules.view`, `Context.decompose` and
  `Router.unreachable` go by it), with their class widths (2.0 mm for +5V, BUS_5V, EXT_IN), which is plan step 6's ground.
- **Negotiation:** the 27-net case is the quick test for any change, including the reservation of plan item 2.6.
- **T13. A real second BGA board:** export ulx3s again, or use synthetic arrays in tests.
- **T14. Net-subset runs and the KiCad count as bench tools** (`RouteSome` is a scratch tool now).
- **T15. From the improvement plan:** 2.4, junction replan. It tidies vias and touches none of the above.
