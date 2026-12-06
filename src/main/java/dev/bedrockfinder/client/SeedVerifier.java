package dev.bedrockfinder.client;

import dev.bedrockfinder.engine.BedrockNoise;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

/**
 * Checks the entered seed against the bedrock the client has actually received from the server
 * (loaded chunks around the player, y = -63..-60). A wrong seed agrees only ~70-85 % of the time,
 * a correct vanilla-generated world agrees 100 %. This is the only way a client-side mod can
 * confirm that the seed really belongs to the server's world and that worldgen is not customised.
 */
final class SeedVerifier {
    enum Status { CONFIRMED, MISMATCH, NO_DATA }
    record Result(Status status, int samples, double agreement) {}

    private SeedVerifier() {}

    static Result verify(ClientLevel level, long seed, int playerX, int playerZ) {
        if (level.getMinY() != -64) return new Result(Status.NO_DATA, 0, 0);
        BedrockNoise noise = new BedrockNoise(seed);
        int pcx = playerX >> 4, pcz = playerZ >> 4;
        int samples = 0, agree = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int cx = pcx - 8; cx <= pcx + 8; cx++) {
            for (int cz = pcz - 8; cz <= pcz + 8; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        int x = (cx << 4) + dx, z = (cz << 4) + dz;
                        for (int y = -63; y <= -60; y++) {
                            boolean actual = level.getBlockState(pos.set(x, y, z)).is(Blocks.BEDROCK);
                            samples++;
                            if (actual == noise.isBedrockReference(x, y, z)) agree++;
                        }
                    }
                }
                if (samples > 60_000) break;
            }
        }
        if (samples < 2_000) return new Result(Status.NO_DATA, samples, 0);
        double ag = agree / (double) samples;
        return new Result(ag >= 0.995 ? Status.CONFIRMED : Status.MISMATCH, samples, ag);
    }
}
