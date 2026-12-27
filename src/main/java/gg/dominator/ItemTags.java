package gg.dominator;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class ItemTags {
    private static final int MAX_RENDERED_TAGS = 45;

    private static final class TagEntry {
        final String label;
        final double dist;
        float sx, sy;
        float scale;
        float halfW, halfH;

        TagEntry(String label, double dist, float sx, float sy, float scale, int textW) {
            this.label = label;
            this.dist = dist;
            this.sx = sx;
            this.sy = sy;
            this.scale = scale;
            this.halfW = (textW * 0.5f + 3.0f) * scale;
            this.halfH = 6.0f * scale;
        }
    }

    private static final List<TagEntry> TAG_BUFFER = new ArrayList<>(64);
    private static final Vector3f TEMP_VEC = new Vector3f();
    private static final Quaternionf INV_ROT = new Quaternionf();

    private ItemTags() {}

    public static void render(DrawContext ctx, float tickDelta) {
        if (!DominatorConfig.itemTagsEnabled) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null || client.textRenderer == null) return;
        if (client.options.hudHidden) return;

        Camera camera = client.gameRenderer.getCamera();
        Vec3d camPos = client.player.getCameraPosVec(tickDelta);
        INV_ROT.set(camera.getRotation()).conjugate();

        double maxDist = DominatorConfig.itemTagRange;
        double maxDistSq = maxDist * maxDist;

        int winW = client.getWindow().getScaledWidth();
        int winH = client.getWindow().getScaledHeight();
        double fov = client.options.getFov().getValue();
        double tanHalfFov = Math.tan(Math.toRadians(fov * 0.5));
        double aspect = (double) winW / Math.max(1.0, (double) winH);

        // Zoom factor: when FOV narrows (e.g., OptiFine/Zoomify/Spyglass zoom), shrink tags slightly so they don't blow up
        float zoomScale = (float) MathHelper.clamp(fov / 70.0, 0.55, 1.05);

        TAG_BUFFER.clear();

        for (Entity e : client.world.getEntities()) {
            if (!(e instanceof ItemEntity itemEntity)) continue;
            ItemStack stack = itemEntity.getStack();
            if (stack.isEmpty()) continue;

            // Use lerped entity base position (no vertical item-bobbing jitter)
            Vec3d itemPos = itemEntity.getLerpedPos(tickDelta);
            double dx = itemPos.x - camPos.x;
            double dy = (itemPos.y + 0.42) - camPos.y;
            double dz = itemPos.z - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > maxDistSq) continue;

            TEMP_VEC.set((float) dx, (float) dy, (float) dz);
            INV_ROT.transform(TEMP_VEC);

            if (TEMP_VEC.z >= -0.05f) continue;
            double depth = -TEMP_VEC.z;

            double ndcX = TEMP_VEC.x / (depth * tanHalfFov * aspect);
            double ndcY = TEMP_VEC.y / (depth * tanHalfFov);
            if (ndcX < -1.15 || ndcX > 1.15 || ndcY < -1.15 || ndcY > 1.15) continue;

            float sx = (float) ((ndcX + 1.0) * 0.5 * winW);
            float sy = (float) ((1.0 - ndcY) * 0.5 * winH);
            double dist = Math.sqrt(distSq);

            // Shrink smoothly when walking up close (0.55x at 1 block -> 0.95x at 12+ blocks)
            float distScale = (float) MathHelper.clamp(0.50 + (dist / 24.0), 0.55, 0.95);
            float finalScale = MathHelper.clamp(distScale * zoomScale, 0.45f, 1.0f);

            String label = stack.getCount() + "x " + stack.getName().getString();
            int textW = client.textRenderer.getWidth(label);
            TAG_BUFFER.add(new TagEntry(label, dist, sx, sy, finalScale, textW));
        }

        if (TAG_BUFFER.isEmpty()) return;

        // Sort closest first and cap to MAX_RENDERED_TAGS
        TAG_BUFFER.sort((a, b) -> Double.compare(a.dist, b.dist));
        int count = Math.min(TAG_BUFFER.size(), MAX_RENDERED_TAGS);
        if (TAG_BUFFER.size() > count) {
            TAG_BUFFER.subList(count, TAG_BUFFER.size()).clear();
        }

        // Smooth 2D overlap solver: gently separates overlapping tags vertically without grouping into a box
        for (int pass = 0; pass < 3; pass++) {
            for (int i = 0; i < count; i++) {
                TagEntry a = TAG_BUFFER.get(i);
                for (int j = i + 1; j < count; j++) {
                    TagEntry b = TAG_BUFFER.get(j);
                    float overlapX = (a.halfW + b.halfW + 2.0f) - Math.abs(a.sx - b.sx);
                    if (overlapX <= 0) continue;

                    float overlapY = (a.halfH + b.halfH + 1.5f) - Math.abs(a.sy - b.sy);
                    if (overlapY <= 0) continue;

                    // Push the farther/higher tag upward cleanly so piles fan out smoothly
                    float push = overlapY * 0.55f;
                    if (a.sy >= b.sy) {
                        b.sy -= push;
                        a.sy += push * 0.35f;
                    } else {
                        a.sy -= push;
                        b.sy += push * 0.35f;
                    }
                }
            }
        }

        // Render back-to-front using sub-pixel matrix translation & scaling (zero integer pixel jitter)
        var matrices = ctx.getMatrices();
        for (int i = count - 1; i >= 0; i--) {
            TagEntry t = TAG_BUFFER.get(i);
            int tw = client.textRenderer.getWidth(t.label);
            int halfBoxW = tw / 2 + 3;

            matrices.pushMatrix();
            matrices.translate(t.sx, t.sy);
            matrices.scale(t.scale, t.scale);

            // Semi-transparent dark glass pill (~48% alpha) with subtle accent underline
            ctx.fill(-halfBoxW, -6, halfBoxW, 5, 0x7A0D0F14);
            ctx.fill(-halfBoxW, 4, halfBoxW, 5, 0x997C8CFF);
            ctx.drawText(client.textRenderer, t.label, -tw / 2, -4, 0xF2F3F4F6, true);

            matrices.popMatrix();
        }
    }
}
