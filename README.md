# RubberRouter

RubberRouter (`rr` for short) is a PCB autorouter. It reads a board as a Specctra DSN file, routes it, and
writes the traces back as a Specctra session (SES) that KiCad, or any tool that
speaks Specctra, imports.

This began as a port of the Python WeaveEngine in `../WeaveEngine` and has
been developed on its own since November 2026. The two route the same boards
to the same standard, not in the same way. The Python's design document is
the design document of this code too: it is where the algorithms were worked
out and measured. The aim is to bring RubberRouter into
[Freerouting](https://github.com/freerouting/freerouting), so the engine is
kept free of UI and follows Freerouting's style.

How the router works: it plans the routing as topology first (which side of
each pad and trace every connection passes, in a triangulation of the board),
so traces never cross and always fit, and only then works out the geometry:
each trace pulled taut like a rubber band (hence the name), with the design rules' clearances, rounded corners and teardrops.
In detail: [`../WeaveEngine/docs/design.md`](../WeaveEngine/docs/design.md).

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
| [`PORTING.md`](PORTING.md) | how the Python was translated, library by library and module by module, the end-to-end comparison, and what was changed when the Java went its own way |
| [`improvement-plan-1.md`](improvement-plan-1.md) | an assessment of route quality and vias, and the planned work |
| [`bench/results-java.md`](bench/results-java.md) | the Java against the Python on the six original boards of `boards/` |
| [`notes/`](notes/README.md) | the journal: every measurement, night by night |
| [`../WeaveEngine/docs/design.md`](../WeaveEngine/docs/design.md) | the design: algorithms, what was tried, what was measured |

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
`Perf` measures the section 16 performance targets; `DumpRoute` dumps a
routing for the comparison with the Python (`tools/compare_routes.py`);
`Perturb` routes every board over nine small perturbations in parallel and
compares two such sets, which is how a change of the routing is judged
(`DEVELOPMENT.md`). The results to date are in `bench/results-java.md`,
and those of the route-quality work in `improvement-plan-1.md`.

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
