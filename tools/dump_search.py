"""Dumps searches on the synthetic suite (and the demo board), for the Java
comparison test (SearchParityTest).

Per board and layer: the triangulation the Python's map is built from (its
vertices and the triangles kept), the cost parameters, and a deterministic
list of searches (``topo.search.route``) run one after another, each route
found inserted into the state before the next search, with what each search
found: cost, length, gates, triangles, corners and slots, blocking wires,
leads, and (where asked) what it reached.

  ../WeaveEngine/.venv/bin/python tools/dump_search.py src/test/resources/parity/search_synthetic.json
"""
import json
import math
import random
import sys

import numpy as np

from dump_pmap import boards  # noqa: E402  (the same boards as the map comparison)

from weaveengine.topo import planar_map, sites  # noqa: E402
from weaveengine.topo.costs import CostParams  # noqa: E402
from weaveengine.topo.search import route  # noqa: E402
from weaveengine.topo.state import TopoState  # noqa: E402

SEARCHES = 60


def route_json(r):
    if r is None:
        return None
    return {
        "cost": r.cost, "length": r.length, "seed": r.seed, "pad": r.pad,
        "steps": [list(map(int, s)) for s in r.steps],
        "blocking": sorted(int(w) for w in r.blocking),
        "lead": [{"length": p.length, "pad": p.pad, "steps": [list(map(int, s)) for s in p.steps]} for p in r.lead],
    }


def multi_board():
    """tests/conftest.py's grid board, but with nets of four or five pads (for searches through pads of the net)."""
    from tests.conftest import grid_board
    board = grid_board(6, 10.0, seed=4)
    for pad in board.pads:
        pad.net_id = pad.pad_id % 8
    return board


def fingerprint(pmap, state):
    """Everything sites change, in the map and the state."""
    pmap.catch_up()
    n_e, n_t = pmap.num_edges, pmap.num_triangles
    return {
        "tri_v": pmap.tri_v[:n_t].tolist(), "tri_e": pmap.tri_e[:n_t].tolist(), "tri_n": pmap.tri_n[:n_t].tolist(),
        "edge_v": pmap.edge_v[:n_e].tolist(), "edge_t": pmap.edge_t[:n_e].tolist(),
        "kind": pmap.edge_kind[:n_e].tolist(), "owner": pmap.edge_owner[:n_e].tolist(),
        "len": pmap.edge_len[:n_e].tolist(), "width": pmap.edge_width[:n_e].tolist(),
        "vx": pmap.vx.tolist(), "vy": pmap.vy.tolist(),
        "cap": state.cap.tolist(), "load": state.load.tolist(),
        "order": [list(o) for o in state.gate_order], "corner": [list(c) for c in state.corner_cnt],
        "paths": {str(w): [list(map(int, s)) for s in p] for w, p in state.wire_path.items()},
        "sites": [[int(pad), sorted(int(e) for e in site.spokes), site.net] for pad, site in pmap.sites.items()],
        "log": [e["kind"] for e in sites.log(pmap)],
        "free": [[list(map(int, x)) for x in slot] for slot in sites.free_slots(pmap)],
    }


def with_sites(board, pmap, state, wire):
    """Sites made, woken, routed to, moved and deleted; and searches among them."""
    rng = random.Random(77)
    keep = sites.keep_off(board.rules)
    order = list(range(pmap.num_triangles))
    rng.shuffle(order)
    made, steps = [], []
    for t in order:
        if len(made) >= 8:
            break
        if sites.room(pmap, t, sites.incentre(pmap, t)) > 0.3:
            try:
                made.append(sites.create(pmap, state, t, sites.incentre(pmap, t)))
                steps.append(["site", t, made[-1].pad, len(made[-1].spokes)])
            except ValueError:
                steps.append(["refused", t])
    pads = sorted(p for p in pmap.pad_edges if p not in pmap.sites)
    for k, site in enumerate(made):
        if k % 2 == 0 and sites.fits(pmap, state, site, keep):
            sites.set_net(pmap, state, site, 900 + k, keep)
            a = pads[(7 * k) % len(pads)]
            r = route(pmap, state, a, site.pad, hard_cap=True, net=site.net)
            steps.append(["wake", site.pad, route_json(r)])
            if r is not None:
                wire += 1
                state.insert(wire, r.steps, net=site.net)
    for k in range(10):
        a, b = rng.sample(pads, 2)
        r = route(pmap, state, a, b, hard_cap=True)
        steps.append(["search", a, b, route_json(r)])
        if r is not None:
            wire += 1
            state.insert(wire, r.steps)
    for site in made:
        if site.active:
            reach = min(pmap.edge_len_list[e] for e in site.spokes)
            angle = rng.random() * 2 * math.pi
            point = (site.centre[0] + 0.2 * reach * math.cos(angle), site.centre[1] + 0.2 * reach * math.sin(angle))
            steps.append(["move", site.pad, sites.move(pmap, state, site, point)])
        else:
            steps.append(["delete", site.pad, sites.delete(pmap, state, site)])
    for k in range(6):
        a, b = rng.sample(pads, 2)
        r = route(pmap, state, a, b, hard_cap=True)
        steps.append(["search", a, b, route_json(r)])
        if r is not None:
            wire += 1
            state.insert(wire, r.steps)
    return {"steps": steps, "after": fingerprint(pmap, state)}


def run(board, layer, site_test=False):
    pmap = planar_map.build(board, layer)
    verts = [[float(x), float(y)] for x, y in zip(pmap.vx.tolist(), pmap.vy.tolist())]
    tris = pmap.tri_v.tolist()
    state = TopoState(pmap)
    params = CostParams.for_map(pmap)
    rng = random.Random(1000 + layer)
    pads = sorted(pmap.pad_edges)
    by_net = {}
    for p in pads:
        by_net.setdefault(pmap.pad_net.get(p, -1), []).append(p)
    pairs_of_net = [ps for n, ps in sorted(by_net.items()) if n >= 0 and len(ps) >= 2]
    done = []      # pairs routed so far
    searches = []
    last = None
    wire = 0
    for i in range(SEARCHES if len(pads) >= 2 else 0):
        kind = i % 7
        if i % 3 == 2 and done:
            a, b = rng.choice(done)                 # again: beside its own wire, if it has one
        elif i % 2 == 0 and pairs_of_net:
            a, b = rng.sample(rng.choice(pairs_of_net), 2)
        else:
            a, b = rng.sample(pads, 2)
        net = pmap.pad_net.get(a, -1) if pmap.pad_net.get(a, -1) == pmap.pad_net.get(b, -1) else -1
        spec = {"kind": kind, "src": a, "dst": b, "net": net}
        kw = {}
        if kind == 0:
            pass
        elif kind == 1:
            kw = dict(params=params, hard_cap=True, net=net)
        elif kind == 2:
            kw = dict(params=params, net=net, through=True)
        elif kind == 3:
            kw = dict(params=params, mode="relaxed")
        elif kind == 4:
            kw = dict(params=params, net=net, reach=True)
        elif kind == 5:
            pen = {int(g): 2.0 + 0.25 * (j % 3) for j, g in enumerate(last.gates)} if last is not None else {}
            spec["penalty"] = [[g, v] for g, v in pen.items()]
            kw = dict(params=params, penalty=pen, net=net)
        else:
            if last is not None and len(last.steps) > 2:
                t = last.steps[len(last.steps) // 2][1]
                x, y = pmap.tri_cen[t]
                spec["seeds"] = [[int(t), 1.5, x, y]]
                spec["src"] = None
                kw = dict(params=params, seeds=(np.array([t]), np.array([1.5]), np.array([x]), np.array([y])), net=net)
            else:
                kw = dict(params=params)
        res = route(pmap, state, spec["src"], b, **kw)
        reach = None
        if kind == 4:
            res, seen = res
            if seen is not None:
                fin = [int(t) for t in np.nonzero(np.isfinite(seen.best))[0]]
                reach = {"finite": len(fin), "best": [[t, float(seen.best[t])] for t in fin[:40]],
                         "pads": [[int(p), c, int(n)] for p, (c, n) in seen.pads.items()]}
                if fin:
                    t = fin[len(fin) // 2]
                    reach["route_to"] = [t, route_json(seen.route_to(t))]
        spec["route"] = route_json(res)
        if reach is not None:
            spec["reach"] = reach
        if res is not None and kind != 3 and not res.lead and res.seed == -1:
            wire += 1
            try:
                state.insert(wire, res.steps, net=net if net >= 0 else None)
                spec["inserted"] = wire
                done.append((a, b))
                last = res
            except ValueError:
                pass
        searches.append(spec)
    for n, ps in [(n, ps) for n, ps in sorted(by_net.items()) if n >= 0 and len(ps) >= 3]:
        # through the other pads of its net, if that is the way
        res = route(pmap, state, ps[0], ps[-1], params=params, net=n, through=True)
        searches.append({"kind": 2, "src": ps[0], "dst": ps[-1], "net": n, "route": route_json(res)})
    out = {
        "verts": verts, "tris": tris,
        "params": {"cross_penalty": params.cross_penalty, "lambda_x": params.lambda_x, "via_cost": params.via_cost},
        "searches": searches,
    }
    if site_test:
        out["sites"] = with_sites(board, pmap, state, wire)
    return out


def main(out):
    res = {}
    every = dict(boards())
    every["multi"] = multi_board()
    for name, b in every.items():
        res[name] = [run(b, layer, site_test=name.startswith("grid") or name in ("multi", "demo"))
                     for layer in range(len(b.layers))]
    with open(out, "w") as f:
        json.dump(res, f)


if __name__ == "__main__":
    main(sys.argv[1])
