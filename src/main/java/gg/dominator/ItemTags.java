package gg.dominator;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class ItemTags {
    private static final int MAX_RENDERED_TAGS = 45;

    private static final class TagEntry {
        int entityId;
        String label;
        double dist;
        float sx;
        float sy;
        int textW;
        float halfW, halfH;

        void set(int entityId, String label, double dist, float sx, float sy, float scale, int textW) {
            this.entityId = entityId;
            this.label = label;
            this.dist = dist;
            this.sx = sx;
            this.sy = sy;
            this.textW = textW;
            this.halfW = (textW * 0.5f + 3.0f) * scale;
            this.halfH = 6.0f * scale;
        }
    }

    private static final class CachedLabel {
        final String text;
        final int width;

        CachedLabel(String text, int width) {
            this.text = text;
            this.width = width;
        }
    }

    private static final List<TagEntry> POOL = new ArrayList<>(128);
    private static final List<TagEntry> ACTIVE = new ArrayList<>(64);
    private static final List<TagEntry> PLACED = new ArrayList<>(64);
    private static final Map<Item, CachedLabel[]> LABEL_CACHE = new IdentityHashMap<>();
    private static final Vector3f TEMP_VEC = new Vector3f();
    private static final Quaternionf INV_ROT = new Quaternionf();

    private ItemTags() {}

    public static void clearLabelCache() {
        LABEL_CACHE.clear();
    }

    private static CachedLabel getLabel(TextRenderer tr, ItemStack stack) {
        Item item = stack.getItem();
        int count = MathHelper.clamp(stack.getCount(), 1, 64);
        CachedLabel[] arr = LABEL_CACHE.get(item);
        if (arr == null) {
            arr = new CachedLabel[65];
            LABEL_CACHE.put(item, arr);
        }
        CachedLabel cached = arr[count];
        if (cached == null) {
            String text = stack.getCount() + "x " + stack.getName().getString();
            cached = new CachedLabel(text, tr.getWidth(text));
            arr[count] = cached;
        }
        return cached;
    }

    public static void render(DrawContext ctx, float tickDelta) {
        if (!DominatorConfig.itemTagsEnabled) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null || client.textRenderer == null) return;
        if (client.options.hudHidden) return;

        Camera camera = client.gameRenderer.getCamera();
        Vec3d camPos = camera.getCameraPos();
        INV_ROT.set(camera.getRotation()).conjugate();

        double maxDist = DominatorConfig.itemTagRange;
        double maxDistSq = maxDist * maxDist;
        float scale = (float) MathHelper.clamp(DominatorConfig.itemTagScale, 0.35, 2.5);

        int winW = client.getWindow().getScaledWidth();
        int winH = client.getWindow().getScaledHeight();

        float fov = client.gameRenderer.getFov(camera, tickDelta, true);
        double tanHalfFov = Math.tan(Math.toRadians(fov * 0.5));
        double tanHalfFovX = tanHalfFov * ((double) winW / Math.max(1.0, (double) winH));

        ACTIVE.clear();
        int poolIdx = 0;

        for (Entity e : client.world.getEntities()) {
            if (!(e instanceof ItemEntity itemEntity)) continue;
            ItemStack stack = itemEntity.getStack();
            if (stack.isEmpty()) continue;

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

            double ndcX = TEMP_VEC.x / (depth * tanHalfFovX);
            double ndcY = TEMP_VEC.y / (depth * tanHalfFov);
            if (ndcX < -1.15 || ndcX > 1.15 || ndcY < -1.15 || ndcY > 1.15) continue;

            float sx = (float) ((ndcX + 1.0) * 0.5 * winW);
            float sy = (float) ((1.0 - ndcY) * 0.5 * winH);
            double dist = Math.sqrt(distSq);

            CachedLabel cl = stack.getCount() <= 64
                    ? getLabel(client.textRenderer, stack)
                    : new CachedLabel(stack.getCount() + "x " + stack.getName().getString(),
                            client.textRenderer.getWidth(stack.getCount() + "x " + stack.getName().getString()));

            TagEntry entry;
            if (poolIdx < POOL.size()) {
                entry = POOL.get(poolIdx);
            } else {
                entry = new TagEntry();
                POOL.add(entry);
            }
            poolIdx++;

            entry.set(itemEntity.getId(), cl.text, dist, sx, sy, scale, cl.width);
            ACTIVE.add(entry);
        }

        if (ACTIVE.isEmpty()) return;

        ACTIVE.sort(Comparator.comparingDouble((TagEntry t) -> t.dist).thenComparingInt(t -> t.entityId));
        int count = Math.min(ACTIVE.size(), MAX_RENDERED_TAGS);

        PLACED.clear();
        for (int i = 0; i < count; i++) {
            TagEntry cur = ACTIVE.get(i);
            boolean moved;
            int safety = 0;
            do {
                moved = false;
                for (int j = 0; j < PLACED.size(); j++) {
                    TagEntry other = PLACED.get(j);
                    float minDistX = cur.halfW + other.halfW + 3.0f;
                    if (Math.abs(cur.sx - other.sx) >= minDistX) continue;

                    float minDistY = cur.halfH + other.halfH + 2.0f;
                    if (Math.abs(cur.sy - other.sy) < minDistY) {
                        cur.sy = other.sy - minDistY;
                        moved = true;
                    }
                }
            } while (moved && ++safety < 50);
            PLACED.add(cur);
        }

        var matrices = ctx.getMatrices();
        for (int i = PLACED.size() - 1; i >= 0; i--) {
            TagEntry t = PLACED.get(i);
            int halfBoxW = t.textW / 2 + 3;

            matrices.pushMatrix();
            matrices.translate(t.sx, t.sy);
            matrices.scale(scale, scale);

            ctx.fill(-halfBoxW, -6, halfBoxW, 5, 0x800D0F14);
            ctx.fill(-halfBoxW, 4, halfBoxW, 5, 0xAA7C8CFF);
            ctx.drawText(client.textRenderer, t.label, -t.textW / 2, -4, 0xF2F3F4F6, true);

            matrices.popMatrix();
        }
    }
}
