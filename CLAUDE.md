# WeaveEngine (Java): notes for continuing work

The README covers the router, its options and the benchmarks.
`docs/architecture.md` covers the pipeline and the packages.
`docs/development.md` explains how a change is judged.
`improvement-plan-1.md` records the route-quality work and the real boards (section 5).
This file holds the working rules and where things stand; the journal of how it got there, with every
measurement, is in `notes/` (index: `notes/README.md`). Read the part you need, not all of it.
When something is learnt, put the conclusion here (a line) and the evidence in the journal.

## Start here (state on 2026-11-22, afternoon)

- **Committed on 2026-11-22:** the width rule (a38839e; the user's words: "Trace widths cannot be reduced except as
  defined earlier, as a single trace to a single component, or as part of a rule." and "Narrowing inside a
  courtyard is fine, as long as it ends in there; a 2mm trace should not narrow there, pass through, and widen to
  2mm."); two boards in `boards-large/` (Glasgow, PocketBeagle; CPArti is there too but not in git: its repository
  states no licence); **a via is its net class's own** (`Rules.netVia`; dog-bones fall back to the board's smallest
  where the class's does not fit); **fixed copper holds all of a trace's round ends** (`Geo.stroke`); **the pours on
  layers that carry traces sorted** (`plan.Pours`: island = its net's copper, a pad of it; flood = joins nothing;
  a net with islands only is routed as traces; `--pours-as-planes` for the old way). 250 tests.
  Patches and jars of each step: `build/eval-2026-11-17/vias/` (`we-vias.jar`, `we-stroke.jar`, `we-pours.jar`).
- **The width rule on the mainboard** (`mainboard-w2`, HEAD a38839e, `--heat 8`, 1:37): KiCad 27 open (26 signals,
  1 plane) against R5's 33; per variant 340 against 328 (fewer in 4, more in 4). It had one clearance violation
  (+5V stub end at C1605, 0.1908 where 0.2): the round-end fault, fixed since. No mainboard run of the vias, the
  stroke fix or the pours yet: **ask first** (the user, 2026-11-22: "Wait with the mainboard run").
- **PocketBeagle is the cheap test board** (4:50 a run, `-Xmx4g`): KiCad 52 open at a38839e, 32 with the pours sorted
  (zone nets 26 -> 1), no DRC error (`pb-head`, `pb-pours4`). Check with `tools/kicad_check.sh DIR SES pocketbeagle`.
  It has one class and one via size: it does not show the mainboard's width and via issues.
- **The user's mainboard issues of 2026-11-22 (on R6), causes found:** (1a) ends narrowed where the pad is narrower
  than the trace though the neighbours are its own net's (Q2/Q3 pins 5-8, F1-2 -> Q2 at 0.6): narrow only where
  foreign copper forces it, a row of same-net pins as one pad; (1b) vias: done; (1c) +5V R1401 -> C1719 branch
  through two vias where one F.Cu trace would do: not looked into; (2) BUS_5V_PRESENT's via placed on the far side
  of C22 (the trace comes back under it); +1V8 at R52 a 37 mm wire for 10 mm (kind C, the rescue); (3) the five
  +1V8 (VCCAUX) balls chained ball to ball at 0.14 mm, 40 mm on B.Cu: power needs its own rule (each ball its own
  branch to a trunk at class width at the array's edge). Agreed order: vias (done), 1a, 3, then 2 and 1c.
- **Next candidates (older):** a branch necked along its way (waits on 1a and 3: the user asked "What would set
  those widths per wire?"; per wire width is a large change); J1603-78 -> J1603-84 drawn through a pad; bus nets;
  pairs (postponed).
- The rule on long runs holds again: ask before anything over 30 minutes. Beside a mainboard run (18 GB) at most
  two perturb jobs or one subset; two mainboard runs at once fit only with nothing else.


## Working rules

- **Commits:** commit only when asked. Put a blank line after the subject.
  End the message with the attribution lines the session gives.
- **Determinism:** the router must stay deterministic, with no cut-offs that depend on timing.
  A change meant only for speed must give byte-identical SES on every bench board.
  A change of the routing is judged over perturbed runs (`bench.Perturb`), never on one run.
- **Long runs:** ask before starting anything that runs for more than 30 minutes.
  That includes the mainboard and Perturb sets.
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

- `./gradlew -q test fatJar` runs the tests (250 on 2026-11-22 afternoon, all passing) and builds `build/libs/weaveengine-1.0.0-all.jar`.
- **Copy the jar before a long run.** A rebuild during the run would otherwise replace it.
- **Scratch tools:** the `javac` on the PATH is Java 21, but the jar is built for Java 25.
  Compile scratch tools with `~/.gradle/jdks/eclipse_adoptium-25-amd64-linux.2/bin/javac`.
  A tool that needs package-private API (for example `Dogbone.lattice`) must be declared in that package.
- **Bench check (byte-identical SES):** route each board of `boards/` with the old and the new jar, then compare the `.ses` files.
  The boards are ALU, Micromouse2026PCB, "RAM Selector Tree", "Word of RAM", blinkSP1, km11g-big, km11g-small, omnibone-bareboard and ulx3s.
  The command for one board:

  ```
  java -Xmx6g -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=OUT -cp JAR to.etc.weaveengine.bench.DumpRoute OUT/NAME.json "boards/NAME.dsn" \
       -o OUT/NAME.ses --workers 4 --portfolio 8 --quiet > OUT/NAME.log 2>&1
  ```

- **Mainboard run** (about 2 h; heap capped at 8 GB from 2026-11-19 on, it took 22 GB only because it was given 20):

  ```
  /usr/bin/time -v java -Dwe.check.local=true -Xmx8g -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=OUT -Xlog:gc:file=OUT/gc.log -cp JAR to.etc.weaveengine.bench.DumpRoute \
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

## Mainboard results (KiCad's count of 2358 connections, zones filled; one run each)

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
- A via keeping off as far as the trace ending on it needs: `rep/a1.patch`; became the ends of wide traces.
- An open connection made between other pads of its two pieces: `brk/retarget.patch`; no effect.
- A plan's piece found again beside its own new vias: `brk/commit-research.patch`; loses, a crossing.
- Plane vias that close no passage: `brk/planevias-open-passages.patch`; mixed.
- Two end areas a net: `brk/two-end-areas.patch`; costs BUS_5V_F a connection.
- The negotiation ripping a via's connection: `brk/rip-vias.patch`; loses on the bench.
- The ways out on the far layer: in the tree, off by default (`--breakout-back`); lose on the mainboard (R4 against R5).
- Pairs routed coupled (a sub-agent's first stage): `pairs2/pairs2.patch`; postponed by the user.
- Trace code for the drawing: `rep/broke/trace.patch` (`-Dwe.trace.pass=true`, `-Dwe.trace.wire=N`).

## Todo (agreed with the user; details in `notes/06-todo.md` and `notes/02-plans.md`)

The goal is a router that can route boards like the mainboard, not the mainboard itself: a mainboard problem gets a
general fix from geometry or capacity, never a default tuned to one board. The router itself recognises what is open
(`plan.Diagnosis`) and acts on it.

- **Every signal ball of a ball-grid part leaves its footprint** (the user, 2026-11-21). The escape of an open
  connection (3b6cbcf) and the ways out laid before routing (0d8b3b0) are done; R2 to R5 leave no signal ball of
  rings 1 to 3 of U1 without copper out of the array.
- **Width gives way on branches, not on the trunk** (the user's rule, 2026-11-22, see "Start here"). Narrow ends
  are done (`Router.ends`, `pinched`, `endZone`, the branches to plane pads); the width rule is in the working tree.
  Not built: a connection to a single component necked down along its way where its class's width does not fit,
  reported (/mpu/MPU_3V3 loses two or three connections without it).
- **Differential pairs:** recognised and reported (0946b42); routed as pairs is postponed by the user.
- **The drawing:** a wire is not told what its neighbour in the row bends round when that is no end of its own gates
  (the "missing discs"; `notes/02-plans.md`, the reviewer's reading and the experiment after it). The realizer's own
  repair is no foundation. Also open: a route winding round its own end via (kind C); J1603-78 -> J1603-84 drawn
  through the pad between them.
- **The router's own vias give way** (plane vias, dog-bones): not built; prove first that a via with a stub can be
  carried as routed vias are (`topo.Sites`).
- **Bus nets** with 10 to 30 traces across their only way (SB*, DBG*).
- Later: a trace takes the long way round a pad beside its line (the search costs gate middles); a real second BGA
  board; `RouteSome` and the KiCad count as bench tools; junction replan (improvement plan 2.4).
- Not known: why the negotiation stalls with 400 to 600 gates over-full.
