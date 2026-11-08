"""Export an unrouted Specctra DSN of a KiCad board, from a copy: tracks, arcs and vias removed.

usage: export_dsn.py SRC_DIR NAME OUT_DIR
Copies NAME.kicad_pcb/.kicad_pro/.kicad_dru into OUT_DIR/NAME/, strips the copy, writes OUT_DIR/NAME.dsn.
The source is only read.
Rule areas that forbid neither tracks, vias nor pads (they only scope .kicad_dru rules) are removed
too: ExportSpecctraDSN writes every rule area as a full keepout, whatever it forbids.
"""
import os, shutil, sys
import pcbnew
src, name, out = sys.argv[1], sys.argv[2], sys.argv[3]
work = os.path.join(out, name)
os.makedirs(work, exist_ok=True)
for ext in ('.kicad_pcb', '.kicad_pro', '.kicad_dru'):
    p = os.path.join(src, name + ext)
    if os.path.exists(p):
        shutil.copy2(p, work)
pcb = os.path.join(work, name + '.kicad_pcb')
assert os.path.exists(os.path.join(work, name + '.kicad_pro')), 'no .kicad_pro next to the copy: net classes would be lost'
board = pcbnew.LoadBoard(pcb)
classes = set()
for net in board.GetNetsByName().values():
    classes.add(str(net.GetNetClassName()))
tracks = list(board.GetTracks())     # read everything first
kinds = {}
for t in tracks:
    kinds[t.GetClass()] = kinds.get(t.GetClass(), 0) + 1
areas = [z for z in board.Zones() if z.GetIsRuleArea()
         and not (z.GetDoNotAllowTracks() or z.GetDoNotAllowVias() or z.GetDoNotAllowPads())]
area_names = sorted(z.GetZoneName() or '(unnamed)' for z in areas)
removed = []
for t in tracks + areas:                     # remove last, keep them referenced
    board.Remove(t)
    removed.append(t)
dsn = os.path.join(out, name + '.dsn')
ok = pcbnew.ExportSpecctraDSN(board, dsn)
pads = sum(len(list(f.Pads())) for f in board.GetFootprints())
print('%s: removed %s, scoping rule areas %s; %d footprints, %d pads, %d nets, net classes %s, %d copper layers, %d zones; export %s -> %s' % (
    name, kinds, area_names, len(board.GetFootprints()), pads, board.GetNetCount(), sorted(classes),
    board.GetCopperLayerCount(), len(list(board.Zones())), ok, dsn))
