---
menu:
  sort: 10
---
# Using the router

RubberRouter (`rr`) reads a board as a Specctra DSN file, routes it, and writes the traces back as a Specctra session
(SES) that KiCad, or any tool that speaks Specctra, imports. This page says how to run it, what it does with a
KiCad board, and what its options are. How to build it is in the repository's README.

## Requirements

- Java 25. Gradle fetches a matching toolchain itself to build with
  (`settings.gradle`, foojay resolver), but the installed start script and
  `java -jar` run with whatever `java` is on the path or in `JAVA_HOME`. A
  Java 21 there gives `UnsupportedClassVersionError ... class file version
  69.0`; point `JAVA_HOME` at a Java 25.
- No native code. The dependencies are JTS 1.20 (geometry), Tinfour 2.2
  (constrained Delaunay triangulation) and Gson 2.13 (settings files).

## Running

The one program is the command line, the desktop application and the
application's self-test, chosen by its arguments (`to.etc.rr.Main`):

```
rr board.dsn [-o board.ses] [--svg board.svg] [--kicad-pro board.kicad_pro]
rr                                     # the application
rr --app board.dsn                     # the application with a board open
rr --app board.dsn --ses board.ses     # ... routing it, and bringing the routing back to board.ses
rr --self-test board.dsn [--ses out.ses] [--screenshot out.png] [--gpu]
java -jar build/libs/rr-1.0.0-all.jar board.dsn
```

`rr --help` lists every option, `rr --version` prints the
version. After routing, the command line measures the written SES against the
rules and says whether it is clean: every trace and via against the copper of
other nets, the keepouts and the board edge, the widths, and whether anything
lies off the board. For a gap that breaks a rule the line gives the two nets,
the layer and the place. It names pads no trace can reach, each
with the reason. For every connection it leaves open, and every pad of a plane
net it cannot join to its plane, it says why: no room in a gap on its way (and
between what the gap lies, and whether the gap is taken, too narrow for the
trace, or was narrowed after a rule was broken there), traces across its way,
no way at all, a via that does not fit, a trace that broke a rule, no copper
of its plane within reach, no place for a plane via. A summary by the part that is in
the way follows, with what stands there: the router's own traces and vias,
which it could have put elsewhere, or the board's own pads, copper and edge,
which only a change of the board moves.

The exit status says how the run ended, for scripts:

| Status | Meaning |
|---|---|
| 0 | every connection routed, every pad reached, and the written SES measured clean |
| 1 | the SES is clean, but a connection is open or a pad cannot be reached; or the board could not be read |
| 2 | a wrong command line |
| 3 | the written SES breaks a rule (the last line says `VIOLATIONS`): not to be used as it is |

### Differential pairs

!i Differential pairs are recognised and reported on, but by default not routed as
!i pairs: each of the two nets is routed by itself, like any other net. Routing
!i them as pairs is being tried: `-Dwe.pairs=true` ([the switch](../switches/routing/index.md#differential-pairs-as-pairs-pairs)).

Two nets
whose names differ only in a trailing `_P`/`_N` or `+`/`-` are a pair. With the
KiCad files beside the DSN, the pair's gap and width come from its net class
(`diff_pair_gap`, `diff_pair_width` in the `.kicad_pro`), and from the custom
rules the gap inside named rule areas (`diff_pair_gap`) and the skew limit
(`skew` with `within_diff_pairs`). `--pair WIDTH GAP` gives every pair another
width and gap for one run. The line after the rules says how many pairs
there are and what is asked of them.

Where pairs start among the balls of an array and are wider, with their
clearance, than two balls stand apart, a warning follows that line, with the
figures: "16 pairs start among the pads of U8, which stand 0.480 mm apart, and a
pair with its clearance is 0.850 mm wide (traces of 0.2, a gap of 0.25, a
clearance of 0.1 on each side): none passes between two of those pads". Such
pairs leave the array only from its outer rows or through vias. Often the
cause is the net class and not the board: a class that asks wider pairs than
the board is meant to be made with. After the routing there is one line per
pair: whether both nets are routed, the length of each net's traces, its layers
and vias, the difference of the two lengths against the skew limit (0.13 mm
where the board gives none, with a warning that the default is taken), and the
share of its length at its gap (coupled) and within five gaps (together).

With `-Dwe.pairs=true` each pair is routed as one trace as wide as the pair and
split into its two traces after the routing, at the pair's gap all the way,
changing layer through two vias side by side, where the route turns by no more
than a quarter (the trace on the outside of the turn bends round the other
net's via). Where an end's two pads are not
side by side (a pin between them, two balls of a grid), each net leaves its pad
by a short lead of its own to the place where the pair starts; where a net has
more than two pads or no such place is found, the pair starts at a place in
front of the part and its nets' pads are routed to it as ordinary traces. A
pair outranks a single net where the two compete for room. After the routing
the shorter trace of a pair whose lengths differ by more than its skew limit
gets a meander, the lengths measured as KiCad measures them; a pair laid as a
pair gets no teardrops, whose tracks KiCad would count in its lengths. Before a pair is kept, its two traces, their leads and vias are
measured as they will be drawn against all other copper, by the rules that hold
where each piece is (the custom rules as well as the classes). The pair's line
says how it was laid ("routed as a pair, 1 via pairs, from a port at one end,
tuned") or why not ("its copper comes 0.1510 mm from pad C40-1 where the rules
ask 0.2000").

Where a rule area's custom rules give the pair another gap (KiCad's neck-down at the pins:
`diff_pair_gap` and `track_width` inside a named area), the pair is laid at the full gap
there unless `-Dwe.pairs.neck=true` ([the switch](../switches/routing/index.md#we-pairs-neck),
being tried): then it is routed and drawn narrower inside the area, as the rules allow.

!w A pair that cannot be laid as a pair is reported, its line saying why ("P and N
!w would cross at an end", "no place near them to meet", "its copper comes 0.1510 mm
!w from pad C40-1"). What happens to its two nets depends on the pair: one whose pads
!w all lie within 5 mm of each other ([`pairs.short`](../switches/routing/index.md#we-pairs-short))
!w is routed as two loose nets with a warning; a longer one is left open, both its nets,
!w unless `-Dwe.pairs.loose=true` ([the switch](../switches/routing/index.md#we-pairs-loose))
!w routes it as two loose nets too. With `-Dwe.pairs.again=true`
!w ([the switch](../switches/routing/index.md#we-pairs-again), being tried) the pairs that
!w stay open in the routing are routed once more as loose nets, and the routing with the
!w fewest open connections is kept.
!w With `-Dwe.pairs.swap=true` P and N may change places at a connector where an
!w end would otherwise face away from the other; the routing cannot change the
!w netlist, so the line says where to swap them, and until then KiCad finds the
!w two nets shorted there.

## Using it with KiCad

### The plugin

The plugin routes the board open in KiCad's PCB editor and brings the traces back into it: a button on
the toolbar and **Tools → External Plugins → RubberRouter**. It needs Java 25 or later; the router comes
with it.

!w The first version (2026-12-08). Its steps were tried outside the editor: on a small board the whole way
!w (the export, the routing, the import, KiCad's check: no error), on a large one the export; in the editor
!w it has not been used yet. Save the board before you try it.

**Installing.** Build the package with `python3 kicad-plugin/package.py` (after `./gradlew fatJar`), and in
KiCad's **Plugin and Content Manager** choose **Install from File…** and the zip in
`build/kicad-plugin/`. To work on the plugin itself, link its folder into KiCad's plugin folder instead
(on Linux `ln -s "$PWD/kicad-plugin/rubberrouter" ~/.local/share/kicad/10.0/scripting/plugins/rubberrouter`),
put the router's jar in its `jar` folder or name it in the dialog, and use **Tools → External Plugins →
Refresh Plugins**.

**Routing.** The dialog asks for Java (empty: `JAVA_HOME`'s, else the one on the path), the router's jar
(empty: the one that came with the plugin), the memory the router may take, the threads, further options
for the router (`--heat 8`, `-Dwe.pairs=true`: what starts with `-D` or `-X` goes to Java, the rest to the
router; `rr --help` lists them), and whether to fill the zones afterwards. It remembers them
(`rubberrouter.json` in KiCad's settings folder). **Route** then:

1. writes the board as it is in the editor, unsaved changes included, to a folder of its own, with the
   project file (the net classes) and the custom rules as last saved beside it;
2. exports it as a Specctra DSN in a separate Python, without the rule areas that only name a place for the
   custom rules (the export would make every rule area one traces may not enter; the router reads those
   areas from the board file for the rules that name them);
3. runs the router, showing its report as it goes (**Stop** ends it, and nothing changes on the board);
4. offers **Import the traces** when it is done, with the router's verdict: every connection routed, some
   open, or (**Import anyway**) a result that breaks a rule. The import replaces every track and via that
   is not locked; locked ones stay, and the router routes round them. The pads a locked track joins count
   as joined: lay the traces you want by your own hand first (differential pairs, a clock), lock them, and
   the router routes the rest and makes no second connection between those pads.

**Watching it.** With **Watch the routing in the router's window** ticked, step 3 opens the router's own
window on the board instead (see [The window with a session file](#the-window-with-a-session-file)). It asks
whether to route, and starts unless you answer **Not now** within 5 seconds. When the routing is done (or you
**Stop** it), it asks whether to bring the routing back: **Bring back and close** closes the window and the
plugin imports the traces at once; **Keep the window open** lets you **Improve** the routing or look at it
first. Closing the window without bringing the routing back leaves the board as it was. The threads and the
router's options are then the window's own settings; what starts with `-D` or `-X` still goes to Java.

The folder (in the system's temporary folder, `rubberrouter-…`) keeps the board copy, the DSN, the session
and the log (`rubberrouter.log`) for when something is to be looked into. Run KiCad's design rules check
after the import.

### The window with a session file

`rr --app board.dsn --ses board.ses` opens the application on the board with a file to bring the routing back
to, as the plugin does:

- once the board is open, a question whether to route it, counting down 5 seconds; unanswered it routes
  (**Not now** leaves the board open, to route with **Route** later);
- when a routing finishes or is stopped, a question whether to bring it back: **Bring back and close**
  writes `board.ses` and closes the window, **Keep the window open** keeps it (to **Improve**, to look, or
  to bring it back later);
- **Export SES** writes `board.ses` without asking for a name;
- closing the window with a routing not yet brought back asks whether to bring it back first, close
  without, or stay.

The caller reads `board.ses` once the window has closed: it is there only if a routing was brought back, and
holds the last one brought back.

### The steps by hand

1. In the PCB editor: **File → Export → Specctra DSN…** Save the `.dsn` next to
   the `.kicad_pcb` and `.kicad_pro`, with the same name, so the router can
   read what a DSN leaves out: hole clearances and drill sizes, local
   clearances, text and drawings on copper, the true shape of custom pads, the
   board's minimum clearance and track width, the edge clearance, which of two
   overlapping zones has the copper.
2. Route: `rr board.dsn`, or **Open DSN…** and **Route** in the
   application, where you can watch the routing take shape and **Stop** at
   any time, keeping the best result so far. Once a board is routed, **Route**
   reads **Improve** and goes on from the routing shown.
3. **Export SES…** (the command line writes it at once).
4. Back in KiCad: **File → Import → Specctra Session…**, refill the zones
   (**B**) and run the design rules check.

**Tracks and vias that are on the board already.** Those that are locked are kept: the router routes round
them, and the pads they join count as joined, so no connection is made between them a second time (a pair
or a clock laid by hand first, then locked). Those that are not locked are left out and their connections
routed afresh; the router says how many it left out.

!w A KiCad file beside the DSN that is there and cannot be read is named in a line starting
!w `WARNING:`, with what the board is then routed without. Such a routing is on other rules than
!w the board's own: mend the file and route again. A project file (`.kicad_pro`) that cannot be
!w read stops the command line (status 1), as does a `--kicad-pro FILE` that is not there (status 2).

### Planes and pours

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
fall into groups, all but one of them open. The zone's clearance, least width and
thermal relief are read from the `.kicad_pcb`; without it the nets' own
clearance is used and every pad counts as joined solid. An estimate: on four
boards it is within a few connections of KiCad's own count.

!w A zone on a layer that carries traces is cut by the traces routed through it.
!w The router counts the pieces ("the plane nets as the routing leaves them", and
!w `planes` in the JSON of `DumpRoute`) and routes a group that is cut off to the
!w rest as a connection (`planes.join`, on; see [planes](../switches/planes/index.md)).
!w A group with no way left stays open: check such a pour in KiCad after the import.

### Rule areas

A rule area that forbids vias and allows tracks (a `via_keepout` in the DSN)
takes no via of any kind; traces pass through it. A rule area that forbids
tracks and allows vias (a `wire_keepout`) is a keepout on the layers traces
are routed on: no trace enters it. On a power-plane layer, where no trace is
routed, it is left out.

The vias the router puts down before the routing (a pad's way to its plane, a
dog-bone) may stand in a `wire_keepout`, as it allows.

!i A via the routing itself puts down, to change layers, still keeps out of a
!i `wire_keepout`: no trace on that layer could reach it there anyway, but its
!i copper may not overlap the area's edge either, which is more than it asks.

### Design rules and limitations

!w **Before you have a board made**, import the session into KiCad, refill the
!w zones and run KiCad's design rules check. The router measures its own result,
!w but KiCad's check is the one that counts.

The known limitations:

- Keep the KiCad files beside the DSN. Without them the router does not know
  the hole clearances, local clearances, copper text or the custom rules, and
  may route closer than KiCad's check allows.
- Drawings on the Margin layer are not taken as board edge: many boards draw
  there what is not an edge, closer to their own pads than the edge clearance.
  Only the vias and traces that join pads to planes keep clear of them.

!w The router takes the trace width, the via and the size of a differential pair
!w from the **net class**, not from the sizes picked by hand in the editor. A board
!w whose class says a via of 0.45 mm and whose designer laid nearly every via at
!w 0.3 mm from the board's list of sizes is routed with the 0.45 mm via, and
!w between the balls of a fine array that can be the difference between a board
!w that routes and one that does not. The second line of the summary says what
!w was taken ("rules: trace ..., clearance ..., via ..."), and the line on the
!w pairs their gap and width: check them against what the board is meant to be
!w made with, and set the class before the export. `--via DIAMETER DRILL`,
!w `--trace-width MM` and `--pair WIDTH GAP` override the class for one run.

The router keeps each net class's clearance (the larger of two
where two classes meet, as KiCad checks it), and reads the custom design rules
(`.kicad_dru`) beside the board: their clearance and track width rules, with
conditions on rule areas, courtyards, net classes, net names, the kind of
copper and the layer (a rule with any other condition is left out, and the
summary says so); the gap and skew rules of differential pairs are read for
the report on the pairs only, and length and the other constraints are left to
KiCad's check.

### Trace widths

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

### Ball-grid arrays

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
routes the ball's connections from the end of that trace (where a trace joins
it on the way instead, the rest of it is left off). This is done first,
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

## Command line options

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
| `--pair WIDTH GAP` | the trace width and the gap of every differential pair, in place of the net class's (a gap that a custom rule sets inside a rule area stays) |
| `--ignore-keepouts` | drop the DSN's keepout areas |
| `--margin MM` | extra clearance routed with, so nothing sits on a limit (default 0.001) |
| `--workers N` | threads (default: all cores; 1 = no parallelism). The routing is the same with any number: fewer workers take longer |
| `--portfolio N` | routing variants raced per pass, the best kept (default 8, whatever the machine; 1 = off). The workers decide how many run at once, not how many are raced: with one worker the eight are routed one after the other |
| `--heat N` | variants raced at once (default 4), never more than there are workers: `--workers 4 --heat 8` runs a heat's eight four at a time. Each works on one thread and holds a routing of the whole board, so a larger heat is faster on a machine with cores to spare and takes that much more memory (a large board: about 2 GB of heap per variant). A board the first heat connects completely ends there, so on such a board a larger heat lets more variants compete and the result can differ |
| `--fast` | quicker and less thorough: what costs most time for what it gains is left out (at most 2 variants raced unless `--portfolio` says otherwise; the repair rips a wire of an over-full gap without first trying it elsewhere, and does not negotiate again after a rule was broken), and more connections may stay open. Without it the router does all it can |
| `--quiet`, `--seed N` | no progress bar; the seed of the router's random draws (the restarts of its first choice of plans; each raced variant takes the seed plus its number). The same seed gives the same result |

Further behaviours are set by Java system properties, `-Dwe.NAME=VALUE`: some
hundred switches, most of them on by default with `=false` as the way back
(`we.padArcs`, `we.cornerCut`, `we.atRule`, ...), some off and still being
judged (`we.wideNarrow=1`, `we.replan.more=N`,
`we.pairs=true`, ...), some measured and kept only to
repeat the measurement, and tools that change no routing. A switch that is off
is turned on by `=true` only. All of them, grouped by the step they change and
with drawings, are in [the router's switches](../switches/index.md).

Options may be abbreviated to a unique prefix and written `--opt=value`.

!w A raced variant that fails inside the router is left out of the race: the others go on and the
!w best of them is kept. The output then has a line starting `WARNING: variant 3 of 8 failed and
!w is left out:` with what it failed on, and the error stream has the whole of it at the moment
!w it happens. The routing is as good as the other variants made it, and the same on every run,
!w but such a line is a fault of the router: please report it with the board. When every variant
!w fails, or the memory runs out, the run ends with the error.

## Settings

The application's **Settings…** shows every setting with a description,
grouped as Routing, Rules, Teardrops and View, and the design rules found in
the DSN, warning about any the board does not give (above all the edge
clearance, which no DSN carries). Settings are kept in `settings.json`: beside
`settings.gradle` when run from the build, beside the installed program's
`lib/` or jar, else in the user's configuration folder (`Settings.defaultPath`).
The file is plain JSON and may be edited by hand: a key it does not know is
ignored, a missing one takes its default.
`timings.json` beside it remembers how long each board took, for the estimate
of the time left.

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
[the architecture](../architecture/index.md).
