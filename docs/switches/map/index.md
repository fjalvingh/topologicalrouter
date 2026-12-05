---
menu:
  sort: 20
---
# The map

[All switches](../index.md)

The map of a layer is built by growing every piece of fixed copper by the clearance plus half the narrowest
trace, so that a trace can be taken as its centre line ([how the router routes](../../routing-explained/index.md), section 4). The gaps between the
grown shapes are the gates, and a gate's width says how many traces pass. These switches change how the copper
is grown and how a gate's room is counted. A micrometre matters here: a design routed at exactly the rule has
gaps with nothing to spare (to-do item T18, "exact against the rule").

| Switch | Default | Status | What it does |
|---|---|---|---|
| `we.cornerCut` | on | default | A square corner of a grown shape is cut where the true, round offset is, not a tenth of the growth outside it. A round pad's shallow corners are left whole. See below. `geom.Inflate`. |
| <a id="we-mitrelimit"></a>`we.mitreLimit` | 1.1 | knob | With `cornerCut=false` only: how far a grown corner may stand out, in growths, before it is cut flat (1.1 as the Python has it). 1.0 cuts every corner and makes the map half as large again. |
| <a id="we-inflateround"></a>`we.inflateRound` | 0 | out | N > 0: round corners of N segments a quarter in place of cut ones, the corners on the true offset (8 was measured). Opens ulx3s's ball gaps and PCBWorld 0024's, but 2.5 times the map's triangles and the larger boards two to four times as slow; it trades boards on PCBWorld. Stays off (the user, 2026-12-01). |
| <a id="we-inflateroundall"></a>`we.inflateRoundAll` | off | out | With `inflateRound`: every item round, not only where two corners close a passage. Measured together with it; "only where needed" gains nothing. |
| <a id="we-inflatetangent"></a>`we.inflateTangent` | on | knob | With `inflateRound`: a convex polygon offset by hand, its sides at exactly the growth and only its corners standing out. Off: every side stands out a little too. |
| <a id="we-inflateoutside"></a>`we.inflateOutside` | on | knob | With `inflateRound`: the corners round the true offset (outside it). Off: on it, a little inside between the points. |
| <a id="we-inflateroundmap"></a>`we.inflateRoundMap`, <a id="we-inflateroundother"></a>`we.inflateRoundOther` | off | tool | Measurements of where round corners count: only the map's items round, or only the other grown shapes (anchors, teardrops). |
| `we.grownBase` | on | default | Near the edge of a rule area, a gate's room, and what a drawn wire keeps from a vertex, are counted for the trace width the copper there was in fact grown for. See below. `board.Locals`, `PlanarMap.vBase`. |
| <a id="we-grownsites"></a>`we.grownSites` | off | out | With `grownBase`: a via site's vertices carry the board's base width. PCBWorld unchanged, the mainboard's U1 subset worse (121 open per variant against 64). |
| `we.atRule` | on | default | A passage exactly as wide as the rules ask takes its trace: the map, the capacity, the drawing and the routed vias at the rule itself. See below. `board.Rules`. |
| <a id="we-atrule-open"></a>`we.atRule.open` | 0.0005 | knob | With `atRule`: by how much (mm) the map's copper is grown less than the rule. |

## <a id="we-cornercut"></a>Corners: `cornerCut`

![A grown corner: the mitre and the cut](sw-cornercut.svg)

A grown square corner is, exactly, a quarter circle round the corner (dashed). The map needs polygons, and the
growth used to be cut off flat at 1.1 growths from the corner (the mitre limit, red): it stands a tenth of the
growth outside the circle on the diagonal. Two pads that face each other corner to corner then measure their
gap two tenths of the growth narrow (PCBWorld 0086: 0.108 mm of a gap of 0.976). With `cornerCut` the flat cut
touches the circle (blue): the grown shape still holds the true offset everywhere, and is no larger. On the
perturbed bench km11g-big leaves 6 open over nine runs against 10; PCBWorld routes 107 of 109.

## <a id="we-atrule"></a>A gap that is exactly the rule: `atRule`

![atRule: a gate where the gap is exactly the rule](sw-atrule.svg)

The map grows copper by the rule *and* the margin (0.001 mm by default), so that nothing is drawn on a limit. A
gap that is exactly clearance + trace + clearance wide (ulx3s: two dog-bone vias 0.8 mm apart, a 0.127 mm trace
with 0.127 either side) is then shut: the two grown shapes overlap by twice the margin and are one shape. With
`atRule`:

- the map's copper and the board's edge are grown by the rule less `atRule.open` (0.5 um), so the two shapes
  leave a gate of 1 um between them;
- a gate's capacity is counted with that opening taken off, so this gate is width 0, which is one trace;
- the drawing keeps the opening from a vertex of grown copper, and the margin too wherever the gates at that
  vertex have room for it (`Relax.keep`, `marginAt`): a trace is drawn at the rule only where it must be;
- a routed via is kept off and checked as its circle, not its polygon, and the hole's radius is out of the
  capacity (`Sites.keepOff`, `Sites.atRule`);
- a gate between two pieces of copper more than 0.1 um under the rule is a wall (`PlanarMap.SNAP`, the files'
  resolution);
- the router's own check accepts a trace at the rule to 0.1 um (`Drc.slack`).

The clearances themselves, and all copper the router lays itself (vias, ways out, bridges), stay at the rule plus
the margin. Measured on 2026-12-03: ulx3s 462 to 463 of 463 signals (423 without), PCBWorld 108 of 109 (107),
PCBWorld 0024 routed in full for the first time. On the perturbed bench (9 boards, 9 perturbations) and the
mainboard (three seeds, 2026-12-04): fewer open on blinkSP1 and km11g-small (each about two standard errors);
km11g-big (4.8 open a variant against 4.4) and the mainboard (33.0 against 31.5, of 24 variants) within the
noise, the mainboard's variants a little more spread (its best and its worst variant both with `atRule`); the
bench's ulx3s copy, which has no planes and never completes, 0.4 more open of 136. **On by default since
2026-12-05**; `-Dwe.atRule=false` is the way back.

## <a id="we-grownbase"></a>Where the base width changes: `grownBase`

A board with local rules (a rule area that narrows the traces inside it, a BGA's escape rule) has more than one
"base" width, the narrowest trace of a place. The copper near an area's edge, where a point is only "maybe"
inside, is grown for the widest base near it. A gate there used to be counted, and a wire drawn past it, as if
for the narrowest base of its own place: each gate the difference too narrow (PCBWorld 0203: 6 % of a trace
round every pad of a QFN). The map now keeps, per vertex, the base its copper was grown for. On the mainboard
2815 gates get more room, none less; 170 that were shut, between balls at the rim of U1's field, take a trace.
