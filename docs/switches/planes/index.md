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
| `we.planes.stubs` | off | candidate | A trial, with `--fanout-last`: the vias that join pads to their net's plane are laid in the routing when a variant has routed, each with a short trace from its pad, and the board is drawn with them. See below. `plan.PlaneStubs`, `Router.planeStubs`. |
| <a id="we-planes-stubs-reach"></a>`we.planes.stubs.reach` | 3.0 | knob | With `planes.stubs`: mm from the pad's centre within which a place for its via is looked for. |
| <a id="we-planes-stubs-tries"></a>`we.planes.stubs.tries` | 8 | knob | With `planes.stubs`: places tried for one pad in one round, the cheapest first. |
| <a id="we-planes-stubs-rounds"></a>`we.planes.stubs.rounds` | 4 | knob | With `planes.stubs`: rounds in which a pad whose via broke a rule when drawn is tried at another place; after them it is given up and left to the vias placed after the drawing. |
| <a id="we-planes-stubs-near"></a>`we.planes.stubs.near` | 1.0 | knob | With `planes.stubs`: mm by the round; a violation of the drawing that names no stub (traces a stub pushed aside) is laid to every stub whose via stands this near a trace it names. |
| <a id="we-planes-stubs-first"></a>`we.planes.stubs.first` | off | tool | With `planes.stubs`: `=FILE`, a file of pad names (`REF-PIN`, one a line); those pads get their via before the routing, as every pad does without the trial. For the pads whose room the traces took in an earlier run. |
| <a id="we-planes-stubs-debug"></a>`we.planes.stubs.debug` | off | tool | With `planes.stubs`: each round's line (laid, without a place, given up, violations) on the error output as it happens, with the count of pads without a place by reason. |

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

## <a id="we-planes-stubs"></a>Plane vias laid when the signals are routed: `planes.stubs` (a trial, off)

A pad of a plane net that its plane does not reach needs a via down to the plane. By default those vias are
placed before anything is routed: each pad finds the place nearest to it on the empty board, and the vias then
stand as pads of the board that every trace goes round and nothing can ask to move. With `--fanout-last` they
are placed when the board is drawn, among copper that does not move either.

!i The mainboard routed with `--fanout-last` (two seeds, 2026-12-09) shows what the vias placed first cost the
!i signals: the best of eight variants left 2 and 4 signal connections open against 17 and 16 with the vias
!i first, the median variant 17 and 10 against 27 and 22. But 157 and 161 pads of plane nets then found no room
!i for a via among the drawn traces.

The trial is the middle. With `--fanout-last -Dwe.planes.stubs=true` no plane via stands while the signals
route. When a variant has routed and drawn clean:

1. Each pad without its plane gets a connection of its own: a search from the pad through gaps with room, as
   far as `planes.stubs.reach` lets it; of the points it reached where a via may stand, those inside a plane of
   the net are tried, the cheapest first (`planes.stubs.tries`). The via is put in the routing as a routed
   via is, with one trace from the pad to it.
2. The board is drawn with them. The traces beside a new via are drawn where the gaps leave them room, so they
   move aside as they do for a routed via.
3. A stub whose drawing breaks a rule is taken out and its place barred, and the pads are tried again, for
   `planes.stubs.rounds` rounds; then the pad is given up. Where the traces a stub pushed aside break a rule
   between themselves, the check does not say which stub it was, and the place may be far from the via (a
   trace that goes round a via lies differently all along): it is laid to every stub whose via stands within
   `planes.stubs.near` millimetres times the round of one of those traces. They are tried at another place
   in the first round and given up from the second. If the drawing is still not clean eight rounds after
   `planes.stubs.rounds`, no stub is kept.

A pad that has no place for a via on the empty board (no copper of its plane near it, mostly) will have none
later: it gets a trace to copper of its net, routed with the signals, as it does by default. The pads that get
no stub are left to the vias placed after the drawing. A stub is no connection of the board: the counts of
routed and open leave them out, and the result says how many pads were joined this way.

On a part of the mainboard (the nine pairs' nets, 1011 pads of plane nets without their plane) 720 to 730 pads
get their stub, the vias placed after the drawing serve 145 more, 16 are joined by a trace, and 3 pads stay
without their plane where the default leaves none: a trace runs where their via would stand, and the trial
does not take a trace out for a via. A round of stubs draws with 4 to 14 violations and the second or third
round is clean.

!w On the whole mainboard (one seed, 2026-12-10) the trial routes the signals better and the board worse: 6
!w connections open in signal nets against 18 at the defaults, but 81 plane pads left without a via (56
!w connections open in plane nets) where the defaults leave none, and three times the time. It is not a gain
!w as it stands. It places more vias than the default (every pad its own, where the vias placed first let pads
!w share one).

