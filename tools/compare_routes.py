"""The end-to-end table of PORTING.md and bench/results-java.md: each real board
routed by the Python's command line (tools/dump_route.py) and by the Java's
(to.etc.weaveengine.bench.DumpRoute), with 8 workers, and by the Java's with
1 worker and the same 8 raced variants (--portfolio 8).

Expects in DIR, per board (spaces as underscores): py_<board>.json/.out/.time,
java8_<board>.json/.ses/.time, java1_<board>.json/.ses/.time (the .time files
from /usr/bin/time -f "%e s wall, %M KB").

  python3 tools/compare_routes.py DIR
"""
import filecmp
import json
import os
import re
import sys

BOARDS = ["Word of RAM", "ALU", "ulx3s", "blinkSP1", "RAM Selector Tree", "Micromouse2026PCB"]


def measured(printed: str) -> dict:
    """The command line's line "measured from ...": its gaps, crossings and verdict."""
    line = next(l for l in printed.splitlines() if l.startswith("measured from"))
    gap = lambda what: float(re.search(what + r" (-?[0-9.]+|inf)", line)[1])
    keepout = re.search(r"trace-keepout (-?[0-9.]+)", line)
    return {"pad": gap("trace-pad"), "track": gap("trace-trace"), "edge": gap("trace-edge"),
            "keepout": float(keepout[1]) if keepout else None,
            "crossings": int(re.search(r"(\d+) crossings", line)[1]), "ok": line.endswith("-> OK")}


def wall(path: str) -> float:
    return float(open(path).read().split()[0])


def row(name: str, dump: dict, printed: str, seconds: float) -> list[str]:
    s, m = dump["stats"], measured(printed)
    check = ("OK" if m["ok"] else "VIOLATIONS") + f", {m['crossings']} crossings"
    gaps = f"{m['pad']:.4f} / {m['track']:.4f}" + (f" (keepout {m['keepout']:.4f})" if m["keepout"] is not None and m["keepout"] < 0 else "")
    return [f"{s['routed']}/{s['connections']}", str(s["vias"]), f"{s['copper']:.1f}", check, gaps,
            f"{seconds:.1f}"]


def main(where: str) -> None:
    head = ("| Board | | routed | vias | copper (mm) | check of the SES | smallest gap trace-pad / trace-trace (mm) | wall (s) |\n"
            "|---|---|---|---|---|---|---|---|")
    out = [head]
    same = []
    for board in BOARDS:
        n = board.replace(" ", "_")
        py = json.load(open(os.path.join(where, f"py_{n}.json")))
        j8 = json.load(open(os.path.join(where, f"java8_{n}.json")))
        j1 = json.load(open(os.path.join(where, f"java1_{n}.json")))
        out.append(f"| {board} | Python | " + " | ".join(row(board, py, open(os.path.join(where, f"py_{n}.out")).read(),
                                                         wall(os.path.join(where, f"py_{n}.time")))) + " |")
        out.append("| | Java | " + " | ".join(row(board, j8, j8["printed"], wall(os.path.join(where, f"java8_{n}.time")))) + " |")
        identical = filecmp.cmp(os.path.join(where, f"java8_{n}.ses"), os.path.join(where, f"java1_{n}.ses"), shallow=False)
        same.append(f"| {board} | {'identical' if identical else 'DIFFERENT'} | {wall(os.path.join(where, f'java1_{n}.time')):.1f} |")
    print("\n".join(out))
    print()
    print("| Board | Java, 1 worker (8 variants) against 8 workers: the SES | wall, 1 worker (s) |\n|---|---|---|")
    print("\n".join(same))


if __name__ == "__main__":
    main(sys.argv[1])
