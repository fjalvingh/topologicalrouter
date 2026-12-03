---
menu:
  sort: 60
---
# The mathematics behind it

The router is some forty-five thousand lines of Java, but almost every idea in it was found by someone
else, often a century ago, and usually for quite another purpose. This page names them, with the step of the
router that rests on their work. The steps themselves are explained in
[how the router routes](../routing-explained/index.md).

## The map

**Hermann Minkowski** (1864–1909). The router first grows every piece of copper by the clearance plus half a
trace, and from then on treats a trace as a line of no width: a line that stays outside the grown shapes keeps
its clearance ([the map](../routing-explained/index.md#4-the-map)). A shape grown by a disc is the *Minkowski
sum* of the two. Much of the care in the map is about following that sum exactly, round corners and all
([the corner cut](../switches/map/index.md)).

**Leonhard Euler** (1707–1783). The free space between the grown shapes is cut into triangles. Euler's formula
for planar graphs (vertices − edges + faces = 2) is why a triangulation of *n* points has only about 3*n* edges
and 2*n* triangles, so that the map of a large board stays a manageable size.

**Boris Delaunay** (Delone, 1890–1980). The triangles are those of a *constrained Delaunay triangulation*.
Delaunay defined the triangulation in 1934 by its "empty circle" property, which avoids long thin triangles; the
constrained form, which keeps the outlines of the copper as edges, is due to **L. Paul Chew** (1987). Each
triangle side between two pieces of copper is a *gate*, a narrow place the traces pass through.

**Georgy Voronoy** (1868–1908). His diagram, the division of the plane by which point is nearest, is the dual
of Delaunay's triangulation. The router does not build it, but the sides of Delaunay's triangles join points
that are neighbours in his diagram, which is why the gates lie at the narrow places between neighbouring
copper.

## Topology first

**Henri Poincaré** (1854–1912). The router decides first which side of every obstacle each trace passes, and
only at the end where exactly. Two ways between the same ends that can be deformed into each other without
crossing an obstacle are the same *homotopy class*; the theory of these classes, and the fundamental group that
counts them, begins with Poincaré's *Analysis Situs* (1895). What the router negotiates is, for every
connection, a homotopy class, written down as the gates it crosses and its place in the order of the wires in
each.

**Camille Jordan** (1838–1922). A closed curve in the plane divides it into an inside and an outside: the
Jordan curve theorem (1887; proved in full by Oswald Veblen in 1905). It is why the order of the wires along a
gate is enough to know that no two traces cross, and why a topology the router keeps can never hold a crossing.

## What fits

**Karl Menger** (1902–1985). Whether a topology can be drawn is judged by counting: a gate's width says how
many traces pass it, and too many is "over-full" ([capacity](../routing-explained/index.md#5-capacity-how-many-traces-fit-through-a-gate)).
Menger's theorem (1927) says that the number of disjoint paths between two parts of a graph equals the smallest
number of points that separates them: what passes a narrow place is limited by its narrowest cut. The
measurement that proves a drawing impossible (`we.t1.split`: more traces cross a straight cut than its width
holds) is this cut condition. **Lester Ford and Delbert Fulkerson** (1956) gave it the form of maximum flow and
minimum cut, and **Haruko Okamura and Paul Seymour** (1981) showed that in planar graphs, under conditions on
where the ends lie, the cut condition is not only necessary but enough for many paths to be routed at once.

## Nets

**Jakob Steiner** (1796–1863). The shortest way to join the pads of a net may need branch points of its own: a
*Steiner tree*. The router joins a net's pads by a minimum spanning tree of pad-to-pad connections instead, as
most routers do. Over the pads' positions such a tree is at most about a fifth longer than the shortest Steiner
tree (Fan Chung and Ronald Graham, 1985, on a conjecture of Edgar Gilbert and Henry Pollak).

## Choosing and negotiating

**Julian Besag** (1945–2010), a statistician. Each connection first gets several candidate routes, and one is
chosen for each so that the whole crosses itself least. The choice is made by *iterated conditional modes*
(1986): every connection in turn takes its best candidate given the others, until nothing changes; the router
repeats it from a few random starts.

The search itself is **A\*** (Peter Hart, Nils Nilsson and Bertram Raphael, 1968), built on **Edsger
Dijkstra**'s shortest paths (1959). The negotiation, in which crowded gates grow dearer round by round until the
connections share the board, follows **PathFinder** (Larry McMurchie and Carl Ebeling, 1995), made for routing
FPGAs.

## The drawing

**John Hershberger and Jack Snoeyink** (1994) showed how to find the shortest path in a given homotopy class
among polygonal obstacles. That is what the drawing aims at: each trace pulled taut like a rubber band inside the
corridor its topology gives it, against discs at the corners it bends round
([drawing the traces](../routing-explained/index.md#10-drawing-the-traces)). It goes back to the *funnel*
algorithm for shortest paths through a chain of triangles, of **Bernard Chazelle** (1982) and of **Der-Tsai Lee
and Franco Preparata** (1984).

## Topological routing of boards

The idea of routing a board by topology first is older than this router. **Finch, Mackenzie, Balsdon and
Symonds** of Racal-Redac described it at the Design Automation Conference in 1984, and
**Tal Dayan**'s thesis *Rubber-band based topological router* (University of California, Santa Cruz, 1997)
worked it out for printed circuit boards; it lives on in TopoR. The Python WeaveEngine, from which RubberRouter
was ported, worked out its own form of the method and measured it; its design document is the record of that.
