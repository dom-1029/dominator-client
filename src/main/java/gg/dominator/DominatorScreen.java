package gg.dominator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class DominatorScreen extends Screen {
    // Meteor Client Color Palette
    private static final int COL_BACKDROP   = 0x7006070A;
    private static final int COL_HEADER     = 0xF014151B;
    private static final int COL_PANEL_BG   = 0xE6101116;
    private static final int COL_ROW_HOVER  = 0xFF1C1E26;
    private static final int COL_SETTING_BG = 0xF00B0C10;
    private static final int COL_BORDER     = 0xFF23252F;
    private static final int COL_ACCENT     = 0xFF9161FF; // Meteor signature violet
    private static final int COL_ACCENT_DIM = 0x559161FF;
    private static final int COL_TEXT       = 0xFFF3F4F6;
    private static final int COL_TEXT_DIM   = 0xFF9CA3AF;
    private static final int COL_TEXT_MUTED = 0xFF6B7280;

    private static final String[] TOP_TABS = { "Modules", "Blocks", "Players", "Stashes", "Deepslate", "Logs" };

    // Category definitions: { id, title }
    private static final String[][] CATEGORIES = {
        { "COMBAT", "Combat" },
        { "RENDER", "Render" },
        { "WORLD",  "World"  },
        { "MISC",   "Misc"   }
    };

    // Module definitions: { field, title, category }
    private static final String[][] MOD_DEFS = {
        { "pvpEnabled",        "PvP",              "COMBAT" },

        { "espEnabled",        "Player ESP",       "RENDER" },
        { "playerTagsEnabled", "Player Nametags",  "RENDER" },
        { "itemTagsEnabled",   "Item Nametags",    "RENDER" },
        { "storageEspEnabled", "Storage ESP",      "RENDER" },
        { "blockEspEnabled",   "Block ESP",        "RENDER" },

        { "baseFinderEnabled", "Stash Finder",     "WORLD"  },
        { "deepslateEnabled",  "Deepslate Scan",   "WORLD"  },

        { "detectorEnabled",   "Player Detector",  "MISC"   },
        { "humanizerEnabled",  "Humanizer",        "MISC"   },
        { "perfBoostEnabled",  "FPS Boost",        "MISC"   }
    };

    // Settings definitions (parallel arrays)
    private static final String[] K_MOD = {
        "perfBoostEnabled",
        "pvpEnabled", "pvpEnabled", "pvpEnabled", "pvpEnabled",
        "humanizerEnabled", "humanizerEnabled", "humanizerEnabled", "humanizerEnabled",
        "detectorEnabled",
        "espEnabled", "espEnabled", "espEnabled", "espEnabled",
        "playerTagsEnabled", "playerTagsEnabled", "playerTagsEnabled", "playerTagsEnabled", "playerTagsEnabled",
        "itemTagsEnabled", "itemTagsEnabled",
        "storageEspEnabled", "storageEspEnabled", "storageEspEnabled", "storageEspEnabled",
        "blockEspEnabled", "blockEspEnabled", "blockEspEnabled", "blockEspEnabled",
        "baseFinderEnabled",
        "deepslateEnabled", "deepslateEnabled", "deepslateEnabled"
    };
    private static final String[] K_FIELD = {
        "unfocusedFpsLimit",
        "pvpRange", "pvpSmoothDeg", "pvpOnTargetRad", "pvpSprintReset",
        "reactionMsMax", "jitterRad", "pauseChance", "swingJitter",
        "detectRadius",
        "playerFillOpacity", "playerOutlineOpacity", "playerTracers", "playerGlow",
        "playerTagScale", "playerTagItems", "playerTagDurability", "playerTagHealth", "playerTagDistance",
        "itemTagRange", "itemTagScale",
        "storageEspRange", "storageFillOpacity", "storageOutlineOpacity", "storageTracers",
        "blockEspRange", "blockFillOpacity", "blockOutlineOpacity", "blockTracers",
        "baseMinScore",
        "dsMinScore", "dsHideBelowY", "dsEntityLeaks"
    };
    private static final String[] K_LABEL = {
        "Unfocused FPS Cap",
        "Range", "Turn Speed", "Aim Tolerance", "Sprint Reset",
        "Max Delay (ms)", "Aim Wobble", "Pause Chance", "Swing Jitter",
        "Detect Radius",
        "Fill Opacity", "Outline Opacity", "Tracers", "Vanilla Glow",
        "Scale", "Armor & Hands", "Durability Mode", "Health", "Distance",
        "Range", "Scale",
        "Range", "Fill Opacity", "Outline Opacity", "Tracers",
        "Range", "Fill Opacity", "Outline Opacity", "Tracers",
        "Min Score",
        "Min Score", "Hide Below Y", "Entity Leaks"
    };
    private static final double[] K_MIN  = { 0, 2.5, 6, 0.02, 0, 100, 0, 0.0, 0, 32, 0.0, 0.0, 0, 0, 0.60, 0, 0, 0, 0, 16, 0.40, 16, 0.0, 0.0, 0, 16, 0.0, 0.0, 0, 5, 5, -64, 0 };
    private static final double[] K_MAX  = { 1, 4.0, 90, 0.30, 1, 600, 0.08, 0.50, 0.30, 512, 1.0, 1.0, 1, 1, 2.20, 1, 2, 1, 1, 128, 2.00, 256, 1.0, 1.0, 1, 160, 1.0, 1.0, 1, 60, 60, 32, 1 };
    private static final boolean[] K_BOOL = { true, false, false, false, true, false, false, false, false, false, false, false, true, true, false, true, false, true, true, false, false, false, false, false, true, false, false, false, true, false, false, false, true };

    // Persistent ClickGUI panel positions & expanded states across screen opens
    private static final Map<String, int[]> PANEL_POS = new HashMap<>();
    private static final Set<String> COLLAPSED_CATS = new HashSet<>();
    private static final Set<String> EXPANDED_MODS = new HashSet<>();

    private final Map<String, int[]> rects = new HashMap<>();
    private int tab = 0;
    private double scroll = 0, maxScroll = 0;

    private String draggingSlider = null;
    private String draggingCat = null;
    private int dragOffsetX = 0, dragOffsetY = 0;

    private String searchQuery = "";
    private boolean searchFocused = false;

    private String blockInput = "";
    private boolean inputFocused = false;
    private String inputFeedback = "";

    public DominatorScreen() {
        super(Text.literal("Dominator Client"));
    }

    @Override
    protected void init() {
        super.init();
        int colW = 122;
        int gap = 8;
        int totalW = CATEGORIES.length * colW + (CATEGORIES.length - 1) * gap;
        int startX = Math.max(12, (width - totalW) / 2);
        int startY = 42;

        for (int i = 0; i < CATEGORIES.length; i++) {
            String catId = CATEGORIES[i][0];
            PANEL_POS.putIfAbsent(catId, new int[]{ startX + i * (colW + gap), startY });
        }
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        rects.clear();
        ctx.fill(0, 0, width, height, COL_BACKDROP);

        renderTopBar(ctx, mouseX, mouseY);

        if (tab == 0) {
            renderClickGuiPanels(ctx, mouseX, mouseY);
        } else {
            renderSubWindow(ctx, mouseX, mouseY);
        }
    }

    // -------------------------------------------------------------------------
    // TOP BAR (Meteor-style Top Tab Switcher + Live Module Search)
    // -------------------------------------------------------------------------
    private void renderTopBar(DrawContext ctx, int mouseX, int mouseY) {
        int barH = 22;
        int totalW = 0;
        for (String t : TOP_TABS) totalW += textRenderer.getWidth(t) + 16;
        if (tab == 0) totalW += 116; // room for search input

        int bx = (width - totalW) / 2;
        int by = 8;

        drawOutlineBox(ctx, bx, by, totalW, barH, COL_HEADER, COL_BORDER);

        int cx = bx;
        for (int i = 0; i < TOP_TABS.length; i++) {
            int tw = textRenderer.getWidth(TOP_TABS[i]) + 16;
            boolean active = (i == tab);
            boolean hovered = mouseX >= cx && mouseX <= cx + tw && mouseY >= by && mouseY <= by + barH;

            if (active) {
                ctx.fill(cx + 1, by + 1, cx + tw - 1, by + barH - 1, COL_ACCENT_DIM);
                ctx.fill(cx + 1, by + barH - 2, cx + tw - 1, by + barH - 1, COL_ACCENT);
            } else if (hovered) {
                ctx.fill(cx + 1, by + 1, cx + tw - 1, by + barH - 1, COL_ROW_HOVER);
            }

            ctx.drawText(textRenderer, TOP_TABS[i], cx + 8, by + 7, active ? COL_TEXT : COL_TEXT_DIM, true);
            rects.put("tab:" + i, new int[]{ cx, by, cx + tw, by + barH });
            cx += tw;
        }

        if (tab == 0) {
            int sx1 = cx + 4;
            int sx2 = bx + totalW - 4;
            int sy1 = by + 3;
            int sy2 = by + barH - 3;
            ctx.fill(sx1, sy1, sx2, sy2, COL_SETTING_BG);
            if (searchFocused) drawOutline(ctx, sx1, sy1, sx2 - sx1, sy2 - sy1, COL_ACCENT);

            String label = searchQuery.isEmpty() && !searchFocused
                    ? "Search..."
                    : searchQuery + (searchFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
            ctx.drawText(textRenderer, label, sx1 + 5, sy1 + 4,
                    searchQuery.isEmpty() && !searchFocused ? COL_TEXT_MUTED : COL_TEXT, false);
            rects.put("modSearch", new int[]{ sx1, sy1, sx2, sy2 });
        }
    }

    // -------------------------------------------------------------------------
    // TAB 0: METEOR CLICKGUI DRAGGABLE CATEGORY PANELS
    // -------------------------------------------------------------------------
    private void renderClickGuiPanels(DrawContext ctx, int mouseX, int mouseY) {
        int colW = 122;
        String q = searchQuery.trim().toLowerCase(Locale.ROOT);

        for (String[] cat : CATEGORIES) {
            String catId = cat[0];
            String catTitle = cat[1];
            int[] pos = PANEL_POS.get(catId);
            if (pos == null) continue;

            int px = pos[0];
            int py = pos[1];
            boolean collapsed = COLLAPSED_CATS.contains(catId);

            // Filter modules belonging to this category
            List<String[]> mods = new ArrayList<>();
            for (String[] m : MOD_DEFS) {
                if (!m[2].equals(catId)) continue;
                if (!q.isEmpty() && !m[1].toLowerCase(Locale.ROOT).contains(q)) continue;
                mods.add(m);
            }

            // Category Header Bar
            int hdrH = 18;
            drawOutlineBox(ctx, px, py, colW, hdrH, COL_HEADER, COL_BORDER);
            ctx.fill(px, py, colW + px, py + 2, COL_ACCENT);
            ctx.drawText(textRenderer, catTitle, px + 6, py + 5, COL_TEXT, true);

            String collapseGlyph = collapsed ? "+" : "-";
            ctx.drawText(textRenderer, collapseGlyph, px + colW - 11, py + 5, COL_TEXT_DIM, false);
            rects.put("catHdr:" + catId, new int[]{ px, py, px + colW, py + hdrH });

            if (collapsed || mods.isEmpty()) continue;

            int y = py + hdrH;
            for (String[] m : mods) {
                String modKey = m[0];
                String modTitle = m[1];
                boolean enabled = DominatorConfig.flag(modKey);
                boolean expanded = EXPANDED_MODS.contains(modKey);
                boolean hasSettings = hasAnySettings(modKey);

                int rowH = 16;
                boolean hovered = mouseX >= px && mouseX <= px + colW && mouseY >= y && mouseY < y + rowH;

                int bg = enabled ? COL_ACCENT : (hovered ? COL_ROW_HOVER : COL_PANEL_BG);
                ctx.fill(px, y, px + colW, y + rowH, bg);
                ctx.fill(px, y, px + 1, y + rowH, COL_BORDER);
                ctx.fill(px + colW - 1, y, px + colW, y + rowH, COL_BORDER);
                ctx.fill(px, y + rowH - 1, px + colW, y + rowH, 0x44000000);

                ctx.drawText(textRenderer, modTitle, px + 6, y + 4, enabled ? 0xFFFFFFFF : COL_TEXT_DIM, enabled);

                if (hasSettings) {
                    String dots = expanded ? "v" : "...";
                    int dw = textRenderer.getWidth(dots);
                    ctx.drawText(textRenderer, dots, px + colW - dw - 5, y + 4,
                            enabled ? 0xFFE5E7EB : COL_TEXT_MUTED, false);
                }

                rects.put("modRow:" + modKey, new int[]{ px, y, px + colW, y + rowH });
                y += rowH;

                // Expanded Settings Drawer (Meteor style)
                if (expanded && hasSettings) {
                    for (int i = 0; i < K_FIELD.length; i++) {
                        if (!K_MOD[i].equals(modKey)) continue;
                        String field = K_FIELD[i];
                        String label = K_LABEL[i];
                        int setH = K_BOOL[i] ? 15 : 21;

                        ctx.fill(px, y, px + colW, y + setH, COL_SETTING_BG);
                        ctx.fill(px, y, px + 1, y + setH, COL_BORDER);
                        ctx.fill(px + colW - 1, y, px + colW, y + setH, COL_BORDER);
                        ctx.fill(px + 2, y, px + 3, y + setH, COL_ACCENT);

                        if (K_BOOL[i]) {
                            boolean val = DominatorConfig.flag(field);
                            ctx.drawText(textRenderer, label, px + 7, y + 4, COL_TEXT_DIM, false);

                            int bx1 = px + colW - 14;
                            int by1 = y + 3;
                            int bx2 = px + colW - 5;
                            int by2 = y + 12;
                            drawOutlineBox(ctx, bx1, by1, bx2 - bx1, by2 - by1,
                                    val ? COL_ACCENT : COL_HEADER, COL_BORDER);
                            rects.put("toggle:" + field, new int[]{ px + 3, y, px + colW - 1, y + setH });
                        } else {
                            double val = DominatorConfig.num(field);
                            String valStr = fmt(field, val);
                            ctx.drawText(textRenderer, label, px + 7, y + 2, COL_TEXT_DIM, false);
                            ctx.drawText(textRenderer, valStr, px + colW - textRenderer.getWidth(valStr) - 5,
                                    y + 2, COL_TEXT, false);

                            int sx1 = px + 7;
                            int sx2 = px + colW - 6;
                            int sy1 = y + 13;
                            int sy2 = y + 17;

                            double frac = (val - K_MIN[i]) / (K_MAX[i] - K_MIN[i]);
                            frac = Math.max(0.0, Math.min(1.0, frac));
                            int fillX = sx1 + (int) ((sx2 - sx1) * frac);

                            ctx.fill(sx1, sy1, sx2, sy2, 0xFF1F212B);
                            ctx.fill(sx1, sy1, fillX, sy2, COL_ACCENT);
                            ctx.fill(Math.max(sx1, fillX - 1), sy1 - 1, Math.min(sx2, fillX + 1), sy2 + 1, 0xFFFFFFFF);

                            rects.put("slider:" + field, new int[]{ sx1 - 2, sy1 - 4, sx2 + 2, sy2 + 4, i });
                        }
                        y += setH;
                    }
                }
            }
            // Bottom border of panel
            ctx.fill(px, y, px + colW, y + 1, COL_BORDER);
        }
    }

    private static boolean hasAnySettings(String modKey) {
        for (String m : K_MOD) {
            if (m.equals(modKey)) return true;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // TABS 1..5: CLEAN SUB-WINDOWS FOR BLOCKS, PLAYERS, STASHES, DEEPSLATE, LOGS
    // -------------------------------------------------------------------------
    private void renderSubWindow(DrawContext ctx, int mouseX, int mouseY) {
        int winW = Math.min(540, width - 32);
        int winH = Math.min(320, height - 54);
        int wx = (width - winW) / 2;
        int wy = 38;

        drawOutlineBox(ctx, wx, wy, winW, winH, COL_PANEL_BG, COL_BORDER);
        ctx.fill(wx, wy, wx + winW, wy + 22, COL_HEADER);
        ctx.fill(wx, wy, wx + winW, wy + 2, COL_ACCENT);
        ctx.drawText(textRenderer, TOP_TABS[tab].toUpperCase(Locale.ROOT), wx + 10, wy + 7, COL_TEXT, true);

        if (tab >= 3) {
            int cw = 42;
            int cx1 = wx + winW - cw - 8;
            int cy1 = wy + 4;
            drawOutlineBox(ctx, cx1, cy1, cw, 14, 0xFF241820, COL_BORDER);
            ctx.drawText(textRenderer, "Clear", cx1 + 8, cy1 + 3, 0xFFFF8787, false);
            rects.put("clear", new int[]{ cx1, cy1, cx1 + cw, cy1 + 14 });
        }

        int top = wy + 28;
        int bottom = wy + winH - 8;
        int left = wx + 10;
        int right = wx + winW - 10;

        ctx.enableScissor(wx + 1, wy + 22, wx + winW - 1, wy + winH - 1);
        switch (tab) {
            case 1: renderBlocksTab(ctx, left, right, top, bottom); break;
            case 2: renderPlayers(ctx, left, right, top, bottom); break;
            case 3: renderFindList(ctx, left, right, top, bottom, Scan.baseFinds); break;
            case 4: renderDeep(ctx, left, right, top, bottom); break;
            default: renderEvents(ctx, left, right, top, bottom); break;
        }
        ctx.disableScissor();
    }

    private static String fmt(String field, double v) {
        if ("playerTagDurability".equals(field)) {
            int mode = (int) Math.round(v);
            if (mode == 1) return "Percent";
            if (mode == 2) return "Raw";
            return "Off";
        }
        if (Math.abs(v - Math.rint(v)) < 0.005) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private void renderBlocksTab(DrawContext ctx, int left, int right, int top, int bottom) {
        int y = top;
        int addBtnW = 46;
        int boxX2 = right - addBtnW - 6;

        drawOutlineBox(ctx, left, y, boxX2 - left, 18, COL_SETTING_BG, inputFocused ? COL_ACCENT : COL_BORDER);
        String shownText = blockInput.isEmpty() && !inputFocused
                ? "Click to add block ID (e.g. obsidian, chest)..."
                : blockInput + (inputFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
        ctx.drawText(textRenderer, shownText, left + 6, y + 5,
                blockInput.isEmpty() && !inputFocused ? COL_TEXT_MUTED : COL_TEXT, false);
        rects.put("blockInput", new int[]{ left, y, boxX2, y + 18 });

        int addX1 = boxX2 + 6;
        drawOutlineBox(ctx, addX1, y, right - addX1, 18, COL_ACCENT_DIM, COL_ACCENT);
        ctx.drawText(textRenderer, "+ Add", addX1 + 8, y + 5, COL_TEXT, false);
        rects.put("blockAdd", new int[]{ addX1, y, right, y + 18 });
        y += 22;

        if (!inputFeedback.isEmpty()) {
            ctx.drawText(textRenderer, inputFeedback, left + 4, y, 0xFFFBBF24, false);
            y += 12;
        }

        int listTop = y;
        int drawY = listTop - (int) scroll;
        int colGap = 6;
        int colW = (right - left - colGap) / 2;

        List<String> blocks = DominatorConfig.PRESET_ESP_BLOCKS;
        for (int i = 0; i < blocks.size(); i += 2) {
            if (drawY + 20 >= listTop - 10 && drawY <= bottom + 10) {
                renderBlockCard(ctx, left, drawY, colW, blocks.get(i));
                if (i + 1 < blocks.size()) {
                    renderBlockCard(ctx, left + colW + colGap, drawY, colW, blocks.get(i + 1));
                }
            }
            drawY += 22;
        }
        maxScroll = Math.max(0, drawY + (int) scroll - bottom);
    }

    private void renderBlockCard(DrawContext ctx, int x, int y, int w, String blockId) {
        boolean active = DominatorConfig.enabledEspBlocks.contains(blockId);
        drawOutlineBox(ctx, x, y, w, 19, active ? COL_ACCENT_DIM : COL_SETTING_BG, active ? COL_ACCENT : COL_BORDER);

        String displayName = blockId.replace("_", " ");
        ctx.drawText(textRenderer, displayName, x + 8, y + 6, active ? COL_TEXT : COL_TEXT_DIM, false);
        String state = active ? "ON" : "OFF";
        ctx.drawText(textRenderer, state, x + w - textRenderer.getWidth(state) - 8, y + 6,
                active ? COL_ACCENT : COL_TEXT_MUTED, false);
        rects.put("espBlock:" + blockId, new int[]{ x, y, x + w, y + 19 });
    }

    private void submitCustomBlock() {
        String clean = blockInput.trim().toLowerCase(Locale.ROOT).replace("minecraft:", "").replace(" ", "_");
        if (clean.isEmpty()) return;
        Identifier id = Identifier.tryParse("minecraft:" + clean);
        if (id == null || !Registries.BLOCK.containsId(id)) {
            inputFeedback = "Unknown block: " + clean;
            return;
        }
        DominatorConfig.addCustomEspBlock(clean);
        inputFeedback = "Added & enabled: " + clean;
        blockInput = "";
    }

    private void renderPlayers(DrawContext ctx, int left, int right, int top, int bottom) {
        int y = top;
        ctx.drawText(textRenderer, "PLAYER", left + 6, y, COL_TEXT_MUTED, false);
        ctx.drawText(textRenderer, "DIST", left + 120, y, COL_TEXT_MUTED, false);
        ctx.drawText(textRenderer, "COORDS", left + 170, y, COL_TEXT_MUTED, false);
        ctx.drawText(textRenderer, "STATUS", left + 275, y, COL_TEXT_MUTED, false);
        y += 14;
        List<Detect.Rec> list = new ArrayList<>(Detect.tracked.values());
        list.sort((a, b) -> Double.compare(a.dist, b.dist));
        if (list.isEmpty()) {
            ctx.drawText(textRenderer, "No players in range.", left + 6, y + 6, COL_TEXT_MUTED, false);
        }
        for (Detect.Rec r : list) {
            if (y > bottom - 12) break;
            ctx.fill(left, y - 2, right, y + 11, COL_SETTING_BG);
            ctx.drawText(textRenderer, r.name, left + 6, y, COL_TEXT, false);
            ctx.drawText(textRenderer, Math.round(r.dist) + "m", left + 120, y, COL_TEXT_DIM, false);
            ctx.drawText(textRenderer, r.x + ", " + r.y + ", " + r.z, left + 170, y, COL_TEXT_DIM, false);
            ctx.drawText(textRenderer, r.facing ? "Looking at you" : "Nearby", left + 275, y,
                    r.facing ? 0xFFFF8787 : 0xFF6EE7B7, false);
            y += 15;
        }
        maxScroll = 0;
    }

    private void renderFindList(DrawContext ctx, int left, int right, int top, int bottom, List<Scan.Find> src) {
        int y = top - (int) scroll;
        if (src.isEmpty()) {
            ctx.drawText(textRenderer, "No stashes logged yet. Move around to scan chunks.", left + 6, top + 6, COL_TEXT_MUTED, false);
            maxScroll = 0;
            return;
        }
        for (int i = src.size() - 1; i >= 0; i--) {
            Scan.Find f = src.get(i);
            if (y + 26 >= top - 20 && y <= bottom + 20) {
                drawOutlineBox(ctx, left, y, right - left, 25, COL_SETTING_BG, COL_BORDER);
                ctx.fill(left, y, left + 2, y + 25, COL_ACCENT);
                ctx.drawText(textRenderer, f.score + " pts", left + 8, y + 4, 0xFFFBBF24, false);
                ctx.drawText(textRenderer, f.x + ", " + f.y + ", " + f.z + " (" + f.dist + "m)", left + 56, y + 4, COL_TEXT, false);
                ctx.drawText(textRenderer, f.parts, left + 8, y + 14, COL_TEXT_DIM, false);
            }
            y += 28;
        }
        maxScroll = Math.max(0, y + (int) scroll - bottom);
    }

    private void renderDeep(DrawContext ctx, int left, int right, int top, int bottom) {
        int y = top;
        String stats = "Scanned: " + Scan.chunksScanned + "   Pre-masked: " + Scan.chunksPreMasked + "   Hits: " + Scan.deepFinds.size();
        ctx.drawText(textRenderer, stats, left + 6, y, COL_TEXT_DIM, false);
        y += 15;
        renderFindList(ctx, left, right, y, bottom, Scan.deepFinds);
    }

    private void renderEvents(DrawContext ctx, int left, int right, int top, int bottom) {
        int y = top;
        int n = DominatorClient.EVENTS.size();
        if (n == 0) {
            ctx.drawText(textRenderer, "No events logged.", left + 6, y + 6, COL_TEXT_MUTED, false);
            return;
        }
        for (int i = Math.max(0, n - ((bottom - top) / 12)); i < n; i++) {
            if (y > bottom - 10) break;
            ctx.drawText(textRenderer, DominatorClient.EVENTS.get(i), left + 6, y, COL_TEXT_DIM, false);
            y += 12;
        }
        maxScroll = 0;
    }

    private void applySlider(String field, int idx, double mouseX) {
        int[] r = rects.get("slider:" + field);
        if (r == null) return;
        int sx1 = r[0] + 2;
        int sx2 = r[2] - 2;
        double f = (mouseX - sx1) / Math.max(1.0, sx2 - sx1);
        f = Math.max(0.0, Math.min(1.0, f));
        double span = K_MAX[idx] - K_MIN[idx];
        double step = "playerTagDurability".equals(field) ? 1.0 : (span > 100 ? 1.0 : (span > 10 ? 0.5 : 0.05));
        double v = K_MIN[idx] + f * span;
        v = Math.round(v / step) * step;
        DominatorConfig.set(field, v);
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        int btn = click.button();
        double mx = click.x();
        double my = click.y();

        if (btn == 0 || btn == 1) {
            inputFocused = false;
            searchFocused = false;

            for (Map.Entry<String, int[]> e : rects.entrySet()) {
                int[] r = e.getValue();
                if (mx < r[0] || mx > r[2] || my < r[1] || my > r[3]) continue;
                String k = e.getKey();

                if (k.equals("modSearch") && btn == 0) {
                    searchFocused = true;
                    return true;
                }
                if (k.startsWith("catHdr:")) {
                    String catId = k.substring(7);
                    if (btn == 1) {
                        if (!COLLAPSED_CATS.remove(catId)) COLLAPSED_CATS.add(catId);
                    } else {
                        draggingCat = catId;
                        int[] pos = PANEL_POS.get(catId);
                        if (pos != null) {
                            dragOffsetX = (int) mx - pos[0];
                            dragOffsetY = (int) my - pos[1];
                        }
                    }
                    return true;
                }
                if (k.startsWith("modRow:")) {
                    String modKey = k.substring(7);
                    if (btn == 0) {
                        DominatorConfig.set(modKey, DominatorConfig.flag(modKey) ? 0 : 1);
                        DominatorConfig.save();
                    } else if (btn == 1 && hasAnySettings(modKey)) {
                        if (!EXPANDED_MODS.remove(modKey)) EXPANDED_MODS.add(modKey);
                    }
                    return true;
                }
                if (k.equals("blockInput") && btn == 0) {
                    inputFocused = true;
                    return true;
                }
                if (k.equals("blockAdd") && btn == 0) {
                    submitCustomBlock();
                    return true;
                }
                if (k.startsWith("espBlock:") && btn == 0) {
                    DominatorConfig.toggleEspBlock(k.substring(9));
                    return true;
                }
                if (k.equals("clear") && btn == 0) {
                    if (tab == 3) Scan.baseFinds.clear();
                    else if (tab == 4) Scan.deepFinds.clear();
                    else if (tab == 5) DominatorClient.EVENTS.clear();
                    scroll = 0;
                    return true;
                }
                if (k.startsWith("tab:") && btn == 0) {
                    tab = Integer.parseInt(k.substring(4));
                    scroll = 0;
                    maxScroll = 0;
                    return true;
                }
                if (k.startsWith("toggle:") && btn == 0) {
                    String f = k.substring(7);
                    DominatorConfig.set(f, DominatorConfig.flag(f) ? 0 : 1);
                    DominatorConfig.save();
                    return true;
                }
                if (k.startsWith("slider:") && btn == 0) {
                    draggingSlider = k.substring(7);
                    applySlider(draggingSlider, r[4], mx);
                    return true;
                }
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int key = input.key();
        if (tab == 0 && searchFocused) {
            if (key == GLFW.GLFW_KEY_BACKSPACE && !searchQuery.isEmpty()) {
                searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                searchFocused = false;
                return true;
            }
        }
        if (tab == 1 && inputFocused) {
            if (key == GLFW.GLFW_KEY_BACKSPACE && !blockInput.isEmpty()) {
                blockInput = blockInput.substring(0, blockInput.length() - 1);
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                submitCustomBlock();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                inputFocused = false;
                return true;
            }
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean charTyped(CharInput input) {
        int cp = input.codepoint();
        if (tab == 0 && searchFocused) {
            if (cp >= 32 && cp < 127 && searchQuery.length() < 24) {
                searchQuery += (char) cp;
                return true;
            }
        }
        if (tab == 1 && inputFocused) {
            if (cp >= 32 && cp < 127 && blockInput.length() < 40) {
                blockInput += (char) cp;
                return true;
            }
        }
        return super.charTyped(input);
    }

    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        if (draggingCat != null) {
            int[] pos = PANEL_POS.get(draggingCat);
            if (pos != null) {
                pos[0] = Math.max(4, Math.min(width - 126, (int) click.x() - dragOffsetX));
                pos[1] = Math.max(34, Math.min(height - 24, (int) click.y() - dragOffsetY));
                return true;
            }
        }
        if (draggingSlider != null) {
            int[] r = rects.get("slider:" + draggingSlider);
            if (r != null) {
                applySlider(draggingSlider, r[4], click.x());
                return true;
            }
        }
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (draggingCat != null) {
            draggingCat = null;
            return true;
        }
        if (draggingSlider != null) {
            draggingSlider = null;
            DominatorConfig.save();
            return true;
        }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (tab == 1 || tab == 3 || tab == 4) {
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

    private static void drawOutlineBox(DrawContext ctx, int x, int y, int w, int h, int fill, int border) {
        ctx.fill(x, y, x + w, y + h, fill);
        drawOutline(ctx, x, y, w, h, border);
    }

    private static void drawOutline(DrawContext ctx, int x, int y, int w, int h, int border) {
        ctx.fill(x, y, x + w, y + 1, border);
        ctx.fill(x, y + h - 1, x + w, y + h, border);
        ctx.fill(x, y, x + 1, y + h, border);
        ctx.fill(x + w - 1, y, x + w, y + h, border);
    }
}
