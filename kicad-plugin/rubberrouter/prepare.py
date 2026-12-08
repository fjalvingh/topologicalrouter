"""The Specctra DSN of a board copy, for the RubberRouter plugin. Run in a Python of its own, not inside
KiCad's window: loading a board there would load its project into the running editor.

usage: prepare.py BOARD.kicad_pcb OUT.dsn

The copy has its project file (net classes) and custom rules beside it, so the export has the net
classes' widths and clearances. A rule area that forbids neither traces, vias nor pads (one that only
names a place for the custom rules, such as a neck-down at a part's pins) is taken out before the
export, since the export writes every rule area as an area traces may not enter; the board file itself
keeps them, and the router reads them from it for the rules that name them. Tracks and vias stay: the
router keeps the locked ones and routes the rest afresh. Prints one line; exit status 0 if the DSN was
written.
"""
import os
import sys

import pcbnew


def main():
    pcb, dsn = sys.argv[1], sys.argv[2]
    board = pcbnew.LoadBoard(pcb)
    scoping = [
        z
        for z in board.Zones()
        if z.GetIsRuleArea() and not (z.GetDoNotAllowTracks() or z.GetDoNotAllowVias() or z.GetDoNotAllowPads())
    ]
    names = sorted(set(z.GetZoneName() or "(unnamed)" for z in scoping))
    for z in scoping:
        board.Remove(z)
    ok = pcbnew.ExportSpecctraDSN(board, dsn)
    pads = sum(len(list(f.Pads())) for f in board.GetFootprints())
    print(
        "board: %d parts, %d pads, %d nets, %d copper layers; rule areas for the custom rules only, left out of the DSN: %s; DSN %s"
        % (len(board.GetFootprints()), pads, board.GetNetCount(), board.GetCopperLayerCount(), ", ".join(names) or "none", "written" if ok else "NOT written"),
        flush=True,
    )
    return 0 if ok else 1


if __name__ == "__main__":
    rc = main()
    sys.stdout.flush()
    os._exit(rc)  # (not through the interpreter's exit: the areas taken out would each be reported as a leak)
