# The user's decisions

What the user decided or laid down, newest last within each part, with the date; quoted where the words were
written down. A later decision replaces an earlier one: change the line, do not add a second. The journal entry of
the day has the reasons and the measurements.

## The goal and the way of working

- **The goal is a router that can route boards like the mainboard, not the mainboard itself.** A mainboard problem
  gets a general fix from geometry or capacity, never a default tuned to one board. The router itself recognises
  what is open (`plan.Diagnosis`) and acts on it.
- **The router stays deterministic**, with no cut-off that depends on timing (2026-11-08). A change meant only for
  speed gives byte-identical SES on every bench board; a change of the routing is judged over perturbed runs.
- **Results should not jump between runs** (2026-11-23, T1): "Lottery wise it would be ok if the run time would
  vary with the seed, but one would hope the results would be more similar." One mainboard run moves by about 25
  per variant between seeds: compare over several seeds.
- **Step by step** (2026-11-25): a step that gets better is kept; then the next step is studied for why it does not
  do better with the better input.
- **Faster tests first** (2026-11-27): tests of minutes before more fixes (`-Dwe.stopAt=drawn`, subsets,
  PocketBeagle).
- **The common boards route fully first** (2026-11-28); what is known to make the mainboard (a lot) worse goes
  behind a switch; the mainboard is the next phase and must not get worse. A board routed in full is a gain even
  without a gain on the mainboard.
- **A fix of a plain fault is on by default** (2026-12-01): "fixed but … switched off by default, that does not
  seem proper"; the switch is the way back.
- **A change that is more precise should give better results** (2026-12-02); where it does not, "either the change
  is wrong or the change exposes another problem. It is better to know what."
- **History is git's, not files'** (2026-12-03): documents of the past (the port, its comparisons) are deleted.
- **To-do items are numbered** (2026-11-23): "we should start to number todo/postponed items so we can more easily
  refer to them"; a number is never used twice.

## Rules for runs and files

- **Ask before anything that runs more than 30 minutes** (the mainboard, perturbed sets), and before nights; a
  night or a window is used as agreed then.
- **Memory**: every run at most `-Xmx8g` (2026-11-19); a mainboard at `--heat 8` may have `-Xmx16g` when memory is
  free (2026-11-21). **While the user works, all runs together "not more than about 16GB"** (2026-12-01).
- **Every test and routing run has `-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=DIR`** (2026-11-19).
- **KiCad files are never edited by hand**, only copies with the `.kicad_pro` beside them; **the omnibone source
  repository is never written to** (a copy is in `build/eval-2026-11-17/ref/`).
- **Commit only when asked.**
- **ulx3s's hole clearance is 0.2** in `boards-large/ulx3s.kicad_pro` (2026-12-02, set through pcbnew): the copy's
  0.25 was KiCad's default, not the designers' rule.
- **The CPArti copies stay out of git** (its repository states no licence; ignored since 2026-12-03).

## The router's behaviour

- **Widths** (2026-11-22): "Trace widths cannot be reduced except as defined earlier, as a single trace to a single
  component, or as part of a rule." "Narrowing inside a courtyard is fine, as long as it ends in there; a 2mm trace
  should not narrow there, pass through, and widen to 2mm." The trunk keeps its width; a branch to one component
  necks along its own way (T7).
- **Every signal ball of a ball-grid part leaves its footprint** (2026-11-21, T6). The ways out are for finishing
  open connections by hand, not for the count (2026-11-23): on by default, `--no-breakout` per board, not adaptive.
- **A power net's balls of an array are each joined from outside it** (2026-11-22, option (a)).
- **An end is narrowed only where something is near only if a needless narrowing shows** (2026-11-23, T16).
- **Withdrawal stays off** (2026-11-25): "its effect seems to be marginal"; the work goes to the drawing itself.
- **On by default** (2026-11-29): `severity`, `bridge`, early exact at 5 um. **Off**: `exact`, `exitEdge`, round
  corners.
- **`padArcs` on, the margin 0.001** (2026-12-01); the margin stays 0.001 (0.003 is revisited "with more proof",
  2026-12-01 and 12-02).
- **`--fast`** (2026-12-01): "-fast disables those slow optimizations and allows more traces open, while its absence
  indicates that the router needs to do its utmost". A member of the full set must be slower but never worse. Round
  corners stay out of both, a `-D` switch.
- **On by default** (2026-12-01): `bridge.merged`, `endsAlways`, `viaWideEnd`, `neckShut`; (2026-12-02):
  `grownBase`, `endsLeast`, `cornerCut`, and a ball-grid part with corner marks taken for an array (`arrayMarks`).
- **The order of the width family** (2026-12-01): the via case, then necking.
- **After the exact passage, the routed via at the rule** (2026-12-03), done the same day.
- **`viaPitches=46` is the default, without `late`** (2026-12-07). **The five `we.x.*` corrections stay
  switches** (2026-12-07): they gain nothing on the mainboard.
- **No comparisons with other programs or toolkits in the comments** (2026-12-07, of the Qt comparisons in `app`):
  "remove the Qt comparisons because that too has no bearing at all on the code base".

## The project

- **The name is RubberRouter, `rr` for short** (2026-12-03); WeaveEngine is the Python project it came from.
- **The aim is a KiCad plugin**, not Freerouting (2026-12-03).
- **The documentation in `docs/` is published on the user's website** (2026-12-03), https://etc.to/software/rubberrouter/,
  included from GitHub once the repository was made public ("there is no secret there"); "so that it will be
  updated when needed", it is rebuilt after a push that changes `docs/` (`CLAUDE.md`). Only how the router is used and how it works goes there;
  plans, notes and build documents stay where they are. Menu order by front matter, each level from 10 by 10.
- **Differential pairs routed as pairs are the next phase** (T8; 2026-12-03, late evening): "I think I would
  actually like better to start working on the differential pairs. A lot of board already route pretty well, and
  routing differential pairs by hand is actually hard. It would be a good addition that adds real value to the
  existing router." The plan: `11-pairs.md`.
- **How pairs are routed** (the user's answers, 2026-12-03, late evening; `11-pairs.md`): a pair that cannot be
  laid as a pair is "not routed but reported. Partial routing could remain"; "keeping a pair routed is more
  important than having a net routed"; pairs by their names for now ("later we'll add some flexible way");
  without a skew rule the mainboard's limit is the default (0.13 mm, the stricter of its two), with a warning
  "when the default must be used because of absence of a real spec"; P and N not swapped by default, "but add an
  option that allows it".
- **The documentation explains every new switch** (2026-12-05): "New rule: new switches that are added need an
  explanation there, so that they can be understood better." The site is updated with them.
- **The answers of 2026-12-05 (morning)**: `giveBack.drawn` and `planes.join` become defaults ("giveBack and
  planes should become defaults"); `atRule` waits: "We need to find out why atRule performs worse before
  deciding". Short pairs that cannot be laid are routed as two nets: "Yes, let's route them. But we should give
  a warning about them." The stored question (MEM-START-L by hand): "I can only give an answer if I route the
  entire board by hand ... The better question might be: why does rr resort to this very long detour?"; layer
  directions: "yes, many routers and people use that; why don't we experiment with it?". The skew default: the
  user does not know what 0.13 mm means for Ethernet or PCIe and asked; told it is the common PCIe rule (5 mil,
  under 1 ps; TI asks 20 mil for gigabit Ethernet), "OK, keep 0.13 as default". `replan.more`: asked "is there a
  general rule what's worse, via's or copper?".
- **`atRule` becomes a default** (2026-12-05, evening, after its losses were shown to be noise): "You can make
  atRule the default." The user pushes `main` and rebuilds the site themselves ("Don't worry about actually
  triggering the website update, i will do that myself"). New switches get a page of their own, newest first
  ("This page should show, in date order, the new switches that were added"), and every switch an anchor its
  row links to. The "Routed boards" page gets new pictures (improved routing, the pairs), ulx3s in place of
  ALU ("a board that is a bit more complex"), the mainboard drawn from `mainboard-pairs5` (the user's choice,
  no new mainboard run).
- **2026-12-06:** `tieDeclared` on by default ("Make tieDeclared the default"), after its ulx3s run: the same
  routing, KiCad's errors of traces and teardrops at RP1 to RP3 gone. blinkSP1's loss with the cheap via to be
  looked at before a via price becomes a default ("look at blinkSP1").
- **Runs in the day** (2026-12-06): pairs as pairs stay a separate run, not mixed into the via price's A/B (the
  user asked for the whole mainboard with pairs tonight beside it, "it should use the newest set of settings").
  Day runs: "do estimate the run, do not start (or ask for permission) if you estimate it running longer than
  30mns, but do NOT abort a run after 30 minutes if they take longer - that would be a waste of time".
- **2026-12-08 (evening):** `viaPitches.late` out ("Take it out"); `replan.more` stays a knob, off, no runs planned
  ("Keep as a knob, off"). `wideNarrow`: the user asked what "0044 flips" means (a PCBWorld board open or routed
  by changes that should not matter, such as the margin; with `wideNarrow=1` routed at every margin; routed at
  today's defaults without it); then "Keep as a knob, off". No more features while the queued trials wait to be judged
  ("We should not add so much work that we need days of postponed testing").
- **2026-12-09 (morning):** `pairs.faceApart` out ("Yes, take it out"): the same SES on every test. Runs past an
  agreed window may be started "as long as they do not take more than 16-18gb memory".
- **2026-12-09 (14:00):** the day's correctness work committed ("Commit work"). The whole mainboard with the
  day's jar: "Mainboard runs for the night". A variant of the race that fails: "Drop and continue" (left out with a
  `WARNING:` line, the others go on). T10 (the router's own vias give way): "Yes". R3 and the neck's test without
  `NECK_U1` were not understood as asked ("I do not understand", "Explain"): explained again, open.
- **2026-12-09 (14:25):** after both were explained once more: "Neck: yes to the night of runs. R3: yes, do it."
  The neck's test without `NECK_U1`: five whole mainboard seeds tonight. R3: the race takes 8 variants on every
  machine, the workers deciding only how many run at once.
- **2026-12-09 (14:43):** the night begins "around 22:00, but it depends. I will tell you when you can start, as
  usual." T10's ceiling runs: "Can we not start them now within the daytime memory limit?" (started, one at a
  time under 8 GB). The afternoon's work: "Yes, commit" (34a6330).
- **2026-12-09 (22:00):** "The machine is yours till 9:00 tomorrow": the night's runs started at 22:02
  (`day9/night9.sh`).
- **2026-12-10 (08:15):** three scratch runs of mine in a slow step, with the day's limit coming: "Yes, kill them."
  And the rule on stopping runs, replacing "never stop it" of 2026-12-06: "You should not kill a run using a
  timeout; if a run takes longer than expected, passing the agreed end time, leave it, and let me decide whether
  it's ok to let it finish. But runs that are going wrong or are no longer useful you can kill, especially as it
  gives more time to do something else."
- **2026-12-10 (08:25):** `mb-n9-s0` (the whole mainboard with T10's trial, 18 GB, one variant slow in the plane
  joins) may run past 09:00: "Let it run."
- **2026-12-10 (11:30):** the night's work and the morning's: "Do commit, then let's discuss the remaining
  questions one by one."
- **2026-12-10 (11:50):** T10. On a small test first: "make sure it is at least representative enough. So far it
  looks like getting this to really work is costing a very large amount of time for unsure results." On the
  whole-board test that would take a day: "How realistic is it that this would actually go somewhere?" (my
  estimate: one in three that the test passes, one in five that it ends as a default). Then: "Agreed. Park T10,
  without any more runs."
- **2026-12-10 (12:10):** pairs. "A board that has pairs clearly needs them. Leaving pairs off just means they
  will have to be done by hand, and that MUST be done before routing commences - which probably means a worse
  result?" So the pairs phase is judged against the pairs laid by hand and locked with the rest routed, not
  against each net routed by itself. The baseline runs: "You can start whatever fits in the daytime run. The
  night will start around 22:00."
- **2026-12-10 (16:50):** the kept traces that join their pads, and the notes: "Commit the changes."
- **2026-12-10 (17:00), how pairs are to be routed** (the user's words): "Pairs are hard to route, which means
  we should probably do them first. And if a pair cannot be routed even when the board is mostly empty then we
  should really not continue routing at all, because once all other traces are laid out that pair will be even
  harder to route, so it is actually a failed result which takes a long time - for nothing. Once pairs are laid
  out the router should be allowed to play with them but never in a way that makes them unconnected, for the
  same reason. They do not need to be completely locked, but any routing change must fully reconnect them.
  That might cause worse routing compared to a routing ignoring pairs but that is an invalid comparison:
  obviously things are easier when you forget about the hard parts. I propose to let the router die early when
  pairs cannot be routed. We can add an option to switch that off, but the idea would be for that case to drop
  back into Kicad with the pairs that did work, let the user fix routing (which would often mean changing
  placement, really) and then let the remainder be routed by rr." My proposal in answer, not yet confirmed:
  measure the locked form first (the pairs laid alone, locked, the rest routed), build the two stages if it
  holds, and the rule that a moved pair must be laid again only if locked pairs cost connections.
- **2026-12-10 (17:20):** pairs: the locked form is measured first, and the rule that a moved pair must be laid
  again is built only if locked pairs cost connections: "1. Agree." The early stop where the router is the
  cause: "2. Let's discuss. If the designers made it work with the smaller via, why is this not an option that
  worked?" (Glasgow's test copy has the class's via and pair size, not the designers': `11-pairs.md`.)
- **2026-12-10 (17:30):** "The early stop, especially with a detailed message, is ok." So: a pair that cannot be
  laid on the nearly empty board ends the run, on every board, and the message says which pair, where and why
  (a pair asked for wider than the room between two balls, for one); a switch turns the stop off. Glasgow with
  its designers' sizes, started before it was asked: "you already started what I wanted to ask next".
- **2026-12-10 (18:00):** a pair too short to be laid as a pair (Glasgow's Z14, Z11): "route them not as a pair,
  but still fail the routing, allowing the designer to check them, fix them, and re-route with them there." The
  other pairs that failed on Glasgow at the designers' sizes "probably need fixes": started in the day. And:
  "Commit those changes."
- **2026-12-10 (23:00): the goal of the coming period.** "Goal for the coming period will be to get pairs routed
  proper, initially. Once we have that at a state where it is acceptable we will go to the new routing
  negotiation where a pair can only be changed if it reconnects proper." So first the pairs (T8) until they
  are laid acceptably, and only then the negotiation in which a laid pair may be moved only if it is
  connected properly again afterwards (with "a laid pair is never left open" of the same day).
- **2026-12-10 (23:10): what "acceptable" is for the pairs.** Agreed: (1) every pair laid whole and clean, or
  the run stops saying which, where and why; (3) coupling and skew as now. Not agreed: (2) the router's pairs
  judged by the open count of the rest against the designer's pairs locked: "that is debatable. Single traces
  are usually a lot more easy to route than pairs, and I really do not know what would be an alternative.
  Idea's?"

