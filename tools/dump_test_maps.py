"""Dumps the triangulations the Python builds the maps of the topo tests from
(tests/conftest.py's grid boards), so that the Java tests can run on the very
same maps where a test depends on the map's detail (SitesTest).

  PYTHONPATH=../WeaveEngine ../WeaveEngine/.venv/bin/python tools/dump_test_maps.py src/test/resources/parity/topo_test_maps.json
"""
import json
import sys

from tests.conftest import grid_board
from weaveengine.topo import planar_map


def main(out):
    res = {}
    for name, board in {"grid_5_1": grid_board(), "grid_6_3": grid_board(6, 10.0, seed=3)}.items():
        m = planar_map.build(board)
        res[name] = {"verts": [[x, y] for x, y in zip(m.vx.tolist(), m.vy.tolist())], "tris": m.tri_v.tolist()}
    with open(out, "w") as f:
        json.dump(res, f)


if __name__ == "__main__":
    main(sys.argv[1])
