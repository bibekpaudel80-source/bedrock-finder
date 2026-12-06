package dev.bedrockfinder.engine;

/**
 * A verified match. (x, z) is the north-west block of the 6x6 window, y is the layer scanned.
 * {@code rotation}: the user's pattern rotated this many degrees clockwise equals the world.
 */
public record Match(int x, int y, int z, int rotation, boolean verified) {
    public double distanceFrom(int px, int pz) {
        double dx = (x + 2.5) - px, dz = (z + 2.5) - pz;   // window centre block
        return Math.sqrt(dx * dx + dz * dz);
    }
    public String coords() { return x + " " + y + " " + z; }
}
