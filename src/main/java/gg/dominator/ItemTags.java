package gg.dominator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    private static final int MAX_RENDERED_CLUSTERS = 30;
    private static final double CLUSTER_RADIUS_SQ = 1.6 * 1.6; // Merge items within 1.6 blocks into one clean list

    private static final class ItemCluster {
        double sumX, sumY, sumZ;
        int entityCount;
        double distSq;
        int sx, sy;
        final Map<String, Integer> counts = new LinkedHashMap<>();

        void add(double x, double y, double z, String name, int count) {
            sumX += x;
            sumY += y;
            sumZ += z;
            entityCount++;
            counts.merge(name, count, Integer::sum);
        }

        double avgX() { return sumX / entityCount; }
        double avgY() { return sumY / entityCount; }
        double avgZ() { return sumZ / entityCount; }
    }

    private static final List<ItemCluster> CLUSTERS = new ArrayList<>(32);
    private static final List<String> LINE_BUFFER = new ArrayList<>(16);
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

        CLUSTERS.clear();

        // 1. Group nearby dropped items into clusters so piles never overlap
        for (Entity e : client.world.getEntities()) {
            if (!(e instanceof ItemEntity itemEntity)) continue;
            ItemStack stack = itemEntity.getStack();
            if (stack.isEmpty()) continue;

            Vec3d itemPos = itemEntity.getLerpedPos(tickDelta);
            double ix = itemPos.x;
            double iy = itemPos.y + itemEntity.getHeight() + 0.35;
            double iz = itemPos.z;

            double dx = ix - camPos.x;
            double dy = iy - camPos.y;
            double dz = iz - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > maxDistSq) continue;

            String itemName = stack.getName().getString();
            int stackCount = stack.getCount();

            ItemCluster matched = null;
            for (ItemCluster c : CLUSTERS) {
                double cdx = c.avgX() - ix;
                double cdy = c.avgY() - iy;
                double cdz = c.avgZ() - iz;
                if (cdx * cdx + cdy * cdy + cdz * cdz <= CLUSTER_RADIUS_SQ) {
                    matched = c;
                    break;
                }
            }

            if (matched == null) {
                matched = new ItemCluster();
                CLUSTERS.add(matched);
            }
            matched.add(ix, iy, iz, itemName, stackCount);
        }

        if (CLUSTERS.isEmpty()) return;

        // 2. Project each cluster center to 2D screen coordinates
        List<ItemCluster> visible = new ArrayList<>(CLUSTERS.size());
        for (ItemCluster c : CLUSTERS) {
            double dx = c.avgX() - camPos.x;
            double dy = c.avgY() - camPos.y;
            double dz = c.avgZ() - camPos.z;
            c.distSq = dx * dx + dy * dy + dz * dz;

            TEMP_VEC.set((float) dx, (float) dy, (float) dz);
            INV_ROT.transform(TEMP_VEC);

            if (TEMP_VEC.z >= -0.05f) continue;
            double depth = -TEMP_VEC.z;

            double ndcX = TEMP_VEC.x / (depth * tanHalfFov * aspect);
            double ndcY = TEMP_VEC.y / (depth * tanHalfFov);
            if (ndcX < -1.15 || ndcX > 1.15 || ndcY < -1.15 || ndcY > 1.15) continue;

            c.sx = (int) ((ndcX + 1.0) * 0.5 * winW);
            c.sy = (int) ((1.0 - ndcY) * 0.5 * winH);
            visible.add(c);
        }

        if (visible.isEmpty()) return;

        // 3. Sort closest first, cap max clusters, then render back-to-front
        visible.sort((a, b) -> Double.compare(a.distSq, b.distSq));
        int renderCount = Math.min(visible.size(), MAX_RENDERED_CLUSTERS);

        for (int i = renderCount - 1; i >= 0; i--) {
            ItemCluster c = visible.get(i);
            LINE_BUFFER.clear();

            int maxLineW = 0;
            for (Map.Entry<String, Integer> entry : c.counts.entrySet()) {
                String line = entry.getValue() + "x " + entry.getKey();
                LINE_BUFFER.add(line);
                int w = client.textRenderer.getWidth(line);
                if (w > maxLineW) maxLineW = w;
            }

            int lineHeight = 10;
            int totalH = LINE_BUFFER.size() * lineHeight + 4;
            int halfW = maxLineW / 2 + 4;

            // Anchor the bottom of the stacked list right above the item pile
            int x1 = c.sx - halfW;
            int x2 = c.sx + halfW;
            int y2 = c.sy + 4;
            int y1 = y2 - totalH;

            ctx.fill(x1, y1, x2, y2, 0xC20D0F14);
            ctx.fill(x1, y2 - 1, x2, y2, 0xFF7C8CFF);

            int textY = y1 + 3;
            for (String line : LINE_BUFFER) {
                int lw = client.textRenderer.getWidth(line);
                ctx.drawText(client.textRenderer, line, c.sx - lw / 2, textY, 0xFFF3F4F6, true);
                textY += lineHeight;
            }
        }
    }
}
