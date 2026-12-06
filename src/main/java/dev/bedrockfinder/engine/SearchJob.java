package dev.bedrockfinder.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Exhaustive, exact bit-parallel scan for a 6x6 bedrock pattern.
 *
 * <p>Why this is not naive brute force: bedrock at every (x,z) is an independent hash of the
 * coordinates, so no seed-independent shortcut can rule out a window without evaluating its
 * cells. Instead of testing each of the ~4e10 windows x 4 rotations cell by cell, we:
 * <ol>
 *   <li>hash each block column of the chosen layer exactly ONCE (64 columns packed into one
 *       64-bit word per Z row), and</li>
 *   <li>test 59 window origins x 4 rotations at once with shifts/ANDs on those words.</li>
 * </ol>
 * Every origin in the square is examined; nothing is skipped or sampled.
 * Work is split into 59-column strips run on a thread pool.
 */
public final class SearchJob {
    public enum Stage { PREPARING, SCANNING, VERIFYING, DONE, CANCELLED, FAILED }

    public record Params(long seed, int layerY, Pattern pattern, int centerX, int centerZ, int radius) {}

    public static final int MAX_STORED_MATCHES = 200_000;
    private static final int WIDTH = 59; // 64-bit word minus 5 columns needed by a 6-wide window

    private final Params p;
    private final int oxMin, oxMax, ozMin, ozMax;
    private final long totalWindows;
    private final int totalStrips;

    private volatile Stage stage = Stage.PREPARING;
    private volatile boolean cancelled;
    private volatile String error = "";
    private final AtomicLong windowsDone = new AtomicLong();
    private final AtomicLong stripsDone = new AtomicLong();
    private final AtomicLong found = new AtomicLong();
    private volatile boolean truncated;
    private volatile List<Match> result = List.of();
    private final ConcurrentLinkedQueue<int[]> raw = new ConcurrentLinkedQueue<>();

    public SearchJob(Params p) {
        if (p.layerY() < -63 || p.layerY() > -60)
            throw new IllegalArgumentException("layer must be -63..-60 (y=-64 is always bedrock, y>=-59 never)");
        this.p = p;
        final int lim = 29_999_984;
        this.oxMin = (int) Math.max(-lim, (long) p.centerX() - p.radius());
        this.oxMax = (int) Math.min(lim, (long) p.centerX() + p.radius() - (Pattern.N - 1));
        this.ozMin = (int) Math.max(-lim, (long) p.centerZ() - p.radius());
        this.ozMax = (int) Math.min(lim, (long) p.centerZ() + p.radius() - (Pattern.N - 1));
        long w = Math.max(0, (long) oxMax - oxMin + 1), h = Math.max(0, (long) ozMax - ozMin + 1);
        this.totalWindows = w * h;
        this.totalStrips = (int) ((w + WIDTH - 1) / WIDTH);
    }

    // ---- observable state (safe to poll from the render thread) ----
    public Stage stage() { return stage; }
    public double progress() { return totalStrips == 0 ? 1.0 : Math.min(1.0, stripsDone.get() / (double) totalStrips); }
    public long windowsChecked() { return windowsDone.get(); }
    public long totalWindows() { return totalWindows; }
    public long matchesFound() { return found.get(); }
    public boolean truncated() { return truncated; }
    public String error() { return error; }
    public List<Match> result() { return result; }
    public boolean isFinished() { return stage == Stage.DONE || stage == Stage.CANCELLED || stage == Stage.FAILED; }
    public Params params() { return p; }
    public void cancel() { cancelled = true; }

    /** Expected number of chance matches, to warn about patterns that are too sparse to be selective. */
    public double expectedMatches() {
        double e = 0;
        for (Pattern r : distinctRotations().keySet()) e += r.matchProbability(p.layerY());
        return e * totalWindows;
    }

    public Thread startAsync() {
        Thread t = new Thread(this::runBlocking, "BedrockFinder-coordinator");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private java.util.Map<Pattern, Integer> distinctRotations() {
        java.util.LinkedHashMap<Pattern, Integer> m = new java.util.LinkedHashMap<>();
        for (int k = 0; k < 4; k++) m.putIfAbsent(p.pattern().rotated(k), k * 90);
        return m;
    }

    public void runBlocking() {
        try {
            stage = Stage.PREPARING;
            BedrockNoise noise = new BedrockNoise(p.seed());
            List<Pattern> rots = new ArrayList<>();
            List<Integer> degs = new ArrayList<>();
            distinctRotations().forEach((pat, deg) -> { rots.add(pat); degs.add(deg); });
            int[][] ops = new int[rots.size()][];
            for (int k = 0; k < rots.size(); k++) {
                List<Integer> l = new ArrayList<>();
                for (int r = 0; r < Pattern.N; r++)
                    for (int c = 0; c < Pattern.N; c++)
                        if (rots.get(k).care(r, c)) { l.add(r); l.add(c); l.add(rots.get(k).bedrock(r, c) ? 1 : 0); }
                ops[k] = l.stream().mapToInt(Integer::intValue).toArray();
            }
            if (totalWindows == 0) { result = List.of(); stage = Stage.DONE; return; }

            stage = Stage.SCANNING;
            int threads = Math.max(1, Runtime.getRuntime().availableProcessors() - 2);
            ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
                Thread t = new Thread(r, "BedrockFinder-worker");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
            try {
                List<Future<?>> fs = new ArrayList<>(totalStrips);
                for (int s = 0; s < totalStrips; s++) {
                    final int strip = s;
                    fs.add(pool.submit(() -> scanStrip(noise, strip, ops, degs)));
                }
                for (Future<?> f : fs) f.get();
            } finally {
                pool.shutdownNow();
            }
            if (cancelled) { stage = Stage.CANCELLED; return; }

            // Independent re-verification with the slow reference implementation.
            stage = Stage.VERIFYING;
            List<Match> out = new ArrayList<>(raw.size());
            for (int[] m : raw) {
                if (cancelled) { stage = Stage.CANCELLED; return; }
                Pattern pat = p.pattern().rotated(m[2] / 90);
                if (!verify(noise, pat, m[0], m[1]))
                    throw new IllegalStateException("internal consistency error at " + m[0] + "," + m[1]);
                out.add(new Match(m[0], p.layerY(), m[1], m[2], true));
            }
            out.sort(Comparator.comparingDouble((Match m) -> m.distanceFrom(p.centerX(), p.centerZ()))
                    .thenComparingInt(Match::x).thenComparingInt(Match::z));
            result = List.copyOf(out);
            stage = Stage.DONE;
        } catch (Throwable t) {
            if (t instanceof InterruptedException) Thread.currentThread().interrupt();
            error = String.valueOf(t.getMessage() == null ? t : t.getMessage());
            stage = Stage.FAILED;
        }
    }

    private boolean verify(BedrockNoise noise, Pattern pat, int ox, int oz) {
        for (int r = 0; r < Pattern.N; r++)
            for (int c = 0; c < Pattern.N; c++)
                if (pat.care(r, c) && noise.isBedrockReference(ox + c, p.layerY(), oz + r) != pat.bedrock(r, c))
                    return false;
        return true;
    }

    private void scanStrip(BedrockNoise noise, int strip, int[][] ops, List<Integer> degs) {
        if (cancelled) return;
        final int x0 = oxMin + strip * WIDTH;
        final int count = Math.min(WIDTH, oxMax - x0 + 1);
        final long valid = (1L << count) - 1;
        final long fLo = noise.factoryLo(), fHi = noise.factoryHi();
        final long limit = noise.limitForLayer(p.layerY());
        final long yl = p.layerY();
        final long[] xterm = new long[64];
        for (int i = 0; i < 64; i++) xterm[i] = (long) ((x0 + i) * 3129871); // int overflow intended (vanilla)
        final long[] ring = new long[Pattern.N];
        final int rows = ozMax - ozMin + 1;

        for (int t = 0; t < rows + Pattern.N - 1; t++) {
            if ((t & 4095) == 0 && cancelled) return;
            final int z = ozMin + t;
            final long zt = (long) z * 116129781L ^ yl;
            long row = 0;
            for (int i = 0; i < 64; i++) {
                long l = xterm[i] ^ zt;
                l = (l * l * 42317861L + l * 11L) >> 16;           // Mth.getSeed
                long lo = l ^ fLo;
                long n = Long.rotateLeft(lo + fHi, 17) + lo;       // first Xoroshiro128++ output
                if ((n >>> 40) < limit) row |= 1L << i;            // nextFloat() < gradient(y)
            }
            ring[t % Pattern.N] = row;
            if (t < Pattern.N - 1) continue;
            final int base = t - (Pattern.N - 1);                  // window origin row index
            final int oz = ozMin + base;
            for (int k = 0; k < ops.length; k++) {
                long m = valid;
                final int[] o = ops[k];
                for (int q = 0; q < o.length && m != 0; q += 3) {
                    long sh = ring[(base + o[q]) % Pattern.N] >>> o[q + 1];
                    m &= (o[q + 2] == 1) ? sh : ~sh;
                }
                while (m != 0) {
                    int bit = Long.numberOfTrailingZeros(m);
                    m &= m - 1;
                    if (found.incrementAndGet() <= MAX_STORED_MATCHES) raw.add(new int[]{x0 + bit, oz, degs.get(k)});
                    else truncated = true;
                }
            }
        }
        windowsDone.addAndGet((long) count * rows);
        stripsDone.incrementAndGet();
    }
}
