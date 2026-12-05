---
menu:
  sort: 70
---
# Planes

[All switches](../index.md)

A plane net (ground, a supply) is joined through its pours: a pad of it counts as joined once it lies in the
pour or has its via to the plane layer. Where the pour shares its layer with traces, other nets' traces cut it,
and before 2026-12-03 the router did not see that (to-do item T24): ulx3s with every signal routed had its +3V3
plane in 21 to 27 pieces. These switches count the pieces as KiCad does, and join what is cut off.

![A plane cut into groups, counted and joined](sw-planes.svg)

| Switch | Default | Status | What it does |
|---|---|---|---|
| <a id="we-planes-count"></a>`we.planes.count` | on | default | At the end of every run, a report of what the routing leaves of each plane net that has a pour: the pour's fill (its outline less every other net's copper grown by the clearance, less what is narrower than the zone's least width), each pad joined to it directly or by the thermal spokes that are left, the pads in groups, the pads cut off named. Agrees with KiCad's count on Glasgow, CPArti and the mainboard on every net, ulx3s within one to four connections. Changes no routing. `plan.Planes`. |
| `we.planes.join` | on | default | A group of a plane net's pads that the routing has cut off is a connection to route. See below. `Router.joinPlanes`. Default since 2026-12-05; `=false` to go back. |
| <a id="we-planes-joinnear"></a>`we.planes.joinNear` | 3 | knob | With `planes.join`: besides the spanning tree's joins, each pad has a waiting join to this many nearest pads of its net. |
| <a id="we-planes-joinrounds"></a>`we.planes.joinRounds` | 6 | knob | With `planes.join`: rounds of counting and placing, at most. They go on while a join between two groups is left to try. |
| <a id="we-planes-joinrescue"></a>`we.planes.joinRescue` | on | knob | With `planes.join`: a join for which no way had room is given one by `Ripup.rescue` (what of the router's own is in its way goes out, the join goes in, they are put back where they fit), kept only if the board then draws clean and nothing is open that was not. |
| `we.planes.dear` | 1 | candidate | K > 1: on a layer that holds the only pour of a plane net, over half the board, another net's trace counts K times its length in every search. On ulx3s (K = 2) a third less trace on that layer, but the traces cut the other plane instead, and the end is no better and slower. Stays off. |
| <a id="we-planes-debug"></a>`we.planes.debug` | off | tool | `=NET`: each piece of that net's fill, with its area and bounds, printed. |

## <a id="we-planes-join"></a>Joining the groups: `planes.join`

The joins wait while the variant routes: each is a connection of the plane net (the spanning tree over the
net's pads and vias, and the nearest pads, `joinNear`), set aside. At the end of each variant the planes are
counted, the joins that bridge two groups become connections and are placed by the last fill, and it is counted
again, for up to `joinRounds` rounds; a join with no place stays open. The routed count includes them, so with
the joins a run's open count has the plane groups in it and an older run's does not: compare signals, and
KiCad's count.

Measured on 2026-12-03 with `atRule` and `giveBack.drawn`: ulx3s 489 of 490 on seed 0, every plane net joined by
our count, KiCad 4 open (one signal, and three pads where KiCad's own fill stops the spokes short, on the
designers' board too); km11g-small 247 of 247, its GND whole (it was in 11 groups). PCBWorld has no plane net
with a pour and does not change.

On the night of 2026-12-04 (with `atRule` and `giveBack.drawn`, against runs without the three), KiCad's open
count came down on every board with planes: ulx3s from 25 to 26 to 1 to 2 on three seeds, PocketBeagle from 8,
8, 6 to 3, 4, 1, CPArti from 79 to 63, Glasgow from 31 to 25, and the mainboard's open signals from 25.0 to
22.0 (a mean over three seeds). Default since 2026-12-05.

## <a id="we-planes-dear"></a>Keeping traces off a plane's layer: `planes.dear` (tried, off)

The joins mend what the traces cut. The other way is to cut less: on a layer that holds the only pour of one
or more plane nets, over half the board, a millimetre of another net's trace counts K millimetres in every
search, so a route goes there only where the other layers have no room (`PlanarMap.dear`, used in the A*
search). Of our boards only ulx3s has such a layer (In1.Cu: +3V3, 2V5_3V3, +1V1).

It does what it says. On ulx3s at K = 2 there is a third less trace on In1.Cu (two thirds less at K = 4), the
+3V3 fill comes in fewer pieces (48 against 77 on average), and fewer groups are cut off before the joins. But
the end is no better: KiCad open 2, 3, 6 against 4, 1, 3 on three seeds, and up to twice as slow. The traces
kept off In1.Cu go to In2.Cu, which carries the GND pour, so the cutting moves to the other plane, and the
signals lose a layer's worth of room. With the joins in place the cuts were mended already. It stays off.
