# The KiCad plugin

## 2026-12-08, 19:05 to 19:25: a first version (the user: "we need to have a Kicad plugin ... That should not require tests to run")

`kicad-plugin/` (the user's guide: `docs/using/`, "The plugin"). A SWIG action plugin (`pcbnew.ActionPlugin`,
present and used by other plugins on KiCad 10.0.8): a toolbar button and Tools > External Plugins.

**How it routes** (`core.py`, `prepare.py`, `plugin.py`):

1. `pcbnew.SaveBoard(work/board.kicad_pcb, board, True)`: the board as in the editor, unsaved changes
   included, without saving project settings. Tried on a loaded copy: it writes the file and leaves
   `GetFileName()` as it was. The `.kicad_pro` and `.kicad_dru` beside the board file are copied as
   `board.*` (the router reads them by the DSN's stem).
2. `prepare.py` in a Python of its own (`find_python`: KiCad's, else one on the path that can import
   pcbnew): loading a board inside the editor would load its project there. It takes out the rule areas
   that forbid neither tracks, vias nor pads and exports the DSN: `ExportSpecctraDSN` writes every rule area
   as an unnamed keepout (the mainboard: 58 keepouts with them, 40 without, the same 40 as `tools/export_dsn.py`),
   so they cannot be told apart in the DSN afterwards. Tracks stay in: the router discards those not
   `protect`/`fix` ("existing traces ... routed afresh") and keeps the rest as obstacles; `Kicad.java` reads no
   tracks from the board file.
3. Java (25 or later, checked: `java -version`) runs the jar with `-Xmx`, `--workers`, and the options typed:
   `-D`/`-X` to Java, the rest to the router. The dialog shows the output as it comes (a timer flushes the
   lines every 200 ms), Stop terminates it, the exit status gives the verdict (0 all routed clean, 1 open, 3
   breaks a rule: "Import anyway").
4. `pcbnew.ImportSpecctraSES(board, ses)` (KiCad replaces the tracks and vias that are not locked), the zones
   filled if asked (`ZONE_FILLER`), `pcbnew.Refresh()`.

**Tried outside the editor** (scratch `scratchpad/plug/drive.py`: the same calls on a board loaded with
`LoadBoard`): PCBWorld's c-trigger (8 parts, routed, its 17 tracks not locked): 9/9 routed in 0.7 s, 15
existing traces discarded and routed afresh, the import 134 tracks (teardrops as fans), KiCad DRC **0 errors,
0 unconnected**. The mainboard: the export (577 parts, 3401 pads; the seven scoping area names left out).
The dialogs built without being shown, on stand-in commands: open (import offered), an export failing (none
offered, the log named), a result breaking a rule ("Import anyway"). Registering outside the editor fails
(`PgmOrNull` assertion, `SystemError`): caught in `__init__.py`. `swig/python ... memory leak of type 'ZONE *'`
lines at `prepare.py`'s exit (the areas taken out): it ends by `os._exit`.

**Not tried:** inside KiCad's editor (the user's to try), Windows and macOS (`find_python` looks beside
KiCad's executable and on the path), KiCad 9, the manager's install of the zip (`package.py`:
`build/kicad-plugin/rubberrouter-kicad-1.0.0.zip`, 3.0 MB with the jar), undo after the import.
