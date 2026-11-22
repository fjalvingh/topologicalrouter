# Mainboard runs and the state, 2026-11-17 to 2026-11-20

Moved word for word from `CLAUDE.md` on 2026-11-22 (the whole file as it was is commit baa0a7c).
Where the text says "above", "below", "under State" or "under Next", it may mean another file of `notes/` (see `notes/README.md`).

## State (2026-11-22: HEAD cbbce22, the night's work committed as 24 commits; older history follows) (2026-11-18, HEAD 40c0325: power layers closed to traces (b4ee89a, Next 1), plane stubs no wider than their pad (40c0325, Next 3); vias out of no-via areas, hole spacing and shared plane vias (f816f9f); the mainboard baseline was run on f816f9f's code. Committed on 2026-11-19: the heap-dump flags in `build.gradle` and `bench.Perturb` (c0ee8ba), the weight of a wire where it is (d1042be, plan step 4), the plane vias before the routing (f1e08d2, plan step 5, first part); the best variant only kept between heats (aa94ba8). Committed on 2026-11-20: the zone priority in `io.Kicad` (f6ebe7a); `plan.Diagnosis` (dabda63), step 1 of the plan of 2026-11-20 under Next; `Ripup.rescue` and the new end of a pass, its step 3 (08df8b8); nine faults of the drawing mended (the commit after it). The trace code used to find them is out of the tree and kept as `build/eval-2026-11-17/rep/broke/trace.patch` (`git apply` it; `-Dwe.trace.pass=true`, `-Dwe.trace.wire=N`). The mainboard run with both is in `build/eval-2026-11-17/mainboard-drawing/` (71 open in KiCad's count))

The latest feature is **dog-bone vias under BGAs** (`plan.Dogbone`; the clearance bookkeeping is in `plan.Room`, shared with `plan.Fanout`).
They are on by default; `--no-dogbone` turns them off and `--dogbone-depth N` sets the depth (default 3).
`docs/architecture.md`, step 0 and step 7, describes how they work.

Mainboard results so far:

| Run | Routed | Vias | SES | Wall | Heap |
|---|---|---|---|---|---|
| 40884ca (second export) | 1030 / 1235 | 1142 | clean | 1:51 | 17.7 GB |
| per-class clearance and custom rules, no dog-bones | 1086 / 1235 | 1302 (680 fanout) | 1 violation (trace-trace 0.091 mm) | 4:04 | 22.1 GB |
| dog-bones at depth 3 | 1145 / 1231 | 1454 | clean (0.159 / 0.155 on a rule of 0.15) | 2:22 | 22.2 GB |
| dog-bones at depth 2 | 1187 / 1231 | 1507 (266 dog-bones, 552 fanout) | clean (0.160 / 0.1565) | 1:29 | 22.1 GB |
| **baseline 2026-11-18**: depth 3, planes closed to traces, capped stubs, via fixes | 1133 / 1231 | 1750 (227 dog-bones, 645 fanout) | clean (0.160 / 0.156; no via in a no-via area; holes 0.275 apart) | 2:04 | 22.2 GB |
| **2026-11-19**: d1042be: the same with a wire weighing what it takes where it is, `-Xmx8g` | 1177 / 1231 | 1740 (227 dog-bones, 619 fanout) | clean (0.156 / 0.156) | 2:04 | 9.4 GB |
| **2026-11-19**: f1e08d2: the same with the plane vias placed before the routing | 1145 / 1231 | 1890 (227 dog-bones, 725 fanout) | clean (0.160 / 0.150) | 2:48 | 9.5 GB |
| **2026-11-20**: dabda63 with the repair of the working tree (`Ripup.rescue`, the new end of a pass; `rep/we-rep4.jar`), not the drawing fixes | 1174 / 1231 | 1935 (227 dog-bones, 721 fanout) | clean (0.160 / 0.150) | 3:37 | 9.6 GB |
| **2026-11-20**: 9dd2507: the repair and the nine drawing fixes | 1178 / 1231 | 1921 (227 dog-bones, 721 fanout) | clean (0.157 / 0.150) | 3:29 | 9.5 GB |
| **2026-11-21**: 0946b42 with the window (`--cost window=1`, uncommitted), `--heat 8 --workers 24`, `-Xmx16g` | 1169 / 1231 | 1931 (227 dog-bones, 721 fanout) | clean (0.157 / 0.150) | 1:20 | 18.0 GB |
| **2026-11-21**: 0946b42 control, `--heat 8 --workers 24`, `-Xmx16g` (`mainboard-heat8`) | 1178 / 1231 | 1921 | clean; SES identical to 9dd2507's | 1:42 | 18.1 GB |
| **2026-11-21**: 0946b42 with the escape and the drawing fixes B and D (`rep/we-esc-draw.jar`, uncommitted; `mainboard-escape`) | 1179 / 1231 | 1932 (6 of them escape vias) | clean (0.159 / 0.150) | 1:43 | 18.2 GB |
| **2026-11-21**: bac98b1 with the ways out laid before routing (`plan.Breakout`, uncommitted; `brk/we-brk2.jar`; `mainboard-breakout`); has the second fill, not B and D | 1180 / 1231 | 1946 (218 dog-bones, 2 escape vias) | clean (0.157 / 0.150) | 1:55 | 18.0 GB |
| **2026-11-22**: 0d8b3b0 with the night's changes 2 to 15 (uncommitted; `brk/we-n16.jar`; `mainboard-n16`), `--cost viaTries=8` | 1212 / 1251 (20 of them branches to plane pads) | 1961 | clean (0.156 / 0.150) | 1:57 | 18.0 GB |
| **2026-11-22**: the same with changes 16 to 21 as well (`brk/we-n25.jar`; `mainboard-n25`) | 1214 / 1251 | 1994 | clean (0.158 / 0.150) | 2:05 | 18.1 GB |
| **2026-11-22**: the same with 24 and 25 as well (`brk/we-n33.jar`; `mainboard-n33`) | 1214 / 1251 | 1893 | clean | 2:02 | 17.9 GB |
| **2026-11-22**: that jar with `--no-breakout-back` (`mainboard-n33-noback`): KiCad 33 open, all signals | 1219 / 1251 | 1963 | clean | 2:08 | 18 GB |

**The baseline in KiCad's count** (zones filled; `build/eval-2026-11-17/mainboard-d3-planes-closed/`, check with `tools/kicad_check.sh`):
213 of 2358 connections open, where the depth-2 result had 402.

| | depth 2, planes open | baseline |
|---|---|---|
| open in the 7 plane nets | 358 | 115 (GND 67, +3V3 26, +5V 7, +1V0 5, BUS_5V 5, EXT_IN 4, MGTAVTT 1) |
| open in signal nets | 44 | 98 (as the router reports) |
| plane pads the router names as not reached | 275 | 111 |
| KiCad DRC | 18 `items_not_allowed`, 9 `hole_to_hole`, 1 `starved_thermal`, 8 `skew_out_of_range`, 10 `via_dangling` | 7 `skew_out_of_range` (skew is left to KiCad), 17 `via_dangling`, nothing else from the routing |

Open signal connections of the baseline by ring of U1: ring 1: 4, **ring 2: 46**, ring 3: 5, rings 4 to 10: 15, not at U1: 26.
Ring 2 was the largest single cause; the nets with most open were MGTAVCC 7, +1V8 6, /power/MGT_1V8 6.

**With the weight fix (2026-11-19, `build/eval-2026-11-17/mainboard-local-weight/`): 194 of 2358 open in KiCad's count.**

| | baseline | with the weight fix |
|---|---|---|
| open in signal nets (KiCad) | 98 | 53 |
| open in the 7 plane nets (KiCad) | 115 | 141 (GND 90, +3V3 34, +1V0 5, +5V 4, EXT_IN 4, BUS_5V 3, MGTAVTT 1) |
| plane pads the router names as not reached | 111 | 138 (plane vias 645 -> 619) |
| open per variant of the portfolio | 96 to 152 (median 105) | 52 to 93 (median 71): every one of the eight is better |
| signal balls of rings 1 to 3 leaving by a trace past the outer row / by a via inside / not at all | 50 / 24 / 43 | 80 / 23 / 14 |
| KiCad DRC | 7 `skew_out_of_range`, 17 `via_dangling` | 9 `skew_out_of_range`, 18 `via_dangling`, nothing else from the routing |

Open signal connections by ring of U1 (52 listed): ring 1: 2, **ring 2: 14** (was 46), ring 3: 2, rings 4 to 10: 9, not at U1: 25.
The nets with most open: /power/MGT_1V8 5, +1V8 3, SB2, SB4 and SB6 2 each; MGTAVCC is routed.
What the signals gained the planes lost: 27 more plane pads have no room for their via once the traces are down
(the fanout runs last), which is plan step 5.

**With the plane vias first (2026-11-19, f1e08d2, `build/eval-2026-11-17/mainboard-planes-first/`): 106 of 2358 open in KiCad's count.**

| | weight fix, vias last | plane vias first |
|---|---|---|
| open in signal nets (KiCad) | 53 | 85 |
| open in the 7 plane nets (KiCad) | 141 | 21 (+3V3 9, EXT_IN 4, +1V0 3, +5V 3, BUS_5V 1, MGTAVTT 1; GND none) |
| plane pads the router names as not reached | 138 | 14 (the 14 that have no place on the empty board) |
| open per variant of the portfolio | 52 to 93 (median 71) | 84 to 94 (median 86.5): every one is worse than the old best |
| signal balls of rings 1 to 3: trace out / via inside / none | 80 / 23 / 14 | 74 / 23 / 20 |
| open by ring of U1 (router's list) | ring 1: 2, ring 2: 14, ring 3: 2, rings 4 to 10: 9, not at U1: 25 | ring 1: 6, ring 2: 17, ring 3: 6, rings 4 to 10: 9, not at U1: 46 |
| triangles / wall time | 96 209 / 2:04 | 136 698 / 2:48 |
| KiCad DRC | 9 `skew_out_of_range`, 18 `via_dangling` | 9 `skew_out_of_range`, 18 `via_dangling`, 1 `copper_sliver` (warning) |

**With the repair (2026-11-20, `build/eval-2026-11-17/mainboard-rescue/`): 75 of 2358 open in KiCad's count** (one run; the
zone fix f6ebe7a is in it too, which moved a few plane vias and counts six +3V3 pads as open that were wrongly taken as served).

| | plane vias first (f1e08d2) | with the repair |
|---|---|---|
| open in signal nets (KiCad) | 85 | 56 |
| open in the 7 plane nets (KiCad) | 21 | 19 (+3V3 7, EXT_IN 4, +1V0 3, +5V 3, BUS_5V 1, MGTAVTT 1) |
| plane pads the router names as not reached | 14 | 20 (13 with no copper of their plane within reach, 7 with no place) |
| KiCad DRC | 9 `skew_out_of_range`, 18 `via_dangling`, 1 `copper_sliver` | 9 `skew_out_of_range`, 19 `via_dangling`, nothing else from the routing |
| wall time | 2:48 | 3:37 |

The router's own causes for its 55 open connections (`why` in `mainboard.json`, the summary at the end of the log):
18 with no room in a gap (`CHANNEL`), 14 taken off for a rule their trace broke (`RULE`), 14 whose via does not fit (`VIA`),
7 with traces across the way (`CROSSING`), 2 walled in. By part: U1 12 (10 of them no room in a gap), U202 6, J1 4 (all `RULE`,
against traces of FPGA-INHIBIT and RETURN), RN1202 3 and RN1102 2 (vias of the neighbouring level-shifter nets), C40 and C43 2 each.
The 14 `RULE` ones and part of the `VIA` ones are what the drawing fixes below are about; they were not in this run.

**With the drawing fixes as well (2026-11-20, 9dd2507, `build/eval-2026-11-17/mainboard-drawing/`): 71 of 2358 open in KiCad's count**
(one run): signals 52 (was 56), plane nets 19 as before (the same pads); DRC 9 `skew_out_of_range`, 15 `via_dangling`, nothing
else from the routing; length ratio 1.269 (was 1.281); 3:29.
The router's causes for its 51 open connections: `CHANNEL` 19 (11 through a gap narrowed by `penalise`, 6 too narrow when empty),
`RULE` 12 (was 14), `VIA` 12 (was 14), `FITS` 4 (room came after the last try), `CROSSING` 2 (was 7), `WALLED` 2.
By part: U1 10, U202 6, RN1202/U1202 3, U6 and C43 3 (/power/MGT_1V8), J1 2 (was 4).
**The fixes did not take the `RULE` cases away on this board: 12 are left, and they are other faults.**
Three are a trace drawn through foreign copper (0 mm: BUS_5V_PRESENT against /power/G_BUS_DRV, two of /power/EXT_PRESENT against +5V),
one 0.078 where 0.16 against GND (MPU_PCIE_CLK_N at J1604), four near misses between traces (0.3528 where 0.36: MD5-L, MD7-L, TP3-H;
0.3235: Q-F4-5), the rest wide classes (BUS_5V_F 1.08 where 1.21, +1V8 0.26 where 0.46, GNDADC 0.2 where 0.26, TP2-H 0.23 where 0.26).
Not traced yet (apply `rep/broke/trace.patch` and route the nets round them).

**With the plane vias first** (the run before): 120 plane connections gained for 32 signal connections lost, one run each. Two things stand out:

- **Where the signals were lost: a part over a part.** 23 of the 46 open connections away from U1 (5 before) are `/level/Q-F*` and `/level/Q-S*`:
  a resistor network on the front (RN202, 0.5 mm pitch) directly over a TSSOP on the back (U202, 0.65 mm pitch), each connection
  a front pad to a back pad 0.6 mm away, so each needs a via right there. With the vias last the signals took those sites
  (Q-F2: all 8 routed, seven with a via beside the parts); placed first, the plane vias of U202-20 (+3V3), its capacitors and RN202's GND pads stand in them (Q-F2: 3 of 8).
  A plane via can stand anywhere within reach of its pad; such a signal via cannot. The placement takes the nearest legal spot
  and does not know which spots are scarce.
- **A higher-priority zone of another net is not taken out of a plane (8 pads, a bug, older than this change).**
  The +3V3 zone is the board-wide one on PWR at priority 0; the +5V, BUS_5V (priority 1) and +1V0, MGTAVTT (priority 2) zones lie in it.
  The DSN gives every plane's outline and no priority, so the router takes +3V3 to be everywhere in its outline.
  Eight +3V3 pads (C37-1, C38-1, R35-1 with C57-1, C63-2, C64-2, C66-2, L3-2, R38-1, C1533-1) got a via that stands in the +5V,
  BUS_5V or +1V0 zone: KiCad cuts that zone clear of the via and the pad stays open (no short). Six of them were open the same way
  in the run before. That is 8 of the 21 open plane connections; the other 13 are the router's 14 less U10-5, which touches its pour.
  **Fixed (2026-11-20, f6ebe7a):** `io.Kicad` reads every copper zone (`Kicad.Zone`: net, layer, outline,
  priority, clearance, teardrop), and `Kicad.overlaid` (from `apply`) takes out of each pour the outlines of zones of other nets
  and higher priority on its layer, with the larger of the zones' and the nets' clearances round them. A pour is matched to its
  zone by net, layer and outline; equal priorities and teardrops are left alone. Without the `.kicad_pcb` nothing is known and nothing changes.
  - **Checked:** 213 tests (new: `IoTest.aZoneOfHigherPriorityIsTakenOutOfAPlane`); the nine bench boards byte-identical (`zone/bench`).
  - **Empty mainboard** (`Left5`): 20 plane pads with no place instead of 14. The six more are +3V3 pads in the +5V zone,
    2.8 to 10 mm from +3V3 copper (R35-1, C57-1, R38-1, C37-1, C38-1, L3-2): they were counted as served and were not.
    C63-2, C64-2, C66-2 and C1533-1 get a via in +3V3 copper now.
  - **Rings 1 and 2 subset with the fanout on, through KiCad** (`zone/before`, `zone/after`): open in the plane nets 21 -> 19
    (+3V3 9 -> 7), and the 19 are exactly the router's 20 less U10-5: the router's count of plane pads and KiCad's now agree.
    231 of 232 routed (was 229; one run). The 54 `clearance` errors of that check (4 before) are all the subset tool's:
    a trace past a pad of a net `RouteSome` left out, at 0.156 mm or more where that pad's class asks 0.2.
  - Those six pads, like the 14, need a routed connection to their plane (step 5, second part).

- **Dog-bones on the mainboard:** 227 vias under U1, 157 for plane balls and 70 for signal balls. That is every ball they were wanted for.
- **Where the open U1 connections are, by ring:**
  - Without dog-bones: ring 2: 46, ring 3: 26, rings 4 to 11: 54, not at U1: 23.
  - With dog-bones at depth 3 (only the 55 of 86 listed before the crash below): ring 1: 1, ring 2: 34, ring 3: 1, deeper: 2, not at U1: 17.
  - With dog-bones at depth 2 (all 42 listed): ring 1: 2, ring 2: 1, ring 4: 4, ring 5: 4, ring 6: 2, ring 9: 2, not at U1: 27.
    Most of the U1 ones are the transceiver corner (D6 to F10: MGTAVCC, PCIe refclk, MGTRREF).
  - Plane pads not reached: 233 without dog-bones, 275 at depth 2 (fanout vias 680 -> 552).
- **The depth-3 run's crash:** it crashed after writing the SES. An open connection ended at a dropped dog-bone via.
  This is fixed in e315589: a dog-bone at which an open connection ends is kept, so hand routing can start from it.
  `RouterTest.theDogboneOfAnOpenConnectionIsKept` covers it.
  Because of the crash, that run never printed its count of plane pads not reached (the run before it had 233).

## Findings of 2026-11-17 (evaluation of the open issues)

Tools and results are in `build/eval-2026-11-17/` (ignored by git, gone after `./gradlew clean`).
Every figure is from one run, not from perturbed runs.

- **The routed count flatters the result.** KiCad's count on the depth-2 result, with the zones filled: 402 of 2358 connections open, where the router reports 44 of 1231 plus 275 plane pads.
  The GND net is in 167 pieces and +3V3 in 100.
- **Signals are routed on the plane layers.** The DSN declares GND and PWR as `(type power)` and `io.Dsn` ignores it.
  At depth 2, 13.4 m of 31.3 m of copper lies on those two layers, and 208 of 699 nets use one.
  `--layers F.Cu B.Cu` is no way out: it drops the planes and their pours.
- **Depth 2 beat depth 3 through those layers.** Its ring-2 nets have 3.3 m of 5.3 m of trace on GND and PWR.
  So the depth comparison in the table above does not hold once the planes are closed to traces.
- **Ring 2 of U1 is not short of channels.** The map gives 78 of the 84 outer channels room for one trace.
  Routed with no other nets on the board: ring 2 alone 38 of 40, rings 1 and 2 38 of 40, all U1 nets at depth 3 32 of 40.
  On the full board at depth 3: 0 of 40, and no trace passes between two balls in any full run.
  Only 18 dog-bone vias sit in the gaps ring 2 leaves through, so the vias do not block it.
  What shuts ring 2 in when the rest of the board is negotiated is not found yet.
- **Plane pads not reached (275 at depth 2).** All 157 plane balls of U1 get their dog-bone, so the dog-bones are not the cause.
  - About 100: the stub is drawn at the class width (2.0 mm for +5V and BUS_5V, 0.6 mm for +3V3) and cannot leave a small pad.
    With the stub capped at the pad's narrow side, the fanout on the unrouted board leaves 49 pads instead of 150.
  - 160: room on the unrouted board, lost to routed traces because the fanout runs last.
  - 10: no plane of their net within reach (EXT_IN's pour is on one layer only); plane nets are never routed as traces.
  - 5: an earlier fanout via took the place.
- **Wide classes and pairs:** 22 of the 42 listed open connections are on Power, Power-5V or DiffPair-100 nets.
  Six fail even with no other net on the board (BUS_5V_F, two of +1V8, two of SD_3V3, PCIE_MPU_TX_N).
  Fifteen route alone and fail when the 27 troubled nets are routed together.
- **ulx3s is no BGA test** as exported: 254 of its pads are inside keepouts, it routes 211 of 462 and no dog-bone fits.

**Routing a few nets on the real board** is what made this quick: `RouteSome out.ses nets.txt board.dsn [options]`
(in `build/eval-2026-11-17/tools/src`) gives every other signal pad no net and turns the fanout off.
The 27 troubled nets take 5 minutes and leave 21 of 85 open; all U1 nets take 43 minutes.

