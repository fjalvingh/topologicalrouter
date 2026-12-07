package to.etc.rr.topo;

/**
 * One step of a wire: the wire crossed {@code edge} at position {@code
 * slot} after traversing {@code tri}, cutting off its local corner {@code corner}. The first step
 * (the start terminal) has tri = corner = -1.
 */
public record Step(int edge, int tri, int corner, int slot) {}
