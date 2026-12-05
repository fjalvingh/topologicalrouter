---
menu:
  sort: 60
---
# Exact

[All switches](../index.md)

The drawing keeps a trace off what it bends round, not off everything near it, and it falls short of its aim by
a few micrometres here and there. The margin (`--margin`, 0.001 mm) used to hide that; at a small margin KiCad's
DRC sees it. The exact step (`realize.Exact`) measures every trace of a layer against the board's rules
themselves (`Drc.checkExact`), and where a trace comes too near by a little, pushes the corner nearest the
trouble, or the two corners of the segment there, away by what is missing and a little more. A trace's two ends
stay where they are. A push is kept only if the layer is no worse for it: no violation deeper than before and
no more of them. The violations are taken in the order the check gives them, so it is deterministic.

![The exact step](sw-exact.svg)

It runs at two places: right after each drawing of a layer, before the repair judges the drawing (`exact.early`,
on, for shortfalls up to 5 um), and once on the kept routing after smoothing (`exact`, off, up to 20 um).

| Switch | Default | Status | What it does |
|---|---|---|---|
| <a id="we-exact-early"></a>`we.exact.early` | on | default | The step after each drawing of a layer, inside the drawing's rounds. PCBWorld 97 of 99 with it among the night's switches (2026-11-29); decided on by the user. |
| <a id="we-exact-earlymost"></a>`we.exact.earlyMost` | 0.005 | knob | mm: the most the early step pushes. At 0.02 it trades PCBWorld 0045 for 0203. |
| <a id="we-exact"></a>`we.exact` | off | candidate | The step on the kept routing, after smoothing. Beside `padArcs` it adds nothing measurable (2026-12-01); stays off. |
| <a id="we-exact-most"></a>`we.exact.most` | 0.02 | knob | mm: the most a trace may be short and still be pushed by the late step; deeper is the repair's matter. |
| <a id="we-exact-local"></a>`we.exact.local` | on | knob | A push measured from the trouble near the violation only. Off: from the whole of what is near. |
| <a id="we-exact-chain"></a>`we.exact.chain` | on | knob | A trace squeezed between one that cannot move and a third: the push passed on along the chain. |
| <a id="we-exact-live"></a>`we.exact.live` | on | knob | The check's indexes kept between pushes (`Drc.Live`). Off: each check from scratch (RAM Selector Tree 374 s against 4643 s; the SES byte-identical). |
| <a id="we-exact-debug"></a>`we.exact.debug` | off | tool | Each edge violation seen, with the trace's corners near it, printed. |

Evidence: `notes/09-stock-taking.md`, "The night of 2026-11-28" and the sections after it.
