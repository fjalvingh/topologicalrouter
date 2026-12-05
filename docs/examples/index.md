---
menu:
  title: Routed boards
  sort: 20
---
# Routed boards

What the router makes of real boards, as it leaves them: drawn by its own picture code from the session file
it wrote, the top layer red, the bottom blue, inner layers green and yellow. Each picture is one run; the
caption gives its figures. Every session shown checks clean against its board's rules by the router's own
check; what KiCad finds is said where it differs.

## Boards that route in full

![ulx3s, a four-layer FPGA board with a 381-ball BGA at 0.8 mm pitch: 494 of 494 connections (its 463 signals and the joins of its planes), 514 vias, 34 minutes.](ulx3s.png)

ulx3s (an open-source ECP5 board, (c) EMARD, MIT licence) routed with the defaults of 2026-12-05: every signal and every plane group
joined, the session clean by the board's rules. KiCad counts 2 of its 831 connections open (a GND pad of the
display connector to its pour, and a +3V3 via to its trace on an inner layer). It also finds traces too near the copper
bridge of the board's three solder jumpers (RP1 to RP3): that copper reaches into the jumpers' own pads, and
the router does not yet keep a trace that lands on such a pad clear of it.

![ulx3s's BGA (U1): every ball reached, the outer rings between the balls, the inner ones through vias to the inner layers and the back.](ulx3s-bga.png)

![km11g-big, a dense two-layer board of the km11-2 project: 396 of 396 connections, 308 vias, 7 minutes.](km11g-big.png)

km11g-big is drawn from a run with the defaults of the morning of 2026-12-05. With `atRule`, a default since
that evening, the same seed leaves 2 of its 396 connections open; over the perturbed bench the difference is
within the noise (4.8 open a variant against 4.4).

![blinkSP1, surface-mount parts at fine pitch: 58 of 58 connections, 40 vias, 10 seconds.](blinkSP1.png)

## A board that does not, yet

The board the router is being made for: the omnibone mainboard, four layers (two of them planes), 3400 pads and a
484-ball BGA at 1.0 mm pitch (U1, an FPGA). The run shown routes its nine differential pairs as pairs
(`-Dwe.pairs=true`, still off by default; 2026-12-05, seed 0): 1216 of 1243 connections, 1888 vias, the session
clean against the board's rules. KiCad counts 26 of its 2358 connections open and one error: one pair's lengths
differ by more than its rule (ETH_TRD2, which had no room for a meander). It took 3 h 49 min.

![The omnibone mainboard, routed with its differential pairs: 1216 of 1243 connections.](mainboard.png)

The BGA close up: the balls of the outer rings leave between their neighbours; the inner ones, and the power
balls, go down through dog-bone vias (a short trace from the ball to a via beside it), the signals to leave on
the other layer, the power balls to reach their plane. Inside the part the traces are necked to the board's
escape rule.

![The mainboard's BGA (U1): ways out between the balls, and dog-bone vias.](mainboard-bga.png)

### The differential pairs

Seven of the nine pairs are laid as pairs, six of them with their two lengths equal to the micrometre; KiCad
measures them coupled over 90 % of their length. Two are left open, boxed in by the board's other nets. A
pair is routed as one wide trace and then laid as its two traces at the gap its class asks for; where the
lengths differ, the shorter one gets a meander.

![Three Ethernet pairs from the jack J1603 (left) to the connector J1601 (right), side by side over 70 mm; at the jack each pair fans out to its two pins.](mainboard-eth.png)

![The PCIe pairs beside the BGA: one parts round its two coupling capacitors and joins again, one has a meander on one side to make its lengths equal.](mainboard-pcie.png)
