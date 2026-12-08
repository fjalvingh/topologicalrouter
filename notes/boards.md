# The boards and how they are measured

What each board is and what it tests: `DEVELOPMENT.md`, section 2. Here: where the large boards came from, what was
changed on the copies, and the scratch tools that measure them. The tools are in `build/eval-2026-11-17/` (ignored
by git, gone after `./gradlew clean`); scripts there that name `to.etc.weaveengine` work only with jars built
before the rename of 2026-12-03 (a new jar's classes are `to.etc.rr.*`).

## The large boards (`boards-large/`)

Each is a DSN with its `.kicad_pcb`, `.kicad_pro` (and `.kicad_dru` where it has one) beside it, made by
`tools/export_dsn.py` from a copy with the tracks and vias taken off. Not in `boards/`: the perturbed sets would
change, and they are too large for them.

- **omnibone-mainboard**: 4 layers (two planes), 3400 pads, a 484-ball BGA at 1.0 mm, nine pairs, custom rules.
  Its routed source is `~/hobby/git/omnibone/kicad/mainboard/` (never written to; a copy in `ref/mainboard-designers.*`).
- **Glasgow revD1** (0BSD), from `~/git/routing/examples/glasgow/hardware/boards/glasgow/revD1` (7211 tracks and
  1532 vias taken off): 6 layers (In1, In4 planes), 2557 pads, a BGA-256 at 0.8 mm and two BGA-24, 29 pairs. Its one
  net class set on the copy to 0.09 / 0.1 mm (the class said 0.2; the original routing is mostly 0.09).
- **CPArti** (no licence stated: ignored by git), from `~/git/routing/examples/CPArti-FPGA-Development-Board`
  (files renamed from "CPArti FPGA dev board"; 6487 tracks, 1785 arcs, 1149 vias off): 4 layers (In1, In2
  planes), 1535 pads, an Artix-7 FTG256 at 1.0 mm, six net classes, 10 plane nets, pours on the routed layers.
  Its layers are named `In1(GND).Cu`, `In2(VCC).Cu`.
- **PocketBeagle** (CC-BY-4.0), `KiCAD/PocketBeagle.kicad_pcb` of github.com/beagleboard/pocketbeagle (KiCad 4,
  loaded and saved by pcbnew 10; 1297 tracks, 171 vias off): its class had clearance 0 (from EAGLE); on the copy
  0.1524 mm trace and clearance, vias 0.635 / 0.381, the layer DigitalGND a power plane. 4 layers, 484 pads, the
  OSD335x SiP (256 balls at 1.27 mm), 12 plane nets. Routed with `--no-breakout`.
- **ulx3s** from its KiCad source (`boards-large/ulx3s.*`; the bench's `boards/ulx3s.dsn` is an older export): the
  hole clearance set to 0.2 through pcbnew (the copy had KiCad's default 0.25, which is not the designers' rule);
  via channels between the balls exactly as wide as the rules ask; In1.Cu carries the +3V3 pour and is "signal".

The designers' routed boards, to compare lengths, vias, pairs and plane groups with: `ref/`.

## PCBWorld-Bench

109 small real boards, from `~/git/routing/examples/autorouter-bench` (D3-A 99, D3-B 10). A board passes when
KiCad's DRC has no error and nothing is unconnected. `pw/pw.sh JAR RUN PAR [ARGS]`, about 7 minutes; two seeds,
since a board or two flips on any small change. References that fail KiCad's DRC themselves: 0024, 0203.

## Running

- The mainboard: `night2/mb4.sh` (`--heat 4`, `-Xmx8g`) or `night2/pair2.sh "NAME|SEED|PROPS|ARGS|JAR" ...`
  (two side by side; at `--heat 8` up to 18 GB each). A diagnostic run stopped after the first drawing:
  `-Dwe.stopAt=drawn -Dwe.t1.kinds=true -Dwe.t1.split=true -Dwe.t1.splitList=3000` (75 min).
- Any large board: `night2/brd2.sh JAR NAME BOARD SEED XMX "PROPS"`.
- PocketBeagle: `pbt/pbtest.sh` (`--no-breakout`, three seeds after the first drawing, ~95 s), `pbt/pbfull.sh`.
- ulx3s: `ulx3s/u.sh`, `ulx3s/u2.sh` (In1.Cu as a power layer, a scratch DSN).
- `scratch-2026-12-06/` (kept from the scratchpad before a reboot): `bench-cb/run1.sh V REF` (the bench check:
  every bench board with `bench-cb/V.jar`, its SES compared with `bench-cb/REF`; `bench-cb/at` is the reference
  of the defaults of 2026-12-05 evening, still byte-identical with `night6/rr-late.jar`), `pic/src/DrawSes.java`
  and `pic/crop.sh` (the pictures of `docs/examples/`), `pic/ulx3s` (the whole ulx3s of 2026-12-05, T27's
  control), `tools/blink.sh NAME "PROPS"` (blinkSP1's perturbed set alone, about a minute; `W=` the jar),
  `tools/blinksum.py SET...` (per stage, over all variants), `tools/Pitch.java` (median pad pitch and board size
  per board).
- `scratch-2026-12-06/round/` (2026-12-06): `sub.sh NAME JAR "PROPS" [SEED]`, the mainboard's nine pairs alone
  (`mb18.nets`, plane vias, 4 GB, about 2.5 min), `cls/` the `RouteSome` it runs; the jars of 4f62b3e's
  successors used to find ETH_TRD1's loss (`rr-<commit>.jar`); `pic/` the meander pictures.
  `scratch-2026-12-06/u8/`: `sub.sh NAME "PROPS" [SEED] [NETS]`, Glasgow's nets at U8 (`u8.nets`, 191 nets, 87
  to 115 min) or its LVDS corner (`corner.nets`, 50 nets, 6 min without pairs, 46 with). `sub2.sh JAR NAME
  "PROPS" [SEED] [NETS]` takes the jar (runs `round/cls`); `sub3.sh`, the same arguments, runs `u8/cls2`, a
  `RouteSome` compiled against `night7/rr-195b257.jar` that names a pair's lead nets (2026-12-08; source
  `tools/src/to/etc/rr/bench/RouteSome.java`). `adc.nets`: the 37 nets named /ADC/ (2 to 5 min).
- `night7/` (2026-12-07 to 08): `mb8x.sh JAR NAME "PROPS" [ARGS]` (the whole mainboard at `--heat 8` under
  `-Xmx${X:-20g}`, then KiCad's check), `rr-195b257.jar` (the default of 46 pitches), `rr-passes.jar` (the same with
  `pairs.again.passes`, in the tree since 2026-12-08).
- `night8/` (2026-12-08): `glasgow.sh JAR NAME SEED XMX "PROPS"` (Glasgow whole at heat 8, then KiCad), `face.sh`,
  `after.sh`, `neck.sh` (the night's queue, each waiting on the one before by pid), `smoke/` (the neck's smoke run),
  `read.py` (the night's results in one report, each set against its control).
- Perturbed sets: `night2/pt.sh NAME "PROPS"` (`W=JAR`, `JOBS=N`); one board with each switch: `sw/sw.sh JAR OUT BOARD`.
- A few nets on a real board: `RouteSome out.ses nets.txt board.dsn [options]` (nets files `t1/union.nets`,
  `t1/j1603.nets`, `level.nets`, `rep/*.nets`, `step4/ring12-plus2.nets`).

## Measuring

- KiCad's count and DRC of a session: `tools/kicad_check.sh DIR SES` (fills the zones; also a line of `pairs.py`).
- A mainboard run beside a control: `tools/mbeval.sh RUNDIR [CONTROLDIR]`; stage by stage: `tools/stages.py RUN...`.
- Perturbed sets: `bench.Perturb --compare A B`; summed per board `tools/psum.py A B`; over all variants
  `tools/pall.py SET...`.
- The first drawing's violations by kind, place and verdict: `tools/diag.py RUN [RUN2]`, `tools/cell.py`; trace
  pairs drawn too near: `tools/near3.py SES CLEARANCE`.
- Planes: `t24/planes.sh RUNDIR BOARD JAR | python3 t24/cmp.py` (our count beside KiCad's), `tools/grp.py BOARD
  NET` (a net's groups), `tools/zoneclr.py BOARD`, `tools/thermals.py BOARD`, `tools/starved.py RUNDIR/kicad BOARD`.
- Against the designers: `tools/pairs.py` (the share of a pair at its gap), `tools/lens.py REF RUN.json NAMES`
  (lengths net by net), `tools/detour.py`, `tools/wound.py`, `tools/round.py`, `tools/hops.py` (long ways round and
  wound traces), `tools/ball.py`, `tools/exits.py SES rings...` (how U1's balls leave the array), `tools/look.py`
  (a window of a routed board to scale). Lengths of our runs from the run's JSON: a board read back through KiCad
  has every teardrop as a fan of tracks.
- Via channels between balls: `ViaChannel -Dpitch=P`.
