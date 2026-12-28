package gg.dominator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

public final class DominatorHud implements HudElement {
    // Theme palette
    private static final int BG_HEADER = 0xE60B0D13;
    private static final int BG_CARD   = 0xCC0E1118;
    private static final int BG_ROW    = 0xB811151E;
    private static final int BORDER    = 0xFF232836;
    private static final int ACCENT    = 0xFF7C8CFF;
    private static final int TEXT_PRI  = 0xFFF3F4F6;
    private static final int TEXT_SEC  = 0xFF9CA3AF;
    private static final int TEXT_MUT  = 0xFF6B7280;

    private static final class ModuleRow {
        final String name;
        final String meta;
        final int accent;
        final int width;

        ModuleRow(TextRenderer tr, String name, String meta, int accent) {
            this.name = name;
            this.meta = meta;
            this.accent = accent;
            int w = tr.getWidth(name);
            if (!meta.isEmpty()) w += 5 + tr.getWidth(meta);
            this.width = w;
        }
    }

    @Override
    public void render(DrawContext ctx, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;
        TextRenderer tr = client.textRenderer;
        if (player == null || client.world == null || tr == null || client.options.hudHidden) return;

        float tickDelta = tickCounter.getTickProgress(true);
        PlayerTags.render(ctx, tickDelta);
        ItemTags.render(ctx, tickDelta);

        int winW = client.getWindow().getScaledWidth();
        int winH = client.getWindow().getScaledHeight();

        renderTopLeftTelemetry(ctx, client, player, tr);
        renderTopRightArrayList(ctx, tr, winW);
        renderBottomLeftRadar(ctx, tr, player, winH);
        renderEquipmentStrip(ctx, tr, player, winW, winH);
    }

    // -------------------------------------------------------------------------
    // 1. TOP-LEFT: Brand Pill & Live Telemetry Bar (FPS, Coords, Dimension, Speed)
    // -------------------------------------------------------------------------
    private static void renderTopLeftTelemetry(DrawContext ctx, MinecraftClient client, ClientPlayerEntity player, TextRenderer tr) {
        int x = 8;
        int y = 8;

        // Brand bar
        String brand = "DOMINATOR";
        String ver = "1.21.11";
        int fps = client.getCurrentFps();
        String fpsStr = fps + " FPS";

        int brandW = tr.getWidth(brand);
        int verW = tr.getWidth(ver);
        int fpsW = tr.getWidth(fpsStr);
        int headerW = brandW + verW + fpsW + 30;

        drawBox(ctx, x, y, headerW, 17, BG_HEADER, BORDER);
        ctx.fill(x, y, x + 2, y + 17, ACCENT);

        int cx = x + 7;
        ctx.drawText(tr, brand, cx, y + 5, TEXT_PRI, true);
        cx += brandW + 5;
        ctx.drawText(tr, ver, cx, y + 5, ACCENT, false);
        cx += verW + 6;
        ctx.fill(cx, y + 4, cx + 1, y + 13, BORDER);
        cx += 6;
        int fpsCol = fps >= 60 ? 0xFF6EE7B7 : (fps >= 30 ? 0xFFFBBF24 : 0xFFFF6B6B);
        ctx.drawText(tr, fpsStr, cx, y + 5, fpsCol, false);

        y += 20;

        // Coordinates & Speed Pill
        int px = (int) Math.floor(player.getX());
        int py = (int) Math.floor(player.getY());
        int pz = (int) Math.floor(player.getZ());

        boolean inNether = client.world.getRegistryKey() == World.NETHER;
        boolean inEnd = client.world.getRegistryKey() == World.END;

        String posLabel = "XYZ ";
        String posVal = px + ", " + py + ", " + pz;

        String altLabel = "";
        String altVal = "";
        if (!inEnd) {
            if (inNether) {
                altLabel = "OW ";
                altVal = (px * 8) + ", " + (pz * 8);
            } else {
                altLabel = "NETHER ";
                altVal = (px / 8) + ", " + (pz / 8);
            }
        }

        Vec3d vel = player.getVelocity();
        double horizSpeed = Math.hypot(vel.x, vel.z) * 20.0;
        String spdLabel = "SPD ";
        String spdVal = String.format(Locale.ROOT, "%.1f b/s", horizSpeed);

        int infoW = 14 + tr.getWidth(posLabel + posVal) + tr.getWidth(spdLabel + spdVal) + 12;
        if (!altLabel.isEmpty()) {
            infoW += tr.getWidth(altLabel + altVal) + 12;
        }

        drawBox(ctx, x, y, infoW, 15, BG_CARD, BORDER);
        int ix = x + 6;
        ctx.drawText(tr, posLabel, ix, y + 4, TEXT_MUT, false);
        ix += tr.getWidth(posLabel);
        ctx.drawText(tr, posVal, ix, y + 4, TEXT_PRI, false);
        ix += tr.getWidth(posVal) + 6;

        if (!altLabel.isEmpty()) {
            ctx.fill(ix, y + 3, ix + 1, y + 12, BORDER);
            ix += 6;
            ctx.drawText(tr, altLabel, ix, y + 4, inNether ? 0xFF6EE7B7 : 0xFFFF8787, false);
            ix += tr.getWidth(altLabel);
            ctx.drawText(tr, altVal, ix, y + 4, TEXT_SEC, false);
            ix += tr.getWidth(altVal) + 6;
        }

        ctx.fill(ix, y + 3, ix + 1, y + 12, BORDER);
        ix += 6;
        ctx.drawText(tr, spdLabel, ix, y + 4, TEXT_MUT, false);
        ix += tr.getWidth(spdLabel);
        ctx.drawText(tr, spdVal, ix, y + 4, TEXT_SEC, false);
    }

    // -------------------------------------------------------------------------
    // 2. TOP-RIGHT: Sorted "Staircase" Active Modules ArrayList
    // -------------------------------------------------------------------------
    private static void renderTopRightArrayList(DrawContext ctx, TextRenderer tr, int winW) {
        List<ModuleRow> list = new ArrayList<>();

        if (DominatorConfig.pvpEnabled) {
            list.add(new ModuleRow(tr, "PvP Combat", String.format(Locale.ROOT, "%.1fm", DominatorConfig.pvpRange), 0xFFFF6B6B));
        }
        if (DominatorConfig.espEnabled) {
            list.add(new ModuleRow(tr, "Player ESP", "", 0xFF6EE7B7));
        }
        if (DominatorConfig.playerTagsEnabled) {
            list.add(new ModuleRow(tr, "Nametags", "", 0xFFF472B6));
        }
        if (DominatorConfig.detectorEnabled) {
            list.add(new ModuleRow(tr, "Player Radar", (int) DominatorConfig.detectRadius + "m", 0xFF34D399));
        }
        if (DominatorConfig.storageEspEnabled) {
            list.add(new ModuleRow(tr, "Storage ESP", (int) DominatorConfig.storageEspRange + "m", 0xFFF59E0B));
        }
        if (DominatorConfig.blockEspEnabled) {
            list.add(new ModuleRow(tr, "Block ESP", DominatorConfig.enabledEspBlocks.size() + " blk", 0xFF38BDF8));
        }
        if (DominatorConfig.itemTagsEnabled) {
            list.add(new ModuleRow(tr, "Item Tags", (int) DominatorConfig.itemTagRange + "m", 0xFFA78BFA));
        }
        if (DominatorConfig.baseFinderEnabled) {
            list.add(new ModuleRow(tr, "Stash Finder", DominatorConfig.baseMinScore + "+", 0xFFFBBF24));
        }
        if (DominatorConfig.deepslateEnabled) {
            list.add(new ModuleRow(tr, "Deepslate Scan", "Y<" + DominatorConfig.dsMaxY, 0xFF94A3B8));
        }
        if (DominatorConfig.perfBoostEnabled) {
            list.add(new ModuleRow(tr, "FPS Boost", "", 0xFF60A5FA));
        }

        if (list.isEmpty()) return;

        // Sort longest to shortest for a clean staircase silhouette
        list.sort((a, b) -> Integer.compare(b.width, a.width));

        int rightEdge = winW - 8;
        int y = 8;

        for (int i = 0; i < list.size(); i++) {
            ModuleRow m = list.get(i);
            int boxW = m.width + 14;
            int x = rightEdge - boxW;

            ctx.fill(x, y, rightEdge, y + 14, BG_ROW);
            // Subtle left & bottom hairline for crisp separation
            ctx.fill(x, y, x + 1, y + 14, BORDER);
            if (i == list.size() - 1) {
                ctx.fill(x, y + 13, rightEdge, y + 14, BORDER);
            }
            // Right-edge color accent bar
            ctx.fill(rightEdge - 2, y, rightEdge, y + 14, m.accent);

            int tx = x + 6;
            ctx.drawText(tr, m.name, tx, y + 3, TEXT_PRI, false);
            if (!m.meta.isEmpty()) {
                tx += tr.getWidth(m.name) + 5;
                ctx.drawText(tr, m.meta, tx, y + 3, TEXT_MUT, false);
            }
            y += 14;
        }
    }

    // -------------------------------------------------------------------------
    // 3. BOTTOM-LEFT: Tactical Nearby Players Radar Card
    // -------------------------------------------------------------------------
    private static void renderBottomLeftRadar(DrawContext ctx, TextRenderer tr, ClientPlayerEntity player, int winH) {
        if (!DominatorConfig.detectorEnabled && !DominatorConfig.espEnabled) return;

        List<Detect.Rec> players = new ArrayList<>(Detect.tracked.values());
        players.removeIf(r -> r.dist > DominatorConfig.detectRadius);
        if (players.isEmpty()) return;

        players.sort((a, b) -> Double.compare(a.dist, b.dist));
        int shown = Math.min(players.size(), 7);

        int panelW = 166;
        int totalH = 16 + (shown * 14) + 2;
        int x = 8;
        // Leave bottom clearance so chat input never collides with the card
        int y = Math.min(winH - totalH - 42, winH / 2 + 40);
        if (y < 52) y = 52;

        int threats = 0;
        for (Detect.Rec r : players) if (r.facing) threats++;

        drawBox(ctx, x, y, panelW, 16, BG_HEADER, BORDER);
        ctx.fill(x, y, x + 2, y + 16, threats > 0 ? 0xFFFF6B6B : 0xFF6EE7B7);

        ctx.drawText(tr, "NEARBY PLAYERS", x + 7, y + 4, TEXT_SEC, false);
        String badge = threats > 0 ? (threats + " ALERT") : String.valueOf(players.size());
        int badgeCol = threats > 0 ? 0xFFFF8787 : 0xFF6EE7B7;
        ctx.drawText(tr, badge, x + panelW - tr.getWidth(badge) - 6, y + 4, badgeCol, false);

        int ry = y + 16;
        int myY = (int) Math.floor(player.getY());

        for (int i = 0; i < shown; i++) {
            Detect.Rec r = players.get(i);
            ctx.fill(x, ry, x + panelW, ry + 14, BG_CARD);
            ctx.fill(x, ry, x + 1, ry + 14, BORDER);
            ctx.fill(x + panelW - 1, ry, x + panelW, ry + 14, BORDER);
            if (i == shown - 1) ctx.fill(x, ry + 13, x + panelW, ry + 14, BORDER);

            ctx.fill(x, ry, x + 2, ry + 14, r.facing ? 0xFFFF6B6B : 0xFF2D3342);

            String name = r.name;
            if (tr.getWidth(name) > 84) {
                while (name.length() > 3 && tr.getWidth(name + "..") > 84) {
                    name = name.substring(0, name.length() - 1);
                }
                name += "..";
            }

            int dy = r.y - myY;
            String yArrow = dy > 4 ? "▲" : (dy < -4 ? "▼" : "•");
            int arrowCol = dy > 4 ? 0xFF38BDF8 : (dy < -4 ? 0xFFFBBF24 : TEXT_MUT);

            String distStr = Math.round(r.dist) + "m";
            int distW = tr.getWidth(distStr);

            ctx.drawText(tr, yArrow, x + 6, ry + 3, arrowCol, false);
            ctx.drawText(tr, name, x + 15, ry + 3, r.facing ? 0xFFFF9E9E : TEXT_PRI, false);
            ctx.drawText(tr, distStr, x + panelW - distW - 6, ry + 3, r.facing ? 0xFFFF8787 : TEXT_SEC, false);

            ry += 14;
        }
    }

    // -------------------------------------------------------------------------
    // 4. BOTTOM-CENTER: Minimalist Armor & Offhand Durability Strip
    // -------------------------------------------------------------------------
    private static void renderEquipmentStrip(DrawContext ctx, TextRenderer tr, ClientPlayerEntity player, int winW, int winH) {
        EquipmentSlot[] slots = {
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET,
            EquipmentSlot.OFFHAND
        };

        List<ItemStack> items = new ArrayList<>(5);
        for (EquipmentSlot slot : slots) {
            ItemStack st = player.getEquippedStack(slot);
            if (!st.isEmpty()) items.add(st);
        }
        if (items.isEmpty()) return;

        int slotW = 22;
        int totalW = items.size() * slotW + 4;
        int x = (winW - totalW) / 2;
        int y = winH - 56; // sits cleanly above health/armor/hunger bars

        drawBox(ctx, x, y, totalW, 22, BG_CARD, BORDER);

        int ix = x + 3;
        for (ItemStack st : items) {
            ctx.drawItem(st, ix + 2, y + 2);
            if (st.getCount() > 1) {
                String cnt = String.valueOf(st.getCount());
                ctx.drawText(tr, cnt, ix + 19 - tr.getWidth(cnt), y + 11, TEXT_PRI, true);
            } else if (st.isDamageable()) {
                int max = st.getMaxDamage();
                int rem = Math.max(0, max - st.getDamage());
                float pct = max > 0 ? (float) rem / max : 1.0f;
                int barW = Math.max(1, Math.round(16 * pct));
                int barCol = pct > 0.5f ? 0xFF6EE7B7 : (pct > 0.2f ? 0xFFFBBF24 : 0xFFFF6B6B);
                ctx.fill(ix + 2, y + 18, ix + 18, y + 20, 0xFF1F2430);
                ctx.fill(ix + 2, y + 18, ix + 2 + barW, y + 20, barCol);
            }
            ix += slotW;
        }
    }

    private static void drawBox(DrawContext ctx, int x, int y, int w, int h, int fill, int border) {
        ctx.fill(x, y, x + w, y + h, fill);
        ctx.fill(x, y, x + w, y + 1, border);
        ctx.fill(x, y + h - 1, x + w, y + h, border);
        ctx.fill(x, y, x + 1, y + h, border);
        ctx.fill(x + w - 1, y, x + w, y + h, border);
    }
}
