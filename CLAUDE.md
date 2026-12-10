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
| `notes/todo.md` | The numbered to-do list (T1 to T31), the only copy |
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

## Now (2026-12-10, 23:30)

Kept short on purpose (the user, 2026-12-10: the tokens): the detail is in `notes/state.md` (read it first),
`notes/todo.md`, `notes/decisions.md` and the journal `notes/11-pairs.md`. Replace this list, do not append.

- **The goal** (the user, 2026-12-10): pairs laid acceptably first (T8), then a negotiation that moves a pair
  only if it reconnects properly (T8b). "Acceptable": every pair whole and clean, or the run stops saying
  which, where and why; coupling and skew as now; what the pairs cost the rest is measured by the other nets'
  lines crossing a kept pair (`day10/tools` `cli.PairBlock`), to be checked against the night's open counts.
- **Committed and not pushed:** 5bcea82 (`PairFit`, `--pair`), 661d8fe (the trial `we.pairs.turn`, off),
  910f92a (notes). The user pushes and rebuilds the site.
- **Running: `mb-n10-h1`** (the designer's pairs locked, seed 1, heat 4, 9.5 GB, from 21:47, about 0:10; end
  file `build/eval-2026-11-17/mb-n10-h1/fixed.end`).
- **The night starts on the user's word** ("you can run until 9:00"): `build/eval-2026-11-17/day10/night10.sh
  HHMM`, HHMM the last start of a pair of runs (0730 or earlier); `date`, `free -g`, `pgrep java` first. Runs:
  `mb-n10-o1` + `glasgow-n10-hv`; `glasgow-n10-v` + `mb-n10-o2`; `-h2` + `-o3`; `-h3` + `-o4`; `-h4`. End file
  `day10/night10.end`. **Watch it cheaply:** one background waiter per pair of runs (on the runs' `fixed.end`
  files), and at each wake-up one call: `python3 -I build/eval-2026-11-17/day10/nightreport.py RUN...` (routed,
  KiCad open signal/plane, time, the crossing measure, the open nets that cross a kept pair). Evaluate and act
  on it as before; write each result into `notes/11-pairs.md`.
- **Next:** T8's pairs-first stage (the pairs routed alone and kept, the stop with its message, the too-short
  rule), then Glasgow's remaining failures and where the pairs lie (ETH_TRD0 at J1603 first). T31: a night
  that evaluates itself (a script starts `claude -p` when runs end), to build and try in the day.
- **Open with the user:** whether the corrected Glasgow becomes the test board in `boards-large/`; the neck as
  a default without `NECK_U1`.

**Standing:** T10 is parked (start no run for it). A waiter tests for a run by its pid or its end file, never by
`pgrep -f` on a text. The documentation and the comments do not refer to the Python, nor to other programs or
toolkits; the repository is to become public, so nothing secret goes into it. Scratch of earlier days:
`notes/boards.md`.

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
