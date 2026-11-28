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
