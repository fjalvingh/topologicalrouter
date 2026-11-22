# WeaveEngine (Java): notes for continuing work

The README covers the router, its options and the benchmarks.
`docs/architecture.md` covers the pipeline and the packages.
`docs/development.md` explains how a change is judged.
`improvement-plan-1.md` records the route-quality work and the real boards (section 5).
This file holds the working rules and where things stand.

## Start here (state on 2026-11-22, 11:10)

- **Committed:** HEAD `cbbce22` on `main`: the night's work of 2026-11-21/22 as 24 commits (934483a to cbbce22), each
  tested. `./gradlew -q test fatJar`: 242 tests at HEAD.
- **In the working tree, NOT committed: the rule on widths** (the user, 2026-11-22: "Trace widths cannot be reduced
  except as defined earlier, as a single trace to a single component, or as part of a rule. We could add an option
  to allow narrowing them." and "Narrowing inside a courtyard is fine, as long as it ends in there; a 2mm trace
  should not narrow there, pass through, and widen to 2mm."). Files: `Router.java` (`neck`, `ends`, the `reach`
  switch), `Options.java` (`narrowNets`), `Cli.java` (`--narrow-nets`), two tests, README, architecture, PORTING,
  `improvement-plan-1.md`. 243 tests pass. Saved as `build/eval-2026-11-17/brk/width-rules-w2.patch`, jar
  `brk/we-w2.jar`. Details under "The morning of 2026-11-22".
- **Waiting on the user:** (1) leave to start a mainboard run of the width rule (2 h, `-Xmx16g`; the user was at
  a usage limit and said to wait); (2) whether to commit the width rule before or after that run.
  The run, when allowed (compare with `mainboard-n33-noback`: KiCad 33 open, all signals; per variant 328):
  `O=build/eval-2026-11-17/mainboard-w2; mkdir -p $O; cp build/eval-2026-11-17/brk/we-w2.jar $O/we.jar;` then the
  mainboard command of "Build and check" with `--workers 24 --portfolio 8 --heat 8`, and
  `bash build/eval-2026-11-17/tools/mbeval.sh $O build/eval-2026-11-17/mainboard-n33-noback`.
  The last version (w2: the neck for nets with a pad inside the courtyard) has had no subset run; w1 had
  (rings 1 and 2: 251 of 252).
- **Nothing is running.** No mainboard run has the committed tree exactly; R5 (`mainboard-n33-noback`) is nearest.
- **The mainboard stands at 33 of 2358 open by KiCad's count (69 the evening before), plane nets whole.** What is
  left and why: "Where the night ended" and R4/R5 below; the measured-and-rejected changes are patches in
  `build/eval-2026-11-17/brk/` and `rep/` (listed there too).
- **Next candidates, none started:** a trace necked down along its way where its class's width does not fit
  (the Todo's width item, second form: /mpu/MPU_3V3 loses two or three connections without it); the connection
  drawn through a pad between two pins of one row (J1603-78 -> J1603-84); bus nets with 10 to 30 traces across
  their only way; the pair routing (postponed by the user).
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

## Build and check

- `./gradlew -q test fatJar` runs the tests (232 at HEAD 0d8b3b0; 242 with the working tree of 2026-11-22, all passing) and builds `build/libs/weaveengine-1.0.0-all.jar`.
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

## State (2026-11-22: HEAD cbbce22, the night's work committed as 24 commits; older history follows) (2026-11-18, HEAD 40c0325: power layers closed to traces (b4ee89a, Next 1), plane stubs no wider than their pad (40c0325, Next 3); vias out of no-via areas, hole spacing and shared plane vias (f816f9f); the mainboard baseline was run on f816f9f's code. Committed on 2026-11-19: the heap-dump flags in `build.gradle` and `bench.Perturb` (c0ee8ba), the weight of a wire where it is (d1042be, plan step 4), the plane vias before the routing (f1e08d2, plan step 5, first part); the best variant only kept between heats (aa94ba8). Committed on 2026-11-20: the zone priority in `io.Kicad` (f6ebe7a); `plan.Diagnosis` (dabda63), step 1 of the plan of 2026-11-20 under Next; `Ripup.rescue` and the new end of a pass, its step 3 (08df8b8); nine faults of the drawing mended (the commit after it). The trace code used to find them is out of the tree and kept as `build/eval-2026-11-17/rep/broke/trace.patch` (`git apply` it; `-Dwe.trace.pass=true`, `-Dwe.trace.wire=N`). The mainboard run with both is in `build/eval-2026-11-17/mainboard-drawing/` (71 open in KiCad's count))

The latest feature is **dog-bone vias under BGAs** (`plan.Dogbone`; the clearance bookkeeping is in `plan.Room`, shared with `plan.Fanout`).
They are on by default; `--no-dogbone` turns them off and `--dogbone-depth N` sets the depth (default 3).
`docs/architecture.md`, step 0 and step 7, describes how they work.

Mainboard results so far:

| Run | Routed | Vias | SES | Wall | Heap |
|---|---|---|---|---|---|
| 40884ca (second export) | 1030 / 1235 | 1142 | clean | 1:51 | 17.7 GB |
| per-class clearance and custom rules, no dog-bones | 1086 / 1235 | 1302 (680 fanout) | 1 violation (trace-trace 0.091 mm) | 4:04 | 22.1 GB |
| dog-bones at depth 3 | 1145 / 1231 | 1454 | clean (0.159 / 0.155 on a rule of 0.15) | 2:22 | 22.2 GB |
| dog-bones at depth 2 | 1187 / 1231 | 1507 (266 dog-bones, 552 fanout) | clean (0.160 / 0.1565) | 1:29 | 22.1 GB |
| **baseline 2026-11-18**: depth 3, planes closed to traces, capped stubs, via fixes | 1133 / 1231 | 1750 (227 dog-bones, 645 fanout) | clean (0.160 / 0.156; no via in a no-via area; holes 0.275 apart) | 2:04 | 22.2 GB |
| **2026-11-19**: d1042be: the same with a wire weighing what it takes where it is, `-Xmx8g` | 1177 / 1231 | 1740 (227 dog-bones, 619 fanout) | clean (0.156 / 0.156) | 2:04 | 9.4 GB |
| **2026-11-19**: f1e08d2: the same with the plane vias placed before the routing | 1145 / 1231 | 1890 (227 dog-bones, 725 fanout) | clean (0.160 / 0.150) | 2:48 | 9.5 GB |
| **2026-11-20**: dabda63 with the repair of the working tree (`Ripup.rescue`, the new end of a pass; `rep/we-rep4.jar`), not the drawing fixes | 1174 / 1231 | 1935 (227 dog-bones, 721 fanout) | clean (0.160 / 0.150) | 3:37 | 9.6 GB |
| **2026-11-20**: 9dd2507: the repair and the nine drawing fixes | 1178 / 1231 | 1921 (227 dog-bones, 721 fanout) | clean (0.157 / 0.150) | 3:29 | 9.5 GB |
| **2026-11-21**: 0946b42 with the window (`--cost window=1`, uncommitted), `--heat 8 --workers 24`, `-Xmx16g` | 1169 / 1231 | 1931 (227 dog-bones, 721 fanout) | clean (0.157 / 0.150) | 1:20 | 18.0 GB |
| **2026-11-21**: 0946b42 control, `--heat 8 --workers 24`, `-Xmx16g` (`mainboard-heat8`) | 1178 / 1231 | 1921 | clean; SES identical to 9dd2507's | 1:42 | 18.1 GB |
| **2026-11-21**: 0946b42 with the escape and the drawing fixes B and D (`rep/we-esc-draw.jar`, uncommitted; `mainboard-escape`) | 1179 / 1231 | 1932 (6 of them escape vias) | clean (0.159 / 0.150) | 1:43 | 18.2 GB |
| **2026-11-21**: bac98b1 with the ways out laid before routing (`plan.Breakout`, uncommitted; `brk/we-brk2.jar`; `mainboard-breakout`); has the second fill, not B and D | 1180 / 1231 | 1946 (218 dog-bones, 2 escape vias) | clean (0.157 / 0.150) | 1:55 | 18.0 GB |
| **2026-11-22**: 0d8b3b0 with the night's changes 2 to 15 (uncommitted; `brk/we-n16.jar`; `mainboard-n16`), `--cost viaTries=8` | 1212 / 1251 (20 of them branches to plane pads) | 1961 | clean (0.156 / 0.150) | 1:57 | 18.0 GB |
| **2026-11-22**: the same with changes 16 to 21 as well (`brk/we-n25.jar`; `mainboard-n25`) | 1214 / 1251 | 1994 | clean (0.158 / 0.150) | 2:05 | 18.1 GB |
| **2026-11-22**: the same with 24 and 25 as well (`brk/we-n33.jar`; `mainboard-n33`) | 1214 / 1251 | 1893 | clean | 2:02 | 17.9 GB |
| **2026-11-22**: that jar with `--no-breakout-back` (`mainboard-n33-noback`): KiCad 33 open, all signals | 1219 / 1251 | 1963 | clean | 2:08 | 18 GB |

**The baseline in KiCad's count** (zones filled; `build/eval-2026-11-17/mainboard-d3-planes-closed/`, check with `tools/kicad_check.sh`):
213 of 2358 connections open, where the depth-2 result had 402.

| | depth 2, planes open | baseline |
|---|---|---|
| open in the 7 plane nets | 358 | 115 (GND 67, +3V3 26, +5V 7, +1V0 5, BUS_5V 5, EXT_IN 4, MGTAVTT 1) |
| open in signal nets | 44 | 98 (as the router reports) |
| plane pads the router names as not reached | 275 | 111 |
| KiCad DRC | 18 `items_not_allowed`, 9 `hole_to_hole`, 1 `starved_thermal`, 8 `skew_out_of_range`, 10 `via_dangling` | 7 `skew_out_of_range` (skew is left to KiCad), 17 `via_dangling`, nothing else from the routing |

Open signal connections of the baseline by ring of U1: ring 1: 4, **ring 2: 46**, ring 3: 5, rings 4 to 10: 15, not at U1: 26.
Ring 2 was the largest single cause; the nets with most open were MGTAVCC 7, +1V8 6, /power/MGT_1V8 6.

**With the weight fix (2026-11-19, `build/eval-2026-11-17/mainboard-local-weight/`): 194 of 2358 open in KiCad's count.**

| | baseline | with the weight fix |
|---|---|---|
| open in signal nets (KiCad) | 98 | 53 |
| open in the 7 plane nets (KiCad) | 115 | 141 (GND 90, +3V3 34, +1V0 5, +5V 4, EXT_IN 4, BUS_5V 3, MGTAVTT 1) |
| plane pads the router names as not reached | 111 | 138 (plane vias 645 -> 619) |
| open per variant of the portfolio | 96 to 152 (median 105) | 52 to 93 (median 71): every one of the eight is better |
| signal balls of rings 1 to 3 leaving by a trace past the outer row / by a via inside / not at all | 50 / 24 / 43 | 80 / 23 / 14 |
| KiCad DRC | 7 `skew_out_of_range`, 17 `via_dangling` | 9 `skew_out_of_range`, 18 `via_dangling`, nothing else from the routing |

Open signal connections by ring of U1 (52 listed): ring 1: 2, **ring 2: 14** (was 46), ring 3: 2, rings 4 to 10: 9, not at U1: 25.
The nets with most open: /power/MGT_1V8 5, +1V8 3, SB2, SB4 and SB6 2 each; MGTAVCC is routed.
What the signals gained the planes lost: 27 more plane pads have no room for their via once the traces are down
(the fanout runs last), which is plan step 5.

**With the plane vias first (2026-11-19, f1e08d2, `build/eval-2026-11-17/mainboard-planes-first/`): 106 of 2358 open in KiCad's count.**

| | weight fix, vias last | plane vias first |
|---|---|---|
| open in signal nets (KiCad) | 53 | 85 |
| open in the 7 plane nets (KiCad) | 141 | 21 (+3V3 9, EXT_IN 4, +1V0 3, +5V 3, BUS_5V 1, MGTAVTT 1; GND none) |
| plane pads the router names as not reached | 138 | 14 (the 14 that have no place on the empty board) |
| open per variant of the portfolio | 52 to 93 (median 71) | 84 to 94 (median 86.5): every one is worse than the old best |
| signal balls of rings 1 to 3: trace out / via inside / none | 80 / 23 / 14 | 74 / 23 / 20 |
| open by ring of U1 (router's list) | ring 1: 2, ring 2: 14, ring 3: 2, rings 4 to 10: 9, not at U1: 25 | ring 1: 6, ring 2: 17, ring 3: 6, rings 4 to 10: 9, not at U1: 46 |
| triangles / wall time | 96 209 / 2:04 | 136 698 / 2:48 |
| KiCad DRC | 9 `skew_out_of_range`, 18 `via_dangling` | 9 `skew_out_of_range`, 18 `via_dangling`, 1 `copper_sliver` (warning) |

**With the repair (2026-11-20, `build/eval-2026-11-17/mainboard-rescue/`): 75 of 2358 open in KiCad's count** (one run; the
zone fix f6ebe7a is in it too, which moved a few plane vias and counts six +3V3 pads as open that were wrongly taken as served).

| | plane vias first (f1e08d2) | with the repair |
|---|---|---|
| open in signal nets (KiCad) | 85 | 56 |
| open in the 7 plane nets (KiCad) | 21 | 19 (+3V3 7, EXT_IN 4, +1V0 3, +5V 3, BUS_5V 1, MGTAVTT 1) |
| plane pads the router names as not reached | 14 | 20 (13 with no copper of their plane within reach, 7 with no place) |
| KiCad DRC | 9 `skew_out_of_range`, 18 `via_dangling`, 1 `copper_sliver` | 9 `skew_out_of_range`, 19 `via_dangling`, nothing else from the routing |
| wall time | 2:48 | 3:37 |

The router's own causes for its 55 open connections (`why` in `mainboard.json`, the summary at the end of the log):
18 with no room in a gap (`CHANNEL`), 14 taken off for a rule their trace broke (`RULE`), 14 whose via does not fit (`VIA`),
7 with traces across the way (`CROSSING`), 2 walled in. By part: U1 12 (10 of them no room in a gap), U202 6, J1 4 (all `RULE`,
against traces of FPGA-INHIBIT and RETURN), RN1202 3 and RN1102 2 (vias of the neighbouring level-shifter nets), C40 and C43 2 each.
The 14 `RULE` ones and part of the `VIA` ones are what the drawing fixes below are about; they were not in this run.

**With the drawing fixes as well (2026-11-20, 9dd2507, `build/eval-2026-11-17/mainboard-drawing/`): 71 of 2358 open in KiCad's count**
(one run): signals 52 (was 56), plane nets 19 as before (the same pads); DRC 9 `skew_out_of_range`, 15 `via_dangling`, nothing
else from the routing; length ratio 1.269 (was 1.281); 3:29.
The router's causes for its 51 open connections: `CHANNEL` 19 (11 through a gap narrowed by `penalise`, 6 too narrow when empty),
`RULE` 12 (was 14), `VIA` 12 (was 14), `FITS` 4 (room came after the last try), `CROSSING` 2 (was 7), `WALLED` 2.
By part: U1 10, U202 6, RN1202/U1202 3, U6 and C43 3 (/power/MGT_1V8), J1 2 (was 4).
**The fixes did not take the `RULE` cases away on this board: 12 are left, and they are other faults.**
Three are a trace drawn through foreign copper (0 mm: BUS_5V_PRESENT against /power/G_BUS_DRV, two of /power/EXT_PRESENT against +5V),
one 0.078 where 0.16 against GND (MPU_PCIE_CLK_N at J1604), four near misses between traces (0.3528 where 0.36: MD5-L, MD7-L, TP3-H;
0.3235: Q-F4-5), the rest wide classes (BUS_5V_F 1.08 where 1.21, +1V8 0.26 where 0.46, GNDADC 0.2 where 0.26, TP2-H 0.23 where 0.26).
Not traced yet (apply `rep/broke/trace.patch` and route the nets round them).

**With the plane vias first** (the run before): 120 plane connections gained for 32 signal connections lost, one run each. Two things stand out:

- **Where the signals were lost: a part over a part.** 23 of the 46 open connections away from U1 (5 before) are `/level/Q-F*` and `/level/Q-S*`:
  a resistor network on the front (RN202, 0.5 mm pitch) directly over a TSSOP on the back (U202, 0.65 mm pitch), each connection
  a front pad to a back pad 0.6 mm away, so each needs a via right there. With the vias last the signals took those sites
  (Q-F2: all 8 routed, seven with a via beside the parts); placed first, the plane vias of U202-20 (+3V3), its capacitors and RN202's GND pads stand in them (Q-F2: 3 of 8).
  A plane via can stand anywhere within reach of its pad; such a signal via cannot. The placement takes the nearest legal spot
  and does not know which spots are scarce.
- **A higher-priority zone of another net is not taken out of a plane (8 pads, a bug, older than this change).**
  The +3V3 zone is the board-wide one on PWR at priority 0; the +5V, BUS_5V (priority 1) and +1V0, MGTAVTT (priority 2) zones lie in it.
  The DSN gives every plane's outline and no priority, so the router takes +3V3 to be everywhere in its outline.
  Eight +3V3 pads (C37-1, C38-1, R35-1 with C57-1, C63-2, C64-2, C66-2, L3-2, R38-1, C1533-1) got a via that stands in the +5V,
  BUS_5V or +1V0 zone: KiCad cuts that zone clear of the via and the pad stays open (no short). Six of them were open the same way
  in the run before. That is 8 of the 21 open plane connections; the other 13 are the router's 14 less U10-5, which touches its pour.
  **Fixed (2026-11-20, f6ebe7a):** `io.Kicad` reads every copper zone (`Kicad.Zone`: net, layer, outline,
  priority, clearance, teardrop), and `Kicad.overlaid` (from `apply`) takes out of each pour the outlines of zones of other nets
  and higher priority on its layer, with the larger of the zones' and the nets' clearances round them. A pour is matched to its
  zone by net, layer and outline; equal priorities and teardrops are left alone. Without the `.kicad_pcb` nothing is known and nothing changes.
  - **Checked:** 213 tests (new: `IoTest.aZoneOfHigherPriorityIsTakenOutOfAPlane`); the nine bench boards byte-identical (`zone/bench`).
  - **Empty mainboard** (`Left5`): 20 plane pads with no place instead of 14. The six more are +3V3 pads in the +5V zone,
    2.8 to 10 mm from +3V3 copper (R35-1, C57-1, R38-1, C37-1, C38-1, L3-2): they were counted as served and were not.
    C63-2, C64-2, C66-2 and C1533-1 get a via in +3V3 copper now.
  - **Rings 1 and 2 subset with the fanout on, through KiCad** (`zone/before`, `zone/after`): open in the plane nets 21 -> 19
    (+3V3 9 -> 7), and the 19 are exactly the router's 20 less U10-5: the router's count of plane pads and KiCad's now agree.
    231 of 232 routed (was 229; one run). The 54 `clearance` errors of that check (4 before) are all the subset tool's:
    a trace past a pad of a net `RouteSome` left out, at 0.156 mm or more where that pad's class asks 0.2.
  - Those six pads, like the 14, need a routed connection to their plane (step 5, second part).

- **Dog-bones on the mainboard:** 227 vias under U1, 157 for plane balls and 70 for signal balls. That is every ball they were wanted for.
- **Where the open U1 connections are, by ring:**
  - Without dog-bones: ring 2: 46, ring 3: 26, rings 4 to 11: 54, not at U1: 23.
  - With dog-bones at depth 3 (only the 55 of 86 listed before the crash below): ring 1: 1, ring 2: 34, ring 3: 1, deeper: 2, not at U1: 17.
  - With dog-bones at depth 2 (all 42 listed): ring 1: 2, ring 2: 1, ring 4: 4, ring 5: 4, ring 6: 2, ring 9: 2, not at U1: 27.
    Most of the U1 ones are the transceiver corner (D6 to F10: MGTAVCC, PCIe refclk, MGTRREF).
  - Plane pads not reached: 233 without dog-bones, 275 at depth 2 (fanout vias 680 -> 552).
- **The depth-3 run's crash:** it crashed after writing the SES. An open connection ended at a dropped dog-bone via.
  This is fixed in e315589: a dog-bone at which an open connection ends is kept, so hand routing can start from it.
  `RouterTest.theDogboneOfAnOpenConnectionIsKept` covers it.
  Because of the crash, that run never printed its count of plane pads not reached (the run before it had 233).

## Findings of 2026-11-17 (evaluation of the open issues)

Tools and results are in `build/eval-2026-11-17/` (ignored by git, gone after `./gradlew clean`).
Every figure is from one run, not from perturbed runs.

- **The routed count flatters the result.** KiCad's count on the depth-2 result, with the zones filled: 402 of 2358 connections open, where the router reports 44 of 1231 plus 275 plane pads.
  The GND net is in 167 pieces and +3V3 in 100.
- **Signals are routed on the plane layers.** The DSN declares GND and PWR as `(type power)` and `io.Dsn` ignores it.
  At depth 2, 13.4 m of 31.3 m of copper lies on those two layers, and 208 of 699 nets use one.
  `--layers F.Cu B.Cu` is no way out: it drops the planes and their pours.
- **Depth 2 beat depth 3 through those layers.** Its ring-2 nets have 3.3 m of 5.3 m of trace on GND and PWR.
  So the depth comparison in the table above does not hold once the planes are closed to traces.
- **Ring 2 of U1 is not short of channels.** The map gives 78 of the 84 outer channels room for one trace.
  Routed with no other nets on the board: ring 2 alone 38 of 40, rings 1 and 2 38 of 40, all U1 nets at depth 3 32 of 40.
  On the full board at depth 3: 0 of 40, and no trace passes between two balls in any full run.
  Only 18 dog-bone vias sit in the gaps ring 2 leaves through, so the vias do not block it.
  What shuts ring 2 in when the rest of the board is negotiated is not found yet.
- **Plane pads not reached (275 at depth 2).** All 157 plane balls of U1 get their dog-bone, so the dog-bones are not the cause.
  - About 100: the stub is drawn at the class width (2.0 mm for +5V and BUS_5V, 0.6 mm for +3V3) and cannot leave a small pad.
    With the stub capped at the pad's narrow side, the fanout on the unrouted board leaves 49 pads instead of 150.
  - 160: room on the unrouted board, lost to routed traces because the fanout runs last.
  - 10: no plane of their net within reach (EXT_IN's pour is on one layer only); plane nets are never routed as traces.
  - 5: an earlier fanout via took the place.
- **Wide classes and pairs:** 22 of the 42 listed open connections are on Power, Power-5V or DiffPair-100 nets.
  Six fail even with no other net on the board (BUS_5V_F, two of +1V8, two of SD_3V3, PCIE_MPU_TX_N).
  Fifteen route alone and fail when the 27 troubled nets are routed together.
- **ulx3s is no BGA test** as exported: 254 of its pads are inside keepouts, it routes 211 of 462 and no dog-bone fits.

**Routing a few nets on the real board** is what made this quick: `RouteSome out.ses nets.txt board.dsn [options]`
(in `build/eval-2026-11-17/tools/src`) gives every other signal pad no net and turns the fanout off.
The 27 troubled nets take 5 minutes and leave 21 of 85 open; all U1 nets take 43 minutes.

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

## Speed (scan of 2026-11-21, asked by the user; `build/eval-2026-11-17/perf/`)

Measured, not read off the code: Java Flight Recorder (`-XX:StartFlightRecording=filename=X.jfr,settings=profile,dumponexit=true`;
`jfr view hot-methods X.jfr`; scratch scripts in the session's scratchpad attribute the samples to phases) on the 119-net subset
(whole run, 5 min, `perf/sub.jfr`) and on the first 16 minutes of a full mainboard run (`perf/main/main.jfr`: the first
heat's four variants, all in the negotiation). The sampler takes about one sample per 10 ms of wall time, so counts are
shares of time, not CPU seconds.

- **Where the time goes.** *Mainboard, first 16 min:* `Ripup.negotiate` 86.5 % (the batch's first search of each connection,
  `Candidates.bestTask`, 43.7 %; placing them, `Paths.place`, 36.5 %, of which 24.5 % is planning again after a commit that
  did not fit and 11.9 % the commits), `Commit.commitAll` 9.5 %, building the maps 2.5 %. By method: the heap push of the
  search 39.9 %, `Kernel.cells` 17.4 %, `Kernel.viaPoints` 9.1 %, `Kernel.astar` 6.7 %, `Kernel.locate` 4.5 %, the pop 4.3 %.
  A search pushes in the order of 10^5 entries: it floods much of the board (137 000 triangles on four layers).
  *Subset, whole run:* negotiate 24.5 %, `unvia` 23.3 %, `untangle` 11.7 %, `replan` 11.6 %, the maps 6.4 %, the drawing
  5.0 %, `commitAll` 4.1 %, `fill` 3.9 %. Garbage collection 2 s of 5 min.
- **1. The heats (done, 7747e36, `--heat`):** each variant is one thread; two heats of four take 2 x 1.75 h on a machine with
  48 cores. `--heat 8 -Xmx16g` halves the wall time.
- **2. The grid for locating a point was sorted afresh after every change of a map (in the working tree, not committed).**
  `Paths.locate` kept the triangles sorted into cells and `Kernel.cells` sorted all of them again whenever `pmap.moved`
  was set, that is after every via made, moved or taken out: 17 % of the time on both profiles (22 % with the lookups).
  Now the cells are chains of nodes kept up to date triangle by triangle (`Paths.LocateGrid`): the triangles of the edges
  changed since (`PlanarMap.movedEdges`, filled by `Sites.refresh`; over 4096 of them, or on a copy of a map, every edge's
  `edgeChanged` is looked at), those an edge had and those it has now. `locate` gives the lowest-numbered triangle that
  holds the point, as the sorted cells did. `-Dwe.check.locate=true` (`Paths.checkLocate`) compares the cells with a fresh
  sorting after every update: all 223 tests pass with it on, and km11g-small and blinkSP1 route with it on.
  The first version (every edge looked at on each update) was byte-identical on the nine bench boards (`rep/bench-loc`)
  but no faster on the subset. **The second (`rep/we-loc2.jar`): the nine bench boards byte-identical (`rep/bench-loc2`);
  the subset identical and 4:36 -> 4:03 with nothing else running (`rep/tA`, `rep/tB`); km11g-big 522 -> 395 s and
  RAM Selector Tree 372 -> 322 s in the bench script (three boards at a time, both times).**
- **3. The search's heap in one array (TRIED AND TAKEN OUT: no gain on the full board, see the timing below; `rep/we-heap.jar`, `rep/we-par.jar` have it, `rep/we-par2.jar` has 2 and 4 without it).** f, cost and
  node lay in three arrays, so every step up or down the heap touched three places in memory; now three words to an entry
  in one `long[]` (`Kernel.Workspace.heap`), the same binary heap and the same comparisons, so the same order. 223 tests
  pass. Gain not measured yet.
- **4. The searches of a batch on idle cores (the user, 2026-11-21: "We should definitely invest in using more cores;
  having cores idle while work is pending is a waste. It does need to stay reasonable, of course, code wise." In the
  working tree, not committed; `rep/we-par.jar` has 2, 3 and 4).** A batch's first searches (`Candidates.routeBatch`, and
  Phase 1's `generateAll`) only read the context but for four things they fill in on the way; they ran on one thread
  inside a raced variant (`Parallel.run` is serial inside a worker) and, at the top, on a copy of the whole context per
  worker and batch. Now: `Context.ready()` brings up to date what is filled in lazily (the transitions of changed edges,
  `PlanarMap.catchUp`; the locating grid, `Paths.ready`; the legal via places); `PlanarMap.attached` is a concurrent map
  and the search's cache of what it reads about its net (`Search.own`) is kept per thread; `Parallel.share(fn, shared,
  items, threads)` runs read-only work on up to that many threads with the caller as one of them (so it can be called
  inside a worker and never waits for a thread; helpers come from one pool of daemon threads); a raced variant gets
  `workers / heat size` threads (`Context.share`, set in `Router.routePortfolio`; `Context.batchThreads()`).
  With `--workers 4 --portfolio 8` (Perturb's and the bench's call) the share is 1 and nothing changes; the mainboard
  wants `--workers 48 --portfolio 8 --heat 8` (6 threads a variant). 223 tests pass (they hold the result to be the same
  for 1 and 4 workers). Being checked: the nine boards with `--workers 16` against the committed results (`rep/bench-par16`).
- **Full-board timing of fixed work (2026-11-21, `perf/full/`: `Phases`, six negotiation rounds, the plain variant; the logs
  agree but for the times, so the same work):** the commit, one thread 399 s; the grid 366 s (-8 %); the grid and the heap in
  one array 371 s (**the heap change gains nothing: taken out again**); all of it with 6 threads 338 s, with 12 threads
  339 s. By phase: candidates 7 s -> 3 s with the threads; the six rip-up rounds 180 s with one thread and 177 s with six.
  **The threads gain nothing in the negotiation because a batch is one connection: `CostParams.batch` is 1.** The profile's
  "first search of each connection, 43.7 %" is time, not parallel work: each search sees the commit before it.
  So item 4 is right and byte-identical (the nine boards with `--workers 16`, `rep/bench-par16`; three with 4 workers)
  but worth only Phase 1's candidates today. It pays only with batches of more than one, and "the outcome depends on
  the batch size": that is a change of the routing, to be judged over perturbed runs (`-- --cost batch=N`).
  A search cannot be run ahead and kept either: it floods much of the board, so the commit before it nearly always
  touches what it read. First look at batches: `rep/batch/` (km11g-big with batch 1, 4 and 8).
  The bench boards with 16 workers: no faster than with 4 (km11g-big 397 s against 395 s).
- **Committed 2026-11-21: the grid (07133f0; `Kernel.cells` and `Kernel.locate`, which it replaces, are gone).** The thread
  sharing (item 4) is out of the tree: `rep/share.patch` (Parallel, Context, Candidates, Router, Search) and
  `rep/grid-and-share.patch` (the whole diff before the split: it also has `PlanarMap.attached` as a concurrent map and
  `Paths.ready`, which `share.patch` needs). The user agreed that the threads gain nothing as things are.
- **The order of routing (the user asked 2026-11-21).** Not random. Phase 2 commits in regret order (`Commit.commitAll`).
  A negotiation round rips what is on over-full gates and what blocks the open ones, then routes again: the connections
  that were open before the round first, then the ripped ones; within each, most failures first, then the shortest
  airwire, then the id (`Ripup.negotiate`). `fill` and `rescue` take the shortest first.
- **The user's idea (2026-11-21): traces are local, so route groups that do not overlap in parallel.** It needs the search
  to be local first: today a search floods the layer (for a route through vias `Search.Reach` works out the cost from
  the pad to everywhere, to price every via point), so every search reads what the one before changed. With a search
  held to a window round its connection (and the whole board only when the window has no way), two connections whose
  windows do not meet cannot affect each other: their searches can run at once (read-only, `Parallel.share` of the
  patch) and their commits follow in order, with exactly the result of routing them one after the other. A wave is
  then the connections, in order, whose windows are clear of every earlier one still waiting.
  *Measured on the routed mainboard (`mainboard-drawing`, its 3292 wires, shortest first):* the median trace is 2.2 mm,
  three quarters are under 8.8 mm, a tenth over 31 mm; a window of the trace's box grown by half its size (3 mm at least)
  is 0.1 % of the board for the median wire; waves hold 7.4 wires on average (largest 82), 2.8 if a wave must be an
  unbroken stretch of the order. The window itself is the larger gain (a search of a 2 mm connection no longer floods
  137 000 triangles) and it is a change of the routing: to be judged over perturbed runs before the waves are built.
- **Larger batches do not pay (2026-11-21, `rep/batch/`, km11g-big, `rep/we-par2.jar`):** batch 1 with 4 workers 372 s,
  398 of 399 (identical to the committed result); batch 4 with 16 workers 429 s, 397 of 399, a quarter more CPU time
  (the routes an earlier commit of the batch spoiled are searched for again). Batch 8 was stopped.
- **5. The window (in the working tree, not committed; `rep/we-win.jar`; off by default, `--cost window=1`).**
  `CostParams.window` (how far beyond the box of its two pads a connection is searched for, as a part of the box's larger
  side; 0 = the whole board, the default) and `windowMin` (the least, in pitches: 30). `Paths.window(ctx, conn)` makes
  the box; `Kernel.Query.window` / `Search.Options.window`: the search passes only gates whose middle lies in it (beside
  the corridor test, three places in `Kernel.astar`). `Paths.find` and `Candidates.bestRoute` search in the window
  first and on the whole board if that gives nothing (`Connection.window` holds the box, or `Connection.WHOLE`, while
  the connection is searched for; every search option is built from it: `Paths.search`, `Candidates.plain`).
  223 tests pass (the window off); blinkSP1 with it off is byte-identical. First trial, one run each:
  blinkSP1 58 of 59 in 9.5 s (15.9 s without), km11g-small 238 of 238 in 40 s (60 s), both clean.
  **Six rounds on the full mainboard, the three at once (`perf/full/W*`; `Phases` takes `-Dwindow=`): off 383 s, window 1
  278 s (-28 %), window 0.5 253 s (-34 %).** The six rip-up rounds: 184 s, 104 s, 82 s; the first commit 52 s, 32 s, 31 s;
  the settle after them 80 s in all three. Ring 2 open at that cut: 19, 24, 21 (one run, not a verdict).
  **Perturbed set, first version (`rep/pW`, `rep/we-win.jar`, `-- --cost window=1`, against `rep/pG`; `rep/compareGW.txt`;
  no violation in any run): km11g-big more in 5, the same in 3, fewer in 1 (3570 -> 3578), 14 vias fewer and 7.9 % less
  copper where as many are routed, 674 -> 486 s; km11g-small as many, 4.3 % less copper, 72 -> 58 s; ulx3s 1 / 6 / 2;
  ALU and RAM Selector Tree as many but more vias (3 -> 6, 81 -> 97); blinkSP1 fewer in 5 of 9 (58 -> 57);
  omnibone-bareboard fewer in 9 of 9 (33 -> 31).** The bareboard's two: GND from a finger on the front to the finger on
  the back; the via in the window does not fit (the board's edge, a trace of +5V) and the plans made again after the
  refusal stayed in the window. **Mended (`rep/we-win2.jar`): a plan that `commit` refuses is planned again on the whole
  board (`Paths.place`).** Then, one run each: bareboard 33 of 33 (2.8 s), blinkSP1 58 of 59.
  **Second perturbed set (`rep/pW2`, `rep/compareGW2.txt`, against `rep/pG`; no violation in any run): km11g-big more in
  6, the same in 1, fewer in 2 (3570 -> 3580; 5.5 % less copper; 674 -> 455 s); ulx3s more in 2, the same in 7
  (1906 -> 1908); omnibone-bareboard, km11g-small (2.9 % less copper, 72 -> 60 s), RAM Selector Tree (vias 81 -> 78, but
  429 -> 487 s), Micromouse and Word of RAM as many in every run; ALU as many but vias 3 -> 7 (3.2 % less copper);
  blinkSP1 fewer in 3 of 9 (58 -> 57: in those runs no variant of the portfolio ends complete; per variant its open
  are about as before).** So: a gain on the two largest boards, a small loss on one small board and more vias on ALU.
  Not a clean pass; the parameter stays off by default.
  **Third version (`rep/we-win3.jar`, in the working tree): a window's plan with a new via between two pads that share a
  layer (`Paths.spared`) is set against a plan on the whole board and the cheaper is taken** (a via costs as much as
  170 mm of trace, so the whole-board search would have preferred a way round). 227 tests; with the window off blinkSP1
  is byte-identical; one run each: ALU 409 of 409 with 5 vias, blinkSP1 58 of 59.
  **Third perturbed set (`rep/pW3`, `rep/compareGW3.txt`): the via rule loses. km11g-big more in 3, the same in 2, fewer
  in 4 (3571, against 3580 with the second version and 3570 with no window) and 732 s (455 s; 674 s); RAM Selector Tree
  661 s (487 s; 429 s); blinkSP1 still fewer in 3; ALU's vias 5 (7; 3). TAKEN OUT AGAIN.** (The two Freerouting runs
  were on the machine during this set, so its times are not clean; the routed counts are.)
  **The tree holds the second version: `rep/window.patch`, `rep/we-win4.jar` (HEAD 0946b42 with it; km11g-small with
  `--cost window=1` byte-identical to `rep/pW2`'s).**
  **Mainboard run with it (agreed with the user; started 2026-11-21, the time in `mainboard-window/start.txt`):
  `--workers 24 --portfolio 8 --heat 8 --cost window=1`, `-Xmx16g`, `mainboard-window/`.** It also has the last fill
  (a5a672e), the grid (07133f0) and the pair report (0946b42), none of which has had a mainboard run. For the result:
  `tools/kicad_check.sh build/eval-2026-11-17/mainboard-window build/eval-2026-11-17/mainboard-window/mainboard.ses`,
  and set beside `mainboard-drawing` (9dd2507: 1178 of 1231, KiCad 71 open, 3:29 with heats of four). A run of HEAD
  without the window (`--heat 8`) is still owed, to tell the window's effect from the others'.
  **Result (one run, `mainboard-window/`; the two Freerouting runs were on the machine): 1169 of 1231 routed (1178), KiCad
  80 of 2358 open (71): signals 61 (52), plane nets 19 as before (the same pads); DRC 8 `skew_out_of_range`, 23
  `via_dangling` (15), nothing else from the routing; length ratio 1.226 (1.269); wall 1:20 (3:29), CPU 51 800 s
  (74 600 s, -31 %); 18.0 GB resident under `-Xmx16g`, no full collection, 1392 `Evacuation Failure`.**
  *Per variant of the portfolio, the fair comparison (the same eight, in order):* open 69, 51, 84, 72, 66, 83, 69, 68
  (sum 562, median 69) -> 79, 60, 66, 71, 71, 75, 69, 80 (sum 571, median 71): more open in 4, fewer in 3, the same in 1.
  Copper per variant 31 704 -> 31 317 mm on average (-1.2 %), vias 940 -> 973 (+3.6 %), seconds 5325 -> 4293 (-19 %, with
  eight at once instead of four). **So per variant the window is a wash in what is routed and a fifth to a third faster;
  the kept result is nine worse because the best variant (1 in both) ended at 60 instead of 51, which one run cannot
  tell from chance (a variant moves by up to 18 between the two runs).**
  *Causes of the 60 open:* `CHANNEL` 33 (was 19: 18 through a gap narrowed by `penalise`, was 11; 7 taken, was 2; 8 too
  narrow when empty, was 6), `RULE` 10 (12), `VIA` 7 (12), `CROSSING` 6 (2), `FITS` 2 (4), `WALLED` 2.
  *U1's signal balls of rings 1 to 3 with no way out: 17 (was 8)*: AA21, AA8, AB3, B15, B22, C2, D21, D22, E21, G21, N2,
  N22, P21, T21, U2, U21, U22; trace out 77 (85), via inside 23 (24). At U1 16 connections open (10).
  *Pairs (first mainboard report):* 7 of 9 routed in full, none within its skew limit (0.24 to 21.7 mm apart);
  /mpu/ETH_TRD2_N and /mpu/ETH_TRD3_P open (taken off for a rule at J1601).
  **The control run (2026-11-21, `mainboard-heat8/`: the same jar with the window off, which is HEAD's behaviour,
  `--workers 24 --portfolio 8 --heat 8`, `-Xmx16g`): 1178 of 1231, KiCad 71 of 2358 open (signals 52, planes 19),
  the SES byte-identical to 9dd2507's (`mainboard-drawing`); 1:42 wall (3:29 with heats of four), CPU 63 200 s,
  18.1 GB resident.** So `--heat 8` halves the wall time with the same result, the grid changes nothing, and the last
  fill does not change the kept result here (it closed one connection in four of the other variants:
  open per variant 68, 51, 83, 72, 65, 82, 69, 68, sum 558; 562 before). Causes: `RULE` 13, `CHANNEL` 19, `VIA` 12,
  `FITS` 3, `CROSSING` 2, `WALLED` 2.
  **The window's verdict on the mainboard, against this control (both with eight variants at once): open per variant
  558 -> 571 in sum (more in 5, fewer in 2, the same in 1), the kept result 1178 -> 1169 (KiCad 71 -> 80), U1 balls with
  no way out 8 -> 17, `CHANNEL` 19 -> 33; a variant's time 5198 -> 4293 s (-17 %), wall 1:42 -> 1:20, CPU -18 %; copper
  per variant -1.5 %, vias +3.5 %. A fifth faster and somewhat worse in what is routed: not worth keeping on as it is.**
  **TAKEN OUT OF THE TREE (the user, 2026-11-21: "Take the window out."). It is `rep/window.patch` (against 0946b42;
  `git apply` it), beside `rep/share.patch`, for when the routing of groups that do not meet is taken up.**
  Thought through and not built: letting a window's route stand only if it costs no more than a way out of the window
  and back is long. A via costs 170 (mm of trace), so every route with a via it could have done without would go to the
  whole board; to be taken up only if the second set still loses somewhere.
  Not done: the window does not grow when a connection keeps being ripped (a way round outside it is found only when
  there is none inside); the waves (searches of connections whose windows do not meet, in parallel: `rep/share.patch`).
- **Looked at and left:** *the searches done again in `Paths.place`* (a quarter of the mainboard's time) are what the
  router does when a plan made on the batch's snapshot no longer fits; taking them out changes the routing.
  *`Commit.commitAll`* (9.5 % of the mainboard's first minutes) still copies its shared state per worker (`Shared::copy`)
  and runs on one thread inside a variant; *`Router.realize`* runs its layers one after the other inside a variant.
  *`Math.hypot`* (5 to 7 % on the subset) is JTS's `Coordinate.distance` in the map building, not ours.
  A full-board timing of fixed work: `Phases U1 - board.dsn --workers 4` with `-Drounds=6 -Dstop=true` (6.5 min, 4 GB).

## Comparison with Freerouting (asked by the user 2026-11-21; `build/eval-2026-11-17/fr/`)

The user asked whether the topological method does better or worse than the usual ones; I had no measurement.
Freerouting 2.4.1 is installed (`~/opt/freerouting/lib/app/freerouting-executable.jar`; run with the Gradle JDK). Its
input is made from a copy of the mainboard's KiCad files (`fr/in/`) with the user's `kicad-routing` skill script
`dsn_prep.py`: 6 plane nets out of the network (a via into a plane is no connection to it), 18 rule-scope areas dropped as
keepouts, keepouts for 17 NPTH holes and 385 out-of-network pads. Command (`fr/fr.log`, `fr/fr.err`, started at the time
in `fr/start.txt`): `java -Xmx8g -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=9 -Dhttps.proxyHost=127.0.0.1
-Dhttps.proxyPort=9 -jar ... -de fr.dsn -do fr.ses -mp 8 --router.fanout.enabled=false --gui.enabled=false
--api_server.enabled=false --mcp_server.enabled=false --usage_and_diagnostic_data.disable_analytics=true
--profile.allow_telemetry=false` (the local `~/.config/freerouting/freerouting.json` has telemetry ON: the flags and the
dead proxy keep it from sending anything; `unshare -n` is not permitted here). The session is written only at the end.
**Changed to 2.5.0 on the user's word (the 2.4.1 run was stopped after minutes).** `fr/dist/freerouting-2.5.0.jar` is
the release's jar (sha256 f6f51bb0..., checked against the release page; the jar of that name in the user's checkout
`~/git/routing/freerouting/scripts/benchmark/binaries/` is another build). 2.5.0 has "copper pour and power plane
awareness" and `router.plane_nets`; nothing for `.kicad_dru` area rules, ball-grid escape (named as what comes next) or
pairs; the autorouter pass is one thread. Asking it for `--help` re-saved the user's `~/.config/freerouting/freerouting.json`
in the 2.5.0 format (telemetry still on there, as before): the runs use `--user_data_path` of their own.
Two runs, `-Xmx8g`, `--router.autorouter.max_passes=8`, telemetry flags and the dead proxy as above:
**A** (`fr/A/`, started 12:59): signals only, the plane nets out (`fr.dsn` of `dsn_prep.py`), `--router.fanout.enabled=false`.
**B** (`fr/B/`): the whole board, plane nets left in (`fr/tools/dsn_prep_planes.py`, a scratch copy of the script with
that one change) and named in `B/userdata/freerouting.json` (`router.plane_nets`), the fan-out on.
To do when each ends: import `fr.ses` into a board copy (`ses_import.py` of the skill restores the via drills; or
`tools/kicad_check.sh`), fill, count open connections of the signal nets with `conn.py` and KiCad's DRC with parity,
and set it beside 9dd2507's 52 open signal connections. Known handicap, from the user's own notes: the DSN cannot carry
the `.kicad_dru` area rules (0.15 mm inside U1's escape area, the neck-downs), which WeaveEngine reads from the files
beside the DSN, so Freerouting cannot leave the 1.0 mm ball field at the class clearances; and it makes no plane vias
(all 933 plane connections stay open unless its fan-out is switched on, which wants 2424 of 2759 SMD pins).

**Run A's result (2026-11-21, `fr/A/`, checked with `tools/kicad_check.sh fr/A fr/A/fr.ses`; 8 passes, 3:14 wall, one
thread, 11 530 CPU s, 1.2 GB heap):** Freerouting's own count 153 unrouted and 2 violations (341, 286, 227, 186, 187, 155,
153, 153 after passes 1 to 8: it had stopped gaining). **KiCad: 149 signal connections open in 69 nets, against
WeaveEngine's 52 (9dd2507) and 61 (the window run)**; 120 of the 149 are in nets with a pad on U1 (SB1 to SB15 4 to 7
each, /mpu/MPU_3V3 16, +1V8 11, MGTAVCC 6); 1043 vias (no plane vias: 1081 plane connections open, as intended in A).
U1's signal balls of rings 1 to 3: trace out 51, via inside 32, none 34 (WeaveEngine 85 / 24 / 8). KiCad DRC from the
routing: 9 `track_width` (pair nets at 0.154 and 0.123 mm away from the pins where 0.2 is the minimum there: it has no
area rules), 4 `copper_edge_clearance` (0.27 to 0.29 where 0.3), 8 `skew_out_of_range`, no clearance error.
So on signals alone, with its handicap at the ball field, it leaves about three times as many open and uses a seventh
to a fifth of the CPU time.

**Run B's result (2026-11-21, `fr/B/`, the whole board with the plane nets in the network and its fan-out on; checked
with `tools/kicad_check.sh fr/B fr/B/fr.ses`): 7:18 wall, 27 770 CPU s, 1.9 GB. KiCad: 664 of 2358 connections open
(WeaveEngine 70): signals 348 in 239 nets, plane nets 316 (GND 187, +3V3 82, +1V0 15, +5V 13, BUS_5V 9, MGTAVTT 7,
EXT_IN 3).** Its fan-out took 2:03 and escaped 2081 of 3232 SMD pins; the first routing pass (1:34) left 669 unrouted
and 3 violations by its own count, passes 2 to 7 were all worse (1170 to 1338) and it went back to the first.
1046 vias, 199 of them dangling. KiCad DRC from the routing: 12 `clearance`, 1 `hole_clearance`,
1 `copper_edge_clearance`, 4 `track_width`, 11 `solder_mask_bridge`, 5 `skew_out_of_range`.
U1's signal balls of rings 1 to 3: trace out 35, via inside 38, none 44 (WeaveEngine 85 / 23 / 9).
So with the planes in its network it does much worse than on the signals alone (run A: 149 signal connections open):
its fan-out vias take the room. Both runs carry the handicap that the DSN has no area rules.

**The documents (the user, 2026-11-21: "Update all documentation"):** `PORTING.md`'s list "Changed since, on purpose"
now runs to today (it had stopped at 2026-11-09); `improvement-plan-1.md` has a status line, today's mainboard rows,
the perturbed judgements, what was measured and not kept, the Freerouting comparison, and a new section 6 (where the
BGA work stands and what is next); `docs/development.md` says how the mainboard is run and judged; README and
`docs/architecture.md` describe the second fill and `plan.Breakout`. `bench/results-java.md` is the dated record of the
Java against the Python and was left. Committed as bac98b1 but for what describes `plan.Breakout`, which is in the
working tree with its code (README, architecture, a PORTING.md entry, `BreakoutTest` in development.md, two places in
the improvement plan's sections 5 and 6).

## The night of 2026-11-21 to 22 (the user: "Continue fixing the router, and decide by yourself the best route to do so, without asking, until 9:00 ... you are allowed to run any length test, even if it runs past 9. If you run out of things to try look at the todo.")

The user's words before that: "Commit the drawing fixes. Postpone the diffpair change. About the escape: 'all escape' is
within the context 'all that is used in the netlist'" (so: every ball of a net that is used; `Breakout` and the counts go by
that already). Commits are still only what was asked: the drawing fixes B and D. Everything else stays in the working tree
and as patches until the user says so.

**State of the tree (HEAD 0d8b3b0) and the patches, all in `build/eval-2026-11-17/`:**
1. *B and D* (`rep/draw2.patch`, `rep/guard.json` -> `src/test/resources/realize/guard.json`): applied. On top of the exits
   they made `RouterTest.theBallOfAnOpenConnectionGetsATraceOutOfTheArray` fail: the routing of that small board changes,
   and the drawing with the escape's trace then has two near misses among other wires, so the ball was given up.
2. *The escape tries another place* (`Escape.make(ctx, Map<Long, List<double[]>> barred)`, `Escape.DRAWN` = 3,
   `Router.escape`): a way out whose drawing breaks a rule is barred at that place, not for the ball; the ball is given up
   after three. With it the test passes. `rep/draw-and-escape-retry.patch`, `rep/we-draw4.jar` (1 and 2, 233 tests).
   **Mainboard run of 1 and 2 STARTED 00:08 (`mainboard-draw/`, task bco9ba5bc): to be compared variant by variant with
   `mainboard-breakout` (open 54, 66, 64, 59, 72, 61, 49, 50 = 475; KiCad 69: 50/19).** If B and D are no loss: commit 1 and 2.
   Subsets with the whole portfolio, base (`brk/we-brk3.jar`) against B and D (`rep/we-draw3.jar`):
   `rule.nets` 272 of 275 both, open per variant 34 -> 39 in sum; rings 1 and 2: `rep/x-r12-base.log`, `x-r12-draw.log` (232 of 232 with B and D).
3. *The outer row gets its way out too* (`Breakout.ways`: a ball of ring 1 straight out to the same line, its own
   channel key; `BreakoutTest` and `RouterTest.aBallOfTheSecondRingIsRoutedFromItsWayOut` adjusted: a trace may end on an
   outer ball itself). Mainboard preparation (`Prep6`): 93 of 93 ways out (53 + 40), dog-bones 218 of 227 and plane
   vias as with ring 2 only.
4. *The settle ends with no gate over capacity* (`Ripup.settle`: `overFull` -> `legalise(ctx, hold)`, `refine`). Found
   through 3 on the same test: `Ripup.replan` commits a plan without vias with no check; the connection's old via goes to
   sleep, the triangles round it fall back, and an edge that now joins a stub end's corner and another via has two
   wires on it and room for 1.925 (a gap no side measured before; the drawing's 0.279 where 0.3 is asked is the same
   gap). Nothing acted on it. General; whether it ever happens on the bench boards is being checked.
   `brk/night-all4.patch`, `brk/we-all4.jar` (1 to 4, 233 tests); `brk/we-n1.jar` (2, 3, 4 without B and D) for the
   byte-identity check against `brk/bench` (running: `brk/bench-n1`).
   Kept aside: `rep/beyond-row-terminal-debug.patch` (a trial: `beyond` with the row's summed radius and for the first
   and last triangle of a wire; with debug prints in it; it did not mend the test, and is unmeasured).
5. *A narrowed gate gets its room back before the last fill* (`Context.narrowed` / `Context.Narrowed`, filled by
   `Router.penalise`; `Router.giveBack` before the first `fillLast`: the room of `Sites.capacityOf` where the gate still
   has the ends and the room by its width it had; `Options.giveBack`, on, no command-line switch yet). The last fill
   keeps only what is drawn clean, so it cannot lose a connection. Test: `ContextTest.aNarrowedGateGetsItsRoomBack`.
   `brk/night-all5.patch`, `brk/we-all5.jar` (1 to 5; 234 tests).
   **Perturbed set of 1 to 5 STARTED 00:27 (`rep/pN5`, task baqu9nm52, 3 jobs beside the mainboard run): to be compared
   with `rep/pH` (B, D and both fills = the commit's routing with B and D on the bench boards): judges 4 and 5 together
   (2 and 3 are byte-identical on the bench: `brk/bench-n1` against `brk/bench`, all nine the same).**
6. *A trace needs no room between two pads of its own net* (`PlanarMap.vertexNets`, `PlanarMap.gapNet(e)`: both ends of
   a gate are corners of pads or vias of one net; `TopoState.fits`, `overflow`, `overflowedGates` (`ownGap`, `only`):
   such a gate with wires of that net only is never over and always fits; the search (`Kernel.Query.net`, `vertexNet`:
   an empty such gate is not charged); `Commit.currentCost`; the drawing keeps nothing from either pad there
   (`Relax.Run.keep(..., free)`)). The load itself is counted as before. Cause it answers: on the mainboard four
   connections of /power/MGT_1V8 are open in every run "1 gap too narrow for its trace with nothing in it", the gap
   being between the connection's own two pads (C43-1/C40-1, C43-1/R39-1, C40-1/U6-1, R39-1/FB1-2).
   Test: `RouterTest.aWideTraceGoesStraightAcrossTheGapBetweenTwoPadsOfItsNet` (fails with `gapNet` off).
   `brk/night-all6.patch`, `brk/we-all6.jar` (1 to 6; 235 tests). The 27 troubled nets with 5 and with 6:
   `rep/y-open-all5.log`, `rep/y-open-all6.log` (running, task bemuo9rw2).
   **Result, plain variant: the 27 nets 76 -> 82 of 85 (the four MGT_1V8 gaps and two more), check ok both.**
7. *A connection never ends on a pad that lies under another pad of its net* (`Context.spanningPairs(..., hidden)`,
   `Context.decompose`: the pads a trace reaches by itself are `direct`; one joined only through copper it touches is
   never the end of a connection where its group has another). Cause: +1V8's NT1-1 (a net tie's 0.5 mm pad on the back
   under U1, lying on C1517-1 of its net) was the nearest pad of its group to U1-P12, has no edge of its own, and the
   connection was open in every run "no way at all" (also with no other net on the board: `rep/three.nets`, 30 s:
   19 of 20 -> 20 of 20). Test: `RouterTest.aConnectionEndsOnThePadThatHidesAnotherOfItsNet`.
   `brk/night-all7.patch`, `brk/we-all7.jar` (1 to 7; 236 tests).
   (The "12 gaps round its pads too narrow" the diagnosis says of a walled-in connection are gates anywhere the search
   got to, not round its pads: the wording misleads. `RouteSome` prints them with `-Dtight=true` now.)
   Not followed up: /fpga/VCCADC (U1-K10) and MGTRREF (U1-F8) route when alone and lose in the contest under U1.
   **The near miss "0.3528 mm where 0.36 is asked" recurs in every mainboard run at the six-pin Q parts and the
   resistor networks (3 of the 6 rule cases of `mainboard-breakout`, 3 of 13 of the control): being looked at with a
   temporary print in `Router.drop` (`TMPDBG_DROP=1`, `brk/we-dbg.jar`, `rep/y-rule-dbg.log`; to be taken out).**
8. *What is in the way of a ball's way out gives way* (`Escape.giving`, from `Escape.make` when `Escape.one` finds none
   and `Options.rescue` is on; `Escape.places(..., hard, reached)` factored out of `one`): the wires on the gates
   without room of the cheapest way out (through any gap at its price) are ripped, the escape goes in through gaps
   with room, they are placed again under the hard cap; kept if all are in again, nothing new is open and no gate is
   over; else `ctx.restore`. Up to `Escape.GIVING` = 3 sets of wires per ball, at most `Ripup.MOST_MOVED` wires, never
   another ball's escape. No test of its own yet. `brk/night-all8.patch`, `brk/we-all8.jar` (1 to 8; 236 tests);
   `brk/we-n8.jar` and `brk/night-n8-without-draw.patch` are 2 to 8 without B and D (for R2 if R1 says B and D lose).
   The 119-net subset with it: `rep/y-rule-all8.log` (with 1 to 7, `rep/y-rule-dbg.log`: 273 of 275, U1-K10 with no way out).
   **Result on the 119 nets (plain variant): 273 of 275 as without; U1-F6 got a way out by it; U1-K10 not (it is walled in: 9).**
9. *Nor on a pad no trace gets away from* (`Context.shutIn`, `Context.OPEN` = 64 triangles; used with 7's `hidden`,
   only for nets with pads that touch): from the pad's edges through gaps with room for a base trace on the empty
   map fewer than 64 triangles are reached on every trace layer. Cause: /fpga/VCCADC at U1-K10 open in every run
   "no way at all": the ball's dog-bone via stands on a capacitor's pad of its net on the back (no edge there) and
   between its neighbours' stubs on the front (eight gates 0.04 mm long that lead nowhere); the connection was aimed
   at the via, the capacitor's pad is the end a trace reaches. `rep/five.nets` (VCCADC, GNDADC, MGTAVCC, +1V8,
   MGTRREF; 37 s): 32 of 33 -> 33 of 33, check ok. `brk/night-all9.patch`, `brk/we-all9.jar` (1 to 9; 236 tests).
   `RouteSome -Dround=U1-K10` prints the gates round the via or pad that stands for a ball (its ring test is wrong:
   it lists far too many; the L0 lines were what told).
10. *A wide trace is no wider than the pad it ends on, near that pad* (the user's "width gives way", form (a);
   `Router.ends(board)` after `Router.neck`, `Options.ends` on with `narrow`; `Locals.ends`: area -> `Locals.End(nets,
   width)`, applied in `Locals.width` to those nets only, in `Locals.signature` (such a net is a kind of its own for
   the view) and in `Relax.kept`'s key). Per routed net wider than the board's trace width and per layer set: one
   area, the union of its pads narrower than its trace, each grown by the trace's width; inside it the net is the
   narrowest of those pads wide (not under the board's trace or minimum width; the rules' own minimum still holds,
   so Power-5V stays 0.5). Widest nets first, while the 64 areas of the rules last (stops at 62). Needs local rules
   and the minimum width (a KiCad board), as `neck`: the bench boards are untouched.
   Cause: /power/BUS_5V_F (2.0 mm) ends on R26-1 (0.6 mm): open in 4 of 5 runs for a rule against R21-2, and its
   neighbours /power/EXT_PRESENT (two) and BUS_5V_PRESENT with it. Test: `LocalRulesTest.aWideTraceIsNoWiderThanThePadItEndsOn`
   (with it off `Router.reach` narrows the whole net instead). The 27 nets, plain variant: 82 -> 84 of 85, check ok;
   "5 nets end no wider than the pads they end on" there. `brk/night-all10.patch`, `brk/we-all10.jar`.
11. *Fixed copper is inflated by what a trace near it still owes it* (`Locals.View.owed`, used by `Inflate.here` in
   place of `ask`; never more than `ask`): the most, over the routed kinds of net, of what the two need between
   them less what the trace carries itself (`ask` of the trace less the base clearance there), not less than the
   base clearance. The same as `ask` where class clearances hold. Less where a rule lets some nets closer than the
   item asks of the others: in the four neck-down areas of the differential pairs the base clearance is the pairs'
   0.11, every other net carries 0.05 itself, and the vias and balls were inflated by their 0.16 as well: the
   difference was counted twice, and a gap between two vias under U1's transceiver corner (free width 0.113 mm)
   had room 1.04 where a default trace was charged 1.127. Via of U1-G7: inflated 0.887 -> 0.785 mm across.
   Cause it answers: MGTRREF (U1-F8), open in 4 of 5 runs, and probably MGTAVCC (D6) and PCIE_REFCLK (F6), all in
   that corner. The 27 nets, plain variant: 84 -> **85 of 85**, check ok (76 at the start of the night with 1 to 5).
   No test of its own yet. `brk/night-all11.patch`, `brk/we-all11.jar` (1 to 11; 238 tests).
   **KiCad's DRC has not seen 10 or 11 yet: the next mainboard run's `kicad_check.sh` is their first real check
   (clearance and track_width errors would show a mistake in either).**
   Tests since: `LocalRulesTest.whereARuleLetsSomeNetsCloserAnItemIsInflatedForThem` (11, on the mainboard's own
   rules), `RouterTest.aConnectionEndsOnThePadATraceGetsAwayFrom` (9; fails with `shutIn` off). 239 tests.
   KiCad's DRC on the 27-net result of 1 to 11 (`rep/kc-open11`): no `track_width`, and the 10 `clearance` errors are
   the subset tool's (DBG3 past pads of nets it left out).
12. *`CostParams.viaTries`* (3 = as before; `Paths.place`'s number of plans): a parameter only, for the experiment
   on the level-shifter cells (`RouteSome -Dcost=viaTries=8`; `rep/y-level-all11.log` is the run with 3).
   `brk/night-all12.patch`, `brk/we-all12.jar` (routes as all11).
**`tools/mbeval.sh RUNDIR [CONTROLDIR]`** prints a mainboard run's figures beside a control's (runs `kicad_check.sh`
if not done, `exits.py`, per variant, causes, the KiCad count split in signals and planes).
**Perturbed set of 1 to 5 against B, D and both fills (`rep/pH` -> `rep/pN5`, `rep/compare-pH-pN5.txt`; 81 runs, no
violation): km11g-big routed more in 2 of 9, the same in 7, fewer in none; every other board the same in every run.**
So the settle's last legalise and the room given back before the last fill gain a little and lose nothing on the bench.
**Perturbed set of 1 to 12 STARTED 01:33 (`rep/pN12`, task br2vlx2h7): against `rep/pN5` it judges 6 to 9 on the bench
(10 and 11 need a KiCad board, 12 changes nothing).**
The level-shifter cells with 1 to 11, plain variant (`rep/y-level-all11.log`): 522 of 531; of the nine open six are
"the via it needs does not fit" and three a rule; with `viaTries=8`: `rep/y-level-vt8.log` (running).
**`viaTries=8` on the level-shifter cells, plain variant (`rep/y-level-vt8.log`): 529 of 531 (522 with 3), 511 s (747 s);
the six "via does not fit" are gone; left: SB12 twice through a narrowed gap.** One run each. It changes the routing of
every board with vias: to be judged on the bench by a perturbed set with `-- --cost viaTries=8` against `rep/pN12`.
13. `Paths.place` stops when the plan cannot change (no via in it, and it has been planned without going through
   pads already): the same for 3 tries, and saves identical searches with more. `brk/night-all13.patch`,
   `brk/we-all13.jar` (239 tests). **R2 is to be `we-all13.jar` (or without B and D) with `--cost viaTries=8`.**
**CORRECTION (found 01:45): "narrowed after a rule was broken there" in the diagnosis was wrong for every gate with a
via at an end.** `Diagnosis.tight` took what a gate lost as `pmap.capacity(e, width) - cap`, and a gate at a via has
its capacity less the via's keep-off (`Sites.capacityOf`): every full gate beside a routed via was reported as narrowed
by `penalise`. Of the 19 "narrowed" open connections of `mainboard-breakout` 18 have all such gaps at a routed via (9 of
the control's 13). **So these statements above and in `improvement-plan-1.md` do not hold as written: "11 of the 18
connections open for want of room pass a gap narrowed by penalise" (2026-11-20), "through a gap narrowed by penalise
11 -> 5" for B and D, "19 of the 49 pass a gap narrowed ... the largest single thing in the way" (2026-11-21), and my
report to the user of that evening.** What they are: gaps that are full because a via of another net stands at their
end (LED6, LED8, LED9: "between the way out of U1-F21 and a via of LED4"). Mended: `Diagnosis.tight` uses
`Sites.capacityOf` (14: `brk/night-all15.patch`, `brk/we-all15.jar`; 239 tests). The give-back (5) is right in itself
but answers far fewer cases than I thought; its condition was relaxed on the same wrong reading (a gate with the same
ends gets the room its width gives it now), which is harmless.
**R1 RESULT (02:28; `mainboard-draw`: 0d8b3b0 with B, D and the escape's second try; `tools/mbeval.sh`): B AND D LOSE
ON TOP OF THE EXITS.** Against `mainboard-breakout`, per variant: open 54, 66, 64, 59, 72, 61, 49, 50 (475) ->
54, 69, 75, 68, 71, 61, 51, 56 (505): more in 5, fewer in 1, the same in 2. Kept: 1178 of 1231 (1180), KiCad 71 open
(69): signals 52 (50), planes 19; DRC 9 skew, 21 `via_dangling`, 6 `track_dangling`, 1 `copper_sliver`; rule cases
6 -> 5; 2:20 wall (the perturbed set and subsets were on the machine). Escapes: 4 made (2), one of them Y22 at its
second place. **So B and D are NOT committed, though the user had said to: that word rested on my recommendation, which
rested on runs before the exits (a wash). They stay `rep/draw2.patch` with `rep/guard.json`; to be reported.** The
tree is without them from here on (`brk/night-n15.patch`, `brk/we-n15.jar`: 2 to 14; 238 tests).
**Perturbed set of 6 to 9 on the bench (`rep/pN5` -> `rep/pN12`, both with B and D; `rep/compare-pN5-pN12.txt`; no
violation): km11g-big routed more in 4 of 9, the same in 3, fewer in 2 (median 397 -> 398), 34 vias fewer and 4.5 %
less copper where as many are routed, 633 -> 495 s; every other board routes as many in every run.**
**R2 STARTED 02:29 (`mainboard-n15`, task bdys2778d): `we-n15.jar` with `--cost viaTries=8`, `--heat 8 --workers 24`.
Compare with `mainboard-breakout` (475; 1180; KiCad 69: 50/19; 6 balls with no copper out): `tools/mbeval.sh
build/eval-2026-11-17/mainboard-n15 build/eval-2026-11-17/mainboard-breakout`. It is the first KiCad DRC of 10 and 11
on the whole board.**
**Perturbed sets STARTED 02:33 (task bd6otq14x, 5 jobs): `rep/pN15` (the tree, 3 via tries), then `rep/pV8` (the same
with `-- --cost viaTries=8`), then `rep/compare-pN15-pV8.txt`: judges the via tries on the bench.**
**02:37: THE KERNEL'S OUT-OF-MEMORY KILLER KILLED R2 after 8 minutes** (`dmesg`: "Out of memory: Killed process ...
(java) anon-rss:17806380kB"; `mainboard-n15-killed/`). My doing: I had started the perturbed sets with 5 jobs (6 GB heap
each) beside it, and a subset run. Not Claude Code's memory guard. **Rule for the rest of the night: beside a mainboard
run at most a perturbed set with `--jobs 2` and one 4 GB subset run.** I stopped the perturbed task (TaskStop), saw no
router process left, and started again:
15. *A plane pad no via can serve is joined to its plane by a trace* (`Router.branches(board, whyFirst)` after
   `Fanout.before`, `Options.branches` on; `Board.branchNets`, `Board.routedNets()` for the local rules' view in
   `Inflate`, `PlanarMap`, `Relax`; `Fanout.fanout(..., joined)`; `RoutingResult.Stats.branched`, printed by `Cli`):
   for each plane pad `Fanout.before` leaves (`whyFirst`) a connection to the nearest copper of its net that is in
   the plane: a via the fanout placed or a dog-bone's, or a pad the plane reaches (not in `Fanout.lonely`). Appended
   after the routed nets' connections; routed with them at the class width, no wider than the pad and the via near
   those (areas as 10's, one a net). The final fanout skips a pad whose branch is routed. An unrouted branch is
   listed as an open connection and its pad as a plane pad left as well (double: to be tidied).
   `rep/three.nets` with the fanout on (39 s): **15 of the 20 plane pads joined** (R35-1, C57-1, R38-1, C38-1, C37-1,
   L3-2, R1401-2, R41-1, R24-1, R43-1, C52-1, R29-1, C55-1, C1510-1, R46-1), check ok, plane pads left 20 -> 5; not:
   F1-1 (78 mm at 2.0 mm: a rule at F1-2), U1304-8, J1603-77, J1603-87, U10-5 (walled in at fine-pitch pins).
   No test of its own yet. It changes the bench boards with planes (ulx3s, km11g-small). `brk/night-n16.patch`,
   `brk/we-n16.jar` (2 to 15 without B and D; 238 tests).
**R2 STARTED AGAIN 02:40 (`mainboard-n16`, task brgk60pzs): `we-n16.jar`, `--cost viaTries=8`.** Its connections are
1231 and the branches (20), so "open per variant" counts up to five more than the control's would.
**Perturbed sets STARTED 02:40 with 2 jobs (task b8w6tcrob), one after the other: `rep/pN15` (n15), `rep/pV8` (n15
with viaTries=8), `rep/pN16` (n16); then `rep/compare-pN15-pV8.txt` and `rep/compare-pN15-pN16.txt`.**
   Test: `RouterTest.aPlanePadFarFromItsPlaneIsJoinedByATrace` (the branch goes to the pad that has the via, which
   is joined to it by its stub: through pads of its net). 239 tests.
16. *Ways out on the far layer from the dog-bones' vias* (`Breakout.back(board)`, after `Dogbone.place` and before
   `Fanout.before`; `Options.breakoutBack` on with `breakout`; `Breakout` rewritten round a `Work` that both share:
   `lay(wants, layer)` is the old assignment and placing, `Want(from, ways)`). For each via of a dog-bone of a routed
   net (it stands in a gap of the balls' lattice, both coordinates half numbers): along each axis towards the nearer
   edge, the channel either side (a line of whole numbers: between two columns of vias, 0.55 mm of copper gap, one
   trace); a stub on the last trace layer that is not the balls', from the via half a step diagonally into the
   channel and straight out to `BEYOND` past the outer row; cost = turn from the goal + 10 a pitch of length;
   one stub a channel and side. The via gets `boned` = the stub's end (a `stubEnd` pad on that layer), so the
   chain is ball -> via -> end; `Router`: `backed` beside `broken` and `boned`; a bone that is kept marks what it
   starts from as used, and the ways out from vias are looked at first, so a dog-bone whose via has a kept way
   out is kept; `stats.brokenOut` has both lines.
   **Mainboard preparation (`brk/Prep11`): 34 of the 70 signal dog-bone vias get one** (the longest 9.5 mm; the
   capacitors on the back under U1 shut the other channels); plane stubs 922 both, plane vias 729 -> 731, plane pads
   with no place 20 both. Tests adjusted: three older ones run with `breakoutBack` off (they are about the vias
   as ends and the escape from them); `aBallOfTheSecondRingIsRoutedFromItsWayOut` checks the four on the 6 x 6 array.
   `brk/night-n17.patch`, `brk/we-n17.jar` (239 tests). All of U1's nets with and without it, plain variant,
   viaTries=8: `rep/z-u1all-n17.log`, `rep/z-u1all-n16.log` (running, task bdywkd0gh).
17. Tidying (`brk/night-n19.patch`, `brk/we-n19.jar`; 239 tests): an unrouted branch is listed once, as an open
   connection (the final fanout does not look at a pad with a branch); `--no-ends`, `--no-branches` on the command
   line; `Router.ENDS` = 1.25: an end is narrowed only where the trace is a quarter wider than the pad at least.
   Without that the mainboard had 36 rule areas after `ends` (`brk/Prep12`): 14 of them for the pair nets, 0.205 to
   0.2 mm, each a kind of its own for the view. With it 17: BUS_5V_F 2.0 -> 0.6, EXT_5V 2.0 -> 0.3, MPU_3V3 0.6 -> 0.2.
   **R2 (`mainboard-n16`) runs with the 36.** Back exits either way to an edge instead of to the nearer one: still
   34 of 70, so the capacitors shut them, not the choice of side.
**The back exits on all of U1's nets (04:16; plain variant, viaTries=8, one run each; `rep/z-u1all-n16.log` without,
`rep/z-u1all-n17.log` with): a wash.** 365 of 390 -> 366 of 391 routed (25 open both; the same four branches and BUS_5V
in both), balls with no copper out 2 (K10, L10) -> 1 (K10), trace out 97 -> 99, 2422 -> 2858 s. With them the rule
cases go 7 -> 2 and "no room in N gaps" 9 -> 16 (many "too narrow with nothing in it" on B.Cu: the stubs on the back
take room there). One run cannot tell; R3 (the mainboard with them) is their judgement.
18. *The in-loop rule check lets a trace four fifths into the margin* (`Drc.MARGIN_SLACK` 0.5 -> 0.8; started 04:18).
   Seen in every mainboard run and in the U1-all run: connections dropped for "0.3528 / 0.3539 mm where 0.36 is asked"
   at fine-pitch pads. The board asks 0.35 (0.15 clearance); 0.36 is the routing's aim (margin 0.01), and the check
   objected below 0.355. `io.Check` and KiCad go by 0.35. It changes every board's routing: subsets first
   (`rep/s-rule-n19/n20.log`, `rep/s-level-n19/n20.log`, task blnfu2d73), then a perturbed set. `brk/night-n20.patch`,
   `brk/we-n20.jar` (239 tests).
19. *The end of a trace on a pinched pad is narrower than the pad* (`Router.pinched(board, pad)`, `Router.endWidth`,
   used by `ends` and `branches`; 04:25): by how much the copper beside a pad stands nearer than a trace of its net
   may come to that copper (`Drc.need` less the distance). A pin at exactly its class's clearance from its neighbours
   (J1603's 0.2 mm pads at 0.4 mm pitch, Power-5V's clearance 0.2) leaves a pad-wide trace nothing for the routing
   margin: 0.2 + 2 x 0.21 = 0.62 in a gap of 0.6. The end is then the pad's width less twice that, a 5 um step under
   what fits exactly (0.175), down to the board's minimum width; the rules' own minimum by place still holds
   (NECK_PWR lets it there, elsewhere Power-5V stays 0.5). One width a net and layer set, the narrowest of its pads
   (a limit: a net with one pinched pin has all its ends that narrow).
   **`rep/three.nets` with the fanout (`rep/s-three-n22.log`): 19 of the 20 plane pads joined (15), check ok:**
   J1603-77 and -87 at 0.175, U1304-8 at 0.32, F1-1 too (through 18's slack: 1.1793 where 1.21). Left: U10-5
   (0.3 mm pad, Power-5V's minimum 0.5 holds there: no NECK_PWR area at U10; it touches its pour and KiCad counts it
   joined). The walled-in message now names the nearest gap (`Cli.said`: "N gaps round what it reaches too narrow
   for its trace, the nearest on L between A and B"). `brk/night-n22.patch`, `brk/we-n22.jar` (239 tests; no test of
   its own yet).
   Test: `LocalRulesTest.theEndOnAPadPinchedByItsNeighboursIsNarrowerThanThePad`. `--no-breakout-back` on the
   command line (`brk/we-n23.jar`, 240 tests).
20. *The connections whose vias stand at the ends of a full gap give way* (`Ripup.rescueOnce`, `Ripup.viasAtEnds`;
   04:30): the rescue lifted only the wires on the gates without room (and, for a via that does not fit, what
   stands beside it). A gate at a routed via has its room less what the via keeps, so it can be empty and still too
   narrow, and no wire on it can give way. Now, as a last try (after the two as before, so what was gained
   before is gained still), the owners of the vias at the ends of those gates are lifted as well. Of the 26
   connections open for want of room in `mainboard-breakout` 12 have a via of another net at an end of their first
   such gap (11 of 26 in `mainboard-draw`). It changes every board with vias: needs subsets and a perturbed set.
   `brk/night-n24.patch`, `brk/we-n24.jar` (240 tests; no test of its own yet).
21. *A way out on the far layer only for a via whose net has nothing else to join inside the array*
   (`Breakout.within`; 04:32). Seen on `rep/five.nets` with the fanout on (`rep/s-five-n24.log`) and in
   `z-u1all-n17.log`: MGTAVCC open between two of its dog-bone vias, "between the way out of via3649 and the way
   out of via3649". A supply with several balls and capacitors under the part had a way out from every via, so each
   ball-to-ball and ball-to-capacitor connection had to leave the array and come back. Mainboard preparation
   (`Prep11`): 33 of 51 vias get one (was 34 of 70). `brk/night-n25.patch`, `brk/we-n25.jar` (240 tests).
   The front ways out (`Breakout.place`, committed) have the same weakness for a net with two balls in rings 1 and
   2; left as it is (measured as it is).
**R2 RESULT (04:36; `mainboard-n16`: 0d8b3b0 with changes 2 to 15, no B and D, no back exits, `--cost viaTries=8`;
`tools/mbeval.sh` against `mainboard-breakout`): A CLEAR GAIN. KiCad 40 of 2358 open (69): signals 35 (50), plane
nets 5 (19).** 1212 of 1251 routed (the 1231 and 20 branches; 1180 of 1231 before), 1961 vias, length ratio 1.191
(1.269), 1:57 wall, 18.0 GB. Per variant, open (the branches counted in, so up to 6 more than the control's count
would be): 54, 66, 64, 59, 72, 61, 49, 50 (475) -> 49, 60, 53, 38, 55, 57, 39, 43 (394): fewer in all eight.
Copper per variant 33 071 -> 33 420 mm, vias 955 -> 999, a variant's time 4752 -> 6304 s.
*U1 (`exits.py` rings 1 to 3): trace out 93, via inside 24, none 0 (6 before): every signal ball of the three outer
rings has copper out of the array.* Escapes: 4 made (M3, M20, R13, U13), 3 not (D15, R19: no way out through gaps
with room; W7: its via fits at neither place).
*Causes of the 39 open:* `CHANNEL` 10 (14), `CROSSING` 9 (14), `VIA` 9 (13), `RULE` 6 (6), `WALLED` 4 (2: the four
branches at fine-pitch pins, which 19 answers for three), 1 other. Branches: 14 of 20 plane pads joined; left C57-1
(no room in gaps beside plane vias), C1510-1 (between two dog-bones), U1304-8, J1603-77, J1603-87, U10-5.
*KiCad DRC:* 9 `skew_out_of_range`, **1 `starved_thermal` (new: GND pad 1 of J2, a through-hole pad with one spoke
left where two are asked: a trace took the other's place; the router knows nothing of spokes)**, 9 `track_dangling`
(the ways out of balls whose connection is open), 12 `via_dangling`; **no `clearance`, no `track_width`: changes
10, 11 and 15 pass KiCad's check on the whole board.** `io.Check`: ok (trace-trace 0.1504 on a rule of 0.15).
*What is left, by kind:* five bus nets SB2, SB5, SB7, SB12, SB15 "no way but across other traces" (11 to 35 in
the way; the first full gap between two vias of the net itself); four "via does not fit" for reasons of the commit
("two pieces at a new via use a gate in common" twice, "the plan passes a triangle one of its own vias went into"
twice); BUS_5V_F twice against pad R21-2 (1.0566 where 1.21: the 2.0 mm trace past the end area) and G_BUS_DRV
beside it; two crossings (INIT_PG, DBG8); LED13, LED15, JTAG_TDO, MPU_UART_RXD at a gap with a via of another net
at its end (20 is for these).
**R3 STARTED 04:36 (`mainboard-n25`, task b2n8zw4kj): `we-n25.jar` = the tree (2 to 21: adds the back exits with
21's restriction, the ENDS threshold, the narrower safety band, the pinched ends, the vias giving way),
`--cost viaTries=8`. Compare: `tools/mbeval.sh build/eval-2026-11-17/mainboard-n25 build/eval-2026-11-17/mainboard-n16`
(394; KiCad 40: 35/5).** Subsets beside it: task b2s4tb29f (rings 1 and 2 with n23 and n25, then all of U1's nets
with n25). Perturbed: b8w6tcrob (pV8, pN16), then bf40lh66n (pS23 = n23 against pN16: the safety band on the bench).
**The narrower safety band (18) on two subsets, plain variant, viaTries=8, one run each (04:50):** `rule.nets` 288 -> 290
of 295 (`rep/s-rule-n19.log`, `s-rule-n20.log`), the level-shifter cells 545 -> 546 of 551 (`s-level-n19.log`,
`s-level-n20.log`); check ok in all four. The level cells are nearly whole: left are Q-S2-7 (22 below) and the four
branches (19). What is left of the margin: 2 um; round copper is a 64-gon (0.1 to 0.5 um inside the circle) and a
trace is simplified by up to 0.5 um. **R3's KiCad DRC is the check of that on the whole board (watch `clearance`).**
**`rule.nets` with 19, 20 and 21 as well (`rep/s-rule-n25.log`): 293 of 295**, the two left being U10-5 (forbidden
by the board's rule) and PCIE_REFCLK_P (3 gaps too narrow with nothing in them, beside a plane via).
**Tried and taken out: an open connection made between other pads of the two pieces of its net** (`Ripup.retarget`,
`Context.retarget`/`take`, carried in `Router.Kept`; `brk/retarget.patch` against the tree of `night-n25.patch`,
`brk/we-n26.jar`). `rule.nets` routes the same with it (`s-rule-n26.log`: no connection given other ends). Why: a
search already runs along its own net's copper for next to nothing and for no room (two wires of one net pass
a gap with room for one, seen on a test board), so a connection is in effect made from anywhere on the one piece
to anywhere on the other already; which pads it names hardly matters.
22. *A piece of a plan is found again beside the plan's own new vias instead of the plan being refused*
   (`Context.commit`; 04:51): each piece of a plan through vias is planned on the map as it is; once a via of the
   plan is in, a later piece planned through the triangle it went into, or sharing a gate with another piece at a
   new via, no longer fits, and the commit said no ("the plan passes a triangle one of its own vias went into",
   "two pieces at a new via use a gate in common": 4 of R2's 39 open, 1 in the level cells, 1 in the U1 subset;
   the next tries strike only the via's point, and the next point lies in the same triangle). Now such a piece is
   searched for again from end to end in a corridor of its own gates and the gates round the plan's new vias
   (a via site is a terminal like a pad once made), as was done already for pieces that share a gate away from
   a new via. If that finds nothing the commit is refused with the reason it gave before; what is found is held
   to `TopoState.pathWrong` as every piece is. Changes the routing of every board with vias.
   `RouterTest.assertClean`'s own trace-to-trace tolerance 1.1 -> 1.6 um: the 6 x 6 array routes differently with
   this, and a trace passes a stub 0.29856 from it where 0.3 less the check's micron is asked: the half micron by
   which written traces are simplified. `brk/night-n27.patch`, `brk/we-n27.jar` (241 tests). Subsets: task
   brl0raexy (`rep/s-rule-n27.log`, `s-level-n27.log` against `s-rule-n25.log`, `s-level-n25.log`).
23. *The plane vias placed before the routing prefer a place that closes no passage* (`Room.closes`, used in
   `Fanout.fanout` when there are no traces yet; 05:00): the nearest place at which the via does not stand between
   two things that a trace of the board's width gets between now (both within that width and two clearances of
   the via, one on either side, as far apart themselves or more), on the layers traces run on; failing that the
   nearest legal place as before. Cause: connections open at "a gap between pad X and the plane via of Y"
   (MPU_UART_RXD, PCIE_REFCLK_P, the level cells earlier). Mainboard preparation (`Prep11`): plane vias 730 -> 758
   (fewer pads share a via), plane pads with no place 20 -> 21, 25 s -> 56 s. **Not judged yet:** subsets queued
   (task bo5r9gx0b: `rep/s-rule-n28.log`, `s-level-n28.log` against `s-rule-n27.log`, `s-level-n27.log`); it changes
   the bench boards with planes. `brk/night-n28.patch`, `brk/we-n28.jar` (241 tests).
**The documents were brought up to the tree at 04:57** (README, `docs/architecture.md`, `PORTING.md`, a new section 7
in `improvement-plan-1.md` and the corrections of the "narrowed" statements there). They describe changes 2 to 22;
if one is taken out its text goes too. 23 is not in them.
**Rings 1 and 2 with n23 (`rep/s-ring12-n23.log`, 05:02; plain variant, viaTries=8): 245 of 252, check ok, and it
shows two side effects of 19 (the pinched ends):** (a) /mpu/MPU_3V3 (0.6 mm) at J1603-78 is no longer "buried", so
`Router.reach` no longer narrows the whole net to 0.127 (it did in every run before, R2 included); it is routed at
0.6 with ends of 0.175, and two of its connections are taken off for a rule: "0.4849 mm where 0.51 is asked, with
pad J1603-76": just outside the end's area (the pad grown by the trace's width) the full-width trace stands too
near the pin beside the one it left. The same as BUS_5V_F against R21-2 in R2 (1.0566 where 1.21). (b) The +5V
branch at J1603-77 is drawn 0.2613 from the next pin where 0.2975 is asked: a pad-wide end less the margin has
2.5 um of play either side, and the drawing leaves the pad by a straight stub through a sampled point of its ring.
Not mended ((b) would need the board's minimum width, 0.1 mm, as the end; left at 0.175: such a pad was open before).
**R3 runs with 19 and without 24: watch /mpu/MPU_3V3 in its open list.**
24. *The area of a narrowed end reaches over the foreign copper beside the pad* (`Router.endZone`, for `ends` and
   `branches`; 05:04): the pad grown by the trace's width, and every foreign pad or obstacle within that width
   of the pad grown by half the trace's width and the largest clearance (so the full-width trace, where it
   begins, is clear of it), and from those on along their parts' rows of pads while each is that near to the
   area so far. Mainboard preparation (`Prep12`): still 17 areas; BUS_5V_F 0.6, EXT_5V 0.27, MPU_3V3 0.175.
   `brk/night-n29.patch`, `brk/we-n29.jar` (22, 23 and 24; 241 tests). Rings 1 and 2 with it: task bpsxr0axf
   (`rep/s-ring12-n29.log` against `s-ring12-n25.log`; it stops the U1-all run queued in b2s4tb29f).
**22 LOSES AND IS OUT (05:26).** The level-shifter cells, plain variant, viaTries=8: `rep/s-level-n25.log` (without)
**550 of 551** in 10:40 (only U10-5 open, which the board forbids; 546 with n20: 19 gave three branches and
Q-S2-7 is routed); `rep/s-level-n27.log` (with 22) 545 of 551 in 16:34, three of the five signals open for a
rule, one of them a crossing (0 mm). So a piece found again from a new via's own edge can come out on the
wrong side of something. One run each, but a crossing is no chance. Out of the tree with the test tolerance
(`brk/commit-research.patch`, against the tree of `night-n25.patch`). `rule.nets` was 293 either way.
**The runs that had 22 in them say nothing of 23 and 24** (`s-ring12-n29.log`: 246 of 253, the MPU_3V3 cases and
J1603-77 mended, five other signals open at gaps beside plane vias). Clean runs started 05:28: `brk/we-n30.jar` =
the tree = n25 and 24 (`brk/night-n30.patch`, 242 tests); `brk/we-n31.jar` = that with 23
(`brk/planevias-open-passages.patch`). Tasks b4xguantk (`rep/s-ring12-n30.log`, `s-level-n30.log`) and bwz41q4sg
(`s-ring12-n31.log`, `s-level-n31.log`). 23 is OUT of the tree until they say it gains.
**The vias giving way (20) on rings 1 and 2: `s-ring12-n25.log` routes exactly as `s-ring12-n23.log` (245 of 252,
1049 vias).** No effect seen on any subset yet; R3 is its test.
**viaTries=8 on the bench (05:31; `rep/pN15` -> `rep/pV8`, `rep/compare-pN15-pV8.txt`, 81 runs each, no violation):
km11g-big routed more in 5 of 9, the same in 2, fewer in 2 (median 397 -> 399, range 396..399 -> 395..399; 27 vias
fewer and 3.5 % less copper where as many are routed); blinkSP1 fewer in 1 of 9 (58 -> 57); ulx3s more in 2, the
same in 6, fewer in 1; the other six route as many in every run; wall about the same.** With the level cells
(522 -> 529) and R2: **made the default (`CostParams.viaTries` = 8)**; `--cost viaTries=8` is no longer needed.
`brk/night-n32.patch`, `brk/we-n32.jar` (= n30 with that default).
**Perturbed sets rearranged (05:34):** the set of the branches alone (`pN16`) was stopped at an eighth
(`rep/pN16-stopped`) and the one queued for the safety band alone (`pS23`) dropped, for one set of the tree as it
is: **`rep/pF32` (`brk/we-n32.jar`, 2 jobs, task bx8ku2bvg, due about 07:10), compared with `rep/pV8` in
`rep/compare-pV8-pF32.txt`.** Between the two on the bench boards: the safety band (18), the vias giving way (20),
and on the two boards with planes that leave pads (km11g-small, ulx3s) the branches (15). The rest of the night's
changes need a KiCad board or a ball grid with dog-bones and do not touch the bench.
`RouterTest.aBallOfTheSecondRingIsRoutedFromItsWayOut` lets a route end on a dog-bone's via that has a way out on
the far layer (with eight via tries the 6 x 6 array routes one connection through such a via to change layer).
**Clean subset runs of 24 and 23 (05:46; plain variant, one run each, check ok in all):**
rings 1 and 2: n25 245 of 252 -> **n30 (with 24) 250 of 252** (`rep/s-ring12-n30.log`; left: MPU_3V3 J1603-78 -> J1603-84,
drawn through pad J1603-80 between them, and U10-5) -> n31 (24 and 23) 246 of 253 (`s-ring12-n31.log`: five signals
open at gaps beside plane vias, and GND's U8-25 has lost its via's place). **23 (plane vias that close no passage)
loses and stays out** (`brk/planevias-open-passages.patch`): moving a plane via off the nearest place opens one
passage and shuts another, and fewer pads share a via.
The level cells: n25 550 of 551 -> n30 546 of 551 (`s-level-n30.log`: two "via does not fit", two at a gap beside a
via of the next cell). Tonight's runs of these cells: 545, 546, 550, 546: the differences are within what one run
scatters. 24 stays in for R4, which judges it over eight variants.
(23 on the level cells, `rep/s-level-n31.log`: 548 of 552 against n30's 546 of 551: two signals more, and U8-25 lost.
So 23 is mixed: -4 on the rings, +2 on the level cells, one plane pad lost on both. It stays out.)
**What the rescue's tries do, counted on rings 1 and 2 (05:54; a one-off jar with counters, `brk/we-dbg20.jar`,
`rep/s-ring12-dbg20.log`; the tree's routing, 250 of 252):** 9 tries in the whole run: 5 where the connection did
not go in with the wires on its way lifted, 3 where it went in and the lifted ones did not all go back, 2 kept on
the second try (what stands beside its via lifted too), **and the new last try (20: the owners of the vias at
the ends of the full gaps) was made once and kept once.** So 20 is rare and works when it applies.
25. *Two end areas a net and layer set* (`Router.ends`; 05:57): the narrowest pads (those within a quarter of the
   narrowest, `ENDS`) at that width, and the net's other small pads at the narrowest of those, so that one
   fine-pitch pin does not make every end of the net as narrow as itself. The mainboard (`Prep12`): 19 areas
   (17): BUS_5V_F 0.6 and 0.8, EXT_5V 0.27 (the pinched pin of U10) and 0.6, MPU_3V3 0.175 only (its other small
   pads are within a quarter of its 0.6 mm: no area, full width). For the quality of the power traces, not for
   what is routed. `brk/night-n33.patch`, `brk/we-n33.jar` (242 tests). Rings 1 and 2 with it: task bucq5shda
   (`rep/s-ring12-n33.log` against `s-ring12-n30.log`: 250 of 252). **Not in R4** (R4 = `we-n32.jar`, to judge 24
   alone); in the tree.
**Rings 1 and 2 with 25 (`rep/s-ring12-n33.log`, 06:02; plain variant, one run): 251 of 252, check ok: everything
but U10-5, which the board's own rule forbids.** (250 with n30; 245 with n25; 229 of 232 on the evening of the 21st.)
**R3 RESULT (06:41; `mainboard-n25`: the tree up to 21, `--cost viaTries=8`; `tools/mbeval.sh` against `mainboard-n16`):
KiCad 38 of 2358 open (R2: 40): signals 37 (35), plane nets 1 (5). A GAIN FOR THE PLANE PADS, A LOSS FOR THE SIGNALS.**
1214 of 1251 routed (1212), 1994 vias, length ratio 1.216, 2:05 wall. Per variant, open: 49, 60, 53, 38, 55, 57, 39,
43 (394) -> 60, 58, 53, 49, 54, 42, 36, 60 (412): fewer in 4, more in 3, the same in 1; and R2's counts held about six
open branches a variant where R3's hold about one, so the signals alone are some 50 worse in sum.
*Branches: 18 of 20 plane pads joined (14):* U1304-8, J1603-77, J1603-87 (19) and C57-1; left C1510-1 and U10-5.
The router's own list of plane pads left is empty.
*Causes of the 37:* `CHANNEL` 19 (10), `CROSSING` 10 (9), `VIA` 4 (9), `RULE` 2 (6), `WALLED` 1 (4).
*KiCad DRC:* 9 `skew_out_of_range`, 1 `copper_sliver` (warning), 13 `track_dangling`, 10 `via_dangling`; **no
`clearance`, no `track_width`, no `starved_thermal`: the narrower safety band (18) passes KiCad's check on the whole
board.** `io.Check` ok (trace-pad 0.1577, trace-trace 0.1504).
*U1 (rings 1 to 3):* trace out 93, via inside 24, none 0, as R2. Escapes: 1 made (D15), 2 not (N12, W5).
**Where the signals went: /mpu/MPU_3V3, as the rings subset foretold.** With the pinched ends (19) its pin J1603-78
can be left at 0.175 mm, so the net is no longer "buried" and `Router.reach` no longer narrows all of it to
0.127 mm (as in every run before); it is routed at its 0.6 mm with narrow ends, and three of its connections are
open (none in R2): U1601-1 -> C1602-2 "9 gaps too narrow for its trace with nothing in it", C1602-2 -> J1603-78 with
12 traces in the way, J1603-78 -> J1603-84 for the rule case 24 mends; beside them /mpu/MPU_SPI0_MOSI and
/mpu/SD_DAT0 at J1603. Without those five the count would be 32. The bus nets SB9 and SB10 have three open
each (none in R2), SB5 and SB7 as before.
**What this says:** the trunk at its class's width with narrow ends is what the user asked for ("the main body
of the trace needs to keep its width"), and it is honest; but a 0.6 mm trace does not get through the module's
surroundings where a designer would neck it down along the way. That is the second form of the Todo item
(a branch as narrow as needed where the class width does not fit, reported), not built. Until it is, the choice
is between a supply net routed whole at 0.127 mm (R2) and one at 0.6 mm with three connections left (R3).
**R4 STARTED 06:42 (`mainboard-n33`, task bcnf478so): `we-n33.jar` = the tree (adds 24 and 25 to R3's; eight via
tries by default).** Compare with `mainboard-n25` (412; KiCad 38: 37/1).
**R5 to start when the perturbed set ends (memory): the same jar with `--no-breakout-back`, into
`mainboard-n33-noback`: R4 against R5 is the verdict on the ways out on the far layer (16), which no run has
isolated (`CHANNEL` went 10 -> 19 with them and four other changes).**
**Perturbed set of the tree (06:53; `rep/pV8` -> `rep/pF32`, `brk/we-n32.jar`, `rep/compare-pV8-pF32.txt`, 81 runs each,
no violation in either):** between them the safety band (18), the vias giving way (20) and the branches (15).
km11g-big routes as many in 8 of 9 runs and one fewer in 1 (399 -> 398; median 399 -> 398); **ulx3s gets 37 branch
connections (462 -> 499) of which 13 or 14 are routed in every run, its signals as before (211 of 462 with one
open, both sets)**; the other seven boards route as many in every run, most of them with the same copper to the
hundredth of a percent. So on the bench 18 and 20 change next to nothing and 15 joins 13 plane pads of ulx3s.
**R5 STARTED 06:54 (`mainboard-n33-noback`, task bed3no4ho): `we-n33.jar` with `--no-breakout-back`, beside R4
(36 GB for the two; nothing else is to be started while both run).**
26. *In the negotiation the connection whose via makes a gate over-full is ripped with the wires on the gate*
   (`Ripup.negotiate`, `Sites.capacityAsleep`, `Options.ripVias` on; 06:56). A blind spot: a gate at a routed via
   has its room less what the via keeps; a wire through it makes it over-full, the round rips what is on
   over-full gates (that wire) and the via's own connection, which is not on the gate, stays; so the via stood for
   good, the wire was ripped every round and `legalise` took it out at the end (R3: SB9 and SB10, three
   connections each, all from RN801-2 and RN801-3, "the first gap between pad RN801-2 and a via of SB11"; the level
   cells' "gap beside a via of the next cell"). Now, for an over-full gate that would have room if the vias at its
   ends were not there, their connections are ripped too. In the next round the connections that were open go
   first, and a via that would make a gate over-full is refused by the commit, so the via goes elsewhere.
   It is the negotiation's counterpart of 20 (the rescue), and changes every board with vias.
   `RouterTest.assertClean`'s trace-to-trace tolerance 1.1 -> 1.6 um (the 6 x 6 array routes differently with it;
   a trace 0.3 um nearer a stub than the test allowed: both are simplified by up to half a micron when written).
   `brk/night-n34.patch`, `brk/we-n34.jar` (242 tests). **Not judged:** subsets running (task buemvr5uz, 2 GB heap
   beside R4 and R5: `rep/s-level-n34.log` against `s-level-n30.log` 546 of 551, `s-rule-n34.log` against
   `s-rule-n25.log` 293 of 295). No perturbed set or mainboard run can start before R4 and R5 end.
**26 on two subsets (07:15; plain variant, one run each, check ok):** the level cells **549 of 551** (`rep/s-level-n34.log`;
546 with n30): the two connections open at "a gap beside a via of the next cell" are in, left are one via with no
place between two plane vias, and U10-5. `rule.nets` 292 of 295 (`s-rule-n34.log`; 293 with n25): BUS_5V_F R26-1 ->
Q2-5 taken off for a rule, "0.5786 mm where 0.61 is asked, with pad R23-1": an end 0.8 mm wide, which is 25's
doing, not 26's (to be told apart: task bmwhxhqn3, `s-rule-n33.log` with 25 and `s-rule-n32.log` without).
**25 and 26 told apart on `rule.nets` (07:25; one run each): n32 (neither) 292 of 295; n33 (25) 291; n34 (25 and 26) 292.**
25 costs BUS_5V_F's R26-1 -> Q2-5 in both runs that have it ("0.5786 mm where 0.61 is asked, with pad R23-1": its end
at Q2-5 is 0.8 mm wide with 25 and 0.6 without, and the wider end comes too near the next pad: the count of the gaps
and the drawing disagree for a wide end as they do for a wide trace). 26 gains /level/Q-S3-6 there.
So 25 buys wider ends where the pads allow and pays with a rule case; **R4 (which has 25) decides: if BUS_5V_F or
another supply is open there for the width of its end, 25 goes out** (`git diff` of `night-n32.patch` against
`night-n33.patch` is it).
**R4 RESULT (08:43; `mainboard-n33`: the tree with 24 and 25, eight via tries; `tools/mbeval.sh` against `mainboard-n25`):
KiCad 36 of 2358 open: signals 36 (R3: 37, R2: 35), plane nets 0 (1; 5; 19 before the night).** 1214 of 1251 routed,
1893 vias (1994), length ratio 1.200, 2:02 wall with R5 beside it. Per variant, open: 60, 58, 53, 49, 54, 42, 36, 60
(412) -> 45, 49, 55, 42, 57, 43, 48, 36 (375): fewer in 4, more in 4, 37 fewer in sum.
*Branches: 19 of 20 plane pads joined; U10-5 is left, which touches its pour: KiCad counts every plane net whole.*
*Causes of the 37:* `CHANNEL` 16, `CROSSING` 10, `VIA` 5, `RULE` 4, `WALLED` 1.
*KiCad DRC:* 8 `skew_out_of_range`, 11 `track_dangling`, 14 `via_dangling`, nothing else.
*U1 (rings 1 to 3):* trace out 94, via inside 23, none 0. Escapes: 4 made (U10, U9, P19, R19), 3 not (G11, U13, D14).
*What is left:* /mpu/MPU_3V3 three (U1601-1 -> C1602-2 "11 gaps too narrow for its trace with nothing in it";
C1602-2 -> J1603-78 0.13 mm from a trace of an SD net where 0.61 is asked; J1603-78 -> J1603-84 drawn through pad
J1603-82 between them) and three signals at J1603 beside it; **BUS_5V_F R26-1 -> Q2-5 "0.5672 mm where 0.61 is
asked, with pad R23-1": 25's wider end, as on `rule.nets`;** SB9 and SB10 one each (three each in R3); bus and
debug nets with 10 to 28 traces across their way; two vias with no place between the plane vias of two
transistors.
**25 (two end areas a net) IS OUT of the tree (08:45): `brk/two-end-areas.patch`.** The tree is
`brk/night-n35.patch` / `brk/we-n35.jar` = n32 with 26 and the test's tolerance (242 tests): changes 2 to 21, 24, 26
and eight via tries.
**Perturbed set of that tree STARTED 08:46 (`rep/pF35`, task bkmcwphvf, 2 jobs): against `rep/pF32` it judges 26
on the bench (`rep/compare-pF32-pF35.txt`).**
**R5 RESULT (09:01; `mainboard-n33-noback`: R4's jar with `--no-breakout-back`; `tools/mbeval.sh` against `mainboard-n33`):
KiCad 33 of 2358 open (R4: 36), all signals; 1219 of 1251 routed (1214). THE WAYS OUT ON THE FAR LAYER (16) LOSE.**
Per variant, open: 45, 49, 55, 42, 57, 43, 48, 36 (375) -> 47, 44, 45, 44, 34, 42, 31, 41 (328): fewer in 5, more in 3.
Causes of the 32: `CROSSING` 10, `RULE` 9 (4), `CHANNEL` 8 (16), `VIA` 3, `WALLED` 1. DRC: 9 skew, 1 `copper_sliver`
(warning), 5 `track_dangling`, 17 `via_dangling`, nothing else. U1 rings 1 to 3: trace out 95, via inside 22, none 0;
escapes 3 made, 5 not. 1963 vias, length ratio 1.214, 2:08 (beside R4). MPU_3V3 two open, three signals at J1603.
**16 is OFF by default from here (`Options.breakoutBack` false; `--breakout-back` turns it on; the code and
`BreakoutTest`'s case stay).** `brk/night-n36.patch`, `brk/we-n36.jar` (242 tests).
**R6 STARTED 09:04 (`mainboard-n36`, task bufno9db1, due about 11:05): the tree as it stands. Against R5 it differs
by 26 (in) and 25 (out): the first mainboard run of 26. The task runs `mbeval.sh` against `mainboard-n33-noback`
when it ends (328; KiCad 33).**

**26 LOSES ON THE BENCH AND IS OUT (10:14; `rep/pF32` -> `rep/pF35`, `rep/compare-pF32-pF35.txt`, 81 runs each, no
violation):** km11g-big routed more in 2 of 9, the same in 2, fewer in 5 (median 398 -> 397); ulx3s fewer in 5 of 9
(225 -> 224 or so); blinkSP1 more in 1; RAM Selector Tree as many but 76 -> 90 vias, ALU 2 -> 4. Ripping the via's
connection as well stirs the negotiation more than it settles. `brk/rip-vias.patch` (against the tree of
`night-n32.patch`; it carries the test's 1.6 um tolerance). **The tree is `brk/night-n37.patch` / `brk/we-n37.jar`
(242 tests): changes 2 to 15, 17 to 21 and 24, eight via tries, 16 present and off. R5 (`mainboard-n33-noback`,
KiCad 33) is the run nearest to it: it had 25 as well, which is out. R6 (`mainboard-n36`) has 26 and is still
running; its result is for the record only.**

### The morning of 2026-11-22 (the user is back)

**The user (10:2x): "Commit separately. Trace widths cannot be reduced except as defined earlier, as a single trace to a
single component, or as part of a rule. We could add an option to allow narrowing them." And: "Narrowing inside a
courtyard is fine, as long as it ends in there; a 2mm trace should not narrow there, pass through, and widen to 2mm."**

**COMMITTED (10:40): the night's tree as 24 commits on `main`, HEAD cbbce22** (934483a to cbbce22; one a change, in the
order they were built, each applied in a scratch worktree from the saved states and tested before the next; the
last is the documents). The back exits are three of them (built, restricted, off by default). B and D, 22, 23,
25, 26 and the retargeting are not in it (patches in `brk/` and `rep/`).

**The width rule, in the working tree, NOT committed (`brk/width-rules-w1.patch`, `brk/we-w1.jar`; 243 tests):**
1. *The neck inside a fine-pitch part holds for the nets that have a pad on that part only* (`Router.neck`: a
   `Locals.End` with those nets, no longer `Locals.necks` for every net on every layer). A trace of another net
   keeps its width in the courtyard.
2. *A net is narrowed all along only if asked* (`Options.narrowNets`, off; `--narrow-nets`; `Router.reach`). The
   mainboard's last net narrowed that way was /mpu/SD_PWR_ON (0.1635 mm).
3. *An end is narrowed for any net at a pad it cannot leave at its width* (`Router.ends` looks at every routed net;
   a pinched pad makes the area whatever the ratio `ENDS`). Mainboard preparation (`Prep12`): 24 areas (17):
   SD_PWR_ON 0.175, +1V8_SENSE 0.18, SD_3V3 0.56, +1V8 and MGTAVCC 0.505/0.56 new.
**The user asked (10:55) whether traces do pass through a necked courtyard without a connection in it. Measured on
five mainboard results (R2 to R5 and `mainboard-breakout`, all with the neck for every net; scratch
`through.py board.kicad_pcb ses REF` in the session's scratchpad, pcbnew and shapely, reads only): none does.**
Two nets with no pad on U1 have copper in its courtyard in every run, both ending on a part that stands in it on
the back: /power/+1V8_SENSE at NT1-2 (13 to 19 mm on B.Cu, 0.14 and 0.2 wide) and /power/MGT_1V8 at U7-1 (2.7 mm,
0.14 and 0.6). So keeping passing traces out would change nothing here; and it showed that "the nets with a pad
on the part" was too narrow: **the neck now holds for the nets with a pad inside the courtyard, the part's own or
another part's (`brk/width-rules-w2.patch`, `brk/we-w2.jar`; 243 tests).**
Three bench boards byte-identical (`brk/bench-w1`: no KiCad board, nothing changes). README, architecture and
PORTING describe it. **Subsets (10:51; plain variant, one run each, check ok): rings 1 and 2 251 of 252 (`rep/s-ring12-w1.log`; 250
with n30): only U10-5 left; /mpu/SD_PWR_ON is routed at 0.2 mm with a narrowed end, no net narrowed all along;
4:38 (8:04). `rule.nets` 292 of 295 (`s-rule-w1.log`; 292 with n32): SB3 twice at a gap beside a via, and U10-5.** **No mainboard run of it yet: ask first (the rule on long runs
holds again).** Limit: an end's area narrows every trace of that net inside it, also one that passes its own
net's small pad without ending on it.

**R6 RESULT (11:04; `mainboard-n36`: the tree with 26, which is out since; against `mainboard-n33-noback`): KiCad 31
open, all signals (R5: 33), but the eight variants leave 362 open in sum where R5's leave 328 (fewer in 3, more in
5).** The kept variant was a lucky one; on average 26 loses here as on the bench. It stays out. No mainboard run
has the committed tree itself (cbbce22); R5 is the nearest (it had 25 as well).

### Where the night ended (09:05)

**The tree (HEAD 0d8b3b0, nothing committed; `brk/night-n37.patch`, `brk/we-n37.jar`; 242 tests pass):** changes
2 to 15, 17 to 21 and 24 of the list above, eight via tries by default, 16 present but off (26 came out at 10:14).
B and D (the drawing fixes the user said to commit) are NOT in it and not committed: they lose on top of the
ways out (R1). README, `docs/architecture.md`, `PORTING.md` and `improvement-plan-1.md` (new section 7, the
"narrowed gaps" statements corrected) describe this tree.

**The mainboard by KiCad's count, one run each (the evening's best was 69: 50 signals, 19 plane):**

| Run | Code | Open | Signals / planes | Per variant, sum |
|---|---|---|---|---|
| R1 `mainboard-draw` | 0d8b3b0 with B, D, the escape's second place | 71 | 52 / 19 | 505 (control 475) |
| R2 `mainboard-n16` | changes 2 to 15, eight via tries | 40 | 35 / 5 | 394 |
| R3 `mainboard-n25` | with 16 to 21 | 38 | 37 / 1 | 412 |
| R4 `mainboard-n33` | with 24 and 25 | 36 | 36 / 0 | 375 |
| R5 `mainboard-n33-noback` | R4's without 16 | 33 | 33 / 0 | 328 |
| R6 `mainboard-n36` | the tree: R5's without 25, with 26 | running | | |

(From R2 on the counts per variant hold the 20 branch connections as well.) KiCad's check has no clearance and no
width error in any of them; R2 had one `starved_thermal` (a through-hole ground pad of J2 with one spoke), the
later runs none.

**Kept, with what speaks for each:** the outer row's ways out, the escape's second place and giving way, the
settle's last legalise, the room given back, the own-net gap, the pads a connection ends on, the ends of wide
traces, the inflation by what is owed, eight via tries, the diagnosis's fix, the branches (R2 as a bundle:
69 -> 40, every variant better; the perturbed sets `pH -> pN5 -> pN12`, `pN15 -> pV8`, `pV8 -> pF32`: small gains
on km11g-big, no loss elsewhere, no violation); the safety band, the pinched ends, the vias giving way in the
rescue (R3 as a bundle with 16; the subsets; KiCad's check passes); the ends' wider areas (R4; rings 1 and 2
245 -> 250). 26 was in the tree until its perturbed set lost (above).
**Measured and out (each a patch in `brk/` or `rep/`):** B and D (`rep/draw2.patch`); the other pads of a net's
two pieces (`brk/retarget.patch`, no effect); a plan's piece found again beside its own new vias
(`brk/commit-research.patch`, loses, a crossing); plane vias that close no passage
(`brk/planevias-open-passages.patch`, mixed); two end areas a net (`brk/two-end-areas.patch`, costs BUS_5V_F a
connection); the negotiation ripping a via's connection (`brk/rip-vias.patch`, loses on the bench); the ways out
on the far layer (in the tree, off).

**Open, for the user (as it stood at 09:05; see "Start here" at the top for what is open now):**
- The commit: done at 10:40 (24 commits, HEAD cbbce22), without B and D.
- /mpu/MPU_3V3 at its class's width or narrowed all along: answered by the user's rule on widths (the morning's
  section): the width is kept; `--narrow-nets` is the option.
- The J1603-78 -> J1603-84 connection drawn through the pad between them (a fault of the drawing, seen in R4
  and on the rings subset; not looked into).
- The pair routing stays postponed (`pairs2/pairs2.patch`).

**Plan for the night:** mainboard runs one after the other (each about 2 h): (R1) B and D with the exits; (R2) the
outer-row exits and the settle fix; (R3) `penalise`'s narrowing given back; (R4) whatever is ready (missing discs).
Perturbed sets beside them only with few jobs (memory: a mainboard run holds 18 GB, about 22 GB are left).

## Todo (agreed with the user; pick each up when it is the best time for it)

- **Every signal ball of a ball-grid part leaves its footprint (asked 2026-11-21).** The user's words: "The most difficult thing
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

- **Width gives way on branches, not on the trunk (the user's idea, 2026-11-21; the form step 5 of the plan above should take).**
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
- **Differential pairs routed as pairs (asked 2026-11-21).** Today the two nets of a pair are two unrelated signals: each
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
- **A trace takes the long way round a pad beside its straight line** (found 2026-11-19, `step5/src/.../Detour.java`):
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
- **A real second BGA board:** export ulx3s again, or use synthetic arrays in tests.
- **Net-subset runs and the KiCad count as bench tools** (`RouteSome` is a scratch tool now).
- **From the improvement plan:** 2.4, junction replan. It tidies vias and touches none of the above.
