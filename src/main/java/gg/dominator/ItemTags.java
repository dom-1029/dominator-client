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
import org.joml.Matrix4f;
import org.joml.Vector4f;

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
        double maxDist = DominatorConfig.itemTagRange;
        double maxDistSq = maxDist * maxDist;

        int winW = client.getWindow().getScaledWidth();
        int winH = client.getWindow().getScaledHeight();

        // Build view-projection matrix from camera orientation & FOV
        float yaw = camera.getYaw();
        float pitch = camera.getPitch();
        double fov = client.options.getFov().getValue();
        float aspect = (float) winW / Math.max(1.0f, (float) winH);

        Matrix4f proj = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, 0.05f, 1000.0f);
        Matrix4f view = new Matrix4f()
                .rotateX((float) Math.toRadians(pitch))
                .rotateY((float) Math.toRadians(yaw + 180.0f));
        Matrix4f vp = new Matrix4f(proj).mul(view);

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

            Vector4f clip = new Vector4f((float) dx, (float) dy, (float) dz, 1.0f).mul(vp);
            if (clip.w <= 0.001f) continue; // Behind camera

            float ndcX = clip.x / clip.w;
            float ndcY = clip.y / clip.w;
            if (ndcX < -1.2f || ndcX > 1.2f || ndcY < -1.2f || ndcY > 1.2f) continue;

            int sx = (int) ((ndcX + 1.0f) * 0.5f * winW);
            int sy = (int) ((1.0f - ndcY) * 0.5f * winH);

            String name = stack.getName().getString();
            String label = stack.getCount() > 1 ? stack.getCount() + "x " + name : name;
            tags.add(new TagEntry(label, distSq, sx, sy));
        }

        // Draw farthest tags first so closer ones render cleanly on top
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
