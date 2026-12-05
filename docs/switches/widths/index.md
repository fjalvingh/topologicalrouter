---
menu:
  sort: 30
---
# Widths

[All switches](../index.md)

A net keeps its class's width, with a few exceptions where a trace must be narrower to reach its pad. The rule
the user set (2026-11-22): a trace is narrowed only as a single trace to a single component, or as part of a
rule; narrowing inside a courtyard is fine as long as it ends in there. The command line has the coarse
controls (`--no-ends`, `--no-narrowing`, `--narrow-nets`; see [using the router](../../using/index.md#command-line-options)); these switches are the finer ones.

| Switch | Default | Status | What it does |
|---|---|---|---|
| <a id="we-endsalways"></a>`we.endsAlways` | on | default | A trace wider than the pad it ends on is narrowed near the pad (`Router.ends`) also on a board whose KiCad files hold no local rules. Off: there the end kept its width up to the pad's middle (PCBWorld 0045: a 1.07 mm trace on pads of 0.6 and 0.5 mm, its neighbours drawn into its end). |
| <a id="we-endsleast"></a>`we.endsLeast` | on | default | Such an end may be as narrow as the board's least width, not only down to the board's own trace width (PCBWorld 0071: every trace 2 mm, a pad of 1.9 mm). |
| <a id="we-neckshut"></a>`we.neckShut` | on | default | Where a part's pads cannot be reached at the default width, the nets that end inside its courtyard are narrowed there: halfway to the board's least width if that reaches them, else to it (PCBWorld 0024). `Router.neckShut`. |
| <a id="we-ringapart"></a>`we.ringApart` | off | out | With `neckShut`: the pads of one net on such a part are each joined from outside it, not to each other (0024's ring of four ground bars). The pairs change, the routes still run bar to bar. Not solved. |
| <a id="we-viawideend"></a>`we.viaWideEnd` | on | default | A via keeps other nets' traces as far off as the trace of its net that ends on it needs, where that trace is wider than the via (PCBWorld 0099: a 2.06 mm trace on a 0.889 mm via). `topo.Sites.keepOff`. |
| `we.wideNarrow` | 0 | candidate | K > 0: a trace wider than the board's base trace pays K times the highest price of an over-full gate for each gate that a base trace fits and it does not. K = 1 is the candidate (PCBWorld 0044; the perturbed bench routes the same). `topo.Search`. |

## The ends of a wide trace

![The end on a pad, the end on a via, and the neck inside a courtyard](sw-ends.svg)

**On a pad** (left). A trace keeps its full width to the pad's middle and ends in a round cap. Where the trace is
wider than the pad, the cap stands out of the pad on both sides, and a trace that passes the pad at its
clearance from the *pad* is too near the *cap*. `Router.ends` narrows the trace near the pad to the pad's width.
`endsAlways` does that on every board; `endsLeast` lets the end go below the board's normal trace width.

**On a via** (middle). At a via the trace keeps its width, because `plan.Stitch` sets more vias beside it where
it changes layer. So it is the via that keeps other traces off, as far as the wide trace needs (the dashed
circle), not only as far as the via's own copper needs.

**Inside a courtyard** (right). When no trace at the class's width reaches some of a part's pads, every net
that ends in the part is narrowed from the courtyard's edge in, and nowhere else.

## <a id="we-widenarrow"></a>A wide trace through narrow gates: `wideNarrow`

The first search prices no room, so it may lay a wide trace through gates that only a base trace fits. Such a
gate leaves the connection open whatever is ripped, but the negotiation stalls before its price reaches a
detour's (PCBWorld 0044: a 0.5 mm trace through seven such gates). With `wideNarrow=K` each such gate costs
K x `presCap` from the first search on. At 4 it costs more than two vias. On the bench it touches only the
boards with wide nets, which stay fully routed with more vias or copper (km11g-small 219 vias at 0, 230 at
K = 1, 239 at K = 4); on the mainboard, with the corner cut, it is not worse and gains nothing.
