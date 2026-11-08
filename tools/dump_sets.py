"""Dumps the iteration order of Python sets of ints, for the Java's util.PySet
(PySetTest): sets built from lists, intersected with lists, and made in a
comprehension, of random gate numbers as the router's sets hold them.

  ../WeaveEngine/.venv/bin/python tools/dump_sets.py src/test/resources/parity/pyset.json
"""
import json
import random
import sys


def or_update(lists):
    """What topo.sites.flip does with its wires and the map's moved wires: a | b, updated
    from lists, merged into a set made anew and then into one that has keys already."""
    a = set(lists[0]) | set(lists[-1])
    for l in lists[1:]:
        a.update(l)
    moved = set()
    moved.update(a)
    first = list(moved)
    moved.update(lists[0][::-1])
    moved.update(set(lists[-1][:3]) | set(lists[0][:7]))
    return [list(a), first, list(moved)]


def churn(rng):
    """What Context.unrouted goes through: set(dict) of connection ids, keys
    taken out and put back (dummies), and the order it iterates in after each
    fiftieth operation."""
    n = rng.randrange(5, 600)
    s = set(dict.fromkeys(range(1, n + 1)))
    ops, seen = [], []
    for k in range(rng.randrange(10, 400)):
        w = rng.randrange(1, n + 1 + n // 3)
        if rng.random() < 0.55:
            s.discard(w)
            ops.append(-w)
        else:
            s.add(w)
            ops.append(w)
        if k % 50 == 49:
            seen.append(list(s))
    return {"n": n, "ops": ops, "seen": seen}


def main(out: str) -> None:
    rng = random.Random(5)
    cases = []
    for n in range(120):
        top = rng.choice([20, 300, 5000, 60000, 2 ** 20])
        lists = [[rng.randrange(top) for _ in range(rng.randrange(1, rng.choice([5, 40, 300])))] for _ in range(rng.randrange(1, 4))]
        lists[1:] = [l + rng.sample(lists[0], min(len(lists[0]), 5)) for l in lists[1:]]
        cases.append({"lists": lists, "set": list(set(lists[0])),
                      "intersection": list(set(lists[0]).intersection(*lists[1:])),
                      "union": list({g for l in lists for g in l}),
                      "or_update": or_update(lists), "churn": churn(rng)})
    with open(out, "w") as f:
        json.dump(cases, f)


if __name__ == "__main__":
    main(sys.argv[1])
