package gg.dominator;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.item.Items;

public final class DominatorHud implements HudElement {
    private static final class ActiveEntry {
        final String name;
        final int accent;

        ActiveEntry(String name, int accent) {
            this.name = name;
            this.accent = accent;
        }
    }

    @Override
    public void render(DrawContext ctx, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.textRenderer == null || client.options.hudHidden) return;

        float tickDelta = tickCounter.getTickProgress(true);
        PlayerTags.render(ctx, tickDelta);
        ItemTags.render(ctx, tickDelta);

        int winW = client.getWindow().getScaledWidth();

        // --- TOP-LEFT: Clean Watermark & Organized Vertical Module List ---
        int lx = 10;
        int ly = 10;

        String title = "DOMINATOR";
        String tag = "CLIENT";
        int titleW = client.textRenderer.getWidth(title);
        int tagW = client.textRenderer.getWidth(tag);
        int headerW = titleW + tagW + 18;

        ctx.fill(lx, ly, lx + headerW, ly + 16, 0xCC0D0F14);
        ctx.fill(lx, ly, lx + 2, ly + 16, 0xFF7C8CFF);
        ctx.drawText(client.textRenderer, title, lx + 7, ly + 4, 0xFFF3F4F6, true);
        ctx.drawText(client.textRenderer, tag, lx + 11 + titleW, ly + 4, 0xFF7C8CFF, false);
        ly += 19;

        List<ActiveEntry> modules = new ArrayList<>();
        if (DominatorConfig.perfBoostEnabled) modules.add(new ActiveEntry("FPS Boost", 0xFF38BDF8));
        if (DominatorConfig.pvpEnabled) modules.add(new ActiveEntry("PvP Combat", 0xFFFF7B72));
        if (DominatorConfig.autoTotemEnabled) {
            int totems = countTotems(client);
            modules.add(new ActiveEntry("Auto Totem [" + totems + "]", totems > 0 ? 0xFFFBBF24 : 0xFFFF6B6B));
        }
        if (DominatorConfig.storageEspEnabled) modules.add(new ActiveEntry("Storage ESP", 0xFFF59E0B));
        if (DominatorConfig.blockEspEnabled) modules.add(new ActiveEntry("Block ESP", 0xFF38BDF8));
        if (DominatorConfig.playerTagsEnabled) modules.add(new ActiveEntry("Player Nametags", 0xFFF472B6));
        if (DominatorConfig.itemTagsEnabled) modules.add(new ActiveEntry("Item Nametags", 0xFFA78BFA));
        if (DominatorConfig.espEnabled) modules.add(new ActiveEntry("Player ESP", 0xFF6EE7B7));
        if (DominatorConfig.detectorEnabled) modules.add(new ActiveEntry("Player Radar", 0xFF6EE7B7));
        if (DominatorConfig.baseFinderEnabled) modules.add(new ActiveEntry("Stash Finder", 0xFFFBBF24));
        if (DominatorConfig.deepslateEnabled) modules.add(new ActiveEntry("Deepslate Scan", 0xFF94A3B8));

        for (int i = 0; i < modules.size(); i++) {
            ActiveEntry m = modules.get(i);
            int rowW = client.textRenderer.getWidth(m.name) + 14;
            ctx.fill(lx, ly, lx + rowW, ly + 13, 0xA80D0F14);
            ctx.fill(lx, ly, lx + 2, ly + 13, m.accent);
            ctx.drawText(client.textRenderer, m.name, lx + 7, ly + 3, 0xFFE5E7EB, false);
            ly += 14;
        }

        // --- TOP-RIGHT: Dedicated Player Radar Card ---
        if (!DominatorConfig.detectorEnabled && !DominatorConfig.espEnabled) return;

        List<Detect.Rec> players = new ArrayList<>(Detect.tracked.values());
        players.removeIf(r -> r.dist > DominatorConfig.detectRadius);
        if (players.isEmpty()) return;

        players.sort((a, b) -> Double.compare(a.dist, b.dist));
        int shown = Math.min(players.size(), 8);

        int panelW = 148;
        int rx = winW - panelW - 10;
        int ry = 10;

        ctx.fill(rx, ry, rx + panelW, ry + 15, 0xCC0D0F14);
        ctx.fill(rx + panelW - 2, ry, rx + panelW, ry + 15, 0xFF6EE7B7);
        ctx.drawText(client.textRenderer, "NEARBY PLAYERS", rx + 6, ry + 4, 0xFF9CA3AF, false);
        String countStr = String.valueOf(players.size());
        ctx.drawText(client.textRenderer, countStr, rx + panelW - client.textRenderer.getWidth(countStr) - 7, ry + 4, 0xFF6EE7B7, false);
        ry += 16;

        for (int i = 0; i < shown; i++) {
            Detect.Rec r = players.get(i);
            String distStr = Math.round(r.dist) + "m";
            int distW = client.textRenderer.getWidth(distStr);

            ctx.fill(rx, ry, rx + panelW, ry + 13, 0xA80D0F14);
            ctx.fill(rx + panelW - 2, ry, rx + panelW, ry + 13, r.facing ? 0xFFFF6B6B : 0xFF374151);

            ctx.drawText(client.textRenderer, r.name, rx + 6, ry + 3, r.facing ? 0xFFFF8787 : 0xFFF3F4F6, false);
            ctx.drawText(client.textRenderer, distStr, rx + panelW - distW - 7, ry + 3, r.facing ? 0xFFFF8787 : 0xFF9CA3AF, false);
            ry += 14;
        }
    }

    private static int countTotems(MinecraftClient client) {
        if (client.player == null) return 0;
        int count = 0;
        if (client.player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) count++;
        for (int i = 0; i < 36; i++) {
            if (client.player.getInventory().getStack(i).isOf(Items.TOTEM_OF_UNDYING)) count++;
        }
        return count;
    }
}
