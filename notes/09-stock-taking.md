# Stock-taking, 2026-11-27: where the open connections come from, and what the approach assumes

Asked by the user after the night of 2026-11-26 to 27: progress is slow, experiments take a night, and the work
seems to go back and forth. This is a reading of the results there are, no new runs.

## 1. The trajectory

KiCad open on the mainboard (one run each, later the mean over seeds):

| when | run | KiCad open |
|---|---|---|
| 2026-11-18 | baseline `d3-planes-closed` | 213 |
| 2026-11-19 | plane vias first | 106 |
| 2026-11-20 | the repair and the drawing fixes | 71 |
| 2026-11-21 | the night's changes (R2), R5 | 40, 33 |
| 2026-11-22 | the width rule (w2) | 27 |
| 2026-11-23 to 26 | pe, sq, wd, pl, r8 over three seeds each | 30.3, 29, 28.3, 32.3, 30.3 |
| 2026-11-27 | `repLegal=try` over three seeds | 28.7 |

Since 2026-11-21 the kept result has stood at 25 to 35; the per-variant sum went from about 330 to about 280.
Each step since is within or near the seed spread (about 25 on the variant sum), so it takes three mainboard runs
(6 h) to see one. The measuring, not only the router, is what has become slow.

## 2. Where the open count is set (mainboard `r80` / `r81` / `r82`, all 24 variants)

| stage | open (a variant) | over-full gates |
|---|---|---|
| committed (first routes) | 152 to 246 | 5044 to 6009 |
| main negotiation, its best round | 42 to 77 | 158 to 319 |
| settled (legalise: what is over-full ripped, `fill`) | 22 to 40 (sum 243 / 259 / 216) | 0 |
| finished (after the drawing, its repair, drop, refine) | 26 to 51 (sum 316 / 285 / 297) | 0 |

- **The main negotiation never converges on the mainboard.** Every one of the 24 variants stops on its stall limit
  ("stop: stalled", 8 rounds without a better key) after 19 to 43 rounds, with 158 to 319 gates still over-full.
- **Then `legalise` decides who is open**: it rips blind on the over-full gates; 22 to 40 a variant stay open. That
  is about 80 % of the final count.
- The drawing and its repair add the remaining fifth, by the same pattern on a smaller scale: the repair's
  negotiation never beats its start (0 of 166, `08-drawing.md` 11.2), so its result is `penalise` + `legalise`.
- On the subsets (`level`, `union`) the negotiation ends with 1 to 12 open and few over-full gates: they have room
  the mainboard does not (the other nets' traces are absent; on the mainboard the level nets are 8 to 13 of the
  kept result's ~30 open, on the subset about 3 a variant). **They do not test the mainboard's problem.**

So the router's result on a hard board is mostly what a blind rip makes of a negotiation that stalled. Last
night's gain (`tryLegalise`: try a wire elsewhere before ripping) came from improving exactly such a rip, in the
repair; **the same move is untried at the settle**, where four times as much is decided.

## 3. Why the final ones are open (the router's diagnosis, 151 open over five runs; `08-drawing.md` 11.1)

46 % capacity (gates with wires on them), 24 % a trace that broke a rule (the drawing), 17 % the via does not fit,
7 % an empty gate closed by a via, 4 % between pads, 3 % a gate the repair narrowed.

## 4. What the approach assumes, and what has not been checked

The router is a negotiated-congestion router (in the manner of PathFinder) on a planar map: each gate between two
obstacles has a capacity in wires, routes are searched over gates, over-full gates get a price that rises, and the
geometry is drawn afterwards inside the gates. That works when (a) the capacities say truly what fits, (b) the
drawing realises what the capacities admit, and (c) the prices are given enough rounds to settle demand.

- **(b) is known to fail**: 83 % of the first drawing's violations on the BGA subset had room (`08-drawing.md`).
- **(c) fails on the mainboard**: the negotiation stalls with ~200 over-full gates (section 2). Raising the price
  cap and history (T1, `cap`, `hist`) ended it with fewer open, and the end result did not follow.
- **(a) has never been measured.** If the capacity model is stricter than the board (a gate said to hold 2 wires
  where 3 fit), the negotiation chases a target it cannot reach and stalls; if it is looser, the drawing breaks
  rules. Both are what we see. Glasgow, PocketBeagle and CPArti come with their designers' routings
  (Glasgow and CPArti in `~/git/routing/examples`; PocketBeagle on GitHub, not on this machine): **a known-good routing laid on our map, gate by
  gate, says how often our capacity calls it over-full (model too strict) and how often our drawing of it would
  break a rule (model too loose).** This is the most decisive question there is, and it needs no routing run.

## 5. What follows

1. **The capacity check against human routings** (section 4 (a)): a tool that reads a board's original tracks,
   finds the gates each crosses on our map, and counts load against capacity. Hours to build, minutes to run.
   If the model is wrong, that is the fix before anything else; if it is right, the negotiation is the problem.
2. **`tryLegalise` at the settle** (section 2): the one change that helped last night, applied where 80 % of the
   open count is decided. Small to wire in.
3. **A faster hard test**: PocketBeagle (211 connections, about 5 minutes, ~30 open before) if its stages show the
   mainboard's pattern (`pb-st0..2`, running); windows of the mainboard with the rest fixed as copper (a day to
   build) if not. Calibrate on changes whose mainboard verdict is known.
4. **Stage times** (`mainboard-st3`, `-Dwe.stageTimes=true`, running): whether saving the state after the settle
   would make drawing and repair experiments a matter of minutes.

## 6. PocketBeagle as a fast hard test (`pb-st0..2`, `pb-nb0..2`, 2026-11-27, `we-st.jar`, stage times on)

`--portfolio 8 --heat 8 -Xmx8g`, default code. (`tools/kicad_check.sh` is wired to the mainboard: its count for
these runs, "2358 connections", is not PocketBeagle's.)

| runs | connections | open a variant | sum per seed | negotiation ends with | wall |
|---|---|---|---|---|---|
| with the ways out (default) | 193 | 28 to 34 | 243 / 241 / 250 | 89 to 262 gates over-full, all stalled | 5 to 6 min |
| `--no-breakout` | 191 | 3 to 13 | 61 / 66 / 61 | 8 to 54 over-full, never 0 | 2.5 min |

- **The mainboard's pattern, small:** every variant's negotiation stops without reaching 0 over-full, and the
  settle decides the open count (settled 4 to 13, finished within 2 of it). The drawing breaks 0 to 13 rules a
  variant (the mainboard 750 to 800): **PocketBeagle tests the negotiation and the settle, not the drawing.**
- The ways out cost it about 22 open a variant (known: CLAUDE.md T6, on by default by the user's choice).
- The seed spread of the sum is small (61 to 66 without ways out): one change can be judged on three seeds in
  under 10 minutes. The designer's routing of this board exists (GitHub), so the capacity check (section 5.1) can
  be made on it too.
- Time per stage (variant 0, seed 0, with ways out): committed 8 s, negotiated 107 s, settled 136 s, drawn 136 s,
  finished 334 s: the negotiation and the repair after the drawing take the time.

## 7. `tryLegalise` before the settle (`-Dwe.t9.settleLegal=try`, `we-sl.jar`, off by default), PocketBeagle

`--no-breakout`, seeds 0 to 2: **62 / 74 / 65 = 201 against 61 / 66 / 61 = 188** (`pb-sl*` against `pb-nb*`); no
gain. It finds little to do: 9 to 35 gates over-full, 6 to 10 tries, 2 wires moved a variant; the rest of the
wires on over-full gates fit nowhere else with room on every gate. Moving two changes what follows (seed 1:
+8 from that alone). On PocketBeagle the open count is the negotiation's own (negotiated 3 to 12 open, settled
within a few of it). **Correction to section 2:** on the mainboard too the settle lowers the open count
(negotiated 42 to 77, settled 22 to 40, with 158 to 319 over-full gates ripped and `fill` after); what is open
when it is done is what found no room. Both point at room, i.e. at section 4 (a), the capacity check.

## 8. The capacity check: the designers' routings on our maps (`build/eval-2026-11-17/cap/`)

`cap/tracks.py` (pcbnew, read only) writes a board's original tracks (arcs as two chords) and vias in DSN
coordinates; `cap/src/to/etc/weaveengine/CapCheck.java` builds the router's empty maps of the DSN
(`Router.layers`: no plane vias, dog-bones or ways out) and, for every gate a track's centreline crosses, adds
(width + clearance) / pitch, Context's weight, against the gate's capacity (`TopoState.cap`). The transform
checked on pads (identical); 5 s a board.

| board | gates crossed | over capacity | of those with 2+ traces | 2+ traces at 80 to 100 % of capacity |
|---|---|---|---|---|
| Glasgow (7211 segments) | 15081 | 274 (1.8 %) | 38 of 4428 | 488 |
| CPArti (10057 segments) | 7603 | 107 (1.4 %) | 28 of 2659 | 45 |

- **Most over-capacity gates hold one trace** (Glasgow 236 of 274): a wide power trace (0.4 to 1 mm) through a
  narrow gate, mostly beside pads of its own net; the map weighs it as signals are weighed (a question of how wide
  traces and their own pads are modelled, not of how many wires fit).
- **Of the gates with several traces, the over-full ones are nearly all plane or power nets** (GND, +1V1, +3V3,
  V_IO; one net twice) or a net crossing the same gate twice; with several signal nets: Glasgow 2 gates 8 % over
  (4 nets, cap 3.7, load 4.0), CPArti a few (SRAM_A0 / A1 13 %, one 20-trace gate by the switches at 151 % that
  has 11 nets crossing it twice, a gate along the traces).
- **So on signals the model is not stricter than the board**: two designers' routings fit our capacities almost
  everywhere, and Glasgow's designer fills ~500 gates to 80 to 100 % of them (the model is about right where it
  is tight). **There is a solution with nothing over-full on these maps that our negotiation does not find**: the
  stall is the negotiation's (and the vias'), not the capacity model's.
- Not covered: (1) the designers' vias are not in the map (ours take room as sites); (2) the router's own copper
  laid before routing (plane vias, dog-bones, ways out) is not in it either: whether the designer's routing
  still fits once ours is there is the next check (PocketBeagle's ways out cost 22 open a variant); (3) whether
  the model is too loose (the drawing's side) this cannot tell; (4) the mainboard has no designer's routing.

## 9. The router's own copper against the designers' routings (`CapCheck -Dpre=true`)

With the ways out, dog-bones and plane vias laid as `Router` lays them before routing:
- the gate count hardly moves (Glasgow 274 -> 281 over capacity, CPArti 107 -> 108);
- but much of our copper stands on a designer's trace of another net: Glasgow ways out 121 of 228 (53 %),
  dog-bones 207 of 276 (75 %), plane vias 361 of 905 (40 %); CPArti 90 of 136 (66 %), 133 of 250 (53 %),
  181 of 810 (22 %). Our vias seldom stand where the designer's of the same net do (within 0.5 mm: dog-bones
  5 of 276 and 49 of 250, plane vias 80 of 905 and 72 of 810).
- So the router fixes an escape before routing that is not the designer's and shuts the designer's out. Whether
  that costs anything, PocketBeagle says (`--no-breakout`, 3 seeds, open summed over the variants): default
  **188**, `--no-dogbone` **297** (170 connections), `--fanout-last` (plane vias after routing) **209**. Without
  them it is worse; only the ways out cost (243 against 61 a seed, section 6). **Not a proven loss: a different
  solution, not a wrong one.**

## 10. Fast tests: where they stand (2026-11-27 evening)

| test | what it exercises | time | spread |
|---|---|---|---|
| `CapCheck` on Glasgow / CPArti (designers' routings) | the capacity model, our pre-placed copper | 5 s | none |
| PocketBeagle `--no-breakout`, 3 seeds at once, `-Xmx4g` | negotiation and settle (drawing hardly: 0 to 13 violations) | 3 min | sum 61 to 66 |
| `win/RouteWindow` (a window of a routed mainboard SES: nets wholly inside it routed, other nets' copper fixed, pads beyond a margin taken off) | negotiation, settle, a little drawing, at the mainboard's density | 74 s (U202's cell, 62 nets, 85 connections) | not measured |

The window prototype (`build/eval-2026-11-17/win/`): the first version kept the whole board and every trace as an
obstacle (out of memory at 4 GB, then 9 min and too easy: the window's nets ran far over an empty board); the
second routes only nets wholly inside, 74 s, 13 to 17 of 85 open a variant (harder than on the full board: the
other nets' copper cannot give way; most opens "the via it needs does not fit" beside fixed copper). Not yet a
faithful test; it needs nets crossing the window cut at its edge (their copper outside kept, a terminal where it
crosses) so that the BGA and the busy areas can be windows too.

## 11. Stage times on the mainboard, and a test that stops after the first drawing

`mainboard-st3` (seed 3, `repLegal=try`, `-Dwe.stageTimes=true`; a fourth `tl` seed, no control run for seed 3):
**237 per variant** (25 25 37 25 28 31 37 29), KiCad 26 open, measured ok, 2:08. Seconds from the start, per
variant: committed 114 to 146, **negotiated 1527 to 3335**, settled 2125 to 4214, drawn 2149 to 4243, **finished
5668 to 7533**. The negotiation and settle are half the time, the repair after the drawing the other half; with
`--heat 8` the run waits for the slowest variant (71 min to drawn, 126 min to finished).
**`-Dwe.stopAt=drawn` (`Router.routeOnce`, test tool):** the run ends with the first drawing, no repair, drop or
refine. PocketBeagle: 61 s against 151, the settled counts identical to the full run's (9 8 7 7 4 9 12 13). On
the mainboard that makes a negotiation test of about 71 min (against 2 h). Saving the state after the drawing
would make a repair experiment ~55 min: little gain, not built.

`glasgow-st0` was killed (signal 9, 17.9 GB resident at 1:17): the machine ran out while the window tests (6 to 7
GB) ran beside two 16 GB runs. To run again on its own.

## 12. The main negotiation: what happens in it (`-Dwe.negLog=DIR`, `Ripup.logRound`; `cap/neglog.py`)

Each round of the main negotiation writes its over-full gates (layer, gate, place, load, capacity, wires).
PocketBeagle `--no-breakout` seed 0 (`pb-neg0`): 15 to 37 rounds a variant (the stall limit of 8 ends them all,
of 100 allowed); over-full gates 900 to 1300 after the commit, 40 to 120 at the end. **The trouble moves:** of a
round's over-full gates only 17 to 46 % (median, second half) were over-full in the round before; 2155 to 3080
different gates are over-full at some time; only 1 to 15 are over-full in 80 % of the second half's rounds. The
negotiation is not stuck on a few hard gates: it pushes wires about, and the history cost (which settles a gate
that stays over-full) never builds up anywhere. The price stops rising early: `presFac` 0.5 x 1.5 a round reaches
its cap (`presCap` = 10 x crossPenalty) after about ten rounds.

**Screening on PocketBeagle** (`pbt/pbtest.sh`: `--no-breakout`, `-Dwe.stopAt=drawn`, seeds 0 to 2 at once,
~95 s; the sum of the variants' settled open; base **209** (69 70 70), rounds 15 to 38):

| setting | sum | seeds | rounds | wall |
|---|---|---|---|---|
| base | 209 | 69 70 70 | 15 to 38 | 95 s |
| stall limit 20 (`-Dwe.neg.stall=20`) | 202 | 64 69 69 | 31 to 76 | 141 s |
| stall limit 40 | **186** | 66 56 64 | 63 to 101 | 219 s |
| price cap 100 (`we.t1.cap`) | 218 | 76 69 73 | 15 to 46 | 98 s |
| history 3 (`we.t1.hist`) | 211 | 65 74 72 | 14 to 51 | 137 s |
| only the excess ripped (`we.t1.ripExcess`) | 236 | 83 76 77 | 17 to 40 | 82 s |
| blockers only when nothing is over-full (`we.t1.blockers=2`) | 222 | 77 78 67 | 14 to 39 | 87 s |
| **cap 100 + stall 40** | **162** | 59 51 52 | 62 to 101 | 232 s |
| **cap 1000 + stall 40** | **153** | 56 44 53 | 62 to 101 | 217 s |
| cap 10000 + stall 40 | 153 (the same runs: cap 1000 is never reached in 100 rounds) | 56 44 53 | 62 to 101 | 314 s (two mainboard runs beside) |
| cap 100 + stall 100 (all 100 rounds) | 163 | 59 52 52 | 101 | 237 s |
| cap 100 + stall 40 + 200 rounds (`--cost maxRounds=200`) | 163 | 58 51 54 | 62 to 162 | 246 s |
| cap 1000 + stall 20 | 168 | 57 52 59 | 31 to 101 | 282 s (beside) |

**Neither alone, both together:** with the old stall limit the negotiation stops before a rising price can work;
with more rounds alone the price is at its cap after ~10 rounds and the extra rounds churn. With the price left to
rise (cap 1000, never reached) and 40 rounds without a better key allowed, 27 % fewer open at the settle. (The
night of 2026-11-23 tried the cap alone, judged by the end result while the drawing took gains back.) More than
100 rounds gives nothing more.
**The full PocketBeagle pipeline** (`pbt/full-c1000s40`, no `stopAt`): **149 against 188** (56 42 51 against 61 66
61), kept 187 / 186 / 186 of 191 routed against 187 / 183 / 184; measured ok; 320 to 370 s against 150 to 160.
To the mainboard (`mainboard-ng-base0`, `-ng-c1000s40-0`: seed 0, `stopAt=drawn`, `draw/chain20.sh`) and the
perturbed bench (`U-base`, today's tree as control; `V-cap1000s40`; `draw/chain21.sh`).

**Mainboard seed 0, `stopAt=drawn` (2026-11-27 evening):** `mainboard-ng-base0` 1:14, settled **243** summed (24 29
28 37 30 31 37 27; the same 243 as r80's full run: the short test reproduces the full run's settle); negotiation
ended at 1686 to 3520 s with 207 to 319 gates over-full. `mainboard-ng-c1000s40-0` (heat 8, 16 GB, beside the
other) **ran out of heap**: from minute 50 on the heap stayed full, 2.7 h of full collections, then
OutOfMemoryError in `Search$Reach.back` at 3:33 (`-oom`, dump deleted). The base run's heap peaked at about 14 GB
too: the longer negotiation of eight variants at once does not fit 16 GB. Rerun with `--heat 4` (`draw/mb4.sh`,
16 GB, two heats; the same result on the mainboard, longer).

**Faster price growth** (with cap 1000 + stall 40; `--cost pres_growth`): 2.0 sum 177 (59 62 56), rounds 58 to 101,
268 s; 3.0 sum 150 (53 54 43), rounds 46 to 101, 263 s (two mainboard-sized jobs beside). Not monotone against 1.5's
153 and no fewer rounds: no time saved. The non-monotone sums suggest a screen noise near +-15 a sum; measured next
on seeds 3 to 5.
**Seeds 3 to 5:** base 203 (70 69 64), rounds 14 to 35; cap 1000 + stall 40 **157** (60 47 50), rounds 52 to 101: the
gain holds on fresh seeds (-23 %, against -27 % on seeds 0 to 2); base's two sums 209 / 203, so the screen's
3-seed sum moves about +-5 for a fixed setting on new seeds. With history 3 added: 181 (64 57 60), 444 s: out.
**Stall limit with cap 1000:** 30: 155 (55 47 53), rounds 41 to 101, 271 s; 60: 149 (53 45 51), rounds 82 to 101,
303 s. Flat from 30 on. **A frozen state** (a round repeating the previous round's open / over-full / key) is rare:
108 of 2112 rounds (5 %), in three variants of seed 2: the negotiation oscillates, it does not stick.
**The seed does not make every variant new:** variant i runs with seed + i and the seed reaches only `Select`'s
random choices; in c1000s40 seeds 1 and 2 have variants 0 and 2 alike, seeds 0 and 2 variant 7, seeds 0 and 3
variant 2 (the stage logs identical). A 3-seed sum is fewer than 24 independent runs.
**200 rounds** (cap 1000 + stall 40, `--cost maxRounds=200`): 155 (56 46 53), rounds 62 to 171, 313 s: nothing more.
**Longer connections first in the main negotiation's reroute** (`-Dwe.neg.longFirst`, new switch, off): 172 (55 58
59) against 153 from the same jar with it off (SES byte-identical to `we-neg`'s): worse, out.

**The mainboard, seed 0, `stopAt=drawn`, cap 1000 + stall 40** (`mainboard-ng-c1000s40-0`, rerun with `--heat 4`,
16 GB, `draw/mb4.sh`; 4:02): settled **256** (36 38 30 34 38 26 30 24) against base's **243**: no gain (within one
run's noise), and the negotiation 2.5 to 4 times as long (first heat's variants negotiated at 5291 to 7403 s
against 1686 to 3520; 71 to 101 rounds against 19 to 43; six of eight stop at 100 rounds). **PocketBeagle's -25 %
does not carry to the mainboard:** PocketBeagle is no stand-in for the mainboard's negotiation; a screen must be
calibrated against a mainboard verdict before it is trusted.
**The perturbed bench** (`U-base` against `V-cap1000s40`): the same on seven boards; km11g-big better (routed more
in 5 of 9, vias -23); ulx3s one fewer once and slower (370 against 263 s).

**The negotiation's end on the mainboard, seed 0** ("negotiated open / over"): base 77/239 52/218 64/241 48/315
63/222 43/264 72/319 65/207; cap 1000 + stall 40: 62/92 61/126 66/141 51/96 58/100 71/101 69/73 56/97. **The
negotiation does better (over-full gates 73 to 141 against 207 to 319), the settle gives it back** (256 against 243
open): on the mainboard about 30 open a variant remain whether 100 or 250 gates are over-full.
**Telling a hard board from the rest** (variant 0, over-full gates in round 0 / fewest in any round / at the end):
mainboard 5410 / 187 / 282 (1252 connections); PocketBeagle 1239 / 35 / 44 (191); km11g-big 1372 / 3 / 10;
RAM Selector Tree 1466 / 0; ulx3s 484 / 0 / 15; the rest reach 0. Round 0 per connection does not separate
(PocketBeagle 6.5, mainboard 4.3, km11g-big 3.4); the fewest reached does (mainboard never under 73 in any variant,
even with cap + stall; every other board reaches 0 in some variant).

## 13. The common boards first (decided 2026-11-28)

The user: make the common boards route fully; what is known to make the mainboard (a lot) worse goes behind a switch;
the mainboard is the next phase. Mainboard seeds 1 / 2 for cap 1000 + stall 40 stopped. The base's settled sums on
seeds 1 / 2 are known from r81 / r82 (259 / 216; tl1 / tl2 the same): nothing before the settle changed.

**ulx3s, a clean export** (`boards-large/ulx3s.*`, from github.com/emard/ulx3s v3.1.7, modified MIT: logos stay on
the top silkscreen): `boards/ulx3s.dsn`'s 41 keepouts were rule areas that forbid only pours (all 32 of the board's
rule areas do; one 17.4 mm over U1); `export_dsn.py` drops them. The board is KiCad 7 with a KiCad 5 `.pro`, so the
class membership is lost; the copy's class set through pcbnew to what the routing mostly uses: 0.127 / 0.127, via
0.419 / 0.2 (the old `.pro`: Default 0.3, BGA 0.127, clearance 0.127). 480 connections.
Runs (`build/eval-2026-11-17/ulx3s/`): the tree 335 / 480, 54 s, 135 of U1's balls without a way out; without
dog-bones, ways out, KiCad files, plane vias first, or with pours as planes: the same; clearance 0.12: the same.
**Margin 0 (`--margin 0`): 389 / 480, 89 balls, 33 min, violations (trace-pad 0.113 against 0.127)**; clearance 0.1
and margin 0: 392, 87 balls, 18 min. Cause: 0.8 mm pitch, 0.4 mm balls, gap 0.400; a 0.127 trace with clearance
0.127 each side needs 0.381, with the 0.01 margin 0.401: no trace between any two balls. The rest: "no room in a
gap", plane vias and other nets' vias between the balls (T10 / T17). CapCheck (designers' routing on our maps,
`cap/ulx3s.tsv`): F.Cu 86 of 3932 gates over, B.Cu 71 of 2459.

**PCBWorld-Bench** (via `~/git/routing/examples/autorouter-bench`, MIT; PCBWorld BSD-3, PCBench MIT; 109 real boards,
all but one two-layer; clean pass = no KiCad DRC error and nothing unconnected, the board's own rules, zones
refilled). Runner `pw/pw.sh JAR RUN PAR` (export_dsn, DumpRoute portfolio 8, SES imported, the benchmark's
`score.py`): about 7 min for all. **The tree: D3-A 86 / 99, D3-B 8 / 10** (Freerouting 0.75 / 0.64, DeepPCB 0.93 /
0.80, Koppar 1.00 / 1.00 as published). No failure from a DRC error: all are opens. D3-B's two: a crash
(`IllegalArgumentException: Operation does not support GeometryCollection arguments`, `Locals.parts` from
`Inflate.here`). D3-A's 13 (14 to 34 pads, 1 to 8 open): drawing ("room by the count of the gaps, but its trace broke
a rule", wide traces: 0034, 0078, 0092), no room near edges / keepouts / vias (0048, 0054, 0077, 0086, 0100), and
two with opens the router does not report (0024, 0026).
**Fixes, in the tree (not committed):** (1) `Locals.parts`: an overlay that returns a mixed collection keeps its
polygons; one that fails on nearly coincident edges (`TopologyException`) is done by `OverlayNGRobust` (only where
the classic one throws). D3-B 9 / 10 (0232 passes, 0203 routes 36 / 38); D3-A the same; no board lost; 261 tests.
(2) `Kicad` copper text: a line's width by each ASCII character's advance in KiCad's stroke font (`ADVANCE`,
measured with pcbnew 10), others `CHAR` (1.3, the widest); `-Dwe.oldText` the old way. "AC_IN" at size 3: the box
was ~20.7 mm wide (real outline 12.0) and buried D1-2, D1-4, U2-2 of 0026: now 9 / 9. **D3-A 87 / 99**, nothing lost.
The bench has no KiCad files beside its DSNs: the text fix cannot change it.
**0024 (MEMS microphone):** MIC1-1..4 each boxed in by 0.40 mm gaps; the only way out is the diagonal between two
ground pads' corners: the trace centre needs 0.279 mm (clearance + half width) from three corners, there is 0.283.
4 um of slack, less than the 0.01 mm margin and less than the outward polygons of the grown round corners (~5 um at
8 segments a quarter). The designers route at the rule; KiCad measures exact. The same family as ulx3s's ball gaps.
Bench byte-identity (`pw/bench-gc`, the tree before against the crash fix): all nine boards' SES identical.
**Margin 0 on PCBWorld** (`pw/tx-m0`): D3-A 83 / 99 against 87: won 0049, 0050, 0051, 0100; lost 0044, 0066, 0071,
0074, 0084, 0093, 0094 to KiCad clearance errors and 0069 to one open. The errors are 0.5 to 4 um short (0.1961 to
0.1995 against 0.2000; track-track and track-pad, a round PTH pad among them). **The margin covers the router's own
imprecision of a few um; designs routed at the rule need those um.** Next: find where the error comes from (0071:
one track-track error of 0.5 um, a board that routes in a second), make the router exact, then shrink the margin.
**Outward buffers** (`Geo.buffer`'s polygon round the circle, tried and taken out): D3-A 86 (0016 lost), with margin 0
79 (the same clearance errors): not the source. The shortfalls come from the drawing: traces simplified to within
0.5 um (`Drc.TOL`), the relaxation falling short "by a few micrometres here and there" (the margin's own comment,
`Drc.MARGIN_SLACK`), and the router's check accepting max(1 um, 0.8 x margin), i.e. 8 um into the margin, or 1 um
below the rule at margin 0. **The margin absorbs known inaccuracy of the drawing.** The way to exactness: maps and
capacity at the rule; the drawing aiming at rule + margin where there is room, at the rule where not; a last check
with no tolerance against the board's rule that mends what falls short.

## 14. T18, exact against the rule (2026-11-28, in the tree, switches off)

**Where the micrometres come from (0071, 0093):** (a) the drawing pulls a trace taut round the discs it bends round,
not round everything near it: on 0071 a 0.58 mm straight between two arcs passes pad R2-1 at 2.19947 against 2.2
(0.5 um), R2-1 not among its discs; (b) KiCad's DSN writes a rounded pad corner as four points a quarter, a hair
inside the arc: the polygon falls short of the copper by up to 4.7 um (0603: radius 0.2196, sag 4.2 um + 0.5).
Built: `Drc.checkExact` (the margin taken off, no slack); `realize/Exact.mend` after `Smooth` (`-Dwe.exact`): a
trace short of the rule by at most 20 um has its nearest corner (or segment) pushed out by what is missing + 0.3 um,
kept only if nothing gets worse, 8 rounds; `Dsn.heldArcs` (`-Dwe.padArcs`): a pad polygon grown by the largest sag
of its arcs + 1 um (mitred). With today's margin `Exact` finds nothing to do.
**PCBWorld with both, `--margin 0`:** D3-A **90 / 99**, D3-B 9 / 10; **no board with a DRC error**; won 0049, 0050,
0051, 0100, lost 0069 (one open). With `--margin 0.001`: 86 / 99, 10 / 10 (won 0100, 0203; lost 0044, 0052 by one open
each): boards flip by one connection between runs; seeds 1, 2 of the base and of margin 0 run to tell.
0024 stays (4 um of slack, less than the 5 um the held arcs add).
**ulx3s with `Exact` + held arcs, `--margin 0`** (`ulx3s/ex-m0`, 26 min): 388 / 480 (the tree 335), 565 pushes kept,
439 refused, 65 exact violations left (against our enlarged pad polygons; KiCad is the judge). KiCad's DRC
(`tools/kicad_check.sh DIR SES ulx3s`), the tree's run beside it: clearance 21 / 17, shorting 4 / 5, **hole_clearance
199 / 76**, solder_mask_bridge 199 / 199, courtyards 63 / 63. Most clearance and shorting items, in both, are traces
across **net-less copper polygons inside footprints** (RP1, RP2, RP3, D9, D51 on B.Cu), which the router does not
read, and those pads touching their own footprint's polygon (the footprint itself). **hole_clearance: the vias
placed before routing carry no clearance of their own** (plane vias `Fanout`, dog-bones `Dogbone`, stitching
`Stitch`): a trace keeps the class clearance from them (0.127 + ring 0.1095 = 0.2365 to the hole; with the margin
0.2465) where the board asks 0.25 from the hole (0.1405 from the copper). Only the site vias (`Sites.viaPads`) had
`rules.viaClearance`. **Fixed in the tree:** the three set it (stitching: as the via they stand beside).
The net-less footprint polygons on ulx3s are closed solder jumpers (`R_0805...Jumper_NC`: a filled fp_poly on B.Cu
bridging the two pads of two nets), not declared net ties (no `net_tie_pad_groups` on ulx3s): KiCad flags pad and
polygon (distance 0) on the designers' own board too. Left as it is (a footprint quirk, not the small boards').
**Via clearance fix on PCBWorld** (`hc-m0`, with `Exact` + held arcs, margin 0): 90 / 99, 9 / 10, the same boards:
PCBWorld's boards have no hole rule their vias break.
**Early mending** (`-Dwe.exact.early`: `Exact.mend` right after each layer's drawing, before the repair judges;
`-Dwe.exact.most` the deepest it pushes): on 0078, 0034, 0086, 0092 hardly anything (0078 10 -> 11 at 0.1 mm).
**The board-edge failures** (0078's five, 0034, 0086: "its trace broke a rule there: outline"), found with
`-Dwe.exact.debug` and a scratch map dump (`scratchpad/gates`): the wide trace (1.0 mm on a 0.35 board) leaves its
own pad (C3-1, grown into one obstacle with the edge) through a pad edge facing the board edge, 0.7698 from it where
0.8 is asked. `Exits.exitWindows` cuts each pad edge's window at the stub's own width against pads and obstacles,
but never against the board edge or its cutouts. **`-Dwe.exitEdge` (in the tree, off):** it does; 0078 10 -> 12 of 15.
**`-Dwe.exitEdge` on PCBWorld** (`xe-m0`, with the exact settings): 90 / 99, 9 / 10, nothing lost, opens 24 -> 22.
**Bench pass** (`pw/bench2.sh`, nine boards once, `b2-base` against `b2-ex`: `Exact` + held arcs, margin 0): the same
routed counts but **blinkSP1 58 -> 54 / 59 with a trace-pad violation**: the held arcs took its octagon pads (eight
corners of 45 degrees) for arcs and grew them by tens of um (5 pads buried). Fixed: an arc is three corners in a
row each turning at most 30 degrees (KiCad: 22.5), and a sag over 10 um is none; blinkSP1 58 / 59, clean.
`Exact` alone on the bench: the same counts, clean; it pushes hundreds of times on ALU, RAM Selector Tree, km11g
(against our pad polygons, round pads drawn round the circle: harmless, and noise in its count).
**The held arcs, second fix:** the tightened test (three corners in a row, at most 30 degrees, at most 10 um) grew
no KiCad rounded pad at all (`pa-m0`: 85 / 99, 0093, 0094, 0044, 0074, 0084 back with clearance errors): the straight
side between two rounded corners joins two corners of 11.25 degrees and counted as a chord, its "sag" 10.7 um over
the cap. Now a chord is no longer than 1.6 times its shorter neighbour (an arc's chords are alike): 0093's C4-1 grows
5.25 um, blinkSP1 58 / 59 clean.
**0054** ("no room ... between a keepout and pad U1-2"; "a keepout" is the diagnosis' name for the rim of the free
space where it is not the board edge: pads merged into it): U1-5 (SOT563, 0.5 mm pitch) leaves upward between U1's
row (pads end at y 104.65) and JMP3 (begins at 104.05): 0.60 mm, and a 0.2 trace with 0.2 each side needs exactly
0.60. Zero slack: the free space there has no width, the map has no passage. The far end of T18; left for now.
**All three on (`Exact`, held arcs fixed, `exitEdge`), margin 0** (`pa2-m0`, bench pass `b4-pa2`): **D3-A 90 / 99,
D3-B 9 / 10, opens 29 -> 22, no board with a DRC error**; won 0049, 0050, 0051, 0100; lost 0069 (one open: "the via
it needs does not fit"; it routes 18 / 18 at margins 0.001 and 0.005: a via placement that tips). The bench pass:
the tree's counts on every board (ulx3s 236 against 235), all measured ok.
**0092:** GND (1 mm) ends on U2-2@2, the middle pin of a SOT89 whose pin 2 is three touching parts (pin, neck, a
2 x 4 mm tab): the worst of the three for a 1 mm trace (0.5 mm from pins 1 and 3); it breaks clearance with U2-1
(0.2001 where 0.75). The connection should aim at the part that fits its width.
**Margin with all three on:** 0: 90 + 9 = 99, opens 22 (lost 0069); 0.001: 86 + 10 = 96, opens 25 (lost 0044, 0052);
0.002: 88 + 10 = 98, opens 24, nothing lost; the tree (0.01, none of the three): 87 + 9 = 96, opens 29. 0049 to
0051 need margin 0 (routed at the rule exactly); the rest tips by chance (0069's via). Margin 0 taken forward.
**The benchmark ignores rules:** PCBWorld's prepared projects set `copper_edge_clearance` and `hole_clearance` (and
others) to "ignore" in `rule_severities`; the reference boards break the edge rule (0034's P1-1, P2-1 lie outside
the outline; 0078's D1 by a cutout). **`-Dwe.severity` (in the tree, off):** a rule the project ignores is not kept
(`Kicad.ignored`; edge clearance 1 um so copper stays on the board, in `Kicad.projectRules`,
`Check.kicadProjectRules` and the CLI's floor at the widest clearance; hole clearance none). 0078 12 -> 15 / 15;
0034 stays (its pads outside the outline have no free space). For the user to decide: whether the router follows a
project's ignores by default.
**With `-Dwe.severity` too** (`sv-m0`): D3-A 91, D3-B 9, opens 17 (won 0048, 0069, 0078; lost 0050 by one open and
0066 by nine clearance errors of 0.6 to 0.9 um). **0066:** a rounded corner of wire 10 squeezed between wire 42 and
wire 21 (one segment between two pads: it cannot move); `Exact` refused the pushes (each made the other side
deeper). `Exact` now: for two traces it tries both half the way, then the one, then the other the whole way;
each simply, then gently (`smooth`: every corner within 0.5 mm moved, tapering off; a corner put in where the
nearest point lies on a segment from an end); a push may make the deepest 0.3 um deeper (a chain can progress) and
the best state seen (least missing in all) is what it returns; 20 rounds. 0066: 1 violation left of 2 (0.3990).
**The chain allowance is out:** letting a push go 0.3 um deeper (`sm-m0`) gave D3-A 89 with new KiCad errors on
0079 and 0083, and RAM Selector Tree with violations on the bench pass: back to "no deeper" (`sh-m0`). **Speed:**
the bench pass took 45 min instead of ~10 with the step on: every push re-checks the whole layer (RAM Selector Tree
5311 pushes, most against our cautious pad polygons). To do before it can be a default: a local re-check.

### The night of 2026-11-28 (short runs only; PCBWorld ~7 min, the bench pass ~10 min)

**The exact step's speed.** The local re-check (only the moved traces measured again) still took 77 min on RAM
Selector Tree (4643 s against 430 s without the step): `Drc.check` ran the wire-to-wire search for every trace and
filtered for the moved ones afterwards, and built the layer's copper and its index on every call. Now only the
moved traces' pieces are searched (pairs sorted as the whole check gives them) and the copper is made once a run
(`Drc.Fixed`): **483 s, SES byte-identical**. Then `Drc.Live` (each trace's pieces kept between checks, a segment
index of the traces made once a round, the moved ones taken as they are): **374 s against 478 s side by side,
byte-identical** (`-Dwe.exact.live=false` the other way). All of it is the step's own; nothing changes with
`we.exact` off.

**0066, the last DRC-error board:** wire 10 (/PSU_EN, a rounded corner) squeezed between the end of wire 21 (+5V,
one segment from its pad: its nearest point to wire 10 is its pad end, which never moves) and wire 42. Two causes:
(1) a push measured the two traces whole, so the nearest point it pushed from could be far from the violation
(`Exact.local`: only the copper within the required distance of the spot; `-Dwe.exact.local=false`); (2) a wire
between one that cannot give way and a third: **the chain push** (`-Dwe.exact.chain=false` off) moves it the whole
way and pushes each trace it then crowds by what that one lacks; the moves are judged together. 0066: 0 left,
KiCad clean.

**The state of the failing boards** (`sh-m0`, all switches, margin 0: 91 + 9): two of them cannot pass at all:
**0024's and 0203's reference boards fail KiCad's DRC themselves** (0024: 0.1205 where 0.1524, in the one way into
MIC1-2; 0203: 7 clearance errors). The others' references are clean.

- **0024:** MIC1's signal pads are each boxed in by gaps of 0.40 where a trace needs 0.559; the one way out is the
  diagonal between two corners, 0.566. The map's inflation (`Inflate.inflate`, mitres limited to 1.1 x delta)
  stands up to a tenth of 0.279 outside the true round offset at a corner and closes that 7 um channel: the pads
  had no free space (buried, "closer to other copper than the clearance allows"). (The router also raised the pad
  clearance to the 0.2 mm solder-mask opening; the project ignores `solder_mask_bridge`: with `-Dwe.severity` that
  is now not done, `KicadBoard.maskBridgeIgnored`.)
- **0034:** P1 and P2 are 5 x 10 mm edge contacts centred on the board's edge; their centres are off the board,
  every stub from there crosses the edge, so no trace could reach them. **`Exits.anchors` now gives such a pad an
  anchor** in the middle of its copper on the board, drawn in by the edge clearance and half the trace, as a pad in
  a keepout gets one (on; `-Dwe.edgeAnchor=false` the old way). 0034 then 13 / 14 with severity, 14 / 14 without.
- **0092:** GND's piece to U2-2@2 starts 0.52 mm from the /+15V trace leaving U2-3 over the top of pin 2; the
  drawing's guard disc of 1.25 round that trace cannot be kept in the tiny corridor and the pull wraps round the
  wrong way (to x 146.47), the repair makes it worse. The original design reaches pin 2 through its tab from below.
  The old `brk/retarget.patch` (another pair of pads of the net's two pieces) does not help: it finds one other
  pair and no way with room. Taken out again.
- **0054:** zero slack (0.60 where 0.60); with round inflation it routes 15 / 15.

**Round inflation (`-Dwe.inflateRound=N`, off):** corners of N segments a quarter in place of the limited mitres.
Inscribed (the JTS buffer's vertices on the circle, `-Dwe.inflateOutside=false`), N = 16: D3-A 92, D3-B 10 (won
0050, 0054, 0066, 0077, 0092, 0203; lost 0009, 0045, 0071, 0089: traces 1 to 2.5 um short that the repair tears
up, the map offering passages a hair too narrow), 3 to 4 times slower on those boards (the repair working, not
the map's size: N = 4 is as slow). **Circumscribed** (buffered by delta / cos(pi / 4N): every chord touches the true
offset, the sides 0.34 um out at N = 16): the four lost boards back but 0045, as fast as before.

**PCBWorld with these** (all margin 0, with `exact`, `padArcs`, `exitEdge`, `severity`; D3-A / D3-B, opens, boards
with a DRC error):

| Run | Jar / switches | D3-A | D3-B | opens | DRC-error boards | routing time (sum) |
|---|---|---|---|---|---|---|
| `sh-m0` | strict exact (before tonight) | 91 | 9 | 17 | 1 (0066) | |
| `ch-m0` | + local push, chain push, live check | 93 | 9 | 16 | 0 | 206 s (2 runs at once) |
| `ea-m0` | + edge anchors | 93 | 9 | 15 | 0 | 385 s (3 at once) |
| `ir-m0` | + round corners inscribed, N 16 | 92 | 10 | 19 | 0 | |
| `n1-m0` | + edge anchors, inscribed N 16 | 93 | 10 | 17 | 0 | |
| `c16-m0` | + edge anchors, circumscribed N 16 | 95 | 9 | 11 | 0 | 535 s (3 at once) |
| **`c8-m0`** | **+ edge anchors, circumscribed N 8** | **97** | **9** | **10** | **0** | 490 s (3 at once) |
| `s8-m0` | circumscribed N 8 only on two items whose mitres meet and round corners do not | 93 | 9 | 16 | 0 | 273 s |
| `c8-s1` | `c8` with `--seed 1` | 97 | 9 | 10 | 0 | |
| `ea-s1` | `ea` with `--seed 1` | 93 | 9 | 15 | 0 | |

c8 fails only 0024 and 0203 (whose references fail KiCad's DRC themselves) and 0086. The gain of round corners is
the same on both seeds (0034, 0050, 0054, 0092 each time), and it comes from **the map's items all round**
(`-Dwe.inflateRoundMap`: the four won; round corners only in `inflate`'s other users, the anchors and teardrops: none
won). Only where two mitres meet (`s8`) is not enough: the mitres stand a tenth out at every corner, and every gate
of the map is measured narrower than the copper leaves it. N = 4 and 6 lose 0050 or 0092 of the four.
**The cost:** the bench pass with c8's set (`b9-c8`): the same counts (blinkSP1 57 / 59 against 58, ulx3s 236 against
235), every board measured clean, but RAM Selector Tree 1026 s against 446 s and km11g-big 1423 s against 631 s
(the default bench pass `b8-def` alongside); PocketBeagle's first drawing 205 against 209 over three seeds, 327 s
against 156 s. With only the pairs (`s8`): PocketBeagle 204 in 149 s.
**Defaults unchanged:** the bench pass with every switch off (`b8-def`, the edge anchors on) is byte-identical to
`b2-base` on all nine boards.

**Round corners only where needed is not enough, and a cheaper N is not either** (see above). **The tangent offset
(`Inflate.tangent`, `-Dwe.inflateTangent=false` off; with `inflateRound`):** a convex polygon grown by hand, its
sides at delta exactly and round each corner a polygon whose every side touches the circle of radius delta (its
corners at delta / cos of half a step of at most pi / 2N): it contains the true offset, stands out at most 0.48 %
(1.35 um) at its corner points (checked against a 256-segment buffer on a rectangle, a triangle and a circle pad);
other shapes keep the scaled buffer. The scaled buffer had every side 1.3 um out too, which cost 0203 a connection
(a gate between R2-1 and a via of VDD).

| Run | Switches (with `exact`, `padArcs`, `exitEdge`, `severity`, margin 0) | D3-A | D3-B | opens | DRC-error boards | fails |
|---|---|---|---|---|---|---|
| `t8-m0` | round 8 everywhere, tangent | **96** | **10** | **7** | 0 | 0024, 0045, 0086 |
| `te8-m0` | the same and `exact.early` | 95 | 10 | 4 | 2 (0037, 0079) | 0024, 0037, 0079, 0086 |

`exact.early` saves 0045 (its two /GATE traces 2.5 um short of a GND trace, torn up by the repair whose check forgives
1 um), but the final step then leaves sub-micrometre violations elsewhere that KiCad counts (0037: 0.2533 where
0.254; our measure reports them as OK within its tolerance). 0024 cannot pass (its reference fails); 0086 is a dense
board where the original stands four vias in tight spots.

**Margin 0.001 in place of 0** (with round corners and tangent offsets): PCBWorld `t8-m1` 96 + 10 (opens 12, no DRC
error; the same three fail), `t8-m2` (0.002) 95 + 10 (0048 lost). The chain push for pad clearance too (a trace
pushed off a pad pushes on the traces it then crowds): what margin 0 leaves on the bench is all under a micrometre
(Word of RAM 5 -> 3, ALU 40 -> 36: places with no room to spare at all), and KiCad would count each. **At 0.001 nothing
is left:** the bench pass `b11-t8m1` routes as the defaults on every board (km11g-big 398 / 399; at margin 0 it was
395), 0 pushes needed, 0 violations of the rules themselves, smallest gaps 0.2006 and more; RAM Selector Tree 769 s
(defaults 446 s), km11g-big 1388 s (631 s), km11g-small 192 s (135 s), ulx3s 274 s (294 s).
**The early step limited (`-Dwe.exact.earlyMost=M`, default `we.exact.most` = 0.02):** `exact.early` at margin 0.001
(`te8-m1`, seed 0; `te8-m1s1`, seed 1) trades 0045 for 0203 on both seeds (97 + 9 each, no DRC error; without it
`t8-m1` / `t8-m1s1` 96 + 10): 0203 loses two connections at R1 (VDD's traces in the way). With the early step
pushing only what is at most M short (deeper is left to the repair, as without it), 0045 and 0203 alone route
fully on seeds 0 and 1 at M = 0.003 and 0.005, not at 0.02. **PCBWorld with M = 0.005 (`em5-s0`, `em5-s1`, jar
`we-n8`): D3-A 97 / 99, D3-B 10 / 10 on both seeds, no DRC error; only 0024 (its reference fails) and 0086 fail.**

| Run | Seed | D3-A | D3-B | fails |
|---|---|---|---|---|
| `t8-m1` / `t8-m1s1` | 0 / 1 | 96 / 96 | 10 / 10 | 0024, 0045, 0086 (both) |
| `te8-m1` / `te8-m1s1` (early, M 0.02) | 0 / 1 | 97 / 97 | 9 / 9 | 0024, 0086, 0203 (both) |
| `em5-s0` / `em5-s1` (early, M 0.005) | 0 / 1 | **97 / 97** | **10 / 10** | 0024, 0086 |

The bench pass with it (`b12-em5`, margin 0.001, the full set): the same as `b11-t8m1` on eight boards, 0 violations
of the rules themselves; km11g-big 395 / 399 against 398 (variant sum 63 against 53). Seed 1 (`pw/kb`): 398 against
397 (variant sum 41 against 69). Over both seeds 104 against 122: no loss, within km11g-big's spread.

**A pad shut in beside a pad of its own net (`-Dwe.bridge`, off; `Exits.bridges`, jar `we-n9`).** 0086's C2-1
(0.635 mm class) was "closer to other copper than the clearance and the narrowest trace allow" in every run: its
same-net neighbour R1-1 stands 0.508 mm above it, and their grown shapes merge, so the map gives C2-1 no edge toward
R1-1; its other edges face C2-2 and U1-5, too near (all dead in `Exits.exitWindows`; found with a scratch probe of the
pad's terminal edges). The pads' copper does not touch, so `Context.decompose` did not count C2-1 as joined through
R1-1 either. The reference joins them with one straight 0.635 trace. With the switch, a pad no trace can leave is
joined to the nearest pad of its net within 3 mm that is not shut in, where the straight trace between their centres
at the net's width keeps every clearance (`Drc.need`), the edge's, and the margin: the trace is a pad of the net for
the routing (so `decompose` sees the pads touching) and is written as a trace, as the dog-bones' stubs are.
0086: C2-1 reached (17 / 21, the rest dense: 4 open, same as before but for the bridged one); **blinkSP1 58 / 58**
(U1-33 bridged; was 58 / 59; our check clean, no KiCad board for it); 0024 unchanged (its U1-33 has no such
neighbour). Only boards with a shut-in pad can change (on PCBWorld 0024 and 0086; on the bench blinkSP1 and ulx3s,
whose 254 pads in a keepout are not bridged); switch off, blinkSP1's SES byte-identical to `b12-em5`'s.

0086's open C3-1 -> C4-1 is a trace 12 um short torn up by the repair; the early limit screened with the bridge on
(`pw/em2`, seeds 0 and 1): 0086 17 / 17 / 18 of 21 at 5 / 10 / 15 um, 0203 38 / 38 / 36 of 38: past 10 um the trade
with 0203 comes back. **5 um stays.** 0086's other three opens are a crossing, a via that does not fit and a gap
too narrow (its reference stands four vias in tight spots).

**The runs from 05:00 (the user's limit; to end before 11:00):** `mainboard-t18` (exact, padArcs, exitEdge, severity,
margin 0.001, no round corners: the map would be 2.5 times larger, at `--heat 8`, `-Xmx16g`) and `build/perturb/W-t18`
(the same with round corners, `Perturb --margin 0.001`: margins 0.0008 to 0.0012; 4 jobs of 6 GB).

**`mainboard-t18`** (05:00, jar `we-n7`: `exact`, `padArcs`, `exitEdge`, `severity`, margin 0.001, no round corners,
seed 0, `--heat 8`, `-Xmx16g`): 1223 / 1252, **311 per variant against `ov0`'s 283** (seed 0 too; `tl0` 286)
(48 / 33 / 34 / 27 / 50 / 43 / 30 / 46; fewer in 2, more in 5), **KiCad 28 open (all signals) against 25**; DRC only
`skew_out_of_range` 9 as always, 2 copper slivers (ov0 1), no clearance error, exact 0 pushes / 0 left; the same
two pads unreachable (U10-5, U10-6); 2:20 wall against 1:37 (slowest variant 8088 s against 5818 s), 18.1 GB
resident. Within one run's noise (sd ~25 per variant), but leaning worse and a third slower: **the set is no gain on
the mainboard**; keep it behind its switches there until several seeds say otherwise.

**`build/perturb/W-t18`** (the full common-board set with round corners, `Perturb --margin 0.001`, jar `we-n7`,
05:02 to 07:40 beside the mainboard) against `U-base` (the defaults, margin 0.01 perturbed): the same on ALU,
Micromouse2026PCB, RAM Selector Tree, Word of RAM, km11g-small, omnibone-bareboard; **ulx3s more in 3 of 5** (236
against 235); **blinkSP1 fewer in 2 of 5** (57); **km11g-big fewer in 4 of 5 (median 394 against 398, 393 to 398)**,
with 40 more vias and 11 % more copper. Wall 2 to 3 times A's (RAM Selector Tree 1165 s against 388 s, km11g-big
1888 s against 652 s; partly the mainboard beside it). The single bench pass at margin 0.001 (`b11`, 398) was the
good end of km11g-big's spread: **under perturbation the set loses on km11g-big.** So the PCBWorld gain (106 -> 107
of 109 with early exact) does not come free on the denser bench boards; which of the switches costs km11g-big is
not measured yet (round corners are the first suspect: the map 2.5 times larger).


**`build/perturb/X-em5b`** (07:41 to 09:59, alone; jar `we-n9`: `W-t18`'s set plus `-Dwe.exact.early=true
-Dwe.exact.earlyMost=0.005 -Dwe.bridge=true`, `Perturb --margin 0.001`, 9 perturbations; all runs 8333 s, no
violation in any run). Against `W-t18` (the same set without early exact and the bridge, 9 alike): the same on seven
boards; **blinkSP1 more in 2 of 9** (58 / 58 in every run: the bridge; `--compare` prints "58" against W's 58 of 59
because the bridged connection is no longer counted); **km11g-big more in 5, the same in 2, fewer in 2** (median 396
against 395), 6 % less copper where alike; ulx3s more in 1. Wall 10 to 45 % less (W ran beside the mainboard).
Against `U-base` (the defaults, 5 alike): the same on seven boards, **ulx3s more in 3 of 5**, blinkSP1 fully routed,
**km11g-big still fewer in 4 of 5 (395 against 398)** with 47 more vias and 13 % more copper; ALU, RAM Selector Tree
and km11g-small 2 to 3 times slower (RAM Selector Tree 908 s against 388 s, km11g-big 1868 s against 652 s).
So early exact and the bridge give back part of what the set costs km11g-big, not all of it: the cost lies in
`exact`, `padArcs`, `exitEdge`, `severity`, round corners or the margin, not measured apart yet.

**Decided (the user, 2026-11-29):** on by default from now on: `severity`, `bridge`, early exact at 5 um
(`-Dwe.severity=false`, `-Dwe.bridge=false`, `-Dwe.exact.early=false` the old way); `exact`, `padArcs`, `exitEdge`
and round corners stay switches. The margin stays 0.01 by default; PCBWorld runs give `--margin 0.001` (to be
decided later whether the smaller margin is better).

### 2026-11-30: the new defaults measured alone, and the switches one at a time (short runs)

Jar `we-d1` = HEAD 40c16e3 (`severity`, `bridge`, early exact at 5 um on; 262 tests).

**PCBWorld** (`pw/d1-*`, seed 0; clean passes; no DRC-error board unless said):

| Run | Margin | Switches on top of the defaults | D3-A | D3-B | Fails |
|---|---|---|---|---|---|
| (before T18) | 0.01 | old defaults | 87 | 9 | |
| `d1-m10` | 0.01 | none | **94** | **9** | 0024, 0054, 0086, 0092, 0100, 0203 |
| `d1-m10r` | 0.01 | round corners | 94 | 10 | 0024, 0045, 0048, 0050, 0086 |
| `d1-m10all` | 0.01 | round corners, `exact`, `padArcs`, `exitEdge` | 94 | 10 | the same five |
| `d1-m1` | 0.001 | none | 89 | 10 | 0024, 0034, 0054, 0086, 0092 open; **clearance errors on 0044, 0074, 0084, 0093, 0094** |
| `d1-m1x` | 0.001 | `exact` | 89 | 10 | the same ten, the same five with clearance errors |
| `d1-m1xpe` | 0.001 | `exact`, `padArcs`, `exitEdge` | 93 | 10 | 0024, 0034, 0044, 0054, 0086, 0092 (all opens) |
| `em5-s0` (11-29) | 0.001 | those and round corners | 97 | 10 | 0024, 0086 |

The three defaults alone carry 87 -> 94 at the normal margin. At margin 0.01 round corners trade boards (win 0054,
0092, 0100, 0203; lose 0045, 0048, 0050) and `exact` / `padArcs` / `exitEdge` change nothing. **Margin 0.001 is not
safe with `exact` alone:** the exact step reports nothing left on 0044 while KiCad finds 4 clearance errors; with
`padArcs` and `exitEdge` they are gone (the two not run apart; `padArcs` is the likely one: the step measures
against the pad polygon, which lies inside the round pad). 107 of 109 needs the small margin with `padArcs` /
`exitEdge` and round corners together; neither alone passes 104.

**The perturbed bench with the new defaults** (`build/perturb/Y-def-fast`, seven boards, 987 s; `Y-def-big`, km11g-big
and RAM Selector Tree, 2033 s) against `U-base` (old defaults): routed the same in all 81 runs; vias and copper equal
but for km11g-big `m0.0098` (325 vias against 336, 3.5 % less copper); blinkSP1 58 / 58 (the bridge); no slower.
**The new defaults cost nothing on the bench.** Not run: the mainboard.

**What each switch costs on km11g-small** (`sw/sw.sh`, `sw/km11g-small`, one run each, all 238 / 238): defaults 65 s
(228 vias, length ratio 1.090); old defaults, `exact`, `exitEdge` byte-identical SES (63 to 66 s); `padArcs` 60 s,
233 vias, 1.141; `--margin 0.001` 61 s, 224 vias, 1.172; round corners **176 s**, 237 vias, 1.118; all 159 s, 237
vias, 1.146. Only round corners cost time; `padArcs` and the margin change the routing.

### The night of 2026-11-30 to 12-01 (runs only, jar `we-d1` = HEAD; no code changed)

**`padArcs` and the margin on PCBWorld** (`pw/d1-*`; all with the defaults; no DRC-error board unless said):

| Run | Margin | Switches | Seed | D3-A | D3-B | Fails |
|---|---|---|---|---|---|---|
| `d1-m1p` / `d1-m1ps1` | 0.001 | `padArcs` | 0 / 1 | 93 / 93 | 10 / 10 | 0024, 0034, 0044, 0054, 0086, 0092 (both) |
| `d1-m1e` | 0.001 | `exitEdge` | 0 | 89 | 10 | the five clearance-error boards of `d1-m1` stay |
| `d1-m1pe` | 0.001 | `padArcs`, `exitEdge` | 0 | 93 | 10 | as `d1-m1p` |
| `d1-m15p` / `d1-m15ps1` | 0.0015 | `padArcs` | 0 / 1 | 95 / 95 | 9 / 9 | 0024, 0048, 0086, 0092, 0203 (both) |
| `d1-m2p` / `d1-m2ps1` | 0.002 | `padArcs` | 0 / 1 | 96 / 96 | 9 / 9 | 0024, 0086, 0092, 0203 (both) |
| `d1-m3p` / `d1-m3ps1` | 0.003 | `padArcs` | 0 / 1 | **95 / 95** | **10 / 10** | 0024, 0054, 0086, 0092 (both) |
| `d1-m3xpe` | 0.003 | `exact`, `padArcs`, `exitEdge` | 0 | 95 | 10 | as `d1-m3p` |
| `d1-m3pr` | 0.003 | `padArcs`, round corners | 0 | 96 | 9 | 0024, 0048, 0086, 0203 |
| `d1-m5xpe` | 0.005 | `exact`, `padArcs`, `exitEdge` | 0 | 93 | 10 | 0024, 0044, 0054, 0086, 0092, 0100 |
| `d1-m10s1` | 0.01 | none | 1 | 94 | 9 | as `d1-m10` |

**`padArcs` is what makes a small margin safe** (alone it clears all five boards' clearance errors; `exitEdge` none);
`exact` and `exitEdge` add nothing on PCBWorld beside it. **`padArcs` with margin 0.003: 105 of 109 on both seeds**
(defaults 103), no cost in time; 0.002 gives 105 too with another board, 0.0015 104, 0.001 103, each the same on
both seeds; round corners at 0.003 trade two for two.

**ulx3s from its KiCad source** (`ulx3s/u.sh JAR NAME PROPS ARGS`, `ulx3s/d1-*`; routed of 480, KiCad's clearance
errors and ratsnest open; the board has closed solder jumpers and the like, so KiCad's count is never 0):

| Run | Margin | Switches | Routed | KiCad clearance | KiCad open | Wall |
|---|---|---|---|---|---|---|
| `d1-def` | 0.01 | none | 336 | 16 | 149 | 2:27 |
| `d1-m3` | 0.003 | none | 335 | **65** | 148 | 1:44 |
| `d1-p3` | 0.003 | `padArcs` | 336 | 20 | 149 | 2:13 |
| `d1-p2` | 0.002 | `padArcs` | 336 | 25 | 152 | 2:12 |
| `d1-p1` | 0.001 | `padArcs` | **387** | 18 | **103** | 43:11 |
| `d1-p15` | 0.0015 | `padArcs` | **388** | 22 | **102** | 35:02 |
| `d1-p1s1` | 0.001 | `padArcs`, seed 1 | **389** | 19 | **102** | 31:48 |
| `d1-p3r` | 0.003 | `padArcs`, round corners | **389** | 25 | **97** | 2:57:57 |

The ball gaps (0.400 where 0.381 + twice the margin is asked) open at 0.001 and 0.0015, not at 0.003 or 0.002, where the
arithmetic says they fit (0.387, 0.385): about 13 um go elsewhere. **Round corners give them back** (`d1-p3r`: the
gaps open at 0.003, 88 balls walled in against 136): the loss is in the corners of the map's grown shapes (the
limited mitres), as on PCBWorld. With the gaps open every variant runs 8 to 22 min against one, and with round
corners 42 to 114 min: the negotiation with some 95 open, on a map 2.5 times larger.

**The mainboard with the new defaults** (`mainboard-d10`, `-d11`, `-d12`, seeds 0 / 1 / 2, `--heat 8`, two side by
side so 2:20 each) against `r80` / `r81` / `r82`: per variant **311 / 281 / 299 against 316 / 285 / 297**, KiCad open
29 / 27 / 28 against 30 / 27 / 34, variants fewer / same / more 2 / 6 / 0, 2 / 6 / 0, 2 / 4 / 2; DRC only
`skew_out_of_range` 9. **The same within the noise: the three defaults do not make the mainboard worse.**

**The perturbed bench with `padArcs`** (`build/perturb/Z-p3` at `--margin 0.003`, `Z-p1` at 0.001; 81 runs each, no
violation) against the defaults (`Y-def-fast`, `Y-def-big`; the five perturbations alike by name): both the same on
ALU, Micromouse2026PCB, RAM Selector Tree, Word of RAM, km11g-small, omnibone-bareboard; bench ulx3s 236 against 235
in 5 of 5 (both); km11g-big at 0.003 fewer in 2, same in 3 (median 397 against 398; all nine 396 to 399), at 0.001
more in 2, same in 1, fewer in 2 (399 against 398; all nine 397 to 399), 6 to 9 % more copper; blinkSP1 at 0.001
fewer in 1 of 5 (57). Neutral on the bench at either margin.

**The mainboard with `padArcs` and a smaller margin** (`mainboard-p30..p32` at `--margin 0.003`, `mainboard-p10..p12` at
0.001; seeds 0 / 1 / 2, `--heat 8`, pairs side by side, 2:00 to 2:20 each) against the defaults (`d10..d12`):

| Set | Per variant, seeds 0 / 1 / 2 | Mean | KiCad open | Mean | Variant pairs fewer / more of 24 |
|---|---|---|---|---|---|
| defaults (`d1`) | 311 / 281 / 299 | 297 | 29 / 27 / 28 | 28.0 | |
| `padArcs`, 0.003 (`p3`) | 306 / 309 / 302 | 306 | 25 / 37 / 25 | 29.0 | 11 / 13 |
| `padArcs`, 0.001 (`p1`) | 278 / 324 / 275 | 292 | **21** / 35 / 27 | 27.7 | 13 / 11 |

No clearance error in any of the six (DRC `skew_out_of_range` 8 or 9 only; smallest gaps 0.1500 to 0.1501 at
0.001, 0.1508 to 0.1522 at 0.003, rule 0.15). **Both the same as the defaults within the noise** (sd ~25 a run);
seed 1 is the defaults' lucky draw (281) and both sets' worst. `p10` kept 1229 / 1252 with KiCad 21 open, the lowest
of any run so far (one run).

**PocketBeagle, full runs** (`pbt/pbfull.sh JAR NAME PROPS ARGS`, `--no-breakout`, `--heat 8`, seeds 0 / 1 / 2, about
110 s each; `pbt/f-def`, `f-p3`, `f-p1`; KiCad: no DRC error in any):

| Set | Per variant, seeds 0 / 1 / 2 | Sum | Routed | KiCad open |
|---|---|---|---|---|
| defaults | 74 / 72 / 69 | 215 | 185 / 183 / 184 | 11 / 13 / 13 |
| `padArcs`, 0.003 | 66 / 52 / 52 | 170 | 186 / 186 / 187 | 10 / 11 / 9 |
| `padArcs`, 0.0015 (`f-p15`) | 65 / 61 / 69 | 195 | 186 / 185 / 185 | 10 / 11 / 12 |
| `padArcs`, 0.001 | 58 / 64 / 51 | 173 | 189 / 185 / 187 | 6 / 10 / 10 |

A tenth to a fifth fewer open per variant, on every seed; the three margins not told apart (0.0015 between two
better neighbours: the spread of a sum is some 20).

**The perturbed bench at 0.0015** (`build/perturb/Z-p15`, `padArcs`, 81 runs, 2237 s at 7 jobs, no violation) against
the defaults (5 alike): the same on seven boards; bench ulx3s 236 against 235 in 5 of 5; km11g-big fewer in 2, same
in 3 (median 398 against 398; all nine 395 to 399). **On km11g-big all three small-margin sets draw 6 to 9 % more
copper and some 15 more vias** than the defaults (km11g-small alone: length ratio 1.090 -> 1.141 with `padArcs`,
1.172 with margin 0.001): not explained.

#### Morning report, 2026-12-01

Nothing running, no heap dump written, no code changed; the journal and `CLAUDE.md` are the only files touched.

| | defaults | `padArcs` 0.003 | 0.002 | 0.0015 | 0.001 |
|---|---|---|---|---|---|
| PCBWorld clean passes of 109 (seeds 0 / 1 alike) | 103 | 105 | 105 | 104 | 103 |
| ulx3s from its KiCad source, routed of 480 | 336 | 336 | 336 | 388 | 387 / 389 |
| PocketBeagle, open per variant, sum of 3 seeds | 215 | 170 | | 195 | 173 |
| mainboard, open per variant, mean of 3 seeds | 297 | 306 | | | 292 |
| mainboard, KiCad open, mean of 3 seeds | 28.0 | 29.0 | | | 27.7 |
| perturbed bench against the defaults | | neutral | | neutral | neutral |

1. **The three defaults of 2026-11-29 are confirmed:** PCBWorld 87 -> 94 + 9, the bench the same in 81 runs, the
   mainboard 297 against 299 over three seeds.
2. **`padArcs` is the switch that makes a margin under 0.01 safe** (PCBWorld's clearance errors, ulx3s 65 -> 20);
   `exact` and `exitEdge` add nothing measurable beside it.
3. **A smaller margin with `padArcs` gains on the common boards and costs nothing on the mainboard:** PCBWorld +1 or
   +2, PocketBeagle a tenth to a fifth fewer open, ulx3s +52 connections from 0.0015 down. 0.0015 is the largest
   margin measured that opens ulx3s (one PCBWorld board less than 0.002 / 0.003); the mainboard at 0.0015 is not run.
4. **ulx3s's gaps are shut at 0.002 and 0.003 by the corners of the map's grown shapes** (round corners open them at
   0.003, at 80 times the run time): growing round pads exactly would let a larger margin do, without the cost of
   round corners everywhere. Not built.
5. **Open:** why the small margins draw more copper on km11g-big; why ulx3s takes 30 to 45 min once its gaps are
   open (the negotiation with some 95 open).

**Decided (the user, 2026-12-01):** `padArcs` on by default and the margin 0.001 by default. The unexplained issues
are T19 (more copper with a smaller margin), T20 (ulx3s's run time with its gaps open) and T21 (PCBWorld 0034 and
0044 at 0.001) in `CLAUDE.md`. Next: round pads grown exactly in the map (T18).

### 2026-12-01: `padArcs` and margin 0.001 by default, and round pads turned (T18)

**The defaults** (the user): `padArcs` on (`Dsn.PAD_ARCS`), the margin 0.001 (`Cli`, `Settings`, `Perturb.MARGIN`;
`Perturb.RUNS` is `around(MARGIN)`, the names of `Z-p1`'s runs). `DsnParityTest`, `IoTest.dsnRoundTrip` and
`sessionParity` read or build their pads the file's or the Python's way (`Dsn.readDsn(path, layers, heldArcs,
flatOnAxes)`); `IoTest.sessionMeasuredIndependently` expects the rule + 0.0009.

**Where ulx3s's 15 um went.** `Pad.circlePolygon` is a 16-gon round the circle with a corner on each axis: the
corners of two balls of a row face each other, each radius (1 / cos(pi / 16) - 1) out of its circle, and the map's
mitred growth puts them (radius + growth) times that out: 7.7 um a side at a 0.4 mm ball and a growth of 0.19.
**The polygon turned by half a side (`Pad.FLAT_ON_AXES`, on; `-Dwe.roundPads=false` the old way):** a side's middle
on each axis and diagonal, where it touches the circle; the same 17 points and area. (First built in the map alone,
`Inflate`: the grown shape then came nearer the pad's own polygon than the growth, 21 tests failed; out.)
Oval pads' ends and the vias the router places turn with it. **What it laid bare:** the round end of a way out's
stub (`Geo.stroke`, already turned across its segment) and the pad on that end now have the same boundary to the
last digit; `Inflate.preprocess` gave such a segment to the first pad by order, the stub, on which nothing ends, so
the end had no edge, its net was "buried" and nothing was routed (0 connections, no error: `RouterTest`'s two BGA
tests). **A segment on several pads' boundaries now goes to one a trace may end on** (`Pad.terminal`). With
`-Dwe.roundPads=false` the nine bench boards' SES are byte-identical to `Z-p1`'s base runs (`pw/b13-off`), and
PCBWorld gives `d1-m1p`'s 93 + 10 (`pw/d3-old`). The neck between two balls of `LocalRulesTest`'s field is 0.15 mm
(was 0.14). 263 tests (new: `InflateTest`).

**Measured** (jar `we-d4`, the tree; short runs, the user's limit of 16 GB from 11:30 on):

| | old polygon, 0.001 | turned, 0.001 | old polygon, 0.003 | turned, 0.003 |
|---|---|---|---|---|
| PCBWorld of 109, seeds 0 / 1 | 103 / 103 | 105 / 105 (`d4-def`, `d4-s1`) | 105 / 105 | **107 / 107** (`d4-m3`, `d4-m3s1`) |
| its fails | 0024, 0034, 0044, 0054, 0086, 0092 | 0024, 0034, 0044, 0086 | 0024, 0054, 0086, 0092 | 0024, 0086 |
| ulx3s from its KiCad source | 387 / 480, 43 min | 387 / 479, 46 min (`d4-def`) | 336 / 480, 2 min | **392 / 479**, 31 min (`d4-m3`) |
| PocketBeagle, open per variant, 3 seeds | 173 (58 / 64 / 51) | **150** (52 / 49 / 49, `f-d4`) | 170 | 159 (52 / 53 / 54, `f-d4m3`) |
| PocketBeagle, KiCad open | 6 / 10 / 10 | 9 / 8 / 6 | 10 / 11 / 9 | 11 / 7 / 7 |

No DRC error on PCBWorld in any run; PocketBeagle `f-d4m3` seed 0 has one `starved_thermal` (the first seen there;
not looked at). **The turned polygon gains at either margin, and with it 0.003 is ahead of 0.001** on PCBWorld (107,
the best so far, before only with round corners everywhere) and no worse on ulx3s. **Not run with the turned
polygon:** the perturbed bench and the mainboard (they need more than 16 GB).

**Round corners re-measured with the turned polygon** (jar `we-d4`, `-Dwe.inflateRound=8 -Dwe.inflateRoundAll=true`,
margin 0.001): PCBWorld 95 / 99 + 10 / 10 on seeds 0 and 1 (`pw/d4-r`, `d4-rs1`), 105 as without them, fails 0024,
0048, 0086, 0092 (without: 0024, 0034, 0044, 0086); PocketBeagle (`pbt/f-d4r`) 47 / 53 / 57 open per variant (150
summed without, 157 with), kept 189 / 189 / 189 routed (187 / 188 / 188), KiCad open 8 / 8 / 8 (9 / 8 / 6), 434 to
524 s a run against about 110. **No gain left on PCBWorld, four to five times slower: they stay a switch and out of
`--fast` / full (the user, 2026-12-01).**

**`--fast` (the user's idea, 2026-12-01; in the tree):** `Options.fast` (`Cli --fast`, `Settings.fast`): an automatic
portfolio races at most 2 variants (`Options.FAST_VARIANTS`) and the repair does not try wires elsewhere
(`Options.tries`, `Router.repLegal`); without it `repLegal=try` is on. Test `RouterTest.fastRacesFewerVariants`.
To do before it is committed: the full test run, and a perturbed set and the mainboard for the new default.

### 2026-12-01 afternoon: T21, the two PCBWorld boards open at margin 0.001

Neither is the margin. Over nine margins (0.0005 to 0.01; `scratchpad/t21`) 0044 is open at 0.0005, 0.001, 0.0012
and 0.005, 0034 at 0.001 and 0.0025, each on every variant and seed alike: where a tie falls, by the exact margin.

**0044 (BT1-1@1 -> R1-2, a 0.5 mm class on a 0.25 mm board):** the first search prices no room (`pres` 0 without
congestion), so it lays the trace through seven gates that take a base trace and not it ("committed open 0 over
7"); the negotiation's price rises from `presFac` by 1.5 a round and stalls after nine rounds without reaching a
detour's price; the settle rips the wire. No rip-up can make such a gate fit. **`-Dwe.wideNarrow=K` (`Search.WIDE_NARROW`,
`Kernel.Query.wideNarrow`, off):** a wire wider than a base trace pays K times `presCap` once for each gate that takes
a base trace and not it (`cap >= 1`, its own weight more), whether congestion is priced or not. K = 1 or 4 routes
0044 at all five margins tried. **PCBWorld with K = 4 (`pw/d5-wn4`, `d5-wn4s1`, jar `we-d5`, `repLegal=rip`): 96 / 99 +
10 / 10 on both seeds (was 95 + 10); only 0044's count changes** (fails 0024, 0034, 0086). PocketBeagle the same
per variant (`pbt/f-d5wn4`: 52 / 49 / 49). Not run: the bench perturbed, the mainboard (wide power nets).

**0034 (D2-1 -> D2-2, two neighbouring pads of one net, 0.7 mm traces):** the first drawing has trace-to-trace
spacing violations of 0.1 mm and more (`-Dwe.t1.kinds`: 2 at margin 0.001, 1 at 0.0012); the repair narrows a
gate, and its second negotiation either moves the wire in one round (0.0012) or holds "over 1" for six rounds and
the wire is ripped (0.001). The drawing's fault (T9), not the margin's.

**`wideNarrow` on the bench, one run each (`pw/b14-k0`, `-k1`, `-k2`, `-k4`; jar `we-d5`, `repLegal=rip`):** ALU,
Micromouse2026PCB, Word of RAM, omnibone-bareboard and ulx3s byte-identical with K = 4; the two boards with wide nets
change and stay fully routed: km11g-small 219 vias / length ratio 1.101 at K = 0, 230 / 1.111 at K = 1 and 2,
239 / 1.140 at K = 4; blinkSP1 37 vias / 1.344, 36 / 1.370 at K = 1, 38 / 1.457 at K = 2 and 4. (km11g-small's vias
run 216 to 239 over perturbations, so one run does not settle it.) **K = 1 is the candidate:** it routes 0044 at
all margins tried and moves the bench least. To judge over the perturbed bench and the mainboard.

**0034, the drawing's fault in one second, and a bridge for it (`-Dwe.bridge.merged`, off; `Exits.bridgesMerged`).**
Stopped after the first drawing (`-Dwe.stopAt=drawn`, margin 0.001): the hop D1-5 -> D1-6 between two pads of one
net 1.1 mm apart is drawn 4.0 mm long in 7 points, 0.537 mm (centres) from the 0.7 mm trace of another net that
passes the pads (0.901 asked); the hop D2-1 -> D2-2 3.07 mm long, 0.851 from its neighbour. The other such hops are
straight, 1.10 mm. **Cause: the two pads are 0.4 mm apart, their grown shapes meet, the map has no way between
them, and the connection is a loop out of one pad, through the room beside the column and back into the other.**
Alone the drawing pulls the loop tight into the straight hop; with a trace beside it it cannot.
**The bridge:** two pads of a net whose grown shapes meet are joined before routing by a straight trace between
their anchors at the net's width (the nearest pairs first, none that the others join anyway), where it keeps every
clearance **and, grown as the pads are, lies within what the two pads shut already**. Without that last condition
(jar `we-d6`) a bridge is laid across room a routed hop could bend out of: 0054 open at 6 of 10 margins (2 of 10
without bridges; `pw/d6-bm`, `d6-both`: 0054 fails), PCBWorld 105 / 106. With it (jar `we-d7`):

| Board, open over ten margins 0.0005 to 0.01 | before | bridge + `wideNarrow=1` |
|---|---|---|
| 0034 | open at 2 | 0 at all |
| 0044 | open at 4 of 9 | 0 at all |
| 0054 | open at 2 | open at 2 (the same two, 0.005 and 0.01) |
| 0086 | 5 to 6 open | 2 to 4 open |

**PCBWorld with both (`pw/d7-both`, `d7-boths1`, margin 0.001, `repLegal=rip`): 97 / 99 + 10 / 10 on seeds 0 and 1,
107 of 109** (was 105); fails 0024 (3 open, was 4) and 0086 (2 open, was 5); open connections over all boards 5
(was 11); no DRC error; bridges on 15 boards. **PocketBeagle (`pbt/f-d7both`, the same with the bridge alone,
`f-d7bm`): 44 / 36 / 43 open per variant (150 summed before, 123 now), KiCad open 8 / 8 / 8 (9 / 8 / 6).** A
bridged pair is no connection any more (0034 reports 5 / 5). New: `BridgeTest`. Not run: the bench, the mainboard.

**0086 as it stands (2 open):** C1-1 -> U1-4 through a gate too narrow for its 0.47 mm trace; L1-1 -> U1-3 drawn
0.5164 mm from a net-less pad where 0.5185 is asked (2 um short, 0.635 mm trace).

**T9 on one-second boards.** In `pw/d7-both` 15 of the 109 boards have a variant with violations after its first
drawing (3 in every variant; 100 violations summed over the first four variants of each board); the repair clears
all but 0086's. They are the mainboard's fault at a size that can be read: stop after the first drawing
(`-Dwe.stopAt=drawn`), list the pairs of traces nearer than their widths and clearance ask (`scratchpad/t9/near2.py`).

**0045, the second cause: a wide trace's end stands out of a small pad (`-Dwe.endsAlways`, off; `Router.ENDS_ALWAYS`).**
/GATE (1.07 mm class) ends on Q1-G (0.6 x 0.7 mm) and R2-1 (0.51 x 0.56): GND's traces pass 0.758 and 0.932 mm
(centres) from those ends where 0.991 is asked. `Router.ends` narrows such an end, but returned at once: it wants
`rules.locals`, and a board whose KiCad files give no courtyard, rule area or local clearance has none (0045, 0086:
`minWidth` known, `locals` null). With the switch the end areas are such a board's first local rules:
0045 0 violations after the first drawing in every variant (was 4), "2 nets end no wider than the pads they end
on"; 0086 0 (was 1) and 12 of 13 routed (was 11); 0099 unchanged (it has local rules; another cause).
**PCBWorld with the three switches (`pw/d8-all`, `d8-alls1`, jar `we-d8`): 97 / 99 + 10 / 10 on both seeds as with
two, 0086 one open (was 2), 4 open over all boards (was 5), no DRC error; boards with first-drawing violations 13
and 12 (was 15), 76 and 84 violations summed (was 100); 16 boards have narrowed ends (was 12).** Left with
violations: 0046, 0056, 0066, 0071, 0072, 0083, 0088, 0090, 0099 (2 in every variant), 0144, 0260, 0288, 0316.

**0099, the third cause, not fixed: a wide trace's end stands out of its own via.** (`scratchpad/t9/near3.py SES
CLEARANCE` lists the pairs from the session alone, each path at its own width.) Net-(P4-Pad1), 2.06 mm wide, comes
on F.Cu to a via of 0.889 mm at (134.30, -78.02) and goes on on B.Cu; it is drawn at 2.06 to 0.13 mm from the via's
middle and 0.9 wide only over that last 0.13 mm. Net-(P5-Pad1), 0.254 wide, hops from the corner of Q1's tab to the
corner of Q2's (the tabs 1.4 mm apart, the via 0.7 mm above the gap) and is drawn 0.12 mm into the wide trace's
end. The map keeps a base trace off the via; nothing keeps it off the 0.59 mm of trace that stands out of the via
all round. `Router.ends` skips vias (they are placed while routing). Kin: `rep/a1.patch` (a via keeping off as far
as the trace ending on it needs), `plan.Stitch`. To do: the end of a wide trace at a via narrowed from where it
would stand out (width / 2 - via radius from the via's middle), or the via's keep-off grown for it.

**On by default from 2026-12-01 (the user: a fix that is switched off "does not seem proper"):** `-Dwe.bridge.merged`
and `-Dwe.endsAlways` (`=false` each the old way). The full test run on that state: 266 tests, one failing by
design, `RouterTest.teardropsOnAShortTraceMeetInOneLine`: its two pads 0.25 mm apart are bridged now, and a bridge
is a plain straight trace without teardrops; the test's pads moved 0.7 apart. (That run is also the one owed for
`--fast`.) `wideNarrow` stays off until the night's perturbed bench.

#### 0024

KiCad on the reference routing (a copy; `kicad-cli pcb drc`, errors only): one error, clearance 0.1205 mm where
0.1524 is asked, between pad 5 (DGND) of MIC1 and a track of DVDD. The footprint (`Mic-MEMS_Top_8_pins`): signal
pads 1 to 4, 0.45 x 0.95, at (+-0.425, +-0.675); ground pads: bars 0.45 x 2.3 at x = -1.275 and x = +1.225, bars
1.3 x 0.45 at y = +-1.775. Between the signal pads 0.40 mm. The ways out are the ring's corners: left
hypot(0.40, 0.40) = 0.5657, right hypot(0.35, 0.40) = 0.5315 (the right bar lies 0.05 further in). A 0.254 mm trace
with 0.1524 either side needs 0.5588: left 6.9 um to spare, right 27 um short; the widest legal trace 0.2609 left,
0.2267 right; `min_track_width` 0.1524. DVDD is on pads 1 and 2 (right), /CLK on 3, /OUT on 4 (left).
With `-Dwe.inflateRound=8` (with and without `inflateRoundAll`, and 16) MIC1-1 to -4 are still "cannot be reached",
and DGND's MIC1-5 -> MIC1-5@2 (two bars of the ring, joined across a corner) is drawn 0.2739 from MIC1-4 where
0.2804 is asked: the ring's bars are joined through the gaps the signals need. `Router.neck` says nothing (it
necks inside a ball-grid part's courtyard). So: T7 for DVDD, T18 for the left gaps (what shuts them beside the
mitres is not found), and the ring's bars joined outside the ring.

**The width family, in the order agreed (2026-12-01): the via case, then necking.**

**0099, the via case: `-Dwe.viaWideEnd` (off; `Sites.WIDE_END`, `Sites.keepOff`), the trial of 2026-11-21
(`rep/a1.patch`) again.** A via keeps a foreign trace as far off as the trace of its net that ends on it needs
(half the net's width and its clearance, where that is more than the via's copper and clearance). At a pad the
end is narrowed (`Router.ends`); at a via it keeps its width, for the vias `plan.Stitch` sets beside it. 0099: 0
violations after the first drawing in every variant (was 2), 18 / 18 routed, 6 vias (was 4).

**0024, necking: `-Dwe.neckShut` (off; `Router.neckShut`).** `--narrow-nets` (`Router.reach`, the whole net
narrower) routes 0024 8 / 9 with /CLK, /OUT and DVDD at 0.2032 mm all along, which the width rule does not allow.
`neckShut`: for a part that has a pad no trace reaches at the default width and a courtyard, the nets with a pad
in the courtyard are narrowed in there (an end area, as `Router.neck` makes for a ball grid), halfway down to the
board's least width if that reaches more of the part's pads, else down to it. 0024: "traces necked down inside
MIC1 to 0.2 mm to reach its pads", 8 / 9 routed (was 6 / 11 with five pads unreachable), no violation.
**The one left, DVDD C1-1 -> MIC1-2, "no way at all": the ring.** DGND's four bars are joined bar to bar (the
nearest pads of the net), each join across a corner of the ring, and three joins leave one corner for three nets.
Kin of the power balls of an array joined from outside it (`Context.powerBalls`): the bars of a ring that shuts
other nets' pads in should each be joined from outside, not bar to bar. Not built.

**PCBWorld with `viaWideEnd` (`pw/d9-via`, `d9-vias1`, jar `we-d9`, with `wideNarrow=1`):** 97 / 99 + 10 / 10 on both
seeds, the same fails (0024 3 open, 0086 1), no DRC error; violations after the first drawing summed 59 and 67
(76 and 84 without), boards with any 12 and 11 (13 and 12), none with them in every variant on seed 0; 68 vias over
all boards (71). PocketBeagle unchanged (`pbt/f-d9via`: 44 / 36 / 43, as `f-d7both`). Left with violations in some
variant: 0046, 0056, 0066, 0071, 0072, 0083, 0088, 0090, 0144, 0260, 0288, 0316.

**PCBWorld with `neckShut` too (`pw/d10-neck`, `d10-necks1`, jar `we-d10`):** 97 / 99 + 10 / 10 on both seeds; 0024
one open by KiCad's count (was 3), nothing else changes (only 0024 is necked: "MIC1 to 0.2 mm"); 2 connections open
over all boards (0024 1, 0086 1), no DRC error. **`viaWideEnd` and `neckShut` on by default from here (`=false`
each the old way), as fixes of plain faults; the mainboard and the bench tonight.**

**The plain defaults, as the tree stands at the end of 2026-12-01 (`pw/d11-def`, jar `we-d11`; `repLegal=try` is
part of them now):** PCBWorld 96 / 99 + 10 / 10, 106 of 109; fails 0024, 0044, 0086 with one connection open each;
no DRC error. With `--fast` (`pw/d11-fast`) the same three; on boards of a second the routing time is the same
(144 and 149 s summed over the 109). With `-Dwe.wideNarrow=1` 0044 routes: 107. PocketBeagle with the defaults
(`pbt/f-d11def`): 46 / 35 / 42 open per variant, 123 summed (150 this morning), KiCad open 8 / 8 / 8.

**The corner cut (T18), 2026-12-01 evening.** 0086's last open, C1-1 -> U1-4 (0.47 mm class): its one tight gate
(`why[].tight`: at (18.340, -27.298), room 1.3188 base wires, need 1.3264) is the gap between U1-3's corner and
C1-2's, hypot(0.700, 0.680) = 0.976 mm, where the trace needs 0.872: 0.104 to spare in truth, 4 um short on the
map. `Inflate.MITRE_LIMIT` 1.1: a square corner is cut a tenth of the growth outside the round offset, on the
diagonal, and two corners facing each other lose two tenths. Three ways, on five boards and then on PCBWorld
(jars `we-d12`, `we-d13`; plain defaults otherwise):

| | PCBWorld, seeds 0 / 1 | fails | triangles over 109 boards | first-drawing violations |
|---|---|---|---|---|
| limit 1.1 (`pw/d11-def`) | 106 | 0024, 0044, 0086 | 129 161 | 60 on 11 boards |
| `-Dwe.mitreLimit=1.0` (`d12-ml1`, `-ml1s1`) | **108 / 108** | 0024 | 186 803 | 107 on 16, 108 on 15 |
| `-Dwe.inflateRound=8 -Dwe.inflateRoundAll=true` (`d12-r8`, `-r8s1`) | 107 / 107 | 0048, 0092 | 346 918 | 126 on 23, 127 on 22 |
| `-Dwe.cornerCut=true` (`d13-cut`) | 107 | 0024, 0086 | (as 1.1 on the five boards) | |

A limit of 1.0 cuts every corner, a round pad's 16-gon too (32 points): the map half as large again. **`-Dwe.cornerCut`
(off; `Inflate.cut`, `tangent(.., 2, lean)`):** a convex shape offset by hand, two steps a quarter, only the corner
points kept: a square corner gets the one flat cut that touches the round offset on the diagonal (two points, as the
cut at 1.1 has), a 22.5 degree corner is left whole; any other shape by a limit of 1. The map as large as now (0086
426 triangles against 393, 0044 744 against 754). 0044 routes with either (no `wideNarrow` needed).
**0086 with either is the drawing, not the corners:** all variants settle with nothing open; the first drawing
then has L1-1 -> U1-3 (0.635 mm) 0.1969 mm (centre) from the board's left edge where 0.3195 is asked, just below
L1-1, whose own left side is 0.219 from the edge; the repair rips it. One variant of eight escapes with limit 1.0
(the 13 / 13 above). `-Dwe.exitEdge` does not change it. The corridor further down, between the edge and the
pad Ref**_2-0, is 1.04 mm and wide enough.

**The router's report on 0054** (T22): "-> VIOLATIONS" for a /SCL trace 0.1456 mm from JMP2-2, the other half of a
solder jumper, whose pads carry a clearance of 0.05; KiCad takes that in place of the class's 0.2 and is clean.

**0024's ring, tried and not solved (`-Dwe.ringApart`, off; `Board.shutParts`, `Context.decompose`).** The pads of
one net on a part that `neckShut` necks get `spanningPairs`' `apart` (as an array's power balls): DGND's pairs become
C1-2 -> MIC1-5, -5@1, -5@3 and MIC1-5@2, -5@3 -> P2-1, no bar to bar (`Probe6`). The routing is as before, 8 / 9
with DVDD's C1-1 -> MIC1-2 "no way at all": (1) a pair's route still runs bar to bar, since the search rides its
net's own copper: C1-2 -> the left bar is drawn C1-2 -> top bar -> left bar, across the corner; (2) DVDD's way out,
between the left bar's corner (33.5, -33.13) and the top bar's (33.9, -32.78), 0.5315 mm, has 13 um to spare for a
0.2 mm trace and is shut on the map by the corners' cut. With `-Dwe.cornerCut` too DVDD gets out and another
connection fails: DGND's top bar -> P2-1 is drawn inside the ring, 0.2169 mm from MIC1-1 where 0.2534 is asked, in
every variant. So the ring needs: the exact corner cut, and a route of the ring's net kept from crossing a corner
(a ride along own copper that shuts another net's only way out), not only other pairs. Left off.
The footprint after its turn of 90 degrees: DVDD pads at (34.38, -33.36) and (35.73, -33.36), /CLK (34.38, -34.21),
/OUT (35.73, -34.21); bars: left (33.28, -33.78), right (36.83, -33.78), top (35.05, -32.56), bottom (35.05, -35.06).

**The cheap corner cut on PCBWorld (`pw/d13-cut`, `d13-cuts1`):** 97 / 99 + 10 / 10 on both seeds, fails 0024 and
0086 (one open each): 0044 routes without `wideNarrow`.

**0086's trace over the board's edge: a via's reach beyond its own spokes (T17; `-Dwe.viaReach`, off; `Sites.reach`,
`around`, `beyond`).** (`Probe7`: after the first drawing, each active site's spokes and every gate a wire crosses.)
The 0.635 mm trace of Net-(L1-Pad1) runs down the channel between the board's left edge (wall at x 15.394) and the
grown pads; a via of Net-(C1-Pad1) stands at (16.262, -24.512) in a pocket beside the channel. All of the via's
spokes on F.Cu go to the pocket's corners (0.36 to 0.73 mm off, capacity 0.2: nothing passes), and the trace
crosses none of them: it crosses the gate from the pocket's corner (15.979, -24.261) to the wall, 1.034 long,
capacity 3.04, load 1.65. The via's keep-off circle (0.659 about its centre) holds that corner and reaches into the
channel: between the circle and the wall there is 0.209 mm for a centre line, capacity 1.41. **`capacityOf` took a
site's keep-off off its spokes only.** With the switch a gate (no spoke) whose end lies in an active site's circle
(a site with a spoke to that end) loses the part of it in the circle, and has no more room than between the circle
and the boundary its far end lies on; `setNet` sets those gates too, and `fits` refuses a via that would put one of
them over capacity. 0086 then: 0 violations after the first drawing in every variant (was 1), and 11 of 13 routed
(was 12): the via is refused there and no other way is found. Right, and not a gain on this board by itself.

**`viaReach` measured and taken out (`build/eval-2026-11-17/t9/viareach.patch`; `t9/Probe7.java`).** PCBWorld
(`pw/d15-reach`): 95 / 99 + 10 / 10 (defaults 96 + 10), fails 0024 (3 open), 0044, 0069, 0086 (2), 7 open in all
(3), violations after the first drawing 64 on 14 boards (60 on 11); with the corner cut (`d15-reachcut`) 97 + 9, 6
open (2). **PocketBeagle (`pbt/f-d15reach`): 204 / 197 / 190 open per variant (46 / 35 / 42), KiCad open 28 / 25 /
22 (8 / 8 / 8).** The rule "no more room than between the circle and the boundary the gate's far end lies on" is
right for a wall that runs beside the way (0086's channel) and wrong for a ball: a trace through the gap between
two balls passes the via at the gap, not along the far ball's boundary, and every via among balls shut the gaps
round it. Without that rule (the part of the gate in the circle only) 0086's gate, a diagonal from the pocket's
corner to a far point of the wall, keeps capacity 1.88 for a load of 1.65. **What it needs is the width of the way
through a triangle** beside a via whose circle reaches into it (between the circle and the triangle's far side),
not a correction of the gates at its corners: the capacity model has no such measure. For T17 / T10.

**T20, where ulx3s's time goes (`ulx3s/d13-times`, `-Dwe.stageTimes=true`, the defaults; 373 / 462 routed, 38:05;
variants 623 to 1187 s).** Variant 0, 972 s: the first commit 28 s; **the main negotiation 570 s (59 %)**: 20
rounds of 28 s, stopped as stalled with 1324 to 3001 gates over-full in every round (89 connections cannot be
routed: the balls walled in); the settle 49 s; the first drawing 1.3 s (8 violations); **the two repairs 278 s
(29 %)**: each 5 rounds of negotiation of about 27 s ("12 violators, 11 of 202 to route": every round takes up the
89 open connections again, ends with 1500 to 1800 gates over-full and is thrown away for the state after
`penalise`); refine 36 s, the end 7 s.
**PocketBeagle, the repair replayed on the same first drawings (`pbt/f-d16rep`, `-Dwe.t9.replay=base:;n0:negRounds=0;
n2:negRounds=2`, 24 variants):** open summed 123 with 5 rounds, 121 with none, 123 with 2; the time after the first
drawing 337 s, 271 s, 225 s. With the mainboard's "no repair negotiation round ever beats its round 0" (section 11)
and `level`'s 148 against 71 the other way: the rounds pay where the board routes nearly in full, and are thrown
away where connections stay open. **`--fast` now leaves them out (`Options.repairRounds`).** Not tried: a repair
negotiation that leaves the connections alone that were open before the drawing.

**The repair's negotiation leaving alone what was open before the drawing (`repOld=skip`, a replay setting and
`-Dwe.t9.repOld=skip`, off; `Ripup.repSkipOld`): measured, not a candidate.** Replayed on the same first drawings,
against the rounds as they are (base) and no rounds (n0):

| | base | skip | n0 |
|---|---|---|---|
| PocketBeagle, 24 variants (`pbt/f-d17rep`): open summed / s after the first drawing | 123 / 289 | 122 / 221 | 121 / 220 |
| `level`, seed 0, 8 variants (`draw/runs/d18`): open summed | 16 | 29 | 39 |
| PCBWorld (`pw/d18-skip`, the setting on) | 106 | 106, the same fails | |

On `level` the settle leaves 0 to 3 connections open a variant (17 in all; the main negotiation ended with 0 to 2
open and 4 to 24 gates over-full) and the repair's rounds route them: base ends with 16 open, skip with 29, and the
13 between them are those connections left alone. **So the repair's negotiation does two things: it mends what the
drawing broke (n0 -> skip: 39 -> 29), and it finishes what the settle opened (skip -> base: 29 -> 16).** Where the
settle opens many (ulx3s 43 -> 89, PocketBeagle 2 to 11 -> 5 to 9, the mainboard) the second is hopeless in 5 rounds
and costs the time. No measure of the routing itself was found that tells the two cases apart: gates over-full at the
main negotiation's end are 4 to 24 on `level`, 0 to 30 on PocketBeagle, 1200 to 1450 on ulx3s, 73 to 319 on the
mainboard. What it points at is the settle: a negotiation after it gets back what it opened where that is little.

**T9 on one-second boards, the fourth cause: a guard point given to a wire that does not pass it (0090; `Relax.guarded`,
`GUARD_ONWARD`, on; `-Dwe.t9.guardOnward=false` the old way).** PCBWorld's boards with violations after the first
drawing, variant 0 listed with `Probe8` (in `build/eval-2026-11-17/t9/`): 0090 has 6, all of one wire: /DS_3 drawn
through both pads of solder jumper SJ5 and across four traces. Its route is sound (`Probe9`: round SJ5's left and
bottom, up the channel between SJ5 and the pad next door, ending on that pad's left edge); the pull before the guard
discs draws it right (`-Dwe.t9.discs`, a print since removed), the pull with them winds it 300 degrees round
(92.969, -86.974), radius 1.353: the point where /DS_1 leaves SJ5-2 through its top edge. `guarded` gives a wire, at
each vertex it has a disc at, the points near that vertex where foreign wires leave the pad, each put before or after
the vertex by its turn round the pad's centre. /DS_3 has a disc at SJ5's top right corner (the gate there, two wires
between) and ends on the next pad just below it; the point on SJ5's top lies "after" the corner, so it stood in the
row of left discs between the corner and the wire's own end window, a place the wire's way never comes to, and the
string went round it. **Now such a point is given only where the wire's next disc on that side (the one before, for a
point before the vertex) lies on the point's side of the vertex too, seen from the pad's centre.** 0090: 6 -> 0 in
variant 0, 12 -> 0 over the four variants. PCBWorld (`pw/d19-guard`): 106 as before, the same three fails, violations
after the first drawing 60 -> 48 (only 0090 changes). PocketBeagle (`pbt/f-d19guard`): 46 / 35 / 42 per variant, as
before. Kin of T9's "a route winding round its own end via" and "J1603-78 -> J1603-84 drawn through the pad between
them" on the mainboard; not checked there yet.
Seen and left: 0071, a 2 mm trace passing a pad 2.166 to 2.175 mm from the end of another 2 mm trace on it where
2.201 is asked (the end's own width against its pad's; the repair mends it); 0056, 0088, 0316, 0174, 0072 spacing or
clearance 3 to 20 % short, one to three a variant.
