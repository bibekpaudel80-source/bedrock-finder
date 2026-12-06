package dev.bedrockfinder.client;

import dev.bedrockfinder.engine.Pattern;
import dev.bedrockfinder.engine.SearchJob;
import dev.bedrockfinder.engine.SeedParser;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/** Main GUI: 6x6 pattern grid, seed box, Search / Clear. */
public final class FinderScreen extends Screen {
    static final int RADIUS = 100_000;
    private static final int CELL = 22, GAP = 2, GRID = 6 * CELL + 5 * GAP;

    // Kept between openings so the player does not have to retype everything.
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
        }).bounds(bx, gy + 132, bw, 20).build());
        refreshLabels();
    }

    private void refreshLabels() {
        layerButton.setMessage(Component.literal("Layer: Y = " + layerY));
        modeButton.setMessage(Component.literal(exact ? "Empty = no bedrock" : "Empty = don't care"));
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
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() == 0) {
            double mx = event.x() - gx, my = event.y() - gy;
            if (mx >= 0 && my >= 0 && mx < GRID && my < GRID) {
                int c = (int) (mx / (CELL + GAP)), r = (int) (my / (CELL + GAP));
                if (mx - c * (CELL + GAP) < CELL && my - r * (CELL + GAP) < CELL && c < 6 && r < 6) {
                    selected[r * 6 + c] = !selected[r * 6 + c];
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, Ui.BG);
        super.extractRenderState(g, mouseX, mouseY, partial);
        int cx = width / 2;
        g.centeredText(font, Component.literal("Bedrock Finder"), cx, 14, Ui.TEXT);
        g.centeredText(font, Component.literal("Click squares to mark bedrock (top view: north up, east right)"), cx, 26, Ui.DIM);

        for (int r = 0; r < 6; r++)
            for (int c = 0; c < 6; c++) {
                int x = gx + c * (CELL + GAP), y = gy + r * (CELL + GAP);
                boolean hover = mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL;
                Ui.box(g, x, y, CELL, CELL, Ui.PANEL, hover ? Ui.ACCENT : Ui.BORDER);
                if (selected[r * 6 + c]) Ui.bedrockIcon(g, x + 2, y + 2, CELL - 4);
            }

        int ix = cx + 14;
        boolean overworld = minecraft.level != null && minecraft.level.dimension().equals(Level.OVERWORLD);
        g.text(font, Component.literal("Dimension: Overworld"), ix, gy, overworld ? Ui.GREEN : Ui.RED);
        g.text(font, Component.literal("Radius: " + String.format("%,d", RADIUS) + " blocks"), ix, gy + 14, Ui.TEXT);
        g.text(font, Component.literal("(square, centred on you)"), ix, gy + 26, Ui.DIM);
        int n = 0; for (boolean b : selected) if (b) n++;
        g.text(font, Component.literal("Selected: " + n + " / 36"), ix, gy + 40, Ui.TEXT);

        int ey = gy + GRID + 12;
        if (!error.isEmpty()) g.centeredText(font, Component.literal(error), cx, ey, Ui.RED);
        g.centeredText(font, Component.literal("The seed must belong to this server's world. Custom world generation, "
                + "datapacks or modded terrain make predictions invalid."), cx, height - 22, Ui.DIM);
        g.centeredText(font, Component.literal("Client-side only: no commands, no server data, other players are never queried."),
                cx, height - 12, Ui.DIM);
    }

    @Override public boolean isPauseScreen() { return false; }
}
