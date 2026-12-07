---
menu:
  sort: 10
---
# Pads and exits

[All switches](../index.md)

How the board's files are read, how large a pad is taken to be, and where a trace may leave a pad. All of these
act before routing starts, so they change every variant alike.

| Switch | Default | Status | What it does |
|---|---|---|---|
| <a id="we-severity"></a>`we.severity` | on | default | A rule the KiCad project sets to "ignore" in its rule severities is not kept, as KiCad does not check it: the hole clearance not at all, the edge clearance at 0.001 mm (copper stays on the board), the solder-mask bridge check not either. `io.Kicad`. |
| `we.padArcs` | on | default | A pad with rounded corners is as large as its copper, not as the polygon the DSN gives. See below. `io.Dsn`. |
| `we.roundPads` | on | default | A round pad's 16-sided polygon lies with a side, not a corner, towards its neighbours in a row, a column or a diagonal. See below. `board.Pad`. |
| <a id="we-arraymarks"></a>`we.arrayMarks` | on | default | A ball-grid part is taken for an array also where its footprint has pads of no net off the lattice of its balls (corner marks). Off: such a part is no array, and gets no dog-bones, no ways out and no power-ball joins (ulx3s's FPGA, 2026-12-02). `plan.Dogbone`. |
| <a id="we-oldtext"></a>`we.oldText` | off | out | Copper text boxed as before: every character as wide as one fixed figure. The default boxes a text by KiCad's stroke-font advance per character ("AC_IN" was boxed at 1.7 times its width and buried a pad). `io.Kicad`. |
| `we.tieDeclared` | on | default | Copper of a footprint that joins two pads of different nets is a net tie only where the footprint declares one (`net_tie_pad_groups`), as in KiCad; else it stays whole, copper of no net that the pads' own traces keep clear of too. See below. `io.Kicad`. |
| `we.edgeAnchor` | on | default | A pad that lies across the board's edge (an edge connector's contact) is joined in the middle of its copper on the board, not at its centre, from which every stub crosses the edge. Off: such a pad is unreachable. `geom.Exits`. |
| <a id="we-exitedge"></a>`we.exitEdge` | off | candidate | The windows of a pad's edge from which a stub may leave keep the board's edge as well. Measured beside `padArcs`: it adds nothing (2026-12-01). `geom.Exits`. |
| `we.bridge` | on | default | A pad no trace can leave is joined by a straight trace at its net's width to the nearest pad of its net, where that keeps every clearance (blinkSP1 58 of 58). `geom.Exits`. |
| `we.bridge.merged` | on | default | Two pads of one net so near that the map merges their grown copper are joined by a straight trace before routing, where the trace lies within what the two pads shut off already (PCBWorld 0034). A bridge gets no teardrops. `geom.Exits`. |

## <a id="we-roundpads"></a><a id="we-padarcs"></a>A pad's shape: `padArcs` and `roundPads`

![padArcs and roundPads](sw-pads.svg)

**`padArcs`.** The DSN gives a pad with rounded corners as a polygon whose corners lie on the arcs. Its sides lie
inside the arcs, a few micrometres. Taken as the polygon, the pad is that much too small, and a trace drawn at
its clearance from the polygon is that much too near the copper. With a margin of 0.01 mm nobody noticed; at
0.001 mm KiCad's DRC found it on five PCBWorld boards. With the arcs held, the margin 0.001 passes. The tests
that compare the reader with stored results can read the pads as the plain polygons too (`Dsn.readDsn(path, layers, heldArcs, flatOnAxes)`).

**`roundPads`.** A round pad is a 16-sided polygon drawn just outside its circle (its sides touch the circle).
With a corner on each axis, two balls of a row face each other corner to corner. Each corner stands 2 % of the
radius out of the circle, so the gap between two balls is measured that much narrow on both sides: 7.7 um a
side between ulx3s's 0.4 mm balls, of 19 um to spare. Turned by half a side, a side faces the neighbour and the
gap is measured as it is.

## Bridges and anchors

![bridge, bridge.merged and edgeAnchor](sw-bridge.svg)

<a id="we-bridge-merged"></a>**`bridge.merged`.** Two pads of one net 0.4 mm apart are one obstacle in the map. Their connection is then a
hop out of the merged shape and back in, a loop that the drawing cannot pull tight beside another trace. A
straight trace between them, laid before routing, takes no room the two pads do not take already. Where it would
take room it is not laid (a bridge is rigid; across room that a routed hop could bend out of, it costs more than
it gains: PCBWorld 0054).

<a id="we-bridge"></a>**`bridge`.** A pad that no trace can leave at all: its same-net neighbour is so near that the map merges them,
and the way out is shut on every other side. A straight trace to the nearest pad of its net joins it, if every
clearance holds.

<a id="we-edgeanchor"></a>**`edgeAnchor`, `exitEdge`.** A trace starts from a pad's anchor, which is its centre unless that is unusable.
A pad half off the board has its centre on or beyond the edge; its anchor is moved to the middle of its copper
on the board, as is done for a pad whose centre lies in a keepout. `exitEdge` was tried for 0086's trace drawn
over the board edge: it does not mend it.

## <a id="we-tiedeclared"></a>A solder jumper's bridge: `tieDeclared`

![A solder jumper: its bridge reaches into both pads; cut out of it, the strip inside the pads is not seen](sw-tiedeclared.svg)

A normally closed solder jumper (ulx3s's RP1 to RP3) is two pads of different nets with a strip of copper
between them, drawn in the footprint, that reaches 0.13 mm into each pad. The router took every such copper for
a net tie: it cut the pads out of it and let the two nets touch what was left. KiCad has a net tie only where
the footprint says so (`net_tie_pad_groups`). Otherwise the strip is copper of no net, measured whole, and a
trace or teardrop of either pad's net must keep the clearance from it, inside the pad as well. On every whole
ulx3s run KiCad found 11 to 20 such clearance errors at the three jumpers, and up to 3 shorts. They were
teardrops: drawn in from the side of the pad, they filled it up to the strip the router did not see.

Two changes answer it:

- **Always on:** a teardrop takes as the pad's own copper only the part of the pad that lies away from foreign
  copper by the clearance. What it would add nearer is checked like any added copper, and the teardrop is
  shortened, made narrower or left out. On a board without copper that reaches into a pad nothing changes (the
  bench: byte-identical sessions).
- **`tieDeclared`:** the copper is a net tie only in a footprint that declares one. Otherwise it stays whole,
  of no net, and the router's own check measures the traces of both nets against it, as KiCad does.

On ulx3s (2026-12-06, seed 0) the routing is the same, 494 of 494 connections and 514 vias, and KiCad's errors
of traces and teardrops at the three jumpers went from 11 clearance errors and 1 short to none. What KiCad
still finds there is the footprints' own: their pads overlap the bridge.

!v **On by default since 2026-12-06**; `-Dwe.tieDeclared=false` is the way back.

