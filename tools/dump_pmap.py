"""Dumps summaries of the planar maps of the synthetic suite (and the demo
board), for the Java comparison test (PlanarMapParityTest).

  ../WeaveEngine/.venv/bin/python tools/dump_pmap.py src/test/resources/parity/pmap_synthetic.json
"""
import json
import sys

from bench.generators import random_grid, escape, channel, smd_two_layer
from tests.conftest import demo_board
from weaveengine.geom.inflate import preprocess
from weaveengine.topo import planar_map


def boards():
    return {
        "grid_6x6_solvable": random_grid(6, 6, nets=10, seed=1, solvable=True),
        "grid_8x8_solvable": random_grid(8, 8, nets=16, seed=2, solvable=True),
        "grid_6x6_random": random_grid(6, 6, nets=8, seed=3),
        "grid_8x8_random": random_grid(8, 8, nets=14, seed=4),
        "grid_10x10_random": random_grid(10, 10, nets=20, seed=5),
        "escape_4x4": escape(4, seed=6),
        "escape_5x5": escape(5, seed=7),
        "channel_6": channel(6, seed=8),
        "channel_10": channel(10, seed=9),
        "smd_two_layer_6": smd_two_layer(6, seed=10),
        "demo": demo_board(),
    }


def summary(board, layer):
    fs = preprocess(board, layer)
    m = planar_map.build(board, layer)
    return {
        "free_area": fs.free.area,
        "rings": len(fs.rings),
        "ring_vertices": sum(len(r) - 1 for r in fs.rings),
        "terminal_segments": int(sum((o >= 0).sum() for o in fs.ring_owner)),
        "verts": m.num_vertices, "edges": m.num_edges, "tris": m.num_triangles,
        "kinds": [int((m.edge_kind == k).sum()) for k in range(3)],
        "pad_edges": {str(k): len(v) for k, v in m.pad_edges.items()},
        "pad_radius": {str(k): v for k, v in m.pad_radius.items()},
        "exit_windows": len(m.exit_window),
        "vertex_set": sorted([round(x, 9), round(y, 9)] for x, y in m.vxy),
    }


def main(out):
    res = {}
    for name, b in boards().items():
        res[name] = [summary(b, layer) for layer in range(len(b.layers))]
    with open(out, "w") as f:
        json.dump(res, f)


if __name__ == "__main__":
    main(sys.argv[1])
