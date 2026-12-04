---
menu:
  sort: 50
---
# Drawing and repair

[All switches](../index.md)

Routing ends with a topology: which way round each obstacle every wire goes. The drawing (`realize.Relax`) gives
each wire coordinates by pulling it taut against discs at the map's vertices it passes ([how the router routes](../../routing-explained/index.md),
section 10). The traces are then checked (`realize.Drc`). What breaks a rule is mended in two loops: the
drawing's own (more discs, drawn again) and the router's repair (the gates at the violations narrowed, the
wires negotiated and legalised again, drawn again). What still breaks a rule after that is dropped and left
open. This is where to-do item T9 ("the drawing") works, and where most of the spread between runs arises.

![The drawing, the repair, and the switches at each step](sw-repair.svg)

## The drawing

| Switch | Default | Status | What it does |
|---|---|---|---|
| `we.t1.relaxRounds` | 4 | knob | The drawing's own repair rounds: after a drawing of a layer, discs are added where it broke a rule and the layer is drawn again, at most this many times. |
| `we.t1.corridor` | on | default | A disc the drawing's repair adds is a wish, held only as far as the wire's corridor lets it move. See below. (`=true` or unset: on; anything else: off.) |
| `we.t1.corridorEmpty` | 3 | knob | With `t1.corridor`: how many empty triangles beyond its corridor a trace may bulge into. |
| `we.t9.guardOnward` | on | default | A wire is kept off the point where another net's wire leaves its pad only where its own way goes by that point. Off: a trace ending on the pad next door was given the point too, and wound 300 degrees round it (PCBWorld 0090: 12 violations after the first drawing, now 0). |
| `we.cutBones` | on | default | A BGA's way out whose ball is joined by a trace ending on the way out's side, not at its end, is drawn only as far as the farthest such trace meets it: the rest would lead nowhere (mainboard PCIE_MPU_TX_P at U1-B8: 1.07 mm, a dangling track in KiCad). A dog-bone keeps its stub whole: its via stays. |
| `we.cutBones.whole` | on | default | A way out whose routes join it only at its ball (a trace straight onto the ball) is left out: none of it leads anywhere (mainboard PCIE_MPU_TX_P at U1-B8, 1.5 mm dangling). |
| `we.t1.withdraw` | off | out | A wire that a repair round made worse loses the repair's discs, for good. Drawings a fifth cleaner and the mainboard over three seeds 293 per variant against 317, but decided: "its effect seems to be marginal" (the user, 2026-11-25). |
| `we.t1.withdrawLast` | off | out | With `t1.withdraw`: only the discs the last round added are taken back. |
| `we.t1.near` | 0 | out | Discs from the map's corners near a trace that its own triangles do not give it. 1: in place of the repair's discs from the check; 2: both. Worse: the pull follows any disc it is given. |
| `we.t1.nearExits` | off | out | With `t1.near`: the near discs also where other traces leave their pads. Worse. |
| `we.t1.apex` | off | out | Each wire keeps clear of the far corner beyond the side of each of its triangles that it does not cross. Worse. |
| `we.t1.portal` | off | out | A trace the repair's discs push out of its corridor loses the nearest such disc. Worse. |
| `we.t1.cutCap` | off | out | The repair passes a disc on along the gate only to wires that come within it, never past one a wire has there. Worse. |
| `we.t1.cutRoom` | off | out | A repair disc only where the corridor has room for it. Worse. |
| `we.exact.early` | on | default | The small shortfalls mended right after each drawing of a layer, before it is judged: see [exact](../exact/index.md). |

The evidence for the disc experiments: `notes/08-drawing.md`, 8.3 to 8.11; the patch
`build/eval-2026-11-17/draw/night-draw-all.patch`.

### The corridor: `t1.corridor`

![A disc held only as far as the corridor lets the wire move](sw-corridor.svg)

A wire's corridor is the chain of the map's triangles its topology passes through. Its sides are walls and the
gates it does not cross: on the far side of those lie other wires' corridors. The drawing's repair puts a disc
where the check found the trace too near something; a disc held in full can push the trace out of its corridor,
over a pad's corner and into a neighbour's room, where it breaks the next rule (red). With the cap the disc
moves the trace only up to the side of its corridor, less what the trace keeps from it (blue). The first
drawing a third cleaner on the `level` subset (717 against 1051 violations).

## The repair

| Switch | Default | Status | What it does |
|---|---|---|---|
| `we.t1.drcRounds` | 8 | default | Rounds of the router's repair after a drawing broke a rule (was 4 until 2026-11-26; rounds 5 to 8 take the last violations away and open nothing). |
| `we.t1.penLoad` | on | default | `penalise` narrows only a gate the wires take room on. Off: it also narrowed gates between two pads of the wire's own net, which moved nothing; the 23 violations that stood through every repair round were of that kind. (`=true` or unset: on; anything else: off.) |
| `we.t9.repLegal` | `try` | default | How the repair legalises. `try`: each wire of an over-full gate is first tried elsewhere with room on every gate, short wires and wires in no violation first; the first that fits stays. `rip`: ripped at once. The default is `rip` with `--fast`. Mainboard over three seeds 280 per variant against 299. `Ripup.tryLegalise`. |
| `we.t9.repRip` | `all` | out | `excess`: an over-full gate in the repair's negotiation loses only its excess, the neighbours before the violators. No effect on the mainboard. |
| `we.t9.repOrder` | `as` | out | `viol`: the repair's negotiation routes the connections in a violation first. The union subset 205 -> 150, the mainboard identical. |
| `we.t9.repBlk` | `all` | out | `new`: the repair rips the blockers only of what it opened itself, not of what the routing had left open. `level` worse, the mainboard byte-identical. |
| `we.t9.repOld` | `route` | out | `skip`: the repair's negotiation leaves alone what was open before the drawing. PocketBeagle the same and faster, `level` 29 open against 16. |
| `we.t1.repairOrder` | off | out | In the repair's negotiations, the wires just ripped are placed before the connections that were open. |
| `we.t1.gentle` | off | out | The repair does not negotiate: the gates narrowed at the violations are legalised, and nothing else moves. Worse. |
| `we.t1.bestRepair` | off | out | The repair round that would leave fewest open, once what breaks a rule is dropped, is the one gone on from. The bench loses on km11g-big. |
| `we.giveBack.drawn` | off | candidate | After the narrowed gates get their room back (`Router.giveBack`), the board is drawn again, and the room stays given back only if that drawing is clean. Without: the drawing in hand no longer belongs to the state, which in some variants then draws with a violation, and the last fill could keep nothing (km11g-small, 3 variants of 8). Changes the routing of signals too; the night's perturbed bench judges it. |

With `--fast` the repair's negotiation has no rounds (`Options.repairRounds`, 5 otherwise) and legalises by
`rip`. On the mainboard no repair negotiation round ever beat its round 0 (`notes/08-drawing.md`, section 11):
there the repair is `penalise` plus `legalise`.

### The replay

`-Dwe.t9.replay=NAME:KEY=VALUE,...;NAME:...` is a tool for the repair. After the first drawing each variant saves
its state and runs everything after the drawing once for each configuration given, on exactly that input, going
back to the saved state each time; then the normal run goes on as if nothing had happened. Each configuration's
stages are in the stage log as `replay NAME ...`. Its keys hold only while it runs (`Context.exp`):

| Key | Values | As the switch |
|---|---|---|
| `drcRounds` | a number | `we.t1.drcRounds` |
| `negRounds` | a number; 0: none | the repair's negotiation rounds (5; 0 with `--fast`) |
| `penLoad` | 1, 0 | `we.t1.penLoad` |
| `repLegal`, `repRip`, `repOrder`, `repBlk`, `repOld` | as the switches | `we.t9.*` |
| `dropPick` | `most` | of a violation's wires, the one in most violations is dropped (default: the highest id) |
| `stop` | `dropped` | stop after the drop: only the repair and the drop are studied |

For example `-Dwe.t9.replay='rip:repLegal=rip;try:repLegal=try;r8:drcRounds=8'`. Checked exact for all but one
variant of 24 (`notes/08-drawing.md`, 9.4).
