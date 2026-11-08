"""Routes a DSN with the Python's command line and dumps the routing, for the
Java comparison (RouteParityTest) and the end-to-end table (bench/results-java.md).

The board is routed exactly as ``weaveengine.cli`` routes it (the same
arguments are taken), with ``route_board`` wrapped to catch the board it is
given and the result. Written: the triangulation of each layer's map as built
(vertices and kept triangles, as tools/dump_plan.py does: the Java builds its
maps from them), and the result: every wire's points, net and layer, the vias,
what is open, the numbers of ``stats`` and the violations.

  PYTHONPATH=../WeaveEngine ../WeaveEngine/.venv/bin/python tools/dump_route.py out.json board.dsn [cli arguments]

With WEAVEENGINE_STABLE_AIRWIRES=1 the gates an airwire crosses are put in order
with a stable sort (``topo.runs.airwire_path`` uses numpy's default argsort,
which is not stable: two gates crossed at exactly the same point of the airwire,
where it passes through a vertex, come in an order that depends on numpy's sort
and the processor; the Java keeps them in the order of their edge numbers).
"""
import json
import sys
import tempfile

from weaveengine import cli
from weaveengine.topo import planar_map


def stable_airwire_path(pmap, p, q):
    """``runs.airwire_path`` with a stable sort of the crossings."""
    import numpy as np
    from weaveengine.topo.runs import GatePath
    dx, dy = q[0] - p[0], q[1] - p[1]
    u, v = pmap.edge_v[:, 0], pmap.edge_v[:, 1]
    ux, uy = pmap.vx[u] - p[0], pmap.vy[u] - p[1]
    vx, vy = pmap.vx[v] - p[0], pmap.vy[v] - p[1]
    side_u = dx * uy - dy * ux
    side_v = dx * vy - dy * vx
    ex, ey = vx - ux, vy - uy
    den = dx * ey - dy * ex
    with np.errstate(divide="ignore", invalid="ignore"):
        t = (ux * ey - uy * ex) / den
    hit = (side_u * side_v < 0) & (t > 0) & (t < 1)
    idx = np.nonzero(hit)[0]
    idx = idx[np.argsort(t[idx], kind="stable")]
    return GatePath(idx.tolist(), (side_u[idx] > 0).tolist())


def main(out: str, argv: list[str]) -> None:
    import os
    if os.environ.get("WEAVEENGINE_STABLE_AIRWIRES"):
        from weaveengine.plan import context
        context.airwire_path = stable_airwire_path
    caught = {}
    real = cli.route_board

    def route_board(board, *args, **kwargs):
        caught["board"] = board
        caught["kwargs"] = {k: v for k, v in kwargs.items() if k in ("seed", "workers")}
        result = real(board, *args, **kwargs)
        caught["result"] = result
        return result

    cli.route_board = route_board
    with tempfile.TemporaryDirectory() as tmp:
        if "-o" not in argv:
            argv = argv + ["-o", tmp + "/out.ses"]
        status = cli.main(argv + ["--quiet"])
    board, result = caught["board"], caught["result"]
    maps = []
    for i in range(len(board.layers)):
        pmap = planar_map.build(board, i)  # (the maps as built: route_board does not change the board)
        maps.append({"verts": [[float(x), float(y)] for x, y in zip(pmap.vx.tolist(), pmap.vy.tolist())],
                     "tris": pmap.tri_v.tolist()})
    s = result.stats
    keep = ("connections", "routed", "wires", "vias", "length", "copper", "airwire_length", "ripup_rounds",
            "corners_rounded", "corners_left_sharp", "via_sites", "buried_pads", "fanout", "unreachable",
            "wires_per_layer", "time_total", "triangles", "edges")
    dump = {
        "argv": argv, "status": status, "kwargs": caught["kwargs"], "maps": maps,
        "narrowed": {str(n): w for n, w in s["narrowed"].items()},
        "stats": {k: s[k] for k in keep},
        "lines": [[int(w), [list(p) for p in line]] for w, line in sorted(result.polylines.items())],
        "wire_net": [[int(w), int(n)] for w, n in sorted(result.wire_net.items()) if w in result.polylines],
        "wire_layer": [[int(w), int(n)] for w, n in sorted(result.wire_layer.items())],
        "vias": [[int(v.pad_id), v.centre[0], v.centre[1], bool(v.fanout)] for v in result.vias],
        "unrouted": [int(w) for w in result.unrouted],
        "violations": sorted([v.kind, sorted(int(w) for w in v.wires)] for v in result.violations),
        "teardrops": sum(len(d) for d in result.teardrops.values()),
        "key": list(result.kept["key"]),
    }
    with open(out, "w") as f:
        json.dump(dump, f)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2:])
