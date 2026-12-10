---
menu:
  title: Switches
  sort: 50
---
# The router's switches

Besides its command line options ([using the router](../using/index.md#command-line-options), `rr --help`), the router has some hundred
switches that are set as Java system properties, `-Dwe.NAME=VALUE`. Most were made to measure one idea against
the routing as it stands. Some became the default, and the switch is the way back. Some are still being
judged. Some were measured and found wanting, and are kept so that the measurement can be repeated. And some
change no routing at all: they print, count or stop.

This document lists them all, in groups by the step of the router they change. Each group has a page of its
own with a table and, where a picture helps, a drawing of what the switch does. The journal (`notes/`) has the
measurements; the code comment at each switch says the rest. **[New switches](new/index.md)** lists them all
by the day they were added, the newest first; in the table at the end each switch links to its explanation.

![Where the switches act](sw-overview.svg)

| Group | What it changes |
|---|---|
| [Pads and exits](pads/index.md) | how the board's pads are read, where a trace may leave a pad, pads joined by a straight trace |
| [The map](map/index.md) | how copper is grown for the map and how much room a gate is counted to have |
| [Widths](widths/index.md) | where a trace is narrowed: at its ends, inside a part, at a via |
| [Routing](routing/index.md) | the search, the negotiation and the settle; also the cost parameters (`--cost`) |
| [Drawing and repair](drawing/index.md) | the drawing of the traces (`Relax`) and the repair of what breaks a rule |
| [Exact](exact/index.md) | the step that pushes a trace that is a few micrometres short of the rule |
| [Planes](planes/index.md) | the count of each plane net's groups, and joining the groups the routing cut off |
| [Tools](tools/index.md) | stopping early, timing, consistency checks, logs and measurements; the properties outside `we.*` |

## How a switch is given

On the `java` command line, before the class or the jar:

```
java -Dwe.pairs=true -Dwe.planes.join=false -jar build/libs/rr-1.0.0-all.jar board.dsn
java -Dwe.pairs=true -cp JAR to.etc.rr.bench.DumpRoute out.json board.dsn -o out.ses
RR_OPTS='-Dwe.pairs=true' build/install/rr/bin/rr board.dsn
```

`bench.Perturb` passes every `we.*` property it was given on to each run it starts, so a perturbed set is
measured with the switches of its own command line.

**Read the value with care.** Three kinds of switch read their value differently:

| Kind | Turned on by | Turned off by | Note |
|---|---|---|---|
| on by default | anything but `false` | `=false` | the way back to the old routing |
| off by default | `=true` only | anything else | **`-Dwe.pairs` without `=true` does nothing**: Java reads it as the empty string |
| a number or a word | `=N`, `=word` | the default value | e.g. `we.wideNarrow=1`, `we.t9.repLegal=rip` |

!w `-Dwe.NAME` with no value is the empty string, not `true`: for a switch that is off by default it does
!w nothing, silently. Write `-Dwe.NAME=true`.

Two switches are on by default but read their value another way: `we.t1.corridor` and `we.t1.penLoad` are on
when unset or `=true`, and off for anything else, the empty value included (`-Dwe.t1.corridor` alone turns it
off).

Almost every switch is read once, when its class is loaded. It holds for the whole JVM, for every variant of
the race and every board a program routes. (`we.t9.replay` is the exception: it runs the steps after the
first drawing again with other values, see [the repair](drawing/index.md#the-replay).)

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
| `we.arrayMarks` | on | default | [pads](pads/index.md#we-arraymarks) |
| `we.asDrawn` | off | tool | [tools](tools/index.md#we-asdrawn) |
| `we.atRule` | on | default | [map](map/index.md#we-atrule) |
| `we.atRule.open` | 0.0005 | knob | [map](map/index.md#we-atrule-open) |
| `we.bridge` | on | default | [pads](pads/index.md#we-bridge) |
| `we.bridge.merged` | on | default | [pads](pads/index.md#we-bridge-merged) |
| `we.check` | off | tool | [tools](tools/index.md#we-check) |
| `we.check.local` | off | tool | [tools](tools/index.md#we-check-local) |
| `we.check.locate` | off | tool | [tools](tools/index.md#we-check-locate) |
| `we.check.vias` | off | tool | [tools](tools/index.md#we-check-vias) |
| `we.cornerCut` | on | default | [map](map/index.md#we-cornercut) |
| `we.cutBones` | on | default | [drawing](drawing/index.md#we-cutbones) |
| `we.cutBones.whole` | on | default | [drawing](drawing/index.md#we-cutbones-whole) |
| `we.edgeAnchor` | on | default | [pads](pads/index.md#we-edgeanchor) |
| `we.endsAlways` | on | default | [widths](widths/index.md#we-endsalways) |
| `we.endsLeast` | on | default | [widths](widths/index.md#we-endsleast) |
| `we.exact` | off | candidate | [exact](exact/index.md#we-exact) |
| `we.exact.early` | on | default | [exact](exact/index.md#we-exact-early) |
| `we.exact.earlyMost` | 0.005, 0.02 | knob | [exact](exact/index.md#we-exact-earlymost) |
| `we.exact.most` | 0.005, 0.02 | knob | [exact](exact/index.md#we-exact-most) |
| `we.exact.local` | on | knob | [exact](exact/index.md#we-exact-local) |
| `we.exact.live` | on | knob | [exact](exact/index.md#we-exact-live) |
| `we.exact.chain` | on | knob | [exact](exact/index.md#we-exact-chain) |
| `we.exact.debug` | off | tool | [exact](exact/index.md#we-exact-debug) |
| `we.exitEdge` | off | candidate | [pads](pads/index.md#we-exitedge) |
| `we.giveBack.drawn` | on | default | [drawing](drawing/index.md#we-giveback-drawn) |
| `we.grownBase` | on | default | [map](map/index.md#we-grownbase) |
| `we.grownSites` | off | out | [map](map/index.md#we-grownsites) |
| `we.inflateRound` | 0, off | out | [map](map/index.md#we-inflateround) |
| `we.inflateRoundAll` | 0, off | out | [map](map/index.md#we-inflateroundall) |
| `we.inflateRoundMap` | off | tool | [map](map/index.md#we-inflateroundmap) |
| `we.inflateRoundOther` | off | tool | [map](map/index.md#we-inflateroundother) |
| `we.inflateTangent` | on | knob | [map](map/index.md#we-inflatetangent) |
| `we.inflateOutside` | on | knob | [map](map/index.md#we-inflateoutside) |
| `we.mitreLimit` | 1.1 | knob | [map](map/index.md#we-mitrelimit) |
| `we.neckShut` | on | default | [widths](widths/index.md#we-neckshut) |
| `we.neg.longFirst` | off | out | [routing](routing/index.md#we-neg-longfirst) |
| `we.neg.stall` | 8 | default | [routing](routing/index.md#we-neg-stall) |
| `we.negLog` | off | tool | [tools](tools/index.md#we-neglog) |
| `we.oldText` | off | out | [pads](pads/index.md#we-oldtext) |
| `we.padArcs` | on | default | [pads](pads/index.md#we-padarcs) |
| `we.pairs` | off | candidate | [routing](routing/index.md#we-pairs) |
| `we.pairs.loose` | off | knob | [routing](routing/index.md#we-pairs-loose) |
| `we.pairs.short` | 5 | default | [routing](routing/index.md#we-pairs-short) |
| `we.pairs.fan` | on | knob | [routing](routing/index.md#we-pairs-fan) |
| `we.pairs.ports` | on | knob | [routing](routing/index.md#we-pairs-ports) |
| `we.pairs.portReach` | 8 | knob | [routing](routing/index.md#we-pairs-portreach) |
| `we.pairs.tune` | on | knob | [routing](routing/index.md#we-pairs-tune) |
| `we.pairs.tune.high` | 1.0 | knob | [routing](routing/index.md#we-pairs-tune-high) |
| `we.pairs.tune.round` | on | default | [routing](routing/index.md#we-pairs-tune-round) |
| `we.pairs.swap` | off | knob | [routing](routing/index.md#we-pairs-swap) |
| `we.pairs.startTurn` | -0.5 | knob | [routing](routing/index.md#we-pairs-startturn) |
| `we.pairs.check` | on | default | [routing](routing/index.md#we-pairs-check) |
| `we.pairs.fanExit` | 1.0 | knob | [routing](routing/index.md#we-pairs-fanexit) |
| `we.pairs.wayOn` | on | default | [routing](routing/index.md#we-pairs-wayon) |
| `we.pairs.turn` | off | candidate | [routing](routing/index.md#we-pairs-turn) |
| `we.pairs.turnSide` | 6 | knob | [routing](routing/index.md#we-pairs-turn) |
| `we.pairs.locals` | on | default | [routing](routing/index.md#we-pairs-locals) |
| `we.pairs.noTurnBack` | on | default | [routing](routing/index.md#we-pairs-noturnback) |
| `we.pairs.again` | off | candidate | [routing](routing/index.md#we-pairs-again) |
| `we.pairs.again.passes` | 2 | knob | [routing](routing/index.md#we-pairs-again-passes) |
| `we.pairs.boneFirst` | off | candidate | [routing](routing/index.md#we-pairs-bonefirst) |
| `we.pairs.viaAhead` | off | candidate | [routing](routing/index.md#we-pairs-viaahead) |
| `we.pairs.faceApart` | off | out | [routing](routing/index.md#we-pairs-faceapart) |
| `we.pairs.neck` | off | candidate | [routing](routing/index.md#we-pairs-neck) |
| `we.pairs.wrap` | on | default | [routing](routing/index.md#we-pairs-wrap) |
| `we.pairs.joinNear` | on | default | [routing](routing/index.md#we-pairs-joinnear) |
| `we.pairs.keepExits` | on | default | [routing](routing/index.md#we-pairs-keepexits) |
| `we.pairs.first` | off | candidate | [routing](routing/index.md#we-pairs-first) |
| `we.pairs.trimVia` | on | default | [routing](routing/index.md#we-pairs-trimvia) |
| `we.pairs.debug` | off | tool | [routing](routing/index.md#we-pairs-debug) |
| `we.placeLog` | off | tool | [tools](tools/index.md#we-placelog) |
| `we.planes.count` | on | default | [planes](planes/index.md#we-planes-count) |
| `we.planes.dear` | 1 | candidate | [planes](planes/index.md#we-planes-dear) |
| `we.planes.debug` | off | tool | [planes](planes/index.md#we-planes-debug) |
| `we.planes.join` | on | default | [planes](planes/index.md#we-planes-join) |
| `we.planes.joinNear` | 3, 6, on | knob | [planes](planes/index.md#we-planes-joinnear) |
| `we.planes.joinRounds` | 3, 6, on | knob | [planes](planes/index.md#we-planes-joinrounds) |
| `we.planes.joinRescue` | 3, 6, on | knob | [planes](planes/index.md#we-planes-joinrescue) |
| `we.planes.stubs` | off | candidate | [planes](planes/index.md#we-planes-stubs) |
| `we.planes.stubs.debug` | off | tool | [planes](planes/index.md#we-planes-stubs-debug) |
| `we.planes.stubs.first` | off | tool | [planes](planes/index.md#we-planes-stubs-first) |
| `we.planes.stubs.near` | 1.0 | knob | [planes](planes/index.md#we-planes-stubs-near) |
| `we.planes.stubs.reach` | 3.0 | knob | [planes](planes/index.md#we-planes-stubs-reach) |
| `we.planes.stubs.rounds` | 4 | knob | [planes](planes/index.md#we-planes-stubs-rounds) |
| `we.planes.stubs.tries` | 8 | knob | [planes](planes/index.md#we-planes-stubs-tries) |
| `we.replan.more` | 0 | knob | [routing](routing/index.md#we-replan-more) |
| `we.replan.worth` | 30 | knob | [routing](routing/index.md#we-replan-worth) |
| `we.viaPitches` | 46 | default | [routing](routing/index.md#we-viapitches) |
| `we.viaPitches.late` | 0 | out | [routing](routing/index.md#we-viapitches-late) |
| `we.layerDir` | 0 | out | [routing](routing/index.md#we-layerdir) |
| `we.layerDir.layers` | (alternate) | knob | [routing](routing/index.md#we-layerdir-layers) |
| `we.ringApart` | off | out | [widths](widths/index.md#we-ringapart) |
| `we.roundPads` | on | default | [pads](pads/index.md#we-roundpads) |
| `we.severity` | on | default | [pads](pads/index.md#we-severity) |
| `we.tieDeclared` | on | default | [pads](pads/index.md#we-tiedeclared) |
| `we.stageTimes` | off | tool | [tools](tools/index.md#we-stagetimes) |
| `we.stopAt` | off | tool | [tools](tools/index.md#we-stopat) |
| `we.t1.apex` | off | out | [drawing](drawing/index.md#we-t1-apex) |
| `we.t1.near` | off | out | [drawing](drawing/index.md#we-t1-near) |
| `we.t1.nearExits` | off | out | [drawing](drawing/index.md#we-t1-nearexits) |
| `we.t1.portal` | off | out | [drawing](drawing/index.md#we-t1-portal) |
| `we.t1.cutCap` | off | out | [drawing](drawing/index.md#we-t1-cutcap) |
| `we.t1.cutRoom` | off | out | [drawing](drawing/index.md#we-t1-cutroom) |
| `we.t1.bestRepair` | off | out | [drawing](drawing/index.md#we-t1-bestrepair) |
| `we.t1.gentle` | off | out | [drawing](drawing/index.md#we-t1-gentle) |
| `we.t1.repairOrder` | off | out | [drawing](drawing/index.md#we-t1-repairorder) |
| `we.t1.blockers` | off | out | [routing](routing/index.md#we-t1-blockers) |
| `we.t1.cap` | off | out | [routing](routing/index.md#we-t1-cap) |
| `we.t1.hist` | off | out | [routing](routing/index.md#we-t1-hist) |
| `we.t1.judge` | off | out | [routing](routing/index.md#we-t1-judge) |
| `we.t1.judgeStall` | off | out | [routing](routing/index.md#we-t1-judgestall) |
| `we.t1.ripExcess` | off | out | [routing](routing/index.md#we-t1-ripexcess) |
| `we.t1.squeeze` | off | out | [routing](routing/index.md#we-t1-squeeze) |
| `we.t1.viaRoom` | off | out | [routing](routing/index.md#we-t1-viaroom) |
| `we.t1.corridor` | on | default | [drawing](drawing/index.md#we-t1-corridor) |
| `we.t1.corridorEmpty` | 3 | knob | [drawing](drawing/index.md#we-t1-corridorempty) |
| `we.t1.drcRounds` | 8 | default | [drawing](drawing/index.md#we-t1-drcrounds) |
| `we.t1.penLoad` | on | default | [drawing](drawing/index.md#we-t1-penload) |
| `we.t1.relaxRounds` | 4 | knob | [drawing](drawing/index.md#we-t1-relaxrounds) |
| `we.t1.withdraw` | off | out | [drawing](drawing/index.md#we-t1-withdraw) |
| `we.t1.withdrawLast` | off | out | [drawing](drawing/index.md#we-t1-withdrawlast) |
| `we.t1.corridorDebug` | off | tool | [tools](tools/index.md#we-t1-corridordebug) |
| `we.t1.drawDump` | off | tool | [tools](tools/index.md#we-t1-drawdump) |
| `we.t1.drawDumpMost` | off | tool | [tools](tools/index.md#we-t1-drawdumpmost) |
| `we.t1.dump` | off | tool | [tools](tools/index.md#we-t1-dump) |
| `we.t1.kinds` | off | tool | [tools](tools/index.md#we-t1-kinds) |
| `we.t1.relaxWhy` | off | tool | [tools](tools/index.md#we-t1-relaxwhy) |
| `we.t1.split` | off | tool | [tools](tools/index.md#we-t1-split) |
| `we.t1.splitAll` | off | tool | [tools](tools/index.md#we-t1-splitall) |
| `we.t1.splitList` | off | tool | [tools](tools/index.md#we-t1-splitlist) |
| `we.t1.splitStuck` | off | tool | [tools](tools/index.md#we-t1-splitstuck) |
| `we.t1.viaBlame` | off | tool | [tools](tools/index.md#we-t1-viablame) |
| `we.t9.guardOnward` | on | default | [drawing](drawing/index.md#we-t9-guardonward) |
| `we.t9.newOpen` | off | tool | [tools](tools/index.md#we-t9-newopen) |
| `we.t9.ownVias` | on | default | [routing](routing/index.md#we-t9-ownvias) |
| `we.holesApart` | on | default | [routing](routing/index.md#we-holesapart) |
| `we.t9.repLegal` | `try` (`rip` with `--fast`) | default | [drawing](drawing/index.md#we-t9-replegal) |
| `we.t9.repRip` | `all`, `as`, `all`, `route` | out | [drawing](drawing/index.md#we-t9-reprip) |
| `we.t9.repOrder` | `all`, `as`, `all`, `route` | out | [drawing](drawing/index.md#we-t9-reporder) |
| `we.t9.repBlk` | `all`, `as`, `all`, `route` | out | [drawing](drawing/index.md#we-t9-repblk) |
| `we.t9.repOld` | `all`, `as`, `all`, `route` | out | [drawing](drawing/index.md#we-t9-repold) |
| `we.t9.replay` | off | tool | [drawing](drawing/index.md#the-replay) |
| `we.t9.settleLegal` | `rip` | out | [routing](routing/index.md#we-t9-settlelegal) |
| `we.viaWideEnd` | on | default | [widths](widths/index.md#we-viawideend) |
| `we.wideNarrow` | 0 | knob | [widths](widths/index.md#we-widenarrow) |
| `we.x.catchUp` | off | candidate | [routing](routing/index.md#we-x-catchup) |
| `we.x.hist` | off | candidate | [routing](routing/index.md#we-x-hist) |
| `we.x.hold` | off | candidate | [routing](routing/index.md#we-x-hold) |
| `we.x.paths` | off | candidate | [routing](routing/index.md#we-x-paths) |
| `we.x.restore` | off | candidate | [routing](routing/index.md#we-x-restore) |
| `we.x.viaApart` | off | candidate | [routing](routing/index.md#we-x-viaapart) |
| `rr.workers` |  |  | [tools](tools/index.md#outside-we) |
| `sun.java2d.opengl` |  |  | [tools](tools/index.md#outside-we) |

The names `t1` and `t9` are the numbers of the to-do items they were made for (`CLAUDE.md`, "Todo"): T1 the
results that jump between runs, T9 the drawing. A switch keeps its name when it becomes a default.
