"""Dumps inputs and outputs of the Python's realisation (weaveengine/realize) for
the Java parity tests (src/test/java/to/etc/weaveengine/realize/*ParityTest).

  cd ../WeaveEngine && PYTHONPATH=. .venv/bin/python ../WeaveEngine-java/tools/dump_realize.py \
      ../WeaveEngine-java/src/test/resources/parity

Writes:
  realize_kernel.json    the string-pulling kernels on generated arrays, and pull
                         on the arrays relaxation really gives it
  realize_smooth.json    smooth.smooth on corners of tests/test_router.py
  realize_drc.json       drc.check on hand-made traces
  realize_teardrop.json  the teardrop helpers on some pads and points
  realize_<board>.json   per routed board: its triangulation, the wires as the
                         router left them; relax, realize, straighten, smooth,
                         drc, teardrops of the result; hop round every pad
"""
import json
import math
import os
import sys

import numpy as np

from bench.generators import channel, escape, random_grid
from tests.conftest import demo_board
from weaveengine.board import Board, Pad, Rules
from weaveengine.geom.inflate import preprocess
from weaveengine.geom.triangulate import triangulate
from weaveengine.plan.context import Options
from weaveengine.realize import drc, kernel, relax as relax_mod, smooth as smooth_mod, teardrop, terminals
from weaveengine.router import route_board
from weaveengine.topo import planar_map, search
from weaveengine.topo.state import TopoState


def pts(line):
    return [[float(p[0]), float(p[1])] for p in line]


def lines_out(lines):
    return {str(w): pts(line) for w, line in lines.items()}


def violation(v):
    return {"kind": v.kind, "wires": list(v.wires), "distance": v.distance, "required": v.required,
            "at": [float(v.at[0]), float(v.at[1])], "layer": v.layer}


# ---- the kernels ----

def kernel_cases():
    rng = np.random.default_rng(12345)
    out = {}
    n = 40
    x = rng.uniform(0.0, 10.0, n)
    y = rng.uniform(0.0, 10.0, n)
    r = rng.uniform(-1.5, 1.5, n)
    r[rng.random(n) < 0.2] = 0.0
    x[5], y[5] = x[4], y[4]  # one point twice
    x[7], y[7], r[7] = x[6] + 0.1, y[6], 1.0  # discs reaching into each other
    r[6] = -1.0
    left = r > 0
    left[r == 0.0] = rng.random(int((r == 0.0).sum())) < 0.5
    most = rng.uniform(0.0, 2.0 * math.pi, n)
    out["x"], out["y"], out["r"], out["left"], out["most"] = x.tolist(), y.tolist(), r.tolist(), left.tolist(), most.tolist()
    heading, blocked, inside, lifts, reach = [], [], [], [], []
    for a in range(n):
        for b in range(n):
            hx, hy = kernel.heading(x, y, r, a, b)
            heading.append([a, b, hx, hy])
            inside.append([a, b, bool(kernel.inside(x, y, r, left, a, b))])
    for _ in range(3000):
        a, c, q = (int(v) for v in rng.integers(0, n, 3))
        on = bool(rng.random() < 0.5)
        blocked.append([a, c, q, on, bool(kernel.blocked(x, y, r, a, c, q, on))])
    for _ in range(3000):
        a, b, c = (int(v) for v in rng.integers(0, n, 3))
        lifts.append([a, b, c, bool(kernel.lifts(x, y, r, left, most, a, b, c))])
    for _ in range(2000):
        cap = 12
        nn, mm = int(rng.integers(1, 6)), int(rng.integers(1, 6))
        mine = np.zeros(cap, dtype=np.int64)
        other = np.zeros(cap, dtype=np.int64)
        mine[:nn] = rng.integers(0, n, nn)
        other[:mm] = rng.integers(0, n, mm)
        common = int(rng.integers(0, min(nn, mm) + 1))
        other[:common] = mine[:common]
        mine[0] = other[0]  # both strings start at the wire's start
        c = int(rng.integers(0, n))
        last = bool(rng.random() < 0.2)
        before = (mine.tolist(), other.tolist())
        n2, m2 = kernel.reach(x, y, r, left, most, mine, nn, other, mm, c, last)
        reach.append({"mine": before[0], "n": nn, "other": before[1], "m": mm, "c": c, "last": last,
                      "n_out": int(n2), "m_out": int(m2), "mine_out": mine[:int(n2)].tolist(),
                      "other_out": other[:int(m2)].tolist()})
    out["heading"], out["blocked"], out["inside"], out["lifts"], out["reach"] = heading, blocked, inside, lifts, reach
    return out


captured = []
_real_pull = kernel.pull


def _recording_pull(ptr, x, y, r, left, most, out_ptr, out, come, go):
    at = _real_pull(ptr, x, y, r, left, most, out_ptr, out, come, go)
    if len(captured) < 12:
        captured.append({"ptr": ptr.tolist(), "x": x.tolist(), "y": y.tolist(), "r": r.tolist(),
                         "left": left.tolist(), "most": most.tolist(), "at": int(at),
                         "out_ptr": out_ptr.tolist(), "out": out[:int(at)].tolist(),
                         "come": come[:int(at)].tolist(), "go": go[:int(at)].tolist()})
    return at


# ---- boards ----

def boards():
    return {
        "demo": demo_board(),
        "grid": random_grid(6, 6, nets=10, seed=1, solvable=True),
        "escape": escape(4, seed=6),
        "channel": channel(6, seed=8),
        "escape5": escape(5, seed=0),                    # a spacing violation at the first check
        "channel10": channel(10, pitch=1.2, seed=2),     # two
        "escape4": escape(4, pitch=1.6, seed=3),         # ends pressed against their pad edges
    }


def triangulation(board, layer):
    """The Python's triangulation of the layer, as ``planar_map.build`` uses it. (The
    Java numbers the vertices of the free space's rings in another order where a ring
    starts elsewhere, so it is given these, not only the triangles.)"""
    verts, tris, v_obs, segs, v_nbr = triangulate(preprocess(board, layer))
    return {"verts": verts.tolist(), "tris": tris.tolist(), "v_obs": v_obs.tolist(),
            "segs": [[int(a), int(b), int(o)] for (a, b), o in segs.items()],
            "v_nbr": [[int(v), int(p), int(q)] for v, (p, q) in v_nbr.items()]}


def fresh_state(board, routed):
    """A state on a newly built map with the wires of ``routed`` (a TopoState),
    put in in the order of its wire paths, each at the place on every gate that
    gives the same order of wires as there."""
    pmap = planar_map.build(board, 0)
    assert pmap.num_edges == routed.map.num_edges
    assert np.array_equal(pmap.edge_v[:pmap.num_edges], routed.map.edge_v[:pmap.num_edges])
    state = TopoState(pmap)
    wires = []
    for w, steps in routed.wire_path.items():
        new = []
        for e, t, k, _ in steps:
            final = routed.gate_order[e]
            mine = final.index(w)
            slot = sum(1 for o in state.gate_order[e] if final.index(o) < mine)
            new.append((int(e), int(t), int(k), int(slot)))
        weight, net = float(routed.weight[w]), int(routed.net.get(w, -1))
        state.insert(w, new, weight, net)
        wires.append({"id": int(w), "steps": [list(s) for s in new], "weight": weight, "net": net})
    for e in range(pmap.num_edges):
        assert list(state.gate_order[e]) == list(routed.gate_order[e])
    return pmap, state, wires


def paths(state):
    return [[int(w), [[int(v) for v in s] for s in steps]] for w, steps in state.wire_path.items()]


def touched_out(touched):
    return {str(w): [[int(p), float(x), float(y), float(r), int(on), [float(c[0]), float(c[1])], [float(g[0]), float(g[1])]]
                     for p, x, y, r, on, c, g in rows] for w, rows in touched.items()}


def board_case(name, board):
    routed = route_board(board, options=Options(teardrops=False, smooth=False))
    pmap, state, wires = fresh_state(board, routed.layers[0].state)
    out = {"board": name, "triangulation": triangulation(board, 0), "num_edges": int(pmap.num_edges),
           "edge_v": pmap.edge_v[:pmap.num_edges].tolist(), "wires": wires}
    report = {}
    lines = relax_mod.relax(state, board, report=report)
    out["relax"] = lines_out(lines)
    out["touched"] = touched_out(report["touched"])
    wire_net = {w: pmap.pad_net.get(pmap.edge_owner_list[steps[0][0]], -1) for w, steps in state.wire_path.items()}
    out["drc"] = [violation(v) for v in drc.check(board, lines, wire_net, 0)]
    sm, rounded, kept = smooth_mod.smooth(board, lines, wire_net, 0)
    out["smooth"] = {"lines": lines_out(sm), "rounded": rounded, "kept": kept}
    out["length"] = {str(w): relax_mod.polyline_length(line) for w, line in lines.items()}
    out["copper_length"] = relax_mod.copper_length(list(lines.values()))
    wire_pads = {w: (pmap.edge_owner_list[steps[0][0]], pmap.edge_owner_list[steps[-1][0]]) for w, steps in state.wire_path.items()}
    drops = teardrop.teardrops(board, sm, wire_net, wire_pads, 0)
    out["teardrops"] = {str(w): [pts(p) for p in d] for w, d in drops.items()}
    detect = {"detect_only": True}
    relax_mod.relax(state, board, report=detect)
    out["clamped"] = [[int(w), bool(f), int(v)] for w, f, v in detect["clamped"]]

    # The repair's discs: each wire keeps clear of a disc set beside its trace,
    # half way along, as ``realize`` would give it one.
    cuts = {}
    made = []
    for w, rows in report["touched"].items():
        line = lines[w]
        mid = len(line) // 2
        ax, ay = line[mid - 1]
        bx, by = line[mid]
        at = ((ax + bx) / 2.0, (ay + by) / 2.0)
        dx, dy = bx - ax, by - ay
        n = math.hypot(dx, dy) or 1.0
        x, y = at[0] - dy / n * 0.6, at[1] + dx / n * 0.6
        did = relax_mod._cut(cuts, w, rows, at, x, y, 0.5)
        again = relax_mod._cut(cuts, w, rows, at, x, y, 0.4)  # (smaller: known already)
        made.append([int(w), [float(at[0]), float(at[1])], float(x), float(y), bool(did), bool(again)])
    out["cuts_made"] = made
    out["cuts"] = {str(w): [[c[0], c[1], c[2], c[3], c[4], bool(c[5]), c[6], c[7], c[8], c[9]] for c in sorted(known.values())]
                   for w, known in cuts.items()}
    report2 = {}
    out["relax_cut"] = lines_out(relax_mod.relax(state, board, cuts, report2))
    out["touched_cut"] = touched_out(report2["touched"])

    polylines, violations, wn = relax_mod.realize(state, board)
    out["realize"] = {"lines": lines_out(polylines), "violations": [violation(v) for v in violations],
                      "wire_net": {str(w): n for w, n in wn.items()}}
    changed = terminals.straighten(state, board)
    out["straighten"] = {"changed": sorted(int(w) for w in changed), "paths": paths(state),
                         "relax": lines_out(relax_mod.relax(state, board))}

    # Hop every end round both corners of its pad edge as far as it will go
    # (tests/test_router.py, test_hopping_a_trace_end_round_its_pad_keeps_the_topology).
    hops = []
    for wire in list(state.wire_path):
        for at_start in (True, False):
            for side in (0, 1):
                for _ in range(20):
                    path = state.wire_path[wire]
                    edge = path[0][0] if at_start else path[-1][0]
                    vertex = int(pmap.edge_v_list[edge][side])
                    ok = terminals.hop(state, wire, at_start, vertex)
                    hops.append([int(wire), at_start, side, vertex, bool(ok)])
                    assert state.invariant_errors() == []
                    if not ok:
                        break
    out["hops"] = hops
    out["hopped"] = {"paths": paths(state), "relax": lines_out(relax_mod.relax(state, board))}
    polylines, violations, wn = relax_mod.realize(state, board)
    out["hopped"]["realize"] = {"lines": lines_out(polylines), "violations": [violation(v) for v in violations]}
    return out


# ---- smooth, drc, teardrops on hand-made cases ----

def smooth_cases():
    """tests/test_router.py, test_corner_is_left_alone_where_an_arc_would_break_a_rule, and more."""
    cases = []
    board = Board.rectangle(20, 20, Rules(0.2, 0.2))
    board.pads.append(Pad.circle(0, 2, 2, 0.4, net_id=0))
    board.pads.append(Pad.circle(1, 18, 18, 0.4, net_id=0))
    corner = [(2, 2), (18, 2), (18, 18)]
    zigzag = [(2, 2), (8, 2.5), (10, 9), (14, 9.2), (18, 18)]
    other = [(2, 18), (9, 12), (16, 15), (18, 3)]
    variants = [
        ("open", []),
        ("tight", [(2, 17.0, 3.0, 0.5, 1)]),
        ("stuck", [(2, 17.55, 2.45, 0.1, 1)]),
    ]
    for name, extra in variants:
        b = Board.rectangle(20, 20, Rules(0.2, 0.2))
        b.pads = list(board.pads) + [Pad.circle(i, x, y, rad, net_id=net) for i, x, y, rad, net in extra]
        for lname, polys, nets in (("corner", {1: corner}, {1: 0}),
                                   ("zigzag", {1: zigzag, 2: other}, {1: 0, 2: 1}),
                                   ("gentle", {1: zigzag}, {1: 0})):
            min_turn = math.radians(40.0) if lname == "gentle" else smooth_mod.MIN_TURN
            out, rounded, kept = smooth_mod.smooth(b, polys, nets, 0, min_turn=min_turn)
            cases.append({"board": name, "lines": {str(w): pts(p) for w, p in polys.items()},
                          "nets": {str(w): n for w, n in nets.items()}, "min_turn": min_turn,
                          "out": lines_out(out), "rounded": rounded, "kept": kept})
    arcs = []
    for a, b, c, dd in (((0, 0), (5, 0), (5, 5), 1.0), ((0, 0), (5, 0), (0, 0.5), 0.3), ((0, 0), (5, 0), (10, 0.01), 2.0),
                        ((1, 2), (3, 7), (8, 1), 0.7)):
        arcs.append({"a": list(a), "b": list(b), "c": list(c), "d": dd, "out": None if (q := smooth_mod._arc(a, b, c, dd)) is None else pts(q)})
    return {"cases": cases, "arcs": arcs}


def drc_cases():
    """The demo board with traces that break each rule."""
    board = demo_board()
    board.obstacles[0].clearance = 0.5
    board.rules.net_width = {2: 1.4}
    lines = {
        1: [(10, 50), (30, 45), (90, 10)],             # through the keepout
        2: [(10, 10), (39.5, 30), (90, 50)],           # crosses 1, too close to the keepout
        3: [(10, 30), (12, 30), (88.7, 30.0)],         # into pad 302 of its own net: fine; too close to 2
        4: [(1, 1), (0.2, 59.8)],                      # along the edge, outside it
        5: [(10, 30.3), (50, 50)],                     # beside 3: one net (3)
        6: [(70, 5), (70, 55)],                        # crosses 1 and 2
        7: [(5, 5)],                                   # one point: no trace
    }
    wire_net = {1: 1, 2: 2, 3: 3, 4: -1, 5: 3, 6: 7}
    out = drc.check(board, lines, wire_net, 0)
    return {"lines": {str(w): pts(p) for w, p in lines.items()}, "wire_net": {str(w): n for w, n in wire_net.items()},
            "violations": [violation(v) for v in out]}


def teardrop_cases():
    out = {"round": [], "polygonal": [], "tangent": [], "point_at": []}
    for centre, radius, p, half, widest in (((0, 0), 1.0, (2.0, 0.5), 0.1, 2.0), ((5, 5), 3.0, (9, 9), 0.2, 2.0),
                                            ((0, 0), 1.0, (0.5, 0.0), 0.1, 2.0), ((0, 0), 1.0, (3.0, -1.0), 1.0, 2.0),
                                            ((1, 1), 0.5, (1.2, 2.3), 0.15, 0.6)):
        q = teardrop._round(centre, radius, p, half, widest)
        out["round"].append({"centre": list(centre), "radius": radius, "p": list(p), "half": half, "widest": widest,
                             "out": None if q is None else pts(q)})
    square = [(1, -1), (1, 1), (-1, 1), (-1, -1)]
    tilted = [(135.7083, -139.1879), (135.9166, -138.9796), (134.8552, -137.9181), (134.6468, -138.1264)]
    big = [(5, -4), (5, 4), (-5, 4), (-5, -4)]
    for centre, outline, p, half, widest in (((0, 0), square, (3.0, 0.4), 0.1, 2.0), ((0, 0), square, (0.5, 0.2), 0.1, 2.0),
                                             ((135.28175, -138.553), tilted, (134.9573, -138.6061), 0.1397, 2.0),
                                             ((0, 0), big, (8.0, 1.0), 0.1, 2.0), ((0, 0), big, (0.0, 7.0), 0.3, 1.0),
                                             ((0, 0), square, (1.3, 0.0), 1.2, 2.0)):
        q = teardrop._polygonal(centre, outline, p, half, widest)
        out["polygonal"].append({"centre": list(centre), "outline": pts(outline), "p": list(p), "half": half, "widest": widest,
                                 "out": None if q is None else pts(q)})
    for t, tip, rad, towards in (((0, 0), (5, 0), 1.0, (5, 1)), ((0, 0), (5, 0), 1.0, (5, -1)), ((0, 0), (0.5, 0), 1.0, (9, 9))):
        out["tangent"].append({"t": list(t), "tip": list(tip), "r": rad, "towards": list(towards), "out": list(teardrop._tangent(t, tip, rad, towards))})
    line = [(0, 0), (3, 0), (3, 4), (3, 4), (7, 7)]
    for dist in (0.0, 1.5, 3.0, 5.5, 7.0, 12.0, 13.0):
        q = teardrop._point_at(line, dist)
        out["point_at"].append({"line": pts(line), "dist": dist, "out": None if q is None else list(q)})
    return out


def main(outdir):
    os.makedirs(outdir, exist_ok=True)
    with open(os.path.join(outdir, "realize_kernel.json"), "w") as f:
        json.dump(kernel_cases(), f)
    with open(os.path.join(outdir, "realize_smooth.json"), "w") as f:
        json.dump(smooth_cases(), f)
    with open(os.path.join(outdir, "realize_drc.json"), "w") as f:
        json.dump(drc_cases(), f)
    with open(os.path.join(outdir, "realize_teardrop.json"), "w") as f:
        json.dump(teardrop_cases(), f)
    kernel.pull = _recording_pull
    try:
        for name, board in boards().items():
            with open(os.path.join(outdir, f"realize_{name}.json"), "w") as f:
                json.dump(board_case(name, board), f)
    finally:
        kernel.pull = _real_pull
    with open(os.path.join(outdir, "realize_pull.json"), "w") as f:
        json.dump(captured, f)


if __name__ == "__main__":
    main(sys.argv[1])
