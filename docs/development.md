# Developing the Java port

How to change the router without making it worse, and how the port is kept
in step with the Python. The code's layout is in `architecture.md`; the
reasons behind the algorithms, and the record of what was tried, in the
design document `../../WeaveEngine/docs/design.md`.

## 1. Two kinds of change

**A change that is meant only to save time** has to give the same routing to
the last digit, on every board, with and without it (design 12.3, "the rule
this leaves for speed work"). Check it with `bench.DumpRoute` on the boards
of `boards/` and compare the dumps; the SES files must be identical.

**A change of the routing** is judged on results, over a spread, never on one
run. How a pass ends depends strongly on small differences early on: on
blinkSP1 a change of 4 % in the via price moves the result between 41 and 52
connections (design 12.6), and the Java's ALU has 19 vias where the Python's
has 7 from nothing but a different choice of diagonal in a few triangles.
So:

- Run each board several times with small perturbations that should not
  matter: the margin (`--margin 0.001`, `0.0011`, `0.0009`), the search
  weighting and the price growth (`CostParams.hWeight`, `presGrowth`).
  `bench.Perturb` does this: every board of `boards/` with nine
  perturbations (the margin at 0.0008 to 0.0012 mm, the weighting and the
  growth 5 % either way), the race as the user gets it, in parallel child
  JVMs (section 2). The design used 18 runs on blinkSP1, 6 on the small
  boards, 3 on ALU, 1 on RAM Selector Tree, one variant each (`--portfolio
  1`); the Java's changes since have been judged on the race's result, which
  is what a user gets.
- Report median and range of connections routed, vias and copper. Compare
  copper only between runs of equal completion.
- Every result must be clean: the command line's "measured from" line says
  OK; what is judged is the written file, not the state.
- Record the measurement where the change is described (the design document
  for a change made in both; for one made in the Java alone, `PORTING.md`
  lists the change and `improvement-plan-1.md`, section 5, holds its numbers).
- A board no perturbed set can hold (omnibone-mainboard, below) is judged
  over several seeds (`--seed N`) against control runs of the code before
  with the same seeds, variant by variant: the eight raced variants are eight
  routings of the board, and `stats.race` in `DumpRoute`'s JSON gives what
  each left open, its vias, copper and time. The kept result alone says
  little, and neither does one run: the sum of the variants' open
  connections moves by 30 to 70 between seeds of the same code (302 / 320 /
  329 and 288 / 359 / 316, 2026-11-24), so a difference under about 40 needs
  three seeds or more. Two runs fit at once under `-Xmx16g` each.
- Each variant's stage log (`stats.race[i].stages`: committed, every
  negotiation round, negotiated, settled, drawn, each repair, finished) shows
  where a change acts. A change of the negotiation can improve the settled
  count and still lose at the end, when the drawing and its repair add more;
  say which stage moved. Subsets of the mainboard (a few hundred nets,
  `RouteSome`) take 15 to 45 minutes and show the same stages.

Keep, as the Python's author did, what was tried and not kept, with its
numbers. The design document's sections 11 to 13 are mostly such records,
and they are what stops the same experiment being run twice.

## 2. Measuring

```
./gradlew fatJar
JAR=build/libs/weaveengine-1.0.0-all.jar
java -cp $JAR to.etc.weaveengine.bench.DumpRoute out/blink.json "boards/blinkSP1.dsn" --portfolio 1 --quiet
java -cp $JAR to.etc.weaveengine.bench.Run --write            # every board, the metrics, bench/results-run-java.md
java -cp $JAR to.etc.weaveengine.bench.Run --experiments      # E1 to E5 of the design (17.3)
java -cp $JAR to.etc.weaveengine.bench.Perf                   # the section 16 targets
python3 tools/compare_routes.py DIR                           # the Java-against-Python table
java -cp $JAR to.etc.weaveengine.bench.Perturb --jobs 10 --heap 6g --out build/perturb/NEW
java -cp $JAR to.etc.weaveengine.bench.Perturb --compare build/perturb/OLD build/perturb/NEW
```

`DumpRoute` writes the routing (wires, vias, pieces, metrics), what the
command printed and the time it took. `tools/compare_routes.py` expects
the Python's dumps (`tools/dump_route.py`, run with the Python's interpreter)
and the Java's side by side, and makes the table of `bench/results-java.md`.

`Perturb` runs each board with each perturbation as a `DumpRoute` in its own
JVM (`--threads` workers, portfolio 8), as many at once as memory allows: it
learns each board's peak heap from its first run. RAM Selector Tree fills
a 6 GB heap, km11g-big about 5 GB, so on a 60 GB machine memory, not cores,
limits it; a set takes about half an hour. It writes every dump and
`summary.md` (median and range of routed, vias, copper and time per board,
and what each raced variant gave); `--compare A B` tells, per board, in how
many perturbations B routed more, as many or fewer, and the change of vias
and copper where both routed as many. `--boards`, `--runs` choose a part;
`--heap` sets each run's heap (default 4g), `--timeout` the seconds a run may
take (default 3600); a run that goes out of memory leaves its heap dump
beside its files. `--race-all` races all eight variants; options after `--` go to every run
(`-- --cost unviaTrade=30`). Run it from a copied jar while editing the
code: runs started later would otherwise load freshly compiled classes.
Wall times are only comparable on an idle machine: the design records a run
of unchanged code taking 2,008 s against 15 s under load.

Give every `java` command that routes `-XX:+HeapDumpOnOutOfMemoryError
-XX:HeapDumpPath=DIR` (DIR must exist), so that an out-of-memory can be looked
into afterwards; the Gradle test tasks and `Perturb`'s child JVMs have it.
The heap cap cannot change a result. Three switches check the router's own
bookkeeping while it runs, at a cost in time: `-Dwe.check.local=true` (the
loads kept on the gates against a fresh tally), `-Dwe.check.locate=true` (the
grid for locating a point against a fresh sorting), and `Ripup.checkUndo`
(section 3).

The boards (`boards/`), and what each is for:

| Board | Layers | Connections | What it tests |
|---|---|---|---|
| Word of RAM | 2 | 85 | through-hole, needs no vias; seconds |
| Micromouse2026PCB | 2 | 69 | cutouts, part keepouts; seconds |
| blinkSP1 | 2 | 58 (59) | surface-mount on one layer, fine pitch, needs vias; the board to iterate on; its saved Freerouting result (51 connections, 33 vias) is the reference |
| ALU | 2 | 409 | large through-hole, no vias needed; design-rule repair; half a minute |
| ulx3s | 4 | 462 (212 reachable) | planes, fanout to planes, pads in keepouts, narrowing |
| RAM Selector Tree | 2 | 400 | nets of 73, 35 and 19 pins, many vias; minutes, for confirmation only |
| km11g-small | 2 | 238 | a real dense two-layer board (the km11-2 project), about 160 vias; a minute |
| km11g-big | 2 | 399 | the same project, larger: about 330 vias; two runs in nine complete (0 to 8 open), the board to judge completion on; nine minutes |
| omnibone-bareboard | 2 | 33 | a small real board that needs a dozen vias; seconds |

Real boards are exported from KiCad 10 unrouted with `tools/export_dsn.py`,
run with a `python3` that has KiCad's `pcbnew` module (tracks removed from a
copy of the board, the `.kicad_pro` beside it, `pcbnew.ExportSpecctraDSN`; the
stripped board, saved by `pcbnew`, and its `.kicad_pro` and `.kicad_dru` are
written beside the DSN, which is where the router looks for them). Rule
areas that forbid neither tracks, vias nor pads are removed from the copy as
well: they only scope `.kicad_dru` rules, but the exporter writes every rule
area as a full keepout; the board saved beside the DSN keeps them, for those
rules (since 2026-11-09). (On omnibone-mainboard the full keepouts walled off the FPGA's
escape area and every neck-down, 239 pads.)

`boards-large/` holds the boards too large for the perturbed runs, routed only
on purpose (`bench.Perturb --boards-dir boards-large --heap 16g`). The first
is the mainboard. Its KiCad
files sit beside the DSN (since 2026-11-09; the runs before had none): custom
pad shapes, local and hole clearances, the 0.3 mm edge clearance and the
minimum track width, which lets nets be narrowed; and its custom rules
(`.kicad_dru`) with the rule areas they name, which relax the clearances in
the FPGA's ball field and escape area and neck the differential pairs down at
their pins, and the FPGA's courtyard, inside which traces neck down. The
boards of `boards/` have none.

| Board | Layers | Connections | What it tests |
|---|---|---|---|
| omnibone-mainboard | 4 (2 planes) | 1231 (2358 with the plane pads, as KiCad counts) | 3400 pads, a 484-ball BGA at 1.0 mm, part and board keepouts, net classes, custom rules and neck-downs, nine differential pairs, about 930 plane pads; no variant connects everything, so every heat of the race runs: about 3.5 hours with the default heats of four under `-Xmx8g`, 1 h 25 min to 2 h 10 min with `--heat 8 --workers 24` under `-Xmx16g` (18 GB resident; 2026-11-24, two runs at once), the same result |

| glasgow | 6 (2 planes) | 1330 | Glasgow revD1 (0BSD): 2557 pads, a BGA-256 at 0.8 mm and two BGA-24, 29 pairs, one net class at 0.09 / 0.1 mm; five hours a run |
| cparti | 4 (2 planes) | 488 | an Artix-7 FTG256 at 1.0 mm, six net classes, pours on the routed layers, a rule area for tracks only; an hour. Not in git: its repository states no licence |
| pocketbeagle | 4 (1 plane) | | the OSD335x SiP (256 balls at 1.27 mm), 12 plane nets, most of them pours on the top layer (CC-BY-4.0); routed with `--no-breakout`, three seeds in two minutes |
| ulx3s | 4 | 463 | the same board as the bench's, exported from its KiCad source with its rules: via channels between the balls exactly as wide as the rules ask, a plane on a layer KiCad calls "signal" |

For these the designers' own routed boards are the reference (trace length
net by net, vias, how much of each pair runs at the pair's gap, how many
groups each plane net is left in): scratch tools so far, named in `CLAUDE.md`.
A board of ours read back through KiCad has every teardrop as a fan of
tracks, so the lengths of our routing are taken from the run's JSON.

**The common boards** are judged on PCBWorld-Bench, 109 small real boards kept
outside the repository: a board passes when KiCad's DRC has no error and
nothing is unconnected (a scratch script, `pw.sh`, seven minutes for all).
Two seeds, since a board or two flips on any small change.

**Reading a perturbed set:** the kept result of a run is the best of its raced
variants, and on a board the variants differ widely (RAM Selector Tree: 62 to
132 vias in one run). Compare two sets over all complete variants, not over
the kept results, before saying that a change costs vias or copper.

One run of the mainboard, with what the last lines of the log then give (routed and
open, each open connection's cause, the dog-bones, the plane pads not reached,
the pairs, the measure of the SES):

```
java -Xmx16g -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=OUT -Xlog:gc:file=OUT/gc.log \
     -cp JAR to.etc.weaveengine.bench.DumpRoute OUT/mainboard.json boards-large/omnibone-mainboard.dsn \
     -o OUT/mainboard.ses --workers 24 --portfolio 8 --heat 8 > OUT/mainboard.log 2>&1
```

A part of the board can be routed in minutes for a first look at a change:
only the nets named are kept on their pads, the others' pads stay as copper of
no net. That is a scratch tool so far (`RouteSome`), not in the repository;
its results are not comparable with a full run's (a pad of no net asks the
default clearance).

The mainboard's measure is KiCad's: the SES imported into a copy of the board
(with its `.kicad_pro` and `.kicad_dru` beside it, under the board's own file
name, or KiCad's check silently drops the custom rules and the parity
check), the zones filled, the open connections counted from the pads
(sum of pads less one over the nets, 2358), and KiCad's design rules check.
The router's own count leaves the plane pads out.

## 3. The tests

```
./gradlew test                      # everything but the tests tagged slow or app (a few minutes)
./gradlew testSlow                  # the tests tagged slow (a real board end to end)
./gradlew test -PincludeSlowTests   # both
./gradlew testApp                   # the window on a real display
./gradlew test --tests 'to.etc.weaveengine.topo.*'
```

A test that runs out of memory leaves `build/heapdumps/java_pid<n>.hprof`.

Four kinds:

- **Behaviour tests** (`RouterTest`, `topo.SearchTest`, `topo.TopoStateTest`,
  `topo.SitesTest`, `topo.CopyTest`, `io.IoTest`, `plan.ContextTest`,
  `plan.DogboneTest`, `plan.BreakoutTest`, `plan.FanoutTest`, `realize.RelaxKernelTest` (the pull
  kernel on rows captured from real boards), `LocalRulesTest`,
  `ClassClearanceTest`, `OwnCopperTest`, `SessionTest`, `VizTest`,
  `app.AppTest`, ...). They build
  small boards (`TestBoards`, `plan.PlanBoards`, `bench.Generators`) and
  assert what the router must do: a board routes, the result is clean, a pad
  in a keepout is reached where its copper is free, a via slides.
  `SitesTest.randomOperationsKeepTheInvariants` runs 10,000 random operations
  on the map and checks the invariant of design 7.2 after each.
- **Determinism tests** (`plan.PlanTest`, `ParallelTest`, `CopyTest`): the
  plan phases on ten synthetic boards decide the same with 1 and 4 worker
  threads, in batches, and with the exact-undo check on; `PlanRun` writes
  every decision as JSON so that the first difference is named.
- **Fixture tests** against what the Python dumped when the port was made
  (`src/test/resources/parity/`): `io.DsnParityTest` (every board of `boards/` reads the
  same), `IoTest.sessionParity` (a hand-made board's SES and its check),
  `realize.RelaxKernelParityTest`, `SmoothDrcParityTest`, `TeardropParityTest`
  (the geometry on given inputs, to a tolerance). They hold as long as the
  geometry stays within tolerance of an independent implementation, and are
  kept for that; they are not a requirement to match the Python.
- **Spikes** (`spike.TinfourSpikeTest`): what a library does, kept as a
  record.

Tests that depend on a map's detail (which site can be made where) run on
Tinfour's own triangulation of the test boards. Until 2026-11 they ran on the
Python's, so that the Java could be checked against it decision by decision;
that is over (`PORTING.md`, "Developed on its own").

### The fixtures

The fixture files were dumped by the Python in `tools/`, run with the Python
WeaveEngine's interpreter from the Java repository's root:

| Tool | Fixture | Test |
|---|---|---|
| `dump_board.py --all` | `*.board.json` | `io.DsnParityTest` |
| `dump_realize.py` | `realize_kernel.json`, `realize_smooth.json`, `realize_drc.json`, `realize_teardrop.json` | `realize.*ParityTest` |
| `dump_session.py` | `handmade.{dsn,routing.json,ses,measure.json}` | `io.IoTest.sessionParity` |
| `dump_route.py`, `compare_routes.py` | none: routes a board with the Python's command line and dumps it, and makes the table of `bench/results-java.md` | the end-to-end comparison |

Each tool's docstring gives its exact command. The fixtures change only if
the Python's reader or geometry changes and the Java follows it on purpose.

### Checking an exact undo

Passes that try something and take it back (`Ripup.untangle`, `replan`,
`Slide`) rely on `Context.record`/`undo` and `lift`/`putBack` being exact.
`Ripup.checkUndo` compares the state after every undone try with a snapshot:
gate orders, corner counts, wires, vias, pieces, loads to 1e-9.
`PlanTest.anUndoneTryLeavesEverythingAsItWas` runs every board with it on and
off and requires the same decisions; switch it on in a test of any new pass
of that kind.

## 4. The Python as a reference

The Python WeaveEngine is where the design was worked out and measured, and
its design document is still the design document of this code; its sections
are what the comments refer to. The Java is developed on its own since
2026-11 (`PORTING.md`, "Developed on its own"): a change is made and measured
here, and need not be made in the Python. Where the two are compared it is
end to end, as routers (`tools/dump_route.py` on the Python's side,
`bench.DumpRoute` on the Java's, `tools/compare_routes.py` for the table),
never decision by decision.

Rules kept from the port, because they are what makes the routing
reproducible:

- Every collection whose iteration order can decide a result is a
  `LinkedHashMap`, `LinkedHashSet` or `TreeSet`, or is sorted by an id.
  Nothing is ordered by a hash table's iteration.
- Ties between equals are broken by something named (an id, a gate number),
  never left to whatever comes first.
- Workers never decide the order of anything (architecture, section 5).
- The geometry library is used through `Geo`: buffers at 16 segments per
  quarter circle, overlay with OverlayNG, one precision grid.

## 5. Style

- Google Java Format, 2 spaces, 100 columns, as Freerouting (the target of
  the port).
- One Python module, one Java class of the same name; module functions as
  static methods in camelCase. A class's Javadoc names the Python file it
  ports.
- Keep the Python's comments and docstrings: they say why the code is as it
  is, and they refer to the design document by section. Keep the references.
- Hot loops (`Kernel`, `RelaxKernel`) work on flat primitive arrays and local
  variables, with no objects made per node. Elsewhere, records and small
  classes with public fields, as the Python's dataclasses.
- No decision may depend on elapsed time, thread scheduling or the number of
  workers (architecture, section 5).
- Build with `-Xlint:all` clean (`build.gradle`).

## 6. Where the work is

`improvement-plan-1.md` holds the current assessment of route quality and
vias, the planned changes in order, and what is not worth trying again; its
section 5 is the record of the real boards, and its section 6 says where the
work on boards with a BGA and planes stands and what comes next. The
Python's `ROADMAP.md` holds the features planned after 1.0, of which the
editor for routings before export is the first.
