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

    private ItemTags() {}

    public static void render(DrawContext ctx, float tickDelta) {
        if (!DominatorConfig.itemTagsEnabled) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null || client.textRenderer == null) return;
        if (client.options.hudHidden) return;

        Camera camera = client.gameRenderer.getCamera();
        Vec3d camPos = camera.getPos();
        Quaternionf invRot = new Quaternionf(camera.getRotation()).conjugate();

        double maxDist = DominatorConfig.itemTagRange;
        double maxDistSq = maxDist * maxDist;

        int winW = client.getWindow().getScaledWidth();
        int winH = client.getWindow().getScaledHeight();
        double fov = client.options.getFov().getValue();
        double tanHalfFov = Math.tan(Math.toRadians(fov * 0.5));
        double aspect = (double) winW / Math.max(1.0, (double) winH);

        List<TagEntry> tags = new ArrayList<>();

        for (Entity e : client.world.getEntities()) {
            if (!(e instanceof ItemEntity itemEntity)) continue;
            ItemStack stack = itemEntity.getStack();
            if (stack.isEmpty()) continue;

            double ix = MathHelper.lerp(tickDelta, itemEntity.lastRenderX, itemEntity.getX());
            double iy = MathHelper.lerp(tickDelta, itemEntity.lastRenderY, itemEntity.getY()) + itemEntity.getHeight() + 0.35;
            double iz = MathHelper.lerp(tickDelta, itemEntity.lastRenderZ, itemEntity.getZ());

            double dx = ix - camPos.x;
            double dy = iy - camPos.y;
            double dz = iz - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > maxDistSq) continue;

            Vector3f local = new Vector3f((float) dx, (float) dy, (float) dz);
            invRot.transform(local);

            // In Minecraft camera space, forward is -Z
            if (local.z >= -0.05f) continue;
            double depth = -local.z;

            double ndcX = local.x / (depth * tanHalfFov * aspect);
            double ndcY = local.y / (depth * tanHalfFov);
            if (ndcX < -1.2 || ndcX > 1.2 || ndcY < -1.2 || ndcY > 1.2) continue;

            int sx = (int) ((ndcX + 1.0) * 0.5 * winW);
            int sy = (int) ((1.0 - ndcY) * 0.5 * winH);

            String name = stack.getName().getString();
            String label = stack.getCount() > 1 ? stack.getCount() + "x " + name : name;
            tags.add(new TagEntry(label, distSq, sx, sy));
        }

        tags.sort((a, b) -> Double.compare(b.distSq, a.distSq));

        for (TagEntry t : tags) {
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
