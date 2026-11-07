package to.etc.weaveengine.topo;

/**
 * One step of a wire (topo/state.py ``Step``): the wire crossed {@code edge} at position {@code
 * slot} after traversing {@code tri}, cutting off its local corner {@code corner}. The first step
 * (the start terminal) has tri = corner = -1.
 */
public record Step(int edge, int tri, int corner, int slot) {}
