# The plans of 2026-11-18 and 2026-11-20 and what was measured for them

Moved word for word from `CLAUDE.md` on 2026-11-22 (the whole file as it was is commit baa0a7c).
Where the text says "above", "below", "under State" or "under Next", it may mean another file of `notes/` (see `notes/README.md`).

## Next

The goal is a router that can route boards like the mainboard, not the mainboard itself.
A mainboard problem gets a general fix derived from geometry or capacity, never a default tuned to one board.

**Plan of 2026-11-20 (agreed with the user): the router itself recognises what is open and acts on it.**
The user's words: "doing something to the router itself that would recognize issues, and that would help solving them."
I had proposed one patch per mainboard symptom (a charge on plane-via places, routing the plane pads left, an exchange step for ring 2),
each diagnosed by me with scratch tools. What the three share: something the router put down earlier stands in the way of something
later, and the router neither knows it nor can undo it. Today only wires give way, and only to a connection that would cross them.
Three parts, built in this order:

1. **Diagnosis and report, no change to the routing. Done (2026-11-20, dabda63).**
   `plan.Diagnosis`: for every open connection and every plane pad left, a cause, the tight places and what is in the way
   (`Blocker`), each known as the router's own (wire, via, plane via, dog-bone: could give way) or the board's (pad, copper, edge).
   - **Causes of a connection** (`Diagnosis.connections`, at the end of `Router.routeBoard`):
     `RULE` taken off because its trace broke a rule no repair mended (`Context.broke`, filled in `routeOnce` where violators are
     dropped and where the settle after the repair is rolled back; carried in `Kept`);
     `FITS` a way with room exists and it goes in now (it is put in as `Ripup.fill` would and taken out again, `Context.record`/`undo`);
     `VIA` a way with room exists but `Context.commit` refuses its via (`Context.Refusal`: why, where, beside what);
     `CHANNEL` a way only through gates with no room (`Tight`: taken, too narrow by itself, or narrowed by `Router.penalise`);
     `CROSSING` a way only across wires; `WALLED` none.
   - **Causes of a plane pad** (in `Fanout.fanout`, through `Room.refusers`): `NO_PLANE` with the distance to its plane's copper,
     `NO_PLACE` with what refuses each place and `Open.free`, the places only the router's own refuse.
     For a pad with no place on the empty board, what refused it there stands (`Fanout.before(board, why)`).
   - **Report:** `RoutingResult.why`; the command line appends the cause to each `unrouted:` line, prints a `no plane:` line per pad
     and a summary by the part in the way (`Cli.whyNote`, `Cli.whyNotes`, `Diagnosis.issues`); `DumpRoute` writes `why` to the JSON;
     the application's log shows the summary.
   - **Checked:** 216 tests (new: `FanoutTest.aPadThatIsLeftSaysWhy`, `RouterTest.anOpenConnectionSaysWhatIsInItsWay`,
     `ContextTest.aConnectionTakenOffForARuleSaysWhichRule`, and assertions in two older ones); the nine bench boards byte-identical (`diag/benchF`); the subsets' SES identical with and without it.
   - **It finds what I found by hand, and more** (`build/eval-2026-11-17/diag/`, one variant each, `--portfolio 1`):
     - *Empty mainboard* (`Why5`): the 20 plane pads: 13 with no copper of their plane within reach (2.8 to 78 mm),
       7 with no place; none of the 7 would have a place if the router's own vias gave way (`free` 0 everywhere).
     - *Level-shifter cells* (`level.nets`: the 258 nets on the 36 parts, 11 minutes): 521 of 531, the 10 open all `/level/Q-*`
       (resistor network to TSSOP). 9 are `VIA`: the way has room, the via does not fit; beside it stand the plane vias of the
       decoupling capacitors (C202-1, C103-1) **and the vias of the neighbouring Q nets**. 1 is `FITS`.
       So the contest for via sites is between the signals too, not only with the plane vias.
     - *Rings 1 and 2* (`ring12-plus2.nets`, 8 minutes): 226 of 232. Of the 6 open: 3 `CHANNEL` through a gap **narrowed by
       `penalise` after a rule was broken there** (DBG14 between two U1 balls; two beside a plane via), 1 `CHANNEL` through 3 gaps
       too narrow for its trace when empty (MPU_UART_RXD between U1-G2 and U1-F2: width, plan step 6), 1 `RULE` (SB6: spacing 0.315
       where 0.36 is asked, when placed again after the repair), 1 `FITS` (LED7 goes in now).
       On the full board I had judged the gates closed by `penalise` too few to matter; in this case they are half of what is open.
   - **What the findings say for the repair:** a last fill is missing after the rolled-back settle (`FITS`: the settle after the
     repair is all or nothing, so one trace that breaks a rule takes the innocent ones placed with it back out);
     a penalty on a gate is for good and should be given back when what broke the rule there has gone;
     vias of neighbours and plane vias must be able to move for a via that has no place.
2. **One ledger of everything to be joined:** plane pads are connections too (2358 on the mainboard, not 1231), made by a via
   beside the pad, a stub to a via of the net, or a trace to joined copper. The fanout before routing is the first attempt at these.
   This is the honest count of the plan of 2026-11-18 (its step 2) and the second part of its step 5.
3. **Repair with wires giving way:** one loop over the open things by their diagnosis: the blockers give way, the open thing goes
   in, the blockers go back; kept if fewer are open, else restored. Fixed order, bounded sweeps. Test: the ring cases.
   **Done (2026-11-20, 08df8b8; judged over perturbed runs below; mainboard run in `mainboard-rescue`):**
   - **`Ripup.rescue`** (`Options.rescue`, on), the last step of `Ripup.settle`: for each open connection, shortest first, its
     cheapest way through full gates (else across wires) names the wires in the way; they are lifted, it goes in under the hard cap,
     they go back where they fit; kept if it is in, nothing new is open and no gate is newly over-full, else undone exactly
     (`untangle`'s pattern). If it has room and `commit` refuses its via, a second try also lifts the wires beside the via and the
     owners of the vias at the corners of the place (`Context.Refusal`). A connection in `Context.broke` is left alone.
     Test: `ContextTest.aWireInTheOnlyWayOfAnOpenConnectionGivesWay`.
     It must be **last** in the settle: placed after the first fill it took room from `untangle`, `unvia` and `replan`, which by
     themselves bring km11g-big's variant 2 from 26 open to 1 (with the rescue before them: 7).
   - **The end of a pass** (`Router.routeOnce`, the settle after the rule repair): it was all or nothing, three tries, each rolled
     back whole if the check objected (km11g-big, one variant: 2 open with 1 violation, rolled back to 16 open).
     Now each try that the check objects to has what breaks a rule taken out (`Router.drop`, the old drop loop as a method) and is a
     candidate; the one with fewest open is kept if it has fewer than where the routing stood. The best try is run again at the
     end (a snapshot cannot be restored forward: the maps only rewind; that crashed with "no pad").
   - **Single runs so far** (`build/eval-2026-11-17/rep/`, one variant for the subsets; baseline is HEAD dabda63):
     rings 1 and 2: 226 -> 228 of 232; level-shifter cells: 521 -> 526 of 531; the 27 nets: 73 -> 75 of 85; all with a clean check.
     **km11g-big: 399 -> 396 of 399**: the baseline is complete through one of its four variants (0 open; the others 10, 3, 9);
     now the eight variants end at 8, 3, 4, 6, 3, 8, 8, 13 and both heats run (596 s, was 322 s). With the new end of pass and the
     rescue off it stays 399 (variants 8, 3, 0, 9). The other eight bench boards are byte-identical (`rep/bench4`).
     So the subsets gain and one complete board loses, each on one run: this needs the perturbed comparison before anything is kept.
   - **Perturbed comparison (2026-11-20, `rep/pA` HEAD dabda63, `rep/pB` the repair, 81 runs each, `rep/compare.txt`): a small gain, no harm.**
     km11g-big routed more in 6 of 9, the same in 2, fewer in 1 (the unperturbed case, 399 -> 396): median 395 -> 396, worst 391 -> 394,
     3555 -> 3564 connections over the nine; wall 674 -> 705 s. blinkSP1: more in 1 of 9 (57 -> 58), the rest the same.
     The other seven boards route as many in every run; no violation in any of the 162 runs.
     So the single run's loss on km11g-big was the unperturbed case's luck, not the repair's effect.
   - **What the traces show** (`we.trace.pass`): after the first settle a variant has few open (km11g-big 1 to 13) but 20 to 57
     violations; the rule repair brings the violations to 0 and the open up (2 -> 10, 7 -> 17); the settle after it places nearly
     all again and the violations come back. Most of what is open at the end "has room": its trace breaks a rule where the gate
     count says it fits. **The mismatch between the gate capacities and what the geometry can draw is the root under all of this.**
   - **Most rule violations are faults of the drawing, not of the gate count (found 2026-11-20, `rep/broke/`).**
     Traced with `-Dwe.trace.pass=true` (temporary `Diagnosis.traceBroken`): for every violation of the first drawing, the gate
     nearest to it with its room and load, the copper it is against, the discs of the wire (`Relax.sleeve`) and its line before and
     after the realizer's own repair. km11g-big's plain variant has 27 and the rings 1 and 2 subset 11; none is at an over-full gate,
     most are in gaps with room to spare (two traces 0.22 mm apart where 0.36 is asked, in a 10 mm gap with three wires; a trace
     through a via in a 9 mm gap with one). `Router.penalise` then lowers that gap's capacity to its load less one **for good**
     (a gap of capacity 35 goes to 2.76), which is the "narrowed after a rule was broken" of the diagnosis: the wrong tool there.
     Four faults of the pull kernel (`realize.RelaxKernel`, a port of the Python's, which has them too) found and mended
     (committed after 08df8b8; judged over perturbed runs below):
     1. *A disc behind the one the string is on took its place* (`RelaxKernel.behind`): a via beside its own pad; a foreign wire
        passing gets a guard disc for the point where the via's trace leaves the pad (`Relax.guarded`), which lies in the via's
        disc but for a sliver on the pad's side. To go on to it the string would turn round the via's disc further than `most`
        allows, `lifts` took that for "not touched" and dropped the via's disc: the trace ran through the via.
     2. *A disc was dropped though the string then runs through it* (`RelaxKernel.held`, `drops`, `cuts`): `most` (how far the
        route goes round the vertex, plus a quarter turn) falls short where the discs before and after stand close to a disc
        (the string turns up to a quarter turn more at each end than the centres do): 131 degrees needed, 129 allowed, the via's
        disc dropped. Now a disc is kept when the turn is over `most` and the string from the one before to the one after would
        run through it. (`cuts` says no where those two reach into each other: there is no string then. Without that a small disc
        before a via hid the via, my own first version's fault.)
     3. *A string that winds round a via was taken to be blocked by a far-off disc of the other string* (`reach`, `own`): while the
        right string winds round a plane via's 16-sided keep-off its last run points back, an old disc of the left string lies on
        its wrong side, `blocked` said so, the right string was given up for the left one and all the via's discs went:
        the trace ran from its start straight through two plane vias (DRV_EN_S3). Now a string that still has discs of its own is
        blocked only by a disc it runs through; one that has come back to the common start as before.
     4. *A string went back along a side* (`reach`, where the other string is hung from the new disc): a bundle round a corner
        through a gate that is exactly full; a big disc on the right takes the place of the one before it, stands in the way of
        the left string, and that string was hung from it with the earlier right disc still after it: the trace ran on, back and
        on again, across its neighbours (km11g-big, /I25_1: two crossings). Now the discs of the new disc's own side are left
        out of what hangs from it.
     Three more, in `realize.Relax`, met at the edge of U1's courtyard (a via of RAILS_GOOD and BUS_5V_PRESENT beside ball L22):
     5. *The rules at the vertex were taken for a wire that runs up to its disc's radius away* (`Relax.Run.keep`,
        `Locals.placeWithin`): the via stands inside the courtyard's rule area, the wires go round its far side outside it,
        0.30 apart where 0.33 is asked there. Now what the wires of a gate keep from a vertex is worked out at the place of
        everything within the furthest one's distance (the rules that surely hold there, and those that may).
        Nothing changes without local rules. The gate's capacity (`Locals.View.gate`: its ends and its middle) does not know
        of this yet.
     6. *The realizer's repair put a disc on the wrong side of a vertex the wire passes* (`Relax.Run.relax`, the cuts): the
        side of a cut goes by where the trace ran; for a vertex of the wire's own route that could be the other side than the
        route's, and the string went wild (into the vertex and back: the crossings). Now such a cut only widens the wire's own
        disc there.
     7. *The arc of a string held on a disc beyond `most` was drawn as a chord* (`Relax.arc`, `HELD_MOST`): `arc` took every
        turn over `most` for "a hair's turn the other way", which was all it could be before fix 2; a held turn of 138 degrees
        (limit 111) became a straight line through the via. Now turns up to three quarters are drawn as they are.
     8. *A straightened end ran past the pad beside its own* (`Relax.mergePressedEnds`, `besides`): an end pressed against a
        corner of its pad's edge is drawn straight from the pad's centre; that was held to the free space, which is cut out
        for the base trace, so a wider trace or one of a class with more clearance came 0.054 too near the next pad of a
        resistor network (km11g-big, GND: four of its violations). Now the new segment keeps the wire's own extra as well.
     9. *The realizer's repair moved one wire of a bundle a round* (`Relax.cutAll`): a wire given a disc to keep clear of is
        pushed towards its neighbour on the far side, which finds out in the next round, and so on through the bundle; after
        four rounds a near miss was left (0.44 where 0.46 is asked, in a 17 mm gap with ten wires). Now the wires on the far
        side, at the gate nearest the trouble, get the same disc at once, wider by what they keep from each other.
     Single runs after the first eight, plain variant: km11g-big's first drawing 27 -> 10 violations, the settle after the rule repair
     clean at once, 397 of 399 (was 391) in 185 s (was 315); the rings subset 11 -> 7 violations (before fix 8), 228 of 232.
     **Perturbed comparison of the nine drawing fixes (2026-11-20, `rep/pB` the repair only, `rep/pC` with the fixes,
     `rep/we-rep22.jar`, 81 runs each, `rep/compareBC.txt`): a small gain, no harm in what is routed.**
     km11g-big routed more in 5 of 9, the same in 3, fewer in 1: median 396 -> 397, worst 394 both, 3564 -> 3570 over the nine
     (HEAD: 3555); vias 329 -> 320, wall 705 -> 585 s; but in the three runs that route as many its copper is 1.2 to 6.8 % longer.
     km11g-small 238 in all nine (one run was 237), ulx3s one run more; the other six boards route as many in every run.
     No violation in any run. The bench boards have no local rules and few such places; the mainboard is where these fixes
     should tell (14 connections taken off for a rule in the run with the repair). **On the mainboard (one run): 12 instead of 14,
     four more routed; see under State. The rule cases left there are other faults.**
     With the ninth, single run: 9 violations, 396 of 399 (the two near misses gone, two new ones beside the via below).
     **Still seen, not mended:** *a via whose keep-off reaches over an edge of the map it is not an end of* (km11g-big, back
     layer, a +5V via 0.26 mm from the edge between two sleeping via sites; a wire that hugs those two sites crosses no gate
     of the via, has no disc for it and runs 0.09 from its copper; the realizer's cut for it then draws badly as well).
     That is the limit of going by the edges of the triangulation alone: either the edge is flipped so that the via is an
     end of a gate the wire crosses, or a vertex takes over what a via near it keeps (its keep-off less the distance).
     Also: a trace on its way out of its own pad 0.30 from a foreign via where 0.41 is asked (the via
     stands just outside the pad's keep-off; nothing holds the part of a trace inside its own pad's ring to a via, km11g-big U3-8);
     near misses between two traces in wide gaps (0.44 where 0.46, 0.52 where 0.535); 0.21 where 0.23 between outer balls of U1.
     Tests: `RelaxKernelTest` (four cases, two from captured rows: `src/test/resources/realize/winding.json`, `back.json`);
     `RelaxKernelParityTest` keeps a copy of the Python's `reach` and holds the Java to the Python where neither rule applies
     (under a quarter of the 2000 generated cases depart; **on the discs of the routed boards, `pullOnRealDiscs`, none does**). 221 tests pass.
     Scratch: a traced copy of the kernel in Python, `rep/broke/kern.py` (the Python's rules) and `kern2.py LOG LINE [lo hi] [old]`
     (the new rules), replays a row dumped by the trace (`ALLDISCS`, or `PULLROW` with `-Dwe.trace.wire=N`).
     The trace code (`Router.trace`, `Diagnosis.traceBroken`, `Relax.discsOf`, `Relax.TRACE_WIRE`) is out of the tree: `rep/broke/trace.patch`.
   - **The reaction to a rule violation (2026-11-20, in the working tree, not committed; JUDGED OVER PERTURBED RUNS: IT LOSES, see the end of this item; the change is also kept as `rep/shut/shut.patch`):**
     `Router.penalise` lowered the capacity of the gate nearest a violation to its load less one, for good and for every net,
     also in a gap with room to spare. On the mainboard run with the repair, 11 of the 18 connections open for want of room
     pass such a gap. Now a violation is held against the connection whose trace broke the rule, at that gate:
     `Context.shut` (`Shut`: layer, gate, the gate's ends as they were, the other connection of the violation) keeps it out of
     the gate from then on, of two traces that came too near each other each only while the other lies there; it is taken out
     and routed again another way. `Context.closed(conn, layer, with)` gives a search those gates as costs without end
     (`Paths.find`, `Candidates.layerRoutes`: every search of a connection). The capacity is lowered only where the gate has no
     room for another trace by its count **and** a different connection has been kept out of it before
     (`Context.shutToOthers`): one trace failing says something of that trace there, two say something of the gap.
     The gates are carried in `Router.Kept` and `Context.copy`, not in the snapshots (what was learnt stays learnt).
     The diagnosis adds "kept out of N gaps where its trace broke a rule" to a connection open for want of a way.
     Test: `ContextTest.aConnectionKeptOutOfAGateGoesAnotherWay`; 222 tests.
     Single runs (`rep/shut/`, against `rep/we-clean.jar` = the commit before): rings 1 and 2 with the whole portfolio
     230 -> 231 of 232; km11g-big 398 of 399 both.
     **Perturbed comparison (2026-11-21, `rep/pC` the commit before, `rep/pD` with it, `rep/we-shut2.jar`, 81 runs each,
     `rep/compareCD.txt`): fewer routed in 9 runs, more in none; no violation in any run.**
     km11g-big fewer in 5 of 9, the same in 4 (median 397 -> 395, 3570 -> 3562 over the nine; one run 399 -> 395);
     ulx3s fewer in 3 (1906 -> 1903); blinkSP1 fewer in 1; the other six boards the same in every run.
     Per variant of the portfolio (all that both sets ran): km11g-big's open 7.40 -> 8.01 on average (fewer open in 24, more in 33
     of 68), ulx3s 2.40 -> 2.51, RAM Selector Tree 0.56 -> 0.75, km11g-small 0.36 -> 0.28. Wall time 5 to 20 % shorter.
     What is open on km11g-big and blinkSP1 over the nine runs, by cause: 21 -> 30; no room or traces across 15 -> 9 (what it
     was meant to mend), but via does not fit 4 -> 11, taken off for a rule 2 -> 5, "has room now" 0 -> 5.
     So the gaps stay open as intended, and the rule repair converges worse: lowering a capacity can only go one way and ends,
     taking a connection out and routing it elsewhere moves the violation (the drawing's faults are everywhere), more are
     dropped at the end of the pass, and what waited on them is not tried again (the five with room: a last fill after
     the last drop is missing, whatever the reaction). Not to be committed as it is.
     **Taken out of the working tree (2026-11-21, agreed); `rep/shut/shut.patch` holds it.**
   - **The mainboard's rule cases, traced (2026-11-21, `rep/rule.nets`: the 119 nets on the parts round the 12 cases, plain
     variant, 5 minutes; `rep/rule1.log` is the unchanged code): 34 violations in the first drawing, of six kinds.**
     A. *A trace wider than the via it ends on* (5 of the mainboard's 12 final rule cases: BUS_5V_F, BUS_5V_PRESENT, two of
        EXT_PRESENT, and those beside them). /power/BUS_5V_F is of class Power-5V: 2.0 mm wide, and the class asks a via of
        0.8/0.4 (`use_via` in the DSN; Power asks 0.6/0.3). `io.Dsn` takes the first via of the structure (0.45/0.25) for every
        net, and the map keeps from a via what its own copper asks (`Sites.keepOff`): a 2 mm trace ending on it has copper 1.0
        from the via's centre, the map counts 0.54. The realizer's repair then gives the neighbours a disc of 1.31 there, which no
        longer fits their gate, and the string went through the pad on the other side (0 mm). Two things to do, both general:
        the via of a net's class (`use_via`, per net in `Rules`; 53 uses of the one size), and the copper at a via being the
        larger of the via and the trace that ends on it. Not started. Seven of the nine bench boards name one via for all classes,
        km11g-big and km11g-small two.
     B. *A via beyond a side of a triangle the wire runs along* (the fault already seen on km11g-big): SB3 0.01 mm from the copper
        of a via of SB6, in a gate 37 mm long. The via stands 0.15 mm beyond the side from a plane via's corner to a pad's
        corner, in a triangle two away, so it is an end of no gate the wire crosses. **Mended in the working tree**
        (`Relax.Run.beyond`, from `sleeve`): where a side changes from corner a to corner c, what lies beyond the side a c
        (looked for through up to 24 triangles, not across the wire's own gates) and reaches over it gets a disc on that side,
        between a's and c's: vias of other nets, and pad corners for a wire with extra width or clearance.
        The wires further out are not told (a version that added their spacings made things worse: 60 violations).
        The gate capacities do not know of it.
     C. *A route that winds round its own end via* (SB3 and SB4 on the back, two violations): 330 degrees round the via to come
        in by the hole's edge on the far side, passing the neighbouring via twice. Pulled taut it runs into that via. A fault
        of the planning, not looked into.
     D. *The guard for a point where another wire leaves its pad was put at the wrong corner* (`Relax.Run.guarded`; about 7 of the
        near misses at fine-pitch pads, 0.29 to 0.33 where 0.36 is asked). It was put at the first corner of that pad the wire
        came to; for a point at the pad's far end it then stood before corners that lie inside it, and the pull dropped it.
        **Mended in the working tree:** at the corner nearest to the point (and a disc that is no corner of the map no
        longer ends the run of a pad's corners). That showed a fault of the kernel's rule for a held disc
        (`RelaxKernel.held`): it asks whether the string from the disc before runs through the disc; where that one is
        lifted off as well its place on it is no place the string will be, and a guard that reaches over it held a string
        that passes far off (a full turn round the guard, through the pad). **Mended:** `RelaxKernel.cutsFrom` asks it of the
        last disc before that the string is not lifted off. Test: `RelaxKernelTest.aDiscThatReachesOverOneTheStringLeavesDoesNotHoldIt`
        (`realize/guard.json`, a captured row; fails without the rule).
        What is left of these is 0.347 where 0.36 is asked: the guard holds the wire off the point, not off the trace that
        goes on from it.
     E. *A wire that goes round a via keeps nothing from the trace of a wire that ends on that via* (0.14 where 0.36, twice):
        the two share no gate, and the guard for a via's end lies at the hole, inside the via's own disc. **Tried, not mended:**
        a guard where the trace comes out of the circle the wire keeps from the via (wide enough to close the gap, put after
        everything the wire passes while it goes round the via) took the first drawing from 34 violations to 119 (60 with
        `cutsFrom`): the guard overlaps the via's disc, and the kernel's rule for a disc behind the one the string is on
        (`behind`) then skips the via. It needs a kernel that takes overlapping discs of one side as one shape.
     F. Near misses between two traces in wide gaps, not looked into (0.31 where 0.33 and 0.36, 0.19 where 0.36 at MD5-L/MD6-L).
     **On the subset** (first drawing, one variant; `rep/r10.log`, `rep/we-g10.jar`): 34 -> 33 violations, of them through copper
     or crossing 5 -> 3 (B and D mend 14, 13 new ones appear, most of them near misses at 0.347 and the neighbours of the wire B moved).
     A small step; the count stays because A, C and E stand.
     **Bench boards, one run each** (`rep/bench-g10`, against `rep/pC`'s unperturbed runs): all nine pass the check;
     km11g-big 398 -> 397 of 399, the other eight route as many (ALU and blinkSP1 byte-identical, km11g-small, ulx3s and
     RAM Selector Tree drawn differently). **Not judged over perturbed runs yet; not committed.** The jar without the trace
     code is `rep/we-draw2.jar` (222 tests pass); the trace code is out of the tree again.
     The two fixes alone are `rep/draw2.patch` (with `rep/guard.json`).
     **Perturbed comparison of B and D (2026-11-21, `rep/pC` the commit, `rep/pE` with them, `rep/we-draw2.jar`, 81 runs each,
     `rep/compareCE.txt`, 32 minutes with 48 GB free): no gain in what is routed, a slight loss; no violation in any run.**
     km11g-big routed more in 2 of 9, the same in 2, fewer in 5: median 397 -> 396, range 394..399 -> 395..397,
     3570 -> 3566 over the nine; vias 320 -> 311, copper 1.7 % shorter where as many are routed. blinkSP1 fewer in 1 (58 -> 57).
     The other seven boards route as many in every run. Per variant of the portfolio km11g-big's open go 7.40 -> 7.04 on
     average (fewer in 28, more in 32 of 68), km11g-small 0.36 -> 0.47, ulx3s and blinkSP1 the same.
     What is open on km11g-big over the nine runs, by cause: 21 -> 25: traces across 10 -> 8, no room 5 -> 5, via 4 -> 3,
     rule 2 -> 4, **"has room now" 0 -> 5**. So all of the loss, and one more, is connections that fit at the end and were
     not tried again: the last fill that is missing after the last drop (the same as in the reaction's comparison above,
     and 4 on the mainboard). Not committed; to be judged again together with a last fill.
   - **The last fill (2026-11-21, committed as a5a672e after the perturbed sets below; B and D are out of the tree again,
     `rep/draw2.patch` with `rep/guard.json`, held back until a mainboard run can judge them; 222 tests):**
     `Router.fillLast`, at the end of `routeOnce` before the vias are slid: from a clean drawing, every open connection that
     fits with no gate over capacity is placed (`Ripup.fill`; those in `Context.broke` are left alone), the board is drawn, and
     a placed one whose trace the check names is taken out again until the check has nothing left; kept if fewer are open.
     If the check names traces that were there before, all of it is undone and they go in one at a time, each kept only if
     the drawing with it is clean. Test: `ContextTest.whatIsOpenAtTheEndAndFitsGoesIn`; 223 tests.
     Bench boards, one run each, with B and D (`rep/bench-fill1`, `rep/we-fill1.jar`, against `rep/pE`'s unperturbed runs):
     km11g-big 397 -> 398 of 399 (the one with room went in), the other eight byte-identical, all pass the check.
     **Perturbed sets (2026-11-21, 81 runs each): `rep/pG` the fill alone (`rep/we-fillonly.jar`), `rep/pF` B, D and the
     fill (`rep/we-fill1.jar`); `compareCG.txt`, `compareEF.txt`, `compareCF.txt`. No violation in any run.**
     *The fill alone against the commit (pC -> pG):* 80 of the 81 results byte-identical; the one that differs (blinkSP1 g1.425) routes as many with 36 vias instead of 38 and 3.4 % less copper: one more variant of its portfolio ended complete through the fill, and it is the better one. The commit's code leaves
     nothing open that fits (no "has room now" among km11g-big's 21 open), so there is nothing for it to do on the bench.
     *The fill on top of B and D (pE -> pF):* km11g-big routed more in 2 of 9, the same in 7, fewer in none
     (3566 -> 3568); of the five "has room now" two went in, two are left, one became another cause. Everything else the same.
     *B, D and the fill against the commit (pC -> pF):* km11g-big more in 2, the same in 4, fewer in 3 (3570 -> 3568,
     median 397 -> 396); blinkSP1 fewer in 1; the other seven the same. **So the fill never loses and gains where there is
     something to fill; B and D with it show no gain on the bench boards.** Their case rests on the mainboard (traces through
     copper in the first drawing 5 -> 3 on the subset), which is not run.
   - **A, first trial (2026-11-21, `rep/a1.patch`, not in the tree): a via keeps off as far as the trace that ends on it needs.**
     `Sites.keepOff`: the larger of the via's copper with its clearance and half the net's width with its class's clearance
     (the trace ends in a round cap about the via's centre). 222 tests pass. The subset, one run (`rep/a1.log`, `we-a1t.jar`):
     first drawing 33 -> 22 violations, 268 of 275 routed (was 269), so no clear gain. What it showed:
     **the fault is not the via but the wide trace's end, and it is the same at a pad.** BUS_5V_F (2.0 mm) ends on R26-1, a pad
     0.6 mm across; its cap stands 0.7 mm out of the pad, the gaps beside the pad are counted as if the pad were all the copper,
     /power/G_EXT_DRV is routed through one (0.64 mm wide), the realizer's repair gives it a disc of 1.1 mm round the pad's corner
     and that pushes it through the plane via on the other side (0 mm). With the larger keep-off BUS_5V_F itself ends as
     "11 gaps too narrow for its trace with nothing in it", which is the honest cause. So A is step 5 below (width gives way):
     a trace no wider than what it ends on, at its ends, as the plane stubs are (`Rules.cappedIn`); a trace's width already
     changes along its way where a local rule area begins (`Locals.split`). The class's own via (`use_via`) does not mend it:
     a 2.0 mm trace stands out of a 0.8 mm via as well, and KiCad holds a via to the board's minimum, not to its class's size.
   - **What the realizer's own repair does (measured 2026-11-21, `rep/rounds.log`, `rep/we-rounds.jar`: a temporary print in
     `Relax.realize` of the violations per round, `-Dwe.trace.rounds=true`; the subset, one variant): next to nothing, and harm.**
     The first drawing: back layer 9 violations before the repair, then 35, 64, 96, 109 after rounds 1 to 4 (61 of the 109
     crossings); front 24, then 65, 76, 65, 59. The best round is kept, so round 0 stands (the 33). Over the run's 68 drawings
     of a layer: 43 clean at once, 10 made clean by the repair, 7 where every round was worse than none; 109 violations
     before the repair in all, 96 in the rounds kept. Of the first drawing's 33: 26 trace against trace, 4 against a via,
     3 against a pad or other fixed copper (for which `realize` has no repair at all: only spacing, and clearance to vias).
     Why: a cut disc is no corner of the map, so there is no row of the wires that pass it; a wire pushed by one crosses its
     neighbour (`cutAll` tells the far side at one gate only). The same holds for the guards. Everything that draws well
     does so because at a corner of the map the order of the wires is known and their circles are concentric.
     **Conclusion: the repair is no foundation. A trace should be pulled against its inner neighbour's actual line where that
     neighbour does not lie against the corner (ends on a pad or via nearby, runs straight past), in the order the rows give;
     the corner's circle with the summed radius stays where the neighbour does lie against it (and where two wires are each
     inside the other at different corners). Before building: classify the 26 trace-to-trace cases (`rep/r10.log`) by whether
     the inner neighbour lies against the corner the disc stands on.**
   - **The trace-against-trace cases classified (2026-11-21, from `rep/r10.log`: the 26 records are 18 distinct violations).**
     *The other trace ends near by and does not lie against the corner the disc stands on: 10.* On a pad of a fine-pitch
     part: 6 (Q-S3-3/4 and Q-S3-7/6 at U702, 0.348; SB1/SB0, SB6/SB3, SB0/SB1 at U502 and RN501, 0.28 to 0.35; two traces
     of U402's neighbouring pads, 0.345). The 2.0 mm trace of BUS_5V_F at R26-1: 2. On a via the other goes round (kind E):
     2 (MD5-L/MD6-L 0.19, FPGA-BUS-STROBE/FPGA-LINK-LOAD-L 0.14).
     *A disc that is no corner of the map, given to two wires with the same radius: 1 sure, 2 likely.* SB1/SB3 0.108: both
     have the disc `beyond` makes for a via, 0.491 each (its "the wires further out are not told"). FPGA-BRK-IN-PROG-L /
     FPGA-MA-MS-LOAD-CONT-L 0.147 twice: one goes round the via as a corner, the other has the `beyond` disc for it.
     *The rule changes along a straight stretch: 2.* SB7/FPGA-CPMA-DISABLE-L leave the corner of U1-AB19's plane via 0.30
     apart, as U1's area asks, and run on parallel for 12 mm outside it where 0.33 and 0.36 are asked.
     *Two long stretches with no disc near, in a gate 17 mm long with 8 wires: 2* (0.32; kind F, cause not found).
     *A route winding round its own end via (kind C): 1.*
     **Corrected after one of the fine-pitch cases was read in full (Q-S3-3 / Q-S3-4 at U702-17, 0.3483): those six are
     not the drawing's fault.** The guard stands where the neighbour's trace really is: Q-S3-3 leaves its pad through the
     chamfer of its ring beside the next pad (window 250.715 to 250.736, the keep-offs of the pads 0.65 mm apart run into
     each other, so there is no other way out), and Q-S3-4 has to pass between that point and the corner of RN702-13's
     plane via, 0.349 mm away where 0.36 is needed. There is no room, by 0.011 mm. The count says there is: the gate
     from the ring's corner to the plane via (0.324 long, capacity 1.66) holds Q-S3-4 alone; the pad's own trace, which
     leaves at that corner, crosses no gate there and is not counted. Only the drawing knows where a trace leaves its pad
     to the hundredth, so here `penalise` (the gate narrowed after the rule is broken) is the right reaction.
     All six are 0.345 to 0.348 where 0.36 is asked, 0.002 to 0.005 under the board's own rule without the margin.
     So: **6 a lack of room the count cannot see (near misses of 0.012); 7 to 9 the drawing's (the wide end 2, kind E 2,
     the free discs 1 to 3, the rule along a stretch 2: these are the gross ones, 0.11 to 0.25 short); 2 unknown; 1 planning.**
     What the first group and kinds A and E share: the stretch of a trace from its pad's or via's centre out through its
     ring is copper that no gate counts.
   - **A separate reviewer's reading of the same log (2026-11-21; a sub-agent given the log and the code, asked to attack
     the classification above; its scratch scripts `c1.py` to `c3.py` are in the session's scratchpad). NOT YET VERIFIED BY ME
     except where said; it contradicts the correction above and is to be checked before anything is built on either.**
     - *The fine-pitch cases do not lack room.* Q-S3-3/4: the copper gap between RN702-13's plane via and pad U702-18 is
       0.950 mm and two traces need 0.85 (0.88 with the margins). The pinch exists because the end of a trace is a straight
       stub from the pad's centre through a window of its ring (`Exits.exitWindows`, sampled in sixteenths): 0.3484 at the
       sample the log has, 0.353 at the exact tangent, 0.422 if the stub may bend round the next pad's keep-off inside its
       own ring. (That the stub is straight from the centre and held to a window I had seen; that it could bend I had not
       considered. Plausible: inside its own pad a trace is on its own copper.) `penalise` then closes gate 10135
       (capacity 2.11 to 1), a real channel of the level-shifter cells.
     - *SB6/SB3 0.3475 is kind B for a bend:* SB3's chord clears SB6's leaving point by 0.3601 but passes 0.3476 from the
       ring corner of pad 9 where SB6 bends, which lies 0.030 beyond the triangle side SB3 runs along; SB3 has no disc for it.
     - "All six are 0.345 to 0.348" is wrong: two are 0.3159 and 0.2790. SB1/SB0: SB0 is pinned at the end of its window;
       0.29 mm further along the window it has 0.735 where 0.72 is needed. 0.2790 and the U402 pair: the passer is in an open
       gate (capacity 20.7, load 4) and is not told of the guard disc its neighbour bends round.
     - 0.1080 agreed (the same `beyond` disc for two wires; made by the held-back patch: `rule1.log` has 0.0104 against the
       via there). 0.1922: the drawing's, but the wire to move is MD5-L, the one that ends on the via: MD6-L has no slack
       (via to MD5-L's line 1.404, MD6-L's disc 1.211, leaves 0.193), MD5-L would have to come in 10 degrees further round.
     - The "unknown" pair 0.3231/0.3203 is the tail of the 0.147 incident (two straight lines converging from 0.359 to
       0.146 over 30 mm); `rule1.log` has it too, so `beyond` neither made nor mended it. The 18 are 14 incidents.
     - *Its grouping:* (1) a wire is not told what its row neighbour bends round when that is no end of its own gates
       (SB6/SB3, 0.2790, U402, the BRK pair, 0.1080); (2) a trace that leaves or ends never gives way to one that passes
       (Q-S3, SB1/SB0, MD5/MD6). The count is wrong in none of the trace-against-trace cases it checked.
     - *On the repair:* `rounds.log` does not tell "no row" from "the kernel drops a free disc that another overlaps".
       *Cheapest experiment:* after `pull`, count the own discs each drawn line runs through, for the repair's rounds and
       for `beyond` with summed radii: if lines run through their own discs the kernel blocks every remedy that adds a
       disc; if not, the rows (radii) are wrong.
     - *What it would do next:* leave the count alone; give `beyond` the row's summed radius and the bends of wires; let a
       leaving trace move in its window or bend its stub; do not `penalise` a gate with room to spare.
   - **The reviewer's experiment done (2026-11-21, `rep/through.patch`: a temporary count in `Relax.Run.pull`,
     `-Dwe.trace.through=true`; `rep/through.log`, tallied by `rep/through.py`; the 119-net subset, plain variant, HEAD's
     code): after every pull, each disc a wire was given whose circle its drawn line enters by more than 0.01 mm, by
     whether another disc of the wire overlaps it (of its own side, of the other side), leaving out discs an end of
     the wire lies in.**
     *Drawings without the repair (round 0; 154 000 corner discs, 14 700 guards):* corner discs run through 89
     (16 with nothing overlapping, 36 with a disc of their own side over them, 37 with one of the other side);
     **guards run through 138, every one of them with a disc of its own side over it, 132 of them dropped by the kernel.**
     *The repair's rounds (2787 cut discs):* cut discs run through 309 (11 %): **237 with a disc of the wire's other side
     over them** (no way between the two), 51 with one of their own side, 21 alone; and corner discs with a disc of the
     other side over them run through 704 times (37 without the repair). Violations summed over the drawings by round:
     119, 153, 233, 311, 376 (60, 24, 7, 6, 6 drawings reach that round).
     **The same with B and D applied (`rep/we-through2.jar` = `draw2.patch` and the trace; `rep/through2.log`): in the
     drawings without the repair the lines hardly run through their discs any more: 32 cases over 68 drawings (corner
     discs 17, guards 15, none with a disc of the other side over it), against 227. Yet those drawings still have 109
     violations (119 without B and D).** In the repair's rounds nothing changes (cut discs run through 250 of 2451,
     207 of them with a disc of the other side over them; violations by round 109, 182, 277, 333, 372).
     **What this settles:** (1) on HEAD the guards fail because the kernel drops them (the reviewer's reading), and D
     mends just that: no kernel work is needed for the guards as they are. (2) With B and D in, what is left of the
     violations is not the pull failing to honour a disc: the wire has no disc for what it comes too near
     (what its neighbour in the row bends round when that is no end of its own gates; a trace that leaves a pad or
     ends on a via; the rule changing along a stretch). That is the reviewer's first group and my "pulled against the
     inner neighbour's actual line". (3) A cut of the repair fails mostly because it asks for room that is not
     there: its disc reaches into what the wire passes on its other side, the wire is pushed alone and goes through
     one or the other. The repair stays no foundation. (The overlap test looks at all discs of a wire, not only
     those next to each other along it, so "other side" overstates somewhat.)
     **So the next piece of drawing work is the missing discs (a wire told of what its row neighbours go round), not
     the kernel; and B and D are worth their mainboard run.**
   - **Mechanisms the diagnosis names that are not acted on yet:** gaps "too narrow for its trace with nothing in it", among them
     the gap between a wide connection's own two pads (the 27 nets: 5 of 10 open; a trace needs no clearance from pads of its own
     net, and the gate between them is charged as if it did); a gap narrowed by `penalise` for good; a via with plane vias beside
     it (they cannot move yet); traces of wide classes that break the clearance where they fit (width as a preference).
4. **The router's own vias give way** (plane vias, dog-bones). They are pads in the triangulation today; routed vias are put in and
   taken out of the map (`topo.Sites`), so the router's own would have to be carried that way. Not checked for a via with a stub:
   prove this first.
5. **Width gives way** (step 6 of the plan of 2026-11-18).

Not known: why the negotiation stalls with 400 to 600 gates over-full; the repair works on what it leaves.

**Plan (2026-11-18).** Steps 1, 3, 4 and the first part of 5 are done; 2, the rest of 5, and 6 are taken up in the plan above.
It replaces the escape-capacity rule: the map already has that capacity, and the rule would only give the depth 3 that is there.

1. **Honour `(type power)` layers.** Vias pass through them and plane nets land on them, but no trace is routed there.
   `--route-power-layers` (`Options.planes` off) keeps the old behaviour.
   - **Done (b4ee89a):** `Board.powerLayers`, read in `io.Dsn`, asked in `Context`, `Context.decompose` and `Paths.find`.
   - **Checked:** tests pass; the nine bench boards (none declares a power layer) are byte-identical;
     the 27-net case with `--route-power-layers --dogbone-depth 2` is byte-identical to the result before the change.
   - **The 27-net case with the planes closed** (depth 3): 64 of 85 as before, no wire on GND or PWR, 172 s against 294 s.
   - **Mainboard baseline done** (table under State): 1133 of 1231, no wire on GND or PWR; KiCad counts 213 of 2358 open.
2. **Count honestly.** The result reports the plane connections and the pieces each plane net is in, as KiCad counts them (2358 on the mainboard, not 1231).
   Until then the KiCad fill and pad count (`kicad-verify`, `conn.py`) is the mainboard's measure.
3. **Narrow the plane stub to fit its pad**, keeping the rules' minimum widths and the neck areas.
   - **Done (40c0325):** a stub is no wider than its pad is across, never below the board's minimum width
     or the minimum of the local rule that holds there (`Rules.cappedIn`, `Rules.leastIn`); only where the board's minimum width is known.
     The stub's width goes with the wire (`RoutingResult.wireCap`) to the SES and the SVG, not to the GUI's drawing.
     `io.Check` now also holds a trace to a local rule's minimum width.
   - **Checked:** tests pass; the nine bench boards are byte-identical (none has a known minimum width);
     the fanout on the unrouted mainboard leaves 49 pads instead of 150 (35 of the 49 are J1's fingers, which a real run serves);
     the 27-net case with the fanout on: 755 plane vias, 14 pads left, SES measure ok, and no `track_width` error in KiCad's DRC.
   - **Found by that DRC, in the depth-2 result as well; fixed in the working tree, not committed:**
     (committed since: f816f9f)
     - *Vias in a rule area that forbids vias but not traces* (18 in `FINGERS`, two of them routed vias).
       The DSN has it as `via_keepout`, which the reader skipped. Now `Board.viaKeepouts`:
       routed vias (`plan.Legal`), dog-bones and plane vias (`Room.viaCentres`) stay out, copper and all.
     - *A plane via nearly on top of a via its net already has* (9 `hole_to_hole`).
       `Room.clear` now keeps a new via's hole `Rules.holeToHole` (0.25 mm, or the project's `min_hole_to_hole`)
       from the hole of every via, of its own net too. On the mainboard two fanout vias of one net could
       stand 0.45 mm apart (the via's diameter) where the holes need 0.5 mm.
       A pad beside a via of its net that stands in the plane already (a dog-bone) is joined to that via.
     - `io.Check` counts vias in a no-via area and measures the smallest gap between via holes; both count for `ok()`.
     - **Checked:** tests pass (209); the nine bench boards are byte-identical and their check stays ok;
       the 27-net case with the fanout on: 723 plane vias (was 755), 14 pads left as before, no via in `FINGERS`,
       holes at least 0.37 mm apart; KiCad's DRC: `items_not_allowed` 16 -> 0, `hole_to_hole` 5 -> 0,
       the plane nets' open connections unchanged in the pad census.
     - **Not done:** a `wire_keepout` (traces forbidden, vias allowed) is still not read; no bench board or the mainboard has one.
       Routed vias of one net are not held to the hole spacing while routing; the check now measures it.
   - `RouteSome` with `-Dfanout=true` keeps the fanout on. Its pads without a net lose their class clearance,
     so KiCad reports a few clearance errors there that a full run does not have.
4. **Find what shuts ring 2 in.** Add groups of nets to the U1-only case until ring 2 collapses; each run takes 10 to 45 minutes.
   Candidates: open connections have no standing in the negotiation; DRC-repair penalties close gates of capacity 1.
   - **Started 2026-11-19.** Tools: `tools/exits.py SES [rings]` (how each signal ball of U1 leaves the array),
     `step4/some.sh NAME NETS` (RouteSome with the baseline's jar), and
     `tools/src/to/etc/weaveengine/Phases.java` (`Phases U1 NETS|- board.dsn --workers 4`): the plain variant alone,
     with the state of the connections per ring and of the gates between the outer balls printed at every progress report,
     and at the end why each open connection is open. Compiled into `step4/classes`.
   - **Baseline:** all 40 signal balls of ring 2 are open, and no trace at all passes between two outer balls on F.Cu
     (ring 1: 50 leave by trace; every deeper ball leaves by its via). So it is not a contest for the channels.
   - **With the planes closed, subsets still route:** ring 2 alone 37 of 40 leave between the outer balls;
     rings 1 and 2 together 36 of 40 (ring 1: 52 of 53). Each 2 to 10 minutes.
   - **Phase trace of ring 2 alone (1 minute):** the negotiation ends with all 106 connections routed and 46 gates over-full;
     `Ripup.legalise` then rips until nothing is over-full, which leaves 7 open, and `fill` cannot put them back.
     The same again after the design-rule repair. `Router.penalise` sets a gate's capacity to its load minus one
     for good, so a gate of capacity 1 with one violation is closed for the rest of the run.
   - **Phase traces of larger subsets** (plain variant; ring-2 connections routed at the end, of 46):
     ring 2 alone 40, rings 1 and 2: 42 (4 minutes), rings 1 to 3: 35 (7 minutes; all 26 deeper ones routed).
     In none does the negotiation reach zero over-full gates (rings 1 to 3: 1161 after round 1, about 150 from round 10 on, 46 at the stall),
     so every run ends in `legalise` ripping. The blockers the relaxed search names for the open ring-2 connections
     are bus nets away from U1 (SB0 to SB7, DRV_EN_*, RD_OE_*), not copper at the array.
   - **Phase trace of the full board** (`step4/phases-full.log`; stopped by the memory guard after 39 minutes, in the third repair round):
     in every negotiation round 25 to 42 of the 46 ring-2 connections are routed, with 400 to 600 gates over-full from round 20 on;
     the negotiation stalls at round 33, and after `legalise` and `fill` ring 2 stands at **0 of 46** with the outer channels empty
     (ring 1: 55 of 60, deeper 55 of 78, others 1008 of 1045). Each design-rule repair repeats it: five rounds bring ring 2 back to 44, the clean-up to 0.
     Gates closed by `penalise` are few (room for a trace on 1116 to 1122 of 1131 outer-gate edges throughout): not the cause.
   - **So what shuts ring 2 in is the clean-up of a negotiation that has not converged**: `legalise` rips the connection on the most
     over-full gates until none is over-full, and `fill` (shortest first, hard cap) places none of the ring-2 ones again.
   - **All U1 nets alone** (`step4/why-u1all.log`, 7 minutes to the first clean-up): ring 2 keeps 34 of 46, so the wipe-out needs the rest of the board.
   - **Why a ring-2 connection has no route under the hard cap** (`Phases -Dstop=true` prints it at the first clean-up), in the small cases:
     - its channel between two outer balls (capacity 1) is taken by a neighbouring ball's wire: a matching of balls to channels that nothing solves;
     - **gates with capacity 1 and nothing on them that it still does not fit**: `Connection.weight` is one number per net
       (`1 + 2 (extra width + extra clearance) / pitch`, `Context` line 155), so a net of a 0.2 mm clearance class weighs more than 1
       everywhere, also inside U1's ball field where the custom rule gives every net 0.15 mm and the neck 0.14 mm.
       Such a net can never pass a channel between two balls (PCIE_*_TX_P at B4 and B8). This is plan step 6's ground too.
   - **CAUSE FOUND (full board, `-Drounds=6 -Dstop=true -Xmx4g`, 6.5 minutes, `mem/full4g.log`): every ring-2 connection weighs 1.25.**
     `Router.reach` narrows /mpu/MPU_3V3 to 0.127 mm (and /mpu/SD_PWR_ON to 0.1635) to reach fine-pitch pads.
     That makes `Rules.baseWidth()` 0.127 and the pitch 0.287, so every 0.2 mm net has `extra` 0.0365 and
     `Connection.weight` 1 + 2 x 0.0365 / 0.287 = 1.25 (the 0.2 mm clearance classes 1.62), on the whole board.
     Gate capacities are whole numbers of base wires, so a gate with room for one trace (capacity 1, nothing on it)
     refuses every normal net under the hard cap. In the negotiation such a wire makes its gate over-full,
     `legalise` rips it, `fill` cannot put it back. That is ring 2 (0 of 46).
     (Correction: `TopoState.cap` is not whole but `width / pitch + 1`, and outside the necks the weight of 1.25 is right:
     a 0.2 mm trace does need 0.073 mm more than the 0.127 mm one. The error is only where local rules make nets
     narrower than their class, the necks inside fine-pitch parts: there the gap holds 1.18 base wires, the necked trace takes 1.05,
     and it was charged 1.25.)
   - **Confirmed in a 3-minute case** (`step4/ring12-plus2.nets`: rings 1 and 2 plus those two nets): ring 2 goes from 42 of 46 to 0 of 46.
     This is the quick test for the fix.
   - **Fixed (d1042be): a wire puts on a gate what its trace takes there.**
     `Locals.View.shares(place)` gives, per kind of net (signature and width), the room its trace takes at the place
     over the room the gate's capacity is counted in (`scale`, the most of any kind); `PlanarMap.edgeMix` holds each gate's mix,
     set wherever a gate's ends are (`place`, from `build` and `Sites.writeEdge`); `PlanarMap.on(e, weight, net)` is the load.
     Used by the kernel (`Query.share`), `TopoState.insert/remove/tally/fits`, `Ripup`, `Terminals`, and the candidate estimates of
     `Candidates` and `Commit`. The demand map and `Select` keep the whole weight (estimates on the empty map).
     Nothing changes without local rules, or where every kind shrinks alike.
   - **Checked:** 210 tests (new: `LocalRulesTest.aNarrowerNetElsewhereDoesNotCloseTheGapsBetweenTheBalls`, which fails with the fix off);
     the nine bench boards are byte-identical (so no perturbed comparison is possible on them: only the mainboard changes);
     `ring12-plus2`: ring 2 ends at 41 of 46 (was 0), 5 open in all (was 49), 6 minutes (was 11);
     loads kept by adding and taking off agree with a fresh tally to 2e-15 throughout (`Phases` prints the drift);
     the full board cut after six rounds, at the first clean-up: ring 2 27 of 46 (was 0), deeper 64 of 78 (was 53), 102 open (was 143).
   - **Full mainboard run with the fix (2026-11-19): 1177 of 1231 (was 1133), ring 2 at 14 open (was 46), KiCad 194 open (was 213).**
     The table under State has the comparison. Committed as d1042be; step 4 is done.
     The 14 ring-2 connections still open (SB2, SB6, LED7, LED8, LED12, LE_S1, SB15, DRV_EN_S1, ...) are the contest for
     channels and the non-converging negotiation noted above, not the weight.
5. **Plane vias before routing.** Place or reserve them as the dog-bones are, or route a plane pad as a connection to its plane.
   A plane pad with no plane within reach is routed as a trace.
   This needs a mainboard run to see what it costs in routed signals.
   - **First part done (f1e08d2): the vias are placed before the routing, as the dog-bones are.**
     `Fanout.before(board)` runs the fanout on the empty board (after the dog-bones, with the pads' anchors from `Exits.anchors`)
     and returns a board with each via and stub as pads, the pad itself no end any more (`Pad.boned`), and a `Dogbone.Bone` per stub
     (with the stub's width cap). The router carries them as it carries dog-bones; `Fanout.fanout` runs after the routing as before
     and serves the pads that had no place. `Options.fanoutFirst` (on), `--fanout-last` for the old behaviour.
     `Options.copy` did not copy `planes`; it does now.
   - **Mainboard preparation only** (`step5/src/.../Prep5.java`, 1 minute): 919 of the 933 plane pads served before routing
     (725 vias), 14 left; the same six pads buried and the same two nets narrowed as without, so the vias wall no signal pad in.
     The 14: R24-1, R29-1, R41-1, R43-1, R46-1, R1401-2, C52-1, C55-1, C1510-1, F1-1, U10-5, U1304-8, J1603-77, J1603-87.
   - **Checked:** 212 tests (new: `FanoutTest.beforeRoutingTheViaAndTheStubBecomePartOfTheBoard`,
     `RouterTest.aPlaneViaIsPlacedBeforeATraceTakesItsRoom`); seven bench boards byte-identical, km11g-small and ulx3s change
     (the two with a plane that leaves pads unreached), and `--fanout-last` gives their old SES byte for byte.
     Perturbed (`step5/pA` last, `step5/pB` first, nine runs each): km11g-small routed 238 in 9 of 9 -> 8 of 9 (one run 237),
     vias 159 -> 163, a plane pad left in 1 run -> 0; ulx3s routed 212 both, plane pads left 76 (74 to 77) -> 73 in all nine.
   - **Mainboard subsets with the fanout on** (`step5/some.sh NAME JAR NETS`; last / first):
     the 27 troubled nets 75 / 74 of 85 routed, 14 / 14 plane pads left (variants' open: median 11 / 12);
     rings 1 and 2 plus the two narrowed nets 230 / 229 of 232, **43 / 14 plane pads left** (variants' open 2 to 5 / 3 to 6).
     So about one signal connection lost for 29 plane pads gained, where traces are dense.
   - **Full mainboard run (2026-11-19): KiCad 106 of 2358 open (was 194); plane nets 141 -> 21, signals 53 -> 85; 2:48.**
     The table under State has the comparison and the two findings (via sites where a part sits over a part; zone priority).
   - **Still to do:** the contest for via sites between plane vias and signals (32 signal connections);
     the second part, a plane pad with no plane within reach routed as a trace (some of the 14).
     A quick test for the contest: the nets of one level-shifter cell (RN202, U202 and what stands round them) with the fanout on.
6. **Class width as a preference.** Narrow to the rule minimum wherever the class width does not fit, not only at buried pads and inside BGA courtyards.
   The six connections that fail alone are the test.

