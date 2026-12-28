package gg.dominator;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class PlayerTags {
    private static final EquipmentSlot[] DISPLAY_SLOTS = {
        EquipmentSlot.HEAD,
        EquipmentSlot.CHEST,
        EquipmentSlot.LEGS,
        EquipmentSlot.FEET,
        EquipmentSlot.MAINHAND,
        EquipmentSlot.OFFHAND
    };

    private static final class PlayerEntry {
        PlayerEntity player;
        double dist;
        float sx, sy;
        boolean facing;
    }

    private static final List<PlayerEntry> POOL = new ArrayList<>(32);
    private static final List<PlayerEntry> ACTIVE = new ArrayList<>(32);
    private static final List<ItemStack> GEAR_BUF = new ArrayList<>(6);
    private static final Vector3f TEMP_VEC = new Vector3f();
    private static final Quaternionf INV_ROT = new Quaternionf();

    private PlayerTags() {}

    public static void render(DrawContext ctx, float tickDelta) {
        if (!DominatorConfig.playerTagsEnabled) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null || client.textRenderer == null) return;
        if (client.options.hudHidden) return;

        Camera camera = client.gameRenderer.getCamera();
        Vec3d camPos = camera.getCameraPos();
        INV_ROT.set(camera.getRotation()).conjugate();

        double maxDist = DominatorConfig.detectRadius;
        double maxDistSq = maxDist * maxDist;
        float scale = (float) MathHelper.clamp(DominatorConfig.playerTagScale, 0.5, 2.5);

        int winW = client.getWindow().getScaledWidth();
        int winH = client.getWindow().getScaledHeight();

        float fov = client.gameRenderer.getFov(camera, tickDelta, true);
        double tanHalfFov = Math.tan(Math.toRadians(fov * 0.5));
        double tanHalfFovX = tanHalfFov * ((double) winW / Math.max(1.0, (double) winH));

        ACTIVE.clear();
        int poolIdx = 0;

        for (PlayerEntity p : client.world.getPlayers()) {
            if (!p.isAlive() || p == client.getCameraEntity()) continue;
            if (!Detect.isRealPlayer(client.player, p)) continue;

            Vec3d lerped = p.getLerpedPos(tickDelta);
            Box bb = p.getBoundingBox();
            double height = bb.maxY - bb.minY;

            double dx = lerped.x - camPos.x;
            double dy = (lerped.y + height + 0.42) - camPos.y;
            double dz = lerped.z - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > maxDistSq) continue;

            TEMP_VEC.set((float) dx, (float) dy, (float) dz);
            INV_ROT.transform(TEMP_VEC);

            if (TEMP_VEC.z >= -0.05f) continue;
            double depth = -TEMP_VEC.z;

            double ndcX = TEMP_VEC.x / (depth * tanHalfFovX);
            double ndcY = TEMP_VEC.y / (depth * tanHalfFov);
            if (ndcX < -1.2 || ndcX > 1.2 || ndcY < -1.2 || ndcY > 1.2) continue;

            PlayerEntry entry;
            if (poolIdx < POOL.size()) {
                entry = POOL.get(poolIdx);
            } else {
                entry = new PlayerEntry();
                POOL.add(entry);
            }
            poolIdx++;

            entry.player = p;
            entry.dist = Math.sqrt(distSq);
            entry.sx = (float) ((ndcX + 1.0) * 0.5 * winW);
            entry.sy = (float) ((1.0 - ndcY) * 0.5 * winH);
            Detect.Rec rec = Detect.tracked.get(p.getId());
            entry.facing = rec != null && rec.facing;
            ACTIVE.add(entry);
        }

        if (ACTIVE.isEmpty()) return;

        // Render farthest to nearest so closer nametags draw cleanly on top
        ACTIVE.sort(Comparator.comparingDouble((PlayerEntry e) -> e.dist).reversed());

        TextRenderer tr = client.textRenderer;
        var matrices = ctx.getMatrices();
        int durMode = DominatorConfig.playerTagDurability; // 0 = off, 1 = %, 2 = raw

        for (int i = 0; i < ACTIVE.size(); i++) {
            PlayerEntry entry = ACTIVE.get(i);
            PlayerEntity p = entry.player;

            String name = p.getName().getString();
            int nameCol = entry.facing ? 0xFFFF6B6B : 0xFFF3F4F6;

            String hpStr = "";
            int hpCol = 0xFF6EE7B7;
            if (DominatorConfig.playerTagHealth) {
                float hp = p.getHealth() + p.getAbsorptionAmount();
                hpStr = " " + String.format(java.util.Locale.ROOT, "%.1f", hp);
                if (hp <= 8.0f) hpCol = 0xFFFF5555;
                else if (hp <= 14.0f) hpCol = 0xFFFBBF24;
            }

            String distStr = DominatorConfig.playerTagDistance ? (" " + Math.round(entry.dist) + "m") : "";

            int nameW = tr.getWidth(name);
            int hpW = hpStr.isEmpty() ? 0 : tr.getWidth(hpStr);
            int distW = distStr.isEmpty() ? 0 : tr.getWidth(distStr);
            int totalTextW = nameW + hpW + distW;
            int halfBoxW = totalTextW / 2 + 5;

            matrices.pushMatrix();
            matrices.translate(entry.sx, entry.sy);
            matrices.scale(scale, scale);

            // Meteor-style dark translucent pill + accent underline
            ctx.fill(-halfBoxW, -11, halfBoxW, 2, 0xB80D0F14);
            ctx.fill(-halfBoxW, 1, halfBoxW, 2, entry.facing ? 0xFFFF5555 : 0xFF7C8CFF);

            int textX = -totalTextW / 2;
            ctx.drawText(tr, name, textX, -9, nameCol, true);
            textX += nameW;
            if (!hpStr.isEmpty()) {
                ctx.drawText(tr, hpStr, textX, -9, hpCol, true);
                textX += hpW;
            }
            if (!distStr.isEmpty()) {
                ctx.drawText(tr, distStr, textX, -9, 0xFF9CA3AF, true);
            }

            // Armor + Mainhand + Offhand bar above the nameplate
            if (DominatorConfig.playerTagItems) {
                GEAR_BUF.clear();
                for (EquipmentSlot slot : DISPLAY_SLOTS) {
                    ItemStack st = p.getEquippedStack(slot);
                    if (st != null && !st.isEmpty()) {
                        GEAR_BUF.add(st);
                    }
                }

                if (!GEAR_BUF.isEmpty()) {
                    int itemCount = GEAR_BUF.size();
                    int slotStep = 18;
                    int totalGearW = itemCount * slotStep;
                    int startX = -totalGearW / 2;
                    int itemY = -30;

                    for (int g = 0; g < itemCount; g++) {
                        ItemStack stack = GEAR_BUF.get(g);
                        int ix = startX + g * slotStep;
                        ctx.drawItem(stack, ix, itemY);
                        ctx.drawStackOverlay(tr, stack, ix, itemY);

                        if (durMode > 0 && stack.isDamageable()) {
                            int maxDmg = stack.getMaxDamage();
                            int rem = Math.max(0, maxDmg - stack.getDamage());
                            float pct = maxDmg > 0 ? (float) rem / (float) maxDmg : 1.0f;

                            int durCol = pct > 0.6f ? 0xFF6EE7B7 : (pct > 0.25f ? 0xFFFBBF24 : 0xFFFF5555);
                            String durText = (durMode == 1)
                                    ? (Math.round(pct * 100.0f) + "%")
                                    : String.valueOf(rem);

                            matrices.pushMatrix();
                            matrices.translate(ix + 8.0f, itemY - 5.0f);
                            matrices.scale(0.62f, 0.62f);
                            int dw = tr.getWidth(durText);
                            ctx.drawText(tr, durText, -dw / 2, 0, durCol, true);
                            matrices.popMatrix();
                        }
                    }
                }
            }

            matrices.popMatrix();
        }
    }
}
