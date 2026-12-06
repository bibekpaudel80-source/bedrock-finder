package dev.bedrockfinder.engine;

import java.util.*;

/** Dependency-free self test. Run: java -cp out dev.bedrockfinder.engine.EngineSelfTest */
public final class EngineSelfTest {
    static int failures = 0;
    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] a) {
        Random rnd = new Random(12345);

        // 1. fast path == reference path (different code paths: raw first-output vs full Xoroshiro state + float math)
        boolean same = true;
        for (int s = 0; s < 20 && same; s++) {
            BedrockNoise n = new BedrockNoise(rnd.nextLong());
            for (int i = 0; i < 200_000; i++) {
                int x = rnd.nextInt(60_000_000) - 30_000_000, z = rnd.nextInt(60_000_000) - 30_000_000;
                int y = -66 + rnd.nextInt(10);
                if (n.isBedrockFast(x, y, z) != n.isBedrockReference(x, y, z)) { same = false; break; }
            }
        }
        check(same, "fast scan path equals reference path (4M random points, 20 seeds)");

        // 2. layer densities must match the vanilla gradient 1.0/0.8/0.6/0.4/0.2/0
        BedrockNoise n = new BedrockNoise(-4172144997902289642L);
        double[] want = {0.8, 0.6, 0.4, 0.2};
        boolean dens = true;
        for (int y = -63; y <= -60; y++) {
            long hit = 0, tot = 4_000_000;
            for (int i = 0; i < tot; i++) if (n.isBedrockFast(i % 2000 - 1000, y, i / 2000 - 1000)) hit++;
            double f = hit / (double) tot;
            System.out.printf("      y=%d density=%.4f (expected %.1f)%n", y, f, want[y + 63]);
            if (Math.abs(f - want[y + 63]) > 0.003) dens = false;
        }
        check(dens, "bedrock density per layer matches gradient");
        check(n.isBedrockFast(5, -64, 5) && !n.isBedrockFast(5, -59, 5), "y=-64 always bedrock, y>=-59 never");

        // 3. rotation algebra
        boolean[] g = new boolean[36];
        g[0] = true; g[1] = true; g[8] = true; g[35] = true;
        Pattern p = Pattern.of(g, true);
        check(p.rotated(4).equals(p) && !p.rotated(1).equals(p), "four 90-degree turns = identity");
        check(p.rotate90().bedrock(0, 5) && p.bedrock(0, 0), "top-left cell moves to top-right on clockwise turn");

        // 4. exhaustive cross-check: optimized bit-parallel scan vs naive cell-by-cell scan
        for (int layer : new int[]{-63, -60}) {
            for (boolean exact : new boolean[]{true, false}) {
                long seed = rnd.nextLong();
                BedrockNoise bn = new BedrockNoise(seed);
                int cx = 1234, cz = -5678, R = 400;
                // plant: read the real pattern at (cx+100, cz-50), then hand the engine a rotated copy
                boolean[] sel = new boolean[36];
                for (int r = 0; r < 6; r++) for (int c = 0; c < 6; c++) sel[r * 6 + c] = bn.isBedrockReference(cx + 100 + c, layer, cz - 50 + r);
                Pattern world = Pattern.of(sel, exact);
                Pattern given = world.rotated(3);   // R270(world); engine must find rotation 90 at the planted origin
                SearchJob.Params prm = new SearchJob.Params(seed, layer, given, cx, cz, R);
                SearchJob job = new SearchJob(prm);
                job.runBlocking();
                Set<String> fast = new TreeSet<>();
                for (Match m : job.result()) fast.add(m.x() + "," + m.z() + "," + m.rotation());
                Set<String> naive = new TreeSet<>();
                Map<Pattern, Integer> rots = new LinkedHashMap<>();
                for (int k = 0; k < 4; k++) rots.putIfAbsent(given.rotated(k), k * 90);
                for (int ox = cx - R; ox <= cx + R - 5; ox++)
                    for (int oz = cz - R; oz <= cz + R - 5; oz++)
                        for (var e : rots.entrySet()) {
                            boolean ok = true;
                            for (int r = 0; r < 6 && ok; r++) for (int c = 0; c < 6 && ok; c++)
                                if (e.getKey().care(r, c) && bn.isBedrockReference(ox + c, layer, oz + r) != e.getKey().bedrock(r, c)) ok = false;
                            if (ok) naive.add(ox + "," + oz + "," + e.getValue());
                        }
                boolean planted = fast.stream().anyMatch(s -> s.startsWith((cx + 100) + "," + (cz - 50) + ","));
                check(job.stage() == SearchJob.Stage.DONE && fast.equals(naive) && planted,
                        "layer " + layer + (exact ? " exact" : " selected-only") + ": scan == naive (" + fast.size() + " matches), planted origin found");
            }
        }

        // 5. throughput -> extrapolation to the full 100,000-block radius
        SearchJob.Params big = new SearchJob.Params(42L, -60, Pattern.of(new boolean[36], true).rotated(0), 0, 0, 6000);
        boolean[] sparse = new boolean[36];
        for (int i = 0; i < 36; i += 5) sparse[i] = true;
        big = new SearchJob.Params(42L, -61, Pattern.of(sparse, true), 0, 0, 6000);
        SearchJob job = new SearchJob(big);
        long t0 = System.nanoTime();
        job.runBlocking();
        double sec = (System.nanoTime() - t0) / 1e9;
        double rate = job.totalWindows() / sec;
        System.out.printf("      %d windows in %.2fs = %.1f M windows/s on %d cpu(s) (%d matches)%n",
                job.totalWindows(), sec, rate / 1e6, Runtime.getRuntime().availableProcessors(), job.result().size());
        double full = 199_996.0 * 199_996.0;
        System.out.printf("      extrapolated full 100k-radius scan on this machine: %.0f s%n", full / rate);
        check(job.stage() == SearchJob.Stage.DONE, "large scan completes");

        System.out.println(failures == 0 ? "ALL TESTS PASSED" : failures + " TEST(S) FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
