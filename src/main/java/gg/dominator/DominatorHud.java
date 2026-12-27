package gg.dominator;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

public final class DominatorHud implements HudElement {
    @Override
    public void render(DrawContext ctx, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.textRenderer == null || client.options.hudHidden) return;

        float tickDelta = tickCounter.getTickProgress(true);
        WorldEsp.renderHud(ctx, tickDelta);
        ItemTags.render(ctx, tickDelta);

        int x = 8;
        int y = 8;

        String title = "DOMINATOR";
        String ver = "1.0";
        int headerW = client.textRenderer.getWidth(title + " " + ver) + 14;
        ctx.fill(x, y, x + headerW, y + 14, 0xB00D0F14);
        ctx.fill(x, y, x + 2, y + 14, 0xFF7C8CFF);
        ctx.drawText(client.textRenderer, title, x + 6, y + 3, 0xFFFFFFFF, true);
        ctx.drawText(client.textRenderer, ver, x + 6 + client.textRenderer.getWidth(title + " "), y + 3, 0xFF7C8CFF, false);
        y += 17;

        List<String> active = new ArrayList<>();
        if (DominatorConfig.pvpEnabled) active.add("PvP");
        if (DominatorConfig.detectorEnabled) active.add("Radar");
        if (DominatorConfig.espEnabled) active.add("ESP");
        if (DominatorConfig.itemTagsEnabled) active.add("Tags");
        if (DominatorConfig.storageEspEnabled) active.add("Storage");
        if (DominatorConfig.blockEspEnabled) active.add("Blocks");
        if (DominatorConfig.baseFinderEnabled) active.add("Stash");
        if (DominatorConfig.deepslateEnabled) active.add("Deep");

        if (!active.isEmpty()) {
            int cx = x;
            for (String tag : active) {
                int tw = client.textRenderer.getWidth(tag) + 8;
                ctx.fill(cx, y, cx + tw, y + 12, 0x990D0F14);
                ctx.drawText(client.textRenderer, tag, cx + 4, y + 2, 0xFF6EE7B7, false);
                cx += tw + 3;
            }
            y += 16;
        }

        if (!DominatorConfig.detectorEnabled && !DominatorConfig.espEnabled) return;

        List<Detect.Rec> list = new ArrayList<>(Detect.tracked.values());
        list.sort((a, b) -> Double.compare(a.dist, b.dist));
        int shown = 0;
        for (Detect.Rec r : list) {
            if (r.dist > DominatorConfig.detectRadius) continue;
            if (shown >= 6) break;
            String distStr = Math.round(r.dist) + "m";
            String label = r.name + "  " + distStr + (r.facing ? " [!]" : "");
            int rowW = client.textRenderer.getWidth(label) + 12;
            ctx.fill(x, y, x + rowW, y + 13, 0xA00D0F14);
            ctx.fill(x, y, x + 2, y + 13, r.facing ? 0xFFFF6B6B : 0xFF4B5563);
            ctx.drawText(client.textRenderer, label, x + 6, y + 3, r.facing ? 0xFFFF8787 : 0xFFE5E7EB, false);
            y += 14;
            shown++;
        }
    }
}
