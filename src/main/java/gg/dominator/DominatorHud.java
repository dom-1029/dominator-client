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
    // Meteor-inspired clean palette (high-contrast shadowed text + minimal translucent backing)
    private static final int ACCENT     = 0xFF9161FF; // Meteor signature violet
    private static final int TEXT_WHITE = 0xFFFFFFFF;
    private static final int TEXT_GRAY  = 0xFFAAAAAA;
    private static final int TEXT_DARK  = 0xFF777777;
    private static final int ROW_BG     = 0x48000000;

    private static final class ModuleEntry {
        final String name;
        final String info;
        final int color;
        final int width;

        ModuleEntry(TextRenderer tr, String name, String info, int color) {
            this.name = name;
            this.info = info;
            this.color = color;
            int w = tr.getWidth(name);
            if (!info.isEmpty()) w += tr.getWidth(" " + info);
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

        renderTopLeftInfo(ctx, client, player, tr);
        renderTopRightModules(ctx, tr, winW);
        renderBottomLeftPlayers(ctx, tr, winH);
        renderArmorHud(ctx, tr, player, winW, winH);
    }

    // -------------------------------------------------------------------------
    // 1. TOP-LEFT: Meteor-Style Watermark & Stacked Key-Value Info Lines
    // -------------------------------------------------------------------------
    private static void renderTopLeftInfo(DrawContext ctx, MinecraftClient client, ClientPlayerEntity player, TextRenderer tr) {
        int x = 4;
        int y = 4;
        int lineH = 10;

        // Watermark: "Dominator 1.21.11"
        String title = "Dominator";
        String ver = " 1.21.11";
        ctx.drawText(tr, title, x, y, ACCENT, true);
        ctx.drawText(tr, ver, x + tr.getWidth(title), y, TEXT_GRAY, true);
        y += lineH + 2;

        // FPS
        drawKeyVal(ctx, tr, x, y, "FPS ", String.valueOf(client.getCurrentFps()), TEXT_WHITE);
        y += lineH;

        // Speed (m/s)
        Vec3d vel = player.getVelocity();
        double speed = Math.hypot(vel.x, vel.z) * 20.0;
        drawKeyVal(ctx, tr, x, y, "Speed ", String.format(Locale.ROOT, "%.1f m/s", speed), TEXT_WHITE);
        y += lineH;

        // XYZ + Nether/Overworld bracketed conversion
        int px = (int) Math.floor(player.getX());
        int py = (int) Math.floor(player.getY());
        int pz = (int) Math.floor(player.getZ());

        String xyzLabel = "XYZ ";
        String xyzVal = px + ", " + py + ", " + pz;
        ctx.drawText(tr, xyzLabel, x, y, TEXT_GRAY, true);
        int cx = x + tr.getWidth(xyzLabel);
        ctx.drawText(tr, xyzVal, cx, y, TEXT_WHITE, true);
        cx += tr.getWidth(xyzVal);

        boolean inNether = client.world.getRegistryKey() == World.NETHER;
        boolean inEnd = client.world.getRegistryKey() == World.END;
        if (!inEnd) {
            String alt = inNether
                    ? " [" + (px * 8) + ", " + (pz * 8) + "]"
                    : " [" + (px / 8) + ", " + (pz / 8) + "]";
            ctx.drawText(tr, alt, cx, y, TEXT_DARK, true);
        }
    }

    private static void drawKeyVal(DrawContext ctx, TextRenderer tr, int x, int y, String key, String val, int valColor) {
        ctx.drawText(tr, key, x, y, TEXT_GRAY, true);
        ctx.drawText(tr, val, x + tr.getWidth(key), y, valColor, true);
    }

    // -------------------------------------------------------------------------
    // 2. TOP-RIGHT: Meteor-Style Active Modules List
    // -------------------------------------------------------------------------
    private static void renderTopRightModules(DrawContext ctx, TextRenderer tr, int winW) {
        List<ModuleEntry> modules = new ArrayList<>();

        if (DominatorConfig.pvpEnabled) {
            modules.add(new ModuleEntry(tr, "PvP", String.format(Locale.ROOT, "%.1f", DominatorConfig.pvpRange), 0xFFFF5555));
        }
        if (DominatorConfig.espEnabled) {
            modules.add(new ModuleEntry(tr, "Player ESP", "", 0xFF55FF55));
        }
        if (DominatorConfig.playerTagsEnabled) {
            modules.add(new ModuleEntry(tr, "Nametags", "", 0xFFFF77CC));
        }
        if (DominatorConfig.detectorEnabled) {
            modules.add(new ModuleEntry(tr, "Radar", String.valueOf((int) DominatorConfig.detectRadius), 0xFF55FFAA));
        }
        if (DominatorConfig.storageEspEnabled) {
            modules.add(new ModuleEntry(tr, "Storage ESP", String.valueOf((int) DominatorConfig.storageEspRange), 0xFFFFAA00));
        }
        if (DominatorConfig.blockEspEnabled) {
            modules.add(new ModuleEntry(tr, "Block ESP", String.valueOf(DominatorConfig.enabledEspBlocks.size()), 0xFF55FFFF));
        }
        if (DominatorConfig.itemTagsEnabled) {
            modules.add(new ModuleEntry(tr, "Item Tags", String.valueOf((int) DominatorConfig.itemTagRange), 0xFFAA88FF));
        }
        if (DominatorConfig.baseFinderEnabled) {
            modules.add(new ModuleEntry(tr, "Stash Finder", String.valueOf(DominatorConfig.baseMinScore), 0xFFFFD700));
        }
        if (DominatorConfig.deepslateEnabled) {
            modules.add(new ModuleEntry(tr, "Deepslate Scan", "Y<" + DominatorConfig.dsMaxY, 0xFF94A3B8));
        }
        if (DominatorConfig.perfBoostEnabled) {
            modules.add(new ModuleEntry(tr, "FPS Boost", "", 0xFF60A5FA));
        }

        if (modules.isEmpty()) return;

        modules.sort((a, b) -> Integer.compare(b.width, a.width));

        int right = winW - 2;
        int y = 3;
        int rowH = 11;

        for (ModuleEntry m : modules) {
            int left = right - m.width - 7;
            ctx.fill(left, y, right, y + rowH, ROW_BG);
            ctx.fill(right - 2, y, right, y + rowH, m.color);

            int tx = left + 3;
            ctx.drawText(tr, m.name, tx, y + 2, TEXT_WHITE, true);
            if (!m.info.isEmpty()) {
                tx += tr.getWidth(m.name);
                ctx.drawText(tr, " " + m.info, tx, y + 2, TEXT_GRAY, true);
            }
            y += rowH;
        }
    }

    // -------------------------------------------------------------------------
    // 3. BOTTOM-LEFT: Meteor-Style Nearby Players List
    // -------------------------------------------------------------------------
    private static void renderBottomLeftPlayers(DrawContext ctx, TextRenderer tr, int winH) {
        if (!DominatorConfig.detectorEnabled && !DominatorConfig.espEnabled) return;

        List<Detect.Rec> players = new ArrayList<>(Detect.tracked.values());
        players.removeIf(r -> r.dist > DominatorConfig.detectRadius);
        if (players.isEmpty()) return;

        players.sort((a, b) -> Double.compare(a.dist, b.dist));
        int shown = Math.min(players.size(), 8);

        int x = 4;
        int lineH = 10;
        int blockH = (shown + 1) * lineH;
        // Sits cleanly in bottom-left above where chat lines appear
        int y = Math.min(winH - blockH - 48, winH / 2 + 20);
        if (y < 52) y = 52;

        ctx.drawText(tr, "Players (" + players.size() + ")", x, y, ACCENT, true);
        y += lineH + 1;

        for (int i = 0; i < shown; i++) {
            Detect.Rec r = players.get(i);
            String dist = " " + Math.round(r.dist) + "m";
            int nameCol = r.facing ? 0xFFFF6B6B : TEXT_WHITE;
            ctx.drawText(tr, r.name, x, y, nameCol, true);
            ctx.drawText(tr, dist, x + tr.getWidth(r.name), y, r.facing ? 0xFFFF8787 : TEXT_GRAY, true);
            y += lineH;
        }
    }

    // -------------------------------------------------------------------------
    // 4. BOTTOM-CENTER: Meteor-Style Armor & Offhand Icons + Percentage
    // -------------------------------------------------------------------------
    private static void renderArmorHud(DrawContext ctx, TextRenderer tr, ClientPlayerEntity player, int winW, int winH) {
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

        int spacing = 22;
        int totalW = items.size() * spacing;
        int startX = (winW - totalW) / 2;
        int y = winH - 55;

        for (int i = 0; i < items.size(); i++) {
            ItemStack st = items.get(i);
            int ix = startX + i * spacing + 3;
            ctx.drawItem(st, ix, y);

            if (st.getCount() > 1) {
                String cnt = String.valueOf(st.getCount());
                ctx.drawText(tr, cnt, ix + 16 - tr.getWidth(cnt), y + 9, TEXT_WHITE, true);
            } else if (st.isDamageable()) {
                int max = st.getMaxDamage();
                int rem = Math.max(0, max - st.getDamage());
                int pct = max > 0 ? Math.round((rem * 100.0f) / max) : 100;
                String pctStr = pct + "%";
                int pctCol = pct > 50 ? 0xFF55FF55 : (pct > 20 ? 0xFFFFAA00 : 0xFFFF5555);

                // Draw compact percentage label centered just above the item icon
                int tx = ix + 8 - (tr.getWidth(pctStr) / 2);
                ctx.drawText(tr, pctStr, tx, y - 8, pctCol, true);
            }
        }
    }
}
