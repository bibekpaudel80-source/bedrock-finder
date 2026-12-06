package dev.bedrockfinder.client;

import dev.bedrockfinder.engine.Match;
import dev.bedrockfinder.engine.SearchJob;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Scrollable list of verified matches, sorted by distance from where the search started. */
final class ResultsScreen extends Screen {
    private static final int ROW = 14, TOP = 52;
    private final SearchJob job;
    private List<Match> rows;
    private boolean nearestFirst = true;
    private int scroll;
    private String toast = "";
    private long toastUntil;

    ResultsScreen(SearchJob job) {
        super(Component.literal("Results"));
        this.job = job;
        this.rows = new ArrayList<>(job.result());   // already sorted nearest-first
    }

    private int visibleRows() { return Math.max(1, (height - TOP - 40) / ROW); }

    @Override
    protected void init() {
        int cx = width / 2, by = height - 28;
        addRenderableWidget(Button.builder(Component.literal("Copy all"), b -> {
            StringBuilder sb = new StringBuilder();
            for (Match m : rows) sb.append(m.coords()).append("  rot ").append(m.rotation()).append('\n');
            BedrockFinderClient.copy(sb.toString());
            toast("Copied " + rows.size() + " coordinates");
        }).bounds(cx - 155, by, 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Sort: nearest"), b -> {
            nearestFirst = !nearestFirst;
            Collections.reverse(rows);
            b.setMessage(Component.literal(nearestFirst ? "Sort: nearest" : "Sort: farthest"));
            scroll = 0;
        }).bounds(cx - 50, by, 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal("New search"), b -> minecraft.setScreenAndShow(new FinderScreen()))
                .bounds(cx + 55, by, 100, 20).build());
    }

    private void toast(String s) { toast = s; toastUntil = System.currentTimeMillis() + 2000; }

    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        scroll = Math.max(0, Math.min(Math.max(0, rows.size() - visibleRows()), scroll - (int) Math.signum(sy) * 3));
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        int right = width / 2 + 230;
        if (event.button() == 0 && event.x() >= right - 40 && event.x() < right) {
            int i = (int) ((event.y() - TOP) / ROW);
            int idx = scroll + i;
            if (event.y() >= TOP && i < visibleRows() && idx < rows.size()) {
                BedrockFinderClient.copy(rows.get(idx).coords());
                toast("Copied " + rows.get(idx).coords());
                return true;
            }
        }
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, Ui.BG);
        super.extractRenderState(g, mx, my, pt);
        int cx = width / 2, left = cx - 230, right = cx + 230;
        g.centeredText(font, Component.literal("Bedrock Finder - results"), cx, 10, Ui.TEXT);
        g.centeredText(font, Component.literal(String.format("Total matches: %,d (all verified)  |  layer Y=%d  |  X/Z = north-west block of the 6x6 area",
                job.result().size(), job.params().layerY())), cx, 24, Ui.GREEN);
        if (job.truncated())
            g.centeredText(font, Component.literal(String.format("Only the first %,d of %,d matches are listed - use a more selective pattern.",
                    SearchJob.MAX_STORED_MATCHES, job.matchesFound())), cx, 36, Ui.YELLOW);
        else
            g.centeredText(font, Component.literal("Distance is measured from where you pressed Search"), cx, 36, Ui.DIM);

        g.text(font, Component.literal("#"), left, TOP - 10, Ui.DIM);
        g.text(font, Component.literal("X        Y      Z       Rot    Dist    Status"), left + 36, TOP - 10, Ui.DIM);
        int n = Math.min(visibleRows(), rows.size() - scroll);
        for (int i = 0; i < n; i++) {
            Match m = rows.get(scroll + i);
            int y = TOP + i * ROW;
            if ((i & 1) == 0) g.fill(left - 4, y - 2, right + 4, y + ROW - 2, Ui.PANEL);
            double d = m.distanceFrom(job.params().centerX(), job.params().centerZ());
            g.text(font, Component.literal(String.valueOf(scroll + i + 1)), left, y, Ui.DIM);
            g.text(font, Component.literal(String.format("%-9d %-6d %-9d %3d\u00B0  %-7.0f", m.x(), m.y(), m.z(), m.rotation(), d)), left + 36, y, Ui.TEXT);
            g.text(font, Component.literal(m.verified() ? "VERIFIED" : "UNVERIFIED"), left + 36 + 215, y, m.verified() ? Ui.GREEN : Ui.RED);
            g.text(font, Component.literal("[copy]"), right - 40, y, Ui.ACCENT);
        }
        if (rows.isEmpty())
            g.centeredText(font, Component.literal("No match in range for this seed and pattern."), cx, TOP + 20, Ui.YELLOW);
        if (System.currentTimeMillis() < toastUntil)
            g.centeredText(font, Component.literal(toast), cx, height - 38, Ui.GREEN);
    }

    @Override public boolean isPauseScreen() { return false; }
}
