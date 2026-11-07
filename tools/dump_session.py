"""Writes a small hand-made board and routing with the Python WeaveEngine, so
the Java DSN and SES writers and the session check can be compared with it
(IoTest.sessionParity): the board as a DSN, the routing (JSON), the SES the
Python writes for it, and what io/check.py measures of that SES.

Run with the Python WeaveEngine's interpreter:
  ../WeaveEngine/.venv/bin/python tools/dump_session.py
It writes src/test/resources/parity/handmade.{dsn,routing.json,ses,measure.json}.
"""
import json
import os
from types import SimpleNamespace

from weaveengine.board import Board, Pad, Rules
from weaveengine.io.check import measure
from weaveengine.io.dsn import read_dsn, write_dsn
from weaveengine.io.ses import teardrop_tracks, write_ses
from weaveengine.realize.teardrop import _round


def board() -> Board:
    """The board IoTest.handmadeBoard() builds too."""
    b = Board.rectangle(20.0, 10.0, Rules(0.2, 0.2))
    b.pads += [Pad.circle(0, 2, 3, 0.4, 0), Pad.circle(1, 18, 3, 0.4, 0),
               Pad.circle(2, 2, 7, 0.4, 1), Pad.rect(3, 18, 7, 0.8, 0.6, 1)]
    b.add_keepout([(9, 8), (11, 8), (11, 9), (9, 9)])
    b.net_names = {0: "Net-(R1-Pad2)", 1: "I_5µA"}
    return b


def main() -> None:
    here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    out = os.path.join(here, "src", "test", "resources", "parity")
    dsn = os.path.join(out, "handmade.dsn")
    write_dsn(board(), dsn, name="handmade")
    design = read_dsn(dsn)
    tear = _round((2.0, 3.0), 0.4, (3.0, 3.0), 0.1)
    routing = {
        "polylines": {"0": [[2, 3], [18, 3]], "1": [[2, 7], [10, 4.4], [18, 7]], "2": [[18, 7], [18.00001, 7.000004]]},
        "wire_net": {"0": 0, "1": 1, "2": 1},
        "wire_layer": {"0": 0, "1": 0, "2": 0},
        "vias": [[10, 4.4, 1]],
        "teardrops": {"0": [[list(p) for p in tear]]},
    }
    with open(os.path.join(out, "handmade.routing.json"), "w", encoding="utf-8") as f:
        json.dump(routing, f)
    work = design.board
    vias = [Pad.circle(100 + i, x, y, work.rules.via_diameter / 2.0, net, is_via=True) for i, (x, y, net) in enumerate(routing["vias"])]
    result = SimpleNamespace(
        board=work, vias=vias,
        polylines={int(w): [tuple(p) for p in pts] for w, pts in routing["polylines"].items()},
        wire_net={int(w): n for w, n in routing["wire_net"].items()},
        wire_layer={int(w): n for w, n in routing["wire_layer"].items()},
        teardrops={int(w): [[tuple(p) for p in poly] for poly in polys] for w, polys in routing["teardrops"].items()})
    ses = os.path.join(out, "handmade.ses")
    write_ses(design, result, ses)
    m = measure(design, ses)
    found = {k: getattr(m, k) for k in ("required_clearance", "required_edge", "track_to_pad", "track_to_keepout",
                                        "track_to_track", "track_to_edge", "wrong_width", "crossings", "traces", "vias")}
    found["widths"] = {net: sorted(ws) for net, ws in m.widths.items()}
    found["ok"] = m.ok
    found["strict"] = measure(design, ses, clearance=0.3).ok
    found["tracks"] = [[w, list(a), list(b)] for w, a, b in teardrop_tracks(tear, 0.2)]
    with open(os.path.join(out, "handmade.measure.json"), "w", encoding="utf-8") as f:
        json.dump(found, f)


if __name__ == "__main__":
    main()
