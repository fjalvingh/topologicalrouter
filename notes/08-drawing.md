# The drawing, and why routing results do not converge (2026-11-24)

How the router works is explained in `docs/routing-explained.md`; this note assumes it. It collects what was
found on 2026-11-24 about the step from a legal topology to drawn traces, and about vias. To be extended as the
measurements come in.

## 1. The question

The night of 2026-11-23 to 24 tried six changes to the negotiation and the repair (`07-night-2026-11-22.md`,
"Morning report"). None improved the mainboard. Two of them did improve what the topology stage produced, and the
end result still did not follow. Why?

## 2. Where the open connections come from, by stage

The mainboard, the current code (6167085), three seeds, summed over the eight variants (stage log,
`stats.race[i].stages`):

| | Open after the settle | Drawn: violations | Final | Drawing + repair add |
|---|---|---|---|---|
| seed 0 (`mainboard-pe0`) | 243 | 946 | 320 | 77 |
| seed 1 (`mainboard-pe1`) | 259 | 849 | 329 | 70 |
| mean of seeds 0 to 2 | 239.3 | | 317.0 | 77.7 |

- After the settle, no gate is over capacity. The drawing of that state then breaks **80 to 140 rules a
  variant**.
- The repair turns those into **about 78 more open connections**: a quarter of the final count.
- On the union subset (383 nets round U1) the share is larger: the settle leaves 0 to 9 open a variant, the final
  result 2 to 23. There the drawing is most of what is left open.

## 3. Why that stops convergence

1. **Gains upstream do not reach the result.** The higher price cap ended the negotiation with 10.1 open a
   variant on the union subset against 12.1; `squeeze` left 15 % fewer open after the settle on the mainboard
   (seeds 0 and 1). In both, the drawing and repair added more and took the gain back.
2. **It adds spread.** What drawing and repair add moves between seeds (70 to 136 a variant sum) about as much as
   the whole result does. Which wires break a rule depends on the exact topology, and the repair rips and redoes
   round them: a small change anywhere upstream reshuffles which connections are lost.
3. **The repair does not search.** It narrows the gates near each violation, rips the wires there, re-legalises
   and drops what still breaks a rule. Its short negotiations never beat their starting point on the mainboard
   (0 of 63). It does not weigh alternatives; it subtracts.

The negotiation is the only stage that weighs alternatives, and it weighs them with a count of room that the
drawing later shows to be wrong in places.

## 4. How a legal topology is drawn with violations

Each wire is drawn on its own, pulled taut against discs at the corners of **its own** triangles. A disc's radius
comes from the wires that cross the same gates between it and the corner. Two cases were found by routing random
small boards with the router's own search and drawing code, keeping only boards on which every gate is within
capacity (`docs/img/src/FindMissing*.java`).

### 4.1 A missing disc

![A missing disc](../docs/img/missing-disc.svg)

Wire 4 (purple) and wire 1 (green) run side by side for 14 gates. Purple leaves its pad at the ringed corner and
bends sharply there. That corner is not a corner of any of green's triangles (shaded): green's corridor runs one
triangle further over. So green never gets the 0.4 mm disc it should keep round that point (dashed), and the
traces come 0.344 mm apart where 0.400 is asked.

The drawing's own repair (four rounds) does not mend it: green still misses purple by 0.056 mm, and moving green
has pushed it 0.056 mm into the grey trace on its other side. The room is really not there: the gate count
overestimated it. Purple's turn out of its pad takes room on a diagonal that none of green's gates measures.

The design has a rule for this case (`design.md` 13.1: a trace passing a pad keeps its distance from where another
trace leaves that pad), but it only works when the pad's corners are in the passing trace's own triangles.

### 4.2 A corner touched but no gate crossed

![A wire turning at a corner whose gate it does not cross](../docs/img/untouched-gate.svg)

Here the two traces share no gate at all. Green (wire 3) joins two pads of its own net whose grown outlines merge,
and turns at the notch between them. Purple (wire 4) crosses a gate that ends at that notch. Green touches the
notch but does not cross the gate, so purple's disc there has radius 0. Drawn: 0.267 mm where 0.400 is asked; the
repair leaves it.

### 4.3 The common cause

In both, a trace takes room at a point that no gate counts. Neither the capacity count nor the drawing learns of
it, because both look only at wires crossing the gates a wire itself crosses.

### 4.4 How often, on small boards

2000 random boards of 14 pads and 7 connections each, every gate within capacity (`CountMissing`):

| Drawn | Boards with a violation | Violations |
|---|---|---|
| with no repair | 168 (8.4 %) | 229 |
| after the drawing's own repair | 114 (5.7 %) | 167: 101 trace to pad, 49 trace to trace, 9 crossings, 8 board edge |

These were not sorted by cause, so not all of them are missing discs. The boards are sparse; the mainboard packs
thousands of wires into BGA channels and rows of fine-pitch pads.

## 5. Vias placed during routing

A via's price in the search is the same everywhere (`docs/routing-explained.md`, section 8). The room it takes
from the gates round it is not priced; it only has to fit among the wires already there when it is placed.

**What the diagnosis says.** The diagnosis at the end of the six most recent mainboard runs (`mainboard-pe0/1/2`,
`-sq0/1/2`) lists 172 open connections, about 29 a run:

| An open connection where | Count | Share |
|---|---|---|
| a via placed during routing is among the things in its way | 67 | 39 % |
| one of its too-narrow gates has such a via at an end | 58 | 34 % |
| **one of those gates is empty and too narrow only because of that via** | **14** | **8 %** |
| it needs a via itself and none fits (25 in all): beside a routed via | 9 | 5 % |
| ... beside a via placed before routing | 5 | |
| copper placed before routing (plane vias, dog-bones, ways out) is in its way | 55 | 32 % |

The 14 are the clearest cases: one connection's via directly blocks another's way. Examples from `pe2`: LED6 (the
gap between U1-D21's way out and a via of LED8), /level/Q-S7-5 (between pad RN1102-5 and a via of
/level/Q-S7-6). The 39 % is an upper bound: "in the way" means on the cheapest way left at the end, usually with
several wires, and moving the via might only move the problem.

**What the experiments of the night say.** On subsets, via room matters a lot: `viaRoom` took the `level` subset
from 29 open to 13, `squeeze` from 32.7 to 24.7. On the whole board neither carried over: `viaRoom` lost on the
perturbed bench (two-layer boards live on vias), `squeeze` was neutral on the mainboard over three seeds.

**Not known yet.** How often a via is the cause (moved elsewhere, both connections go in), and how many of the
drawing's violations involve a via.

## 6. Measurements in progress

Built on 2026-11-24, off by default, changing no routing:

- `-Dwe.t1.viaBlame=true`: after the diagnosis, for each open connection with a routed via at a too-narrow gate,
  the via's connection is taken out, the open one is tried, then the removed one is put back elsewhere; the
  outcome is recorded and everything undone exactly.
- `-Dwe.t1.kinds=true`, extended: each drawn violation also sorted by what its two sides are (trace against
  trace, a routed via, a via placed before routing, a pad).

Both checked: 258 tests; with the switches on, the SES is byte-identical to HEAD's on seven bench boards and to
the switches-off run on the `level` subset, a LED/DBG/SB subset and PocketBeagle (`build/eval-2026-11-17/t1/blame/`;
`plan/ViaBlame.java`, `Router.partners`).

**Drawn violations by partner** (the "drawn" stage, summed over the eight variants):

| Run | Violations | trace-trace | (near a via) | trace-routed via | trace-pre-placed copper | trace-pad | involve a via |
|---|---|---|---|---|---|---|---|
| `level`, seed 0 | 410 | 333 | 15 | 25 | 8 | 44 | 42 (10 %) |
| LED/DBG/SB subset (41 nets) | 80 | 57 | | 7 | 7 | 9 | 14 |
| PocketBeagle | 44 | 29 | | 1 | 4 | 10 | 4 |
| union subset (383 nets round U1), seed 0, `--heat 8` | 518 | 368 | 39 | 42 | 30 | 78 | 83 (16 %) |

(The union runs, `t1/blame/runs/{on,off}/union-s0`, 36 minutes each: SES identical with the switches on and off.
The kept result has one open connection with a routed via in its way: it went in when the via's connection was
taken out, which did not go back.)

"Near a via": a trace-trace violation within a via's radius plus the required distance. **Most of what the drawing
breaks is trace against trace; about a tenth involves a via.**

**Taking a via's connection out** (PocketBeagle; `level` and the LED subset end with no case): 31 tries over 16 open
connections. The open connection went in 2 times; the connections taken out went back 0 times. With the gate empty
and too narrow only because of the via: 8 tries, 1 in, 0 both. The same two vias (USB_DC, USBC.ID) stand at the
tight gates of 10 open connections, and lifting them frees none: something else is in the way too. **On these runs
a routed via is rarely the one cause.** The mainboard's own cases (58 of 172) need the union subset (about 45
minutes, 8 GB) or a full run.

## 7. Directions

Two, not exclusive:

1. **Make the count see what the drawing uses**, for example a wire's turn at a point beside another wire's
   corridor, or a via's room. The negotiation, which is where alternatives are weighed, then avoids choices that
   cannot be drawn while it still has other choices.
2. **Make the drawing honour what the count allowed**: give each wire the discs of the corners next to its
   corridor, not only in it, so a settled state is drawn as it was settled.

Next measurement (T9): on the union subset, list each violation the drawing makes of one variant's settled state,
with its gate and wires, and sort them by cause: a missing disc, a corner touched with no gate crossed, a via, or
a count that is simply wrong.

## 8. The night of 2026-11-24 to 25

The user's plan: measure how much of the drawing's loss is the drawing's fault and how much the count's, then fix
the drawing through the night. Jars, scripts and runs in `build/eval-2026-11-17/draw/` (`run.sh JAR NAME PROPS NETS
SEED HEAT`; each build its own jar name: a jar replaced under a running JVM killed the first ulx3s try).

### 8.1 The split: is the room there? (`plan/Cuts.java`, `-Dwe.t1.split`)

For each violation of the first drawing (the "drawn" stage), straight cuts are laid through its place from grown
copper to grown copper (the free space of `Inflate`, routed vias in): every 15 degrees, and from every corner of the
map within 1.5 mm through the place. Two traces a pitch apart cross any segment a pitch apart, so a cut crossed by
more traces than it holds by the count proves the topology cannot be drawn (**noroom**: the count was wrong). Where
no cut is over-full, the room may be there and the drawing missed it (**room**). **closed**: the grown copper either
side overlaps, no room for even one trace. **exit**: at the trace's own pad or via. (A first version with seven
directions only called more cases room: on ulx3s 39 room / 26 noroom with the corner cuts, against 51 / 9 without.)

| Board / subset | Violations | room | noroom | closed | exit |
|---|---|---|---|---|---|
| blinkSP1 | 2 | | | 2 | |
| ulx3s | 68 | 39 | 26 | 1 | |
| `level`, seed 0 | 410 | **342 (83 %)** | 20 | 24 | 24 |

**On the BGA subset the drawing is at fault for most of what it breaks: the topology could be drawn.** blinkSP1's
two are a trace put between two vias whose clearance areas overlap: the count let through a gap with no room.

### 8.2 The drawing's own repair makes things worse (`-Dwe.t1.relaxWhy`, `-Dwe.t1.relaxRounds`)

`Relax.realize` draws, checks, gives the wires of each violation the other's discs there, and draws again, four
times, keeping the round with fewest violations. Violations per round on ulx3s, three variants: 18 20 27 26;
15 16 27 30 30; 8 10 13 13 15. In 7 of 8 variants the round kept is round 0, the drawing before any repair; the
added discs bring crossings. Twelve rounds instead of four change nothing on `level` (one variant 35 -> 33). About
half of the added discs are not honoured by the pull at all (the trace still runs inside them).

### 8.3 Near discs (`-Dwe.t1.near`)

The missing discs given directly: for each trace and each corner of the map (or via of another net) within six
pitches that is not one of its own discs, the distance it must keep by what lies between (the traces of other nets
the straight line from the corner to the trace crosses, counted as `keep` counts them on a gate), where the trace
comes nearer than that and the line runs through free space. Mode 1: these instead of the repair's discs; 2: both.

- ulx3s, first drawing over the eight variants: **81 -> 51 violations** (mode 1); the first repair round now
  improves (18 -> 10, 15 -> 6, 13 -> 6). Mode 2: 74. The pictures (`draw/pics-ulx3s/`) show the missing-disc case:
  a trace bending round a pad corner one triangle outside its neighbour's corridor.
- `level`, mode 1: first drawing 410 -> 374, but **finished 24 -> 51 open** (over the eight variants). Not a gain.
- `level` over seeds 0 to 2 (finished open summed over the eight variants; base 24 / 34 / 30 = **88**):
  near discs alone 51 / 65 / 57 = 173; near discs with the old repair, capped (8.4) 32 / 35 / 55 = 122. **Out.**
  The near discs push traces into pads: the pull keeps a trace off corners only, through discs, so a disc on one
  side can push it across a straight side of a pad on the other (clearance violations grow round by round:
  ulx3s c11 -> c15 while spacing goes 7 -> 0). With the pad exits of other traces as near discs too
  (`-Dwe.t1.nearExits`): ulx3s 77, worse than without.

### 8.4 Why every added disc makes the drawing worse

What each repair round does, by kind (ulx3s, `relaxWhy`, c clearance / s spacing / x crossing):
`18(c11 s7 x0), 20(c15 s3 x2), 27(c13 s1 x13), 26(c13 s0 x13)`. The repair mends spacing and makes clearance and
crossings. Four ways of adding discs were tried; each was worse:

| Change | ulx3s first drawing (8 variants; base 81) | `level` finished, seeds 0-2 (base 88) |
|---|---|---|
| near discs (8.3) | 51 | 173 |
| `-Dwe.t1.cutCap`: the repair passes a disc on along the gate only to wires that come within it, and never puts one on the other side of one there | 81 (no change) | with near: 122 |
| `-Dwe.t1.cutRoom`: a repair disc only where the gate leaves room for it on the far side | 82 | 98 |
| outline neighbours of each gate end as discs (patch `draw/relax-near-nbr.patch`) | 3824 | - |
| `-Dwe.t1.apex`: the far corner beyond the uncrossed side of each triangle, between that side's two discs, radius from the wires cutting the same corner further out and those cutting the apex | 153 | - |

The repair's radii also ran away: `cutAll` gives the disc to every wire beyond on the gate, a spacing more each, so
on a gate of 30 wires the last get discs of 5 to 11 mm round a point they never come near, and wires got discs on
both sides of one point (`level`, mode 2). The pictures of the outline-neighbour discs show spikes: a trace runs
on to a disc and back, so the order of an added disc among the wire's discs matters, and the pull follows any disc
it is given, wherever it is. **The pull (`RelaxKernel`) has no notion of the corridor's sides: a trace stays out of
copper only because its discs are the corners of its own triangles in the order it passes them. Anything added
can drag it out.** A repair of the drawing needs a pull that keeps to its corridor (the gates it crosses, the
sides it does not) as hard, and takes added discs as wishes; patching the disc list does not get there.

Twelve rounds of the drawing's own repair instead of four: no change. **No rounds at all (`-Dwe.t1.relaxRounds=0`):
`level` 82 / 101 / 66 = 249 against 88.** The drawing's repair rarely beats its first drawing on the first call,
but over the many times the router draws a layer it does much of the work; it is worth improving, not dropping.

### 8.5 The router's repair without its negotiation (`-Dwe.t1.gentle`)

After `penalise` narrows the gates at the violations, only `legalise` (what is over-full goes out and is put back
where it fits), no five rounds of negotiation: `level` 46 / 50 / 55 = 151 against 88, and slower (1500 to 1660 s
against 900). The negotiation in the repair earns its keep. Out.

### 8.6 Withdrawing the discs that hurt (`-Dwe.t1.withdraw`)

After each round of the drawing's repair, a wire whose violations went up since the round before loses the discs
the repair gave it, and they are not given again (`withdrawLast`: only those of the last round; worse). On ulx3s
the rounds now end below the first drawing in several variants (15 -> 13, 13 -> 11, 8 -> 7): first drawings 81 -> 74.

`level`, seeds 0 to 2: **the first drawing 410 / 266 / 375 -> 322 / 208 / 310 violations (a fifth fewer, every
seed)**; finished 24 / 34 / 30 -> 21 / 40 / 32 (88 -> 93: the same within the spread). The drawing is better; the
router's repair after it does not carry the gain to the end, as the negotiation's gains of the night before were
not carried. **Perturbed bench (`build/perturb/O-withdraw` against `K-padedge`, 81 runs): routed the same on every
board but km11g-big, which routes more in 2 of 9 (fewer in none); vias and copper alike.** (The wall times of the
set doubled on every board, those with nothing to repair too: the set ran beside three subset runs.)

### 8.7 The repair without ripping what blocks the open connections (`-Dwe.t1.blockers=1`)

Where the losses are, `level` summed over seeds 0 to 2 and the variants (open after each stage): settled 60, drawn
60 (1051 violations), **first repair round 140**, then 114, 87, 60; dropped 97, refined 95, finished 88. The first
round of the router's repair (gates narrowed at the violations, five rounds of negotiation, legalise) more than
doubles what is open; the rest of the pass wins part of it back. With withdrawal (8.6): 60, 60 (840), 123, 95, 91,
64, 110, 98, 93. The switch of the night before that rips the blockers of the open connections only in the main
negotiation, not in the repair's: `level` 42 / 48 / 43 = 133 (with withdrawal 128) against 88. Ripping them in
the repair helps. Out.

### 8.8 The repair's negotiation placing the ripped wires before the open ones (`-Dwe.t1.repairOrder`)

In the repair's short negotiations the connections that were open are placed first, the wires just ripped after,
so the open ones take the room and the ripped ones may not come back (8.7: open 60 -> 140 in the first round).
The other order: `level` 43 / 32 / 37 = 112 against 88. Out.

### 8.9 Keeping each trace in its corridor (`-Dwe.t1.portal`)

After the pull, a wire that carries repair discs is checked gate by gate: it has to cross each of its gates within
the stretch its own discs leave it there; where it does not, the repair disc nearest that point is taken off and
the wire pulled again (three times at most). With withdrawal, on ulx3s: first drawings 65 against 81 (withdrawal
alone 74), the rounds going down (18 15 11; 15 17 16 14 13). On `level`: first drawing 349 / 216 / 320 (withdrawal
alone 322 / 208 / 310), finished 42 / 57 / 37 = 136 against 88. Out.

### 8.10 On the mainboard

Withdrawal (the one change of the night that loses nowhere): `mainboard-wd0`, `-wd1` (seeds 0 and 1, `--heat 8`),
against `mainboard-pe0`, `-pe1` (6167085):

| Run | Seed | Per variant | KiCad open | Settled (variant sum) | First drawing: violations | Wall |
|---|---|---|---|---|---|---|
| `mainboard-wd0` | 0 | **279** (29 29 33 40 33 37 41 37) | **29** | 243 | 913 | 2:12 |
| `mainboard-pe0` | 0 | 320 | 30 | 243 | 946 | 1:33 |
| `mainboard-wd1` | 1 | **328** | **30** | 259 | 802 | 2:08 |
| `mainboard-pe1` | 1 | 329 | 32 | 259 | 849 | 1:24 |
| `mainboard-wd2` | 2 | **272** (33 32 33 42 32 39 36 25) | **26** | 216 | 819 | 1:37 |
| `mainboard-pe2` | 2 | 302 (41 36 48 42 32 28 39 36) | 29 | 216 | 875 | 1:40 |

Better on both seeds (mean 303.5 against 324.5 per variant, KiCad 29.5 against 31), the first drawing with 4 to 6 %
fewer violations. A difference of 21 over two seeds is within what three seeds are needed for; a third seed is the
next run. Slower: the two ran beside subset runs, the base runs did not, so the time is not comparable either.

**The third seed (2026-11-25, `mainboard-wd2`, run alone, the same jar):** 272 against 302 per variant, KiCad 26
open against 29 (signals 22, planes 4: +1V0, EXT_5V and EXT_IN, pe1 had 3 plane opens too), 1225 / 1252 routed
(pe2 1222). Wall 1:37 against 1:40, 18.1 GB resident: run alone, withdrawal costs no time.
**Over the three seeds: 293 against 317 per variant (279 / 328 / 272 against 320 / 329 / 302), KiCad 28.3 against
30.3; better on every seed in both counts.** The seeds' differences (-41, -1, -30) give t about 2 (two degrees of
freedom, not significant by itself). The variants say more: each pair starts from the same settled state (the
settled sums are equal), so the difference is the drawing and its repair only; of the 24 pairs withdrawal leaves
fewer open in 17, more in 4, the same in 3 (sign test on 21, p about 0.007).

# Morning report, 2026-11-25

**Asked:** measure how much of the drawing's loss is the drawing's fault and how much the count's, then fix the
drawing through the night.

**The split (8.1): on the BGA subset 83 % of what the first drawing breaks could have been drawn** (a cut test
finds room in every direction): the drawing is at fault far more than the count. The union subset's violations are
71 % trace against trace and 16 % involve a via; taking a via's connection out rarely frees the blocked one (2 of
31 tries on PocketBeagle, 1 case on the union).

**Why the drawing fails (8.2, 8.4):** the pull keeps a trace off copper only through discs at the corners of its
own triangles, in the order it passes them. Its repair adds discs where the check objects, and every round of it
mends spacing and makes clearance violations and crossings (ulx3s 18 -> 20 -> 27 -> 26): a disc on one side pushes
the trace into a pad or across a trace on the other. Four ways of adding the missing discs (near discs, outline
neighbours, apex discs, a room check) were each worse; the pull follows any disc it is given.

**What works a little: withdrawal (`-Dwe.t1.withdraw`, 8.6).** A wire a repair round made worse loses the repair's
discs. First drawings a fifth cleaner on `level` (every seed), neutral on `level`'s end result, the perturbed bench
the same everywhere and better on km11g-big (2 of 9), the mainboard better on seeds 0 and 1 (279 / 328 against
320 / 329 per variant, KiCad 29 / 30 against 30 / 32). **Recommended: a third mainboard seed, then on by default.**
(Done the same day: seed 2 272 against 302, KiCad 26 against 29; see 8.10.)

**Out (each a switch or patch, all off):** near discs (`we.t1.near`, `nearExits`), `cutCap`, `cutRoom`, `apex`,
`portal`, outline-neighbour discs (patch), the gentle repair (`gentle`), the repair without blockers (`blockers=1`),
ripped first in the repair (`repairOrder`), no drawing repair (`relaxRounds=0`: much worse), more rounds of either
repair (`relaxRounds=12`, `drcRounds=8`: no change). Measurements kept: `we.t1.split` (`plan/Cuts.java`, with
`splitList`, `drawDump` pictures), `we.t1.relaxWhy`, `we.t1.viaBlame`, `we.t1.kinds` by partner.

**Where the losses are (8.7):** the first round of the router's repair more than doubles what is open (`level`: 60
-> 140, variant sums over three seeds); the rest of the pass wins part of it back. Every change to that repair tried
tonight was worse; its negotiation and its ripping of blockers both earn their keep.

**Next:** (1) a third mainboard seed with withdrawal; (2) the drawing's real fix is a pull that keeps to its
corridor (the gates it crosses, the sides it does not) as hard and takes added discs as wishes: patching the disc
list does not get there (8.4); (3) `level` cannot separate changes of the size measured tonight; the union subset
(about 40 minutes a run) or more seeds are needed for the next round of measurements.

**State of the tree:** nothing committed. All switches off by default; 258 tests pass; with them off the SES is
byte-identical to HEAD's on ALU, Micromouse2026PCB, Word of RAM, blinkSP1, km11g-small, omnibone-bareboard (and
ulx3s, checked after the refactor of the cut insertion). `bench.Perturb` now passes `-Dwe.*` switches on to its
runs. All of it as one patch: `build/eval-2026-11-17/draw/night-draw-all.patch`.

### 8.11 More rounds of the router's repair (`-Dwe.t1.drcRounds`, default 4)

Eight: `level` 23 / 36 / 25 = 84 against 88, within the spread (and slower). With withdrawal: 21 / 34 / 32 = 87.
`level` cannot tell these apart (its spread between seeds is about as large as any difference measured tonight).

## 9. A prototype: added discs held to the corridor (2026-11-25, `-Dwe.t1.corridor`)

Every disc added to a wire (the repair's, the near discs) is a wish: from the disc's centre through the trace, the
trace may move only up to the first side of its corridor (a wall, an edge it does not cross, less what it keeps
from it: its extra width at copper, half a spacing at an edge with wires; up to three empty triangles beyond may be
bulged into, `we.t1.corridorEmpty`). A disc that leaves no room is dropped (`Relax.corridorCap`, in `cut`).
Runs: `build/eval-2026-11-17/draw/corr/` (ulx3s), `draw/runs/{corr,corrn1,corrn2,corrwd}` (`level`), jar `we-corr4.jar`.

| | ulx3s first drawing (8 variants) | `level` first drawing, seeds 0 / 1 / 2 | `level` finished (summed) |
|---|---|---|---|
| today's code | 81 | 410 / 266 / 375 | 24 / 34 / 30 = 88 |
| withdrawal | 74 | 322 / 208 / 310 | 93 |
| cap (repair discs) | 82 | 262 / 194 / 257 | 25 / 31 / 28 = **84** |
| cap + withdrawal | | **222 / 173 / 239** | 25 / 42 / 21 = 88 |
| near discs instead of the repair's, capped | **43** | 375 / 277 / 333 | 174 |
| near discs and the repair's, capped | 64 | 279 / 208 / 270 | 103 |

- On `level` the cap drops about 14 000 of the repair's discs a seed and keeps about 5 000: most would push the
  trace beyond an edge carrying other wires (about 9 500), into copper (3 700) or past an empty edge (1 800).
- **The pull itself leaves its corridor:** 1 200 to 5 100 times a seed the trace near a repair disc lies in a
  triangle not of its way (never inside copper).
- **The drawing gets up to 43 % cleaner and the end result does not move** (84 and 88 against 88, within the
  spread). The third time (withdrawal, the night's negotiation changes): what is left open is not decided by how
  many violations the drawing leaves. Next to find out: whether the connections left open at the end are those at
  the "noroom" violations (8.1), where no drawing can help.

### 9.1 The cap fixed, and on by default (2026-11-25, evening)

The first cap counted the side a trace lies on as the side it would run into (a trace touching a pad corner or a
gate exactly): such a disc was dropped though the trace could move away. Found by `LocalRulesTest`
(`aWideTraceIsNoWiderThanThePadItEndsOn`: one connection open with the cap). Fixed: only sides strictly ahead
count, and copper of the trace's own net is no limit. With that 258 tests pass. **On by default**
(`-Dwe.t1.corridor=false` turns it off; the user, 2026-11-25: "Let's keep the cap").

`level` (jar `we-corr5.jar`, runs `draw/runs/corr5`, slow: nine runs shared the machine), per stage, open (violations),
summed over 3 seeds x 8 variants:

| | settled | drawn | repaired 1 | 2 | 3 | 4 | dropped | refined | finished |
|---|---|---|---|---|---|---|---|---|---|
| today's code | 60 | 60 (1051) | 140 (401) | 114 (171) | 87 (65) | 60 (52) | 97 | 95 | 88 |
| first cap | 60 | 60 (713) | 103 (235) | 76 (190) | 65 (71) | 60 (51) | 92 | 87 | 84 |
| **cap, fixed** | 60 | 60 (**717**) | **111** (185) | **79** (131) | 59 (76) | 56 (58) | 88 | 92 | 90 |

The drawing a third cleaner; the router's repair does better in its first rounds with it and ends where it did.
ulx3s: 82 against 81 (its first drawings are not where the cap acts).

**How the work goes on (the user, 2026-11-25):** a step that gets better is kept; then the next step is studied for
why it does not do better with the better input ("less complete routing, more doing the steps one after another").
The next step is the router's repair.

### 9.2 Replaying the router's repair on one input (`-Dwe.t9.replay`)

`Router.routeOnce` is split at the first drawing (`afterDrawn`: the repair, the drop, the second settle, the last
fills). With `-Dwe.t9.replay=NAME:KEY=VALUE,...;NAME:...` each variant saves its state after the drawing
(`Context.snapshot` plus what the repair changes besides: the broken and narrowed lists, the round count, the cost
parameters, each connection's fails, dead flag and weight) and runs `afterDrawn` once per configuration on exactly
that input, going back each time; then the normal run. Settings reach the code through `Context.exp`
(`drcRounds`, `negRounds` so far). Each replay is one line `replay NAME (s) open N violations M: stages` in the
stage log. **Checked:** on blinkSP1 and km11g-small every replay of the default gives the stage log of the real run,
twice in a row; the SES with and without replays is byte-identical (km11g-small).

### 9.3 The router's repair on one input (`draw/runs/rep3`, `we-rep3.jar`)

`level`, 3 seeds x 8 variants, each replay from the same first drawing, stopped after the drop (`stop=dropped`).
The replay of the default gives exactly the normal run's stages (aggregated and per variant).

| Replay | repaired 1 | 2 | 3 | 4 | 5 to 8 | open after the drop (variants with a drop only) | repair time (sum) |
|---|---|---|---|---|---|---|---|
| default (4 rounds, 5 negotiation rounds each) | 111 (185) | 79 (131) | 59 (76) | 56 (58) | | **88** | 1443 s |
| `drcRounds=8` | as default | | | | 48 (45), 48 (43), 46 (43), 46 (43) | **78** | 2101 s |
| `negRounds=10` | 105 (218) | 74 (103) | 61 (76) | 58 (42) | | **82** | 1824 s |
| `negRounds=2` | 137 (225) | 111 (146) | 108 (56) | 87 (36) | | 96 | 1284 s |
| `dropPick=most` (the drop rips the wire in most violations) | as default | | | | | 87 | 1480 s |

On one input a longer repair leaves fewer open after the drop (more rounds levels off near 43 violations). The
night of 2026-11-24 judged twelve rounds "no change" on whole runs, where the spread hid it.

**What the repair's violations are** (the normal path, room check `we.t1.split` at every round, and which of them
stand where one stood in the first drawing with the same wires, `we.t1.splitAll`):

| After | violations | same place and wires as the first drawing | a wire of the first drawing's | room | noroom | closed / exit |
|---|---|---|---|---|---|---|
| first drawing | 717 | | | 542 | 61 | 39 / 75 |
| repair round 1 | 185 | 34 | 51 | 154 | 7 | 3 / 20 |
| round 2 | 131 | 23 | 37 | 116 | 4 | 0 / 11 |
| round 3 | 76 | 23 | 32 | 63 | 4 | 0 / 9 |
| round 4 | 58 | 23 | 35 | 48 | 3 | 0 / 7 |

- **What the repair cannot remove is not a want of room:** 48 of the 58 left after round 4 have room; 3 have none.
- **Most of the repair's violations are new:** after round 1 only 34 of 185 stand where the first drawing broke a
  rule with the same wires; the rerouted wires are drawn and break rules elsewhere. 23 stay through every round:
  the repair does not move those wires.

**Correction:** the sums of "open after the drop" above count only the variants that had something to drop (a
variant whose repair ends clean has no "dropped" line). By what each replay ends with (`replay ... open N`), all 24:
default **120**, `drcRounds=8` **112**, 12 rounds 112, `negRounds=10` 116, 8 rounds with 10 negotiation rounds 115,
`negRounds=2` 143, `dropPick=most` 119 (`draw/runs/rep3`, `rep4`). Eight rounds replayed to the end: finished 87
against the normal path's 90: **the second settle and the last fills take back 5 of the 8.**

### 9.4 Why 23 violations never move: the repair narrows a gate the wire takes no room on

Listed with `-Dwe.t1.splitStuck` (the violations at the same place with the same wires as in the first drawing,
with the gate `penalise` narrows for them; `draw/runs/rep4`): **all 23 after round 4 have that gate at capacity -1
with load 0.** `penalise` takes the gate nearest the violation that the wires share (or, for one wire, any of its
gates) among those with a wire on it (`usage > 0`), and sets its capacity to load - 1. A wire between two pads of
its own net takes no room on that gate (`PlanarMap.gapNet`): the SB bus nets and the level shifters' rows. Its load
there is 0, the gate goes to -1, and the negotiation has no reason to move the wire: the violation stands round
after round, and is dropped at the end. Test: `penLoad=1` (a replay setting), only gates where the wires take room.

**The perturbed bench with the cap on** (`build/perturb/P-corridor` against `K-padedge`, 81 runs;
`draw/perturb-corridor.txt`): routed the same on every board in every perturbation but km11g-big (more in 2, fewer
in 2: neutral); vias and copper alike within their ranges. (Wall times not comparable: the set ran beside three
`level` runs.) The guard holds.

**`penLoad=1` on the same input** (`draw/runs/rep5`, `we-rep5.jar`; by what each replay ends with, 24 variants):

| Replay | violations after round 4 | stuck (same place, same wires) | open after the drop | finished |
|---|---|---|---|---|
| default | 58 | 23 | 120 | 90 |
| **`penLoad=1`** | **12** | **2** | **103** | **77** |
| `penLoad=1`, 8 rounds | 1 after round 8 | | **93** | |

The repair now removes what it could not, and the gain holds to the end (77 against 90 on the same 24 inputs).
With it the extra rounds pay: 8 rounds bring the violations to 1. **On by default** (`Router.PEN_LOAD`,
`-Dwe.t1.penLoad=false` for the old way; replay setting `penLoad=0/1`). 258 tests pass.

**Checked on whole runs** (`draw/runs/plain`, `we-pl2.jar`, no replays): `level` finished **18 / 37 / 22 = 77**
against 88 (today's code) and 90 (the cap alone); per stage settled 60, drawn 60 (717), repaired 124 (194),
89 (130), 63 (36), 44 (10), finished 77. The SES of these runs are those of the runs with replays.
**Perturbed bench** (`build/perturb/Q-penload` against `K-padedge`, `draw/perturb-penload.txt`): the same on every
board in every perturbation but km11g-big (more in 3, fewer in 3); vias and copper alike. The guard holds.

**The replay's one fault:** in `draw/runs/pl` one variant of 24 (seed 0, variant 4) parts at repair round 3 from
the run with replays to the replay from the untouched state; the plain run agrees with the replay from the
untouched state. So a restored state differed there. The order of the open connections and of the connections
is now restored too (`Router.putBack`); whether that was it is not yet checked (seed 1: all 8 variants exact
before and after).

## 10. The night of 2026-11-25 to 26

### 10.1 The mainboard with the cap and `penLoad` (`we-pl2.jar`, `--heat 8`, seeds 0 / 1 / 2)

| Run | per variant | KiCad open (signals / planes) | routed | against `pe` (6167085) |
|---|---|---|---|---|
| `mainboard-pl0` | **310** (30 31 37 42 37 45 44 44) | 30 (30 / 0) | 1220 | pe0 320, KiCad 30; fewer in 4 variants, more in 3 |
| `mainboard-pl1` | **288** (35 37 32 36 35 41 39 33) | 33 (30 / 3) | 1218 | pe1 329, KiCad 32; fewer in 6, more in 2 |
| `mainboard-pl2` | **295** (40 36 37 33 37 38 41 33) | 34 (30 / 4) | 1217 | pe2 302, KiCad 29; fewer in 4, more in 3 |

**Over the three seeds: 298 per variant against 317** (fewer in 14 of 24 variant pairs, more in 8); the kept
result's KiCad count 32.3 against 30.3 (30 / 33 / 34 against 30 / 32 / 29), within the noise of one kept result
(`mainboard-run-noise`); the plane pads left open (0 / 3 / 4) are where the two differ. Wall time a fifth longer
(1:49 / 1:47 / 2:02). pl1 and pl2 pass the new via-to-via check; pl0 does not (10.2).

Per stage, summed over the eight variants (open / violations; a number in brackets: variants that reached the stage):

| run | settled | drawn | repaired 1 | 2 | 3 | 4 | dropped | refined | finished |
|---|---|---|---|---|---|---|---|---|---|
| pe0 | 243 | 243 / 946 | 336 / 379 | 364 / 138 | 375 / 86 | 335 / 28 (7) | 259 (5) | 326 | 320 |
| pl0 | 243 | 243 / **784** | 330 / 281 | 355 / 170 | 367 / 30 | 332 / 12 (7) | 279 (6) | 319 | 310 |
| pe1 | 259 | 259 / 849 | 362 / 201 | 364 / 113 | 363 / 61 | 366 / 40 | 354 (7) | 333 | 329 |
| pl1 | 259 | 259 / **757** | 353 / 181 | 363 / 76 | 364 / 39 | 362 / **29** | 383 | 296 | 288 |
| pe2 | 216 | 216 / 875 | 315 / 341 | 342 / 108 | 352 / 89 | 353 / 43 | 383 | 309 | 302 |
| pl2 | 216 | 216 / **773** | 315 / 288 | 340 / 120 | 353 / 36 | 312 / 18 (7) | 141 (3) | 309 | 295 |

The first drawing has 11 to 17 % fewer violations with the cap (784 / 757 / 773 against 946 / 849 / 875) (as on `level`), the repair ends with fewer, and the end
follows on both seeds. A variant is a quarter slower (5743 / 5759 s against 4682 / 4649).
**But `pl0` has KiCad's first clearance error since w2:** two vias of two nets 0.107 mm apart (CFG_CCLK and JTAG_TMS
at (185.5, 149.6), 35 mm from U1; KiCad asks 0.15). The router's own check said 0 violations, and so did the
independent check. See 10.2.

### 10.2 Two vias too near: Slide takes a via back without a test

**Neither check measures via against via of another net.** `realize.Drc` checks traces against copper (vias are
pads to it) and traces against traces; `io.Check` the same, plus hole to hole (0.307 mm here: fine) and vias in
no-via areas. So nothing objects when two vias come too near.
**Every way a via is placed or moved keeps it apart** (the search's `taken` points, `Context.moveViaTo` at radius +
radius + `widestAny` + 0.02 = 0.67 mm here), **except one:** `Slide` moves the vias of a round one after another,
each tested against where the others are by then; when the check objects, it takes some back with
`moveVia(pad, was, true)`, which tests nothing ("it stood there"). If via B moved, in that round, to beside where
A stood (tested against A's new place), A going back lands beside B. The check does not see it, so the round stands.
pl0's kept variant ends "finished open 30 over 12" (refined: over 0): Slide's round left gates over-full there.
**The bench shows it too:** with the old code, km11g-small's SES has two vias of two nets **0.183 mm apart (rule
0.2)**; nothing reported it. km11g-big 0.208 (legal, but nearer than Slide lets vias stand).

**Fixed (`Slide.goingBack`):** a via taken back takes back with it every via moved that round that stands nearer
to where it stood than `moveViaTo` allows, and so on; where they all stood at the round's start they were apart.
Test `ContextTest.aViaTakenBackTakesBackTheViaThatMovedBesideItsPlace`.
**Bench (`draw/bench-slide`, old `we-pl2.jar`, new `we-slide.jar`):** byte-identical on seven boards; km11g-big and
km11g-small differ by one via each, routed the same (398 / 399, 238 / 238), the via gap 0.208 -> 0.238 and
**0.183 -> 0.236** (km11g-small's old SES fails the check now).
**And the check measures it now (`Check.Measured.viaToVia`):** the copper gap between vias of two nets, less what
their classes ask beyond the rule; with local rules (the mainboard), what the rules ask where both stand
(`Rules.pair` of their sides, the layer that asks most). On the mainboard runs it agrees with KiCad: pl0 fails
(0.107), pl1 / pe0 / pe2 / wd2 pass (the GND / MGTAVTT dog-bones under U1 at 0.186 are allowed by the U1 area rule).
In the JSON as `via_to_via`; the command line says "vias of two nets ... apart" when it fails. 261 tests.
Not done: the router's `Drc` does not measure via against via (it would make the repair act on it); a debug check
`-Dwe.check.vias` (`Context.checkVias`) prints the first change after which two vias of two nets stand too near.
A rerun of pl0's variant 0 alone with it (`draw/runs/vchk0`, `--portfolio 1`): see 10.5.

### 10.3 What the router's repair opens (`-Dwe.t9.newOpen`, `draw/runs/no`, level seed 0, 8 variants)

Per repair round: the connections in a violation going in, and what the round opens and routes again (summed):

| round | in a violation | open before -> after | newly open (of them in a violation) | routed again |
|---|---|---|---|---|
| 1 | 200 | 15 -> 37 | 28 (20) | 6 |
| 2 | 48 | 37 -> 26 | 5 (2) | 16 |
| 3 | 33 | 18 -> 17 | 5 (3) | 6 |
| 4 | 15 | 17 -> 18 | 1 (1) | 0 |

**What the repair opens is mostly the violators themselves** (20 of 28 in round 1): `penalise` narrows a gate of
each, the negotiation moves the wire, and one in ten finds no other way. Round 2 routes 16 back. (The figures are
of the run's SES-identical twin `plain`: the switch only counts.)
Correction to 9.4's per-stage line: those sums left out the variants that skipped a stage (a repair that ended
early, no drop). With each variant's last value carried forward (`draw/corr/stages2.py`): settled 60, drawn 60
(717), repaired 124 / 101 / 95 / 93, dropped 105, refined 84, finished 77. So the refine helps (-21), and the
repair's first round is the costly step (+64 open for 717 violations).

### 10.4 Eight repair rounds (`-Dwe.t1.drcRounds=8`, `draw/runs/r8`, `we-pl2.jar`)

`level`: finished **16 / 34 / 21 = 71** against 18 / 37 / 22 = 77 (fewer on every seed), what the replay had
foretold (9.4: 71). Per stage: rounds 5 to 8 take the violations from 10 to 1 and open nothing (93 open all
through), so the drop has less to drop (98 against 105), refined 78, finished 71. Wall time the same or less
(1189 / 1106 / 943 s against 1198 / 1119 / 1216; the machine was shared).
**Perturbed set with it and the Slide fix** (`build/perturb/R-slide-r8` against `Q-penload`, 81 runs;
`draw/perturb-slide-r8.txt`): routed the same on every board in every perturbation (km11g-big 0 / 9 / 0 too); vias
and copper alike (km11g-big vias 0 to +10 in one run, copper +0.34 % at most). The guard holds.
**8 rounds are now the default** (`Router.Args.drcRounds`, the app's `Settings.drcRounds`; `-Dwe.t1.drcRounds=4`
for the old way). 261 tests pass. On the mainboard: `mainboard-r80`, `-r81` (10.5).

### 10.5 The fix on the mainboard

**pl0's variant 0 alone, old against new (`draw/runs/vchk0` on `we-vchk.jar`, `vchk1` on `we-slide.jar`; `--portfolio 1
--seed 0 -Dwe.check.vias`).** Both route 1220 / 1252 (1887 vias). The debug check prints a pair once, at the
first change that brings it too near: both runs print CFG_CCLK / JTAG_TMS at 0.107 mm "after move of via 13048"
(a trial move of Slide's round, before its test). vchk0 also prints an overlap (-0.060) at (251.8, 190.0)
that a later change undid. **The SES:** vchk0 `ok false ... via-via 0.1071` (the pair stands to the end), vchk1
**`ok true ... via-via 0.1863`** (the GND / MGTAVTT dog-bones the U1 area rule allows; nothing else under the
rule). 342 SES lines differ: the round that took one via back now takes its neighbour back too, and the rest
follows from there.

**The mainboard with the fix and 8 rounds (`mainboard-r80`, `-r81`, `we-r8d.jar`, seeds 0 / 1, `--heat 8`, -Xmx16g)**
against the same seeds without them (`mainboard-pl0`, `-pl1`, `we-pl2.jar`):

| run | routed | KiCad open (signals / planes) | per variant | via-via | wall time |
|---|---|---|---|---|---|
| pl0 | 1220 / 1252 | 30 (30 / 0) | 310 | **0.107 (fails)** | 1:49 |
| r80 | 1220 / 1252 | 30 (30 / 0) | 316 (fewer in 1, more in 1, same in 6) | 0.186 (ok) | 2:02 |
| pl1 | 1218 / 1252 | 33 (30 / 3) | 288 | 0.186 (ok) | 1:47 |
| r81 | 1224 / 1252 | 27 (24 / 3) | 285 (fewer in 4, more in 3, same in 1) | 0.186 (ok) | 2:08 |

KiCad DRC of both: no clearance error (only `skew_out_of_range` 8 / 9, `track_dangling`, `via_dangling`, one
`copper_sliver` on r80). `io.Check` ok on both. r80's kept variant 0 routes as vchk1 (1220, 1887 vias) but
the SES is not byte-identical with it (another portfolio, the same seed).
**Per stage, summed over the 8 variants, each variant's last value carried forward** (`draw/corr/mbstages.py`;
"[n]" = variants that ran the stage):

| run | settled | drawn (violations) | rep. 1 | rep. 2 | rep. 3 | rep. 4 | rep. 5 to 8 (violations) | dropped | refined | finished |
|---|---|---|---|---|---|---|---|---|---|---|
| pl0 | 243 | 243 (784) | 330 (281) | 355 (170) | 367 (30) | 369 (13) [7] | | 381 [6] | 319 | 310 |
| r80 | 243 | 243 (784) | 330 (281) | 355 (170) | 367 (30) | 369 (13) [7] | 371 (7) [4] ... 371 (7) [2] | 379 [4] | 322 | 316 |
| pl1 | 259 | 259 (757) | 353 (181) | 363 (76) | 364 (39) | 362 (29) | | 383 | 296 | 288 |
| r81 | 259 | 259 (757) | 353 (181) | 363 (76) | 364 (39) | 362 (29) | 364 (24), 366 (11) [5], 367 (8) [5], 367 (8) [3] | 374 [5] | 296 | 285 |

The same up to round 4 (the fix touches nothing there). Rounds 5 to 8 take the last violations 13 -> 7 and 29 -> 8
and open 2 and 5 more; the drop then has less to drop (379 / 374 against 381 / 383), but the refine and Slide
make up the difference in both: **finished 316 / 285 against 310 / 288, no change beyond the noise** (on `level`
it was 71 against 77). Two or three variants keep 7 to 8 violations through rounds 5 to 8: they do not move
(not yet looked at; 9.4's kind?). Wall time a tenth more (the variants that ran more rounds; vchk1 shared the
machine for the first hour).
**Where the mainboard loses:** settled 243 / 259 -> finished 310 / 285. The drawing's repair round 1 adds 87 /
94 open for 784 / 757 violations; the refine gives back 62 / 87. As on `level` (10.3) the first repair round is
the costly step.

### 10.6 Morning report (2026-11-26)

1. **The cap and `penLoad` on the mainboard** (10.1): 298 per variant against 317 over three seeds (fewer in 14
   of 24 pairs), KiCad 32.3 against 30.3 (noise), a fifth slower. Kept, as planned.
2. **A real bug found by KiCad on pl0: two vias of two nets 0.107 mm apart** (10.2). Cause: `Slide` took a via
   back without a test beside one that had moved next to its place. Fixed (`Slide.goingBack`); the bench byte-identical on
   seven boards, km11g-small's old result had such a pair too (0.183, rule 0.2). Rerun of the variant: the pair
   gone, routed the same (10.5). `io.Check` now measures via to via (with local rules) and agrees with KiCad.
3. **The repair's opens are mostly its violators** (10.3, `-Dwe.t9.newOpen`): round 1 opens 28 of which 20 were
   in a violation; one in ten violators finds no other way.
4. **8 repair rounds** (10.4): `level` 71 against 77 (every seed), the perturbed bench the same on every board:
   made the default. The mainboard over two seeds: 316 / 285 against 310 / 288, KiCad 30 / 27 against 30 / 33:
   no change beyond the noise (10.5); kept for the gain on `level` and the bench being equal.
5. **Next step, by the way of working** (settled is best, each later step should keep it): the first repair round
   (+87 / +94 open on the mainboard for ~770 violations, +64 on `level`). Questions for the user: should the
   router's `Drc` measure via against via (the repair would then act on it; today only `Slide`'s test and the
   search keep vias apart)? And should the repair, rather than narrowing a violator's gates, first try to move its
   neighbours (the one in ten that has no other way)?
Not committed; 261 tests; patch `draw/night3-all.patch` (+ `Cuts.java`, `ViaBlame.java` untracked).

## 11. The night of 2026-11-26 to 27: the router's repair

### 11.1 What the open connections are (the diagnosis of `mainboard-pl0/1/2`, `-r80/81`, 151 open)

Counted from each run's `why` (the JSON), by what closes the open connection's tight gates:

| why open | count | share |
|---|---|---|
| CHANNEL / CROSSING, gates with wires on them (capacity) | 70 | 46 % |
| RULE: its trace broke a rule and was taken off (the drawing) | 36 | 24 % |
| VIA: the via it needs does not fit | 25 | 17 % |
| empty gates too narrow, each closed by a via placed before or during routing | 10 | 7 % |
| an empty gate between pads of the board | 6 | 4 % |
| a gate narrowed by the repair | 4 | 3 % |

Copper placed before routing (plane vias, dog-bones, ways out) is the only thing closing the way of **2 of 151**;
with routed vias and the VIA cases beside them at most about 20. The morning's "36 of 56 have the router's own in
the way" counted wires and routed vias among many blockers. **T10 (plane vias that give way) is not where the most
is lost; decided with the user: the night goes to the repair.**

### 11.2 The repair's negotiation: neighbours give way (`repRip=excess`), violators first (`repOrder=viol`)

The repair narrows one gate per violation to `load - 1` and negotiates 5 rounds; each round rips **every** wire on
every over-full gate (on the mainboard ~780 gates after the first drawing) and the blockers of the open ones, and
reroutes them all. Most of round 1's violations are new (`level`: 151 of 185), on rerouted wires.
Two replay settings (`Ripup.repRip`, `repOrder`; `Context.repairViolators`, set by `Router.afterDrawn` only while
the repair negotiates; also `-Dwe.t9.repRip` / `-Dwe.t9.repOrder`; defaults unchanged, 261 tests):
- `repRip=excess`: an over-full gate loses only as much as it is over by, the wires in no violation of the
  drawing first, then the shorter: a neighbour gives way, the violators keep their way and get its room.
- `repOrder=viol`: the reroute takes the connections in a violation first, so the one left without room is a
  neighbour.
Runs: `draw/runs/rr` (`we-rr.jar`, `chain10.sh`), `level` seeds 0 / 1 / 2 and the union subset seed 0, replays
`def`, `ex`, `vo`, `both` from the same first drawing.

**First results (`draw/runs/rr`, by what each replay ends with; sums over 8 variants a seed):**

| replay | `level` s0 / s1 / s2 = sum | union s0 | union per variant | repair + rest, union (s) |
|---|---|---|---|---|
| def | 16 / 34 / 21 = **71** | **56** | 4 6 4 7 11 3 14 7 | 11102 |
| ex | 28 / 28 / 36 = 92 | 46 | 5 6 1 5 8 3 8 10 | 7471 |
| vo | 24 / 31 / 22 = **77** | **38** | 3 2 5 6 1 6 12 3 | 4619 |
| both | 31 / 41 / 35 = 107 | 48 | 4 10 3 5 9 2 8 7 | 4536 |

`ex` (and `both`) lose on `level` by a third and give single variants with 11 open: out. `vo` is even on `level`
(+6, two seeds alike, s0 +8) and much better on the union subset (fewer in 5 variants of 8, more in 3), with the
repair taking 40 % of the time. One union seed: union seeds 1 and 2 (`chain11.sh`, replays `def` and `vo`) and
the perturbed bench with `-Dwe.t9.repOrder=viol` (`build/perturb/S-violfirst`, against `R-slide-r8`) started.

**Union seeds 1 and 2 (`chain11.sh`):** def 64 / 85, vo 57 / 55. **Over three seeds: def 205, vo 150** (fewer in
15 of 24 variant pairs, more in 6, same in 3).

**Perturbed bench** (`build/perturb/S-violfirst` against `R-slide-r8`, `draw/perturb-violfirst.txt`): the same on
seven boards in every perturbation; ulx3s better in 2 of 9; **km11g-big worse: fewer routed in 6 of 9, more in 1**
(11 open over the nine against 6, one connection each). By the eight variants' sums (fairer than the kept one):
km11g-big 257 -> 281 (fewer in 5 perturbations by 1 to 3, more in 4 by 2 to 15: mixed, leaning worse; `penLoad`
moved it 225 -> 258 and was kept), ulx3s 9826 -> 9823, km11g-small 7 -> 4, blinkSP1 64 -> 67. Wall times not comparable (the set shared the machine
with two union runs).

**The mainboard** (`draw/chain12.sh`, `chain13.sh`): `mainboard-vo0`, `-vo1`, `-vo2` (`we-rr.jar`,
`-Dwe.t9.repOrder=viol`); the code before the repair is unchanged, so vo0 / vo1 start from the first drawing of
r80 / r81; `mainboard-r82` is today's code with the defaults for seed 2.

**The mainboard with `vo`: byte-identical to r80 / r81** (`mainboard-vo0`, `-vo1`: SES the same, KiCad 30 / 27,
every stage's open and violations the same). The switch acts (the repair's negotiation rounds differ line by
line), but **on the mainboard no round of the repair's negotiation ever beats the state it starts from**: in 166
repair negotiations (r80, r81, vo0, pl2; `scratchpad/repneg.py`) `best` stays at round 0's key every time, the
stall counts 1 to 5, and `negotiate` restores round 0: the state right after `penalise`. Whatever the five rounds do
is thrown away, so their order cannot matter; on the mainboard the repair is in effect `penalise` + `legalise`
(at the prices the rounds left). Each round takes the over-full gates from 3 to 49 to 200 to 500: it rips every
wire on them and the blockers of each open connection (25 to 40 of them, fought over by 60 main rounds already).
On `level` the repair's negotiation pays (8.5: without it 151 against 88; 8.7: without the blockers 133 against
88), so `level` does not show the mainboard's repair; the union subset (where `vo` acts) lies between.
`mainboard-vo2` stopped (it would be `r82`); `r82` (the defaults, seed 2) runs on.

### 11.3 The repair rips the blockers only of what it opened (`repBlk=new`)

`-Dwe.t9.repBlk=new` / replay `repBlk=new` (`Context.repairOldOpen`, set by `afterDrawn` while the repair
negotiates): the blockers of a connection that was open when the routing was first drawn are not ripped in the
repair's negotiation; those of the connections the repair opened still are. `we-bn.jar`, `draw/chain14.sh`:
`mainboard-bn0` (seed 0, the first drawing of r80) and `level` seeds 0 to 2 with replays `def` and `bn`.

**`level` with `bn` (`draw/runs/bn`):** def 16 / 34 / 21 = 71, bn 31 / 39 / 25 = **95**: worse on every seed, as
8.7 found for no blockers in the repair at all. The mainboard `mainboard-bn0` runs.

### 11.4 An over-full gate first loses a wire that fits elsewhere (`repLegal=try`)

On the mainboard the repair is `penalise` + `legalise` (11.2), and `legalise` rips blind: the connection on most
over-full gates (ties: the highest id), then `fill`; what finds no room is open (+87 / +94 in round 1).
`Ripup.tryLegalise` (`-Dwe.t9.repLegal=try`, replay `repLegal=try`), run in each repair round before `legalise`:
each over-full gate (layer, gate id order) tries its wires in turn, those in no violation first, then the
shorter: lifted (`Context.lift`), placed again with room on every gate (`fill`'s search); the first that goes
stays, a try that does not is taken back exactly (`record` / `undo`, `putBack`). A wire moves at most once a call
(the first version moved wires back and forth: km11g-big ran for ever, once out of memory), at most 10 passes.
The plain `legalise` then does the rest. Stage line `repair N: G gates over-full, T tries, moved M wires`.
km11g-big, one variant: 390 / 399 against 388, 435 s against 317. Runs: `draw/chain15.sh` (`we-tl.jar`):
`level` 3 seeds and the union subset with replays `def` / `tl`; `mainboard-tl0` (seed 0, against r80).

**Results of 11.3 / 11.4 so far:**
- `mainboard-bn0` is **byte-identical to r80** (KiCad 30, 316 per variant): with the repair's negotiation always
  thrown away on the mainboard, what it rips cannot matter there.
- `mainboard-r82` (today's defaults, seed 2; the control for seed 2): 1252 connections, KiCad **34** open,
  **297** per variant (38 36 37 33 37 42 41 33), measured ok, no clearance error; again no repair negotiation
  beat its round 0 (0 of 39). Per stage: settled 216, drawn 216 (773), repaired 1 315 (288), ... dropped 359,
  refined 306, finished 297.
- `tl` on `level` (`draw/runs/tl`): **13 / 29 / 24 = 66** against 16 / 34 / 21 = 71 (fewer on two seeds; s2 +3).
  After `level`'s negotiation only 2 to 10 gates are over-full a repair round; `tryLegalise` moves 0 to 6 wires.
- Perturbed bench with `-Dwe.t9.repLegal=try`: `build/perturb/T-trylegal` (2 jobs beside the mainboard run).

**Results of `tl` (morning of 2026-11-27):**
- **The union subset** (`draw/runs/tl/union-s0`, replays on one saved input): **49 against 56** (def). Per repair
  round open (violations): def r1 76 (215), r2 73 (131), r3 75 (99); tl r1 65 (199), r2 63 (85), r3 64 (57).
- **The perturbed bench** (`T-trylegal` against `R-slide-r8`): routed the same on every board (km11g-big one run
  one fewer); **variant sums 217 against 257 on km11g-big**, 5 against 7 km11g-small, 1 against 2 RAM Selector
  Tree, blinkSP1 64 / 64, ulx3s 9829 / 9826 (it routes its planes' pads as open); total 10116 against 10156.
  Wall time 5 to 25 % longer (km11g-big median 623 s against 588).
- **`mainboard-tl0`** (seed 0, against r80 from the same first drawing): **286 per variant against 316**
  (28 31 34 43 33 42 45 30; fewer in 6 of 8), **KiCad 28 against 30** open, 2:07 against 2:08.
  Per stage (sum of the variants): settled 243, drawn 243 (784 violations), repaired 1 **291 (292)** against 330
  (281), r2 314 (106) against 355 (170), r8 329 (18) against 371 (7), dropped 341 against 379, refined 290 against
  322, finished 286 against 316. `tryLegalise` in the variants' first three repair rounds: 729 gates over-full,
  902 tries, 554 wires moved (about 44 of ~55 over-full gates a variant in round 1 mended without ripping).
  **But one defect r80 does not have:** two vias of one net (FPGA-CPMA-DISABLE-L, (155.912, 161.044) and
  (156.067, 160.960), 0.176 apart) with their holes overlapping (our check: holes -0.074 apart, rule 0.25;
  KiCad: `hole_to_hole` warning). No mainboard run before had one. The router keeps a new via off every active
  site (`Paths.taken`), so the suspect is a site that sleeps while another wire puts a via beside it and wakes
  again later. `-Dwe.check.vias` now also reports two vias of one net closer than `holeToHole` (debug only);
  `mainboard-tl0v` (variant 0 alone, `--portfolio 1`, with that check) is run to find the step.
- Seeds 1 and 2 (`mainboard-tl1`, `-tl2`, `draw/chain16.sh`, against r81 285 and r82 297).
- **The cause of tl0's overlapping vias** (`mainboard-tl0v`, `-Dwe.check.vias` with the same-net test, stopped
  once found): in the SES the two vias are one route's, F.Cu -> via -> 0.18 mm on B.Cu -> via -> F.Cu. The search
  keeps a new via off the vias that stand (`Paths.taken`), not off the plan's own other new vias, and
  `Context.commit` did not test them against each other. Such pairs are made in the commit too (the check reported
  pad 6590 / 6591, holes -0.16 apart, at the first commit of wire 331); later rounds happened to rip them;
  `tryLegalise` places wires late and this one stayed. **Fixed** (`Context.OWN_VIAS`, on;
  `-Dwe.t9.ownVias=false` the old way): a new via nearer to an earlier new via of its plan than its drill plus
  `holeToHole` refuses the plan, and `place` plans again without those points. 261 tests; ALU, Micromouse2026PCB,
  Word of RAM, blinkSP1, km11g-small, omnibone-bareboard byte-identical. `mainboard-ov0` (`we-ov.jar`, seed 0,
  `repLegal=try`) after tl1 / tl2.
- **Seeds 1 and 2** (`mainboard-tl1`, `-tl2`, without the own-vias fix): **276 against 285** (r81), **278 against
  297** (r82); KiCad 27 against 27, 31 against 34; measured ok, no `hole_to_hole`, no clearance error.
  Per stage, seed 1: repaired 1 311 against 353, refined 290 against 296, finished 276 against 285; seed 2:
  repaired 1 277 against 315, refined 283 against 306, finished 278 against 297.
  **Over three seeds: 280 per variant against 299** (840 against 898), KiCad 28.7 against 30.3, fewer in 17 of
  24 variant pairs (more in 5, the same in 2); the same wall time. The gain is made in the first repair round
  (about 40 a variant sum fewer opened there) and the refine gives part of it back.
- **`mainboard-ov0`** (the own-vias fix + `repLegal=try`, seed 0, against tl0): measured ok, **no `hole_to_hole`**,
  no clearance error; **283 per variant** (25 31 34 43 33 42 45 30: only variant 0 differs, 28 -> 25), KiCad **25**
  open, 1225 / 1252 routed, 1:38. Over three seeds with tl1 / tl2: 279 against 299.
- Next (`draw/chain18.sh`, after ov0): `level` seeds 0 to 2, one at a time under 4 GB, replays `def`, `n0`
  (`negRounds=0`: the repair without its negotiation, now skipping the call), `tl`, `tn0` (`tl` without it).
- **The repair without its negotiation on `level`** (`draw/runs/n0`, 3 seeds, end open of the variant sums):
  def 16 / 34 / 21 = **71**, n0 42 / 50 / 56 = **148**, tl 13 / 29 / 24 = **66**, tn0 34 / 41 / 41 = **116**.
  Without it the repair opens more in every round and every seed, with `repLegal=try` too; the time about the
  same (1800 to 2400 s a replay set). **The negotiation earns its place where few gates are over-full; on the
  mainboard it is always thrown away (11.2).** So keep it; the question is how to make it gain on the mainboard
  (it explodes 3 to 49 over-full gates to 200 to 500 by ripping all wires there plus the blockers).
