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
too. Read the part you need, not all of it.

**The documentation is published** as part of the user's website (sigeto, `~/git/fjalvingh.github.io`, its
section `software/rubberrouter/` holds an `include.txt` with this repository's `docs/`; not to be pushed while it
is a local path). So `docs/` has one directory with an `index.md` a page, the pictures beside it, menu order by
front matter (`menu: sort:` from 10 by 10), and links that stay inside `docs/`. Only how the router is used and
how it works goes there. Check with `tools/docs-check.sh [OUTDIR]`.

## Now (2026-12-03, evening)

Nothing is running. Everything is committed and pushed (751bce1); the repository is to become public (the user,
2026-12-03), so nothing secret goes into it.
**The night's runs are prepared and wait for the user's word** (`state.md`, "Waiting for the user"; said: about
0:00 to Saturday 2026-12-05 10:00). **On Saturday 2026-12-05 ask the stored question** (the same place).

## Working rules

- **Commits:** commit only when asked. A blank line after the subject; end the message with the attribution lines
  the session gives.
- **Determinism:** the router stays deterministic, with no cut-offs that depend on timing. A change meant only for
  speed gives byte-identical SES on every bench board. A change of the routing is judged over perturbed runs
  (`bench.Perturb`), never on one run; the mainboard over several seeds, variant by variant.
- **Long runs:** ask before anything that runs more than 30 minutes (the mainboard, perturbed sets).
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

- `./gradlew -q test fatJar` runs the tests (265 on 2026-12-03, all passing; about 7 minutes) and builds the jar.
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
