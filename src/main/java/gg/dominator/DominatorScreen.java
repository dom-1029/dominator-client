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
    private static final String[] TABS = { "MODULES", "PLAYERS", "STASHES", "DEEPSLATE", "LOGS" };

    private static final String[] K_MOD = {
        "pvpEnabled", "pvpEnabled", "pvpEnabled", "pvpEnabled",
        "humanizerEnabled", "humanizerEnabled", "humanizerEnabled", "humanizerEnabled",
        "detectorEnabled", "itemTagsEnabled", "itemTagsEnabled", "baseFinderEnabled",
        "deepslateEnabled", "deepslateEnabled", "deepslateEnabled"
    };
    private static final String[] K_FIELD = {
        "pvpRange", "pvpSmoothDeg", "pvpOnTargetRad", "pvpSprintReset",
        "reactionMsMax", "jitterRad", "pauseChance", "swingJitter",
        "detectRadius", "itemTagRange", "itemTagScale", "baseMinScore",
        "dsMinScore", "dsHideBelowY", "dsEntityLeaks"
    };
    private static final String[] K_LABEL = {
        "Attack range", "Turn speed", "Aim tolerance", "Sprint reset",
        "Reaction delay max", "Aim wobble", "Pause chance", "Swing jitter",
        "Detect radius", "Item tag range", "Tag scale", "Min stash score",
        "Min score", "Hide line Y", "Underground entities"
    };
    private static final double[] K_MIN = { 2.5, 6, 0.02, 0, 100, 0, 0.0, 0, 32, 16, 0.40, 5, 5, -64, 0 };
    private static final double[] K_MAX = { 4.0, 90, 0.30, 1, 600, 0.08, 0.50, 0.30, 512, 128, 2.00, 60, 60, 32, 1 };
    private static final boolean[] K_BOOL = { false, false, false, true, false, false, false, false, false, false, false, false, false, false, true };

    private final Map<String, int[]> rects = new HashMap<>();
    private int tab = 0;
    private double scroll = 0, maxScroll = 0;
    private String dragging = null;

    public DominatorScreen() {
        super(Text.literal("Dominator Client"));
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        rects.clear();

        // Dimmed backdrop + centered floating window
        ctx.fill(0, 0, width, height, 0x8808090C);
        int winW = Math.min(540, width - 32);
        int winH = Math.min(340, height - 32);
        int wx = (width - winW) / 2;
        int wy = (height - winH) / 2;

        // Window body & 1px border
        ctx.fill(wx - 1, wy - 1, wx + winW + 1, wy + winH + 1, 0xFF262A36);
        ctx.fill(wx, wy, wx + winW, wy + winH, 0xF5111319);

        // Header bar
        ctx.fill(wx, wy, wx + winW, wy + 30, 0xFF161922);
        ctx.fill(wx, wy + 29, wx + winW, wy + 30, 0xFF262A36);
        ctx.drawText(textRenderer, "DOMINATOR", wx + 12, wy + 11, 0xFF7C8CFF, true);

        int tx = wx + 82;
        for (int i = 0; i < TABS.length; i++) {
            int w = textRenderer.getWidth(TABS[i]) + 12;
            boolean on = i == tab;
            ctx.fill(tx, wy + 7, tx + w, wy + 23, on ? 0xFF252B3D : 0x00000000);
            if (on) ctx.fill(tx, wy + 22, tx + w, wy + 23, 0xFF7C8CFF);
            ctx.drawText(textRenderer, TABS[i], tx + 6, wy + 11, on ? 0xFFFFFFFF : 0xFF8B92A5, false);
            rects.put("tab:" + i, new int[]{ tx, wy + 7, tx + w, wy + 23 });
            tx += w + 4;
        }

        // Clear button on list tabs
        if (tab >= 2) {
            int cw = 42;
            int cx1 = wx + winW - cw - 10;
            int cy1 = wy + 7;
            ctx.fill(cx1, cy1, cx1 + cw, cy1 + 16, 0xFF241B22);
            ctx.drawText(textRenderer, "Clear", cx1 + 8, cy1 + 4, 0xFFFF8787, false);
            rects.put("clear", new int[]{ cx1, cy1, cx1 + cw, cy1 + 16 });
        }

        int top = wy + 36;
        int bottom = wy + winH - 8;
        int left = wx + 10;
        int right = wx + winW - 10;

        ctx.enableScissor(wx, wy + 30, wx + winW, wy + winH);
        switch (tab) {
            case 0: renderModules(ctx, left, right, top, bottom); break;
            case 1: renderPlayers(ctx, left, right, top, bottom); break;
            case 2: renderFindList(ctx, left, right, top, bottom, Scan.baseFinds, false); break;
            case 3: renderDeep(ctx, left, right, top, bottom); break;
            default: renderEvents(ctx, left, right, top, bottom); break;
        }
        ctx.disableScissor();
    }

    private static String fmt(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.005) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private void renderModules(DrawContext ctx, int left, int right, int top, int bottom) {
        int y = top - (int) scroll;
        int cardW = right - left;
        for (String[] m : DominatorConfig.MODULES) {
            String key = m[0];
            String title = m[1];
            boolean risky = "1".equals(m[2]);
            boolean on = DominatorConfig.flag(key);
            int cardH = 26;
            for (int i = 0; i < K_FIELD.length; i++) if (K_MOD[i].equals(key)) cardH += 17;

            if (y + cardH >= top - 20 && y <= bottom + 20) {
                ctx.fill(left, y, left + cardW, y + cardH, on ? 0xFF171B24 : 0xFF13161D);
                ctx.fill(left, y, left + 2, y + cardH, on ? 0xFF6EE7B7 : 0xFF2D3342);

                int[] tb = { left + 10, y + 7, left + 42, y + 19 };
                ctx.fill(tb[0], tb[1], tb[2], tb[3], on ? 0xFF1B4332 : 0xFF232733);
                ctx.drawText(textRenderer, on ? "ON" : "OFF", tb[0] + 6, tb[1] + 2, on ? 0xFF6EE7B7 : 0xFF8B92A5, false);
                rects.put("toggle:" + key, tb);

                ctx.drawText(textRenderer, title, left + 50, y + 9, 0xFFF3F4F6, false);
                int lx = left + 50 + textRenderer.getWidth(title) + 8;
                if (risky) ctx.drawText(textRenderer, "COMBAT", lx, y + 9, 0xFFFF8787, false);
                else ctx.drawText(textRenderer, "UTILITY", lx, y + 9, 0xFF6B7280, false);

                int ky = y + 26;
                for (int i = 0; i < K_FIELD.length; i++) {
                    if (!K_MOD[i].equals(key)) continue;
                    String f = K_FIELD[i];
                    ctx.drawText(textRenderer, K_LABEL[i], left + 14, ky + 3, 0xFF9CA3AF, false);
                    if (K_BOOL[i]) {
                        boolean b = DominatorConfig.flag(f);
                        int[] r = { left + 145, ky + 1, left + 177, ky + 12 };
                        ctx.fill(r[0], r[1], r[2], r[3], b ? 0xFF1B4332 : 0xFF232733);
                        ctx.drawText(textRenderer, b ? "ON" : "OFF", r[0] + 6, r[1] + 2, b ? 0xFF6EE7B7 : 0xFF8B92A5, false);
                        rects.put("toggle:" + f, r);
                    } else {
                        double v = DominatorConfig.num(f);
                        int sx1 = left + 145;
                        int sx2 = right - 46;
                        double frac = (v - K_MIN[i]) / (K_MAX[i] - K_MIN[i]);
                        frac = Math.max(0.0, Math.min(1.0, frac));
                        int knob = sx1 + (int) ((sx2 - sx1) * frac);
                        ctx.fill(sx1, ky + 5, sx2, ky + 7, 0xFF262B38);
                        ctx.fill(sx1, ky + 5, knob, ky + 7, 0xFF7C8CFF);
                        ctx.fill(knob - 2, ky + 3, knob + 2, ky + 9, 0xFFFFFFFF);
                        ctx.drawText(textRenderer, fmt(v), sx2 + 8, ky + 2, 0xFFE5E7EB, false);
                        rects.put("slider:" + f, new int[]{ sx1 - 4, ky, sx2 + 4, ky + 14, i });
                    }
                    ky += 17;
                }
            }
            y += cardH + 6;
        }
        maxScroll = Math.max(0, y + (int) scroll - bottom);
    }

    private void renderPlayers(DrawContext ctx, int left, int right, int top, int bottom) {
        int y = top;
        ctx.drawText(textRenderer, "PLAYER", left + 6, y, 0xFF6B7280, false);
        ctx.drawText(textRenderer, "DIST", left + 120, y, 0xFF6B7280, false);
        ctx.drawText(textRenderer, "COORDS", left + 170, y, 0xFF6B7280, false);
        ctx.drawText(textRenderer, "STATUS", left + 275, y, 0xFF6B7280, false);
        y += 14;
        List<Detect.Rec> list = new ArrayList<>(Detect.tracked.values());
        list.sort((a, b) -> Double.compare(a.dist, b.dist));
        if (list.isEmpty()) {
            ctx.drawText(textRenderer, "No players in range.", left + 6, y + 6, 0xFF6B7280, false);
        }
        for (Detect.Rec r : list) {
            if (y > bottom - 12) break;
            ctx.fill(left, y - 2, right, y + 11, 0xFF151821);
            ctx.drawText(textRenderer, r.name, left + 6, y, 0xFFF3F4F6, false);
            ctx.drawText(textRenderer, Math.round(r.dist) + "m", left + 120, y, 0xFF9CA3AF, false);
            ctx.drawText(textRenderer, r.x + ", " + r.y + ", " + r.z, left + 170, y, 0xFF9CA3AF, false);
            ctx.drawText(textRenderer, r.facing ? "Looking at you" : "Nearby", left + 275, y, r.facing ? 0xFFFF8787 : 0xFF6EE7B7, false);
            y += 15;
        }
        maxScroll = 0;
    }

    private void renderFindList(DrawContext ctx, int left, int right, int top, int bottom, List<Scan.Find> src, boolean showSource) {
        int y = top - (int) scroll;
        if (src.isEmpty()) {
            ctx.drawText(textRenderer, "No stashes logged yet. Move around to scan chunks.", left + 6, top + 6, 0xFF6B7280, false);
            maxScroll = 0;
            return;
        }
        for (int i = src.size() - 1; i >= 0; i--) {
            Scan.Find f = src.get(i);
            if (y + 26 >= top - 20 && y <= bottom + 20) {
                ctx.fill(left, y, right, y + 25, 0xFF151821);
                ctx.fill(left, y, left + 2, y + 25, 0xFFFBBF24);
                ctx.drawText(textRenderer, f.score + " pts", left + 8, y + 4, 0xFFFBBF24, false);
                ctx.drawText(textRenderer, f.x + ", " + f.y + ", " + f.z + " (" + f.dist + "m)", left + 56, y + 4, 0xFFF3F4F6, false);
                ctx.drawText(textRenderer, f.parts, left + 8, y + 14, 0xFF9CA3AF, false);
            }
            y += 28;
        }
        maxScroll = Math.max(0, y + (int) scroll - bottom);
    }

    private void renderDeep(DrawContext ctx, int left, int right, int top, int bottom) {
        int y = top;
        String stats = "Scanned: " + Scan.chunksScanned + "   Pre-masked: " + Scan.chunksPreMasked + "   Hits: " + Scan.deepFinds.size();
        ctx.drawText(textRenderer, stats, left + 6, y, 0xFF9CA3AF, false);
        y += 15;
        renderFindList(ctx, left, right, y, bottom, Scan.deepFinds, true);
    }

    private void renderEvents(DrawContext ctx, int left, int right, int top, int bottom) {
        int y = top;
        int n = DominatorClient.EVENTS.size();
        if (n == 0) {
            ctx.drawText(textRenderer, "No events logged.", left + 6, y + 6, 0xFF6B7280, false);
            return;
        }
        for (int i = Math.max(0, n - ((bottom - top) / 12)); i < n; i++) {
            if (y > bottom - 10) break;
            ctx.drawText(textRenderer, DominatorClient.EVENTS.get(i), left + 6, y, 0xFF9CA3AF, false);
            y += 12;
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
        double step = span > 100 ? 1.0 : (span > 10 ? 0.5 : 0.05);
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
                if (k.equals("clear")) {
                    if (tab == 2) Scan.baseFinds.clear();
                    else if (tab == 3) Scan.deepFinds.clear();
                    else if (tab == 4) DominatorClient.EVENTS.clear();
                    scroll = 0;
                    return true;
                }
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
