package dev.bedrockfinder.engine;

import java.util.Arrays;

/**
 * A 6x6 bedrock pattern viewed from above: row 0 is the north edge (smallest Z),
 * column 0 is the west edge (smallest X). {@code bedrock[r*6+c]} = the cell must be bedrock.
 * {@code care[r*6+c]} = whether the cell is constrained at all (false = "don't care").
 */
public final class Pattern {
    public static final int N = 6;
    private final boolean[] bedrock;
    private final boolean[] care;

    public Pattern(boolean[] bedrock, boolean[] care) {
        if (bedrock.length != N * N || care.length != N * N) throw new IllegalArgumentException("need 36 cells");
        this.bedrock = bedrock.clone();
        this.care = care.clone();
    }

    /** Selected cells are bedrock; empty cells are non-bedrock (exact) or unconstrained. */
    public static Pattern of(boolean[] selected, boolean emptyMustBeNonBedrock) {
        boolean[] care = new boolean[N * N];
        for (int i = 0; i < care.length; i++) care[i] = emptyMustBeNonBedrock || selected[i];
        return new Pattern(selected, care);
    }

    public boolean bedrock(int r, int c) { return bedrock[r * N + c]; }
    public boolean care(int r, int c) { return care[r * N + c]; }

    /** Rotates 90 degrees clockwise (as seen from above): new[r][c] = old[N-1-c][r]. */
    public Pattern rotate90() {
        boolean[] b = new boolean[N * N], k = new boolean[N * N];
        for (int r = 0; r < N; r++)
            for (int c = 0; c < N; c++) {
                b[r * N + c] = bedrock[(N - 1 - c) * N + r];
                k[r * N + c] = care[(N - 1 - c) * N + r];
            }
        return new Pattern(b, k);
    }

    public Pattern rotated(int quarterTurns) {
        Pattern p = this;
        for (int i = 0; i < ((quarterTurns % 4) + 4) % 4; i++) p = p.rotate90();
        return p;
    }

    /** Probability that random world bedrock at layer y satisfies this pattern at one fixed position. */
    public double matchProbability(int y) {
        double p = BedrockNoise.probability(y), prob = 1.0;
        for (int i = 0; i < N * N; i++) if (care[i]) prob *= bedrock[i] ? p : 1.0 - p;
        return prob;
    }

    @Override public boolean equals(Object o) {
        return o instanceof Pattern q && Arrays.equals(bedrock, q.bedrock) && Arrays.equals(care, q.care);
    }
    @Override public int hashCode() { return 31 * Arrays.hashCode(bedrock) + Arrays.hashCode(care); }
}
