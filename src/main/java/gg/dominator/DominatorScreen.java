package gg.dominator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

public final class DominatorScreen extends Screen {
    private static final String[] TABS = { "MODULES", "PLAYERS", "BASES", "DEEPSLATE", "EVENTS" };

    private static final String[] K_MOD = {
        "pvpEnabled", "pvpEnabled", "pvpEnabled", "pvpEnabled",
        "humanizerEnabled", "humanizerEnabled", "humanizerEnabled", "humanizerEnabled",
        "detectorEnabled", "baseFinderEnabled",
        "deepslateEnabled", "deepslateEnabled", "deepslateEnabled"
    };
    private static final String[] K_FIELD = {
        "pvpRange", "pvpSmoothDeg", "pvpOnTargetRad", "pvpSprintReset",
        "reactionMsMax", "jitterRad", "pauseChance", "swingJitter",
        "detectRadius", "baseMinScore",
        "dsMinScore", "dsHideBelowY", "dsEntityLeaks"
    };
    private static final String[] K_LABEL = {
        "Attack range", "Turn speed", "Aim tolerance", "Sprint reset",
        "Reaction delay max", "Aim wobble", "Pause chance", "Swing jitter",
        "Detect radius", "Min score",
        "Min score", "Hide line Y", "Underground entities"
    };
    private static final double[] K_MIN = { 2.5, 6, 0.02, 0, 100, 0, 0.0, 0, 32, 1, 1, -64, 0 };
    private static final double[] K_MAX = { 4.0, 90, 0.30, 1, 600, 0.08, 0.50, 0.30, 512, 40, 40, 32, 1 };
    private static final boolean[] K_BOOL = { false, false, false, true, false, false, false, false, false, false, false, false, true };

    private final Map<String, int[]> rects = new HashMap<>();
    private int tab = 0;
    private double scroll = 0, maxScroll = 0;
    private String dragging = null;

    public DominatorScreen() {
        super(Text.literal("Dominator Client"));
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        rects.clear();

        ctx.fill(0, 0, width, 28, 0xF016181D);
        ctx.drawText(textRenderer, "DOMINATOR", 10, 9, 0xFF8B9BFF, false);
        int tx = 84;
        for (int i = 0; i < TABS.length; i++) {
            int w = textRenderer.getWidth(TABS[i]) + 12;
            boolean on = i == tab;
            ctx.fill(tx, 6, tx + w, 22, on ? 0xFF232842 : 0xFF14161A);
            ctx.drawText(textRenderer, TABS[i], tx + 6, 10, on ? 0xFFF2F3F5 : 0xFF8B8F9A, false);
            rects.put("tab:" + i, new int[]{ tx, 6, tx + w, 22 });
            tx += w + 4;
        }
        ctx.drawText(textRenderer, "ESC to close", width - 78, 10, 0xFF5B5F6B, false);

        int top = 34, bottom = height - 6;
        switch (tab) {
            case 0: renderModules(ctx, top, bottom); break;
            case 1: renderPlayers(ctx, top, bottom); break;
            case 2: renderFindList(ctx, top, bottom, Scan.baseFinds, false); break;
            case 3: renderDeep(ctx, top, bottom); break;
            default: renderEvents(ctx, top, bottom); break;
        }
    }

    private static String fmt(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.005) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private void renderModules(DrawContext ctx, int top, int bottom) {
        int y = top - (int) scroll;
        int x = 12;
        int cardW = width - 24;
        for (String[] m : DominatorConfig.MODULES) {
            String key = m[0];
            String title = m[1];
            boolean risky = "1".equals(m[2]);
            boolean on = DominatorConfig.flag(key);
            int cardH = 24;
            for (int i = 0; i < K_FIELD.length; i++) if (K_MOD[i].equals(key)) cardH += 16;

            if (y + cardH >= top && y <= bottom) {
                ctx.fill(x, y, x + cardW, y + cardH, on ? 0xFF15171C : 0xFF101114);
                ctx.fill(x, y, x + 2, y + cardH, on ? 0xFF6EE7A8 : 0xFF2A2C33);

                int[] tb = { x + 8, y + 6, x + 40, y + 18 };
                ctx.fill(tb[0], tb[1], tb[2], tb[3], on ? 0xFF1E4A36 : 0xFF26282E);
                ctx.drawText(textRenderer, on ? "ON" : "OFF", tb[0] + 6, tb[1] + 3, on ? 0xFF6EE7A8 : 0xFF8B8F9A, false);
                rects.put("toggle:" + key, tb);

                ctx.drawText(textRenderer, title, x + 48, y + 7, 0xFFF2F3F5, false);
                int lx = x + 48 + textRenderer.getWidth(title) + 8;
                if (risky) ctx.drawText(textRenderer, "RISKY", lx, y + 7, 0xFFFF7B72, false);
                else ctx.drawText(textRenderer, "read-only", lx, y + 7, 0xFF5B5F6B, false);

                int ky = y + 24;
                for (int i = 0; i < K_FIELD.length; i++) {
                    if (!K_MOD[i].equals(key)) continue;
                    String f = K_FIELD[i];
                    ctx.drawText(textRenderer, K_LABEL[i], x + 14, ky + 4, 0xFF8B8F9A, false);
                    if (K_BOOL[i]) {
                        boolean b = DominatorConfig.flag(f);
                        int[] r = { x + 150, ky + 1, x + 182, ky + 11 };
                        ctx.fill(r[0], r[1], r[2], r[3], b ? 0xFF1E4A36 : 0xFF26282E);
                        ctx.drawText(textRenderer, b ? "ON" : "OFF", r[0] + 6, r[1] + 2, b ? 0xFF6EE7A8 : 0xFF8B8F9A, false);
                        rects.put("toggle:" + f, r);
                    } else {
                        double v = DominatorConfig.num(f);
                        int sx1 = x + 150;
                        int sx2 = sx1 + Math.max(60, Math.min(160, width - 260));
                        double frac = (v - K_MIN[i]) / (K_MAX[i] - K_MIN[i]);
                        frac = Math.max(0.0, Math.min(1.0, frac));
                        int knob = sx1 + (int) ((sx2 - sx1) * frac);
                        ctx.fill(sx1, ky + 5, sx2, ky + 7, 0xFF26282E);
                        ctx.fill(sx1, ky + 5, knob, ky + 7, 0xFF8B9BFF);
                        ctx.fill(knob - 2, ky + 3, knob + 2, ky + 9, 0xFFE6E8FF);
                        ctx.drawText(textRenderer, fmt(v), sx2 + 8, ky + 3, 0xFFF2F3F5, false);
                        rects.put("slider:" + f, new int[]{ sx1 - 4, ky, sx2 + 4, ky + 14, i });
                    }
                    ky += 16;
                }
            }
            y += cardH + 6;
        }
        maxScroll = Math.max(0, y + (int) scroll - bottom + 6);
    }

    private void renderPlayers(DrawContext ctx, int top, int bottom) {
        int y = top;
        ctx.drawText(textRenderer, "PLAYER", 14, y, 0xFF5B5F6B, false);
        ctx.drawText(textRenderer, "DIST", 150, y, 0xFF5B5F6B, false);
        ctx.drawText(textRenderer, "POS", 210, y, 0xFF5B5F6B, false);
        ctx.drawText(textRenderer, "FACING", 330, y, 0xFF5B5F6B, false);
        ctx.drawText(textRenderer, "GEAR", 392, y, 0xFF5B5F6B, false);
        y += 12;
        List<Detect.Rec> list = new ArrayList<>(Detect.tracked.values());
        list.sort((a, b) -> Double.compare(a.dist, b.dist));
        if (list.isEmpty()) {
            ctx.drawText(textRenderer, "No players tracked yet.", 14, y + 8, 0xFF5B5F6B, false);
        }
        for (Detect.Rec r : list) {
            if (y > bottom - 12) break;
            ctx.drawText(textRenderer, r.name, 14, y, 0xFFF2F3F5, false);
            ctx.drawText(textRenderer, Math.round(r.dist) + "m", 150, y, 0xFF8B8F9A, false);
            ctx.drawText(textRenderer, r.x + " " + r.y + " " + r.z, 210, y, 0xFF8B8F9A, false);
            ctx.drawText(textRenderer, r.facing ? "facing you" : "-", 330, y, r.facing ? 0xFFFF7B72 : 0xFF5B5F6B, false);
            ctx.drawText(textRenderer, r.gear, 392, y, 0xFF8B8F9A, false);
            y += 12;
        }
        maxScroll = 0;
    }

    private void renderFindList(DrawContext ctx, int top, int bottom, List<Scan.Find> src, boolean showSource) {
        int y = top - (int) scroll;
        if (src.isEmpty()) {
            ctx.drawText(textRenderer, "Nothing logged yet - load some chunks.", 14, top + 8, 0xFF5B5F6B, false);
            maxScroll = 0;
            return;
        }
        for (int i = src.size() - 1; i >= 0; i--) {
            Scan.Find f = src.get(i);
            if (y + 26 >= top && y <= bottom) {
                ctx.fill(12, y, width - 12, y + 24, 0xFF121317);
                ctx.drawText(textRenderer, String.valueOf(f.score), 18, y + 4, 0xFFF0C674, false);
                ctx.drawText(textRenderer, f.x + ", " + f.y + ", " + f.z, 48, y + 4, 0xFFF2F3F5, false);
                String meta = f.dim + "  chunk " + f.cx + "," + f.cz + "  " + f.dist + "m"
                        + (showSource ? "  " + f.source : "") + (f.masked ? "  pre-painted" : "");
                ctx.drawText(textRenderer, meta, 180, y + 4, 0xFF8B8F9A, false);
                ctx.drawText(textRenderer, f.parts, 18, y + 13, 0xFF5B5F6B, false);
            }
            y += 28;
        }
        maxScroll = Math.max(0, y + (int) scroll - bottom + 6);
    }

    private void renderDeep(DrawContext ctx, int top, int bottom) {
        int y = top;
        ctx.drawText(textRenderer, "Chunks parsed " + Scan.chunksScanned, 14, y, 0xFF8B8F9A, false);
        ctx.drawText(textRenderer, "Pre-masked " + Scan.chunksPreMasked, 170, y, 0xFF8B8F9A, false);
        ctx.drawText(textRenderer, "Shadow hits " + Scan.shadowHits, 300, y, 0xFF8B8F9A, false);
        ctx.drawText(textRenderer, "Leak hits " + Scan.leakHits, 420, y, 0xFF8B8F9A, false);
        ctx.drawText(textRenderer, "Paint floods " + Scan.paintFloods, 520, y, 0xFF8B8F9A, false);
        y += 14;
        renderFindList(ctx, y, bottom, Scan.deepFinds, true);
        if (Scan.deepFinds.isEmpty()) maxScroll = 0;
    }

    private void renderEvents(DrawContext ctx, int top, int bottom) {
        int y = top;
        int n = DominatorClient.EVENTS.size();
        for (int i = Math.max(0, n - ((bottom - top) / 11 + 1)); i < n; i++) {
            if (y > bottom - 10) break;
            ctx.drawText(textRenderer, DominatorClient.EVENTS.get(i), 14, y, 0xFF8B8F9A, false);
            y += 11;
        }
        maxScroll = 0;
    }

    private void applySlider(String field, int idx, double mouseX) {
        int[] r = rects.get("slider:" + field);
        if (r == null) return;
        int sx1 = r[0] + 4;
        int sx2 = r[2] - 4;
        double f = (mouseX - sx1) / Math.max(1.0, sx2 - sx1);
        f = Math.max(0.0, Math.min(1.0, f));
        double span = K_MAX[idx] - K_MIN[idx];
        double step = span > 100 ? 1.0 : (span > 10 ? 0.5 : 0.01);
        double v = K_MIN[idx] + f * span;
        v = Math.round(v / step) * step;
        DominatorConfig.set(field, v);
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() == 0) {
            double mx = click.x();
            double my = click.y();
            for (Map.Entry<String, int[]> e : rects.entrySet()) {
                int[] r = e.getValue();
                if (mx < r[0] || mx > r[2] || my < r[1] || my > r[3]) continue;
                String k = e.getKey();
                if (k.startsWith("tab:")) {
                    tab = Integer.parseInt(k.substring(4));
                    scroll = 0;
                    maxScroll = 0;
                    return true;
                }
                if (k.startsWith("toggle:")) {
                    String f = k.substring(7);
                    DominatorConfig.set(f, DominatorConfig.flag(f) ? 0 : 1);
                    DominatorConfig.save();
                    return true;
                }
                if (k.startsWith("slider:")) {
                    dragging = k.substring(7);
                    applySlider(dragging, r[4], mx);
                    return true;
                }
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        if (dragging != null) {
            int[] r = rects.get("slider:" + dragging);
            if (r != null) {
                applySlider(dragging, r[4], click.x());
                return true;
            }
        }
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (dragging != null) {
            dragging = null;
            DominatorConfig.save();
            return true;
        }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (tab == 0 || tab == 2 || tab == 3) {
            scroll = Math.max(0.0, Math.min(maxScroll, scroll - vertical * 18.0));
            return true;
        }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }

    @Override
    public void close() {
        DominatorConfig.save();
        super.close();
    }
}
