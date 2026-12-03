# How the pictures were made

The pictures of `docs/routing-explained/` and `notes/img/` were not drawn by hand. Each small program here builds a test board, runs the
router's own code on it (`PlanarMap.build`, `Search.route`, `Sites`, `Relax.realize`), and writes an SVG of what
came out. The two diagrams `pipeline.svg` and `corners.svg` are the exception: they are drawn by hand and can be
edited as text. So are all the `sw-*.svg` of `docs/switches/` (2026-12-03): sketches, not to scale, with the
micrometre effects drawn large.

| Picture (in `docs/routing-explained/` or `notes/img/`) | Program | Arguments |
|---|---|---|
| `map.svg` | `MapPicture` | `map.svg` |
| `route.svg` | `RoutePicture` | `route.svg` |
| `via.svg` | `ViaPicture` | `via.svg 2.263 1.511` (the via's point; `scan` lists the points where a via fits) |
| `relax.svg` | `RelaxPicture` | `relax.svg` |
| `missing-disc.svg` | `MissingPicture` | `missing-disc.svg 1 14 1 4 33` (seed, pads, the two wires, the vertex) |
| `untouched-gate.svg` | `MissingPicture` | `untouched-gate.svg 88 14 3 4 17` |

`FindMissing` and `FindMissing2` search random boards for drawing violations next to a vertex outside one
trace's triangles (`FindMissing2` only where the two wires share gates). `CountMissing` counts how often a
within-capacity topology is drawn with violations. All of them were run on 2026-11-24 against the jar of
e3c97a9 plus the measurement switches in the tree; a later router may draw the same boards differently.

To run one (the jar is built for Java 25):

```
J=~/.gradle/jdks/eclipse_adoptium-25-amd64-linux.2/bin
JAR=build/libs/rr-1.0.0-all.jar
mkdir -p /tmp/pics && $J/javac -cp $JAR -d /tmp/pics tools/pictures/*.java
$J/java -cp $JAR:/tmp/pics MapPicture docs/routing-explained/map.svg
```
