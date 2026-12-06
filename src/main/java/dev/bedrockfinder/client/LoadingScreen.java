package dev.bedrockfinder.client;

import dev.bedrockfinder.engine.SearchJob;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Progress screen; the search itself runs on background threads. */
final class LoadingScreen extends Screen {
    private final SearchJob job;
    private final String note;

    LoadingScreen(SearchJob job, String note) {
        super(Component.literal("Searching"));
        this.job = job;
        this.note = note;
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> back())
                .bounds(width / 2 - 50, height / 2 + 60, 100, 20).build());
    }

    private void back() {
        job.cancel();
        minecraft.setScreenAndShow(new FinderScreen());
    }

    @Override public void onClose() { back(); }

    @Override
    public void tick() {
        if (job.stage() == SearchJob.Stage.DONE) minecraft.setScreenAndShow(new ResultsScreen(job));
        else if (job.stage() == SearchJob.Stage.CANCELLED) minecraft.setScreenAndShow(new FinderScreen());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, Ui.BG);
        super.extractRenderState(g, mx, my, pt);
        int cx = width / 2, y = height / 2 - 60;
        g.centeredText(font, Component.literal("Bedrock Finder - searching"), cx, y, Ui.TEXT);
        String stage = switch (job.stage()) {
            case PREPARING -> "Preparing generator";
            case SCANNING -> "Scanning every block column in range (all 4 rotations)";
            case VERIFYING -> "Verifying matches with reference generator";
            case DONE -> "Done";
            case CANCELLED -> "Cancelled";
            case FAILED -> "Failed";
        };
        g.centeredText(font, Component.literal("Stage: " + stage), cx, y + 16, Ui.ACCENT);

        int bw = 240, bx = cx - bw / 2, by = y + 34;
        Ui.box(g, bx, by, bw, 12, Ui.PANEL, Ui.BORDER);
        g.fill(bx + 1, by + 1, bx + 1 + (int) ((bw - 2) * job.progress()), by + 11, Ui.GREEN);
        g.centeredText(font, Component.literal(String.format("%.1f%%", job.progress() * 100)), cx, by + 3, Ui.TEXT);

        g.centeredText(font, Component.literal(String.format("Positions checked: %,d / %,d", job.windowsChecked(), job.totalWindows())), cx, y + 56, Ui.TEXT);
        g.centeredText(font, Component.literal(String.format("Matches found: %,d", job.matchesFound())), cx, y + 70, Ui.TEXT);
        if (job.expectedMatches() > 5000)
            g.centeredText(font, Component.literal(String.format("Warning: pattern is not selective, ~%,.0f chance matches expected", job.expectedMatches())), cx, y + 84, Ui.YELLOW);
        g.centeredText(font, Component.literal(note), cx, height - 20, Ui.DIM);
        if (job.stage() == SearchJob.Stage.FAILED)
            g.centeredText(font, Component.literal("Error: " + job.error()), cx, y + 98, Ui.RED);
    }

    @Override public boolean isPauseScreen() { return false; }
}
