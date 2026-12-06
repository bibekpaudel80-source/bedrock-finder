package dev.bedrockfinder.engine;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Re-implementation of the Overworld bedrock-floor decision used by Minecraft's
 * noise-based world generation (1.18+ surface rules).
 *
 * <h3>How vanilla decides where bedrock goes</h3>
 * The Overworld surface rules contain
 * {@code verticalGradient("bedrock_floor", bottom(), aboveBottom(5))} -> BEDROCK.
 * With the Overworld's min-Y of -64 that is a gradient from y=-64 (always bedrock)
 * to y=-59 (never bedrock). For -64 < y < -59 the block is bedrock iff
 * <pre>  positionalRandom.at(x, y, z).nextFloat() &lt; map(y, -64, -59, 1.0, 0.0)</pre>
 * i.e. P(bedrock) = 0.8 / 0.6 / 0.4 / 0.2 at y = -63 / -62 / -61 / -60.
 *
 * <h3>Where the randomness comes from</h3>
 * <ol>
 *   <li>RandomState: {@code factory0 = Xoroshiro(upgradeSeedTo128bit(worldSeed)).forkPositional()}</li>
 *   <li>{@code factory0.fromHashOf("minecraft:bedrock_floor").forkPositional()} = final factory</li>
 *   <li>per block: {@code factory.at(x,y,z)} = Xoroshiro(Mth.getSeed(x,y,z) ^ factoryLo, factoryHi)</li>
 * </ol>
 * Nothing in this path depends on chunk generation order, biomes or neighbouring blocks,
 * so the bedrock floor is a pure function of (worldSeed, x, y, z).
 * (Custom datapacks / modded worldgen that change the surface rules are NOT modelled.)
 */
public final class BedrockNoise {
    public static final int MIN_Y = -64;
    public static final int FALSE_AT_AND_ABOVE = -59;

    private static final long GOLDEN_RATIO_64 = -7046029254386353131L;
    private static final long SILVER_RATIO_64 = 7640891576956012809L;

    private final long factoryLo;
    private final long factoryHi;
    /** r (24 random bits) < limit[y - (-63)] <=> bedrock, for y = -63..-60. */
    private final long[] limit = new long[4];

    public BedrockNoise(long worldSeed) {
        long[] s = upgradeSeedTo128bit(worldSeed);
        Xoro root = new Xoro(s[0], s[1]);
        long a = root.nextLong();          // forkPositional(): two consecutive nextLong() calls
        long b = root.nextLong();
        long[] h = md5Hash("minecraft:bedrock_floor");
        Xoro named = new Xoro(a ^ h[0], b ^ h[1]);   // fromHashOf(name)
        this.factoryLo = named.nextLong();           // ...forkPositional()
        this.factoryHi = named.nextLong();
        for (int y = -63; y <= -60; y++) {
            double d = gradient(y);
            limit[y + 63] = (long) Math.ceil(d * 16777216.0);  // r/2^24 < d  <=>  r < d*2^24 (exact)
        }
    }

    /** Mth.map(y, -64, -59, 1.0, 0.0) exactly as vanilla computes it. */
    static double gradient(int y) {
        double t = (y - (double) MIN_Y) / (FALSE_AT_AND_ABOVE - (double) MIN_Y); // inverseLerp
        return 1.0 + t * (0.0 - 1.0);                                            // lerp
    }

    public long factoryLo() { return factoryLo; }
    public long factoryHi() { return factoryHi; }
    public long limitForLayer(int y) { return limit[y + 63]; }

    /** Probability that a block at this layer is bedrock. */
    public static double probability(int y) {
        if (y <= MIN_Y) return 1.0;
        if (y >= FALSE_AT_AND_ABOVE) return 0.0;
        return gradient(y);
    }

    /**
     * Reference implementation: goes through a full Xoroshiro state object and float
     * arithmetic, mirroring vanilla's call sequence. Slow; used for verification.
     */
    public boolean isBedrockReference(int x, int y, int z) {
        if (y <= MIN_Y) return true;
        if (y >= FALSE_AT_AND_ABOVE) return false;
        double d = gradient(y);
        Xoro r = new Xoro(mthGetSeed(x, y, z) ^ factoryLo, factoryHi);
        return r.nextFloat() < d;
    }

    /** Fast path used by the scanner: only the first output of the generator is needed. */
    public boolean isBedrockFast(int x, int y, int z) {
        if (y <= MIN_Y) return true;
        if (y >= FALSE_AT_AND_ABOVE) return false;
        long lo = mthGetSeed(x, y, z) ^ factoryLo;
        long n = Long.rotateLeft(lo + factoryHi, 17) + lo;
        return (n >>> 40) < limit[y + 63];
    }

    /** net.minecraft.util.Mth#getSeed(int,int,int) - note the int overflow in x*3129871 is intentional. */
    public static long mthGetSeed(int x, int y, int z) {
        long l = (long) (x * 3129871) ^ (long) z * 116129781L ^ (long) y;
        l = l * l * 42317861L + l * 11L;
        return l >> 16;
    }

    static long mixStafford13(long z) {
        z = (z ^ (z >>> 30)) * -4658895280553007687L;
        z = (z ^ (z >>> 27)) * -7723592293110705685L;
        return z ^ (z >>> 31);
    }

    static long[] upgradeSeedTo128bit(long seed) {
        long l = seed ^ SILVER_RATIO_64;
        long m = l + GOLDEN_RATIO_64;
        return new long[]{mixStafford13(l), mixStafford13(m)};
    }

    static long[] md5Hash(String name) {
        try {
            byte[] bs = MessageDigest.getInstance("MD5").digest(name.getBytes(StandardCharsets.UTF_8));
            ByteBuffer bb = ByteBuffer.wrap(bs); // big-endian, like Guava Longs.fromBytes
            return new long[]{bb.getLong(0), bb.getLong(8)};
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Xoroshiro128++ exactly as in net.minecraft.world.level.levelgen.Xoroshiro128PlusPlus. */
    static final class Xoro {
        private long lo, hi;

        Xoro(long lo, long hi) {
            if ((lo | hi) == 0L) { lo = GOLDEN_RATIO_64; hi = SILVER_RATIO_64; }
            this.lo = lo;
            this.hi = hi;
        }

        long nextLong() {
            long l = lo, m = hi;
            long n = Long.rotateLeft(l + m, 17) + l;
            m ^= l;
            lo = Long.rotateLeft(l, 49) ^ m ^ (m << 21);
            hi = Long.rotateLeft(m, 28);
            return n;
        }

        float nextFloat() {
            return (float) (nextLong() >>> 40) * 5.9604645E-8F;
        }
    }
}
