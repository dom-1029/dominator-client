package gg.dominator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.DispenserBlockEntity;
import net.minecraft.block.entity.EnderChestBlockEntity;
import net.minecraft.block.entity.FurnaceBlockEntity;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class WorldEsp {
    private static final class TrackedBlock {
        final BlockPos pos;
        final int color;

        TrackedBlock(BlockPos pos, int color) {
            this.pos = pos;
            this.color = color;
        }
    }

    private static final Map<Long, List<TrackedBlock>> CHUNK_CACHE = new HashMap<>();
    private static final Set<Long> DIRTY_CHUNKS = new HashSet<>();
    private static final Set<Block> ACTIVE_BLOCKS = new HashSet<>();
    private static String lastBlockSig = "";
    private static int tickCounter = 0;

    private static final Vector3f TEMP_VEC = new Vector3f();
    private static final Quaternionf INV_ROT = new Quaternionf();
    private static final float[] BOX_X = new float[8];
    private static final float[] BOX_Y = new float[8];
    private static final boolean[] BOX_OK = new boolean[8];

    private static final int[][] BOX_EDGES = {
        {0, 1}, {1, 2}, {2, 3}, {3, 0}, // bottom
        {4, 5}, {5, 6}, {6, 7}, {7, 4}, // top
        {0, 4}, {1, 5}, {2, 6}, {3, 7}  // pillars
    };

    private WorldEsp() {}

    public static void markAllDirty() {
        CHUNK_CACHE.clear();
        DIRTY_CHUNKS.clear();
        lastBlockSig = "";
    }

    public static void onChunkUnload(ChunkPos pos) {
        long key = pos.toLong();
        CHUNK_CACHE.remove(key);
        DIRTY_CHUNKS.remove(key);
    }

    private static void syncActiveBlocks() {
        String sig = String.join(",", DominatorConfig.enabledEspBlocks);
        if (sig.equals(lastBlockSig)) return;
        lastBlockSig = sig;
        ACTIVE_BLOCKS.clear();
        for (String idStr : DominatorConfig.enabledEspBlocks) {
            Identifier id = Identifier.tryParse(idStr.contains(":") ? idStr : "minecraft:" + idStr);
            if (id != null && Registries.BLOCK.containsId(id)) {
                ACTIVE_BLOCKS.add(Registries.BLOCK.get(id));
            }
        }
        CHUNK_CACHE.clear();
        DIRTY_CHUNKS.clear();
    }

    public static void onTick(MinecraftClient client) {
        if (client.world == null || client.player == null) {
            CHUNK_CACHE.clear();
            DIRTY_CHUNKS.clear();
            return;
        }
        if (!DominatorConfig.blockEspEnabled) return;

        syncActiveBlocks();
        if (ACTIVE_BLOCKS.isEmpty()) {
            CHUNK_CACHE.clear();
            return;
        }

        tickCounter++;
        int pChunkX = client.player.getBlockX() >> 4;
        int pChunkZ = client.player.getBlockZ() >> 4;
        int chunkRadius = Math.max(2, (int) Math.ceil(DominatorConfig.blockEspRange / 16.0));

        if (tickCounter % 20 == 0) {
            for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
                for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                    long key = ChunkPos.toLong(pChunkX + dx, pChunkZ + dz);
                    if (!CHUNK_CACHE.containsKey(key)) {
                        DIRTY_CHUNKS.add(key);
                    }
                }
            }
            Iterator<Long> it = CHUNK_CACHE.keySet().iterator();
            while (it.hasNext()) {
                long k = it.next();
                int cx = ChunkPos.getPackedX(k);
                int cz = ChunkPos.getPackedZ(k);
                if (Math.abs(cx - pChunkX) > chunkRadius + 2 || Math.abs(cz - pChunkZ) > chunkRadius + 2) {
                    it.remove();
                }
            }
        }

        int scanned = 0;
        Iterator<Long> dirtyIt = DIRTY_CHUNKS.iterator();
        while (dirtyIt.hasNext() && scanned < 3) {
            long key = dirtyIt.next();
            dirtyIt.remove();
            int cx = ChunkPos.getPackedX(key);
            int cz = ChunkPos.getPackedZ(key);
            WorldChunk chunk = client.world.getChunkManager().getWorldChunk(cx, cz);
            if (chunk == null || chunk.isEmpty()) continue;

            List<TrackedBlock> found = scanChunkForBlocks(client.world, chunk);
            CHUNK_CACHE.put(key, found);
            scanned++;
        }
    }

    private static List<TrackedBlock> scanChunkForBlocks(ClientWorld world, WorldChunk chunk) {
        List<TrackedBlock> list = new ArrayList<>();
        int cx = chunk.getPos().x;
        int cz = chunk.getPos().z;
        int bottom = world.getBottomY();

        ChunkSection[] sections = chunk.getSectionArray();
        for (int sIdx = 0; sIdx < sections.length; sIdx++) {
            ChunkSection sec = sections[sIdx];
            if (sec == null || sec.isEmpty()) continue;
            int baseY = bottom + (sIdx << 4);

            for (int sy = 0; sy < 16; sy++) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        BlockState st = sec.getBlockState(x, sy, z);
                        if (st.isAir()) continue;
                        Block b = st.getBlock();
                        if (ACTIVE_BLOCKS.contains(b)) {
                            BlockPos pos = new BlockPos((cx << 4) + x, baseY + sy, (cz << 4) + z);
                            list.add(new TrackedBlock(pos, colorForBlock(b)));
                            if (list.size() >= 400) return list;
                        }
                    }
                }
            }
        }
        return list;
    }

    private static int colorForBlock(Block b) {
        String name = Registries.BLOCK.getId(b).getPath();
        if (name.contains("diamond")) return 0xDD38BDF8;
        if (name.contains("emerald")) return 0xDD34D399;
        if (name.contains("ancient_debris") || name.contains("netherite")) return 0xDDF43F5E;
        if (name.contains("gold")) return 0xDDFBBF24;
        if (name.contains("iron")) return 0xDDE2E8F0;
        if (name.contains("spawner")) return 0xDDEF4444;
        if (name.contains("beacon")) return 0xDD22D3EE;
        if (name.contains("end_portal") || name.contains("dragon")) return 0xDDA855F7;
        return 0xDD60A5FA;
    }

    private static int colorForStorage(BlockEntity be) {
        if (be instanceof ShulkerBoxBlockEntity) return 0xDDEC4899;
        if (be instanceof EnderChestBlockEntity) return 0xDDA855F7;
        if (be instanceof ChestBlockEntity) return 0xDDF59E0B;
        if (be instanceof BarrelBlockEntity) return 0xDDFB923C;
        if (be instanceof HopperBlockEntity || be instanceof DispenserBlockEntity || be instanceof FurnaceBlockEntity) {
            return 0xCC94A3B8;
        }
        return 0;
    }

    public static void renderHud(DrawContext ctx, float tickDelta) {
        if (!DominatorConfig.storageEspEnabled && !DominatorConfig.blockEspEnabled) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null || client.options.hudHidden) return;

        Camera camera = client.gameRenderer.getCamera();
        Vec3d camPos = camera.getCameraPos();
        INV_ROT.set(camera.getRotation()).conjugate();

        int winW = client.getWindow().getScaledWidth();
        int winH = client.getWindow().getScaledHeight();
        float centerX = winW * 0.5f;
        float centerY = winH * 0.5f;

        float fov = client.gameRenderer.getFov(camera, tickDelta, true);
        double tanHalfFov = Math.tan(Math.toRadians(fov * 0.5));
        double aspect = (double) winW / Math.max(1.0, (double) winH);

        // 1. Render Storage ESP
        if (DominatorConfig.storageEspEnabled) {
            double maxRangeSq = DominatorConfig.storageEspRange * DominatorConfig.storageEspRange;
            int pChunkX = client.player.getBlockX() >> 4;
            int pChunkZ = client.player.getBlockZ() >> 4;
            int cRad = Math.max(2, (int) Math.ceil(DominatorConfig.storageEspRange / 16.0));

            for (int dx = -cRad; dx <= cRad; dx++) {
                for (int dz = -cRad; dz <= cRad; dz++) {
                    WorldChunk chunk = client.world.getChunkManager().getWorldChunk(pChunkX + dx, pChunkZ + dz);
                    if (chunk == null) continue;

                    for (BlockEntity be : chunk.getBlockEntities().values()) {
                        int col = colorForStorage(be);
                        if (col == 0) continue;

                        BlockPos bp = be.getPos();
                        if (bp.getSquaredDistance(camPos) > maxRangeSq) continue;

                        renderBlockBoxAndTracer(ctx, bp, col, DominatorConfig.storageTracers,
                                camPos, tanHalfFov, aspect, winW, winH, centerX, centerY);
                    }
                }
            }
        }

        // 2. Render Custom Block ESP
        if (DominatorConfig.blockEspEnabled && !CHUNK_CACHE.isEmpty()) {
            double maxRangeSq = DominatorConfig.blockEspRange * DominatorConfig.blockEspRange;
            for (List<TrackedBlock> list : CHUNK_CACHE.values()) {
                for (int i = 0; i < list.size(); i++) {
                    TrackedBlock tb = list.get(i);
                    BlockPos bp = tb.pos;
                    if (bp.getSquaredDistance(camPos) > maxRangeSq) continue;

                    renderBlockBoxAndTracer(ctx, bp, tb.color, DominatorConfig.blockTracers,
                            camPos, tanHalfFov, aspect, winW, winH, centerX, centerY);
                }
            }
        }
    }

    private static void renderBlockBoxAndTracer(DrawContext ctx, BlockPos bp, int color, boolean tracer,
                                                Vec3d camPos, double tanHalfFov, double aspect,
                                                int winW, int winH, float centerX, float centerY) {
        double bx = bp.getX();
        double by = bp.getY();
        double bz = bp.getZ();

        // Project all 8 corners of the block
        boolean anyVisible = false;
        for (int c = 0; c < 8; c++) {
            double cx = bx + ((c == 1 || c == 2 || c == 5 || c == 6) ? 1.0 : 0.0);
            double cy = by + (c >= 4 ? 1.0 : 0.0);
            double cz = bz + ((c == 2 || c == 3 || c == 6 || c == 7) ? 1.0 : 0.0);

            TEMP_VEC.set((float) (cx - camPos.x), (float) (cy - camPos.y), (float) (cz - camPos.z));
            INV_ROT.transform(TEMP_VEC);

            if (TEMP_VEC.z >= -0.05f) {
                BOX_OK[c] = false;
                continue;
            }
            double depth = -TEMP_VEC.z;
            double ndcX = TEMP_VEC.x / (depth * tanHalfFov * aspect);
            double ndcY = TEMP_VEC.y / (depth * tanHalfFov);

            BOX_X[c] = (float) ((ndcX + 1.0) * 0.5 * winW);
            BOX_Y[c] = (float) ((1.0 - ndcY) * 0.5 * winH);
            BOX_OK[c] = true;
            if (ndcX >= -1.2 && ndcX <= 1.2 && ndcY >= -1.2 && ndcY <= 1.2) {
                anyVisible = true;
            }
        }

        if (anyVisible) {
            for (int[] edge : BOX_EDGES) {
                int a = edge[0];
                int b = edge[1];
                if (BOX_OK[a] && BOX_OK[b]) {
                    drawLine2D(ctx, BOX_X[a], BOX_Y[a], BOX_X[b], BOX_Y[b], color);
                }
            }
        }

        if (tracer) {
            TEMP_VEC.set((float) (bx + 0.5 - camPos.x), (float) (by + 0.5 - camPos.y), (float) (bz + 0.5 - camPos.z));
            INV_ROT.transform(TEMP_VEC);

            float tx, ty;
            if (TEMP_VEC.z < -0.05f) {
                double depth = -TEMP_VEC.z;
                double ndcX = TEMP_VEC.x / (depth * tanHalfFov * aspect);
                double ndcY = TEMP_VEC.y / (depth * tanHalfFov);
                tx = (float) ((ndcX + 1.0) * 0.5 * winW);
                ty = (float) ((1.0 - ndcY) * 0.5 * winH);
            } else {
                // Target is behind camera: point tracer toward the screen edge in that direction
                float angle = (float) Math.atan2(-TEMP_VEC.y, TEMP_VEC.x);
                float radius = Math.max(winW, winH);
                tx = centerX + (float) Math.cos(angle) * radius;
                ty = centerY + (float) Math.sin(angle) * radius;
            }

            int tracerCol = (color & 0x00FFFFFF) | 0x88000000;
            drawLine2D(ctx, centerX, centerY, tx, ty, tracerCol);
        }
    }

    private static void drawLine2D(DrawContext ctx, float x1, float y1, float x2, float y2, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5f) return;
        if (len > 2000.0f) {
            float scale = 2000.0f / len;
            x2 = x1 + dx * scale;
            y2 = y1 + dy * scale;
            dx = x2 - x1;
            dy = y2 - y1;
            len = 2000.0f;
        }

        float angle = (float) Math.atan2(dy, dx);
        var matrices = ctx.getMatrices();
        matrices.pushMatrix();
        matrices.translate(x1, y1);
        matrices.rotate(angle);
        ctx.fill(0, 0, (int) Math.ceil(len), 1, color);
        matrices.popMatrix();
    }
}
