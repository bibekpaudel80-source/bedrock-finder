package dev.bedrockfinder.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Small drawing helpers shared by the three screens. */
final class Ui {
    static final int BG = 0xFF14161A, PANEL = 0xFF1E2126, BORDER = 0xFF3A3F47, TEXT = 0xFFE6E6E6,
            DIM = 0xFF9AA0A8, GREEN = 0xFF55D66B, RED = 0xFFFF5555, YELLOW = 0xFFFFD25A, ACCENT = 0xFF6FA8FF;

    private Ui() {}

    static void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int border) {
        g.fill(x, y, x + w, y + h, border);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    /** Procedural bedrock-looking tile (no texture/atlas API needed): grey noise blocks. */
    static void bedrockIcon(GuiGraphicsExtractor g, int x, int y, int size) {
        g.fill(x, y, x + size, y + size, 0xFF3B3B3B);
        int cell = Math.max(2, size / 8);
        int n = size / cell;
        for (int i = 0; i < n; i++)
            for (int j = 0; j < n; j++) {
                int h = (i * 73856093) ^ (j * 19349663) ^ (i * j * 83492791);
                int v = 0x28 + ((h >>> 3) & 0x3F);
                g.fill(x + i * cell, y + j * cell, x + (i + 1) * cell, y + (j + 1) * cell, 0xFF000000 | (v << 16) | (v << 8) | v);
            }
    }
}
