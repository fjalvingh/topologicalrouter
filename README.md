# RubberRouter

RubberRouter (`rr` for short) is a PCB autorouter. It reads a board as a Specctra DSN file, routes it, and
writes the traces back as a Specctra session (SES) that KiCad, or any tool that
speaks Specctra, imports.

**Not ready for production use.** RubberRouter is work in progress: it changes from day to day, its
options and switches may change or go without notice, and its results are still being measured against
real boards. Check whatever it gives you with KiCad's design rules check before you have a board made.

This began as a port of the Python WeaveEngine and has been developed on its
own since November 2026. The two route the same boards to the same standard,
not in the same way. The aim is a KiCad plugin, so that a board can be routed
from inside KiCad.

How the router works: it plans the routing as topology first (which side of
each pad and trace every connection passes, in a triangulation of the board),
so traces never cross and always fit, and only then works out the geometry:
each trace pulled taut like a rubber band (hence the name), with the design
rules' clearances, rounded corners and teardrops. In detail:
[how the router routes](docs/routing-explained/index.md).

## What it routes

Three boards of `boards/` as the router leaves them, drawn by its own `--svg` (`rr board.dsn --svg out.svg`; the
top layer red, the bottom blue). Each connection is routed and the session file checks clean against the board's
rules; the figures are one run of the defaults on 2026-12-03.

![km11g-big: 396 of 396 connections, 308 vias, 4.5 minutes](screenshots/km11g-big.png)

*km11g-big*, a dense two-layer board of the km11-2 project: 396 of 396 connections, 308 vias, 4.5 minutes.

![ALU: 409 of 409 connections, 2 vias](screenshots/ALU.png)

*ALU*, a large through-hole board: 409 of 409 connections, 2 vias, 18 seconds.

![blinkSP1: 58 of 58 connections, 31 vias](screenshots/blinkSP1.png)

*blinkSP1*, surface-mount parts at fine pitch: 58 of 58 connections, 31 vias, 15 seconds.

## Documentation

The documentation of the router, how it is used and how it works, is in
[`docs/`](docs/index.md); it is also published as part of a website, which is
why each page is a directory with an `index.md`:

| Document | What it is for |
|---|---|
| [`docs/using/`](docs/using/index.md) | running it, the KiCad workflow, what it does with a board, the command line options, settings, the library |
| [`docs/routing-explained/`](docs/routing-explained/index.md) | how the router routes, step by step, with pictures |
| [`docs/architecture/`](docs/architecture/index.md) | how the code is put together: packages, the pipeline, data flow, threads |
| [`docs/switches/`](docs/switches/index.md) | the `-Dwe.*` switches, by group, with drawings: what each does, its default, where it stands |
| [`docs/mathematics/`](docs/mathematics/index.md) | the mathematics behind it: whose work each step of the router rests on |

For working on the router:

| Document | What it is for |
|---|---|
| [`DEVELOPMENT.md`](DEVELOPMENT.md) | how to change the router: measuring, parity tests, fixtures, style |
| [`notes/state.md`](notes/state.md) | where the work stands: each board's baseline, the candidate switches; with `todo.md`, `decisions.md`, `tried.md`, `boards.md` beside it |
| [`notes/`](notes/README.md) | the journal: every measurement, night by night |

## Building

Java 25 (see [the requirements](docs/using/index.md#requirements)).

```
./gradlew installDist                  # build/install/rr/bin/rr
./gradlew fatJar                       # build/libs/rr-1.0.0-all.jar
./gradlew run --args='"boards/Word of RAM.dsn" -o out.ses'
./run ["boards/Word of RAM.dsn"]       # builds what changed, opens the application (with the board)
```

How to run it, and what it does with a board: [`docs/using/`](docs/using/index.md).

## Tests

```
./gradlew test                         # everything but the tests tagged slow or app (a few minutes)
./gradlew test -PincludeSlowTests      # also the tests tagged slow
./gradlew testSlow                     # only the slow ones: a real board, end to end
./gradlew testApp                      # the application in a real window (needs a display)
```

The tests build small boards and check what the router must do with them;
`plan.PlanTest` checks that the planning phases decide the same whatever the
number of worker threads; a few compare the reader and the geometry with
fixtures the Python dumped when the port was made. See
[`DEVELOPMENT.md`](DEVELOPMENT.md).

## Benchmarks

```
java -cp build/libs/rr-1.0.0-all.jar to.etc.rr.bench.Run [--experiments] [--write]
java -cp build/libs/rr-1.0.0-all.jar to.etc.rr.bench.Perf
java -cp build/libs/rr-1.0.0-all.jar to.etc.rr.bench.DumpRoute out.json board.dsn [options]
java -cp build/libs/rr-1.0.0-all.jar to.etc.rr.bench.Perturb [--out DIR | --compare A B]
```

`Run` routes every board of `boards/` and records completion, length ratio,
vias and time (`--experiments` runs the design's E1 to E5 comparisons);
`Perf` measures the section 16 performance targets; `DumpRoute` routes one
board and writes what came out as JSON beside the SES, the tool behind every
measurement; `Perturb` routes every board over nine small perturbations in
parallel and compares two such sets, which is how a change of the routing is
judged (`DEVELOPMENT.md`). Where each board stands is in
`notes/state.md`, and every measurement in the journal, `notes/`.

## Using it as a library

See [`docs/using/`](docs/using/index.md#using-it-as-a-library).

## How this was made

Most of RubberRouter, and of the Python WeaveEngine it came from, was written by large language
models (Anthropic's Claude, in Claude Code), directed, reviewed and tested by
the project's author. Every change was checked against real boards and
KiCad's own design rules check, but you should know how it was made when you
decide how far to trust it: run KiCad's DRC before you send a board to be
made.

## License

RubberRouter is free software under the GNU General Public License, version 3
or (at your option) any later version: see [LICENSE](LICENSE).
