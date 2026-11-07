"""Dumps, per layer of a DSN, the PSLG WeaveEngine gives Triangle and the
triangles it gets back (JSON), so the Java triangulation can be compared.

Run with the Python WeaveEngine's interpreter:
  ../WeaveEngine/.venv/bin/python tools/dump_pslg.py board.dsn out.json
"""
import json
import sys

import numpy as np
import triangle

from weaveengine.geom.inflate import preprocess
from weaveengine.geom.triangulate import _collect_pslg, triangulate
from weaveengine.io.dsn import read_dsn


def main(dsn: str, out: str) -> None:
    design = read_dsn(dsn)
    board = design.board
    layers = []
    for layer in range(len(board.layers)):
        fs = preprocess(board, layer)
        verts, v_obs, segs, _ = _collect_pslg(fs)
        raw = triangle.triangulate({"vertices": verts, "segments": np.array(list(segs), dtype=np.int32)}, "p")
        _, tris, _, _, _ = triangulate(fs)
        layers.append({
            "verts": verts.tolist(), "segs": [list(s) for s in segs], "owners": list(segs.values()),
            "raw_tris": np.asarray(raw["triangles"]).tolist(), "tris": tris.tolist(),
            "free_area": fs.free.area,
        })
    with open(out, "w") as f:
        json.dump({"layers": layers}, f)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
