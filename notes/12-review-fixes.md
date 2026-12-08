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
