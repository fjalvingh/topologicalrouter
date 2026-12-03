# The router's switches

Besides its command line options (the README's table, `weaveengine --help`), the router has some hundred
switches that are set as Java system properties, `-Dwe.NAME=VALUE`. Most were made to measure one idea against
the routing as it stands. Some became the default, and the switch is the way back. Some are still being
judged. Some were measured and found wanting, and are kept so that the measurement can be repeated. And some
change no routing at all: they print, count or stop.

This document lists them all, in groups by the step of the router they change. Each group has a page of its
own with a table and, where a picture helps, a drawing of what the switch does. The journal (`notes/`) has the
measurements; the code comment at each switch says the rest.

![Where the switches act](img/sw-overview.svg)

| Group | Page | What it changes |
|---|---|---|
| Pads and exits | [switches/pads.md](switches/pads.md) | how the board's pads are read, where a trace may leave a pad, pads joined by a straight trace |
| The map | [switches/map.md](switches/map.md) | how copper is grown for the map and how much room a gate is counted to have |
| Widths | [switches/widths.md](switches/widths.md) | where a trace is narrowed: at its ends, inside a part, at a via |
| Routing | [switches/routing.md](switches/routing.md) | the search, the negotiation and the settle; also the cost parameters (`--cost`) |
| Drawing and repair | [switches/drawing.md](switches/drawing.md) | the drawing of the traces (`Relax`) and the repair of what breaks a rule |
| Exact | [switches/exact.md](switches/exact.md) | the step that pushes a trace that is a few micrometres short of the rule |
| Planes | [switches/planes.md](switches/planes.md) | the count of each plane net's groups, and joining the groups the routing cut off |
| Tools | [switches/tools.md](switches/tools.md) | stopping early, timing, consistency checks, logs and measurements; the properties outside `we.*` |

## How a switch is given

On the `java` command line, before the class or the jar:

```
java -Dwe.atRule=true -Dwe.planes.join=true -jar build/libs/weaveengine-1.0.0-all.jar board.dsn
java -Dwe.atRule=true -cp JAR to.etc.weaveengine.bench.DumpRoute out.json board.dsn -o out.ses
WEAVEENGINE_OPTS='-Dwe.atRule=true' build/install/weaveengine/bin/weaveengine board.dsn
```

`bench.Perturb` passes every `we.*` property it was given on to each run it starts, so a perturbed set is
measured with the switches of its own command line.

**Read the value with care.** Three kinds of switch read their value differently:

| Kind | Turned on by | Turned off by | Note |
|---|---|---|---|
| on by default | anything but `false` | `=false` | the way back to the old routing |
| off by default | `=true` only | anything else | **`-Dwe.atRule` without `=true` does nothing**: Java reads it as the empty string |
| a number or a word | `=N`, `=word` | the default value | e.g. `we.wideNarrow=1`, `we.t9.repLegal=rip` |

Two switches are on by default but read their value another way: `we.t1.corridor` and `we.t1.penLoad` are on
when unset or `=true`, and off for anything else, the empty value included (`-Dwe.t1.corridor` alone turns it
off).

Almost every switch is read once, when its class is loaded. It holds for the whole JVM, for every variant of
the race and every board a program routes. (`we.t9.replay` is the exception: it runs the steps after the
first drawing again with other values, see [the repair](switches/drawing.md#the-replay).)

## Status

Each table says where the switch stands on 2026-12-03:

- **default**: on by default, or its default value is the one in use. The switch is the way back.
- **candidate**: off, being judged (perturbed bench, the large boards). The decision is the user's.
- **out**: measured and not kept; the code stays behind the switch. The line says what it did.
- **knob**: a number that goes with another switch.
- **tool**: changes no routing. It prints, counts, checks or stops.

A rule of the project (`CLAUDE.md`): a fix of a plain fault is on by default, and the switch is the way back. A
change of the routing is judged over perturbed runs and several seeds of the large boards, never on one run.

## Every switch, by name

| Switch | Default | Status | Page |
|---|---|---|---|
| `we.arrayMarks` | on | default | [pads](switches/pads.md) |
| `we.asDrawn` | off | tool | [tools](switches/tools.md) |
| `we.atRule` | off | candidate | [map](switches/map.md) |
| `we.atRule.open` | 0.0005 | knob | [map](switches/map.md) |
| `we.bridge` | on | default | [pads](switches/pads.md) |
| `we.bridge.merged` | on | default | [pads](switches/pads.md) |
| `we.check`, `we.check.local`, `we.check.locate`, `we.check.vias` | off | tool | [tools](switches/tools.md) |
| `we.cornerCut` | on | default | [map](switches/map.md) |
| `we.edgeAnchor` | on | default | [pads](switches/pads.md) |
| `we.endsAlways` | on | default | [widths](switches/widths.md) |
| `we.endsLeast` | on | default | [widths](switches/widths.md) |
| `we.exact` | off | candidate | [exact](switches/exact.md) |
| `we.exact.early` | on | default | [exact](switches/exact.md) |
| `we.exact.earlyMost`, `we.exact.most` | 0.005, 0.02 | knob | [exact](switches/exact.md) |
| `we.exact.local`, `we.exact.live`, `we.exact.chain` | on | knob | [exact](switches/exact.md) |
| `we.exact.debug` | off | tool | [exact](switches/exact.md) |
| `we.exitEdge` | off | candidate | [pads](switches/pads.md) |
| `we.giveBack.drawn` | off | candidate | [drawing](switches/drawing.md) |
| `we.grownBase` | on | default | [map](switches/map.md) |
| `we.grownSites` | off | out | [map](switches/map.md) |
| `we.inflateRound`, `we.inflateRoundAll` | 0, off | out | [map](switches/map.md) |
| `we.inflateRoundMap`, `we.inflateRoundOther` | off | tool | [map](switches/map.md) |
| `we.inflateTangent`, `we.inflateOutside` | on | knob | [map](switches/map.md) |
| `we.mitreLimit` | 1.1 | knob | [map](switches/map.md) |
| `we.neckShut` | on | default | [widths](switches/widths.md) |
| `we.neg.longFirst` | off | out | [routing](switches/routing.md) |
| `we.neg.stall` | 8 | default | [routing](switches/routing.md) |
| `we.negLog` | off | tool | [tools](switches/tools.md) |
| `we.oldText` | off | out | [pads](switches/pads.md) |
| `we.padArcs` | on | default | [pads](switches/pads.md) |
| `we.planes.count` | on | default | [planes](switches/planes.md) |
| `we.planes.dear` | 1 | candidate | [planes](switches/planes.md) |
| `we.planes.debug` | off | tool | [planes](switches/planes.md) |
| `we.planes.join` | off | candidate | [planes](switches/planes.md) |
| `we.planes.joinNear`, `we.planes.joinRounds`, `we.planes.joinRescue` | 3, 6, on | knob | [planes](switches/planes.md) |
| `we.replan.more` | 0 | candidate | [routing](switches/routing.md) |
| `we.replan.worth` | 30 | knob | [routing](switches/routing.md) |
| `we.ringApart` | off | out | [widths](switches/widths.md) |
| `we.roundPads` | on | default | [pads](switches/pads.md) |
| `we.severity` | on | default | [pads](switches/pads.md) |
| `we.stageTimes`, `we.stopAt` | off | tool | [tools](switches/tools.md) |
| `we.t1.apex`, `we.t1.near`, `we.t1.nearExits`, `we.t1.portal`, `we.t1.cutCap`, `we.t1.cutRoom` | off | out | [drawing](switches/drawing.md) |
| `we.t1.bestRepair`, `we.t1.gentle`, `we.t1.repairOrder` | off | out | [drawing](switches/drawing.md) |
| `we.t1.blockers`, `we.t1.cap`, `we.t1.hist`, `we.t1.judge`, `we.t1.judgeStall`, `we.t1.ripExcess`, `we.t1.squeeze`, `we.t1.viaRoom` | off | out | [routing](switches/routing.md) |
| `we.t1.corridor` | on | default | [drawing](switches/drawing.md) |
| `we.t1.corridorEmpty` | 3 | knob | [drawing](switches/drawing.md) |
| `we.t1.drcRounds` | 8 | default | [drawing](switches/drawing.md) |
| `we.t1.penLoad` | on | default | [drawing](switches/drawing.md) |
| `we.t1.relaxRounds` | 4 | knob | [drawing](switches/drawing.md) |
| `we.t1.withdraw`, `we.t1.withdrawLast` | off | out | [drawing](switches/drawing.md) |
| `we.t1.corridorDebug`, `we.t1.drawDump`, `we.t1.drawDumpMost`, `we.t1.dump`, `we.t1.kinds`, `we.t1.relaxWhy`, `we.t1.split`, `we.t1.splitAll`, `we.t1.splitList`, `we.t1.splitStuck`, `we.t1.viaBlame` | off | tool | [tools](switches/tools.md) |
| `we.t9.guardOnward` | on | default | [drawing](switches/drawing.md) |
| `we.t9.newOpen` | off | tool | [tools](switches/tools.md) |
| `we.t9.ownVias` | on | default | [routing](switches/routing.md) |
| `we.t9.repLegal` | `try` (`rip` with `--fast`) | default | [drawing](switches/drawing.md) |
| `we.t9.repRip`, `we.t9.repOrder`, `we.t9.repBlk`, `we.t9.repOld` | `all`, `as`, `all`, `route` | out | [drawing](switches/drawing.md) |
| `we.t9.replay` | off | tool | [drawing](switches/drawing.md#the-replay) |
| `we.t9.settleLegal` | `rip` | out | [routing](switches/routing.md) |
| `we.viaWideEnd` | on | default | [widths](switches/widths.md) |
| `we.wideNarrow` | 0 | candidate | [widths](switches/widths.md) |
| `weaveengine.workers`, `sun.java2d.opengl` | | | [tools](switches/tools.md#outside-we) |

The names `t1` and `t9` are the numbers of the to-do items they were made for (`CLAUDE.md`, "Todo"): T1 the
results that jump between runs, T9 the drawing. A switch keeps its name when it becomes a default.
