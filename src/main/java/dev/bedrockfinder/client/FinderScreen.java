package dev.bedrockfinder.client;

import dev.bedrockfinder.engine.Pattern;
import dev.bedrockfinder.engine.SearchJob;
import dev.bedrockfinder.engine.SeedParser;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** Main GUI: 6x6 pattern grid, seed box, Search / Clear / Read blocks. */
public final class FinderScreen extends Screen {
    // Radius 12,500 = a 25,000 x 25,000 square centred on the player.
    static final int RADIUS = 12_500;
    private static final int CELL = 22, GAP = 2, GRID = 6 * CELL + 5 * GAP;

    // Kept between openings (until Minecraft is closed) so nothing has to be redone.
    private static final boolean[] selected = new boolean[36];
    private static String seedText = "";
    private static int layerY = -60;
    private static boolean exact = true;

    private EditBox seedBox;
    private Button layerButton, modeButton;
    private String error = "", note = "";
    private int gx, gy;

    public FinderScreen() { super(Component.literal("Bedrock Finder")); }

    @Override
    protected void init() {
        int cx = width / 2;
        gx = cx - GRID - 14;
        gy = 70;
        seedBox = new EditBox(font, cx - 150, 38, 300, 18, Component.literal("World seed"));
        seedBox.setMaxLength(64);
        seedBox.setHint(Component.literal("World seed (number or text)"));
        seedBox.setValue(seedText);
        seedBox.setResponder(s -> seedText = s);
        addRenderableWidget(seedBox);

        // Each grid square is a real button, so clicks use the normal widget path.
        for (int r = 0; r < 6; r++) {
            for (int c = 0; c < 6; c++) {
                final int idx = r * 6 + c;
                addRenderableWidget(Button.builder(Component.empty(), b -> selected[idx] = !selected[idx])
                        .bounds(gx + c * (CELL + GAP), gy + r * (CELL + GAP), CELL, CELL).build());
            }
        }

        int bx = cx + 14, bw = 150;
        layerButton = addRenderableWidget(Button.builder(Component.empty(), b -> {
            layerY = layerY == -60 ? -63 : layerY + 1;   // cycles -63,-62,-61,-60
            refreshLabels();
        }).bounds(bx, gy + 56, bw, 20).build());
        modeButton = addRenderableWidget(Button.builder(Component.empty(), b -> {
            exact = !exact;
            refreshLabels();
        }).bounds(bx, gy + 80, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Search"), b -> startSearch())
                .bounds(bx, gy + 108, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Clear grid"), b -> {
            java.util.Arrays.fill(selected, false);
            error = "";
            note = "";
        }).bounds(bx, gy + 132, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Read blocks under me"), b -> readFromWorld())
                .bounds(bx, gy + 156, bw, 20).build());
        refreshLabels();
    }

    private void refreshLabels() {
        layerButton.setMessage(Component.literal("Layer: Y = " + layerY));
        modeButton.setMessage(Component.literal(exact ? "Empty = no bedrock" : "Empty = don't care"));
    }

    /** Fills the grid from the real blocks at the chosen layer in the 6x6 area around the player. */
    private void readFromWorld() {
        error = ""; note = "";
        var mc = minecraft;
        if (mc.player == null || mc.level == null) { error = "Join a world first."; return; }
        int ox = (int) Math.floor(mc.player.getX()) - 3;   // north-west corner of the 6x6 area
        int oz = (int) Math.floor(mc.player.getZ()) - 3;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int missing = 0;
        for (int r = 0; r < 6; r++) {
            for (int c = 0; c < 6; c++) {
                int x = ox + c, z = oz + r;
                if (!mc.level.hasChunk(x >> 4, z >> 4)) missing++;
                selected[r * 6 + c] = mc.level.getBlockState(pos.set(x, layerY, z)).is(Blocks.BEDROCK);
            }
        }
        exact = true;
        refreshLabels();
        if (missing > 0) error = "Some blocks are not loaded yet - move closer and try again.";
        else note = "Grid filled from the real blocks at Y=" + layerY + " around you (north up, east right).";
    }

    private void startSearch() {
        error = ""; note = "";
        var mc = minecraft;
        if (mc.player == null || mc.level == null) { error = "Join a world first."; return; }
        if (!mc.level.dimension().equals(Level.OVERWORLD)) { error = "Bedrock Finder only supports the Overworld."; return; }
        SeedParser.Result sr = SeedParser.parse(seedText);
        if (!sr.valid()) { error = sr.message(); return; }
        int px = (int) Math.floor(mc.player.getX()), pz = (int) Math.floor(mc.player.getZ());

        SeedVerifier.Result v = SeedVerifier.verify(mc.level, sr.seed(), px, pz);
        if (v.status() == SeedVerifier.Status.MISMATCH) {
            error = String.format("Seed does not reproduce the bedrock around you (%.1f%% agreement over %d blocks). "
                    + "Wrong seed, or the server uses custom world generation.", v.agreement() * 100, v.samples());
            return;
        }
        String verifyNote = v.status() == SeedVerifier.Status.CONFIRMED
                ? "Seed confirmed against " + v.samples() + " nearby bedrock-layer blocks."
                : "Could not confirm seed (not enough bedrock-layer chunks loaded) - results are only as good as the seed.";

        Pattern pattern = Pattern.of(selected.clone(), exact);
        SearchJob job = new SearchJob(new SearchJob.Params(sr.seed(), layerY, pattern, px, pz, RADIUS));
        job.startAsync();
        mc.setScreenAndShow(new LoadingScreen(job, verifyNote + (sr.message().isEmpty() ? "" : "  " + sr.message())));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, Ui.BG);
        super.extractRenderState(g, mouseX, mouseY, partial);   // draws all buttons, incl. the grid squares
        int cx = width / 2;
        g.centeredText(font, Component.literal("Bedrock Finder"), cx, 14, Ui.TEXT);
        g.centeredText(font, Component.literal("Click squares to mark bedrock (top view: north up, east right)"), cx, 26, Ui.DIM);

        // Bedrock icon on top of every selected square.
        for (int r = 0; r < 6; r++)
            for (int c = 0; c < 6; c++)
                if (selected[r * 6 + c])
                    Ui.bedrockIcon(g, gx + c * (CELL + GAP) + 2, gy + r * (CELL + GAP) + 2, CELL - 4);

        int ix = cx + 14;
        boolean overworld = minecraft.level != null && minecraft.level.dimension().equals(Level.OVERWORLD);
        g.text(font, Component.literal("Dimension: Overworld"), ix, gy, overworld ? Ui.GREEN : Ui.RED);
        g.text(font, Component.literal("Area: " + String.format("%,d", RADIUS * 2) + " x " + String.format("%,d", RADIUS * 2)), ix, gy + 14, Ui.TEXT);
        g.text(font, Component.literal("(square, centred on you)"), ix, gy + 26, Ui.DIM);
        int n = 0; for (boolean b : selected) if (b) n++;
        g.text(font, Component.literal("Selected: " + n + " / 36"), ix, gy + 40, Ui.TEXT);

        int ey = gy + 184;
        if (!error.isEmpty()) g.centeredText(font, Component.literal(error), cx, ey, Ui.RED);
        else if (!note.isEmpty()) g.centeredText(font, Component.literal(note), cx, ey, Ui.GREEN);
        g.centeredText(font, Component.literal("The seed must belong to this server's world. Custom world generation, "
                + "datapacks or modded terrain make predictions invalid."), cx, height - 22, Ui.DIM);
        g.centeredText(font, Component.literal("Client-side only: no commands, no server data, other players are never queried."),
                cx, height - 12, Ui.DIM);
    }

    @Override public boolean isPauseScreen() { return false; }
}
