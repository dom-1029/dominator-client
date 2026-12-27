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
        if (client.player == null || client.textRenderer == null) return;

        int x = 6;
        int y = 6;
        ctx.fill(x - 3, y - 3, x + 168, y + 12, 0x99101112);
        ctx.drawText(client.textRenderer, "DOMINATOR", x, y, 0xFF8B9BFF, true);
        y += 11;

        StringBuilder mods = new StringBuilder();
        if (DominatorConfig.pvpEnabled) mods.append("PvP ");
        if (DominatorConfig.humanizerEnabled) mods.append("HUM ");
        if (DominatorConfig.detectorEnabled) mods.append("DET ");
        if (DominatorConfig.espEnabled) mods.append("ESP ");
        if (DominatorConfig.baseFinderEnabled) mods.append("BASE ");
        if (DominatorConfig.deepslateEnabled) mods.append("DS ");
        ctx.fill(x - 3, y - 1, x + 168, y + 10, 0x88101112);
        ctx.drawText(client.textRenderer, mods.length() == 0 ? "all off" : mods.toString().trim(), x, y, 0xFF6EE7A8, true);
        y += 12;

        if (!DominatorConfig.espEnabled) return;

        List<Detect.Rec> list = new ArrayList<>(Detect.tracked.values());
        list.sort((a, b) -> Double.compare(a.dist, b.dist));
        int shown = 0;
        for (Detect.Rec r : list) {
            if (r.dist > DominatorConfig.detectRadius) continue;
            if (shown >= 10) break;
            String line = r.name + " " + Math.round(r.dist) + "m" + (r.facing ? " <" : "");
            ctx.fill(x - 3, y - 1, x + 168, y + 10, 0x77101112);
            ctx.drawText(client.textRenderer, line, x, y, r.facing ? 0xFFFF7B72 : 0xFFF2F3F5, true);
            y += 11;
            shown++;
        }
        if (DominatorConfig.deepslateEnabled) {
            String s = "ds " + Scan.shadowHits + " leak " + Scan.leakHits + " painted " + Scan.paintFloods;
            ctx.fill(x - 3, y - 1, x + 168, y + 10, 0x77101112);
            ctx.drawText(client.textRenderer, s, x, y, 0xFF8B8F9A, true);
        }
    }
}
