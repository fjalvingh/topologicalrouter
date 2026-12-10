# RubberRouter (`rr`): notes for continuing work

RubberRouter, `rr` for short, is a topological PCB autorouter in Java (package `to.etc.rr`, program `rr`, jar
`build/libs/rr-1.0.0-all.jar`, environment `RR_OPTS`, `RR_WORKERS`, `RR_CHECK_UNDO`). It began as a port of the
Python WeaveEngine (`../WeaveEngine`), whose name it carried until 2026-12-03; the journal still says WeaveEngine.
The `-Dwe.*` switches keep their prefix, and the SES and DSN files still say `host_cad weaveengine`. **Jars built
before the rename (all of `build/eval-2026-11-17/`) have the classes as `to.etc.weaveengine.*`; the scripts there
name that package.** The KiCad plugin is in `kicad-plugin/` (a first version, not yet tried inside the editor).

## Where things are

| File | What it holds |
|---|---|
| `notes/state.md` | **Read first.** Where each board stands (the baseline runs and their figures), the defaults, the candidate switches with what is owed to judge them, and what waits for the user |
| `notes/todo.md` | The numbered to-do list (T1 to T26), the only copy |
| `notes/decisions.md` | The user's decisions and principles, dated, quoted where the words were written down |
| `notes/tried.md` | What was measured and taken out, with where its patch and evidence are |
| `notes/boards.md` | Where the large boards came from, what was changed on the copies, the scratch tools that run and measure them |
| `notes/01`… `notes/10`… | The journal: every measurement and night, by date (index: `notes/README.md`) |
| `DEVELOPMENT.md` | How a change is judged, the boards and what each tests, the tests |
| `docs/` | The documentation: how the router is used (`using/`), how it routes (`routing-explained/`), the code (`architecture/`), every `-Dwe.*` switch by group (`switches/`), the mathematics behind it |
| `README.md` | What it is, building, tests, benchmarks |
| `kicad-plugin/` | The KiCad plugin (first version, 2026-12-08; `notes/13-kicad-plugin.md`, T28): its package, `package.py` builds the manager's zip |

**How to write them.** The evidence goes in the journal (a dated entry, every number). The conclusion goes in
`state.md`, `todo.md`, `decisions.md` or `tried.md`, replacing what it overrides: those files are kept current,
not appended to. When a switch is added, becomes a default or is taken out, change its line in `docs/switches/`
too. **A new switch also gets an explanation on its group's page** (the user, 2026-12-05), not only its row:
what problem it answers, what it does, and what it did on the boards, with a picture where one helps; a line
on `docs/switches/new/index.md` under the day it was added; and an anchor `<a id="we-name-with-hyphens"></a>`
at its explanation (or its row), which its row in `docs/switches/index.md` links to. Read the
part you need, not all of it.

**The documentation is published** at https://etc.to/software/rubberrouter/, the user's website. It is made by
sigeto from `~/git/fjalvingh.github.io`, whose `site/content/software/rubberrouter/include.txt` fetches `docs/`
from this repository's `main` on GitHub. **The site is built only when its own repository gets a push** (GitHub
Actions, "Build and publish site"), not when this one does. **The user pushes `main` and rebuilds the site
themselves** (2026-12-05): commit the `docs/` change, check it with `tools/docs-check.sh`, and say it is ready;
do not push or rerun the site's workflow. Never push the site repository; that is the user's.

`docs/` has one directory with an `index.md` a page, the pictures beside it, menu order by front matter (`menu:
sort:` from 10 by 10), and links that stay inside `docs/`. Only how the router is used and how it works goes there.
Check with `tools/docs-check.sh [OUTDIR]` (it fails on a dangling link, image or `#anchor` and on a PlantUML
error; with OUTDIR, look at `OUTDIR/rubberrouter/.../index.html` in a browser). sigeto's Markdown, beyond
GitHub's (all of it: `~/git/fjalvingh.github.io/sitegenerator/README.md`, "Markdown features"):

- **Callouts**: a block whose every line starts `!w ` (warning), `!i ` (note), `!v ` (good), `!x ` (error); a
  line `!i ` with nothing after it is a paragraph break inside the box. Use them for what a reader must not miss:
  a result to check by KiCad, a switch that is off, a known limit.
- **Diagrams**: a ` ```plantuml title="What it shows" ` fence becomes an SVG beside the page (Graphviz is
  installed; `@startuml` may be left out; any PlantUML warning stops the build). For stages, flows, the packages.
- **Figures**: an image alone in its paragraph is a figure, its alt text the visible caption: write it as a
  sentence. Images on consecutive lines are one figure with one caption.
- `[TOC hierarchy]` for a contents list (h2 and below); `H~2~O`, `2^16^` (one word between the markers);
  `${name}` variables of the site (`\${` for a literal one); `:emoji:`.

On GitHub (the README links into `docs/`) a callout shows as plain `!w` text and a diagram as its source; the
site is where the documentation is read.

## Now (2026-12-10, evening)

**Where the work stands (2026-12-10 19:05).** Take this paragraph out when it is dealt with.

- **Committed** (the commit after 962f0ce; the user: "Yes"): four mends found on Glasgow's pairs (`PairNets`
  `Fat.viaClear`; `PairNets.wayOn`, the new switch `we.pairs.wayOn`; `PairTune.near`; `Legal.holesApart`, the
  new switch `we.holesApart`, with `Context`), debug lines under `-Dwe.pairs.debug`, the tests, both switches'
  documentation, a warning on `docs/using/` that the sizes come from the net class. 337 tests pass, the nine
  bench boards are byte for byte the same, `tools/docs-check.sh` OK. The evidence: `notes/11-pairs.md`, the
  entry of 18:25. `day10/rr-z.jar` is the jar of this tree. Not pushed: the user pushes.
- **`mb-n10-h0` ended 19:04** (the mainboard with the designer's nine pairs locked, seed 0, 2:17 at heat 4):
  1209 of 1226, **KiCad 16 open**, all in signal nets, against 18 at the defaults and 20.4 with the pairs phase
  (`notes/11-pairs.md`, the entry of 19:05; in `notes/state.md`). One seed.
- **`mb-n10-o0` ended 21:42** (the router's own pairs of seed 0 locked, heat 4, 2:33): 1202 of 1227, **KiCad 23
  open** (22 signal, 1 plane), against `mb-n10-h0`'s 16 (`notes/11-pairs.md` 21:50, `notes/state.md`). One seed.
- **Running since 21:47: `mb-n10-h1`** (the designer's pairs locked, seed 1, heat 4, `-Xmx8g`, `rr-t.jar`, about
  2:20; the user agreed it before 0:00; end file `build/eval-2026-11-17/mb-n10-h1/fixed.end`, output
  `day10/fixed-h1.out`, then `kiopen.py mb-n10-h1`); taken out of `night10.sh`.
- **Committed as 5bcea82** (the evening, `notes/11-pairs.md` 19:05 and 19:15; not pushed): `plan/PairFit.java` (the warning before
  routing for pairs wider than the balls they start among stand apart), `--pair WIDTH GAP` in `Cli`,
  `plan/PairFitTest`, `docs/using/`, the notes. 341 tests pass; the nine bench boards and Glasgow's 29 pairs alone
  route as before byte for byte; `day10/rr-c2.jar` is the jar of this tree. Two trials for Glasgow's Z6 were taken out (`notes/tried.md`).
- **Committed (22:50): the trial `we.pairs.turn`** (off; `PairNets.turned`, `firstLegal`, `fanIn` with
  `turn`; documented with two pictures on `docs/switches/routing/`): a lead turned round the other's pad at a
  fanned-in end, the user's idea (21:20). Glasgow's pairs alone: Z6 and Z10 whole, Z11/Z9/Z8 then open
  (`notes/11-pairs.md` 22:20). With it off: Glasgow's 29 pairs alone and the nine bench boards byte for
  byte (`glown/goff`, `day10/bench14.sh`), 341 tests pass; a test of the turned lead added
  (`PairFanInTest.aLeadTurnedRoundTheOtherPad`, passes: 342).
- **The night is not started and starts only on the user's word** (the user, 21:30: they need the machine
  until 0:00 and say when to start; "you can run until 9:00"): `build/eval-2026-11-17/day10/night10.sh HHMM`
  with HHMM the last start of a pair of runs so that it ends by 9:00 (a pair at heat 8 about 1:15, Glasgow
  longer: 0730 or earlier). Two runs at a time at heat 8 under `-Xmx16g` when 40 GB are free, else one after
  the other (`date`, `free -g`, `pgrep java` first): `mb-n10-o1` + `glasgow-n10-hv`; `glasgow-n10-v` +
  `mb-n10-o2`; `-h2` + `-o3`; `-h3` + `-o4`; `-h4`. Its end file is `day10/night10.end`.
- **The goal of the coming period** (the user, 2026-12-10 23:00, `notes/decisions.md`): pairs routed properly
  first (T8); when that is acceptable, a new negotiation in which a pair is changed only if it reconnects
  properly (T8b in `notes/todo.md`).
- **Next after the night's figures** (T8 in `notes/todo.md`): if the locked form holds, the two stages (pairs
  first, the early stop with its message, then the rest). Open with the user: whether the corrected Glasgow
  becomes the test board in `boards-large/`; the neck as a default.

**Read `notes/state.md` first**: the baselines at today's defaults (the mainboard `mb-n7-d0`/`-d1`: 1224 / 1225 of
1243, KiCad 18 / 16 open; Glasgow `glasgow-n5-v`: 1313 / 1334, KiCad 19; the perturbed bench `build/perturb/N-def`)
and the pairs phase (T8) in one table. **`we.viaPitches=46` is the default** (195b257). **Pairs on whole boards
are not a gain yet**: the pairs' three trial switches (`we.pairs.viaAhead=-0.5`, `boneFirst`, `again`, 0c378ba)
bring the count most of the way back, but the mainboard lays 5 of 9 pairs (7 with pairs alone) and Glasgow none
(with `we.pairs.loose` too: KiCad 30 open against 19). **`again` needs more heap**: the mainboard at heat 8 took
22.6 GB under `-Xmx20g`.

**The night of 2026-12-09 and the morning after are committed** (the commit after 34a6330; the user: "Do
commit"): T10's trial (`plan/PlaneStubs.java`, `Router.planeStubs`, the switches' documentation),
`Drc.crossingAt`, the notes. The night's scratch is `build/eval-2026-11-17/day9/` (the jars
`rr-h` = 34a6330 to `rr-r`; `variants.py RUN...`, `kiopen.py RUN...`, `neckread.py`, `stubs/sub.sh`).

**The night's baseline** (`mb-n9-d0` / `-d1`, the jar of 34a6330) is `mb-n7-d0` / `-d1` byte for byte
(`notes/12-review-fixes.md`).

**`we.pairs.neck` without the FPGA's area** (`mb-n9-x0` to `-x4`, `notes/11-pairs.md`; the report `python3 -I
build/eval-2026-11-17/day9/neckread.py`): over five seeds the board counts of no neck (routed 1221.4 against
1221.2, KiCad 20.4 open against 20.8), ETH_TRD3 laid on 5 of 5 against 0, 38 pairs laid against 35. The neck
everywhere had 1219.2 and 23.0. To ask the user: whether the neck becomes a default with `NECK_U1` left out,
and how that area is told from the others without naming it.

**Pairs are judged against the pairs laid by hand** (the user, 2026-12-10, `notes/decisions.md`): a board with
pairs needs them, so the bar for the pairs phase is the board with its pairs locked and the rest routed, not
each net routed by itself. `build/eval-2026-11-17/day10/` has it: `pairs_fixed.py` makes `mbp/` (the test
board with the designer's nine pairs locked), `fixed.sh RUN SEED HEAT XMX` runs it, `check_fixed.sh RUNDIR` is
KiCad's check for it. **A locked trace now joins the pads it touches** (`Obstacle.wired`, `Context.wired`;
before, the router routed such a net a second time). `mb-n10-h0` (seed 0, heat 4) started 2026-12-10 16:47,
about 3:45; its end file is `mb-n10-h0/fixed.end`. The night of 2026-12-10 starts when the user says (about
22:00): more seeds of it (`notes/11-pairs.md`).

**Glasgow was tested with the wrong sizes** (found 2026-12-10, `notes/11-pairs.md`): its net class says a via
of 0.45 / 0.3 and pairs 0.2 wide with a gap of 0.25; its designers laid 1500 of 1532 vias at 0.3 / 0.2 and the
pairs 0.09 wide with a gap of 0.1. `boards-large/glasgow.*` is as it was; the copy with the designers' sizes
is `day10/glv/` (`glpv/` with their 29 pairs locked), and every Glasgow figure before that day is of the wrong
sizes. With them and four mends of that day (a pair's side and the other side's via, `pairs.wayOn`, the
meanders, `holesApart`) Glasgow's 29 pairs alone: all 16 of the FPGA laid as pairs, measured clean.

**The pairs' design** (the user, 2026-12-10, `notes/decisions.md`, T8 in `notes/todo.md`): pairs first on the
nearly empty board; a pair that cannot be laid ends the run with a message saying which, where and why (a
switch turns that off); a laid pair is never left open. The locked form is measured first: the night's set is
`day10/night10.sh [HHMM]` (the mainboard with the router's own pairs locked and with the designer's, five
seeds; Glasgow at the designers' sizes plain and with their pairs locked, with `day10/rr-z.jar`). It starts
on the user's word.

**T10 is parked** (the user, 2026-12-10: "Park T10, without any more runs"; `notes/state.md`,
`notes/14-own-vias.md`): the ceiling stands on two seeds, the trial `-Dwe.planes.stubs=true` stays in the tree,
off (the whole mainboard: KiCad 6 open in signal nets against 18, 56 in plane nets against none). Start no run
for it.

**A waiter tests for a run by its pid or its end file, never by `pgrep -f` on a text.** **The documentation and the
comments do not refer to the Python** (2035d67; the user, 2026-12-06: only the root page's line of history stays,
"all documentation must stand by itself"); nor to other programs or toolkits (2026-12-07). The scratch tools of
earlier days: `build/eval-2026-11-17/scratch-2026-12-06/` and `night7/` (`notes/boards.md`). The repository is to
become public (the user, 2026-12-03), so nothing secret goes into it.

## Working rules

- **Commits:** commit only when asked. A blank line after the subject; end the message with the attribution lines
  the session gives.
- **Determinism:** the router stays deterministic, with no cut-offs that depend on timing. A change meant only for
  speed gives byte-identical SES on every bench board. A change of the routing is judged over perturbed runs
  (`bench.Perturb`), never on one run; the mainboard over several seeds, variant by variant.
- **Long runs:** estimate a run before starting it (time a small one when unsure: a subset's time is not its
  net count); ask before anything that will run more than 30 minutes (the mainboard, perturbed sets). Never cap
  a run with `timeout`. A run that is sound but takes longer than expected, past the agreed end time: leave it
  and tell the user, who decides whether it may finish. A run that is going wrong or is no longer useful may be
  stopped (say so, and note it in the journal): that gives the time to something else (the user, 2026-12-10,
  replacing "never stop it" of 2026-12-06).
- **Memory:** the machine has 60 GB; the IDE and browsers take 30 to 42 GB. **While the user works, all runs
  together "not more than about 16GB"**: two 6 GB runs, or PCBWorld at 4 jobs (`pw.sh JAR RUN 4`); no perturbed
  set, no mainboard, no `bench2.sh` (5 x 6 GB) without asking. Every run gets at most `-Xmx8g`, subset runs
  `-Xmx4g`; a mainboard at `--heat 8` takes `-Xmx16g` and only with memory free (`free -g` first). Nights and agreed
  windows are as agreed then. Claude Code stops background commands when memory runs low. (Measurements:
  `notes/10-days-2026-11-22-to-12-03.md`, "Memory".)
- **Heap dump on out-of-memory (the user's requirement):** every test and every routing run gets
  `-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=DIR` (DIR must exist). The dump is as large as the heap in use:
  keep it out of git, delete it when done. The Gradle test tasks have it (`build/heapdumps`), `bench.Perturb` gives it
  to its child JVMs; add it by hand to any other `java` command, scratch tools included. For a histogram start
  `java` directly with `&` and use `$!` (not through `/usr/bin/time`).
- **KiCad files:** never hand-edit them; work on copies with the `.kicad_pro` beside them. Never write to the
  omnibone source repository. The CPArti files stay out of git (no licence).

## Build and check

- `./gradlew -q test fatJar` runs the tests (342 on 2026-12-10, all passing; about 6 minutes) and builds the jar.
- **Copy the jar before a long run**: a rebuild during the run would otherwise replace it.
- **Scratch tools:** the `javac` on the PATH is Java 21, the jar is built for Java 25: compile with
  `~/.gradle/jdks/eclipse_adoptium-25-amd64-linux.2/bin/javac`. A tool that needs package-private API (for example
  `Dogbone.lattice`) must be declared in that package.
- **Bench check (byte-identical SES):** route each board of `boards/` (ALU, Micromouse2026PCB, "RAM Selector
  Tree", "Word of RAM", blinkSP1, km11g-big, km11g-small, omnibone-bareboard, ulx3s) with the old and the new jar
  and compare the `.ses` files:

  ```
  java -Xmx6g -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=OUT -cp JAR to.etc.rr.bench.DumpRoute OUT/NAME.json "boards/NAME.dsn" \
       -o OUT/NAME.ses --workers 4 --portfolio 8 --quiet > OUT/NAME.log 2>&1
  ```

- **Mainboard run** (`--heat 4` under `-Xmx8g` about 3:45; `--workers 8 --heat 8` under `-Xmx16g` about half that
  (since R3, 34a6330, the workers cap how many of a heat run at once: `--workers 4 --heat 8` is no faster than
  heat 4), the same result on a board no variant completes; on a board the first heat completes a larger heat can change the result,
  so bench comparisons keep the default):

  ```
  /usr/bin/time -v java -Dwe.check.local=true -Xmx8g -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=OUT -Xlog:gc:file=OUT/gc.log -cp JAR to.etc.rr.bench.DumpRoute \
       OUT/mainboard.json boards-large/omnibone-mainboard.dsn -o OUT/mainboard.ses \
       --portfolio 8 --workers 4 [or: --workers 8 --heat 8] > OUT/mainboard.log 2>&1
  ```

  The last lines of the log give routed/open with causes, the dog-bones, the plane pads not reached, the plane
  groups and the SES measure. `local state check on: ...` comes from `-Dwe.check.local` and is not an error. The
  measure that counts is KiCad's (`tools/kicad_check.sh`, `notes/boards.md`).
