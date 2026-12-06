---
menu:
  sort: 80
---
# Tools

[All switches](../index.md)

These switches change no routing, with one exception (`stopAt`, which ends it early). They print to the stage
log (the `stages` of each variant in a `DumpRoute` JSON, `race[i].stages`), to standard error, or to files, and
most of them cost time. The stage log is the place to start: it says, per variant, what stood after each step
(committed, negotiated, settled, drawn, repaired N, dropped, ...), with the open count and the violations.

## Stopping and timing

| Switch | What it does |
|---|---|
| <a id="we-stopat"></a>`we.stopAt=drawn` | The first drawing is the result: no repair, no drop, no refine, no last fill; the SES may break rules. A test of the negotiation and the settle in a fraction of the time (the mainboard's settled count in 75 minutes, the same as the full run's). |
| <a id="we-stagetimes"></a>`we.stageTimes=true` | Each stage line ends with the seconds since the JVM started. |

## Consistency checks (slow; for hunting a fault)

| Switch | What it does |
|---|---|
| <a id="we-check"></a>`we.check=true` | After each step, every layer's state is compared with its map; a state that has come apart throws. |
| <a id="we-check-local"></a>`we.check.local=true` | The wires on the map's edges that changed since they were last checked are checked again. Prints a line `local state check on: N wires checked ...` at the end, which is no error. |
| <a id="we-check-locate"></a>`we.check.locate=true` | After every update the cells of the point index are compared with a fresh sort of all triangles. |
| <a id="we-check-vias"></a>`we.check.vias=true` | After every change, two vias of different nets nearer than their clearance are printed once, with the change that brought them there. |
| <a id="we-asdrawn"></a>`we.asDrawn=true` | At six points after the first drawing, the state is drawn again from a copy and compared with the drawing in hand: is the drawing still the state's? The state is put back. (Found the fault that `giveBack.drawn` mends.) |

## The negotiation

| Switch | What it does |
|---|---|
| <a id="we-neglog"></a>`we.negLog=DIR` | Each round of the main negotiation writes its over-full gates to `DIR/neg-v{variant}.txt`, one line a round: `round R`, then `layer:gate:x:y:load:cap:wires` per gate. |
| <a id="we-placelog"></a>`we.placeLog` | Counts what becomes of every plan given to be placed, over all variants: placed at its first plan or a later one, refused and why (with the number of vias of the plan), given up; the nets with a via of their own (the wide net of a joined pair) apart. Printed when the program ends. Made to see why a board with `pairs` spends most of its time planning again what did not fit. |
| <a id="we-t1-dump"></a>`we.t1.dump=true` | At the end of the main negotiation, each gate still over-full in the stage log: its layer, middle, load and capacity, its nets, and what its two ends belong to. |
| <a id="we-t1-viablame"></a>`we.t1.viaBlame=true` | For each open connection whose way is shut at a gate with one of the router's vias at an end: would it go in if that via's connections were lifted and put back? Tried on a copy, by count only; nothing is drawn. |

## The drawing and its violations

| Switch | What it does |
|---|---|
| <a id="we-t1-kinds"></a>`we.t1.kinds=true` | Each stage line with a drawing says its violations by kind and by how short they are (under 5 um, 30 um, 100 um, more) and between whom. |
| <a id="we-t1-split"></a>`we.t1.split=true` | For each violation of the first drawing: is the room there? A straight cut is laid through the place, from copper to copper; if more traces cross it than it holds, the topology cannot be drawn (`noroom`, the count was wrong); otherwise the drawing failed to find room that is there (`room`). Also `closed` and `exit`. `plan.Cuts`. |
| <a id="we-t1-splitlist"></a>`we.t1.splitList=N` | With `t1.split`: up to N violations listed one by one. |
| <a id="we-t1-splitall"></a>`we.t1.splitAll=true` | The room check at every repair round too, and how many of a round's violations were in the first drawing already. |
| <a id="we-t1-splitstuck"></a>`we.t1.splitStuck=true` | With `t1.splitAll`: for a violation that stood since the first drawing, which gate `penalise` would narrow and where that stands. |
| <a id="we-t1-drawdump"></a>`we.t1.drawDump=DIR` | Pictures of the first violations with room, for reading. |
| <a id="we-t1-drawdumpmost"></a>`we.t1.drawDumpMost=N` | With `t1.drawDump`: at most N pictures (16). |
| <a id="we-t1-relaxwhy"></a>`we.t1.relaxWhy=true` | Why the drawing's repair left what it left. |
| <a id="we-t1-corridordebug"></a>`we.t1.corridorDebug=true` | Each disc the corridor cap held back, and why (a gate not crossed, a gate crossed beyond the way, copper). |
| <a id="we-t9-newopen"></a>`we.t9.newOpen=true` | Per repair round: how many connections it opened, how many of them were in a violation, how many it routed again. |
| `we.t9.replay=...` | Everything after the first drawing run again with other settings: see [the replay](../drawing/index.md#the-replay). |
| `we.exact.debug=true` | See [exact](../exact/index.md). |
| `we.planes.debug=NET` | See [planes](../planes/index.md). |

A diagnostic run of the mainboard's first drawing, as used in the notes:
`-Dwe.stopAt=drawn -Dwe.t1.kinds=true -Dwe.t1.split=true -Dwe.t1.splitList=3000` (75 minutes; read with
`tools/diag.py` and `tools/cell.py` in `build/eval-2026-11-17/`).

## Outside `we.*`

| Property | What it does |
|---|---|
| `rr.workers=N` (or the environment's `RR_WORKERS`) | The worker count when `--workers` is not given: else the machine's cores, at most 12. |
| `sun.java2d.opengl=true` | Java2D's OpenGL pipeline for the application's windows. The application sets it itself when its settings ask for the graphics card (not on macOS, which draws with Metal anyway); it has to be set before the first window. |
