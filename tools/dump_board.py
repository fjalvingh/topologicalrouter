"""Dumps what WeaveEngine's DSN reader makes of a board (JSON), so the Java
reader can be compared with it (DsnParityTest).

Run with the Python WeaveEngine's interpreter:
  ../WeaveEngine/.venv/bin/python tools/dump_board.py board.dsn out.json
or, for every board in boards/ into src/test/resources/parity/:
  ../WeaveEngine/.venv/bin/python tools/dump_board.py --all
"""
import glob
import json
import os
import sys

import shapely

from weaveengine.io.dsn import read_dsn


def _layers(layers):
    return None if layers is None else sorted(layers)


def dump(dsn: str) -> dict:
    design = read_dsn(dsn)
    board, rules = design.board, design.board.rules
    return {
        "name": design.name,
        "unit": design.unit,
        "resolution": design.resolution,
        "via_padstack": design.via_padstack,
        "defaulted": design.defaulted,
        "dropped_wiring": design.dropped_wiring,
        "kicad": design.kicad,
        "placements": len(design.placements),
        "layers": board.layers,
        "net_names": [[i, n] for i, n in board.net_names.items()],
        "plane_nets": sorted(board.plane_nets),
        "components": len(board.components),
        "rules": {
            "trace_width": rules.trace_width, "clearance": rules.clearance,
            "edge_clearance": rules.edge_clearance,
            "net_width": [[n, w] for n, w in rules.net_width.items()],
            "via_diameter": rules.via_diameter, "via_drill": rules.via_drill,
            "via_clearance": rules.via_clearance, "margin": rules.margin, "min_width": rules.min_width,
        },
        "outline": {"area": board.outline.area, "vertices": int(shapely.get_num_coordinates(board.outline)),
                    "interiors": len(board.outline.interiors)},
        "pads": [{
            "id": p.pad_id, "net": p.net_id, "name": p.name, "layers": _layers(p.layers), "radius": p.radius,
            "is_via": p.is_via, "clearance": p.clearance, "centre": list(p.centre),
            "area": p.shape.area, "vertices": int(shapely.get_num_coordinates(p.shape)),
        } for p in board.pads],
        "obstacles": [{
            "net": o.net_id, "layers": _layers(o.layers), "clearance": o.clearance, "copper": o.copper,
            "area": o.shape.area, "vertices": int(shapely.get_num_coordinates(o.shape)),
        } for o in board.obstacles],
        "pours": [[net, layer, shape.area] for net, layer, shape in board.pours],
    }


def main(args: list[str]) -> None:
    if args == ["--all"]:
        here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        out_dir = os.path.join(here, "src", "test", "resources", "parity")
        os.makedirs(out_dir, exist_ok=True)
        for dsn in sorted(glob.glob(os.path.join(here, "boards", "*.dsn"))):
            name = os.path.splitext(os.path.basename(dsn))[0]
            with open(os.path.join(out_dir, name + ".board.json"), "w", encoding="utf-8") as f:
                json.dump(dump(dsn), f)
        return
    with open(args[1], "w", encoding="utf-8") as f:
        json.dump(dump(args[0]), f)


if __name__ == "__main__":
    main(sys.argv[1:])
