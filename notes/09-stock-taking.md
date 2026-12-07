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

**The fifth cause, found, not solved: an end "no wider than its pad" that is wider (0071; `-Dwe.endsLeast`, off;
`Router.endWidth`).** 0071: every trace 2 mm (the one class), pad D1-2 1.9 mm, least width by the rules 0.2 mm. `ends`
makes six end areas and says "4 nets end no wider than the pads they end on", but `endWidth` does not go under the
board's own trace width (`max(traceWidth, minWidth)`), here 2 mm: the areas change nothing, +9V's end stands 0.05 mm
out of D1-2 on each side, and the 2 mm trace passing D1-2 at its clearance from the pad is drawn 0.026 to 0.035 mm
too near that end (4 violations after the first drawing; `Probe11` lists the pads and the end areas). With the
switch the bound is the board's least width: 0071 4 -> 0, routed 16 / 16, clean. **PCBWorld with it
(`pw/d20-least`): the first-drawing violations 48 -> 39, but 0203 loses 2 connections** (105 of 109; PocketBeagle
the same, 46 / 35 / 42). 0203: a QFN with pads of 0.254 mm at 0.5 mm, traces 0.2794, VDD and GND 0.508; twelve nets'
ends go from 0.2794 to 0.25, and VDD's U1-13 is no longer reached in any variant ("3 gaps too narrow for its trace
with nothing in it", the first inside the QFN's ring 0.34 mm from U1-13, room 1.17 where the trace needs 1.48: its
full 0.508 mm, as if the gap were not in its end area); not the bridges (the same with `-Dwe.bridge=false`). Why a
narrower end shuts that way is not found. Until it is, the switch stays off; and the report's line is wrong where
the end keeps the board's width.

**Found the same night (2026-12-01, 22:00): a gate near an area's edge is counted for the narrow base while the
copper at its ends is grown for the wide one (`-Dwe.grownBase`, off; `PlanarMap.vBase`, `Locals.View.capacity`,
`Relax.beside`).** `Probe12` (the gates round a pad with room, load and the place's base): without `endsLeast` VDD
reaches U1-13 from a via just outside the QFN's corner; with it that via is never laid, and every gate round the QFN
has 0.06 less room though no copper moved (e729: the same two vertices, 3.379 -> 3.317; the channel above the top row
2.052 -> 1.990, one trace where two went). The cause is in how a place is read. An area's rules hold "surely" within
its shape shrunk by the reach (clearance + 0.02 + trace width, 0.5 mm here) and "maybe" within its shape grown by it.
A fixed item is grown for `baseWidthNear`, the WIDEST base of the places near it (so for the board's base wherever
it is only maybe inside); a gate's room is `(width + here) / pitch` with `here` from the place's `baseWidth`, the
NARROWEST base the gate's place may have (so the area's, wherever it is maybe inside); the drawing keeps a wire off
a vertex by its width less that same narrowest base. Each is careful by itself; together, in the band of twice the
reach round every area's edge, a gate is counted, and drawn, the difference of the two bases too narrow: here
0.0294 mm of 0.478, 6 % of a trace. Before `endsLeast` no end was narrower than the board's base on a board without
rule areas, so nothing showed there.

First as an approximation (`-Dwe.capNear`, `baseWidthNear` of the gate's own place, capacity only; `pw/d21-*`):
0203 with `endsLeast` 36 / 36, PCBWorld 106 with 39 first-drawing violations (48 without `endsLeast`), the switch
alone no board changed; the mainboard's `level` subset over three seeds 39 open against 40 (`draw/runs/d22-*`: 13 /
14 / 12 against 16 / 13 / 11): nothing, but `level` is not at U1's edge. The clearance has no such difference on
the mainboard (`baseClearanceNear` equals `baseClearance` at every gate). **Then exactly:** `Inflate.here` notes
each part it grows with the base it grows it for (`Inflate.Bases`), the map reads that once per vertex
(`PlanarMap.vBase`; NaN at the board's edge and at via sites, which keep the place's base), a gate's capacity takes
`here` from the mean of its two ends' bases, and `Relax.beside` keeps a wire off a vertex by its width less that
vertex's base. With the switch off the SES is the same (0203); with it and `endsLeast` 0203 routes 36 / 36 clean.
**On the mainboard's map** (a count at the first variant's start, scratch `Router` with `-Dprobe.capStat`): of
42 224 gates on F.Cu 1456 get more room and none less, 129 take one more wire, 50 of those were shut (room under 1);
on B.Cu 1359 of 29 906, 248 and 120. The shut ones are gaps between balls at the edge of U1's field (0.083 mm over
a whole base trace, counted 0.952: the balls there are grown for 0.165 or 0.2 mm, the place may be the field's 0.1).
Not yet run: a subset at U1 (`t1/union.nets`), the perturbed bench, the mainboard.

### The night of 2026-12-01 to 02: the day's defaults on the mainboard and the perturbed bench

Jar `night2/we-n.jar` (4f0a8de: `bridge.merged`, `endsAlways`, `viaWideEnd`, `neckShut`, `guardOnward`, `repLegal=try`
on). Controls: `mainboard-p10..p12` and `build/perturb/Z-p1` (the morning of 2026-12-01: `padArcs`, margin 0.001).

| Mainboard, `--heat 8` | open per variant | KiCad open | routed | time |
|---|---|---|---|---|
| `p10` (control, seed 0) | 278 | 21 | 1229 | |
| `g0` (seed 0) | 280 | 27 | 1215 / 1243 | 2:19 |
| `p11` (control, seed 1) | 324 | 35 | 1215 | |
| `g1` (seed 1) | 248 | 23 | 1218 / 1243 | 2:17 |

Per variant against the control: seed 0 fewer in 3 and more in 5 of 8, seed 1 fewer in 7 and the same in 1. No
clearance error; KiCad's errors are the skew ones and, in g1, one `starved_thermal` (J2-1 on GND at (195, 159): one
spoke where the zone asks two; g1 has vias 1.36 and 2.1 mm to the pad's left, g0 one 1.6 mm off, p11 none within
2.5 mm: T23). The routed total is 1243 where it was 1252: the bridged pairs are no connections any more.

The perturbed bench (`build/perturb/Z2-def`, 81 runs, 35 min at 7 jobs) against `Z-p1`, in open connections
(`Perturb --compare` counts routed, and the totals fell by the bridged pairs: ulx3s 620 -> 588, km11g-big 399 -> 396):
ulx3s 384 open in every run -> 383 to 385; km11g-big 9 open summed over the nine runs -> 10 (more in 2 runs, fewer in
2); blinkSP1 one run of nine with 1 open in both; the other six boards complete in all runs of both. Vias: ALU 4 -> 6,
km11g-small 219 -> 230 (median), RAM Selector Tree 72 -> 63. No violation in any run. **The day's defaults are
neutral on the bench and not worse on the mainboard (two seeds; the third, `g2`, running).**

**The small boards left with first-drawing violations (2026-12-02, `pw/d23-grown`, per variant):** 0056 [3, 3, 0, 2],
0066 [0, 0, 0, 4], 0071 [4, 0, 0, 5] (`endsLeast` mends it), 0072 [1, 0, 0, 0], 0088 [2, 0, 3, 1], 0144 [0, 6, 0, 0],
0174 [1, 0, 0, 1], 0260 [0, 2, 1, 3], 0288 [0, 2, 0, 0], 0316 [2, 0, 2, 0]. Variant 0's are single spacings 4 to
10 % short (0088: +5V / GND 0.499 and 0.532 where 0.551; 0316: GND / +5V 0.415 where 0.458; 0174: 0.487 where
0.5165; 0072: a clearance 0.366 where 0.382). 0174 looked at (`Probe9`, wires 27 and 21): a 0.381 mm trace leaves
its pad through the pad's corner chamfer and a base trace rounds the vertex at that chamfer's end on its way up the
0.548 mm channel beside the pad; the gate they share is 0.838 wide and needs 0.5165, so there is room, with the
base trace against the far wall. The kind of 0056: a wire and the point where its neighbour leaves a pad (T9).
**A remainder of `grownBase`, not built:** a via site keeps foreign traces off by the board's base
(`Sites.keepOff`: `rules.baseWidth() / 2`), while a gate at it is counted, and a wire past it drawn, for the
place's base: inside a necked area each via end is (b0 - b(p)) / 2 too careful (0.0175 mm in U1's field at 0.165,
0.05 where pairs neck to 0.1). Giving a site's vertices the board's base as their `vBase` would mend it.

**`grownBase` alone on the mainboard subset at U1 (`t1/union.nets`, heat 4, `draw/runs/d23-base|d23-grown/union-sN`;
per variant: open after the negotiation / settled / finished):**

| Seed | Base: settled | Base: finished | Base: violations at the first drawing | `grownBase`: settled | finished | violations |
|---|---|---|---|---|---|---|
| 0 | 28 | 47 | 385 | 29 | 26 | 294 |
| 1 (the first four variants: the fix completes in the first heat, variant 3, so its second is not raced; the base completes in variant 7) | 18 | 16 | 132 | 17 | 14 | 84 |
| 2 | 33 | 34 | 298 | 22 | 24 | 274 |
| sum | 79 | 97 | 815 | 68 | 64 | 652 |

Seed 0: the settle ends alike, the first drawing breaks a quarter fewer rules, and the repair then loses 0 where it
lost 19 (fewer open at the end in 5 variants of 8, more in 2); the kept result 1 open against 3; 61 min against 68.
**Over the three seeds: 64 open per variant at the end against 97, a fifth fewer rule breaks at the first drawing
(652 against 815); every seed fewer.** The kept result: 1 against 3, 0 against 0, and seed 2's 2 against 3.

**T23, what stands in the spoke (`mainboard-g1`):** KiCad's message is for layer GND, "zone min spoke count 2;
actual 1". Three signal vias stand in a row on the pad's own height to its left: BUS_5V_PRESENT at 1.363 mm,
JTAG_TDO at 2.100, JTAG_TMS at 3.000 (y 158.65 to 159.04, the pad at 159.00). The pads of J2 above and below take
the spokes that way, so the pad has a left and a right spoke, and the nearest via's antipad on the plane joins the
pad's thermal gap and cuts the left one. `g0` has one via 1.598 mm off at 37 degrees (between two spokes: no
error), `p11` none within 2.7 mm. A rule that would prevent it: no via of another net in the strip of a plane
pad's spoke, spoke width + twice the via's antipad wide, as far out as the pad's thermal gap + the antipad
reaches; it needs the zone's thermal gap and spoke width from the `.kicad_pcb` (the DSN has neither). Not built.

**The via-site remainder built (`-Dwe.grownSites`, off, with `grownBase` only; `PlanarMap.siteBase`,
`Sites.register`):** a via site's three vertices carry the board's base as their `vBase`, so a gate at a via and a
wire drawn past it count the half base trace the via's keep-off already holds.

**The third seed of the defaults, and `endsLeast` + `grownBase` on seed 0 (`night2/step3.out`):**

| Run | Per variant | KiCad open | Routed | Time |
|---|---|---|---|---|
| `p12` (control, seed 2) | 275 | 27 | 1224 | |
| `g2` (defaults, seed 2) | 260 | 20 | 1222 / 1243 | 2:24 |
| `p10` (control, seed 0) | 278 | 21 | 1229 | |
| `g0` (defaults, seed 0) | 280 | 27 | 1215 / 1243 | 2:19 |
| `lg0` (`endsLeast` + `grownBase`, seed 0) | 260 | 19 | 1223 / 1243 | 2:33 |

g2 against p12: fewer in 4 variants, more in 4. lg0 against p10: fewer in 5, more in 3; against g0 (the same code
but for the two switches): [40, 18, 38, 38, 29, 32, 28, 37] against [46, 34, 38, 26, 31, 31, 31, 43], fewer in 5,
more in 2. KiCad's errors in both: the
nine skew ones only. **The day's defaults over three seeds: 263 per variant (280 / 248 / 260) against 292 (278 /
324 / 275), KiCad 23.3 open (27 / 23 / 20) against 27.7 (21 / 35 / 27): not worse, leaning better.**

`grownSites` on PCBWorld (`pw/d24-lgsites`, with `endsLeast` + `grownBase`): all 109 sessions byte-identical to
`d23-leastgrown` (no board there has a via in a necked area); the mainboard subsets are its test.

**The perturbed bench with `endsLeast` + `grownBase` (`build/perturb/Z2-lg`, 2 jobs beside a mainboard pair, 7059 s):
all 81 sessions byte-identical to `Z2-def`.** None of the nine bench boards has a pad narrower than the board's
trace width under a wide trace, nor a gate in the band round an area's edge where the bases differ. So the two
switches are judged by PCBWorld (0071 and 0203, 39 first-drawing violations against 48), the U1 subset and the
mainboard.

**`endsLeast` + `grownBase` on the mainboard, three seeds (`mainboard-lg0..lg2`, `night2/step3.out`, `step4.out`)
against the defaults (`g0..g2`, the same code but for the two switches):**

| Seed | Defaults: per variant | KiCad open | `lg`: per variant | KiCad open | `lg` fewer / more of 8 variants |
|---|---|---|---|---|---|
| 0 | 280 | 27 | 260 | 19 | 5 / 2 |
| 1 | 248 | 23 | 240 | 23 | 4 / 3 |
| 2 | 260 | 20 | 303 | 30 | 3 / 5 |
| mean | 263 | 23.3 | 268 | 24.0 | 12 / 10 of 24 |

The same within the noise; no clearance error (KiCad's errors: 8 or 9 skew ones). By stage, summed over the
variants (open after the negotiation, after the settle, the first drawing's violations, open at the end):

| Run | Negotiated | Settled | First drawing's violations | Finished |
|---|---|---|---|---|
| `g0` / `lg0` | 472 / 468 | 225 / 194 | 688 / 705 | 280 / 260 |
| `g1` / `lg1` | 442 / 422 | 187 / 188 | 658 / 766 | 248 / 240 |
| `g2` / `lg2` | 496 / 503 | 240 / 281 | 687 / 891 | 260 / 303 |

**The first drawing breaks more rules with the two switches on (787 against 678 a run, more on every seed)**, where
on the U1 subset `grownBase` alone broke a fifth fewer. Which of the two does it, and where: `gb0..` (`grownBase`
alone) next.

**`grownSites` on the U1 subset (`draw/runs/d24-sites/union-s0..2`, `grownBase` + `grownSites`): worse, out.**

| Seed | `grownBase`: settled / finished / violations | With `grownSites` too |
|---|---|---|
| 0 | 29 / 26 / 294 | 37 / 60 / 272 |
| 1 (first four variants) | 17 / 14 / 84 | 12 / 12 / 311 |
| 2 | 22 / 24 / 274 | 42 / 49 / 229 |
| sum | 68 / 64 / 652 | 91 / 121 / 812 |

Worse than the base's 79 / 97 / 815 at the end as well. Why is not looked at (a guess: the half base trace is
slack the drawing uses round a via, whose three vertices stand a `SITE_RADIUS` from its middle): the switch stays
off, the code is kept for the record.

**A crash found by `mainboard-cw0` (corner cut + `wideNarrow=1`, seed 0; 50 minutes in):** `Exact.local` cut a
trace's shape with a disc by JTS's classic overlay, which threw `TopologyException: found non-noded intersection`
on two sides 0.2 um apart (at (110.8416, -91.7525)), and the exception ended the whole run. **Fixed:** the robust
overlay where the classic one throws (as `Locals.parts`), and the whole shape where that fails too. Nothing else
changes: six bench boards byte-identical between `night2/we-n.jar` (4f0a8de) and `night2/we-n2.jar` (the tree with
the fix, every switch off): blinkSP1, Micromouse2026PCB, Word of RAM, omnibone-bareboard, ALU, km11g-small. The
`cw` runs use `we-n2.jar`. Not the corner cut's fault as such (any drawing can meet such a shape), but the first
time in some forty mainboard runs.
Some twenty other plain JTS overlay calls remain (`Router` 5, `plan.Fanout` 5, `plan.Stitch` 3, `Breakout`,
`Dogbone`, `Inflate`, `Locals` 2 each, `Exits` 1): each could throw the same way; left as they are (the robust
overlay everywhere may move results by a rounding), to be given the same fallback when one does.

**The perturbed bench with `wideNarrow=1` (`build/perturb/Z2-wn`, 2 jobs, 6788 s) against `Z2-def`, summed over the
nine runs of a board:** open the same (km11g-big 10 -> 9, more routed in 4 runs and fewer in 4; blinkSP1 1 -> 1;
ulx3s 3455 -> 3455, byte-alike; the others complete); vias ALU 49 -> 47, RAM Selector Tree 583 -> 653 (+12 %),
km11g-big 2973 -> 3000, km11g-small 2046 -> 2078, blinkSP1 331 -> 331; copper within 1.5 % either way; no
violation in any run. **Neutral in what is routed; its price is vias on the board with the most wide nets.**
(`build/eval-2026-11-17/tools/psum.py A B` sums two sets' JSONs; `Perturb --compare` gives medians.)

**`grownBase` alone on the mainboard (`mainboard-gb0`, seed 0): byte-identical to `lg0`.** So `endsLeast` changes
nothing on the mainboard (no pad there is narrower than the board's trace width under a wider trace), the `lg`
runs are `grownBase`'s own three seeds, and `gb1` (stopped after 2 h 10 of nothing new), `gb2` and `el0` are not
needed. The first drawing's extra violations (787 against 678 a run) are `grownBase`'s.

**The perturbed bench with the corner cut (`build/perturb/Z2-cc`, `we-n2.jar`, 2 jobs, 6489 s) against `Z2-def`,
summed over a board's nine runs:** km11g-big 10 open -> 6 (more routed in 5 runs, fewer in 2); blinkSP1 1 -> 1; the
six others complete in every run; vias ALU 49 -> 36, RAM Selector Tree 583 -> 660, km11g-big 2973 -> 2952,
km11g-small 2046 -> 2033, blinkSP1 331 -> 321; copper within 2 %; no violation. **But five of ulx3s's nine runs
ended in a `StackOverflowError` in the triangulation** (base, h0.95, h1.05, g1.425, g1.575).

**The cause (`t18/ProbeCdt.java`, a scratch `Triangulate` that bisects the rings):** a round pad's grown outline is
a 16-gon whose corners lie on one circle, the mirrored ones exactly so. Beside it another shape's corner, which
the cut took back out of the pad's outline (uncut the two overlapped and were one obstacle), now stands 7 um
outside one of the 16-gon's sides. That side is then no Delaunay edge; Tinfour forces it in, and restoring the
Delaunay property in the cavity behind it (`recursiveRestoreDelaunay`: flip while the in-circle test is positive)
it meets four corners exactly on one circle, where rounding decides the test, both ways, for ever. No setting of
its tolerances helps (1e-6 to 10 tried), nor the rings' order. The 16 corners with that one vertex reproduce it.
**Fixed (`Triangulate.cdt`):** where the exact vertices do not end (the stack overflow, caught), the same
triangulation of the vertices moved by up to 1e-7 mm, each by its index; the map keeps the exact vertices. Nothing
changes where it ended before. ulx3s base with the corner cut: 204 / 588, measured OK, as the four runs that ran.
Test: `TriangulationTest.aRoundOutlineWithAVertexJustOutsideASideEnds`. Jar `night2/we-n3.jar`; ulx3s's nine runs
of `Z2-cc` run again with it. Not the corner cut's fault as such: any shape a few micrometres off a round pad's
outline does it; the cut makes such gaps where shapes overlapped.
ulx3s again with `we-n3.jar` (`build/perturb/Z2-cc-ulx3s.log`): all nine runs end, 204 or 205 of 588 routed
(3453 open summed against the defaults' 3455), vias 1360 against 1378, copper +3.2 %, no violation. **So the
corner cut on the perturbed bench: no board worse, km11g-big better (6 open against 10), once the triangulation
ends.**

**The perturbed bench with `--fast` (`build/perturb/Z2-fast`, `--fast --portfolio 2`, 2 jobs, 4093 s) against
`Z2-def`, summed over a board's nine runs:**

| Board | Open: default -> `--fast` | Runs with fewer routed | Median time: default -> `--fast` (s) |
|---|---|---|---|
| ALU, Micromouse2026PCB, Word of RAM, omnibone-bareboard, RAM Selector Tree | 0 -> 0 | 0 | 29 -> 25, 5.3 -> 4.1, 5.5 -> 4.0, 4.0 -> 3.1, 384 -> 335 |
| blinkSP1 | 1 -> 11 | 7 of 9 | 14.9 -> 9.2 |
| km11g-small | 0 -> 4 | 3 of 9 | 93 -> 84 |
| km11g-big | 10 -> 33 | 8 of 9 (1 more) | 838 -> 369 |
| ulx3s | 3455 -> 3459 | 3 of 9 | 128 -> 66 |

No violation in any run. So `--fast` halves the time of the two boards that take longest and leaves a few
connections open on three boards that the full router completes or nearly completes (km11g-small no longer complete
in 3 runs of 9, blinkSP1 in 7): what the switch says it does. (The times are of 2 jobs beside two mainboard runs,
`Z2-def`'s of 7 jobs alone.)

**The corner cut + `wideNarrow=1` on the mainboard (`mainboard-cw0`, `-cw1`, `we-n2.jar`; `night2/step5c.out`,
`step6b.out`) against the defaults on the same seeds:**

| Seed | Defaults: per variant | KiCad open | `cw`: per variant | KiCad open | `cw` fewer / more of 8 | Time |
|---|---|---|---|---|---|---|
| 0 | 280 | 27 | 256 | 24 | 6 / 2 | 2:22 |
| 1 | 248 | 23 | 287 | 25 | 3 / 5 | 2:22 |
| 2 | 260 | 20 | 262 | 28 | 4 / 4 | 1:54 (alone) |
| mean | 263 | 23.3 | 268 | 25.7 | 13 / 11 of 24 | |

By stage (negotiated / settled / first drawing's violations / finished): `g0` 472 / 225 / 688 / 280, `cw0` 445 /
227 / 771 / 256; `g1` 442 / 187 / 658 / 248, `cw1` 459 / 232 / 659 / 287. KiCad's errors: the nine skew ones.
Seed 2 (`cw2`, `we-n3.jar`, `night2/step7a.out`, ended 13:34): `g2` 496 / 240 / 687 / 260, `cw2` 432 / 218 / 592 /
262; KiCad's errors again the nine skew ones, no clearance error, our own check OK. **Over three seeds the corner
cut with `wideNarrow=1` is the same as the defaults within the noise (268 against 263 per variant, KiCad 25.7
against 23.3 open): not worse, no gain.**

**Full test run on the tree (2026-12-02, 11:51): 268 tests, all passing** (with `grownBase`, `grownSites`,
`endsLeast` off, the two fallbacks in).

**Where the mainboard's first drawing breaks rules (`mainboard-dg2`: the defaults, seed 2, `-Dwe.stopAt=drawn
-Dwe.t1.kinds=true -Dwe.t1.split=true -Dwe.t1.splitList=3000`, 75 min; `tools/diag.py RUN [RUN2]`):** the
diagnostics change nothing (settled 240, 687 violations, as `g2`). Of the 683 listed over the eight variants (34
to 151 a variant): **640 are not at U1** (3 inside its ball field, 40 at its rim; U1's box 139.5 to 160.5 by -158.5
to -137.5), 524 on F.Cu and 159 on B.Cu. By the room check: 487 have room (the drawing's fault), 86 none, 69 are
at a trace's own exit from its pad, 41 in a closed piece. By partner: trace to trace 452, trace to pad 156, at a
via 170. Pads named most: J1603 23, U10 15, U1601 11, U301 11, R21 8, U1 8.

**The same with `grownBase` (`mainboard-dlg2`, `we-lg.jar`; `diag.py dg2 dlg2`, `tools/cell.py RUN X0 X1 Y0 Y1
[LAYER] [N]`):** as `lg2` (settled 281, 891 violations; 887 listed).

| | Defaults (`dg2`) | `grownBase` (`dlg2`) |
|---|---|---|
| Listed | 683 | 887 |
| U1's field and rim | 43 | 21 |
| Elsewhere | 640 | 866 |
| ... of them in the 20 x 10 mm box at the top of J1603 (x 100 to 120, y -90 to -80, F.Cu) | 53 | 172 |
| ... of them anywhere else | 587 | 694 |
| Verdict room / no room | 487 / 86 | 631 / 141 |
| Trace to trace | 452 | 652 |
| Crossings | 56 | 132 |

At U1's rim, where the fix opens the gaps between the balls, the drawing breaks half as many rules. **119 of the
204 more are in one place: the top of J1603 (the module's connector, pins 1 to 12 at x 108.5 and 111.5, y -83 to
-85), which is the rule area NECK_M1_ETH (x 106.6 to 113.3, y -82.0 to -86.8: the Ethernet pairs' neck-down to
0.1 mm).** Up to eight traces pass the gate across the 2.08 mm channel between the connector's two rows (capacity
5.68) and come out at the area's upper edge (taken to be the four pairs, J1603-3 to -12, by the place; the
listing names wires by number and they were not traced back to nets). The defaults break rules there too, in the
same variant (variant 2: 48 with 7 traces through the channel's gate, against 126 with 8 and `grownBase`; variant
4 goes that way too with `grownBase`, 40 against 3); the verdict is "room" in 46 of 53 and 139 of 172, the
shortfalls up to 0.201 mm (two 0.1 mm traces drawn on top of each other). So the place is a fault of the drawing
that the defaults have as well (J1603 is the pad named most in both lists), and the fix sends one more trace
through it. (A guess, not looked at: at the area's edge the traces widen from 0.1 to 0.2 mm, and a gate there
counted for the copper's wider base takes eight traces that fit only at the neck width.) The rest of the
difference is scattered both ways (cells with 0 against 32 and 27, and 41 against 8, 25 against 0).

**J1603's nets alone (`t1/j1603.nets`: the 36 nets of 2 to 12 pins with a pin on it; `draw/run.sh we-n3.jar j-base
| j-grown ... t1/j1603.nets 2 8`, stopped after the first drawing, 105 s):** 48 of 49 routed either way, the
first variant's drawing with 13 violations (defaults) and 2 (`grownBase`). So the place does not go wrong by
itself: it needs the other traces of the board round it, and the subset is no test for it.

**The last runs of the window (13:37 to 15:55, `night2/step8.out`, `we-n.jar` = 4f0a8de; all three side by side):
the margin 0.003 and `--fast` on the mainboard.**

| Run | Seed | Per variant | KiCad open (signals / planes) | Against the defaults on the seed | Time |
|---|---|---|---|---|---|
| `mainboard-m30` (`--margin 0.003`) | 0 | 286 | 25 (25 / 0) | `g0` 280, 27; fewer in 2, more in 5 of 8 | 2:12 |
| `mainboard-m31` (`--margin 0.003`) | 1 | 274 | 28 (26 / 2) | `g1` 248, 23; fewer in 2, more in 6 | 2:18 |
| `mainboard-fast0` (`--fast --portfolio 2`) | 0 | 44 + 36 (two variants) | 37 (35 / 2) | `g0`'s first two 46 + 34, its kept one 26, KiCad 27 | 1:30 (`g0` 2:19) |

No clearance error in any (KiCad: skew only; our check OK). The margin 0.003 on the mainboard: 280 against 264 per
variant over two seeds, more open in 11 of 16 variant pairs: no gain there, leaning worse, within the noise
(as `p30..p32` against `p10..p12` on 2026-12-01). `--fast` on the mainboard: its two variants end as the full
run's first two do (80 against 80), so what it loses is the choice among eight (the kept variant has 36 open
against 26; KiCad 37 against 27), and it saves a third of the time, not half: the eight variants run side by
side anyway.

## 2026-12-02, evening: three more defaults, and two things the night's tables got wrong

**Decided (the user, 2026-12-02): `grownBase`, `endsLeast` and `cornerCut` on by default** (`=false` each the old
way); the margin stays 0.001; `wideNarrow` to be discussed. And a principle: "if we make a change that _should_
work better because it is more precise then the results should be better; if not then I think either the change
is wrong or the change exposes another problem. It is better to know what."

**The full test run with the three on: one test failed, `SitesTest.randomOperationsKeepTheInvariants`, and the
fault is the test's.** At its end four gates were over-full. A sleeping via site keeps half a pitch on each of
its spokes (`Sites.asleepKeep`), so a new sleeping site within a pitch of another one, with a wire between the
two, leaves that wire no room: `Sites.create` does not look at that (it refuses only a point too near the
triangle's sides), the router's commit does (it makes the site a via at once and refuses the plan if a gate is
over-full). The test made such sites all along: with the check moved to every operation it fails with the cut off
too, on seed 11 after 1664 operations and on seeds 12 to 16 alike; it passed because at the end no such wire
happened to be left, and with the corner cut the grid board's map, and so the sequence, is another. **The test
now takes such a site away again (4 to 9 of some 270 in a run) and checks for over-full gates after every
operation**; it passes with the cut on and off on seeds 11 and 12, and with the cut off on 13. (Seed 13 with the
cut on ends with one crossing in the drawing of its random wires: seen, not looked at; the test runs seed 11.)
268 tests pass with the three on (`night2/we-d3.jar`).

**RAM Selector Tree's vias: the 13 % more with the corner cut (and 12 % with `wideNarrow=1`) is not shown by the
data; the night's table compared the luckiest set.** The board's kept result is the variant with the fewest vias
of four that complete, and within one run the four differ widely (the first run of `Z2-def`: 62, 95, 62, 132).
Over the perturbed sets on disk, the same nine runs each:

| Set | What | Kept vias, nine runs summed | Vias of every complete variant, mean (sd) |
|---|---|---|---|
| `U-base` = `Y-def-big` | margin 0.01 | 681 | 95.6 (20.6) |
| `Z-p3` | `padArcs`, margin 0.003 | 656 | 87.7 (16.2) |
| `Z-p15` | `padArcs`, margin 0.0015 | 673 | 88.4 (15.2) |
| `Z-p1` | `padArcs`, margin 0.001 | 636 | 85.0 (15.4) |
| `Z2-def` | 4f0a8de's defaults | **583** | 84.1 (19.5) |
| `Z2-cc` | + corner cut | 660 | 88.6 (15.5) |
| `Z2-wn` | + `wideNarrow=1` | 653 | 86.9 (15.8) |

`Z2-def` is the lowest of all; the two switches' sets lie where every other set lies. Over all complete variants
(31 to 36 a set) the cut has 88.6 against 84.1, a difference of one standard error. Run by run (kept, cut less
defaults): 0, +20, -4, -5, -5, +2, +25, +35, +9. So no more than "perhaps 5 % more, not shown". What it does
show: one board, complete either way, with 52 to 132 vias by variant: T2 (vias a trace does not need taken out)
is where that is to be had. `tools/psum.py` sums the kept results only; a set should be compared over all its
variants, as the mainboard is.

**PCBWorld with the three new defaults at both margins (`pw/d30-def`, `d30-defs1`, `d30-m3`, `d30-m3s1`;
`night2/we-d3.jar`, two jobs at a time):**

| Margin | Seed 0 | Seed 1 | Fails (one connection open each, no DRC error) |
|---|---|---|---|
| 0.001 (default) | 107 (97 + 10) | 107 | 0024, 0086 |
| 0.003 | 105 (96 + 9) | 105 | 0024, 0086, 0048, 0203 |

So with the faults of 0034 and 0044 mended the smaller margin routes more, as it should: yesterday morning's
"107 at 0.003 against 105 at 0.001" was those two boards, not the margin. The new baseline for PCBWorld: 107.

**`wideNarrow=1` on top of the three new defaults, PCBWorld (`pw/d30-wn`, `d30-wns1`):** 107 on seeds 0 and 1,
as without it.

## ulx3s: why 92 of its 479 connections stay open at U1 (2026-12-02, evening)

The user's choice of the next thing. The state before (`ulx3s/d4-def`, 2026-12-01): 387 / 479; per variant the
negotiation ends with 37 to 66 open, the settle with 92 to 98, the first drawing has 0 to 9 violations and the end
is 92 to 97: nothing of it is the drawing. All 92 at U1, 85 "no room in a gap".

**The designers' routing (`cap/ulx3s.csv`, from `cap/tracks.py`):** track length F.Cu 3032 mm, In1.Cu 659,
**In2.Cu 3339 (98 nets, 39 mm of it plane nets: their main signal layer, under a GND zone)**, B.Cu 1780; 554 vias,
192 of them inside U1's field, **167 at the middle of four balls (dog-bones), all 0.419 / 0.2**. Ours: 452 pieces
on F.Cu, 353 on B.Cu, 26 and 20 on the inner layers, 318 vias, and **no dog-bone at all**.

**Cause: the part was not taken for an array.** The footprint `BGA-381_pitch0.8mm_dia0.4mm` has, besides its 381
balls, eight thin copper strokes without a net (0.127 x 0.508 mm, pin "X", two to a place) at its four corners,
8.5 mm out. `Dogbone.fields` asks that every pad of the part lies on one lattice, each place once; so U1 was no
field: no dog-bones, no ways out (`Breakout` uses `fields`), no power balls (`Context.powerBalls`). That is also
why "without dog-bones, ways out, ...: the same" on 2026-11-28: there were none to leave out. (`Escape` has its own
test, without the lattice, and worked.)

**Fixed (`Dogbone.withoutMarks`, on; `-Dwe.arrayMarks=false` the old way;
`DogboneTest.cornerMarksWithoutANetDoNotKeepAPartFromBeingAnArray`):** where a part's pads are not one lattice,
its balls are the pads with a net, if those are an array on a lattice, and the pads without a net on a free
place of it; a pad without a net off the lattice is no ball (it stays a pad of the board, kept clear of). A
staggered array, or a pad with a net off the lattice, is no field as before. Probe
(`ulx3s/probe/.../ProbeBones.java`): ulx3s from its KiCad source 0 -> 1 field, **138 of 162 dog-bones**; the bench's
`boards/ulx3s.dsn` 0 -> 1 field (no dog-bone there); the mainboard (225 of 227), PocketBeagle (52 of 54), Glasgow
(144), CPArti (94) unchanged. 269 tests pass. Jar `night2/we-d4.jar`. So of the bench boards only ulx3s changes.

**Which balls get no dog-bone (`ulx3s/probe/.../ProbeMissing.java`):** all 108 signal balls three rings deep or
more get one; the 24 without are plane balls (+1V1's core square and row T, three of +3V3), which are joined to
their plane by a trace as before.

**A second blocker, seen before any run: the hole clearance of 0.25 mm is not the designers' rule, and it shuts
every channel between two dog-bone vias.** `boards-large/ulx3s.kicad_pro` was written by pcbnew when the board
(KiCad 7, with a KiCad 5 `.pro`) was loaded; its `min_hole_clearance` 0.25 is KiCad's default. Our router keeps
it ("the hole clearance, 0.25 mm, kept from vias"): a via's hole 0.1 + 0.25 = 0.35 mm from its middle, where the
via's pad and clearance ask 0.2095 + 0.127 = 0.3365; two vias in neighbouring gaps (0.8 mm apart) leave 0.1 mm
for a 0.127 mm trace. The designers' board, measured (`cap/ulx3s.csv`): at 96 of the 192 vias under U1 (and 95
of the 354 elsewhere) another net's trace passes with its edge 0.2365 mm from the hole, that is at exactly 0.127
from the via's pad (on In2.Cu 44, B.Cu 29, In1.Cu 19, F.Cu 4 of those at U1). So the reference breaks the 0.25
at 191 vias. **And without it the channel is exact: 0.419 + 0.127 + 2 x 0.127 = 0.800, the pitch: no slack at
all, so any margin shuts it (T18).** A scratch copy with the hole clearance set through pcbnew to 0.2:
`ulx3s/hc/` (`.kicad_pcb`, `.kicad_pro`, the same DSN). To run: the board as it is and the copy, each at margin
0.001 and 0.

**Decided (the user, 2026-12-02): `boards-large/ulx3s.kicad_pro` says hole clearance 0.2** (set through pcbnew at
21:20; the `.kicad_pcb` byte-identical after the save, the one value changed in the `.kicad_pro`). Of the runs
`ulx3s/d40-*` only `d40-m1s0` (started 20:57) read the 0.25; every earlier ulx3s run did too.

**The first run with the array fix (`ulx3s/d40-m1s0`, `we-d4.jar`, hole clearance still 0.25, seed 0, 30 min):
425 / 464 routed, 39 open** (was 387 / 479, 92 open; the connections are counted from the dog-bones' vias now);
KiCad's own count 55 open of 831 (its errors are the board's own as before: the closed solder jumpers and the
like).

**The channel between two neighbouring dog-bone vias in our map (`cap/src2/.../ViaChannel.java BOARD.dsn --margin M`:
builds the maps with the dog-bones laid and looks for a gate between each two vias 0.8 mm apart; 326 pairs):**

| Margin | F.Cu: pairs with a gate that takes a trace | In2.Cu | B.Cu |
|---|---|---|---|
| 0.001 (default) | 0 | 0 | 0 |
| 0 | 0 | 0 | 0 |
| -0.0005 | 326 (capacity 1.004) | 326 | 313 |
| -0.001 | 326 | 326 | 314 |

So the map is exact, and at the rule itself the channel has no width: the two grown vias touch. Half a micrometre
under the rule opens every one for exactly one trace. The designers use these channels (a trace at exactly 0.127
from a via's pad at 191 vias). This is T18 in its plainest form: where the room equals the rule a trace is legal,
and the map says shut. (`CapCheck` cannot see it: it counts gates a designer's trace crosses, and a shut channel
has none; with our copper laid it reports In2.Cu 0 of 2657 gates over capacity at margin 0.001.) `CapCheck` with
the dog-bones laid also says: 143 of our dog-bone pads stand within 0.5 mm of a designers' via of the same net:
we put the vias where they did.

## The night of 2026-12-02 to 03 (runs only; jars `night2/we-d3.jar` = the three new defaults, `we-d4.jar` = + the array fix = 93496f2)

Started 21:31 on the user's word. Per variant = open connections summed over the eight variants.

### ulx3s with the array fix: the hole clearance and the margin change nothing, the channel does

All from the KiCad source, `ulx3s/u.sh`, `we-d4.jar`. "KiCad open" is KiCad's own count of 831 connections with
the zones filled; its clearance errors at the default margin (20 to 28) are the board's own closed solder jumpers
(a net-less copper polygon over two pads: RP1 to RP3, D9, D51) and our traces that end on those pads.

| Run | Margin | Hole clearance | Seed | Routed | KiCad open | Time |
|---|---|---|---|---|---|---|
| `d40-m1s0` | 0.001 | 0.25 | 0 | 425 / 464 | 55 in 39 nets | 0:30 |
| `d41-m1s0` | 0.001 | 0.2 | 0 | 423 / 463 | 50 in 38 nets | 0:49 |
| `d40-m1s1` | 0.001 | 0.2 | 1 | 424 / 463 | 52 in 36 nets | 0:40 |
| `d40-m3s0` | 0.003 | 0.2 | 0 | 427 / 464 | 48 in 37 nets | 0:34 |
| `d40-m3s1` | 0.003 | 0.2 | 1 | 426 / 464 | 56 in 38 nets | 0:51 |
| `d40-m1s2` | 0.001 | 0.2 | 2 | 423 / 463 | 55 in 40 nets | 0:36 |
| `d40-m3s2` | 0.003 | 0.2 | 2 | 427 / 464 | 49 in 36 nets | 0:40 |
| `d41-n05s0` | -0.0005 | 0.2 | 0 | **461 / 462** | 27 in 5 nets | 1:05 |
| `d41-n05s1` | -0.0005 | 0.2 | 1 | **461 / 462** | 29 in 5 nets | 0:59 |
| `d41-n05s2` | -0.0005 | 0.2 | 2 | **462 / 462** | 34 in 4 nets | 0:31 |
| `d41-n05xs0` | -0.0005, `-Dwe.exact=true` | 0.2 | 0 | 461 / 462 | 27 in 5 nets | 1:05 |

- **The hole clearance alone gains nothing** (423 against 425 on seed 0): as foreseen, the channel between two
  dog-bone vias is then exactly the rule, and the margin shuts it.
- **0.003 against 0.001 over three seeds: 427 / 426 / 427 against 423 / 424 / 423 routed, KiCad 48 / 56 / 49
  against 50 / 52 / 55 open.** Three or four more connections at 0.003 on every seed, by the router's count; by
  KiCad's count the same within the spread. Small, but the same way each time: at the larger margin the first
  search is kept off some too-narrow way, most likely (a guess). With the channel shut either way this says
  nothing yet about the margin once the channel is open.
- **With the channels open (margin half a micrometre under the rule) every signal routes: 461, 461 and 462 of
  462.** This run is a diagnostic, not a result: its copper is drawn against a rule 0.5 um too small. It says that
  the exact channel is what keeps ulx3s's signals open, and nothing else of weight.
- **What KiCad still counts open there is power:** +3V3 16 to 21 pieces, 2V5_3V3 3 to 5, +1V1 1, GND 7 in one
  run (balls of U1 each alone), and one signal in two of the runs (/flash/FLASH_nHOLD U1-W1, FPDI_CEC U1-A18).
  The four are the board's plane nets ("4 nets have a copper plane and are not routed as traces"), which the
  router takes as joined by their plane; KiCad's fill leaves them in pieces. At the default margin they are in
  pieces too, less so (+3V3 9 to 12, 2V5_3V3 2 to 3 of the 50 to 55 open): more traces routed, more pieces. A
  guess at the cause, not looked at: our traces on the layers that carry these nets' copper (we route 59 to 72
  connections on In1.Cu) cut the fill apart. The next thing on this board after the channel.
- **How far under the rule the diagnostic's copper is (KiCad's clearance errors, `clr.py` on `kicad/drc.json`):**
  499 in each of the three runs (the same number three times: probably a cap of the report; a guess), 404 with
  `exact`. Of `d41-n05s2`'s 499: 116 at most 0.5 um short, 346 between 0.5 and 1 um, 25 up to 2 um, 12 at the solder
  jumpers. So the drawing itself adds up to about half a micrometre to the half the margin took. **Nine in ten
  are not at U1** (36 of 488 in U1's field in `s2`, 39 of 484 in `s0`): wherever traces lie packed they lie at
  rule + margin, so a negative margin puts the whole board under the rule, not the channels only. `exact` does
  not mend it: it measures against rule + margin as everything else does.
- **The time:** 31 to 65 min with the channels open against 30 to 51 with them shut: no slower for routing 37 more.

**Are other boards' via channels exact too? No** (`ViaChannel` with `-Dpitch=P`, default margin, the inner and
bottom layers; on the top layer the probe's test for "a gate between the two vias" does not fit the stubs there):

| Board | Ball pitch | Pairs of neighbouring dog-bone vias | With room for a trace | Capacity of the gate between |
|---|---|---|---|---|
| ulx3s | 0.8 | 326 | 0 | shut (1.004 at margin -0.0005) |
| Glasgow | 0.8 | 178 | 178 | 1.30 (1.11 on F.Cu) |
| CPArti | 1.0 | 148 | 148 (140 on B.Cu) | 1.13 to 1.16 |
| mainboard | 1.0 | 240 | 240 (206 on B.Cu) | 1.12 to 1.22 |
| PocketBeagle | 1.27 | 174 | 174 | 1.57 |

A capacity of 1 is exactly one trace. So of the five BGA boards only ulx3s is designed with no slack in this
channel; the others have 11 % of a pitch or more. T18's other cases stay the small ones (PCBWorld 0024, 0049 to
0051, 0100).

### ulx3s after the channel: our traces cut the +3V3 plane (found the same night)

The board's stackup: GND is poured on F.Cu, In2.Cu and B.Cu; **In1.Cu carries the power: one +3V3 pour over the
whole board, and smaller pours of +1V1, +2V5 and 2V5_3V3.** KiCad calls both inner layers "signal", so the DSN
does too, and the router routes on In1.Cu as on any layer, while it counts every +3V3 pad as joined by its plane.
Trace length per layer (the designers' board through pcbnew; ours from the router's own lines in each run's
JSON. **Corrected 2026-12-03:** the first table had our figures from pcbnew too, 4672 / 1546 / 1742 / 5545 and
4491 / 2684 / 2579 / 5804, which counted every teardrop's fan of tracks as trace: up to twice too long):

| | F.Cu | In1.Cu | In2.Cu | B.Cu | Nets on In1.Cu | +3V3 fill, pieces |
|---|---|---|---|---|---|---|
| The designers | 3032 mm | **659 mm** | 3339 | 1781 | 27, the longest +5V, +2V5, +3V3, 2V5_3V3: power | 3 |
| Ours, default margin (`d41-m1s0`) | 2605 | 1123 | 1198 | 1839 | 44, signals | 11 |
| Ours, channels open (`d41-n05s2`) | 2423 | **1811** | 1916 | 2009 | 64, signals | **27** |

So the designers keep In1.Cu for power and take a few traces over it; we put as much there as on In2.Cu (where
they route most of theirs), and
a trace that crosses the pour from edge to edge, or runs between two rows of vias, cuts it (which traces do
the cutting was not listed). KiCad's open count of the channels-open runs (27 to 34) is nearly all this. (The zone's least width is 0.126 mm, a hair
under the 0.127 mm left between two dog-bone vias' clearances: the plane itself passes those channels only
because the designers set it so. Exactness again.) GND does not suffer: it lies on three layers.

**A diagnostic (`ulx3s/d42-pl-*`, `ulx3s/u2.sh DSNDIR JAR NAME ...`):** a scratch copy of the board
(`ulx3s/pl1/`) whose DSN declares In1.Cu a power layer, so that no trace is routed there; seed 0.

| Run | Margin | Routed | On In2.Cu | KiCad open | +3V3 fill, pieces | GND fill, pieces (F / In2 / B) | GND vias |
|---|---|---|---|---|---|---|---|
| The designers' board | | | | **0** | 3 | 20 / 34 / 51 | 144 |
| `d41-n05s0` (traces on In1.Cu) | -0.0005 | 461 / 462 | 59 | 27 (+3V3 16, GND 6, 2V5_3V3 3, +1V1 1, 1 signal) | 21 | 40 / 42 / 76 | 180 |
| `d42-pl-n05s0` (none on In1.Cu) | -0.0005 | **462 / 462** | 112 | 23 (**GND 22**, 2V5_3V3 1) | **3** | 59 / 68 / 86 | 180 |
| `d42-pl-n05s1` (the same, seed 1) | -0.0005 | 458 / 462 | | 21 (**GND 15**, 4 signals, 2V5_3V3 1, +3V3 1) | 3 | 54 / 62 / 83 | 180 |
| `d42-pl-n05s2` (the same, seed 2) | -0.0005 | 458 / 462 | | 22 (**GND 17**, 4 signals, 2V5_3V3 1) | 3 | 47 / 68 / 88 | 180 |
| `d42-pl-m1s0` (none on In1.Cu) | 0.001 | 419 / 463 | 75 | 50 (38 signals, +2V5 4, GND 4, +3V3 3, 2V5_3V3 1) | | | |

- **The signals fit on three layers** once the channels are open (462 of 462 in 58 min), and the +3V3 plane is
  then as whole as the designers' (3 pieces).
- **Then GND is what is in pieces:** it has no layer of its own, only pours on the three layers we route on, and
  with every signal on those its fill is in 59 / 68 / 86 pieces against the designers' 20 / 34 / 51; 22 groups of
  GND pads are joined to nothing (four balls of U1 among them). The designers have the pours cut up too and join
  them with 144 GND vias; we set 180 GND vias (one a pad, before routing) and never look whether the pieces a pad
  ends up on are joined.
- So after the channel the fault is one thing in two shapes: **the router counts a pad of a plane net as joined
  once it has its via (or lies in the pour), and routes other nets' traces through that pour without seeing that
  they cut it.** On a board whose planes have layers of their own (the mainboard, CPArti, Glasgow, PocketBeagle's
  DigitalGND) this cannot happen; on ulx3s every plane shares its layer with traces. New Todo item T24.
- At the default margin keeping In1.Cu free costs four signals (419 against 423): the channel is the blocker
  there, not the layer.
- **Seeds 1 and 2 (1:57 and 1:45, twice seed 0's time): 458 of 462 each,** four signals open (the router's
  count and KiCad's agree), +3V3 whole again, GND in 16 and 18 groups. So on three layers the signals do not
  always all fit, and the picture of GND is the same on every seed.

**What the unjoined GND pads are (`tools/grp.py BOARD NET`: KiCad's connectivity with the
fill as saved, per group its pads, the vias and tracks joined to it).** GND has 246 pads and 180 vias.

| Run | Groups | The large ones (pads) | Groups of 2 to 7 pads | Single pads |
|---|---|---|---|---|
| `d42-pl-n05s0` | 23 | 133, 56, 19 | 8 | 12: eight balls of U1, U2-46, SD1-GM4, C22-2, LCD1-1 |
| `d42-pl-n05s1` | 16 | 180, 41 | 5 | 9: seven balls of U1, GPDI1-11, GPDI1-17 |
| `d42-pl-n05s2` | 18 | 103, 82, 28, 13 | 2 | 12: nine balls of U1, U2-6, C53-2, LCD1-1 |

- **Every unjoined group but one has a via** (a single pad: one dog-bone or pad stub, one via; the one without
  is LCD1-1, a through-hole pad). No GND via is joined to no pad. So "a plane pad is joined once it has its via"
  is exactly the count that fails here: the via ends in a piece of the pour that reaches nothing else.
- **The same balls of U1 are cut off on every seed:** G4, C19 and H19 alone on all three; J2, M2 and D4 cut off
  on all three (on seed 0 J2 and M2 joined to each other only, D4 to B7 only); B14 and V16 alone on two. Their
  dog-bone vias end where the pour on In2.Cu and B.Cu reaches nothing else (shut in by the vias and traces round
  them, at a guess: not looked at ball by ball).
- **The board itself falls into two to four large parts** (133 / 56 / 19; 180 / 41; 103 / 82 / 28 / 13 pads):
  the three pours cut into regions by our traces, with no via pair where a piece of one layer lies over a piece
  of another.
- **What the designers do at the same balls (their board, `tools/ball.py BOARD REF PAD...`):** G4, C19, H19 and M2 have
  the same dog-bone to the same via and nothing more: there their pour reaches the via. **J2 and B14 they join by
  GND traces drawn from the via on B.Cu (2.5 + 4.5 mm) and on In2.Cu (2.2 mm, to a second via):** where the pour
  does not reach, GND is routed as a trace. For T24 that is the simple general form: count the plane net's
  groups as KiCad does (fill pieces, vias, pads), and what is in more than one group is an ordinary connection
  of that net to route, by a trace or a via between two pieces.

### The perturbed bench with today's defaults (`build/perturb/Z3-def`, `we-d4.jar`): the corner-cut set again

**All 81 sessions of `Z3-def` are byte-identical to `Z2-cc`'s** (the corner cut alone, judged on 2026-12-02): on
the nine bench boards `grownBase` and `endsLeast` change nothing (as `Z2-lg` showed) and the array fix changes
nothing either (the bench's ulx3s becomes a field, without a dog-bone, and routes the same). So the bench with
the three defaults is what the cut's table said. **Over all variants, not only the kept results
(`tools/pall.py SET...`; complete = nothing open, no violation):**

| Board | `Z2-def`: variants complete / run, open over all | `Z3-def` | Vias of the complete variants (mean +- s.e.) |
|---|---|---|---|
| ALU | 36 / 36, 0 | 36 / 36, 0 | 8.0 +- 0.4 -> 6.9 +- 0.4 |
| Micromouse2026PCB | 36 / 36, 0 | 36 / 36, 0 | 0.5 -> 0.4 |
| RAM Selector Tree | 35 / 36, 2 | 34 / 36, 3 | 84.1 +- 3.3 -> 88.6 +- 2.7 |
| Word of RAM | 36 / 36, 0 | 36 / 36, 0 | 0.0 -> 0.1 |
| blinkSP1 | 12 / 44, 69 | 11 / 52, 82 | 37.0 +- 1.0 -> 35.9 +- 1.3 |
| km11g-big | 3 / 64, 334 | 6 / 68, 301 | 343 +- 6 -> 334 +- 7 |
| km11g-small | 29 / 36, 10 | 23 / 36, 13 | 169.0 +- 2.7 -> 162.8 +- 2.4 |
| omnibone-bareboard | 36 / 36, 0 | 36 / 36, 0 | 13.0 -> 13.0 |
| ulx3s (the bench's DSN) | 0 / 72, 9814 | 0 / 72, 9769 | - |

Read over all variants: km11g-big better (a tenth fewer open, twice the complete variants), km11g-small a little
worse in its variants (6 fewer complete of 36) though every kept result is complete, the rest the same. RAM
Selector Tree's vias 84 -> 89 is one and a half standard errors: not shown, as said on 2026-12-02.

### The mainboard with the three new defaults (`mainboard-d30..d32`, `we-d3.jar`, `night2/mb4.sh`: heat 4, 8 GB)

| Seed | New defaults (`d3x`): per variant, KiCad open | Control (`g`): per variant, KiCad open | Variant pairs fewer / more |
|---|---|---|---|
| 0 | 251, 25 (24 signals, 1 plane) | 280, 27 | 6 / 2 |
| 1 | 248, 25 (24 signals, 1 plane) | 248, 23 | 3 / 4 (1 the same) |
| 2 | 258, 27 (27 signals) | 260, 20 | 4 / 3 (1 the same) |
| Mean | **252**, 25.7 | **263**, 23.3 | 13 / 9 of 24 (2 the same) |

Routed 1217, 1217 and 1214 of 1243 (the controls 1218 and 1222 on seeds 1 and 2); KiCad's DRC from the routing
only `skew_out_of_range` (9); our check OK (smallest gap 0.1500 at rule 0.15). Seeds 0 and 1 took 3:43 and 3:26,
seed 2 3:17 (heat 4 under 8 GB).

**Read over the three seeds: not worse, and no gain that stands out of the noise.** The sum over the variants
leans better (252 against 263; one run moves by about 25), the kept result as KiCad counts it leans worse (25.7
against 23.3 open; the kept result is the best of eight and moves more). What does hold on every seed is the
first drawing, below. The stages, summed over the eight variants (`tools/stages.py RUN...`:
open after the negotiation, open once settled, rule violations in the first drawing, open at the end):

| Run | Negotiated | Settled | First drawing, violations | Finished |
|---|---|---|---|---|
| `g0` (control, seed 0) | 472 | 225 | 688 | 280 |
| `d30` (new defaults) | 445 | 198 | **612** | 251 |
| `g1` (control, seed 1) | 442 | 187 | 658 | 248 |
| `d31` (new defaults) | 515 | 195 | **585** | 248 |
| `g2` (control, seed 2) | 496 | 240 | 687 | 260 |
| `d32` (new defaults) | 457 | 207 | **668** | 258 |
| Mean, control | 470 | 217 | 678 | 263 |
| Mean, new defaults | 472 | 200 | **622** | 252 |

The first drawing breaks fewer rules on each seed (76, 73 and 19 fewer; 8 % over the three), where `grownBase`
alone broke more on each (787 against 678 a run, 2026-12-02), and the corner cut with `wideNarrow=1` broke more
on seed 0 too (`cw0` 771, below). Why the three together break fewer is not explained (no run has the corner
cut alone on the mainboard). The settled state has fewer open on two seeds of three (200 against 217).

For comparison on seed 0 (2026-12-02): `lg0` (`grownBase` + `endsLeast`) 468 / 194 / 705 / 260, `cw0` (the corner
cut + `wideNarrow=1`) 445 / 227 / 771 / 256, `p10` 455 / 208 / 811 / 278.

### PocketBeagle with today's defaults, with and without `wideNarrow=1` (`pbt/f-d40`, `f-d40wn`, `we-d4.jar`)

| Seed | Defaults: per variant, KiCad open | With `-Dwe.wideNarrow=1` |
|---|---|---|
| 0 | 40, 8 | 40, 8 |
| 1 | 35, 8 | 35, 8 |
| 2 | 40, 6 | 40, 6 |

The same variant for variant: `wideNarrow=1` changes nothing on this board. With the three new defaults the
board is at 115 open per variant over three seeds (was 123 on 2026-12-01, `f-d23lg`), 187 routed, KiCad 6 to 8
open of 296. So of everything measured `wideNarrow=1` changes: PCBWorld 0044 before the corner cut (routed
without it since), nothing on PCBWorld with the cut, nothing on PocketBeagle, nothing routed more or less on the
perturbed bench, the mainboard (with the cut, `cw0..cw2`) within the noise.

### CPArti's first run ended in a crash: a layer name with parentheses (`cparti-d40`; fixed, `we-d5.jar`)

CPArti's inner layers are named `In1(GND).Cu` and `In2(VCC).Cu` (KiCad lets the user rename a layer). The DSN
quotes them; **our session file wrote them bare in the via padstack's shapes**, so the parentheses opened a
list: after 66 minutes of routing the run's own check ended in `NumberFormatException: not a number: a list`
(`Check.readSession`), no JSON was written, and KiCad could not import the session either. No other board in
`boards/` or `boards-large/` has such a name, so it never showed. **Fixed in the tree (`Ses.layerName`; no
switch):** a layer's name is written bare as before, and quoted where it holds a parenthesis, a quote or white
space. `IoTest.aLayerNameWithParentheses`; 270 tests pass; blinkSP1 and ALU byte-identical with `we-d4.jar`
and `we-d5.jar`. CPArti runs again as `cparti-d50` (`night2/brd-d50.out`).

### CPArti routed in full for the first time (`cparti-d50`, `cparti-d60`; seed 0, heat 4, 8 GB, 54 to 56 min)

| Run | Routed | Per variant (8) | KiCad open (of 1097) | KiCad's errors |
|---|---|---|---|---|
| The designers' board (a scratch copy, zones refilled) | | | 0 | `hole_clearance` 4, `skew_out_of_range` 13, `starved_thermal` 4 |
| `cparti-d50` (`we-d5.jar`) | 428 / 488 | 499 | 77 in 56 nets | **`items_not_allowed` 15**, `hole_clearance` 4, skew 67, `starved_thermal` 51 |
| `cparti-d60` (`we-d6.jar`: + the area fix below) | 424 / 488 | 471 | 79 in 59 nets | `hole_clearance` 4, skew 68, `starved_thermal` 49 |

- **`items_not_allowed`: 15 of our tracks on B.Cu ran through the area under the crystal Y1 that forbids tracks**
  (SPIs_SCK, SPIs_MISO, SPIs_MOSI, SPIs_~{CS}, BTN2). KiCad 10 writes a rule area that forbids tracks and not vias
  as `wire_keepout` in the DSN (one that forbids vias only as `via_keepout`, both as `keepout`), and **the reader
  did not read `wire_keepout` at all**; our own check did not know the area either. CPArti has four: one on B.Cu,
  three on the plane layers (one of them a third of the board on `In2(VCC).Cu`). No other board in `boards/`,
  `boards-large/` or PCBWorld has one. **Fixed in the tree (`Dsn.readDsn`, `Board.traceKeepouts`,
  `Board.planeTraceKeepouts`; no switch):** on a layer traces are routed on such an area is a keepout, which
  keeps vias out of it too (more than it asks: the exact form, vias passing, needs a kind of obstacle the via
  code does not have: T25); on a power-plane layer, where no trace is routed, it is kept apart and only becomes
  an obstacle with `--route-power-layers`. The log says "4 areas forbid traces and not vias: 1 taken as a keepout
  (vias kept out of it too), 3 on power-plane layers, where no trace is routed, left out".
  `IoTest.wireKeepoutsAreRead`; 271 tests pass; blinkSP1, ALU and km11g-small byte-identical with `we-d4.jar` and
  `we-d6.jar` (`night2/id5/`). With it the error is gone (`cparti-d60`).
- **No clearance error from KiCad, but our own check says "VIOLATIONS"** (smallest gap trace to trace 0.1005,
  "rule 0.127"): the classes SRAM and 50_ohm_narrow have a clearance of 0.1, less than the default class's
  0.127, and `io.Check` counts only what a class asks beyond the default (`Math.max(0.0, classWant - cl)`), so a
  pair of SRAM traces is held to 0.127. The check's fault, not the routing's: added to T22.
- **`starved_thermal` 49 against the designers' 4:** pads of GND (37), GNDA (2) and +5V (2) and eight
  through-hole pads, 48 of the 49 in the pours on F.Cu, whose spokes our traces take (KiCad: "zone min spoke count 2; actual 1"). The pours on the routed layers again
  (T24), and T23 on a board where it is common.
- `hole_clearance` 4 is the board's own (J1's pads against J1's own holes; the designers' board has the same 4).
- 8 pads cannot be reached (the net ties NT1 to NT4, by design).
- Its via channels are open (capacity 1.13 to 1.16, measured earlier this night); what is open is spread over
  the board (59 nets), not a single cause. Not looked into further.

### Glasgow with today's defaults (`glasgow-d40`, `we-d4.jar`; seed 0, heat 4, 8 GB, 5:23)

| Run | Routed | Per variant | KiCad open (of 1959) | KiCad's errors |
|---|---|---|---|---|
| The designers' board (a scratch copy, zones refilled) | | | 0 | `hole_clearance` 1, `starved_thermal` 18 |
| `night/glasgow-E` (2026-11-22, the tree of that night; heat 8, 16 GB, 3:07) | 1282 / 1336 | four variants: 54, 56, 59, 58 (mean 57) | 54 | `hole_clearance` 1, `starved_thermal` 85 |
| `glasgow-d40` (93496f2) | **1300 / 1330** | eight variants: 34, 39, 44, 47, 36, 47, 37, 30 (mean 39) | **31 in 27 nets** | `hole_clearance` 1, `starved_thermal` 90 |

- One run each, eleven days of changes apart, so not a measure of any one change; but **every variant of the new
  run leaves fewer open than every variant of the old** (47 at most against 54 at least), and KiCad's count is
  31 against 54. No clearance error; our check OK (smallest gap 0.1003 at rule 0.1).
- Ways out at U8 88 of 88; dog-bone vias under U8 133 of 163.
- `starved_thermal` 90 against the designers' 18, as on CPArti (T23). `hole_clearance` is the board's own (H5).
- Heat 4 under 8 GB takes 5:23 against 3:07 at heat 8 under 16 GB; 9.5 GB resident at most.

### What the starved thermal reliefs are (T23; `tools/starved.py RUNDIR/kicad BOARD`)

KiCad's `starved_thermal`: a pad in a pour of its own net has fewer spokes to the pour than the zone asks (here
always 1 where 2 are asked). By zone net, layer and pad, and what of the routing lies within 0.6 mm of the pad:

| Board | Errors | Where | Another net's track within 0.6 mm | The pad has its own track (and via) |
|---|---|---|---|---|
| Glasgow, the designers | 18 | all GND surface pads on B.Cu | 17 | 14 |
| Glasgow, ours (`glasgow-d40`) | 90 | 86 GND surface pads on B.Cu, 3 of BOOST_OUT15V, 1 through-hole | 89 | 88 (51 with a via) |
| CPArti, the designers | 4 | | | |
| CPArti, ours (`cparti-d60`) | 49 | 44 GND on F.Cu (8 through-hole), 2 GNDA, 2 +5V, 1 GND on B.Cu | 48 | 41 (39 with a via) |

(**A caution added 2026-12-03, afternoon:** this table read our boards through pcbnew, where each teardrop of
ours is a fan of tracks. "Another net's track within 0.6 mm" may then be a neighbour's teardrop and not a trace
passing; the count of our errors (90, 49) is KiCad's own and stands, the reading of what causes them is not
checked again.)

So it is not T23's guess (a via's antipad on a plane layer): **these are surface pads lying in a pour on a layer
we route on, joined to their net by the router's own stub and via, with another net's trace drawn close past
them through the pour, where a spoke would be.** The pads are connected (KiCad counts them joined); the error
says the pour reaches them by one spoke only. The designers have some too (18, 4). It belongs to T24: the
router does not see the pour on a routed layer, so it does not keep a trace off a pad's spokes. The mainboard's
one case (J2-1, a through-hole pad) was not looked at again.


### Morning report, 2026-12-03

The last run ended 06:35; nothing runs any more. "Per variant" = open connections summed over the eight
variants of a run (the fairer figure); "KiCad open" = KiCad's count for the one result that is kept.

**1. Do the three new defaults (`grownBase`, `endsLeast`, `cornerCut`) hurt the mainboard? No.**

| Seed | New defaults: per variant / KiCad open | Before (`g`): per variant / KiCad open | First drawing, rule violations: new / before |
|---|---|---|---|
| 0 | 251 / 25 | 280 / 27 | 612 / 688 |
| 1 | 248 / 25 | 248 / 23 | 585 / 658 |
| 2 | 258 / 27 | 260 / 20 | 668 / 687 |
| Mean | 252 / 25.7 | 263 / 23.3 | 622 / 678 |

Not worse, and no gain that stands out of the noise (a run moves by about 25 per variant). The first drawing
breaks fewer rules on every seed; with `grownBase` alone it broke more. No clearance error in any run.

**2. What keeps ulx3s's signals open? One thing: the channel between two dog-bone vias is exactly the rule.**

| ulx3s from its KiCad source, seeds 0 / 1 / 2 | Routed | KiCad open |
|---|---|---|
| Default margin 0.001 (hole clearance 0.2, the array fix) | 423 / 424 / 423 of 463 | 50 / 52 / 55 |
| Margin 0.003 | 427 / 426 / 427 | 48 / 56 / 49 |
| Margin -0.0005 (a diagnostic: the channel just open) | **461 / 461 / 462 of 462** | 27 / 29 / 34, nearly all plane nets |

The hole clearance alone gains nothing, the margin three or four connections. With the channel open every
signal routes. The diagnostic is no result (its copper lies up to 1 um under the rule over the whole board): the
real fix is T18, a passage that is exactly the rule counted as one trace. Of the five BGA boards only ulx3s has
such channels (the others have room for 1.12 traces or more).

**3. What is left on ulx3s after that? The planes, which our traces cut (T24).**

| | Signals routed | +3V3 (In1.Cu) | GND (pours on F, In2, B) | KiCad open |
|---|---|---|---|---|
| The designers' board | all | 3 pieces, joined | joined (144 GND vias, GND traces at two balls) | 0 |
| Ours, four layers (channel open) | 461 to 462 of 462 | 21 to 27 pieces | | 27 to 34 |
| Ours, In1.Cu kept for power (seeds 0 / 1 / 2) | 462 / 458 / 458 of 462 | whole | 23 / 16 / 18 unjoined groups | 23 / 21 / 22 |

The router takes a pad of a plane net as joined once it has its via or lies in the pour, and routes other nets
through the pour unseen. On ulx3s every unjoined GND group but one has its via: the via ends in a piece of pour
that reaches nothing. Boards whose planes have layers of their own (the mainboard) are not touched by it.
KiCad's `starved_thermal` errors on CPArti (49 against the designers' 4) and Glasgow (90 against 18) are the
same thing seen at one pad: another net's trace where the pour's spoke would be.

**4. The perturbed bench with the defaults: the corner cut's set again** (`Z3-def` byte-identical to `Z2-cc`
in all 81 sessions). Over all variants: km11g-big better (301 open against 334), km11g-small has fewer complete
variants (23 of 36 against 29; every kept result is complete), the others the same.

**5. `wideNarrow=1`, for the discussion:** nothing changes with it on PocketBeagle (variant for variant the
same), on PCBWorld with the corner cut (107 either way) or in what the perturbed bench routes; the mainboard
within the noise. It did route PCBWorld 0044 before the corner cut, which routes without it now. PocketBeagle
itself: 115 open per variant over three seeds (was 123).

**6. The other two BGA boards with the defaults (one run each, seed 0):**

| Board | Routed | KiCad open | Before | Clearance errors |
|---|---|---|---|---|
| Glasgow | 1300 of 1330 | 31 of 1959 | 54 (2026-11-22) | none |
| CPArti (its first full run) | 424 of 488 | 79 of 1097 | - | none |

**7. Two plain faults found by CPArti and mended in the tree (271 tests pass; blinkSP1, ALU and km11g-small
byte-identical; not committed):** a layer name with parentheses was written bare into the session file (the run
crashed reading it back), and a rule area that forbids tracks and not vias (`wire_keepout`) was not read (15
tracks under the crystal). Not mended: our own check says "VIOLATIONS" on CPArti where KiCad has none (a class
with a clearance under the default's, T22).

**To decide or discuss:**
- T18, the exact channel: it opens ulx3s. The design question: capacity at the rule itself and the margin kept
  for the drawing where there is room. Not started alone, as said.
- T24, planes on routed layers: count a plane's groups as KiCad does and route what is in more than one group as
  an ordinary connection; keep traces off a plane's only layer where they can go elsewhere.
- `wideNarrow`: no measured gain left since the corner cut; leaving it off costs nothing found so far.
- Commit: the two fixes, `boards-large/ulx3s.kicad_pro` (hole clearance 0.2) and the night's notes.

## T18: a passage that is exactly the rule (2026-12-03, `-Dwe.atRule`, off; in the tree, not committed)

Asked by the user after the morning report ("proceed with t18"). Jars in `build/eval-2026-11-17/t18/`
(`we-a1.jar` the map and the drawing, `we-a2.jar` + the check's slack, `we-a3.jar` + the board's edge);
scripts there: `drawn.sh JAR NAME "PROPS"` (ulx3s, two variants, stopped after the first drawing, each
violation listed), `one.sh JAR BOARD "PROPS"` (one PCBWorld board), `pwcmp.py BASE RUN` (two PCBWorld runs
board by board).

### Why an exact passage was shut, and what the switch does

The margin is one number added into every clearance (`Rules.addMargin`), and the map's copper is grown by
clearance + half a trace. Two dog-bone vias of ulx3s leave 0.381 mm, a trace with its two clearances is 0.381:
grown by the rule alone the two shapes touch, grown by the rule and the margin they overlap by 2 um and are one
shape in the map. No gate, so no capacity to count and nothing for the search to cross. Three places decide it,
and the switch changes those three and nothing else (`Rules.atRule`, `mapShift()`, `mapOpen()`):

1. **The map (`Inflate.preprocess`):** the copper, and the board's edge, grown by the rule less a small opening
   (`Rules.OPEN`, 0.5 um, `-Dwe.atRule.open`), not by the rule and the margin. Two items exactly a trace apart are
   then two shapes 1 um apart with a gate between them.
2. **The capacity (`PlanarMap.atRule`):** a gate between two vertices of grown copper is counted with the opening
   taken off again at each end, so a gate that is exactly the rule has the width 0: one trace, as the capacity
   formula has always had it (width / pitch + 1). `PlanarMap.SNAP` covers the map's vertices being
   snapped to a nanometre (10 nm at first; 0.1 um since the routed-via step, below). A gate with a via site or a free vertex at one end is counted with the margin, as
   before (a via's keep-off is not at the rule; below).
3. **The drawing (`Relax.keep`, `marginAt`, `roomOf`):** a wire keeps from a vertex of grown copper the opening
   (that puts it at the rule) and on top of it the margin the vertex has room for: the whole margin where every
   gate that ends at the vertex has room for its wires at rule + margin, else what the tightest of those gates
   can give each of its gaps, down to nothing in a gate that is exactly the rule. One figure for all the wires
   at a vertex, and the spacing between two wires there gets the same figure in place of the whole margin, so
   wires that go round a vertex together stay at least the rule apart.

The clearances themselves are not touched: every check, and all copper the router lays itself (dog-bones, ways
out, plane vias, bridges, via sites), is at rule + margin as before. `Legal` (where a via may stand) takes the
map's shift off its region. **The check's slack (`Drc.slack`):** with the switch a trace may come the whole
margin and 0.1 um (`Drc.GRID`, the session file's resolution) inside rule + margin before the router's own
check objects: what counts is the rule, and a trace in a passage with no slack is where it is to a rounding.
Without the switch the slack is what it was (at the default margin 1 um, which is the margin: the rule itself).

### What went wrong on the way

With the map and the drawing alone (`we-a1.jar`) ulx3s settled with 5 and 4 of 463 open in two variants but its
first drawing had 234 and 190 violations (the diagnostic at margin -0.0005: 49 and 30). 220 of the 234 were
clearances "short" by exactly the margin: a wire in an exact channel stands at the rule to a float's last digit,
and the check's slack was exactly the margin, so half of them fell on the wrong side. And the drawing's own
repair made those worse: for a clearance violation beside a via it holds the wire off the via by the via's
corner radius (radius / cos(pi/16), 4 um more than the circle) plus rule + margin, which in a channel with no
slack pushes the wire 5 um into the via opposite (68 violations of 5 to 6 um in one variant, all in channels).
With the slack as above (`we-a2.jar`) the first drawing has **9 and 5 violations**.

### Measured (the default margin 0.001 throughout)

**ulx3s from its KiCad source, four variants (`ulx3s/u.sh ... --portfolio 4`, 6 GB):**

| Run | Seed | Routed | Open per variant | KiCad's clearance errors | Our check | Time |
|---|---|---|---|---|---|---|
| `ulx3s/t18-a2-p4` | 0 | **461 / 463** | 5, 2, 3, 3 | 22, all the board's solder jumpers | OK, smallest gap 0.1270 | 15:04 |
| `ulx3s/t18-a3-p4s1` | 1 | **463 / 463** | 2, 0, 0, 2 | 21, all the jumpers | OK, 0.1270 | 10:18 |
| `ulx3s/t18-a3-p4s2` | 2 | **463 / 463** | 2, 0, 3, 0 | 28, all the jumpers | OK, 0.1270 | 7:35 |
| last night, the defaults (`d41-m1s0`, `d40-m1s1`, `-s2`; 8 variants) | 0 / 1 / 2 | 423 / 424 / 423 | 39 to 47 | 20 to 28, the jumpers | OK | 36 to 49 min |
| last night, margin -0.0005 (`d41-n05s*`; 8 variants) | 0 / 1 / 2 | 461 / 461 / 462 of 462 | | 499 a run | | 31 to 65 min |

So the signals of ulx3s route in full at the normal margin, with no clearance error of ours by KiCad's count,
in a quarter of the time the shut board took to leave 40 open (four variants against eight, so the times are
not like for like). KiCad still counts 31 to 38 open: the plane nets cut by our traces (T24), as in the
diagnostic. One `shorting_items` more than before in two of the runs: a trace ending on a pad under RP1's
net-less jumper polygon, the same family as the jumper clearance errors.

**PCBWorld (`pw/t18-a2`, `t18-a2s1`, `t18-a3-o01` against `pw/d30-def`, `d30-defs1`): 107 of 109 either way,
no DRC error, about 5 % more time; not the same boards.**

| Run | Clean | 0024 | 0054 | 0086 | 0099 |
|---|---|---|---|---|---|
| The defaults, seeds 0 and 1 | 107, 107 | 8 / 9 | 15 / 15 | 12 / 13 | 18 / 18 |
| The switch, opening 0.5 um, seeds 0 and 1 | 107, 107 | **9 / 9** | 14 / 15 | 11 / 13 | 18 / 18 |
| The switch, opening 0.1 um, seed 0 | 107 | **9 / 9** | 15 / 15 | 12 / 13 | 17 / 18 |

- **0024 routes in full for the first time, in every run with the switch** (the board whose ways out have 7 um
  to spare; its ground ring, thought to be the last obstacle, was not).
- **The losses move with the size of the opening** (0054 routes in full at 0.1 um and at 1 um and not at 0.5;
  0086 loses its connection at a plain `--margin 0` without the switch as well; 0099 loses one at 0.1 um only).
  All three say the same: "its way has room, but the via it needs does not fit (no room beside the via)", and
  in each the negotiation already ends worse than without the switch in every variant (0054: 1 open or 1 gate
  over-full where it had none; 0099: 20 gates over-full). The switch gives no gate between two pieces of
  copper less room than it had (a slanted gate could lose up to a micrometre; not looked for), so a routing
  that fitted before still fits: **the search does not find it.** That is T21's finding again (each of these
  small boards is open at some margins and not at others) and T17's (the via-site cases). Not explained
  further: which gate or which choice of the first search turns each of the three is not found.

**Six bench boards, one run each with the switch off and on (`t18/bench/`):** blinkSP1, ALU, Micromouse2026PCB,
Word of RAM, omnibone-bareboard and km11g-small all complete and clean either way (km11g-small 233 vias against
223, 61 s against 49; blinkSP1 36 against 31). Switch off: blinkSP1, ALU and km11g-small byte-identical to
`we-d6.jar`. 272 tests pass (new: `RouterTest.aGapThatIsExactlyTheRuleTakesATrace`: two bars 0.6 mm apart, a
0.2 mm trace with 0.2 clearance: shut without the switch, routed with it, no violation, 0.2 from either bar).
**Not run: the perturbed bench and the mainboard** (long runs, to be agreed).

### What it does not do yet

- **A gate with two or more wires is not counted at the rule.** The pitch a second wire is counted with still
  has the margin in it, so n wires need (n - 1) margins more than the rule asks. Safe (never too many), and
  the drawing gives the margin up there already; to be exact the capacity and the wires' weights must both be
  counted with the pitch at the rule (`PlanarMap.pitch`, `Context` weight, `Locals.View.capacity`).
- **A passage between a routed via and copper, or between two routed vias, is at rule + margin as before**
  (`Sites.keepOff`, `Room`): ulx3s's channels are between dog-bone vias, which are fixed copper in the map.
  A routed via's keep-off also counts the via as the 16-sided polygon it is checked as, by its corner radius
  (radius / cos(pi/16): 4.1 um more than the circle for a 0.419 mm via), in every direction. **The two
  connections ulx3s leaves open on seed 0 are of this kind** (FPDI_D0- at U1-B16 and SDRAM_nRAS at U1-R20: a gap
  on F.Cu between a way out and a routed via of another net, "too narrow for its trace with nothing in it").
  The next step if this is wanted: a routed via kept off, and checked, as its circle (`Drc.check` has the
  `circles` way for the exact check already), then its passages at the rule as copper's are.
- **The drawing's repair still holds a wire off a via by the via's corner radius** (4 um more than its circle):
  in an exact channel a real violation cannot be mended by it.
- The router's own check accepts 0.1 um under the rule with the switch. KiCad's own DRC lets 0.5 um pass
  (its `m_DRCEpsilon`, from memory of its source, not checked here); in the three ulx3s runs it reports none of ours.

### The routed via at the rule (2026-12-03, the next step as agreed; `t18/we-b1.jar`, `we-b2.jar`)

A routed via kept three things more from a passing trace than the rule asks, and each alone shuts a passage
that is exactly the rule:

| What was in a routed via's keep-off (`Sites.keepOff`) | For a 0.419 mm via | With the switch |
|---|---|---|
| The via counted as the 16-sided polygon it was checked as, by its corner radius, in every direction | 4.1 um | the circle's radius; the router's check measures a round pad or via as its circle (`Drc.check`, as its exact check and `io.Check` did already, and KiCad does) |
| The radius of the via's hole in the map, since a gate ends on a vertex of the hole and not at the via's middle | 2 um | not counted in a gate's capacity (`Sites.atRule`: the vertex is never further from the gate's other end than the middle is) nor drawn (`Relax.keep`: the wire is held from the middle) |
| The margin | 1 um | given up where the gate has no room for it, as at copper (`Relax.marginAt` now takes gates that end on an active via; `PlanarMap.atRule`) |

Also with the switch: the drawing's repair holds a wire off a via by the circle's radius, not the corner's
(`Relax.realize`); and **a gate between two pieces of grown copper that is narrower than the opening is a wall**
(`PlanarMap.build`): it is a passage under the rule, which a map grown by the rule itself would not have
(`t18/src/.../Gates.java` lists a board's gates; none on 0024, 0054, 0086, 0099). **What counts as under the
rule: more than 0.1 um short (`PlanarMap.SNAP`, the resolution a board is read at; `Drc.GRID` is the same for
a drawn trace).** With 10 nm (`we-b2.jar`) four gaps on ulx3s's B.Cu that are 0.1 um short became walls: a
rounding of the board file, not a shortfall. `RouterTest.aGapThatIsExactlyTheRuleTakesATrace` has the three
cases: a gap at the rule and one 0.05 um short take the trace, one 0.5 um short is no gate.
A sleeping via site (a place a via may come) keeps what it kept.

**ulx3s, four variants, the default margin (`ulx3s/t18-b1-p4`, `-p4s1`, `-p4s2`):**

| Seed | Routed | Open per variant | Before the via change | KiCad's clearance errors | Time |
|---|---|---|---|---|---|
| 0 | **463 / 463** | 6, 1, 2, 0 | 461 / 463 (5, 2, 3, 3) | 24, the jumpers | 11:15 |
| 1 | **463 / 463** | 3, 0, 2, 3 | 463 / 463 (2, 0, 0, 2) | 22, the jumpers | 13:38 (two runs and PCBWorld side by side) |
| 2 | **463 / 463** | 5, 1, 0, 0 | 463 / 463 (2, 0, 3, 0) | 32, the jumpers | 12:42 |

The two connections seed 0 left open (a gap between a way out and a routed via) are routed. Over the twelve
variants as many are open as before (23 against 22): the kept result is complete each time, the variants are
not better. KiCad counts 35, 25 and 23 open: the planes (T24).

**With the walls and the 0.1 um tolerance (`we-b3.jar` = the tree; `ulx3s/t18-b3-p4`, `-p4s1`, `-p4s2`): 462,
463 and 462 of 463**, open per variant 6, 1, 1, 5 / 3, 0, 2, 3 / 5, 1, 1, 1 (29 over the twelve variants against
23 and 22), KiCad's clearance errors 22, 21 and 21, all the jumpers; 10 to 15 min. Seed 1 is the same run as
before; on seeds 0 and 2 two variants end otherwise and one connection stays open in the best (seed 0:
/flash/FLASH_nCS at U1-R2, three gaps on F.Cu between routed vias with 11 traces in the way: crowding, not a
passage at the rule). One connection over four variants is inside what a run moves by; with the 10 nm
tolerance (`we-b2.jar`) seed 0 gave the same 462, so the walls or the tolerance make no difference there that
this can show.
**The normal run, eight variants (`ulx3s/t18-b3-p8`, `-p8s2`): 463 of 463 on seeds 0 and 2** in 22:42 and 22:11
(side by side), open per variant 6, 1, 1, 5, 4, 1, 4, 0 and 5, 1, 1, 1, 6, 0, 0, 2, KiCad's clearance errors 19 and 23,
all the jumpers; KiCad counts 26 open each (the planes).

**PCBWorld (`pw/t18-b1`, `t18-b1s1`, and `t18-b2`, `t18-b3` with the later steps): 108 of 109 in all four runs,
no DRC error** (the defaults 107; the best count so far). 0024 and 0054 route in full; 0086 has 2 open where
the defaults leave 1.

**0086: the defaults' 12 of 13 is one side of a threshold that lies at the default margin itself** (looked at
again the same day, `t18/one.sh`, `we-b3.jar`; one run each):

| | Margin 0.0005 | 0.0008 | 0.001 (default) | 0.0012 | 0.0015 | 0.002 | 0.003 |
|---|---|---|---|---|---|---|---|
| No switch | 11 | 11 | **12** | 12 | 12 | 12 | 12 |
| The switch | 11 | 11 | 11 | **12** | 12 | 12 | |

And with the switch at the default margin, by the opening: 0.1 and 0.2 um 12 (with `we-b1.jar`); with the
final jar 0.25 to 0.4 um 11, 10 or 11, 0.45 and 0.7 um 10, 0.5 and 1 um 11, 2 and 5 um 11. So the board routes
10 to 12 of its 13 by any sub-micrometre change, with or without the switch, and without it a margin a fifth
smaller already loses the same connection. What turns it is not found, but the places are named by the runs: a gap
on F.Cu between the two keepouts beside U1 that is "too narrow for its trace with nothing in it" (a 0.635 mm
trace; at the default margin and no switch the two keepouts' grown shapes may be one, a guess), a via that must
stand between a GND trace and a keepout, and the trace over the board's edge at L1-1 (the known open; a via's
reach into the channel beside it, T17). None of its gates is under one trace and none is a wall. **So 0086
does not judge the switch;** it is a case for T17 and T21's kind of fault, as it was.

**One board takes six times as long (0316: 41 s against 7):** one of its four variants ends its negotiation
another way and has 37 violations to repair after the first drawing (the defaults have 19 and 16 in two
variants; none of the 37 is at a via). The other 108 boards together take 8 % longer (145 s against 134;
0203 alone 18 s against 10).

**Six bench boards with the switch on, the final jar (`t18/bench/on3`):** all complete and clean. Vias of the
kept result: blinkSP1 40 (31 without the switch), ALU 9 (2), km11g-small 232 (223), the others as without. One
run each and the kept variant only, so no finding; a routed via now takes 7 um less room from what passes it,
and whether that makes the router use more of them is for the perturbed bench to say (over all variants).
Switch off, the final jar: blinkSP1, ALU and km11g-small byte-identical to before. 273 tests pass
(`RouterTest.aRoundPadIsCheckedAsItsCircleAtTheRule` new; the gap test has three gaps now).

## How far our routing is from routing pairs as pairs (2026-12-03; `tools/pairs.py BOARD.kicad_pcb [-v]`)

Asked by the user: "we postponed the differential pairs routing. Are we not running risks with postponing that
while we improve core routing?" The risk named: every count of ours has a pair as two free signals, so boards
with pairs are easier for us than they are; the via, escape and end code is built for single wires; the first
stage's patch (`pairs2/pairs2.patch`, 2026-11-21) is stale. Agreed by the user: the distance is measured now.
Whether pairs become the next phase after T24 is to be decided on the figures.

The tool reads a routed board with pcbnew (ours after the session's import, or the designers'), takes as a pair
two nets that differ in a trailing `_P`/`_N`, `P`/`N` after a digit, or `+`/`-`, and samples each net's tracks
every 0.05 mm. A point is **coupled** when the other net's track is on the same layer with at most 1.5 x the
class's pair gap of copper between them, **together** when within 5 gaps (side by side, not at the gap).
`kicad_check.sh` now prints its summary line for every run.

| Board | Pairs | | Coupled, of the length | Together | Pairs coupled 80 % or more | Length a net, all pairs | Skew, median | Same layers and via count |
|---|---|---|---|---|---|---|---|---|
| ulx3s | 13 | the designers | 44 % | 81 % | 0 | 193 mm | 0.39 mm | 11 |
| | | ours (`ulx3s/t18-b3-p8`) | **5 %** | 42 % | 0 | 179 mm | 0.45 | 10 |
| Glasgow | 29 | the designers | 78 % | 87 % | 22 | 594 mm | 1.32 | 24 |
| | | ours (`glasgow-d40`) | **19 %** | 36 % | 3 | 587 mm | 1.88 | 18 |
| CPArti | 2 | the designers | 77 % | 89 % | 1 | 30 mm | 0.02 | 2 |
| | | ours (`cparti-d60`) | 47 % | 72 % | 0 | 19 mm | 1.65 | 2 |
| mainboard | 9 | ours (`mainboard-d30`) | 10 % | 22 % | 0 | 497 mm | 3.81 | 7 |

- **Our pairs are not pairs:** 5 to 19 % of their length at the gap, by chance, against 44 to 78 % for the
  designers (ulx3s's designers run their short GPDI pairs 0.5 to 1 mm apart: together, not at the gap).
- **Corrected the same afternoon: our pair nets are not longer than the designers'** (ulx3s 179 mm a net against
  193, Glasgow 587 against 594). The first version of this table said "nearly twice as long" (348 and 1138 mm)
  and skews of 1.65 and 8.07 mm: it read our boards through pcbnew, where every teardrop is a fan of tracks of
  the trace's own width, and counted those as trace. The tool now takes a run's JSON (the router's own lines:
  `pairs.py RUN.json tools/names/BOARD.txt BOARD.kicad_pcb`), and `kicad_check.sh` gives it that. The coupled
  share was little touched by it (5 and 14 % before).
- The mainboard's own routing by its designer is not in `boards-large/`, so there is no reference figure for it.

## T24, step one: the plane nets counted as KiCad counts them (2026-12-03; `plan.Planes`, a report only)

The router now says, at the end of every run, what its routing leaves of each plane net that has a pour:
"the plane nets as the routing leaves them, by an estimate of the fill: N connections open", a line a net (its
pads, the groups they fall into, the pads cut off by name, the pieces of its fill per layer), and `planes` in
`DumpRoute`'s JSON. `-Dwe.planes.count=false` leaves it out; it takes 3 to 7 s on the large boards and changes
nothing of the routing.

**How it counts** (from the board as read, with every pour of the net, also the floods the routing does not
count on, and the copper as routed):

1. A pour's fill on a layer = its outline inside the board's edge clearance, less every pad, via, trace and
   piece of fixed copper of another net there, each grown by the clearance the fill keeps from it, less what
   is narrower than the zone's least width (grown and shrunk by half of it, as KiCad does).
2. A pad the zone joins through a thermal relief has the relief's gap cut round it, and a spoke from its middle
   along each direction of its sides wherever the spoke's far end lands in the fill; another net's copper
   across a spoke still cuts it. A via, a stub and a trace of the net are joined solid.
3. A piece of fill joins what of its net touches it; a through-hole pad or via joins what it touches on every
   layer; then the net's pads fall into groups, all but one of them open.

**What had to be right for it to agree with KiCad** (each found by a net that did not agree):

- **The zone's own settings** (`Pour.Fill`, read by `io.Kicad` from the `.kicad_pcb` with the zone a pour was
  read from: `connect_pads` clearance and mode, `min_thickness`, `thermal_gap`, `thermal_bridge_width`). ulx3s's
  GND on B.Cu keeps 0.254 where the nets ask 0.127, its fills have a least width of 0.254, and its pads are
  joined by spokes 0.508 wide across a 0.508 gap: without these the count had GND whole where KiCad has 8 open.
- **A keepout is no copper:** it holds traces and vias off, a fill only if its rule area says so (not in the
  input). Copper of no net (text) and holes do cut.
- **A rule of the board's own goes before the zone's clearance** (`Locals.ruled`): the mainboard's "U1 escape
  area clearance" (0.15 for everything in U1_ESCAPE) holds for a zone and a via there, where the zone itself
  says 0.2. KiCad's fill stands 0.375 from those vias' middles (`tools/zoneclr.py BOARD` measures what clearance
  a fill really keeps); with 0.2 the count cut the "+1V0 core island and strip to L1" at the row of vias at its
  mouth, which KiCad does not.

**Against KiCad's own count of the same routings** (`t24/planes.sh RUNDIR BOARD JAR | python3 t24/cmp.py`: the
count made from a session file by `t24/src/.../PlanesOf.java`, beside `kicad/conn.txt`; open connections of the
plane nets, ours / KiCad's):

| Run | Ours | KiCad | By net |
|---|---|---|---|
| `ulx3s/t18-b3-p8` | 23 | 26 | GND 6 / 8, 2V5_3V3 4 / 4, +3V3 12 / 13, +1V1 1 / 1 |
| `ulx3s/t18-b3-p8s2` | 25 | 26 | GND 7 / 7, 2V5_3V3 4 / 4, +3V3 14 / 15 |
| `ulx3s/t18-b3-p4s1` | 24 | 25 | GND 3 / 3, 2V5_3V3 4 / 4, +3V3 16 / 17, +1V1 1 / 1 |
| `ulx3s/d41-n05s0`, `-s1`, `-s2` | 23, 24, 33 | 26, 28, 34 | GND 5 / 6, 3 / 6, 7 / 7; +3V3 14 / 16, 17 / 18, 20 / 21 |
| `ulx3s/d41-m1s0`, `d40-m1s1` | 11, 15 | 12, 15 | +3V3 9 / 9, 12 / 12; 2V5_3V3 2 / 2, 3 / 3 |
| `ulx3s/d42-pl-n05s0`, `-s1`, `-s2` (In1.Cu a power layer) | 24, 20, 18 | 23, 17, 18 | GND 23 / 22, 19 / 15, 17 / 17 |
| `glasgow-d40` | 4 | 4 | +3V3 3 / 3, -15V 1 / 1 |
| `cparti-d60`, `cparti-d50` | 25, 26 | 25, 26 | every net the same (+3V3 8, +1V8 4 and 3, +1V0 1, +5V 4 and 6, +3.3VA 8) |
| `mainboard-d30`, `-d31`, `-d32`, `-g1` | 1, 1, 0, 0 | 1, 1, 0, 0 | +3V3 1 / 1; +1V0 1 / 1 |

Glasgow, CPArti and the mainboard: the same on every net in seven runs. ulx3s: within one to four connections
in eleven runs, mostly one or two under (a pad or two of GND and one group of +3V3 that KiCad has apart; on
`t18-b3-p8` the pads named cut off are KiCad's own list but for U1-V19/V20 and LCD1-1). What KiCad's fill does
that this does not follow: islands it removes, spokes at other angles, hatching; not looked for further.

**What the count shows that the "KiCad open" figure hid:** it is by net and by pad, in the router, before any
CAD tool runs. On CPArti 25 of the 79 open are plane pads cut off (+3.3VA: none of its 9 pads is joined to
its one pour, on In2(VCC).Cu); on ulx3s all 23 to 35. Step two (to design with the user): route what
is in more than one group as an ordinary connection of the net, and keep other nets' traces off a plane's only
layer where they can go elsewhere.

**A bench board we count as complete is not, by this count:** km11g-small (238 of 238 routed, two layers, GND
poured on both) leaves GND in 11 groups, 10 connections open (J1-AT1, U3-8, RN1-1, RN4-1, RN4-6, C7-2 and
others cut off). No KiCad board of it is at hand to check, and without one every pad counts as joined solid,
so KiCad would count no fewer. The five small bench boards without a plane net on a routed layer are not touched.

Tests: `PlanesTest` (a trace across a pour cuts its pads apart, one that stops halfway does not; a gap narrower
than the least width joins nothing, and the zone's own clearance counts; a pad whose four spokes are cut is cut
off, joined solid it is not).

## T24, step two: a group cut off is a connection to route (2026-12-03; `-Dwe.planes.join`, off; in the tree)

The user: "Commit, then continue as you see fit" (after the proposal: each group beyond the first treated as an
open connection of its net and routed after the signals). Jars `t24/we-j1.jar` to `we-j5.jar` (= the tree).

**How it is built**

- **Joins that wait (`Context.joins`, `reserve`, `activate`, `deactivate`):** for every plane net that has a pour,
  the spanning tree over its pads and vias that a trace may end on (`Router.planeJoins`), as pairs with wire ids
  set aside after the connections' (the pieces of routed connections take the ids after the last connection,
  so a connection cannot simply be added later). None is a connection until it is wanted. The net counts as
  routed (`Board.branchNets`), as a net with a branch to its plane does.
- **The stage (`Router.joinPlanes`, at the end of each variant's routing):** the plane nets are counted
  (`plan.Planes`, which now also says which group each pad and via is in); for each net the waiting joins that
  bridge two groups are made connections, the shortest first, until every group hangs on another; they are
  placed by the last fill (`fillLast`: what fits with nothing else moved, drawn, kept only if the drawing is
  clean); then the count is made again, up to three rounds, since a new trace may cut another net's fill. A
  join that was tried without a place is passed over for another between the same groups; where none is left
  it stays a connection, open: it stands for a group that is cut off.
- **The count of the result** has the joins in it: "488 / 490 connections routed" is 463 signals and 27 joins.
  Each variant does it for itself, so the variant kept is the one with the fewest open, these among them.
  `Router.Kept.joined` carries which joins a kept routing has (`adopt`).

**What it found on the way: the state after `giveBack` is not the one the drawing in hand was made from.**
On km11g-small no join could be kept in three variants of eight: each, drawn alone, "broke a rule: spacing".
The debug check `-Dwe.asDrawn` (draws the state again at six points of `afterDrawn` and compares) showed why:
before the last fill the gates the repair narrowed get their room back (`giveBack`) and nothing is drawn; at the
next drawing trace ends that were held where they were hop round their pads (`Terminals.straighten`), and in
those variants that drawing has one spacing violation which the drawing in hand does not. So the last fill,
which keeps only what is drawn clean, could keep nothing there: for signals as for joins.
**`-Dwe.giveBack.drawn` (off): after the room is given back the board is drawn, and the room stays given back
only if that drawing is clean.** With it the three variants place 9 of 10, 6 of 6 and 8 of 9 joins.
(A second, smaller thing the check shows: right after the repair, drawing the same state again moves 4 traces
in two variants, with no violation: `straighten` is not at rest after one drawing. Not looked at.)

**Measured** (one run each unless seeds are given; `we-j5.jar`):

| Board | Switches | Routed | Plane nets by our count | KiCad open |
|---|---|---|---|---|
| km11g-small (bench) | none | 238 / 238 | GND in 11 groups, 10 open | no KiCad board |
| | join | 240 / 241 | GND joined (the kept variant has 3 joins and one signal open) | |
| | join + giveBack.drawn | 243 / 244 | GND joined (6 joins, one signal open; a variant with every signal routed has 1 join open) | |
| ulx3s, four variants, seed 0 (`ulx3s/t24-j5-p4`) | atRule + join + giveBack.drawn | 488 / 490 (463 signals, 27 joins) | 1 open (2V5_3V3) | **5** (was 26 to 27 with atRule alone): +3V3 2, GND 1, 2V5_3V3 1, one signal |
| ulx3s, seed 1 (`ulx3s/t24-j5-p4s1`) | the same | **488 / 488** (463 signals, 25 joins) | all joined | **1** (was 25): +3V3, J4-2 with C46-1 |
| PCBWorld (`pw/t24-j5`) | the same | 108 of 109 as without | no board of it has a plane net with a pour | |

- **ulx3s is down to 1 and 5 open of 831 by KiCad's count**, in 10 and 13 minutes, no clearance error of ours
  (25 and 27, all the board's jumpers), our check OK. Yesterday morning it was 50.
- **Three of the six that KiCad still counts are pads our count calls joined:** J4-2 and C46-1 of +3V3 (both
  seeds) and LCD1-1 of GND: the estimate's misses, as in step one. The others are the join that found no place
  for its via (2V5_3V3 at C53-1) and the one open signal.
- The joins place well on ulx3s (24 to 36 of them a variant, nearly all in the first round), less well on
  km11g-small (two layers: 3 of 3 to 13 of 14 a variant), where what stops them is the drawing ("broke a rule")
  or no way with room.
- **Not measured: the mainboard, Glasgow, CPArti, the perturbed bench** (the night). On a board whose planes
  have layers of their own the joins are the few pads a row of vias cuts out of a plane.

Tests: `PlanesTest.aGroupCutOffIsJoinedByATrace` (a signal across a pour cuts its two pads apart: without the
switch 2 groups and 1 connection, with it 1 group and 2 connections routed). 277 tests pass. Switches off:
blinkSP1, ALU and km11g-small byte-identical.

### The three pads the count misses on ulx3s are one cause, and it is KiCad's (2026-12-03, afternoon)

J4-2 with C46-1 on +3V3 and LCD1-1 on GND are cut off by KiCad's count and joined by ours, on both seeds of
`ulx3s/t24-j5-p4*`. Our pieces of the +3V3 fill are KiCad's (areas 508.9 / 507.9, 482.0 / 481.6, 435.5 / 436.0;
the piece in question 72.8 / 71.2 mm2, the same bounds). The difference is one pad: **LCD1-2** (+3V3, a
through-hole pad 1.73 x 2.03 mm in a row at 2.54 mm). Our count lays a spoke from it into that piece, which makes
the piece, C46-1's via in it and J4-2 (joined to C46-1 by a join trace) part of the net. **KiCad's fill has the
spokes too, but they stop about 0.2 mm short of the pad** (the fill begins 1.10 mm from the pad's middle along
x and 1.21 along y; at a pad it does join, the fill runs to the hole's edge, 0.51). The same at LCD1-1 (GND) on
F.Cu and In2.Cu. `tools/thermals.py BOARD [-v]` lists, by the pad's kind and shape, which pads lying in a zone
of their net KiCad's fill touches.

- **It is so on the designers' own board, filled by the same KiCad 10:** LCD1-1 and LCD1-2 are not joined by
  the fill there either, and the designers join each by a 0.5 mm track on B.Cu.
- **Why KiCad stops the spokes there is not found.** Not the pad's shape (CPArti's 12, Glasgow's 12 and the
  mainboard's 4 through-hole pads that are longer one way are all joined by their fills, CPArti's through
  thermal reliefs like these); no local clearance and no zone-connection override on LCD1 or its pads; the pad
  keeps its copper on every layer.
- So the count is left as it is: a rule made to fit two pads would be a guess. What it costs: on ulx3s these
  two pads, and what hangs on them, are open in KiCad's count and joined in ours (3 of the 6 KiCad still counts).

## Our trace lengths against the designers', net by net (2026-12-03; `tools/lens.py REF.kicad_pcb RUN.json NAMES.txt [-v]`)

Asked because the pair table seemed to show our nets twice as long; that was the teardrops (above). Measured
properly, from the router's own lines (no teardrops; the dog-bone stubs and ways out, some 0.6 mm a ball, are
not in them either) against the tracks of the designers' boards:

| Board | Nets routed by both | Theirs | Ours | Ours / theirs, all | By net: a quarter under / median / a quarter over / a tenth over | Longer in ours | Shorter |
|---|---|---|---|---|---|---|---|
| ulx3s (`t18-b3-p8`) | 287 | 8810 mm | 7997 mm | **0.91** | 0.87 / 0.95 / 1.00 / 1.24 | 61 nets, by 380 mm | 195 nets, by 1193 mm |
| Glasgow (`glasgow-d40`) | 553 | 11266 mm | 12763 mm | **1.13** | 0.94 / 1.03 / 1.18 / 1.60 | 302 nets, by 2297 mm | 213 nets, by 800 mm |

- **ulx3s: our routing has less trace than the designers'**, net for net (the median net 5 % shorter). Per
  layer, theirs / ours: F.Cu 3032 / 2818, In1.Cu 659 / 1219, In2.Cu 3339 / 1853, B.Cu 1780 / 2107: the same
  copper spread otherwise (twice theirs on the +3V3 plane's layer, little over half on their signal layer).
  The nets with most more: /power/PWREN 160 mm against 115, BTN_F1 75 against 35, SD_D1 71 against 39.
- **Glasgow: 13 % more, and it is a tail:** the median net is 3 % longer, a tenth of the nets are over 1.6 times
  theirs. A fifth of the excess is one net, +3V3 (1012 mm against 492: our branches to its plane), then
  /FPGA_~{RESET} 251 against 123, GND 518 against 422, /SDA 350 against 279. The worst by ratio are short nets
  made long (/FPGA/RAM + LVDS/DQ9 40 mm against 8, /IO Banks/B.Q0 46 against 14, /ADC/SWCLK 79 against 27):
  detours, T2's kind. Not looked at one by one.
- So there is no general habit of long routes; on the harder board there is a tail of detours.

### Glasgow's long ways round, looked at (2026-12-03, afternoon; `tools/detour.py REF RUN.json NAMES OUTDIR [N]`)

24 nets of `glasgow-d40` are at least 1.5 times the designers' length and 15 mm more. The tool lists them with
the pads' spanning-tree length, both routings' layers and vias, and draws each (`t24/detour/*.png`: the
designers' wide and pale, ours thin, by layer). The designers' boards are kept in `build/eval-2026-11-17/ref/`.

| Net | Pads | Tree | The designers | Ours |
|---|---|---|---|---|
| /FPGA/RAM + LVDS/DQ9 | 2 | 7.7 mm | 8.2: F.Cu straight, no via | 40.5: F 6, In3 35, 2 vias |
| /IO Banks/B.Q0 | 2 | 13.9 | 14.2: In3 13 straight under the BGA, 2 vias | 45.9: F 7, In3 32, B 7, 2 vias |
| /FPGA/RAM + LVDS/DQ5 | 2 | 9.5 | 10.5: F.Cu, no via | 33.7: In3 32, 2 vias |
| /ADC/SWCLK | 4 | 19.8 | 27.0: F 12, In3 11, B 4, 2 vias | 78.7: B 72, F 7, 1 via |
| /SCLK | 2 | 22.5 | 23.0: In2 21 straight, 2 vias | 47.6: F 42, B 6, 1 via |
| /NAFE_~{CS} | 2 | 23.7 | 24.2: In2, 2 vias | 49.4: B 43, 2 vias |
| /FPGA_~{RESET} | 6 | 89.7 | 122.5 | 251.3 |

What the pictures show, the same in each of the five looked at (DQ9, B.Q0, SWCLK, SCLK and their tables):
**where the designers go straight, on the layer the pads are on or down to an inner layer with a via at each
end, ours stays where it is and goes round a field of parts (/SCLK: 42 mm on F.Cu round a block of
components, for a 21 mm line on In2), or runs a loop on an inner layer round the end of another trace of ours
that lies across its way (DQ9: 35 mm on In3 between two vias 4 mm apart), or out and back beside itself
(SWCLK on B.Cu).** These are not drawing faults: the wire's way through the map is that long.

**One cause that can be named:** the negotiation prices a via high (a layer is what the connections bid for),
and the pass that puts that right afterwards, `Ripup.replan`, plans a connection again with at most as many
vias as it has, and only connections that have one. /SCLK, with one via, is never offered the two-via line.

**`-Dwe.replan.more=N` (off; `-Dwe.replan.worth=P`, default 30): a connection planned again may take N more
vias, each only where it saves P pitches of trace beyond a via's plain worth; and a connection without a via
that is more than 1.25 times its straight line is planned again too.** One run each (the kept variant; the
key puts vias before length, so this is what the board would get):

| Board | Without | more=2, worth 0 | more=2, worth 10 | more=2, worth 30 |
|---|---|---|---|---|
| ALU: vias, length ratio | 2, 1.156 | 72, 1.062 | 49, 1.074 | 33, 1.088 |
| km11g-small | 223, 1.118 | 232, 1.087 | 231, 1.163 | **220, 1.079** |
| blinkSP1 | 31, 1.372 | 44, 1.370 | 38, 1.498 | 40, 1.317 |
| PocketBeagle, seeds 0 / 1 / 2 (`pbt/f-r2`) | routed 187 / 187 / 187, per variant 40 / 35 / 40, ratio 1.247 / 1.247 / 1.289 | | | 186 / 186 / 188, 42 / 35 / 41, 1.243 / 1.243 / 1.268 |

All complete and clean where they were. At a via's plain worth a board with no need of vias gets dozens (ALU
2 -> 72 for 8 % less copper): hence the worth. At 30 pitches km11g-small is shorter with fewer vias, ALU trades
31 vias for 6 % of its copper, PocketBeagle is the same. **Not measured where it was meant for: Glasgow takes
hours (the night: `glasgow-r0`).** Whether a via for 30 pitches of trace is a good trade is the user's to say
(T2 is about vias a trace does not need; this is the other side of it). Switch off: blinkSP1, ALU and
km11g-small byte-identical.

### T22 done: the session check holds a pair to what KiCad holds it to (2026-12-03, afternoon)

`io.Check` gave every gap "as against the default class's rule" and never let what a pair asks be less than
the default's. Two cases said "VIOLATIONS" on routings KiCad passes:

- **Two nets of a class whose clearance is under the default's** (CPArti: SRAM and 50_ohm_narrow 0.1, default
  0.127; traces drawn 0.1005 apart, as their class allows). Now a pair is held to the larger of its two
  classes' clearances, also where that is less than the default's (the clamps at 0 are gone, in the plain
  check and for vias; the check under local rules had none).
- **A pad with a clearance of its own in its file** (PCBWorld 0054: a solder jumper's pad with 0.05, a trace
  of a class of 0.2 ending on the pad beside it, 0.146 away). KiCad holds foreign copper at such a pad to the
  pad's own figure in place of the classes', also where it is less. `Pad.override` now carries it apart from
  `Pad.clearance` (which has the largest of it, the hole's need and the mask opening, and is what the router
  keeps); the check uses the override, or the hole's or mask's need where that is more. The router itself is
  unchanged: it stays more careful there than it need be.

| Result (`t26/src/.../Measure.java BOARD.dsn SESSION.ses`) | Before | Now |
|---|---|---|
| `cparti-d60` | trace-pad 0.1015, trace-trace 0.1005 at 0.127: VIOLATIONS | 0.1273, 0.1272: OK |
| PCBWorld 0054 | trace-pad 0.1456 at 0.2: VIOLATIONS | 0.2010: OK |
| ulx3s, Glasgow, mainboard | OK | the same figures, OK |

Tests: `ClassClearanceTest.theMeasureHoldsTwoNetsOfASmallerClassToTheirOwnClearance`,
`theMeasureHoldsAPadToItsOwnClearance`.

### The plane joins made stronger (2026-12-03, afternoon; `t26/we-s4.jar`)

Three additions to step two, all under `-Dwe.planes.join`:

- **More joins wait:** beside the spanning tree, each pad and via of the net has a waiting join to its three
  nearest (`Router.JOIN_NEAR`, `-Dwe.planes.joinNear`). The tree often has one join between two groups, and
  where that one found no place or drew badly there was nothing else to try.
- **The rounds go on while there is another to try** (up to six, `-Dwe.planes.joinRounds`): a round that
  placed nothing no longer ends it; a join tried in vain is passed over for another between the same groups.
- **A join with no way is given one** (`Router.joinRescue`, `-Dwe.planes.joinRescue=false` off): `Ripup.rescue`,
  as the settle does for an open connection: what of the router's own is in its way is taken out, the join goes
  in, the others are put back where they fit; kept only if the board then draws clean, fewer are open and
  nothing is open that was not. On km11g-small it is asked 2 to 3 times a variant and kept once in eight.

**km11g-small (with `giveBack.drawn`): 247 of 247 connections, 238 signals and 9 joins, GND joined, clean, in
70 s** (it is complete in the first heat of four; all four variants end with no group cut off, two of them
with every signal routed). Before these three: 243 / 244 with a signal open, and a variant with every signal
routed had a join open. What was stopping the joins there was mostly the drawing ("drawn, broke a rule":
spacing, clearance, a crossing) of the one join the tree had.

**ulx3s with the stronger joins (`ulx3s/t26-s4-p4`, seed 0, four variants, 13:29): 489 of 490 connections, every
plane net joined by our count; KiCad 4 open of 831** (5 before): the one open signal (/flash/FLASH_nCS), and
the three that are KiCad's fill at LCD1 (J4-2 and C46-1 of +3V3, LCD1-1 of GND). The join of 2V5_3V3 that had no
room for its via is placed. No clearance error of ours (26, the jumpers). 279 tests pass; switches off,
blinkSP1, ALU and km11g-small byte-identical.

### The layer rule for planes, tried (2026-12-03, afternoon; `-Dwe.planes.dear=K`, off; `t26/we-d1.jar`)

The joins mend what the traces cut; the rule is to cut less: on a layer that carries the only pour of one or
more plane nets, over half the board, a millimetre of another net's trace counts K in every search
(`PlanarMap.dear`, set by `Router.planeLayers`, used in `Kernel.astar`; the planes poured there are counted at
their plain length). Of our boards only ulx3s has such a layer (In1.Cu: +3V3, 2V5_3V3, +1V1;
`t26/src/.../DearLayers.java BOARD.dsn` lists them): Glasgow's and CPArti's planes are on power layers or do
not cover half a routed one.

ulx3s, four variants, with `atRule`, the joins and `giveBack.drawn` (`t26/sum.py RUN...`; the length per layer
from the run's own lines; "cut off" = the groups counted before the joins, summed over the four variants):

| Seed | | Routed (signals open) | On In1.Cu | On In2.Cu | Cut off before the joins | +3V3 fill, pieces | KiCad open | Time |
|---|---|---|---|---|---|---|---|---|
| 0 | without | 489 / 490 (1) | 1592 mm | 1598 | 115 | 73 | 4 | 13:29 |
| | K = 2 | 483 / 483 (0) | 1113 | 2082 | 78 | 58 | 2 | 15:09 |
| | K = 4 | 479 / 479 (0) | 534 | 2780 | 77 | 25 | 4 | 17:39 |
| 1 | without | 488 / 488 (0) | 1657 | 1609 | 111 | 85 | 1 | 10:53 |
| | K = 2 | 493 / 493 (0) | 1427 | 2221 | 104 | 53 | 3 | 26:45 |
| 2 | without | 495 / 496 (1) | 1823 | 1703 | 111 | 74 | 3 | 15:41 |
| | K = 2 | 485 / 488 (3) | 993 | 2248 | 100 | 34 | 6 | 27:48 |

- **It does what it says:** a third less trace on the plane's layer at K = 2 (two thirds less at 4; the
  designers have 659 mm there), the +3V3 fill in fewer pieces (48 against 77 on average), fewer groups cut
  off before the joins (282 against 337 over the twelve variants).
- **The end is no better:** KiCad's open count 2 / 3 / 6 against 4 / 1 / 3, the signals open 0 / 0 / 3 against
  1 / 0 / 1, and seeds 1 and 2 took 27 min against 11 and 16 (the test suite ran beside them for seven of those
  minutes). The traces kept off In1.Cu go to In2.Cu, which carries a GND pour, and what KiCad counts open with
  the rule is mostly GND (2 a run: pads our count calls joined). With the joins in place the cuts in +3V3
  were mended already; the rule moves the cutting to another plane and takes a layer's worth of room from
  the signals.
- **So: not a gain at K = 2 over three seeds of four variants; the switch stays off.** Still to see in the
  night with the normal eight variants (`ulx3s/t26-k-p8s*`).

Test: `RouterTest.aPlanesOnlyLayerIsDearForOtherNets`.

## Investigations, late afternoon of 2026-12-03 (no code changed)

Tools made for them (all in `build/eval-2026-11-17/`): `tools/look.py RUN.json PADS.txt OUT.png X0 Y0 X1 Y1 [LAYER]
[x,y ...]` (a window of a routed board to scale: pads, traces at their widths with wire ids, vias, marked
points; PADS.txt from `t27/src/.../PadsOf.java BOARD.dsn`), `tools/wound.py RUN.json...` (the traces that go
round something more than they need, below).

### km11g-big, the bench board that often does not complete (`t27/kb/`)

- This seed, the defaults: 396 of 396 in 435 s (one variant of the first four complete). **With today's
  switches (`atRule`, the joins, `giveBack.drawn`): 394 of 396 in 891 s.** One run each, and this board moves
  between runs more than that; the perturbed bench in the night is what judges it. It has no plane net with
  a pour (its ground pours are floods, routed as traces), so the joins do nothing on it.
- **Its first drawing breaks 34 to 44 rules a variant** (`-Dwe.stopAt=drawn` with the listing; 158 over the
  four): clearance with room 57, spacing where a trace leaves its pad 36, spacing with no room 22, crossings
  22, spacing with room 10. Four in five are more than 30 um short: not rounding. Most at the ICs (U3 12,
  U5 11, U2 9, U4 7). The settled states have 0 to 4 open; the finished 0 to 5: the drawing and its repair
  are where this board's connections go, as on the mainboard (T9).
- **A specimen of the drawing's repair making a loop (`t27/kb/u3.png` with, `u3-0.png` without):** the trace
  from U3-5 (wire 11083 of the variant with nothing open) must pass under the corner of another trace that
  runs between pads 4 and 5. Drawn with no repair of the drawing (`-Dwe.t1.relaxRounds=0`) it goes right
  and up beside that trace, 15.9 mm, and overlaps it a little at the corner. With the repair it is 18.4 mm
  and winds 300 degrees round the corner, across the other trace twice: the repair gave it a disc at the
  corner (306.066, -266.360, radius 0.451) that lies on the only way it has, and the pull went round the
  disc (`-Dwe.t1.relaxWhy`: "ignored clearance wire 11083 disc ... gap 0.060"). **With `-Dwe.t1.withdraw` (a
  wire a repair round made worse loses that round's discs; off since 2026-11-25) the loop is gone**, and the
  first drawing breaks 32 / 33 / 41 / 41 rules against 34 / 37 / 44 / 43 (with no repair at all 49 / 42 / 60 /
  59). Small again, as on the mainboard, and the same way.
- **The "no room" ones are real:** at U3 the cut the tool measures holds 5 traces in room for 4.81
  ("cut 3852 len 1.718 cap 4.81 load 5.00"), with every gate of the map within its capacity: a narrowest
  place that is no gate (the width of the way through a triangle, as at 0086 and T17).

### A measure for wound traces (`tools/wound.py`)

For each trace the running sum of its turns, left positive and right negative; its **swing** is the largest
less the smallest of that sum. A trace that curls 300 degrees and comes back swings 300; one that weaves past
a row of vias stays small. (The plain sum of all turns does not work: weaving and repeated points inflate it.)

| Result | Traces | Swing over 270 | Over 360 | The most |
|---|---|---|---|---|
| km11g-big, first drawing, no repair of the drawing | 716 | 7 | 1 | 366 |
| the same with the repair | 716 | 9 | 3 | 499 (wire 11083, the loop above, and 218) |
| the same with `withdraw` | 716 | 7 | 1 | 366 |
| km11g-big finished (`t27/kb/def`) | 707 | 8 | 1 | 369 |
| km11g-small finished, with the joins | 492 | 2 | 0 | 316 |
| ulx3s (`t18-b3-p8`) | 1177 | 6 | 1 | 408 (66 mm); one of 5 mm swings 306 |
| Glasgow (`glasgow-d40`) | 2738 | 23 | 5 | 503 (wire 21019, 12 mm) |
| CPArti (`cparti-d60`) | 1258 | 5 | 2 | 385 |
| mainboard (`mainboard-d30`) | 3465 | 47 | 14 | 521 |

- It finds the loop the repair makes, and nothing else changes with or without the repair: a cheap check on
  the drawing in any run.
- **In finished results there are wound traces on every board, most on the mainboard (47) and Glasgow (23).**
  Glasgow's worst (`t27/gl/w21019.png`): a trace on In2.Cu leaves its via, runs 9 mm up beside a row of vias
  that stand too close for it to pass between, goes round the via at the top, which is of its own net, and
  comes all the way back down on the other side: 18 mm of trace to get past a fence 1 mm away. Of T26's
  kind (and T9's "round its own end via").

### What the wound traces go round, and the mainboard's longest detours (2026-12-03, evening)

`tools/round.py RUN.json PADS.txt [MIN] [-v]` closes the stretch of a wound trace over which its turn swings
most and counts what lies inside. (Both tools now drop points nearer than 0.02 mm first: in finished results
some traces curl 300 degrees within a micrometre of an end, which is no loop on the board; with them left
out the counts are mainboard 40 over 270 degrees, Glasgow 14, km11g-big 6, CPArti 5, ulx3s 4.)

| Result | Wound | Round more than 5 pads or vias of other nets | With copper of its own net inside | Round 2 to 5 |
|---|---|---|---|---|
| mainboard (`mainboard-d30`) | 40 | 19 | 19 | 2 |
| Glasgow (`glasgow-d40`) | 14 | 7 | 5 | 2 |
| km11g-big (`t27/kb/def`) | 6 | 5 | 0 | 1 |

So these are not small loops of the drawing: the loops are 2382 of the 2619 mm of the mainboard's 40 wound
traces. They are ways round whole fields of parts. A simpler count shows the same traces: **those more than
twice the straight line between their ends and 10 mm longer: 47 on the mainboard, 2054 mm beyond their
straight lines, 6 % of all its trace; 16 on Glasgow, 456 mm, 4 %.**

**The mainboard's three longest (`t27/mb/long3.png`):**

| Net | Layer | Trace | Straight | What it does |
|---|---|---|---|---|
| MEM-START-L | B.Cu | 597 mm | 183 | two pads at the bottom left and bottom right of the board; the trace goes up the left edge, along the top and down the right edge: round the whole board |
| FPGA_MODE_SLAVE | F.Cu | 402 | 104 | from the connector in the middle to below U1, by way of the top right corner |
| /mpu/MPU_SPI0_MOSI | F.Cu | 248 | 100 | the same two regions, round the right of the parts between |

Each stays on one layer. Between the ends of MEM-START-L lies the row of bus parts; a guess, not checked
trace by trace: their traces run across its way on both layers, so that on one layer the only way is round
the board, where a few vias to change layer at each bundle would make it about a third as long. This is what `-Dwe.replan.more` is for (a connection planned
again may take more vias where that saves much trace); on the mainboard it has not been run. The night now
has it there too (`mainboard-r0`, `-r1`), with the count of wound traces beside the runs without.
A 597 mm trace also takes a channel along three edges of the board from everything else.

### Could more vias have made the long detours straight? (2026-12-03, evening; `tools/hops.py RUN.json NAMES LAYERS [-v]`)

For each trace more than twice the straight line between its ends: the traces of other nets that cross that
straight line on each routed layer, and the fewest changes of layer a trace would need to follow the line
without ever being on a layer where it is crossed. Rough (a real way may leave the line), but it tells the
cases apart:

| | Detours | 0 to 2 changes | 3 to 6 | 7 to 20 | More than 20 |
|---|---|---|---|---|---|
| mainboard (two routed layers), traces | 47 | 12 | 11 | 20 | 4 |
| mm beyond their straight lines | 2054 | 198 | 287 | 672 | 898 |
| Glasgow (four routed layers), traces | 16 | 8 | 6 | 2 | 0 |
| mm beyond their straight lines | 456 | 175 | 169 | 112 | 0 |

- **The mainboard's monsters are not for want of a via.** The straight line of MEM-START-L is crossed by 69
  traces on F.Cu and 80 on B.Cu, in turn: 56 changes of layer to follow it. FPGA_MODE_SLAVE 32,
  /mpu/MPU_SPI0_MOSI 45. With two routed layers and what is routed already, round the board is the way there
  is. So the guess written above (a few vias at each bundle) was wrong for these: it would take dozens.
  They are the last to find a way on a board that is full; what would help is the order (a long net given
  its channel before the bus traces close every one), which is T11's subject, not T26's switch.
- **What `-Dwe.replan.more=2` can reach at best, by this measure:** on the mainboard 12 of the 47 (a tenth of
  the excess length), on Glasgow 8 of the 16 (two fifths). The night's runs will say what it does reach.

### One detour with a free straight line, looked at closely (2026-12-03, evening; `t27/mb/w736.png`)

Of the mainboard's 47 long detours 12 would need at most two changes of layer. One of them needs none:
**/level/Q-S6-4 from RN1002-4 to RN1003-13, two pads 2.2 mm apart, one straight above the other like its
seven neighbours, takes 18.6 mm in `mainboard-d30`**: out of the top of its pad, round the whole of RN1002 and
back up into RN1003-13 from below.

- Nothing is in the straight line's way: the neighbours' traces are 0.500 mm off (0.30 needed), the nearest
  via 0.543 (0.45 needed).
- The map agrees (`t27/src/.../GatesAt.java BOARD.dsn LAYER X1 Y1 X2 Y2 [VIAX VIAY NET]`: the gates a straight
  line crosses, with a via put in by hand): one gate between the two pads' edges, 0.898 mm wide, room for 3.56
  traces, with the via in place as without.
- **In six other runs of the mainboard the same connection is 2.2 mm** (`d31`, `d32`, `g0`, `g1`, and the first
  drawing of `dlg2`). So in `d30` something moved it away after it was straight and nothing brought it back.
  A guess, not shown: the repair narrowed that gate after a violation there, the negotiation took the
  connection round, and when the narrowing is given back before the last fill (`Router.giveBack`) nothing
  shortens what it had pushed away (the last fill only places what is open).
- **The long detours as a whole are not the repair's doing:** two runs stopped after the first drawing have
  45 and 54 traces over twice their straight line (`dg2`, `dlg2`), the finished runs 40 to 61 (`d30` 47, `d31`
  40, `d32` 49, `g0` 49, `g1` 61, `g2` 51). They come out of the negotiation and the settle.

### The mainboard as its source routes it (2026-12-03, evening; a copy in `build/eval-2026-11-17/ref/mainboard-designers.*`)

The user: "the routed board is at ~/hobby/git/omnibone/kicad/mainboard/" (as a partial answer to how the
long nets should go). Copied, never written to; read with pcbnew.

| | The source board | Ours (`mainboard-d30`) |
|---|---|---|
| Trace in all | 30231 mm (F.Cu 16957, B.Cu 13274) | 33965 mm (17304, 16661), with 26 connections open |
| Vias | 2728 | 1930 |
| The 701 nets routed by both | 30170 mm | 33949 mm: 1.13 times; the median net 1.01, a quarter over 1.25, a tenth over 1.99 |
| MEM-START-L | 213 mm (F.Cu 180, B.Cu 33), 5 vias | 624 mm, round the board |
| FPGA_MODE_SLAVE | 168 mm, 13 vias | 455 mm |
| /mpu/MPU_SPI0_MOSI | 114 mm, 11 vias | 273 mm |
| +1V8 | 179 mm | 525 mm |
| /level/Q-F1-5 | 3.9 mm | 99.9 mm |

**Which way the traces run on each layer** (share of the length within 22 degrees of an axis):

| | F.Cu across | F.Cu up and down | B.Cu across | B.Cu up and down |
|---|---|---|---|---|
| The source board | 57 % | 15 % | 7 % | 38 % |
| Ours | 31 % | 25 % | 28 % | 19 % |

- **In the source board the long nets go nearly straight, with 5 to 13 vias each: not round the board.**
- **The source board gives each layer a direction: F.Cu across, B.Cu up and down (and diagonal).** A trace
  that has to cross a bundle changes to the layer on which the bundle does not block it, and there is one:
  hence more vias (2728 against 1930) and less trace. Ours runs every way on both layers, and its own
  traces wall each other in: the straight line of MEM-START-L is crossed 69 and 80 times on the two layers.
- So the partial answer to the question for Saturday is in the layers' directions, not in a special
  treatment of long nets: a preferred direction per layer, as a cost in the search (the layer rule of this
  afternoon is a cost per layer; this would be a cost per layer and direction). Not built, not designed:
  for the mainboard phase, with the user.

### T25: an area that keeps traces out lets the router's own vias through (2026-12-03, late evening)

KiCad 10's rule area that forbids tracks and not vias (`wire_keepout` in the DSN; CPArti's one under the crystal
Y1 on B.Cu) was read as a keepout, which kept every via out too. Now `Obstacle.tracesOnly` marks it (`Dsn.readDsn`,
also on the areas kept apart on power-plane layers), and `plan.Room` has it as `TRACES_OUT`: a via's disc passes
it, a stub or trace does not. So the vias the router puts down by itself (fan-out, dog-bones, `Breakout`,
`Stitch`) may stand in it. In `Fanout`'s estimate of a pour's fill the area holds no fill off (it forbids tracks,
not a pour). No switch: only a board with a `wire_keepout` can change, and of all the boards only CPArti has one.

- **Not done: the routing's own vias** (a change of layer) still keep out of the area. The planar map of the
  layer has the area as a hole, and `plan.Legal` asks a via's centre to lie inside every layer's free space by
  the via's radius. Letting the via's copper overlap the hole's edge would put a via ring over an obstacle of the
  map (`topo.Sites` adds the via as a ring in `freeSpace.obsGeom`): not attempted. A via further in would gain
  nothing, as no trace on that layer could reach it.
- Tests: `FanoutTest.aPlaneViaMayStandInAnAreaThatKeepsTracesOut` (a pad's plane via stands in such an area on
  the back exactly where it stands without it; a keepout of the same area keeps it out),
  `IoTest.wireKeepoutsAreRead` (the flag).
- **CPArti, the stage before the routing (`t25/T25Probe.java.in`, dog-bones then `Fanout.before`, the old jar
  against the new):** the same, 94 dog-bone vias and 126 fan-out vias, none in the area, 36 pads left. The ten
  GND pads round the crystal (1381, 1383, 448, 652, ...) need no via: all are reached by the F.Cu GND pour
  (`t25/T25Why.java`). What changes on CPArti can change after the routing (the fan-out of what is left,
  stitching, the fill estimate on B.Cu); not measured (a CPArti run is 54 minutes).

### Which way the traces run on each layer, on four boards (2026-12-03, late evening; for the question of 2026-12-05)

The measure of "The mainboard as its source routes it" on every designers' board we have: the share of trace
length within 22.5 degrees of across, of up and down, and the rest (diagonal). The designers' from their tracks
(`tools/dirs.py`; it gives the mainboard's figures above exactly); ours from the router's own lines in the run's
JSON (`tools/dirs_ours.py`; KiCad's import of our SES counts every teardrop's fan as trace, 40713 mm on the
mainboard against 33965).

| Board (ours) | Layer | Theirs mm | across / up-down / diag | Ours mm | across / up-down / diag |
|---|---|---|---|---|---|
| mainboard (`mainboard-d30`) | F.Cu | 16957 | **57 / 15** / 27 | 17304 | 31 / 25 / 44 |
| | B.Cu | 13274 | **7 / 38** / 55 | 16661 | 28 / 19 / 53 |
| Glasgow (`glasgow-d40`) | F.Cu | 2720 | 42 / 24 / 34 | 3259 | 37 / 25 / 38 |
| | In2.Cu | 3579 | **87 / 1** / 12 | 2512 | 45 / 16 / 39 |
| | In3.Cu | 1603 | **2 / 81** / 17 | 2682 | 38 / 15 / 47 |
| | B.Cu | 3399 | 37 / 31 / 33 | 4332 | 29 / 32 / 39 |
| ulx3s (`ulx3s/d41-n05s0`) | F.Cu | 3032 | 50 / 22 / 29 | 2821 | 52 / 13 / 35 |
| | In1.Cu | 659 | 33 / 30 / 37 | 1522 | 47 / 7 / 45 |
| | In2.Cu | 3339 | 62 / 4 / 34 | 1562 | 64 / 6 / 30 |
| | B.Cu | 1780 | 33 / 32 / 35 | 2025 | 34 / 26 / 41 |
| CPArti (`cparti-d60`, 64 connections open) | F.Cu | 5344 | 36 / 27 / 37 | 4667 | 29 / 28 / 43 |
| | B.Cu | 6552 | 36 / 34 / 30 | 4191 | 42 / 23 / 36 |

- **Two of the four designers' boards give a pair of layers a direction each:** the mainboard its outer pair
  (F.Cu across, B.Cu up and down), Glasgow its inner pair, strictly (In2.Cu 87 % across and 1 % up and down,
  In3.Cu the reverse), with its outer layers free. ulx3s and CPArti run every way on every layer (ulx3s's In2.Cu,
  mostly across, is the +3V3 plane's layer).
- **Ours never separates two layers by direction**: on Glasgow both inner layers run mostly across (45 and
  38 %), on the mainboard both outer layers run every way.
- **The two boards with directions are the two on which ours is longest against theirs**: the mainboard 1.13
  times (the long ways round, MEM-START-L 597 mm against 213) and Glasgow 1.13 with a long tail (a tenth of the
  nets over 1.6 times; T26). On ulx3s, where the designers give no direction, ours was 0.91 times theirs (`t18-b3-p8`, the
  lengths table above).
- So the question for Saturday stands on more than the mainboard: a preferred direction per layer pair helps
  where the designers used one, on the boards with long buses across a dense board. Whether the router should
  choose it by itself (which pair, which way, from the board's ratsnest) or take it from the user is part of
  the question.

## The night of 2026-12-04 to 05: the four candidate switches on every board (`night3/night.sh`, `night3/night.out`)

Jar `night3/we-f.jar` (the tree of 2026-12-03, before the rename). Sets: A = `atRule` (names `-e`), G =
`giveBack.drawn` (`-g`), J = `atRule` + `planes.join` + `giveBack.drawn` (`-j`), R = J + `replan.more=2`
(`-r`). From 0:00 on 2026-12-04 to 04:05 on 2026-12-05, every step done; `mainboard-j2` was killed in the day
(too much beside it) and ran again beside `mainboard-g2` (below). The mainboard runs at `--heat 8` under 16 GB
(`mb2.sh`), the controls `d30..d32` at `--heat 4`; Glasgow at `--heat 8`, its control `glasgow-d40` at heat 4.
With `planes.join` the routed and per-variant counts have the plane joins in them: compare signals and KiCad.

**PCBWorld** (109 boards; control `pw/d30-def`, `-defs1`: 107): A 108 on both seeds (0024 routed, 0086 loses a
connection at another opening; time 141 s to 226 s); G 107 on both, the same two open; J (seed 1) 108 as A.

**PocketBeagle** (three seeds; control `pbt/f-d40`: per variant 40 / 35 / 40 = 115, KiCad 8 / 8 / 6 open of
296):

| Set | Per variant (seeds 0, 1, 2) | Routed | KiCad open |
|---|---|---|---|
| A (`f-e`) | 34 / 43 / 39 = 116 | 186 / 186 / 189 | 9 / 9 / 6 |
| G (`f-g`) | 40 / 35 / 40 = 115 | 187 each | 8 / 8 / 6 (the control's) |
| J (`f-j`) | 38 / 45 / 46 = 129 (with the joins) | 192 / 189 / 195 | **3 / 4 / 1** |

**ulx3s** (eight variants, three seeds; control `d41-*`: 423 to 425 of 463 signals, KiCad 23 to 35 open):
A (`t18-e`) 463/463 on all three seeds, KiCad 25 / 26 / 26 open, all of it the planes (GND 3 to 7 groups,
2V5_3V3 5, +3V3 13 to 17, +1V1 2); J (`t24-j`) 494 / 488 / 492 complete (463 signals and the joins), every plane
joined, **KiCad 2 / 1 / 1 open**; J + `planes.dear` (`t26-k`) 483 / 493 / 490 complete, KiCad 2 / 3 / 0. KiCad's
clearance count (19 to 27) is the board's own (its footprints), as before.

**The perturbed bench** (9 boards x 9 perturbations, against `Z3-def`; all over the variants, `tools/pall.py`):

| Board | Z3-def complete / open | A `Z4-atrule` | G `Z4-giveback` | J `Z4-join` | `Z4-replan` (`replan.more=2` alone) |
|---|---|---|---|---|---|
| ALU | 36 / 0, vias 6.9, copper 10816 | 36 / 0, 9.2, 10671 | identical | as A | 36 / 0, **vias 35.7, copper 9763** |
| RAM Selector Tree | 34 / 3, vias 88.6, 24079 | 33 / 3, 86.4, 23909 | identical | as A | 35 / 4, vias 142.8, 21833 |
| blinkSP1 | 11 of 52 / 82 | **14 of 40 / 44** | identical | as A | 9 of 52 / 88 |
| km11g-big | 6 of 68 / 301 | 3 of 64 / 309 | identical | 3 of 64 / 304 | 3 of 68 / 315 |
| km11g-small | 23 / 13 | **31 / 6** | identical (copper -4 mm) | 26 / 13 (copper +6 %: the joins' traces) | 28 / 10, vias 158.6 |
| omnibone-bareboard | 36 / 0, vias 13, copper 1063 | 36 / 0, 13, 1024 | identical | as A | 36 / 0, vias 5, **copper 1389** |
| Micromouse, Word of RAM | complete | complete | identical | complete | complete, a via or a few more |
| ulx3s (bench copy, no planes) | 0 of 72 / 9769 | 9801 | identical | 9801 | 9768 |

So: G alone changes nothing on the bench (`giveBack` has nothing to give back there but km11g-small's fill); A
gains on blinkSP1 and km11g-small, loses on km11g-big (6 complete to 3, 301 open to 309); J is A with the joins.
`replan.more=2` trades as before: ALU 29 more vias for 10 % less copper, RAM Selector 54 more vias for 9 % less,
omnibone-bareboard 8 fewer vias for 31 % more copper (the other way round), km11g-big worse.

**The mainboard** (per variant sum / KiCad open signals, planes; controls `d30..d32`: 251 / 248 / 258, KiCad
24 / 24 / 27 signals):

| Set | Seed 0 | Seed 1 | Seed 2 | Mean per variant | Mean KiCad signals |
|---|---|---|---|---|---|
| control (`d3x`) | 251, 24 + 1 | 248, 24 + 1 | 258, 27 + 0 | 252.3 | 25.0 |
| A (`e`) | 248, 20 + 0 | 291, 26 + 2 | 254, 24 + 2 | 264.3 | 23.3 |
| J (`j`) | 236, 20 + 0 | 287, 26 + 2 | 241, 20 + 2 | 254.7 | **22.0** |
| R (`r`) | 238, 21 + 0 | 270, 21 + 0 | - | 254 (two seeds) | 21.0 |
| **G (`g`)** | **245, 24 + 1** | **236, 21 + 1** | **246, 28 + 0** | **242.3** | 24.3 |

G is fewer open per variant than its control on every seed (fewer in 3 / 5 / 5 variants, more in none); A and
J lose badly on seed 1 (variant 0: 53 and 51 against 24) and gain on seeds 0 and 2 (J2 241 against 258; run
again at 01:46 on 2026-12-05, 2:25, the same jar and switches). J has the fewest open signals in KiCad (20 / 26
/ 20), G the fewest open per variant. Every run clean (smallest gaps at
the rule), every plane joined by the estimate but G's seed 1 (+1V0 C1510-1). With `planes.join` KiCad sees the
planes joined (0 in three of five J/R runs, 2 in the other two). Routed (of 1243): control 1217 / 1217 / 1214; A 1222 / 1214 /
1216; J 1222 / 1214 / 1220; R 1221 / 1221; G 1217 / 1220 / 1214. Vias about the same (1877 to 1941). The wound
traces (`tools/wound.py`, over 360 degrees): d30 11, j0 6, r0 5; d31 5, j1 9, r1 9.

**Glasgow** (seed 0; control `glasgow-d40`, heat 4: 1300 / 1330, per variant 312 (mean 39), KiCad 31 open of
1959) and **CPArti** (control `cparti-d60`: 424 / 488, 471 per variant, KiCad 79 open of 1097):

| Run | Glasgow routed, per variant, KiCad open | CPArti routed, per variant, KiCad open |
|---|---|---|
| A (`-e0`) | 1306 / 1331, 252, 27 | 423 / 488, 484, 80 |
| J (`-j0`) | 1309 / 1336, 269, 25 | 440 / 512, 553, **63** |
| R (`-r0`) | 1311 / 1335, 264, **21** | 441 / 513, 553, 63 |

Glasgow's plane groups: J 2 open (+3V3 C67-1 C69-1, +1V1 U8-L8..), R 1, A 8. CPArti's: J 7, R 8, A 24. Track
length against the designers' (`tools/lens.py`, the 555 nets both route): j0 1.18 times, r0 1.17, e0 1.14
(d40: 1.17 in the entry of 2026-12-03). Pairs, KiCad's measure: Glasgow 29 pairs, coupled 17 / 24 / 18 % of the
length (j0 / r0 / e0), against 19 % for d40; CPArti `skew_out_of_range` 65 to 66 in every run, as before
(its length-matched buses, not pairs).

**Read together.** G (`giveBack.drawn`) is neutral on the bench, PCBWorld and PocketBeagle, and gains on the
mainboard on all three seeds (242 per variant against 252; KiCad 24.3 signals against 25.0): a default. The
joins (`planes.join`, in J) are what brings KiCad's open count down on boards with planes: ulx3s 25 to 1 or 2,
PocketBeagle 8 to 3, CPArti 79 to 63, Glasgow 31 to 25; on the mainboard J leaves the fewest signals open in
KiCad (22.0 against 25.0) at about the control's per-variant count (254.7 against 252.3). `atRule` (A, in J)
completes ulx3s, gains PCBWorld 1 and the small bench boards, loses on km11g-big and on the mainboard's seed 1:
its gain is where passages exactly at the rule are needed (ulx3s), its loss not understood yet. `replan.more=2`
keeps its trade (less copper, more vias, the other way round on one board): the user's.

## Why the mainboard's long detours: the price of a via; a direction per layer (2026-12-05; T26)

The user (2026-12-05): "why does rr resort to this very long detour?", and layer directions: "why don't we
experiment with it?".

**The price of a via.** In every search a via costs `CostParams.viaCost` = 1.7 x `presCap` = 170 median pad
pitches of trace (`forMap`; "more than an over-full gate ever costs", so that a connection does not change layer
before its own layer is sorted out), and a connection takes at most 4 (`maxVias`). The mainboard's median pad
pitch is 0.65 mm (Glasgow 0.65, ulx3s 0.80; `scratchpad/pitch/Pitch.java`): **a via counts 110 mm of trace.**
The designers' MEM-START-L (213 mm, 5 vias) would cost 213 + 550 and take one via too many; ours round the board
(597 mm, no via) costs less. A trace on one layer for anything up to 110 mm more than a way with a via is what
the search prefers, on every net: so every layer is run every way (`dirs_ours.py`: d30 F.Cu 31 % across, 25 %
up and down, 44 % diagonal; B.Cu 28 / 19 / 53), and the net that comes last meets walls on both layers.

**`-Dwe.layerDir=K` (off):** each routed layer gets a direction (alternating in board order, the first across;
or `-Dwe.layerDir.layers=F.Cu:h,B.Cu:v`), and a step of a search on it pays K times its move across that
direction on top of its length (`Kernel`: `PlanarMap.dirAxis`, `dirK`, set by `Router.layerDirections` beside
`planeLayers`). Off: the bench byte-identical (against bcd346d). Test: `aLayersDirectionMakesAWayAcrossItDearer`
(292). PCBWorld at K = 1 (`pw/dir-k1`, `pw3.sh`): 106 against 107 (0054 two connections open, as with `atRule`),
141 s -> 155 s.

The mainboard (seed 0, `--heat 4`, 8 GB, four side by side from 11:00 with the machine free till 15:30;
`t28/mbx.sh`, jar `t28/rr-d1.jar` = bcd346d + layerDir; `t28/sum.sh` measures): `mb-t28-c` (the new defaults, no
switch), `mb-t28-v30` (`--cost viaCost=30`: a via 30 mm), `mb-t28-d1` (`layerDir=1`), `mb-t28-d1v30` (both).

## Why `atRule` "performs worse": it does not, within the noise (2026-12-05)

The user (2026-12-05): "We need to find out why atRule performs worse before deciding." The two losses were
read off sums; tested against the spread of the variants they are not shown:

| Where | Without (per variant) | With `atRule` | Difference | Standard error | z |
|---|---|---|---|---|---|
| km11g-big, perturbed bench (`Z3-def` / `Z4-atrule`, open per variant) | 4.43 (68) | 4.83 (64) | +0.40 | 0.49 | +0.8 |
| mainboard, seeds 0 to 2 (`d30..d32` / `e0..e2`, 24 variants each) | 31.54, sd 6.2 | 33.04, sd 7.6 | +1.50 | 1.99 | +0.75 |
| blinkSP1, perturbed | 1.58 (52) | 1.10 (40) | -0.48 | 0.25 | -1.9 |
| km11g-small, perturbed | 0.36 | 0.17 | -0.19 | 0.11 | -1.8 |
| ulx3s, the bench's copy (no planes; never complete) | 135.68 | 136.12 | +0.44 | 0.21 | +2.1 |

(The seeds share some variants: `d30` v6 = `d31` v6, `d30` v1 = `d32` v1, `e0` v1 = `e2` v1, so the mainboard's
effective count is under 24 and its z smaller still.) "Complete 6 of 68 to 3 of 64" on km11g-big is 3 variants.

The mainboard's seed 1 (291 against 248) is three variants: v0 53 against 24, v7 42 against 24 (`e1` / `d31`);
the other six within 5. The variants part from the first commit on (v0: 176 open committed against 217), so the
six that end close are chance, not untouched. v0's loss is in the negotiation: its best round leaves 57 open
(against 22), settling then changes nothing (57 against 14). `atRule`'s variants spread a little wider (19 to
53, sd 7.6; the control 24 to 49, sd 6.2): both the best and the worst variant of the 48.

**So:** no loss is shown on km11g-big or the mainboard; gains are on ulx3s (complete on three seeds, a structural
gain: passages exactly at the rule), blinkSP1 and km11g-small (each about 1.9 standard errors); the bench's ulx3s
copy 0.44 more open a variant (2.1 standard errors, of 136). A candidate for a default, the user's decision.

### The four mainboard runs (seed 0, 2026-12-05, 11:07 to 15:32)

| Run | Routed | Per variant | KiCad open | Vias | Length mm | > 2x straight | Wound > 360 | MEM-START-L | F.Cu across / up-down | B.Cu across / up-down |
|---|---|---|---|---|---|---|---|---|---|---|
| `d30` (2026-12-03, the old defaults) | 1217 | 251 | 25 in 23 | 1930 | 32848 | 47 | 11 | 624 | 31 / 25 % | 28 / 19 % |
| `c` (the new defaults) | 1217 | 246 | 25 in 25 | 1893 | 32241 | 49 | 14 | 223 | 34 / 25 % | 31 / 21 % |
| `v30` (`--cost viaCost=30`) | 1219 / 1244 | **227** | **23 in 19** | 1981 | 32284 | 39 | 8 | 255 | 34 / 25 % | 28 / 20 % |
| `d1` (`layerDir=1`) | 1212 | 320 | 30 in 27 | 1944 | 31977 | 41 | 6 | 262 | 38 / 20 % | 24 / 25 % |
| `d1v30` (both) | 1217 | 276 | 25 in 25 | 1991 | **30937** | **32** | **3** | 230 | 43 / 15 % | 17 / 31 % |

(Per-net lengths are the router's own lines of the whole net; KiCad: 8 or 9 `skew_out_of_range` in every run, the
pairs not routed as pairs; every run clean. Four side by side took 3:50 to 4:23 each.)

- **MEM-START-L's detour is gone in the control** (223 mm, the designers' 213): `c`'s variants are `d30`'s
  within 2 (36 32 24 30 27 47 26 24 against 36 32 24 31 27 49 26 26), so `giveBack.drawn` or the joins drew it
  again. The 597 mm way round was one run's chance, not what every run does; the counts over all traces measure it.
- **Directions at K = 1 lose**: 320 per variant with the dear via, 276 with the cheap one. They do what they are
  for (B.Cu up and down 31 %, 3 wound traces, 32 detours, 6 % less copper), but the search pays for every turn.
  Off; a smaller K is untried.
- **A via at 30 mm** (`v30`): 227 per variant against 246, KiCad 23 against 25, 88 more vias (4.6 %), the same
  copper, fewer detours (39 against 49) and wound traces (8 against 14). One seed: within the ±25 of one run;
  seeds 1 and 2 of `c` and `v30` started 15:28 and 15:33 (`mb-t28-cs1`, `-v30s1`, `-cs2`, `-v30s2`).

### A via at 30 mm over three seeds (2026-12-05, 15:28 to 19:44)

| Seed | Control `c`: per variant, KiCad open, vias, length mm, > 2x straight, wound > 360 | `v30`: the same |
|---|---|---|
| 0 | 246, 25 in 25, 1893, 32241, 49, 14 | **227**, 23 in 19, 1981, 32284, 39, 8 |
| 1 | 240, 22 in 19, 1926, 31631, 47, 8 | **217**, 24 in 21, 1907, 32753, 39, 8 |
| 2 | 248, 28 in 26, 1894, 32483, 47, 5 | **203**, 22 in 20, 1909, 30808, 42, 6 |
| mean | 244.7, 25.0, 1904, 32118, 47.7, 9.0 | **215.7**, 23.0, 1932, 31948, 40.0, 7.3 |

Over the 24 variants: 30.58 open a variant (sd 5.9) against **26.96 (sd 4.2)**, -3.62 with a standard error of
1.48 (z -2.45); fewer on every seed, and the worst variant 35 against 47. Vias +1.5 %, copper the same, a sixth
fewer traces over twice their straight line. KiCad 23.0 open signals against 25.0 (one seed more). Routed of
1243: 1217 / 1220 / 1214 against 1219 / 1218 / 1220. Every run clean; 8 or 9 `skew_out_of_range` (pairs off).
MEM-START-L 218 to 255 mm in all six (the designers' 213); FPGA_MODE_SLAVE goes long now and then either way
(control seed 2: 708 mm; v30 seed 1: 411).

**So:** the via's price of 170 pitches (110 mm here) costs the mainboard about 29 open per variant; at 30 mm
(about 46 pitches) it routes more with no more vias to speak of. Not yet tried: other prices (15, 50), the price
as pitches in `CostParams.forMap` (so that it scales by board), and the bench, PCBWorld and the other BGA boards,
before it can be a default. Machine idle after this set (the user, 2026-12-05).

## `atRule` becomes a default (2026-12-05, evening)

The user: "You can make atRule the default." `Rules.AT_RULE` is on unless `-Dwe.atRule=false`. Eleven tests
failed with it; none for a fault of the routing:

- seven in `RouterTest.assertClean`: a trace 0.294 mm from a via of radius 0.3 where 0.3 is asked, measured to
  the via's polygon. The polygon is drawn round the circle (its corners stand up to 6 um outside it), and with
  `atRule` the router keeps off the circle, as KiCad measures it. `assertClean` now measures a round pad or via
  as its circle;
- `TriangulationTest.edgeKindsAndTerminalOwnership`: a terminal edge is the map's growth from its pad, which
  with `atRule` is `rules.mapShift()` less than `inflation()`;
- `SitesTest.wakingASiteTakesItsKeepOffFromTheSpokes`: a woken site's spokes lose its keep-off less
  `Sites.atRule(pmap)`, and the gate's width counts the margin while the site sleeps, the rule once it is awake
  (`PlanarMap.atRule`): within `2 mapShift / pitch`;
- `SitesTest.randomOperationsKeepTheInvariants`: with the other map the random sequence makes a shut site that
  `Sites.delete` refuses to take away (a new edge a wire would cross twice, or that would take 15 wires). The
  router lets such a site stay asleep (`Context`: "if it cannot be, it stays, asleep"); the test now does the
  same and excuses that site's own spokes from the over-full check;
- `RouterTest.sharpCornersAreRoundedWithinTheRules`: smoothing rounded 2 of 10 sharp corners on the demo board.
  Drawn at the rule a trace has few sharp corners left to round, and those sit on a keep-off's corner: over the
  perturbed bench the corners left sharp after the smoothing are 2194 -> 5 (ALU), 4859 -> 12 (RAM Selector),
  525 -> 71 (km11g-big), 352 -> 3 (ulx3s copy), mainboard 778 / 719 / 731 -> 480 / 453 / 468. The test, about
  the smoothing of the margin's drawing, sets `atRule` off on its board.

292 tests pass. The bench (`bench-cb/at` against `c11`, seed 0): every board differs; complete as before ALU
(9 vias, was 2), Micromouse, RAM Selector Tree (53 vias, was 62), Word of RAM, blinkSP1 (40 vias, was 31, length
ratio 1.28 against 1.37), omnibone-bareboard, km11g-small (248 of 248); **km11g-big 394 of 396** (was 396; the
perturbed bench: 4.8 open a variant against 4.4, z +0.8). The whole ulx3s (`scratchpad/pic/ulx3s`, seed 0,
`-Xmx6g`, 4 workers, 33:58): **494 of 494**, 514 vias, clean by its rules; KiCad 2 of 831 open.

**T27 is larger than written this afternoon.** KiCad's clearance errors on ulx3s are not all the board's own:
11 to 20 are our traces against the bridging polygon of the solder jumpers RP1 to RP3, inside their pads, and
up to 3 of them shorts (`shorting_items`, track and polygon), in every whole-ulx3s run checked: `d41-m1s0`
(the defaults before the joins) 18; `t24-j-p8s0..2` 11 / 19 / 14 and 1 / 0 / 3 shorts; tonight's 11 and 1.
The 12 pad-to-polygon errors (8 clearance, 4 shorting) are the footprints' own.

The "Routed boards" page (`docs/examples/`) has new pictures: ulx3s and its BGA in place of ALU (the user: "a
board that is a bit more complex"), blinkSP1 from tonight's run, km11g-big from `c11` (complete; tonight's seed
0 leaves 2), the mainboard from `mainboard-pairs5` (the user's choice) with close-ups of the BGA, the Ethernet
pairs and the PCIe pairs. Drawn by `scratchpad/pic/src/DrawSes.java` (the router's `Svg.render` on a DSN and a
SES; inner layers now in their own colours), cut out with `scratchpad/pic/crop.sh` (Inkscape), 8-bit PNGs.

## The via price as a switch, the night's plan, and T27 found in the teardrops (2026-12-05, late evening)

**`-Dwe.viaPitches=N`** (`CostParams.VIA_PITCHES`): `forMap` prices a via at N median pad pitches in place of
1.7 `presCap` (170 pitches). Off, nothing changes: the bench routed with `rr-v.jar` against `at` (the defaults
of the evening, atRule on) byte-identical on all nine boards. 30 mm on the mainboard (median pitch 0.65 mm) is
46 pitches.

**The night of 2026-12-05 to 06** (`build/eval-2026-11-17/night5/night.sh`, from 22:15, no new step after
07:00), every set against a control of the same jar: PCBWorld n5-def / v46 / v30 / v70 beside ulx3s v46; the
mainboard seeds 0 and 1, control and v46, four side by side; the perturbed bench Z5-def / v46 / v30 / v70;
Glasgow and CPArti, control and v46. After it, ulx3s with `tieDeclared` (`night5/after.sh`).

**T27, where the errors come from.** Tonight's ulx3s (`scratchpad/pic/ulx3s`): KiCad's 11 clearance errors and
1 short with RP1 to RP3 are all between the bridge (`fp_poly` 0.8 x 1.0, stroke 0.1: 0.9 x 1.1 mm, 0.13 mm
into each pad) and **teardrops**, written in the SES as fans of 0.127 mm tracks. At RP2 the fan from
(-1.362, -0.944) relative to the part ends in a row of tips at x -0.54 from y -0.52 to -1.42: the trace meets
pad 1 from its side, and the teardrop fills along the pad up to its inner end. The bridge, cut out of the pads,
ends for us at the pad's edge (y -0.32); its tips clear that by 0.134 mm, and the whole bridge (to y -0.45) by
0.01 mm. `Teardrop.ownCopper`, the part of a pad a teardrop may take as the pad's own, left out keepouts only.

The mend, two parts:

- `Teardrop`: the pad's own part leaves out foreign copper (an obstacle of copper of another net or none, not
  tied to the pad's net) within the clearance, grown by it; what the teardrop adds there is checked as any
  added copper, and the teardrop is shortened, narrowed or left out. Always on: it changes only a pad that has
  foreign copper within its clearance.
- `-Dwe.tieDeclared=true` (`Kicad.TIE_DECLARED`, a candidate): footprint copper that joins pads of two nets is a
  net tie (pads cut out, nets let touch it) only in a footprint with `net_tie_pad_groups`, as KiCad has it;
  else it stays whole, of no net, and our check measures both nets' traces against it. (Without it the clip
  above sees only the cut bridge, which touches the pad at its edge: the 0.13 mm inside the pad stay unseen.)

`RouterTest.aTraceLandingOnAJumperPadKeepsClearOfItsBridge` (a jumper as on ulx3s, traces meeting the pads
from the side): with the bridge as `apply` gave it a teardrop comes 0.076 mm from the whole bridge where 0.2 is
asked; whole, without the clip, the same; with both, clear. `IoTest.onlyAFootprintThatDeclaresANetTieMakesItsCopperOne`.
The bench with the clip (`tieDeclared` off) against `at`: byte-identical on all nine boards. 294 tests pass.

## The night of 2026-12-05 to 06: the via price; T27 on ulx3s; blinkSP1 (2026-12-06)

`night5/night.sh`, jar `night5/rr-v.jar` (the defaults of 2026-12-05 evening), 22:10 to 07:40, every set
against a control of the same jar. Output in `night5/night.out`.

**PCBWorld** (108 boards, `pw/n5-*`): 108 clean in all four, 2 open in the control, v46 2, v30 1 (0086 12 of
13), v70 2. Time 245 s, 259 s, 184 s, 209 s.

**ulx3s** v46 (`ulx3s/n5-v46`): 488 of 488 (520 vias, length ratio 1.090), KiCad 1 open, 14:21; the control
(`scratchpad/pic/ulx3s`) 494 of 494, 514 vias, 1.122, KiCad 2, 33:58. (488 against 494: the plane joins.)

**The mainboard** (heat 4, 8 GB, four side by side, 3.6 to 4.5 h each):

| Run | Routed | Per variant | Vias | Length | KiCad open | Traces > 2 x line | Wound > 270 |
|---|---|---|---|---|---|---|---|
| `mainboard-n5-c0` | 1222 | 236 [33 21 25 35 19 35 35 33] | 1912 | 31324 | 20 | 46 | 41 |
| `mainboard-n5-v0` (46) | 1224 | **216** [36 20 26 28 17 35 20 34] | 1941 | 31355 | **18** | 42 | 27 |
| `mainboard-n5-c1` | 1214 | 287 [51 33 35 35 35 29 27 42] | 1896 | 31434 | 28 | 45 | 45 |
| `mainboard-n5-v1` (46) | 1225 | **195** [20 31 30 19 34 16 24 21] | 1993 | 31633 | **16** | 32 | 21 |

All four have 8 or 9 skew errors (the pairs off: KiCad's pair rules on unpaired routing). With the three seeds
of `viaCost=30` the cheaper via has won five runs of five.

**The perturbed bench** (`build/perturb/Z5-*`, all variants, `Z5-*-pall.out`):

| Board | Z5-def | v30 | v46 | v70 |
|---|---|---|---|---|
| ALU: complete, vias, copper | 36/36, 9.2, 10671 | 36/36, 9.6, 10391 | 36/36, 6.8, 10565 | 36/36, 8.4, 10619 |
| RAM Selector Tree | 33/36, 86.4, 23909 | 36/36, 89.0, 23045 | 35/36, 85.2, 23429 | 34/36, 90.9, 23653 |
| blinkSP1 | 14/40, open 44 | 14/56, open 81 | **8/64, open 121** | 13/40, open 60 |
| km11g-big | 3/64, open 304 | 12/48, open 67 | **14/40, open 53** | 15/36, open 51 |
| km11g-small | 26/36, 5551 | 27/36, 5211 | 29/36, 5313 | 22/36, 5418 |
| omnibone-bareboard | 36/36, 13.0, 1024 | 36/36, 12.0, 1027 | 36/36, 12.0, 1027 | the same as def |
| ulx3s (the bench's old export) | open 9801 | 9838 | 9815 | 9839 |

Kept results (`psum`): km11g-big 11 open over the nine runs -> 0 (v46, v70), 1 (v30); blinkSP1 0 -> 1 in one run
at every price.

**Glasgow** (heat 8): control 1309 of 1336, 269 a variant, KiCad 25 open; v46 1313 of 1334, **247**, KiCad
**19**. **CPArti**: control 442 of 512, 549, KiCad 61; v46 443 of 513, 556, KiCad 61.

**T27 on ulx3s** (`ulx3s/t27-tie`, `night5/after.sh`, `rr-t27.jar` with `-Dwe.tieDeclared=true`): 494 of 494,
514 vias, length ratio 1.122 (the routing of the control), KiCad 2 open. KiCad's clearance and shorting errors
with RP1 to RP3: of traces or vias 0 (control 11 and 1 short); left the 6 of the footprints' pads against their
bridge. `tieDeclared` on by default (the user); 294 tests pass with it.

**Why blinkSP1 loses.** blinkSP1's median pad pitch is 0.89 mm on a board of 45 x 36 mm: 46 pitches is 41 mm,
0.71 of its diagonal (the mainboard 0.09, Glasgow 0.27), so the price is not cheap for its size. What 46 pitches
changes on every board is that a via is no longer dearer than the dearest over-full gate (`presCap`, 100
pitches). Per stage, over all variants of the nine runs (`scratchpad/blinksum.py`):

| Set | Variants | Complete | Open after the negotiation | Open at the end | Main rounds | Stop by stall |
|---|---|---|---|---|---|---|
| Z5-def | 40 | 14 | 1.07 | 1.10 | 23.4 | 34 of 40 |
| Z5-v30 | 56 | 14 | 2.79 | 1.45 | 19.0 | 55 of 56 |
| Z5-v46 | 64 | 8 | 2.34 | 1.89 | 19.5 | 63 of 64 |
| Z5-v70 | 40 | 13 | 1.90 | 1.50 | 22.2 | 30 of 40 |

Some round has 0 open in 35 of 40 variants (def) and 54 of 64 (v46): the cheap via does not keep the board
from being routed; the negotiation stalls sooner, and the round with the best key it keeps has more open. Tried
on blinkSP1 alone (`blink.sh`, 2 jobs of 4 GB, about a minute a set):

| Set | Variants | Complete | After the negotiation | At the end | Main rounds | Kept results open |
|---|---|---|---|---|---|---|
| B5-defs16 (`neg.stall=16`) | 40 | 15 | 0.62 | 1.23 | 31.1 | none |
| B5-v46s16 (46, `neg.stall=16`) | 56 | 9 | 1.29 | 1.41 | 30.0 | none |
| B5-v46late4 (46 from round 4) | 60 | 10 | 1.23 | 1.53 | 20.4 | none |
| **B5-v46late8 (46 from round 8)** | 36 | 12 | 1.47 | **1.17** | 21.3 | none |

`-Dwe.viaPitches.late=K` (`CostParams.VIA_LATE_ROUND`, `viaLate`; switched in `Ripup.negotiate`): the dear via
for the first routes and the first K rounds, then the cheap one. K 8 brings blinkSP1 back to the dear via's
figures. Owed: the perturbed bench and the mainboard with it, to see that the large boards keep their gain.

**The perturbed bench with `viaPitches.late=8`** (`build/perturb/Z5-v46l8`, `rr-late.jar`, 2026-12-06 10:17 to
10:43; `night5/Z5-v46l8-pall.out`), all variants, against Z5-def and Z5-v46:

| Board | Z5-def | Z5-v46 | Z5-v46l8 |
|---|---|---|---|
| ALU: complete, vias, copper | 36/36, 9.2, 10671 | 36/36, 6.8, 10565 | 36/36, 8.2, 10726 |
| RAM Selector Tree: complete, open, copper | 33/36, 3, 23909 | 35/36, 1, 23429 | **36/36, 0**, 23500 |
| blinkSP1: complete, open, copper | 14/40, 44, 1228 | 8/64, 121, 1083 | **12/36, 42**, 1137 |
| km11g-big | 3/64, 304, 12135 | 14/40, 53, 11642 | **13/36, 40**, 11470 |
| km11g-small | 26/36, 13, 5551 | 29/36, 9, 5313 | 24/36, 22, 5457 |
| omnibone-bareboard | 36/36, 13.0 vias | 12.0 vias | 13.0 vias (as def) |
| ulx3s (old export), open | 9801 | 9815 | 9779 |

Kept results: every run of every board complete (km11g-big 11 open -> 0; blinkSP1 0). The late via keeps the
bench's gains and drops blinkSP1's loss; km11g-small's variants leave more open (22 against 13), its kept
results all complete. Owed: the mainboard and Glasgow (`night6/night.sh`, the night of 2026-12-06 to 07).

## 2026-12-07: the via price with `late`, the mended one (night6)

Jar `night6/rr-via.jar` (c7eb7ea with the mended `viaPitches.late`), `-Dwe.viaPitches=46 -Dwe.viaPitches.late=8`,
against night5's controls (dear via `c`, 46 from the first round `v`). Routed of 1243; the sum of the eight
variants' open connections; KiCad's open connections (of 2358, in nets); vias; length; time:

| Mainboard | Routed | Variants' sum | KiCad open | Vias | Length | Time |
|---|---|---|---|---|---|---|
| seed 0, dear (`mb-n5-c0`) | 1222 | 236 | 20 in 19 | 1912 | 31324 mm | 16069 s |
| seed 0, 46 (`mb-n5-v0`) | 1224 | 216 | 18 in 16 | 1941 | 31355 mm | 12968 s |
| seed 0, 46 late 8 (`mb-n6-l0`) | **1225** | **193** | **15 in 15** | 1898 | 29856 mm | 13961 s |
| seed 1, dear (`mb-n5-c1`) | 1214 | 287 | 28 in 22 | 1896 | 31434 mm | 14892 s |
| seed 1, 46 (`mb-n5-v1`) | **1225** | **195** | 16 in 15 | 1993 | 31633 mm | 12932 s |
| seed 1, 46 late 8 (`mb-n6-l1`) | **1225** | 211 | 17 in 14 | 1966 | 30886 mm | 14234 s |

KiCad's errors are the pairs' skew alone in all six (8 or 9 `skew_out_of_range`).

| Glasgow (of 1334; the control of 1336) | Routed | Variants' sum | KiCad open | Time |
|---|---|---|---|---|
| dear (`glasgow-n5-c`) | 1309 | 269 | 25 in 24 | 9775 s |
| 46 (`glasgow-n5-v`) | **1313** | **247** | **19 in 18** | 7915 s |
| 46 late 8 (`glasgow-n6-l`) | 1308 | 256 | 24 in 23 | 11625 s (four runs beside it, and started again at 22:28) |

**What it says.** Both cheap-via settings beat the dear via on both mainboard seeds (by 20 to 76 in the variants'
sum, a seed's noise being about 25) and on Glasgow. Between 46 from the first round and 46 from round 8 the mainboard
does not decide (seed 0: late better by 23, seed 1: plain better by 16; both inside the noise), Glasgow is better
with the plain 46 (5 connections, 9 in the sum), and blinkSP1 on its outline too (`notes/12-review-fixes.md`: 8 of 9
runs complete against 5). `late` gives the shorter boards (29.9 and 30.9 m against 31.4 and 31.6) and fewer vias.
**Proposed to the user: `we.viaPitches=46` as the default, without `late`**, `late` kept as a switch.
