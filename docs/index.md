---
menu:
  title: RubberRouter
---
# RubberRouter, a topological PCB autorouter

RubberRouter (`rr` for short) is a PCB autorouter. It reads a board as a Specctra DSN file, routes it, and writes the traces back
as a Specctra session (SES) that KiCad, or any tool that speaks Specctra, imports. With the board's KiCad files
beside the DSN it also keeps what a DSN leaves out: hole clearances, local clearances, the custom design rules,
copper text, the true shapes of pads, which zone has the copper.

It plans the routing as topology first: which side of each pad and trace every connection passes, in a
triangulation of the board. A topology can be changed cheaply and never holds two traces that cross, and
whether everything fits is judged by counting how many traces each narrow place takes. Only then is the
geometry worked out: each trace pulled taut like a rubber band, at the design rules' clearances, with rounded
corners and teardrops. That is where its name comes from.

!w **Not ready for production use.** RubberRouter is work in progress: it changes from day to day, its
!w options and switches may change or go without notice, and its results are still being measured against
!w real boards. Check whatever it gives you with KiCad's design rules check before you have a board made.

![The router's steps, from the board to the session file.](routing-explained/pipeline.svg)

It began as a port of the Python WeaveEngine and has been developed on its own since November 2026. A KiCad
plugin routes a board from inside KiCad's PCB editor ([using it](using/index.md#the-plugin); a first version).

## The documentation

- [Using the router](using/index.md): running it, the KiCad workflow, what it does with a board (planes,
  widths, ball-grid arrays), the command line options, the settings, using it as a library.
- [Routed boards](examples/index.md): pictures of real boards as the router leaves them, with their
  figures, among them a 484-ball BGA.
- [How the router routes, step by step](routing-explained/index.md): the map, capacity, the search, vias, the
  negotiation, the drawing, with pictures made by the router's own code.
- [The architecture](architecture/index.md): how the code is put together, the pipeline in detail, the data a
  connection lives in, threads and determinism.
- [The router's switches](switches/index.md): the `-Dwe.*` settings, by the step of the router they change,
  with what each does, its default and where it stands.
- [The mathematics behind it](mathematics/index.md): the mathematicians and computer scientists whose work
  each step of the router rests on.

How the router is built, tested and measured, and the journal of the work, are in the source repository
(its README, `DEVELOPMENT.md`, `notes/`).

## How this was made

Most of RubberRouter was written by large language models (Anthropic's Claude, in Claude Code), directed,
reviewed and tested by the project's author. Every change was checked against real boards and KiCad's own
design rules check, but you should know how it was made when you decide how far to trust it.

RubberRouter is free software under the GNU General Public License, version 3 or (at your option) any later
version.
