"""Dumps the plan phases on a few synthetic boards, for the Java comparison
test (PlanParityTest).

Per board: the triangulation the Python's maps are built from (vertices and
the triangles kept, per layer), then the phases one after another as
``router._route_once`` runs them, with one worker: the decomposition, the
candidates (``generate_all``), the selection, the commit, negotiated rip-up
(with every progress event it sends), settling (legalise, refinement, filling,
undoing detours, planning vias again), the geometry (``router._realize``) and
sliding the vias (and on two boards the same with three connections placed
at a time, ``params.batch``). After each phase what was decided: every connection's
layer, pieces and vias, every wire's steps, the via sites, what is open, the
metrics, and the gates' loads, capacities and history.

  PYTHONPATH=../WeaveEngine:tools ../WeaveEngine/.venv/bin/python tools/dump_plan.py src/test/resources/parity/plan_synthetic.json
"""
import json
import math
import sys

from bench.generators import channel, escape, random_grid, smd_two_layer
from tests.conftest import grid_board
from tests.test_own_copper import one_front_two_back, pad_at_the_wall
from tests.test_router import crossing_board
from weaveengine import router
from weaveengine.plan import candidates as cand_mod
from weaveengine.plan.commit import commit_all
from weaveengine.plan.context import Context, Layer, Options, decompose
from weaveengine.plan.ripup import negotiate, settle
from weaveengine.plan.select import select
from weaveengine.plan.slide import slide
from weaveengine.topo import planar_map, sites
from weaveengine.topo.costs import CostParams


def multi_board():
    """tests/conftest.py's grid board, with nets of four or five pads."""
    board = grid_board(6, 10.0, seed=4)
    for pad in board.pads:
        pad.net_id = pad.pad_id % 8
    return board


def boards():
    return {
        "crossing": crossing_board(),
        "smd_two_layer_6": smd_two_layer(6, seed=10),
        "multi": multi_board(),
        "grid_8x8_random": random_grid(8, 8, nets=14, seed=4),
        "one_front_two_back": one_front_two_back(),
        "pad_at_the_wall": pad_at_the_wall(),
        "crossing_6": crossing_board(6),
        "smd_two_layer_10": smd_two_layer(10, seed=3),
        "escape_5x5": escape(5, seed=7),
        "channel_10": channel(10, seed=9),
    }


def steps_json(steps):
    return [list(map(int, s)) for s in steps]


def state(ctx):
    """What the phases decided, as it stands."""
    layers = []
    for layer in ctx.layers:
        st, pmap = layer.state, layer.pmap
        n = pmap.num_edges
        layers.append({
            "wires": [[int(w), steps_json(p)] for w, p in st.wire_path.items()],
            "paths": [int(w) for w in layer.paths],
            "sites": [[int(pad), s.centre[0], s.centre[1], s.net, s.keep, bool(s.active)] for pad, s in pmap.sites.items()],
            "edges": n, "triangles": pmap.num_triangles, "log": len(sites.log(pmap)),
            "load": [float(x) for x in st.load[:n]],
            "cap": [float(x) for x in st.cap[:n]],
            "hist": [[e, float(st.hist[e])] for e in range(n) if st.hist[e]],
            "demand": [[e, float(d)] for e, d in enumerate(layer.demand[:n]) if d],
            "overflowed": [int(e) for e in st.overflowed_gates()],
        })
    return {
        "unrouted": sorted(int(w) for w in ctx.unrouted),
        "violations": ctx.violations(),
        "length": ctx.estimated_length(),
        "rounds": ctx.rounds,
        "pres_fac": ctx.params.pres_fac,
        "next": [ctx.next_wire, ctx.next_pad],
        "conns": [[int(w), c.layer, list(c.pieces), list(c.sites), c.parent, c.src, c.dst, c.fails, c.dead, c.air_len]
                  for w, c in ctx.conns.items()],
        "copper": [[int(w), cu] for w, cu in ctx.copper().items()],
        "layers": layers,
    }


def geometry(ctx, lines, violations):
    return {
        "lines": [[int(w), [list(p) for p in line]] for w, line in sorted(lines.items())],
        "violations": sorted([v.kind, sorted(int(w) for w in v.wires)] for v in violations),
        "vias": [[int(pad), s.centre[0], s.centre[1]] for pad, s in ctx.layers[0].pmap.sites.items() if s.active],
    }


def run(board, batch=1):
    layers = [Layer(i, name, planar_map.build(board, i)) for i, name in enumerate(board.layers)]
    out = {"maps": [{"verts": [[float(x), float(y)] for x, y in zip(l.pmap.vx.tolist(), l.pmap.vy.tolist())],
                     "tris": l.pmap.tri_v.tolist()} for l in layers]}
    pairs, buried = decompose(board, layers)
    out["pairs"] = [list(map(int, p)) for p in pairs]
    out["buried"] = [int(p) for p in buried]
    events = []
    holder = {}

    def sink(event):
        if event["type"] == "progress":
            ctx = holder["ctx"]
            e = {k: v for k, v in event.items() if k != "type"}
            e["at"] = [ctx.violations(), ctx.estimated_length(), len(ctx.unrouted)]
            events.append(e)

    params = CostParams.for_map(layers[0].pmap)
    params.batch = batch
    ctx = Context(board, layers, pairs, params, Options(portfolio=1), 0, 1, None, sink)
    holder["ctx"] = ctx
    out["setup"] = {
        "params": {"pres_fac": ctx.params.pres_fac, "via_cost": ctx.params.via_cost, "lambda_x": ctx.params.lambda_x},
        "pairs": sorted(ctx.pairs),
        "conns": [[w, c.net_id, c.src, c.dst, c.air_len, c.weight, list(c.layers),
                   {str(li): list(p.gates) for li, p in c.airwire.items()},
                   {str(li): sorted(g) for li, g in c.demand_gates.items()}] for w, c in ctx.conns.items()],
        "demand": [[[e, float(d)] for e, d in enumerate(l.demand) if d] for l in layers],
    }
    ctx.report("candidates")
    cands = cand_mod.generate_all(ctx)
    out["candidates"] = [[int(w), [[c.layer, c.score, c.route.cost, c.route.length, list(c.path.gates)] for c in cs]]
                         for w, cs in cands.items()]
    ctx.report("global selection")
    selection = select(ctx, cands)
    out["selection"] = [[int(w), int(ci)] for w, ci in selection.items()]
    failed = commit_all(ctx, cands, selection)
    out["commit"] = {"failed": [int(w) for w in failed], "state": state(ctx)}
    negotiate(ctx)
    out["negotiate"] = state(ctx)
    settle(ctx, vias=True)
    out["settle"] = state(ctx)
    lines, violations, wire_net = router._realize(ctx)
    out["realize"] = {"geometry": geometry(ctx, lines, violations), "state": state(ctx)}
    if ctx.options.vias and ctx.options.slide:
        lines, violations, wire_net = slide(ctx, lines, violations, wire_net, router._realize)
        out["slide"] = {"geometry": geometry(ctx, lines, violations), "state": state(ctx)}
    out["events"] = events
    return out


def main(path):
    res = {name: run(b) for name, b in boards().items()}
    # Several connections placed at a time against one snapshot (``params.batch``).
    for name in ("smd_two_layer_6", "multi"):
        res[name + "@batch3"] = run(boards()[name], batch=3)
    with open(path, "w") as f:
        json.dump(res, f)


if __name__ == "__main__":
    main(sys.argv[1])
