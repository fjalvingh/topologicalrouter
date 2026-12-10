# The review of 2026-12-06 (`improvements-2.md`) and what was mended after it

The review is `improvements-2.md` (commit c7eb7ea); its finding numbers (P1, T3, I1, ...) are used here.
Scratch: `build/eval-2026-11-17/fix1/` (`bench.sh JAR OUT [JOBS]` routes the nine bench boards, `cmp.sh A B`
compares two such runs' SES and times; `pt.sh NAME "PROPS"` a perturbed set with `new3.jar`, `chain.sh` the
evening's sets; `tools/JoinTime.java` times `PairNets.join` alone).

## 2026-12-06, evening: the first fixes

**The jars.** `base.jar` = c7eb7ea. `new1.jar` = the first batch. `new3.jar` = both batches, the via price, the
exit status, the pairs' join and five fixes behind switches that are off. `night6/rr-via.jar` = c7eb7ea with the
via price alone (`night6/via-late.patch`).

**The baseline** (`fix1/base`, 4 at once, 18:09 to 18:21): blinkSP1 11 s, ALU 29, Micromouse2026PCB 4, ulx3s 103,
km11g-small 67, RAM Selector Tree 314, Word of RAM 4, omnibone-bareboard 4, km11g-big 650.

### The first batch: what cannot change a result, and the outline

| Finding | What was done |
|---|---|
| T3 | `TopoState.inconsistency`: `gateOrder.get(e).indexOf(w) < 0` (it threw where it should report; `checkTouched` then throws `IllegalStateException`, which `commit` does not take for a refusal) |
| I1 | `Dsn`: a `boundary` on `pcb` is used only where no boundary on a signal layer is given (blinkSP1's hexagon); test `signalBoundaryIsTheBoard` |
| B1, B2, B3 | `Perturb`: no time limit unless `--timeout S`; a run that throws is a failed row; old `.json`/`.ses` deleted before a run; `--compare` decides by open, shows open and violations of both and names what one side lacks; `./gradlew perturb -Dwe.x=` reaches the runs |
| P1 | `Spatial.apart(line, geometry, d)`: a lower bound on the distance by our own segment arithmetic, asked before JTS's `isWithinDistance` in `Tree.dwithin` and `Drc.Live.check`; wire against wire asks only the wires after it (`dwithin(g, d, from)`); no boxing. Test `SpatialTest` |
| C2, C3 | `Paths.find` skips a last hop that cannot end on the layer; `Search.Found.none` lets `Candidates.layerRoutes` not repeat a search that found nothing |
| P3 | `Paths.seeds` asks the bound before it locates a via point |
| B4 | `--dogbone-depth=N` |
| others | layers of `Pad`, `Obstacle`, `Locals.Area` as an unmodifiable sorted set (not `Set.copyOf`, whose order is not fixed); `RR_WORKERS` that is not a number is an error with its name; `Kernel.roomy` with the lengths its caller has; `moveViaTo` reads the widest trace once |

Tests: 297, all passing. **Bench (`fix1/new1` against `fix1/base`): byte-identical on eight boards; blinkSP1
differs, as meant.** Times, beside a test run on the same machine and so not a measure: ALU 35 s, blinkSP1 19,
km11g-big 731, km11g-small 64, Micromouse 4, omnibone-bareboard 3, RAM Selector Tree 315, ulx3s 113, Word of
RAM 6.

**blinkSP1 on its own outline.** The DSN gives the board twice: a rectangle on `pcb` and the hexagon on
`signal`; the larger won. In `fix1/base` 143 of 4835 trace points and 1 of 40 vias lie outside the hexagon, the
board 58/58, the race's variants open 0, 0, 1, 1. With the hexagon (`fix1/new1`): **57/58**, 38 vias, 0 points
and 0 vias outside, eight variants open 1, 3, 2, 4, 5, 5, 5, 3, no violation. Its figures in the earlier
perturbed sets (the via price's "loss" on it among them) were measured on the rectangle.

### The second batch (speed, byte-identical)

| Finding | What was done |
|---|---|
| P5 | `Search.own`: one entry for both kinds of search of a net (`OwnKey` without `through`); the pads by net split in the board's pads (made once a map) and the via sites (made again when the sites change), merged |
| P4 | `Kernel.viaPoints`: where the column of vias is long, the first index by a table of equal steps (`firsts`, `searchSorted(a, first, perX, v)`) in place of the halving; test `KernelTest.searchSortedFromTheTableIsTheHalving` |

Tests: 298, all passing (with the via price and the exit status).

**Time, old against new.** No quiet machine this evening (the perturbed sets ran), so one pair only:
km11g-big with `base.jar` and `new3.jar` side by side, 4 workers each, beside a perturbed set of 7 jobs
(`fix1/ab/`, 18:46 to 19:05): the SES byte-identical; `base.jar` 18:57.7 wall, 4356 s of processor time;
`new3.jar` 17:44.7 and 4174 s: 6.4 % less wall, 4.2 % less processor. The profile promised more (15.5 % of
km11g-big in the distance tests, 4.5 % in the halving, 4 to 6 % in `Search.own`); under this load the figure
says little. **Owed: the nine boards one at a time on a quiet machine.**

### The via price that is switched late (R5, N4)

`viaPitches.late=K` switched in the main negotiation only, at round K: a variant whose negotiation ended
sooner kept the dear via to its end, and `adopt` never took the price over, so everything after the race (the
escapes, the diagnosis, the second settle) searched with the dear via. Now `CostParams.late()` makes it cheap
(once; `lateDone`), `Ripup.negotiate` calls it from round K in every negotiation, `Router` after the main
negotiation, and `Kept.viaLate` carries it to `adopt`. Without the switch nothing is changed.

`night6/rr-via.jar` at the defaults (`fix1/viajar` against `fix1/base`): **byte-identical on all nine.** With
`-Dwe.viaPitches=46 -Dwe.viaPitches.late=8` against `base.jar` with the same (`fix1/via/`): blinkSP1 and ALU
the same SES (both on the old outline of blinkSP1: `rr-via.jar` has no outline fix). `night6/night.sh` uses it
for all four runs (the old one: `night.sh.before-via-fix`); c7eb7ea's sources are bfc3be2's, so the pairs run
loses nothing. What the fix can change tonight: the mainboard's and Glasgow's variants all pass round 8, so
their negotiations are as they would have been; the steps after the race now search with the cheap via.

### The exit status

`rr` returned 0 for a complete routing and 1 for an incomplete one, whatever the check of the SES said. Now 3
where the written SES breaks a rule (the user, 2026-12-06: "definitely exit non-0 on a failed run"), 1 clean
but incomplete, 0 complete and clean, 2 a wrong command line (`docs/using`). `DumpRoute` writes the status in
its JSON and does not exit with it, so the bench scripts see no change.

### Pairs: the join (X1)

`JoinTime` (`PairNets.join(board)` after reading Glasgow, 29 pairs, 2559 pads, one thread):

| Jar | `join` |
|---|---|
| `base.jar` | **1075.2 s** (again, beside other runs: 1163.5 s) |
| `new3.jar` (the bounding boxes) | **115.4 s** |
| `new4.jar` (and the own pad buffered once a lead) | **110.9 s** |

The review's X1 put the 1052 s that Glasgow's pairs run spends outside its race on the join: it is the join.
The profile of `base.jar` (56 572 samples, `fix1/join/part.jfr`): 99.5 % in `lead`, 91.8 % in `between`, 85.6
% the `hull.distance(q.shape)` of `between` called from `lead` from `fanIn`: the full distance to every pad
within 8 mm, for every way of every lead of every place. Mended: `between` and `portFree` skip a pad whose
bounding box is farther than the clearance asked (a lower bound of the distance), and ask the layers once.

What the join made, written out by `JoinTime` (`fix1/join/*.dump`: the line for the log, every pad with its
shape, the pairs left out, the wide nets, the rules' vias and widths): `base.jar` and `new3.jar` byte for
byte the same; `new4.jar` the same but for the identity hashes of arrays in the text (fewer buffers made, so
other numbers handed out). What is left of the 111 s (`fix1/join/new3.jfr`, 12 279 samples): `lead` 97.5 %, in
it the `difference` of the lead's copper and its own pad about a third, `Geo.buffer` 26 % (11 % the own pad's,
since hoisted), `between` 18 %, the edge's `covers` 10 %. Not taken further: the join is now 2 of the corner's
46 minutes.

### The perturbed sets of the evening (`fix1/chain.sh`, `new3.jar`, 7 jobs of 6 GB; `fix1/chain.out`)

**`R-def`: the defaults** (18:43 to 19:24, 2489 s; the control of the sets after it). Against `Z5-def`
(night5's control): **all 72 runs of the eight boards other than blinkSP1 byte-identical** (every SES
compared), so both batches, the via price's code and the five fixes whose switches are off change nothing
there. blinkSP1, now on its hexagon:

| blinkSP1 | `Z5-def` (the rectangle) | `R-def` (the hexagon) |
|---|---|---|
| kept results: routed of 58 | 58 in all 9 | 57 (55 to 58): **2 of 9 runs complete**, 1 open a run (0 to 3) |
| variants run, complete | 40, 14 | 72, 2 |
| open over all variants | 44 (1.10 a variant) | 283 (3.93 a variant) |
| vias, copper of the complete variants | 39.9, 1227.9 | 40.5, 1206.5 |
| violations | 0 | 0 |
| wall a run | 15.4 s | 26.2 s |

It was the bench's board that "completes at the defaults and loses with a cheap via"; inside its own outline
it is a board the defaults do not complete, and every figure on it before this evening is of another board.

**`R-v46l8`: `-Dwe.viaPitches=46 -Dwe.viaPitches.late=8` with the mended `late`** (19:24 to 19:51, 1622 s),
against `R-def`; `Z5-v46l8` is the same switches before the fix (and blinkSP1 on its rectangle).

What the fix of `late` changed (`Z5-v46l8` against `R-v46l8`, every SES): **nothing on seven boards** (63
runs byte-identical); ALU differs in 5 of its 9 runs (a negotiation that ends before round 8), over its
variants 8.4 vias and 10 721 mm against 8.2 and 10 726: nothing to see; blinkSP1 differs by its outline.

Kept results (`--compare`): complete where the control is, and km11g-big 396/396 in all nine (control: 1
open a run, 6 of 9 better), copper -6.5 %, 314 s a run against 871; RAM Selector Tree +12 vias, copper -0.7 %;
km11g-small +9 vias, -1.7 %; ALU and the three small boards as the control. No violation anywhere.

Over all variants (`tools/pall.py`), the figures of `Z5-v46l8` again on the eight boards (RAM Selector Tree 36
of 36 complete against 33, km11g-big 13 of 36 against 3 of 64, km11g-small 24 of 36 and 22 open against 26
and 13), and:

| blinkSP1, on its hexagon | `R-def` | `R-v46l8` |
|---|---|---|
| kept results: routed of 58 | 57 (55 to 58), 2 of 9 complete | **58 (57 to 58)**: 4 runs better, 5 the same, none worse |
| variants run, complete | 72, 2 | 52, 6 |
| open over all variants | 283 (3.93 a variant) | **104 (2.00 a variant)** |
| copper of the kept results | | -2.1 % (-9.7 to -1.7) |
| wall a run | 26.2 s | 16.2 s |

**The via price no longer loses on blinkSP1: on the board's own outline it gains there too.** The loss that
`late` was made for was measured on the rectangle (`Z5-v46` 8 of 64 complete against 14 of 40). 
**blinkSP1 alone at other prices** (`Perturb --boards blinkSP1`, `new3.jar`, 19:55 to 20:00; `R-b-*`):

| blinkSP1, on its hexagon | Runs complete of 9 (routed of 58 by run) | Variants, complete | Open a variant | Vias, copper (complete variants) |
|---|---|---|---|---|
| `R-def` (170 pitches) | 2 (57 58 57 57 55 57 57 58 56) | 72, 2 | 3.93 | 40.5, 1206.5 |
| `R-v46l8` (46 from round 8) | 5 (57 58 57 58 58 57 58 58 58) | 52, 6 | 2.00 | 39.5, 1190.2 |
| `R-b-v46l4` (46 from round 4) | 7 (58 58 58 58 58 57 57 58 58) | 68, 9 | 2.50 | 37.6, 1149.4 |
| **`R-b-v46` (46 from the start)** | **8** (58 58 58 58 58 58 58 57 58) | 44, 13 | **1.52** | 37.0, 1170.5 |
| `R-b-v30` (30 from the start) | 8 (58 57 58 58 58 58 58 58 58) | 48, 12 | 1.73 | 39.9, 1088.7 |

**On the board's own outline the cheap via from the first round is the best of them, and `late` only takes
away from it.** The reason `late` was made (blinkSP1 losing with a cheap via) was the rectangle's. What is
left for `late` is whatever the night's mainboard and Glasgow runs show against night5's `-v` runs (46 from
the start); on the bench, `Z5-v46` against `Z5-v46l8` was: RAM Selector Tree 35 of 36 against 36, km11g-big 14
of 40 against 13 of 36, km11g-small 29 of 36 against 24, ALU 6.8 vias against 8.2.

**`R-hist`: `-Dwe.x.hist=true` (T1)** (19:51 to 20:27, 2142 s), against `R-def`. No violation anywhere.

| Board | Kept results: better / same / worse of 9 | Variants complete | Open over all variants |
|---|---|---|---|
| blinkSP1 | **5 / 4 / 0** (58 (57 to 58) against 57 (55 to 58)) | 7 of 48 against 2 of 72 | 149 (3.10 a variant) against 283 (3.93) |
| km11g-big | **4 / 5 / 0** (open a run 0 (0 to 2) against 1 (0 to 3)); 589 s a run against 871 | 8 of 56 against 3 of 64 | 249 (4.45) against 304 (4.75) |
| RAM Selector Tree | 0 / 9 / 0 | 35 of 36 against 33 | 1 against 3 |
| km11g-small | 0 / 9 / 0 (all complete) | **18 of 36 against 26** | **26 against 13** |
| ulx3s (old export) | 3 / 5 / 1 | | 9796 against 9801 |
| ALU, Micromouse, Word of RAM, omnibone-bareboard | 0 / 9 / 0 | as the control | 0 |

No kept result is worse but one of ulx3s; the two boards the defaults do not complete gain; km11g-small's
variants lose (differences of this size between two sets of that board are common: 26, 29 and 24 of 36 in
`Z5-def`, `-v46`, `-v46l8`). The fix is a correction (a price charged at the place it was earned), so what
it had to show is that it does no harm; the mainboard, where vias come and go most, is still to be run.

**`R-hold`: `-Dwe.x.hold=true` (N1)** (20:27 to 21:06, 2350 s): **all 81 SES byte-identical to `R-def`.** The
held connections are filled by the first legalise only in the later tries of the second settle, which the
bench does not reach (or reaches with nothing held that fits). The bench cannot judge it: it needs a board
with repairs after the drawing (the mainboard, Glasgow).

**`R-paths`: `-Dwe.x.paths=true -Dwe.x.restore=true -Dwe.x.catchUp=true` (C1, C5, T5)** (21:06 to 21:44,
2266 s): **all 81 SES byte-identical to `R-def`.** The stale paths, the stale pads-by-net and the transitions
not brought up to date never reach a result on the bench.

**Where the six switches stand after the evening.** `x.hist` changes the bench and does no harm there (two
boards better); `x.hold`, `x.paths`, `x.restore`, `x.catchUp` change nothing on it; `x.viaApart` changes
nothing where all vias have one size and two connections on Glasgow's corner with pairs. None can be judged
further without the mainboard (several seeds) or Glasgow. The five that change nothing on the bench are
corrections of state the code already believes it has; whether they go in as plain code on that ground, or
wait for a mainboard night, is the user's.

The machine was free again at 21:44 (46 GB available), the night's waiter running.

## 2026-12-06, 22:26: the night's Glasgow run killed, by my timing runs; started again at 22:28

The user gave the machine over ("The machine is yours"); I took the last time I had seen (21:52) for the
time it was and started four runs to time old against new code "before the night's runs at 22:15"
(`fix1/quiet.sh`: km11g-big and RAM Selector Tree, each with `base.jar` and `new5.jar`). It was 22:25: the
night's four runs had started at 22:15 with 46 GB free and take 44.4 GB (three mainboards 8.9 GB each,
Glasgow 17.7). At 22:26:33 the kernel's out-of-memory killer killed Glasgow's JVM (`journalctl -k`: "Out of
memory: Killed process 352919 (java) ... anon-rss:17056004kB"), 11 min 25 s into its run. The three mainboard
runs were not touched.

Done at once: my four timing runs stopped (22:27; 27 GB available after), the killed run's files kept
(`night6/killed-2226/`), **Glasgow started again at 22:28** with the same command, jar and directory
(`glasgow-n6-l`, outside `night.sh`, whose summary reads `night6/glasgow-l.out` when the mainboards end). Its
result is the one that was planned, about 13 minutes later. No timing was got.

The lesson (also in the memory notes): `date` first, before anything that depends on the hour; and nothing
beside an agreed set of runs that fills the machine.

**After the night's runs** (`night6/after.sh`, started by `night6/after-go.sh` when `night.sh` has ended
and Glasgow is gone; jar `night6/rr-0c584cd.jar` = 0c584cd; the night's via switches): `mb-n6-a0` (seed 0,
nothing more: must be `mb-n6-l0` byte for byte, and is the first mainboard run with the state check that
reports, T3), `mb-n6-x0`, `-x1` (seeds 0, 1 with `x.hist`, `x.hold`, `x.paths`, `x.restore`, `x.catchUp`,
against `mb-n6-l0`, `-l1`), and `glasgow-n6-x` (the same five, against `glasgow-n6-l`) only where 52 GB are
available; nothing where fewer than 34 are. Results: `night6/after.out`.

## 2026-12-06, 22:45 to 23:00: the documentation and the comments without the Python; the night's gaps filled

**The user:** "Remove references to python except in the root page, where we refer to that code as the inspiration.
We do not need to repeat that everywhere, and all documentation must stand by itself." And of the kill at 22:26:
"mistake understood, no harm done. Do make sure to make the most of the time available in the night."

**Documentation.** `docs/architecture/index.md` rewritten in the code's own terms (the 25 "design N.N" citations
gone; what a citation carried is written out: `Barrier`'s closure, `TopoState`'s rule, `Select`, the relaxation's
funnel, "admissible"). The other pages, `README.md` and `DEVELOPMENT.md` likewise; left are `docs/index.md`'s one
line of history and the same line at the README's start. `tools/docs-check.sh`: OK.

**The comments of the code** (three agents, one part of the sources each, brief `jd/brief.md` in the session's
scratchpad): 99 files, comments only. Checked with a scratch tool that strips comments and white space and compares
with `HEAD`: no code differs but three lines changed on purpose (the test names `spanningTreeTakesEqualWeightsInOrder`
and `theBoardIsDrawnInItsColours`, and `bench.Perf`'s table header without "(section 16)"). Main and tests compile.
**Left, being behaviour and not comment:** `Dsn.readDsn`'s message names the error as Python would (`IndexError`,
`KeyError`, `TypeError`: `Dsn.pythonName`; `IoTest` holds the words); `Settings.NAMES` are the names with underscores;
identifiers `pyMin`/`pyMax`/`pyRepr`/`pyList`; about 40 comments in `app` that explain a colour or a layout by Qt (a
public library, exact where a test asserts Qt's values); `tools/pairs.py` in `plan/Pairs.java` (this project's own
tool). The tests run in the night (`night6/test-go.sh`, result in `night6/test-go.out`).

**The night's gaps.** Beside `night.sh` and `after.sh`, each started with `nohup setsid`, none beside a full machine:

- `night6/gap.sh` (→ `gap.out`): when Glasgow (`glasgow-n6-l`) has ended and the mainboards still run, three corner
  runs at U8 with pairs (`u8/ahead.sh`: 15 GB, about 40 min) of a trial for the turn-back plans (`notes/11-pairs.md`,
  the evening's entry): jar `u8/rr-ahead.jar` = 0c584cd with `u8/via-ahead.patch` (worktree `../rr-turn`),
  `-Dwe.pairs.viaAhead=COS`: for a joined pair's net the search is offered no via point at which the straight way in
  from its pad and the straight way on to the goal turn sharper than COS. Runs `ca-off` (must equal `cp3`), `ca0`
  (COS 0), `ca5` (COS -0.5), each with `we.placeLog`. A trial to measure, not a choice: the user chooses how.
- `night6/test-go.sh`: the tests, after `gap.sh`. `after.sh` waits for both.
- `night6/late.sh` (→ `late.out`): after `after.sh` (about 06:30) the corner runs if `gap.sh` could not make them,
  then the bench's times old against new, one run at a time (`fix1/quiet1.sh`, `fix1/quiet1/`; the timing owed).

## 2026-12-07, morning: the night's first batch ran; my queue behind it did not (a waiter of mine)

**What ran:** `night.sh`'s four runs, to their end (Glasgow 01:42, the mainboards 02:14; `night6/night.out`,
`night6/glasgow-l.out`; journaled in `notes/09-stock-taking.md` and `notes/11-pairs.md`).

**What did not run: everything queued behind it** (`gap.sh`'s corner runs, the tests, `after.sh`'s three mainboards
and Glasgow with the corrections, `late.sh`'s timing). The machine stood idle from 02:14 to 08:57, six and three
quarter hours. **Why (my mistake):** the waiters wait with `pgrep -f 'java.*glasgow-n6-l/rr.jar'`, and `pgrep -f`
matches the whole command line of every process. The shell from which I started `test-go.sh` (a `A && B && nohup
setsid bash ... &` list, which bash runs in a subshell that lives as long as its last command) carried that very
pattern in its command line, as part of the text I had it write into `after.sh`. `gap.sh` waited for it, `test-go.sh`
for `gap.sh`, `after.sh` for both, `late.sh` for `after.sh`. **The rule from it:** a waiter tests for a run by its
pid or by a file the run writes at its end (`time.txt`, the `rc` line), never by `pgrep -f` on a text that a
script, an editor or a shell may also carry; and a queue is checked once after its first hand-over, not left unseen.

**08:57:** the user asked for news. Stopped the waiters (`after.sh`, `after-go.sh`, `gap.sh`, `late.sh`: no run was
among them) and the stuck shell; the tests then ran: **298 tests, no failure** (`night6/test-go.out`, 08:57 to
09:07), on the tree with the comments rewritten and the messages and names made standard (the user, 00:18: "Yes,
make the names standard. We have no users yet. Commit after."): `Dsn.readDsn`'s message gives Java's own message of
what was missing; the application's "No such file: ..." and "No permission to read the file: ..."; `firstMin`,
`firstMax`, `inQuotes`, `nameList` for `pyMin`, `pyMax`, `pyRepr`, `pyList`. **Still owed, to be agreed for a
window:** `after.sh` (45 GB, about 4 hours), the corner runs (`u8/ahead.sh`, 15 GB, 40 min), `fix1/quiet1.sh`.

## 2026-12-07, 09:50 to 12:59: the mainboard with the current jar, and with the five corrections (seed 0)

Two runs side by side (agreed with the user, 18 GB together), jar `night6/rr-0c584cd.jar`, both with
`-Dwe.viaPitches=46 -Dwe.viaPitches.late=8 --seed 0` (`t28/mbx.sh`; outputs `night6/mb-n6-a0.out`, `mb-n6-x0.out`).

| Run | Routed | Sum per variant | Vias | Length | KiCad open | Time |
|---|---|---|---|---|---|---|
| `mb-n6-l0` (the night; 8e0a897's jar) | 1225/1243 | 193 [19, 18, 26, 26, 19, 37, 32, 16] | 1898 | 29856 mm | 15 in 15 nets | 13961 s |
| `mb-n6-a0` (0c584cd's jar) | 1225/1243 | 193 (the same) | 1898 | 29856 mm | 15 in 15 nets | 10987 s |
| `mb-n6-x0` (+ `we.x.hist/hold/paths/restore/catchUp`) | 1221/1244 | 202 [25, 30, 23, 21, 24, 32, 24, 23] | 1966 | 31128 mm | 21 in 19 nets | 11307 s |

- **`mb-n6-a0` equals `mb-n6-l0` byte for byte** (`cmp` of the SES): `we.placeLog` and the reporting state check
  change nothing, and the mainboard routes the same from one run to the next. No `IllegalStateException` in either
  log; KiCad: 9 `skew_out_of_range` in all three, nothing else.
- **The times are not a comparison:** the night's run shared the machine with three others, these two with each
  other and the corner runs.
- **The five corrections on one seed: 4 fewer routed, 6 more open by KiCad, sum 202 against 193, 68 more vias,
  4 % more length.** One seed moves the sum by about 25 either way, so this is not a verdict; it is no gain either.
  The variants move apart differently (the worst is 32 against 37, the best 21 against 16). Owed before a
  conclusion: seed 1 (`mb-n6-x1` against `mb-n6-l1`: 1225, sum 211, 17 open), and Glasgow with them.

**16:44, seed 1 with the five corrections** (`mb-n6-x1`, the same jar and switches, alone on the machine but for
corner runs; `night6/mb-n6-x1.out`):

| Run | Routed | Sum per variant | Vias | Length | KiCad open | Time |
|---|---|---|---|---|---|---|
| `mb-n6-l1` (the night) | 1225/1243 | 211 | | | 17 | |
| `mb-n6-x1` (+ the five `we.x.*`) | 1221/1243 | 207 [31, 25, 26, 20, 31, 20, 26, 28] | 1973 | 30806 mm | 21 in 18 nets | 10355 s |

No `IllegalStateException`; KiCad 9 `skew_out_of_range`, nothing else. **Over the two seeds the corrections gain
nothing on the mainboard:** the sum 202 and 207 against 193 and 211 (inside one seed's noise), but the best
variant, which is the result, has 4 fewer routed and 6 and 4 more open by KiCad both times. They are corrections
(the code does what it says), not improvements: whether they go in as plain code is the user's to decide, knowing
this; Glasgow with them is still owed if the answer hangs on it.

## 2026-12-07, 17:00: the user's decisions; `viaPitches=46` the default; the Qt comparisons out

The user: commit the day; `we.viaPitches=46` the default without `late`; the five corrections stay switches; "remove
the Qt comparisons because that too has no bearing at all on the code base" (`notes/decisions.md`).

- **The default:** `CostParams.VIA_PITCHES` 46 (0: the price before, 170 pitches); the switch pages and
  `notes/state.md`. One test failed with it, `aBallOfTheSecondRingIsRoutedFromItsWayOut`: "the way out of via141 is
  not drawn". Looked at (scratch `WayOut`, the test's board at 46 and at 0): at 46 the connection of that net joins
  the way out on the back part-way (at 22.18, 18.57; the way out runs to 23.5, 18.5) and the way out is drawn as
  far as the join, the rest left off; the board is routed in full and clean. The test asked for the line to reach
  the way out's end; it now also takes a line that ends nearer that end where a trace of the net ends on it.
- **The comments of `app`** (ten files) and `AppTest` say what the code does without naming Qt; the test
  `padColoursAreTheLighterLayerColours` (was `...AreQtsLighter...`). The theme's colours are still called Breeze's:
  that is what they are.
- Tests: 298, none failing (17:13 to 17:21). `tools/docs-check.sh`: OK.
- **Owed by the new default:** a control of the perturbed bench (`build/perturb/R-def` is of 170 pitches).

## 2026-12-07, 23:02 to 23:50: `N-def`, the perturbed bench at the new default (46 pitches)

`build/perturb/N-def` (`night7/rr-195b257.jar`, 81 runs at 3 jobs, 2920 s): **the control from now on**. Against
`R-def` (170 pitches), median (range), no violation in either:

| Board | Routed `R-def` | Routed `N-def` | More / same / fewer | Vias | Copper | Wall, s |
|---|---|---|---|---|---|---|
| ALU | 409 / 409 | 409 / 409 | 0 / 9 / 0 | 7 (2 to 9), now 5 (4 to 6) | +0.40 % | 38.4, now 22.3 |
| RAM Selector Tree | 400 / 400 | 400 / 400 | 0 / 9 / 0 | 61 (53 to 82), now 70 (49 to 83) | -1.77 % | 316.6, now 297.6 |
| blinkSP1 | 57 (55 to 58) / 58 | 58 (57 to 58) / 58 | 7 / 1 / 1 | 38, now 36 | -5.62 % | 26.2, now 12.8 |
| km11g-big | 395 (393 to 396) / 396 | 396 / 396, all nine | 6 / 3 / 0 | 324, now 329 (301 to 374) | -6.13 % | 870.8, now 309.9 |
| km11g-small | 246 (240 to 248) / 248 | 244 (243 to 247) / 247, none open in either | 0 / 9 / 0 | 223, now 228 | -4.67 % | 95.3, now 83.1 |
| omnibone-bareboard | 33 / 33 | 33 / 33 | 0 / 9 / 0 | 13, now 12 | -2.10 % | 4.3, now 4.0 |
| ulx3s | 206 (205 to 207) / 590 | 205 (204 to 206) / 590 | 0 / 7 / 2 | 155, now 158 | -0.01 % | 154.4, now 122.5 |

Micromouse2026PCB and Word of RAM unchanged (no vias). The times are of 3 jobs beside two large runs against 7
jobs then: not a timing. km11g-big complete on all nine and blinkSP1 on most is the gain the default was chosen for.

## 2026-12-08, 04:52 to 05:36: the bench's times, old against new (`fix1/quiet1.sh`)

`base.jar` (c7eb7ea) against `new5.jar` (0c584cd), one run at a time, **not on a quiet machine**: the mainboard
(`mb-n7-pa0b`, heat 8) ran beside it, load 15 to 20. Every SES identical.

| Board | Wall old, s | Wall new, s | User old, s | User new, s |
|---|---|---|---|---|
| ALU | 32.20 | 28.80 | 150.44 | 144.66 |
| Micromouse2026PCB | 4.04 | 4.58 | 33.92 | 36.76 |
| RAM Selector Tree | 382.31 | 262.38 | 1170.77 | 891.02 |
| Word of RAM | 4.80 | 5.21 | 38.29 | 40.81 |
| km11g-small | 71.23 | 65.84 | 360.64 | 322.60 |
| omnibone-bareboard | 3.58 | 3.52 | 32.85 | 32.59 |
| ulx3s | 111.30 | 105.93 | 397.52 | 384.50 |
| km11g-big | 797.64 | 713.32 | 3492.45 | 2973.07 |

The large boards are faster (RAM Selector Tree 31 % of wall, km11g-big 11 %, 15 % of user time), the small ones
within the noise of a loaded machine. blinkSP1 is not in it (its outline changed between the jars).

## 2026-12-08, 06:00 to 07:58: the mainboard at the plain default (46 pitches), seeds 0 and 1

`mb-n7-d0`, `mb-n7-d1` (`night7/base.sh`: `rr-195b257.jar`, no switch, `--heat 8`, `-Xmx16g`, 18.0 GB resident,
1:41:03 and 1:36:10):

| Run | Routed | Open a variant | KiCad open | Vias | Length |
|---|---|---|---|---|---|
| `mb-n7-d0` (seed 0) | 1224 / 1243 | 216 | 18 in 16 nets | 1941 | 31355 mm |
| `mb-n7-d1` (seed 1) | 1225 / 1243 | 195 | 16 in 15 nets | 1993 | 31633 mm |
| `mb-n6-l0` (46 with `late=8`, seed 0) | 1225 / 1243 | 193 | 15 in 15 nets | 1898 | 29856 mm |
| `mb-n6-l1` (46 with `late=8`, seed 1) | 1225 / 1243 | 211 | 17 in 14 nets | 1966 | 30886 mm |

Routed and KiCad's open are those of `mb-n5-v0` and `-v1` (46 from the start, the night of 2026-12-05: 1224 / 1225,
18 / 16), as they should be. **These two are the mainboard's baselines at the default.** KiCad's skew errors (8, 9)
are the pairs routed as single nets, as in every run without pairs.

## 2026-12-09, day: the review's correctness findings not yet handled, and T30

The user: "Focus on the things that improve correctness/bugs, and after that promising the largest gain", then "I
accept your plan". Under the day's limit (16 to 18 GB for all runs). Every change has a unit test unless said.
Scratch: `build/eval-2026-11-17/day9/` (the jars `rr-a` to `rr-d`, `recheck.sh`, the tools `Recheck` and `Probe`).

### T30: another pair's wide trace in `PairTune.near` and `clear` (latent)

`PairTune.near` and `clear` take the wide nets not yet split (`wides`) and draw each narrow in its necks' cores
(`PairNets.cutAt`, `wideAt`), as `PairCheck.breaks` does since d4a894c. **The fault was latent**: each pair's wide
wires leave `lines` at its turn in the split loop, so none is left when `lengthen` runs (it passes no wides); only
`clear` (vias set apart, copper laid outside the room) could have refused falsely, and no log of the night says
so. So it is **not** why `mb-n8-f3`'s ETH_TRD2 is "not tuned: no room beside the shorter trace for its meander":
the same message stands without the neck (`mb-n8-p0` PCIE_REFCLK, `-p1` MPU_PCIE_RX). No whole run is owed for
it. Test `PairTuneTest.anotherPairsWideTraceCountsNarrowInItsNeck`.

### R4, I5, R2: the window's routing, unreadable KiCad files, a failure in the race

- **R4.** A job of the window (`Session`) gave the router ready-made cost parameters, scaled by the pitch of the
  board before the router's own preparation; the command line gives the overrides by name, and the router scales
  them on the board as routed. Now `Session.routerArgs` does as the command line (`overrides`, `options`, `seed`,
  `drcRounds`, `workers`); `Settings.costParams` is gone. Test `SessionTest.theJobsCostSettingsGoToTheRouterByName`.
- **I5.** A `.kicad_pcb`, `.kicad_pro` or `.kicad_dru` beside the DSN that cannot be read was skipped in silence:
  the board was routed without its custom rules or pad clearances. Now each is named in a `WARNING:` line with
  what the board is routed without (`Design.kicadProblems`; the command line and the window's log). `--kicad-pro
  FILE` with no such file is a wrong command line (status 2); one that cannot be read is an error (status 1) that
  names `--edge-clearance`. Tests `IoTest.aKicadFileThatCannotBeReadIsSaid`, `aProjectFileNamedThatIsNotThereIsAnError`;
  a callout in `docs/using/`.
- **R2.** A variant of the race that threw was seen only when every variant before it in order had ended (up to
  the whole race's time, hours on the mainboard). `Parallel.run` with a stop flag takes results as they end: a
  failure sets the flag, the others stop at their next look, the failure is thrown. Without a flag (every other
  caller) nothing changes: which exception a caller sees must not depend on timing. Test
  `ParallelTest.aFailureEndsARunWithAStopFlagAtOnce`. **Open, the user's:** should a variant that fails be dropped
  with a warning, the race going on with the others? Now the run ends.

### I3: what the independent check did not measure

`io.Check` measured vias against via keepouts, other vias and holes only. Added: every via against pads and fixed
copper of other nets (with local rules: per layer, the pad's own clearance, the via's), plain keepouts, the board
edge; traces and vias off the board are counted (`outside`); the width is judged per segment. The line with the
measures names what broke ("; a via 0.0500 from a pad or copper of another net (rule 0.2)", "; N traces or vias
off the board") and **gives the place of a gap that breaks a rule** (" [trace-trace: A and B on F.Cu at (x, y)]").
The JSON's `measured` has `via_to_pad`, `via_to_edge`, `via_to_keepout`, `outside`. Test
`RouterTest.theCheckMeasuresViasAgainstPadsKeepoutsAndTheEdge`.

**Every stored session measured again** (`day9/recheck.sh`, three at a time, 4 GB each; `rr-a.jar`, then the final
check `rr-c.jar`: `recheck-a.out`, `recheck-c.out`): the two mainboard baselines, Glasgow, ulx3s (`t27-tie`),
CPArti, the 81 of `build/perturb/N-def`, the 109 of PCBWorld `n5-v46`: **195 sessions, 195 OK**, none with copper
off the board. The smallest via to pad: Glasgow 0.1017, ulx3s 0.1283 (rule 0.127), CPArti 0.1300, the mainboard
0.1594 (via to edge 0.4000). No false alarm, and nothing the old check had let through. (ulx3s `n5-v46` measures
VIOLATIONS today, trace-pad -0.0434, only because `tieDeclared` became the default after that run and the board is
read differently; OK with `-Dwe.tieDeclared=false`.)

**A fault of the check found by it: an area's rule goes by the trace's copper, not its centre line.** The logs
of `mb-n8-f1` (neck) and `mb-n7-pa0b` already ended `-> VIOLATIONS` (trace-trace 0.0528 and 0.0762, rule 0.15)
while KiCad had no clearance error; nobody had read that line. With the place: `/mpu/ETH_TRD1_N` and
`Net-(J1601-MXCT2)` on F.Cu at (47.622, -68.871) in `f1`, `SB1` and `/mpu/ETH_TRD2_N` on B.Cu at (43.345,
-68.541) in `pa0b`: both at the top edge of `NECK_JACK` (y = -68.88). In `f1` a 0.205 mm trace of the pair leaves
the area, its centre line just outside, its copper inside, 0.1028 from the other trace, where the area asks 0.1
and the class 0.2. KiCad's `intersectsArea` holds for a track when its copper touches the area; `Check.measureLocal`
took the areas at the centre line. Now it takes them from the segment's copper (`rules.maskOf(buffer(seg, width /
2), layer)`). With it `mb-n8-f1`, `mb-n7-pa0b`, `mb-n8-k0`, `mb-n8-p0` measure OK, and nothing else changes: the
195 sessions give the same figures as before, digit for digit. Test `LocalRulesTest.theCheckTakesATracesAreasFromItsCopper`
(the mainboard's rules: a trace 0.01 outside the area is held to 0.1, 0.12 outside to 0.2).
**Not looked at:** the router's own drawing check may take areas by the centre line too. Where an area asks
**more** than elsewhere, a trace with copper in it and its centre line outside would break KiCad's rule; the
mainboard's areas ask less or the same, so it has not shown.

### T3's rest and N3 (the diagnosis)

- **T3.** `Context.commitPlan` catches `IllegalArgumentException` beside `Refused`: which of those are refusals
  in all but name is not known, so the catch is not narrowed; under `-Dwe.check.local=true` they are now counted by
  message and printed at the end ("local state check: commit took N kinds of argument error for a refused plan").
  The next mainboard run with the check on gives the list.
- **N3.** A pair's plan refused because it would turn back at a via was diagnosed "there is room for it now".
  The refusal now leaves a note (`Context.TURNS_BACK`), and the diagnosis says "its via does not fit (a pair
  routed as one would turn back at it)". No unit test; to be seen on the next pairs run.

### X5: the pairs' copper

- **`viaHalf` was not a number for a wide gap**: the root's argument is negative when half the pitch is above
  the reach times the root of 2, and the pair's via got no size. `PairNets.viaTurn` gives 0 there. Test
  `PairTuneTest.theViasSpacingForATurnIsANumberForAWideGapToo`. No board of ours has such a pair.
- **A meander's bump was not held off the other stretches of its own wire** (the wire was skipped whole): the
  shorter trace is the one inside the turns, where outward points into the turn. Now the stretches before and
  after count, at a trace's clearance (grown to the sides only: the subsets, below). Test `PairTuneTest.aBumpKeepsOffTheOtherStretchesOfItsOwnWire`: without the
  mend its bump lies 0.027 mm from the way back (centre to centre), with it 0.4 or more.
- **Vias set apart where a pair turns were not tested against the areas that forbid vias.** Now a pair whose via
  comes into one is left open with that reason ("its vias, set apart where it turns, come into an area that
  forbids vias"). No unit test.
- **The report measured the lengths with the pads of the board as routed**, on which a joined pair's own pads are
  gone, so a trace's piece inside its pad counted; the tuning and KiCad do not count it. Now with the given
  board's pads. No unit test (the mainboard's reports will show whether a figure moves).
- **A lead joined straight stayed in the list of reasons** (`why`), see `11-pairs.md` of today.

### I2, I4, G5

- **I2.** A DSN's `string_quote` other than the double quote (blinkSP1: `'`) was not honoured: the names kept
  their quotes (the session wrote `(net "'IR-A1'"`), and a quoted name with a space fell apart. `Dsn.parseSexpr`
  now reads with the declared character from where the file declares it; `Design.quote`; the session quotes its
  names with it and says so (`(parser (string_quote ') (host_cad weaveengine))`; for the double quote the session
  is as before, byte for byte). Test `IoTest.theFilesOwnQuoteCharacterIsHonoured`. **blinkSP1's session changes**
  in its names (not in its routing: below).
- **I4.** `hasNetclass('Power')` failed for a net of several classes (written as one name, "Power,Default"), and
  `!hasNetclass` held where it should not. `Dru.hasClass` holds for the whole name or any part. No board of ours
  has both such a class and custom rules (five bench DSNs have the classes, none a `.kicad_dru`). `NetClass ==`
  is left comparing the whole name. Test in `LocalRulesTest.theRulesFileIsReadWithItsUnitsAndConditions`. The
  finding's other parts (an area not found under `!`, more than 64 areas) are not done.
- **G5.** On a board of one layer every pad counted as a through pad, so a pour round other nets' pads was kept
  as a plane and its net not routed. `Pours.through` is false on a one-layer board. Test
  `PoursTest.onABoardOfOneLayerAPourRoundOtherNetsPadsIsAFlood`. No board of ours has one layer.

### T9, a first step: where a trace broke a rule

An open connection whose trace broke a rule now says where: "its trace broke a rule there: spacing (0.6388 mm
where 0.715 is asked) on F.Cu at (x, y), with a trace of ..." (`Diagnosis.Open.layer`, `x`, `y`; the JSON's
`why[].at`). Over four baseline runs "broke a rule" is 20 of the 58 causes of open connections; the places are
what a minute-sized subset round each is cut from. Test in `ContextTest.aConnectionTakenOffForARuleSaysWhichRule`.

### The tests and the bench check

**The tests:** 313 before X5, I2, I4, G5 (11:42 to 11:50), **317 with them, no failure, no error** (11:50 to
11:58, `day9/tests2.out`); T9's step after that: `ContextTest` 21, passing.

**The bench check** (`bench-cb/run1.sh day9 nolate`, 11:58 to 12:10, one board at a time, `day9/rr-e.jar` against
last night's `nolate`, 5deaa20): **eight of nine SES the same byte for byte**; blinkSP1's differs in its quotes
only (I2: `(net 'IR-A1'` where it was `(net "'IR-A1'"`, `(net 'BLUE'` for `(net "BLUE"`, the `string_quote` in
its parser line): with every quote taken out of both the two are the same text, so its routing is unchanged, and
it measures OK. **A stored blinkSP1 session from before today measures VIOLATIONS against the board as read
now** (its net names carry the quotes, so a net's trace and its own pad count as two nets:
`N-def/blinkSP1__base.ses` "trace-pad -0.0750 ['IR-A1' and IR-A1 on Top at (-1.450, 15.000)]"): the nine
blinkSP1 sessions of `build/perturb/N-def` are good for their counts, not for measuring again.

### The pairs' subsets with the day's jar (`day9/neck3.sh`, `neck4.sh`; as `night8/neck2.sh`)

The nine pairs alone (`mb18.nets`; `nkoff0` without the neck, `nk0` to `nk2` with it) and the J1604 subset (`jn0`
to `jn2`), two at a time, `-Xmx4g`, each SES against last night's (`night8/neck2`).

**First with `rr-e.jar` (11:59 to 12:15): every one of the seven differed**, the counts and every pair's report
line the same (38/39 and 117/118 routed, 9 routed as a pair). In each SES one trace of 2 to 8 pairs had moved: the
meander on the shorter trace, the same number of points, shifted along its stretch by 0.10 to 0.25 mm (ETH_TRD0_N
in `nkoff0` 1.70). **My mend of the meander against its own wire did it**: the stretch before, grown with a round
end, reached along the meander's own stretch for a trace and its clearance past the bend, and a bump's first
corner starts a radius before its place, inside that: every meander at the margin was refused and tried further
on. Nothing wrong came of it, but it moved copper for no reason and took room a short stretch may not have. Now
the own stretches are grown to the sides only, with flat ends (`PairTune.ownStretch`): a bump that turns toward
the stretch before is still refused (the test's hairpin), one that goes on straight past the bend is not.

**Then with `rr-f.jar` (12:16 to 12:30): all seven SES the same as last night's, byte for byte** (125 to 127 s
and 279 to 302 s a run, 4.9 to 5.2 GB). So on the pairs' subsets, with and without the neck, the day's changes
move no copper; the bench check above holds for this jar too in all but the meander, which acts only with pairs.
None of the seven logs has a pair's plan refused for turning back (N3's note is still to be seen), and none ran
with the state check on.

**The tests on the final tree** (12:16 to 12:25, `day9/tests3.out`): **317, no failure, no error.**

## 2026-12-09, 14:00: the user's answers; a variant of the race that fails is left out

The day's work is committed (2af6767). The user's answers to the six questions: "1: Commit work. 2: Mainboard runs
for the night. 3: I do not understand. 4: Explain. 5: Drop and continue. 6: Yes" (1 the commit; 2 the whole
mainboard baseline with the day's jar; 3 the neck in every area but `NECK_U1`; 4 R3; 5 a variant that fails; 6
T10). 3 and 4 were explained again and wait for an answer.

**A variant that fails is left out (5).** `Router.variantTask` takes a `RuntimeException` of its variant (not
`Parallel.Stopped`): the whole of it goes to the error stream at once ("variant 3 failed and is left out of the
race:" and the trace), and the variant hands back its number and the failure in place of a routing.
`routePortfolio` leaves it out of the race and of `Stats.race`, and keeps a line for it in the new `Stats.dropped`
("variant 3 of 8 failed and is left out: java.lang.IllegalStateException: text (Class.method(File.java:123))").
The command line prints each as a `WARNING:` line after the line of the count; `DumpRoute` writes `stats.dropped`.
When every variant raced has failed (through every heat) the run fails with the failure of the first by number.
An `Error` (the memory ran out) is not taken: it ends the run at once, as R2 made it (`Parallel.run` with the
flag), so the heap dump and the end come when it happens. Why this keeps the result the same on every run: an
exception of the router's own code comes from the same input every time; memory running out does not, so it is
not a reason to go on with fewer variants.

Tests: `RouterTest.aVariantThatFailsIsLeftOutOfTheRace` (an event sink that throws for variant 1 of 3: the line,
the two others with the keys they have in a race where none fails, the best of them kept, the check clean),
`aRaceWhoseEveryVariantFailsFails`, `theCommandLineWarnsOfAVariantLeftOut` (omnibone-bareboard through
`Cli.route`: the `WARNING:` line, the session written). A callout in `docs/using/` under the options. Not done:
the window shows the line only in the error stream, not in its log.

Also: `PairNets.launch`'s Javadoc stood above `isShort` (a compiler warning); moved to its method.

## 2026-12-09, 14:30: R3, the race takes 8 variants on every machine (the user: "R3: yes, do it")

With no `--portfolio` the race took `min(8, workers)` variants: 2 on two cores, 8 on eight, none with `--workers
1`, so the routing kept depended on the machine. Now `Router.routePortfolio` takes all of `VARIANTS` (8;
`Options.FAST_VARIANTS`, 2, with `--fast`) whatever the workers, and the workers decide how many of a heat run
at once: `Parallel.run(..., Math.min(heat.size(), workers), ...)` (it passed `heat.size()`, so `--workers 1
--portfolio 8` ran four threads with four copies of the context; with one worker the heat's variants now run one
after the other on the caller's thread). A heat is the same variants as before (`Options.heat`), so which heats
are raced before one has connected everything is the same with any workers. What changes: a machine with fewer
than 8 workers, and `--workers N` below 8, route 8 variants where they routed N and take that much longer;
`--portfolio N` and `--fast` are the way back. Nothing changes with `--portfolio 8` (the bench, every stored run)
or on a machine with 8 or more workers.

Test `RouterTest.theRaceIsTheSameWithAnyNumberOfWorkers` (8, 1, 2 and 3 workers: 8 variants with the same keys
under `raceAll`, the same polylines with and without it; 2 variants with `fast` and one worker). The texts:
`Options.portfolio`, the command line's help, the window's setting ("8 variants (2 when fast)"), `docs/using/`
(the two rows), `docs/architecture/` (the rule of the workers).

## 2026-12-09, 22:00: R3 and `--heat`: the workers cap a heat

Seen when starting the night: since R3 a heat runs `min(heat, workers)` variants at once (before: the whole heat,
whatever `--workers` said). The whole-board runs were always started with `--workers 4 --portfolio 8 --heat 8`;
with the day's jar that would run a heat of 8 four at a time, about 3 hours a run and not 1:40. `night9.sh` now
says `--workers 8 --heat 8` (the routing is the same with any number of workers; `mb-n9-d0` / `-d1` against
`mb-n7-d0` / `-d1`, which had 4 workers, check that on the whole board too). Said in `docs/using/` (the row of
`--heat`), the help text and `CLAUDE.md`'s mainboard command.

## 2026-12-10, 03:50: the night's baseline with the day's jar (`mb-n9-d0` / `-d1`, `day9/night9.sh`)

`day9/rr-h.jar` (2af6767 and the afternoon's: a failed variant left out, R3), the whole mainboard at the
defaults, seeds 0 and 1, `--workers 8 --heat 8`, `-Xmx16g`, the state check on, two at a time from 22:02:

| Run | Routed | KiCad | Time | Resident | Measure |
|---|---|---|---|---|---|
| `mb-n9-d0` | 1224 / 1243 | 18 open in 16 nets, skew 8 | 1:51:49 | 18.03 GB | OK |
| `mb-n9-d1` | 1225 / 1243 | 16 open in 15 nets, skew 9 | 1:49:28 | 18.11 GB | OK |

**Both SES files are those of `mb-n7-d0` / `-d1`, byte for byte.** So the day's correctness changes and R3 change
no routing of the mainboard, and 8 workers at heat 8 give what 4 workers at heat 8 gave before R3. (The time:
1:50 against 1:40 the night before, with a third run of 9.5 GB beside them.)

**T3, the list asked for:** `commit` took one kind of argument error for a refused plan in every run of the
night: "no room for a via site at this point of the triangle" (`Sites.createMap`), 9253 times in `-d0`, 9161 in
`-d1`, 6846 to 7783 in the four neck runs. Nothing else is caught there, so the catch can be narrowed to that
one refusal (to do: make it a `Refused`).

**T9, the places:** an open connection whose trace broke a rule now says where, on a whole run. `-d0` has 2:
+1V8 C1512-1 to C1514-1, spacing 0.5662 mm where 0.601 is asked on B.Cu at (172.806, -127.768) with a trace of
LED10; /mpu/ETH_TRD0_P J1601-11 to J1603-12, spacing 0.2536 where 0.406 on F.Cu at (56.438, -73.190) with
ETH_TRD3_P. `-d1` has 6: MD-DIR-L Q401-6 to U401-21, a crossing on B.Cu at (175.737, -207.502) with /level/G-F4-2;
INHIBIT J1-AP2 to U201-19, spacing 0.3014 where 0.351 on B.Cu at (221.819, -213.822) with DATA0-L; /mpu/MPU_3V3
C1602-2 to J1603-78, clearance 0.1697 where 0.296 on F.Cu at (111.122, -99.380) with pad J1603-82; FPGA-STROBE
U202-3 to U1-N22, clearance 0.2027 where 0.251 on B.Cu at (221.016, -191.377) with pad U202-2; /mpu/ETH_TRD2_N
J1601-2 to J1603-9, spacing 0.2618 where 0.406 on B.Cu at (52.028, -78.740) with ETH_TRD3_P; /mpu/ETH_TRD1_P
J1601-4 to J1603-4, spacing 0.2966 where 0.406 on B.Cu at (56.482, -78.102) with ETH_TRD1_N. Three of the
eight are the Ethernet pairs at the jack J1601 (routed as single nets here), asked 0.406 mm apart.

**N3:** no pair's plan refused for turning back ended as a diagnosis in the four neck runs read so far; the
note is still unseen.

## 2026-12-10, 11:05: a crossing with no place stopped a variant (`Drc.crossingAt`)

In `mb-n9-s0` (T10's trial on the whole mainboard, `14-own-vias.md`) variant 1 of 8 ended in
`IllegalStateException: getX called on empty Point` at `Drc$Live.check`, in the drawing after the negotiation.
The check calls two pieces crossing by the predicate and takes the place from the overlay's intersection; for
two lines that meet in less than the overlay's snapping keeps, the intersection is empty and its interior point
has no coordinates. The line is as old as the check (both `Drc.check` and `Drc.Live.check`); the night's ten
other whole runs did not meet it, and the race left the variant out with its `WARNING:` line. Mended: where the
overlay gives nothing, the place is the middle of the shortest line between the two pieces
(`Drc.crossingAt`, used by both checks). A run that does not meet the case is unchanged by it. No test: the
case needs two lines the predicate and the overlay disagree on, which I could not construct by hand.
