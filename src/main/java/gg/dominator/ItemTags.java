package gg.dominator;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class ItemTags {
    private static final int MAX_RENDERED_TAGS = 40;

    private static final class TagEntry {
        final String label;
        final double distSq;
        final int sx, sy;

        TagEntry(String label, double distSq, int sx, int sy) {
            this.label = label;
            this.distSq = distSq;
            this.sx = sx;
            this.sy = sy;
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

        TAG_BUFFER.clear();

        for (Entity e : client.world.getEntities()) {
            if (!(e instanceof ItemEntity itemEntity)) continue;
            ItemStack stack = itemEntity.getStack();
            if (stack.isEmpty()) continue;

            Vec3d itemPos = itemEntity.getLerpedPos(tickDelta);
            double dx = itemPos.x - camPos.x;
            double dy = (itemPos.y + itemEntity.getHeight() + 0.35) - camPos.y;
            double dz = itemPos.z - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > maxDistSq) continue;

            TEMP_VEC.set((float) dx, (float) dy, (float) dz);
            INV_ROT.transform(TEMP_VEC);

            if (TEMP_VEC.z >= -0.05f) continue;
            double depth = -TEMP_VEC.z;

            double ndcX = TEMP_VEC.x / (depth * tanHalfFov * aspect);
            double ndcY = TEMP_VEC.y / (depth * tanHalfFov);
            if (ndcX < -1.1 || ndcX > 1.1 || ndcY < -1.1 || ndcY > 1.1) continue;

            int sx = (int) ((ndcX + 1.0) * 0.5 * winW);
            int sy = (int) ((1.0 - ndcY) * 0.5 * winH);

            String label = stack.getCount() + "x " + stack.getName().getString();
            TAG_BUFFER.add(new TagEntry(label, distSq, sx, sy));
        }

        if (TAG_BUFFER.isEmpty()) return;

        // Sort closest first, trim to MAX_RENDERED_TAGS, then draw back-to-front
        TAG_BUFFER.sort((a, b) -> Double.compare(a.distSq, b.distSq));
        int count = Math.min(TAG_BUFFER.size(), MAX_RENDERED_TAGS);

        for (int i = count - 1; i >= 0; i--) {
            TagEntry t = TAG_BUFFER.get(i);
            int tw = client.textRenderer.getWidth(t.label);
            int x1 = t.sx - tw / 2 - 3;
            int y1 = t.sy - 6;
            int x2 = t.sx + tw / 2 + 3;
            int y2 = t.sy + 5;

            ctx.fill(x1, y1, x2, y2, 0xB80D0F14);
            ctx.fill(x1, y2 - 1, x2, y2, 0xFF7C8CFF);
            ctx.drawText(client.textRenderer, t.label, t.sx - tw / 2, t.sy - 4, 0xFFF3F4F6, true);
        }
    }
}
