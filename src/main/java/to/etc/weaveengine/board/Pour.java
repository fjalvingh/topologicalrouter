package to.etc.weaveengine.board;

import org.locationtech.jts.geom.Geometry;

/** One copper plane: its net, layer index and outline (board.py ``Board.pours`` entries). */
public record Pour(int net, int layer, Geometry outline) {}
