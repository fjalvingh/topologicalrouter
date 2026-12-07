# RubberRouter (`rr`): notes for continuing work

RubberRouter, `rr` for short, is a topological PCB autorouter in Java (package `to.etc.rr`, program `rr`, jar
`build/libs/rr-1.0.0-all.jar`, environment `RR_OPTS`, `RR_WORKERS`, `RR_CHECK_UNDO`). It began as a port of the
Python WeaveEngine (`../WeaveEngine`), whose name it carried until 2026-12-03; the journal still says WeaveEngine.
The `-Dwe.*` switches keep their prefix, and the SES and DSN files still say `host_cad weaveengine`. **Jars built
before the rename (all of `build/eval-2026-11-17/`) have the classes as `to.etc.weaveengine.*`; the scripts there
name that package.** The aim after the routing work is a KiCad plugin.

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

## Now (2026-12-06, evening)

**The night of 2026-12-06 to 07** (agreed, from 22:15; waiter `night6/go.sh` started again after the reboot,
`night6/night.sh`): the via price (T26) `-Dwe.viaPitches=46 -Dwe.viaPitches.late=8` on the mainboard (seeds 0,
1, `mb-n6-l0/l1`) and Glasgow (`glasgow-n6-l`), against night5's controls; and the whole mainboard with pairs
(`mb-n6-p0`, the user's request). All four with `night6/rr-via.jar` = c7eb7ea with `night6/via-late.patch`
alone (the review's fix of `viaPitches.late`, asked for that evening; the rest of the review's fixes are not in
it). Results in `night6/night.out` and
the run directories. **Glasgow (`glasgow-n6-l`) was killed at 22:26 for want of memory (my fault:
`notes/12-review-fixes.md`, the last entry) and started again at 22:28 outside `night.sh`**: its line is in
`night6/glasgow-l.out`. **After them** `night6/after.sh` runs by itself (`night6/after-go.sh`): the mainboard
with 0c584cd's jar (`mb-n6-a0`: must equal `mb-n6-l0`; the first run with the state check that reports) and
with the five `we.x.*` corrections (`mb-n6-x0`, `-x1`, and `glasgow-n6-x` if memory allows); results in
`night6/after.out`. **Also queued that night** (`notes/12-review-fixes.md`, the last entry): `night6/gap.sh` (three corner runs at U8
of the trial switch `we.pairs.viaAhead`, jar `u8/rr-ahead.jar`, worktree `../rr-turn`; `gap.out`), `night6/test-go.sh`
(the tests of the comments' rewrite; `test-go.out`), `night6/late.sh` after `after.sh` (the bench's times old against
new, `fix1/quiet1/`; `late.out`). **Uncommitted:** the documentation and 99 source files' comments without the Python
(comments only; commit when the user asks, after reading `test-go.out`). Before 22:15 after a reboot: `pgrep -af night6/go.sh`, and if it is gone start it again
(`nohup bash build/eval-2026-11-17/night6/go.sh > build/eval-2026-11-17/night6/go.out 2>&1 &`). **Next morning:** read them (`t28/sum.sh`, KiCad's counts), journal them in
`notes/09-stock-taking.md` (via) and `notes/11-pairs.md` (pairs), then propose the via default to the user.

**The review's fixes (2026-12-06 evening, 8e0a897; `notes/12-review-fixes.md`):** speed and corrections with
the bench byte-identical (the control is now `build/perturb/R-def`); **blinkSP1 is routed inside its own
outline and is no longer a board the defaults complete** (2 of 9 runs; there 46 pitches from the first round
does best, so `late` has lost its reason: `notes/state.md`); six corrections behind `we.x.*` switches, judged
on the bench that evening, waiting for the user and a mainboard night; `we.placeLog` (uncommitted with the
last journal entries). Owed: the bench's times old against new on a quiet machine (`fix1/bench.sh`,
`base.jar` against the current jar, one board at a time); a mainboard subset with the state check (T3).

**The pairs phase (T8)** after the day of 2026-12-06 (`notes/11-pairs.md`, the last five entries): round
meanders (`pairs.tune.round`); ETH_TRD1 laid again (`pairs.startTurn`; `PairCheck` by copper and by circles);
the mainboard's pairs alone 36/39, 8 of 9, KiCad no error. **Next: Glasgow's escape at U8 with pairs**:
reproduced (`scratch-2026-12-06/u8/`: the LVDS corner, 50 nets, 38 open at U8 with pairs, 2 without), but a
run with pairs takes 40 min (6 without). Why is found (2026-12-06 evening): the join was 18 minutes of the
whole board (mended), and in the corner 58 % is plans of the wide nets refused for turning back at a via and
planned again (`u8/sub2.sh`, `-Dwe.placeLog=true`). Next: stop those plans being made (the user to choose
how), which should also give the test under 30 minutes. The scratch tools of these days:
`build/eval-2026-11-17/scratch-2026-12-06/` (`notes/boards.md`). The repository is to become public (the user,
2026-12-03), so nothing secret goes into it.

## Working rules

- **Commits:** commit only when asked. A blank line after the subject; end the message with the attribution lines
  the session gives.
- **Determinism:** the router stays deterministic, with no cut-offs that depend on timing. A change meant only for
  speed gives byte-identical SES on every bench board. A change of the routing is judged over perturbed runs
  (`bench.Perturb`), never on one run; the mainboard over several seeds, variant by variant.
- **Long runs:** estimate a run before starting it (time a small one when unsure: a subset's time is not its
  net count); ask before anything that will run more than 30 minutes (the mainboard, perturbed sets). A run that
  takes longer by accident is fine: never stop it, never cap it with `timeout` (the user, 2026-12-06).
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

- `./gradlew -q test fatJar` runs the tests (298 on 2026-12-06, all passing; about 7 minutes) and builds the jar.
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

- **Mainboard run** (`--heat 4` under `-Xmx8g` about 3:45; `--heat 8` under `-Xmx16g` about half that, the same
  result on a board no variant completes; on a board the first heat completes a larger heat can change the result,
  so bench comparisons keep the default):

  ```
  /usr/bin/time -v java -Dwe.check.local=true -Xmx8g -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=OUT -Xlog:gc:file=OUT/gc.log -cp JAR to.etc.rr.bench.DumpRoute \
       OUT/mainboard.json boards-large/omnibone-mainboard.dsn -o OUT/mainboard.ses \
       --workers 4 --portfolio 8 [--heat 8] > OUT/mainboard.log 2>&1
  ```

  The last lines of the log give routed/open with causes, the dog-bones, the plane pads not reached, the plane
  groups and the SES measure. `local state check on: ...` comes from `-Dwe.check.local` and is not an error. The
  measure that counts is KiCad's (`tools/kicad_check.sh`, `notes/boards.md`).
