---
menu:
  title: Routed boards
  sort: 20
---
# Routed boards

What the router makes of real boards, as it leaves them: drawn by its own picture code (`rr board.dsn --svg
out.svg`), the top layer red, the bottom blue. The figures are one run of the defaults each; every session file
shown checks clean against its board's rules.

## Three boards that route in full

![km11g-big, a dense two-layer board of the km11-2 project: 396 of 396 connections, 308 vias, 4.5 minutes.](km11g-big.png)

![ALU, a large through-hole board: 409 of 409 connections, 2 vias, 18 seconds.](ALU.png)

![blinkSP1, surface-mount parts at fine pitch: 58 of 58 connections, 31 vias, 15 seconds.](blinkSP1.png)

## A board that does not, yet

The board the router is being made for: the omnibone mainboard, four layers (two of them planes), 3400 pads and a
484-ball BGA at 1.0 mm pitch (U1, an FPGA). One run of the defaults (2026-12-02, seed 0): 1217 of 1243
connections routed, 1930 vias, the session clean against the board's rules; KiCad counts 25 of its 2358
connections open. It took 3 h 43 min. The picture is drawn by the same code from that run's session file.

![The omnibone mainboard, routed: 1217 of 1243 connections.](mainboard.png)

The BGA close up: the balls of the outer rings leave between their neighbours; the inner ones, and the power
balls, go down through dog-bone vias (a short trace from the ball to a via beside it), the signals to leave on
the other layer, the power balls to reach their plane. Inside the part the traces are necked to the board's
escape rule.

![The mainboard's BGA (U1): ways out between the balls, and dog-bone vias.](mainboard-bga.png)
