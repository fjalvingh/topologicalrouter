# WeaveEngine (Java)

A PCB autorouter. It reads a board as a Specctra DSN file, routes it, and
writes the traces back as a Specctra session (SES) that KiCad, or any tool that
speaks Specctra, imports.

This began as a port of the Python WeaveEngine in `../WeaveEngine` and has
been developed on its own since November 2026. The two route the same boards
to the same standard, not in the same way. The Python's design document is
the design document of this code too: it is where the algorithms were worked
out and measured. The aim is to bring WeaveEngine into
[Freerouting](https://github.com/freerouting/freerouting), so the engine is
kept free of UI and follows Freerouting's style.

How the router works: it plans the routing as topology first (which side of
each pad and trace every connection passes, in a triangulation of the board),
so traces never cross and always fit, and only then works out the geometry:
taut traces with the design rules' clearances, rounded corners and teardrops.
In detail: [`../WeaveEngine/docs/design.md`](../WeaveEngine/docs/design.md).

## Documentation

| Document | What it is for |
|---|---|
| this file | installing, running, settings, tests |
| [`docs/architecture.md`](docs/architecture.md) | how the code is put together: packages, the pipeline, data flow, threads |
| [`docs/development.md`](docs/development.md) | how to change the router: measuring, parity tests, fixtures, style |
| [`PORTING.md`](PORTING.md) | how the Python was translated, library by library and module by module, the end-to-end comparison, and what was changed when the Java went its own way |
| [`improvement-plan-1.md`](improvement-plan-1.md) | an assessment of route quality and vias, and the planned work |
| [`bench/results-java.md`](bench/results-java.md) | the Java against the Python on the six original boards of `boards/` |
| [`../WeaveEngine/docs/design.md`](../WeaveEngine/docs/design.md) | the design: algorithms, what was tried, what was measured |

## Requirements

- Java 25. Gradle fetches a matching toolchain itself to build with
  (`settings.gradle`, foojay resolver), but the installed start script and
  `java -jar` run with whatever `java` is on the path or in `JAVA_HOME`. A
  Java 21 there gives `UnsupportedClassVersionError ... class file version
  69.0`; point `JAVA_HOME` at a Java 25.
- No native code. The dependencies are JTS 1.20 (geometry), Tinfour 2.2
  (constrained Delaunay triangulation) and Gson 2.13 (settings files). The
  Python's compiled kernels (numba) are plain Java here.

## Building and running

```
./gradlew installDist                  # build/install/weaveengine/bin/weaveengine
./gradlew fatJar                       # build/libs/weaveengine-1.0.0-all.jar
./gradlew run --args='"boards/Word of RAM.dsn" -o out.ses'
./run ["boards/Word of RAM.dsn"]       # builds what changed, opens the application (with the board)
```

The one program is the command line, the desktop application and the
application's self-test, chosen by its arguments (`to.etc.weaveengine.Main`):

```
weaveengine board.dsn [-o board.ses] [--svg board.svg] [--kicad-pro board.kicad_pro]
weaveengine                            # the application
weaveengine --app board.dsn            # the application with a board open
weaveengine --self-test board.dsn [--ses out.ses] [--screenshot out.png] [--gpu]
java -jar build/libs/weaveengine-1.0.0-all.jar board.dsn
```

`weaveengine --help` lists every option, `weaveengine --version` prints the
version. After routing, the command line measures the written SES against the
rules and says whether it is clean, and names pads no trace can reach, each
with the reason. For every connection it leaves open, and every pad of a plane
net it cannot join to its plane, it says why: no room in a gap on its way (and
between what the gap lies, and whether the gap is taken, too narrow for the
trace, or was narrowed after a rule was broken there), traces across its way,
no way at all, a via that does not fit, a trace that broke a rule, no copper
of its plane within reach, no place for a plane via. A summary by the part that is in
the way follows, with what stands there: the router's own traces and vias,
which it could have put elsewhere, or the board's own pads, copper and edge,
which only a change of the board moves.

Differential pairs are recognised and reported on, but not yet routed as
pairs: each of the two nets is routed by itself, like any other net. Two nets
whose names differ only in a trailing `_P`/`_N` or `+`/`-` are a pair. With the
KiCad files beside the DSN, the pair's gap and width come from its net class
(`diff_pair_gap`, `diff_pair_width` in the `.kicad_pro`), and from the custom
rules the gap inside named rule areas (`diff_pair_gap`) and the skew limit
(`skew` with `within_diff_pairs`). The line after the rules says how many pairs
there are and what is asked of them. After the routing there is one line per
pair: whether both nets are routed, the length of each net's traces, its layers
and vias, and the difference of the two lengths against the skew limit.

### Using it with KiCad

1. In the PCB editor: **File → Export → Specctra DSN…** Save the `.dsn` next to
   the `.kicad_pcb` and `.kicad_pro`, with the same name, so WeaveEngine can
   read what a DSN leaves out: hole clearances and drill sizes, local
   clearances, text and drawings on copper, the true shape of custom pads, the
   board's minimum clearance and track width, the edge clearance, which of two
   overlapping zones has the copper.
2. Route: `weaveengine board.dsn`, or **Open DSN…** and **Route** in the
   application, where you can watch the routing take shape and **Stop** at
   any time, keeping the best result so far. Once a board is routed, **Route**
   reads **Improve** and goes on from the routing shown.
3. **Export SES…** (the command line writes it at once).
4. Back in KiCad: **File → Import → Specctra Session…**, refill the zones
   (**B**) and run the design rules check.

Copper pours are left to KiCad: a net that has a zone is not routed as traces.
A pad its pour does not reach gets a via beside it down to the pour, or a
short trace to a via of its net that stands in the pour already. These vias
are placed before the routing, while there is room for them, and the traces
go round them; a pad that had no place then is tried again when the board is
routed (`--fanout-last`: all of them only then, where the traces left room).
A pad no via can serve on the empty board (no copper of its plane within
reach, or no place beside the pad) is joined to its plane by a trace instead:
to the nearest via or pad of its net that stands in the plane, routed with
the signals at the width of the net's class, and narrower near the pad and
the via it ends on (`--no-branches` leaves such pads open). The result names
the pads joined this way.
Where zones of different nets overlap on a layer, the one with the higher
priority has the copper, as KiCad fills them: a plane does not count where
another net's zone lies over it, and no via is put there for it. The
priorities are in the `.kicad_pcb`, not in the DSN.

After the routing the result says what is left of each plane net, counted as
the CAD tool will count it once it fills the zones: each zone's fill is its
outline less the clearance round every trace, via and pad of another net,
less what is narrower than the zone's least width; a pad joined through a
thermal relief is joined by the spokes that are left; and the net's pads then
fall into groups, all but one of them open. A zone on a layer that carries
traces is cut by the traces routed through it, and the router does not act on
that yet: this is a report ("the plane nets as the routing leaves them", and
`planes` in the JSON of `DumpRoute`). The zone's clearance, least width and
thermal relief are read from the `.kicad_pcb`; without it the nets' own
clearance is used and every pad counts as joined solid. An estimate: on four
boards it is within a few connections of KiCad's own count.

A rule area that forbids vias and allows tracks (a `via_keepout` in the DSN)
takes no via of any kind; traces pass through it. A rule area that forbids
tracks and allows vias (a `wire_keepout`) is a keepout on the layers traces
are routed on: no trace enters it, and no via is put in it either, which is
more than it asks. On a power-plane layer, where no trace is routed, it is
left out.

The known limitations are the Python's, listed in
[`../WeaveEngine/README.md`](../WeaveEngine/README.md): keep the KiCad files
beside the DSN; one via size for the whole board; drawings on the Margin
layer are not board edge; always run KiCad's design rules check before
ordering. Unlike the Python, which routes every net at the largest clearance
of any class, this one keeps each net class's clearance (the larger of two
where two classes meet, as KiCad checks it), and reads the custom design rules
(`.kicad_dru`) beside the board: their clearance and track width rules, with
conditions on rule areas, courtyards, net classes, net names, the kind of
copper and the layer (a rule with any other condition is left out, and the
summary says so); the gap and skew rules of differential pairs are read for
the report on the pairs only, and length and the other constraints are left to
KiCad's check.

A trace keeps the width of its class, with three exceptions, each where it
ends on a single part or where a rule of the board says so. Inside a
fine-pitch part (a BGA's ball field) whose pads are too close for a trace of
the default width to pass between them, but not for one the board's minimum
width allows, the traces of the nets that have a pad inside its courtyard
(the part's own, or a capacitor's under it) are necked down in there; a trace
of another net keeps its width there, so none narrows, passes through and
widens again. A trace is no wider than the
pads it ends on while it is near them (a 2 mm supply trace on a 0.6 mm
resistor pad), as a designer necks the last stretch down; where a pad stands
at exactly its class's clearance from the pads beside it (a fine-pitch pin),
the end is narrower than the pad by what the routing margin needs. And a
branch that joins a single pad to its plane (below) is no wider than that
pad near it. The board's own minimum widths still hold, by place, as its
rules give them. `--no-narrowing` turns the first two off, `--no-ends` the
second alone; both need the KiCad board beside the DSN. A net whose width
cannot reach one of its pads even so keeps its width and that pad is left
open and named; `--narrow-nets` routes such a net narrower all along instead
(down to the board's minimum width).

Before routing, the balls of a BGA (an area array of pads) get dog-bone vias:
each ball from the array's third ring in whose net is routed, and each ball of
a net with a plane that the plane does not reach on the ball's own layer, gets
a via in one of the gaps between the balls round it (the one away from the
middle of the array if it is free and legal; a plane ball's via only where it
lands in the plane), joined to the ball by a short trace. The router routes the
ball's connections from the via, on any layer. A dog-bone of a routed net that
no trace ends at is left off the board. `--dogbone-depth N` sets the ring from
which balls get one, `--no-dogbone` turns it off.

A ball of the second ring (and of any ring that gets no dog-bone) can leave
only between the balls outside it, one trace to a channel. Its way out is laid
before routing, as a designer would: a short trace from the ball diagonally
into a channel and straight out along it to a pitch past the outer row, each
ball with a channel of its own, turned towards where its net goes. The router
routes the ball's connections from the end of that trace. This is done first,
so the dog-bone and plane vias keep clear of the channels in use. The balls
of the outer row get a trace straight out to the same line, so that every
ball out to the dog-bone depth has copper out of the array before the routing
starts. `--no-breakout` turns it off.

With `--breakout-back` the via of a dog-bone gets a way out as well, on the
far layer: between two columns of vias and straight out past the outer row,
where nothing on that side (the capacitors under the part) is in the way,
one to a channel; not a via whose net has more to join under the array
(another ball, a capacitor there). It is off by default: on the board it was
measured on the router does better finding its own way from those vias.

A ball whose connection stays open still gets a trace out of the array: from
the ball (or its dog-bone's via) through gaps that have room to a via just
outside the array, from which the connection can be finished by hand on any
layer. If the drawing of such a trace breaks a rule it is tried at the next
place, and where every gap on its way out is full the traces in them give way
if they can be put back elsewhere. The connection is still reported as
unrouted; the report names the balls that got such a trace and those that
have no way out, with the reason. `--no-escape` turns it off.

### Command line options

| Option | What it does |
|---|---|
| `-o, --output FILE` | the SES to write (default: the input's name with `.ses`) |
| `--layers L [L ...]` | layers to use (default: all in the DSN) |
| `--route-power-layers` | route traces on the layers the DSN declares as power planes too (default: vias pass through them and planes lie on them, but no trace) |
| `--svg FILE` | also write an SVG picture of the result |
| `--no-vias` | every connection stays on one layer |
| `--no-teardrops`, `--no-ses-teardrops` | no teardrops at all, or teardrops drawn but kept out of the SES |
| `--one-via` | one via where a trace wider than its via changes layer (default: one more for each via's width the trace has, at most four in all, beside it in the copper of both traces where they fit) |
| `--no-fanout`, `--fanout-last` | no vias joining pads to their net's plane, or those vias placed only when the board is routed (default: before the routing, and after it for the pads that had no place) |
| `--no-breakout` | no ways out laid before routing at a BGA (default: a stub from each ball of the outer rows, between the balls outside it, to past the outer row, from which it is routed). They leave what stays open easy to finish by hand; where the router gets the balls out by itself, fewer may stay open without them (PocketBeagle: about 7 open instead of 30) |
| `--breakout-back` | also a way out on the far layer from the via of a dog-bone, laid before routing (default: off) |
| `--pours-as-planes` | every zone is a plane that joins what it reaches (default: on a layer that carries traces, a zone round other nets' pads is a flood that joins nothing for certain, and one round two or more of its own pads and nothing else is an island of its net that other nets keep out of; a net with islands only is routed as traces, its islands pads of it) |
| `--no-ends` | a trace wider than a pad it ends on keeps its width up to the pad (default: near the pad it is no wider than the pad) |
| `--no-branches` | a pad of a plane net that no via can join to its plane is left open (default: a trace joins it to a via or pad in the plane) |
| `--no-escape` | a BGA ball whose connection stays open gets no trace out of the array to a via (default: it gets one where there is room) |
| `--no-dogbone`, `--dogbone-depth N` | no dog-bone vias under BGAs before routing, or the ring of the array from which balls get one (default 3) |
| `--no-narrowing` | every trace at its class's width: no neck inside a BGA for the nets that end there, no narrower end on a small pad |
| `--narrow-nets` | a net whose width cannot reach one of its pads is routed narrower all along (default: a trace is narrowed only where it ends; such a pad is left open) |
| `--edge-clearance MM`, `--kicad-pro FILE` | the copper-to-edge clearance, or the KiCad project to take it from |
| `--trace-width MM`, `--clearance MM`, `--via DIAMETER DRILL` | override the DSN's rules (`--clearance` sets one clearance for every net, its class's or not) |
| `--ignore-keepouts` | drop the DSN's keepout areas |
| `--margin MM` | extra clearance routed with, so nothing sits on a limit (default 0.001) |
| `--workers N` | threads (default: all cores; 1 = no parallelism) |
| `--portfolio N` | routing variants raced per pass, the best kept (default: one per worker, at most 8; 1 = off) |
| `--heat N` | variants raced at once (default 4). Each works on one thread and holds a routing of the whole board, so a larger heat is faster on a machine with cores to spare and takes that much more memory (a large board: about 2 GB of heap per variant). A board the first heat connects completely ends there, so on such a board a larger heat lets more variants compete and the result can differ |
| `--fast` | quicker and less thorough: what costs most time for what it gains is left out (at most 2 variants raced unless `--portfolio` says otherwise; the repair rips a wire of an over-full gap without first trying it elsewhere, and does not negotiate again after a rule was broken), and more connections may stay open. Without it the router does all it can |
| `--quiet`, `--seed N` | no progress bar; the random seed (it changes nothing by itself, see the design, section 22) |

A few behaviours are set by Java system properties (`-D...`), each on or off
by default as said: `we.severity` (on: a rule the KiCad project sets to
"ignore" is not kept), `we.bridge` (on: a pad no trace can leave joined by a
straight trace to the nearest pad of its net), `we.exact.early` (on: the
drawing mended where it falls short of the rules by at most 5 um),
`we.padArcs` (on: a pad with rounded corners is taken as large as its copper
is, not as the polygon the DSN gives, which lies a few um inside it; this is
what lets a margin as small as the default pass KiCad's DRC), `we.roundPads`
(on: a round pad's 16-sided polygon lies with a side, not a corner, towards
its neighbours in a row, a column or a diagonal, so the gap between two balls
is measured as it is), `we.bridge.merged` (on: two pads of one net so near
that no trace passes between them are joined by a straight trace, where that
takes no room from anything else), `we.endsAlways` (on: a trace wider than the
pad it ends on is narrowed there also on a board whose KiCad files hold no
local rules), `we.viaWideEnd` (on: a via keeps other traces as far off as the
trace of its net that ends on it needs, where that trace is wider than the
via), `we.neckShut` (on: where a part's pads cannot be reached at the normal
width, the traces that end inside its courtyard are narrowed in there, never
below the board's minimum width), `we.grownBase` (on: near the edge of a rule
area a gap's room is counted for the trace width its copper was grown for),
`we.endsLeast` (on: a trace's end on a pad narrower than the board's normal
trace may be as narrow as the board's minimum width), `we.cornerCut` (on: a
square corner of the copper as the map grows it is cut where the round offset
is, so the gap between two pads' corners is measured as it is),
`we.arrayMarks` (on: a ball-grid part is taken for an array also where its
footprint has corner marks of no net off the lattice), `we.planes.count` (on:
the report on the plane nets, see above); off and still being judged:
`we.exact`, `we.exitEdge`, `we.inflateRound=8` with `we.inflateRoundAll`,
`we.wideNarrow=1` (a trace wider than the board's normal one pays for each gap
that only a normal trace fits), `we.atRule` (a passage that is exactly as wide
as the rules ask takes its trace: the map and the capacity at the rule itself,
the margin kept where there is room for it), `we.planes.join` (a group of a
plane net's pads that the routing has cut off from the rest is routed to it as
a connection), `we.giveBack.drawn` (room given back to narrowed gaps only if
the board then still draws cleanly), `we.replan.more=N` (a connection planned
again may take N more vias where each saves much trace) and `we.planes.dear=K`
(another net's trace counts K times its length on a layer that holds a plane
net's only pour).

Options may be abbreviated to a unique prefix and written `--opt=value`, as
with Python's argparse.

## Settings

The application's **Settings…** shows every setting with a description,
grouped as Routing, Rules, Teardrops and View, and the design rules found in
the DSN, warning about any the board does not give (above all the edge
clearance, which no DSN carries). Settings are kept in `settings.json`: beside
`settings.gradle` when run from the build, beside the installed program's
`lib/` or jar, else in the user's configuration folder (`Settings.defaultPath`).
The file is the Python's, byte for byte, so one file serves both programs.
`timings.json` beside it remembers how long each board took, for the estimate
of the time left.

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
[`docs/development.md`](docs/development.md).

## Benchmarks

```
java -cp build/libs/weaveengine-1.0.0-all.jar to.etc.weaveengine.bench.Run [--experiments] [--write]
java -cp build/libs/weaveengine-1.0.0-all.jar to.etc.weaveengine.bench.Perf
java -cp build/libs/weaveengine-1.0.0-all.jar to.etc.weaveengine.bench.DumpRoute out.json board.dsn [options]
java -cp build/libs/weaveengine-1.0.0-all.jar to.etc.weaveengine.bench.Perturb [--out DIR | --compare A B]
```

`Run` routes every board of `boards/` and records completion, length ratio,
vias and time (`--experiments` runs the design's E1 to E5 comparisons);
`Perf` measures the section 16 performance targets; `DumpRoute` dumps a
routing for the comparison with the Python (`tools/compare_routes.py`);
`Perturb` routes every board over nine small perturbations in parallel and
compares two such sets, which is how a change of the routing is judged
(`docs/development.md`). The results to date are in `bench/results-java.md`,
and those of the route-quality work in `improvement-plan-1.md`.

## Using it as a library

```java
Design design = Dsn.readDsn("board.dsn");             // the board, rules, nets
Kicad.apply(design, Kicad.readKicad("board.dsn"));    // what the .kicad_pcb/.kicad_pro beside it add
Settings settings = Settings.load();
RoutingResult result = Router.routeBoard(design.board,
    Router.args().options(new Options()).workers(8));
Ses.writeSes(design, result, "board.ses");
Check.Measured m = Check.measure(design, "board.ses"); // the written file against the rules
```

`Cli.prepare` and `Cli.route` do exactly this with the command line's options
and notes; `Session.Job` runs it on a thread with live events and cancel, for
a front end. `Router.Args.stop` stops a run at its next progress report
without changing its result; `Router.Args.resume` goes on from an earlier
result's `kept` routing. Progress and events arrive through `plan.Progress` and
`plan.Events`. The classes and their roles are in
[`docs/architecture.md`](docs/architecture.md).

## How this was made

Most of WeaveEngine, the Python and this port, was written by large language
models (Anthropic's Claude, in Claude Code), directed, reviewed and tested by
the project's author. Every change was checked against real boards and
KiCad's own design rules check, but you should know how it was made when you
decide how far to trust it: run KiCad's DRC before you send a board to be
made.

## License

WeaveEngine is free software under the GNU General Public License, version 3
or (at your option) any later version: see [LICENSE](LICENSE).
