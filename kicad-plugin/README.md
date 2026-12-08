# RubberRouter for KiCad

The KiCad plugin: routes the board open in the PCB editor with RubberRouter and imports the traces. How to
install and use it: `docs/using/index.md`, "The plugin" (also on the website).

- `rubberrouter/`: the plugin as KiCad loads it. `plugin.py` (the action plugin and its dialogs, inside
  the editor), `core.py` (settings, finding Java, the jar and a Python, the commands), `prepare.py` (the
  DSN export, run in a Python of its own), `jar/` (the router's jar, when installed; not in git).
- `metadata.json`, `resources/`: what KiCad's Plugin and Content Manager reads.
- `package.py`: builds the manager's zip with the router's jar inside: `python3 kicad-plugin/package.py`.
