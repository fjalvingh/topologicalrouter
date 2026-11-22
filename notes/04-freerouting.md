# Comparison with Freerouting

Moved word for word from `CLAUDE.md` on 2026-11-22 (the whole file as it was is commit baa0a7c).
Where the text says "above", "below", "under State" or "under Next", it may mean another file of `notes/` (see `notes/README.md`).

## Comparison with Freerouting (asked by the user 2026-11-21; `build/eval-2026-11-17/fr/`)

The user asked whether the topological method does better or worse than the usual ones; I had no measurement.
Freerouting 2.4.1 is installed (`~/opt/freerouting/lib/app/freerouting-executable.jar`; run with the Gradle JDK). Its
input is made from a copy of the mainboard's KiCad files (`fr/in/`) with the user's `kicad-routing` skill script
`dsn_prep.py`: 6 plane nets out of the network (a via into a plane is no connection to it), 18 rule-scope areas dropped as
keepouts, keepouts for 17 NPTH holes and 385 out-of-network pads. Command (`fr/fr.log`, `fr/fr.err`, started at the time
in `fr/start.txt`): `java -Xmx8g -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=9 -Dhttps.proxyHost=127.0.0.1
-Dhttps.proxyPort=9 -jar ... -de fr.dsn -do fr.ses -mp 8 --router.fanout.enabled=false --gui.enabled=false
--api_server.enabled=false --mcp_server.enabled=false --usage_and_diagnostic_data.disable_analytics=true
--profile.allow_telemetry=false` (the local `~/.config/freerouting/freerouting.json` has telemetry ON: the flags and the
dead proxy keep it from sending anything; `unshare -n` is not permitted here). The session is written only at the end.
**Changed to 2.5.0 on the user's word (the 2.4.1 run was stopped after minutes).** `fr/dist/freerouting-2.5.0.jar` is
the release's jar (sha256 f6f51bb0..., checked against the release page; the jar of that name in the user's checkout
`~/git/routing/freerouting/scripts/benchmark/binaries/` is another build). 2.5.0 has "copper pour and power plane
awareness" and `router.plane_nets`; nothing for `.kicad_dru` area rules, ball-grid escape (named as what comes next) or
pairs; the autorouter pass is one thread. Asking it for `--help` re-saved the user's `~/.config/freerouting/freerouting.json`
in the 2.5.0 format (telemetry still on there, as before): the runs use `--user_data_path` of their own.
Two runs, `-Xmx8g`, `--router.autorouter.max_passes=8`, telemetry flags and the dead proxy as above:
**A** (`fr/A/`, started 12:59): signals only, the plane nets out (`fr.dsn` of `dsn_prep.py`), `--router.fanout.enabled=false`.
**B** (`fr/B/`): the whole board, plane nets left in (`fr/tools/dsn_prep_planes.py`, a scratch copy of the script with
that one change) and named in `B/userdata/freerouting.json` (`router.plane_nets`), the fan-out on.
To do when each ends: import `fr.ses` into a board copy (`ses_import.py` of the skill restores the via drills; or
`tools/kicad_check.sh`), fill, count open connections of the signal nets with `conn.py` and KiCad's DRC with parity,
and set it beside 9dd2507's 52 open signal connections. Known handicap, from the user's own notes: the DSN cannot carry
the `.kicad_dru` area rules (0.15 mm inside U1's escape area, the neck-downs), which WeaveEngine reads from the files
beside the DSN, so Freerouting cannot leave the 1.0 mm ball field at the class clearances; and it makes no plane vias
(all 933 plane connections stay open unless its fan-out is switched on, which wants 2424 of 2759 SMD pins).

**Run A's result (2026-11-21, `fr/A/`, checked with `tools/kicad_check.sh fr/A fr/A/fr.ses`; 8 passes, 3:14 wall, one
thread, 11 530 CPU s, 1.2 GB heap):** Freerouting's own count 153 unrouted and 2 violations (341, 286, 227, 186, 187, 155,
153, 153 after passes 1 to 8: it had stopped gaining). **KiCad: 149 signal connections open in 69 nets, against
WeaveEngine's 52 (9dd2507) and 61 (the window run)**; 120 of the 149 are in nets with a pad on U1 (SB1 to SB15 4 to 7
each, /mpu/MPU_3V3 16, +1V8 11, MGTAVCC 6); 1043 vias (no plane vias: 1081 plane connections open, as intended in A).
U1's signal balls of rings 1 to 3: trace out 51, via inside 32, none 34 (WeaveEngine 85 / 24 / 8). KiCad DRC from the
routing: 9 `track_width` (pair nets at 0.154 and 0.123 mm away from the pins where 0.2 is the minimum there: it has no
area rules), 4 `copper_edge_clearance` (0.27 to 0.29 where 0.3), 8 `skew_out_of_range`, no clearance error.
So on signals alone, with its handicap at the ball field, it leaves about three times as many open and uses a seventh
to a fifth of the CPU time.

**Run B's result (2026-11-21, `fr/B/`, the whole board with the plane nets in the network and its fan-out on; checked
with `tools/kicad_check.sh fr/B fr/B/fr.ses`): 7:18 wall, 27 770 CPU s, 1.9 GB. KiCad: 664 of 2358 connections open
(WeaveEngine 70): signals 348 in 239 nets, plane nets 316 (GND 187, +3V3 82, +1V0 15, +5V 13, BUS_5V 9, MGTAVTT 7,
EXT_IN 3).** Its fan-out took 2:03 and escaped 2081 of 3232 SMD pins; the first routing pass (1:34) left 669 unrouted
and 3 violations by its own count, passes 2 to 7 were all worse (1170 to 1338) and it went back to the first.
1046 vias, 199 of them dangling. KiCad DRC from the routing: 12 `clearance`, 1 `hole_clearance`,
1 `copper_edge_clearance`, 4 `track_width`, 11 `solder_mask_bridge`, 5 `skew_out_of_range`.
U1's signal balls of rings 1 to 3: trace out 35, via inside 38, none 44 (WeaveEngine 85 / 23 / 9).
So with the planes in its network it does much worse than on the signals alone (run A: 149 signal connections open):
its fan-out vias take the room. Both runs carry the handicap that the DSN has no area rules.

**The documents (the user, 2026-11-21: "Update all documentation"):** `PORTING.md`'s list "Changed since, on purpose"
now runs to today (it had stopped at 2026-11-09); `improvement-plan-1.md` has a status line, today's mainboard rows,
the perturbed judgements, what was measured and not kept, the Freerouting comparison, and a new section 6 (where the
BGA work stands and what is next); `docs/development.md` says how the mainboard is run and judged; README and
`docs/architecture.md` describe the second fill and `plan.Breakout`. `bench/results-java.md` is the dated record of the
Java against the Python and was left. Committed as bac98b1 but for what describes `plan.Breakout`, which is in the
working tree with its code (README, architecture, a PORTING.md entry, `BreakoutTest` in development.md, two places in
the improvement plan's sections 5 and 6).

