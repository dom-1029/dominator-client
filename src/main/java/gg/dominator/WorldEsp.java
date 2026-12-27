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
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class WorldEsp {
    private static final class TrackedBlock {
        final BlockPos pos;
        final Block block;
        final int color;

        TrackedBlock(BlockPos pos, Block block, int color) {
            this.pos = pos;
            this.block = block;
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

    private static final int[][] BOX_FACES = {
        {0, 1, 2, 3}, // bottom
        {4, 5, 6, 7}, // top
        {0, 1, 5, 4}, // north
        {2, 3, 7, 6}, // south
        {1, 2, 6, 5}, // east
        {3, 0, 4, 7}  // west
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

        // Frequently re-queue nearby chunks so newly placed blocks appear fast
        if (tickCounter % 10 == 0) {
            for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
                for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                    long key = ChunkPos.toLong(pChunkX + dx, pChunkZ + dz);
                    if (!CHUNK_CACHE.containsKey(key) || (Math.abs(dx) <= 1 && Math.abs(dz) <= 1 && tickCounter % 20 == 0)) {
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
                            list.add(new TrackedBlock(pos, b, colorForBlock(b)));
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
        if (name.contains("diamond")) return 0xFF38BDF8;
        if (name.contains("emerald")) return 0xFF34D399;
        if (name.contains("ancient_debris") || name.contains("netherite")) return 0xFFF43F5E;
        if (name.contains("gold")) return 0xFFFBBF24;
        if (name.contains("iron")) return 0xFFE2E8F0;
        if (name.contains("spawner")) return 0xFFEF4444;
        if (name.contains("beacon")) return 0xFF22D3EE;
        if (name.contains("end_portal") || name.contains("dragon")) return 0xFFA855F7;
        return 0xFF60A5FA;
    }

    private static int colorForStorage(BlockEntity be) {
        if (be instanceof ShulkerBoxBlockEntity) return 0xFFEC4899;
        if (be instanceof EnderChestBlockEntity) return 0xFFA855F7;
        if (be instanceof ChestBlockEntity) return 0xFFF59E0B;
        if (be instanceof BarrelBlockEntity) return 0xFFFB923C;
        if (be instanceof HopperBlockEntity || be instanceof DispenserBlockEntity || be instanceof FurnaceBlockEntity) {
            return 0xFF94A3B8;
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
                        if (be.isRemoved()) continue;
                        int col = colorForStorage(be);
                        if (col == 0) continue;

                        BlockPos bp = be.getPos();
                        if (bp.getSquaredDistance(camPos) > maxRangeSq) continue;

                        BlockState state = client.world.getBlockState(bp);
                        if (state.isAir()) continue;

                        renderVoxelShapeAndTracer(ctx, client.world, bp, state, col, DominatorConfig.storageTracers,
                                camPos, tanHalfFov, aspect, winW, winH, centerX, centerY);
                    }
                }
            }
        }

        // 2. Render Custom Block ESP (with instant live validation so mined blocks vanish immediately)
        if (DominatorConfig.blockEspEnabled && !CHUNK_CACHE.isEmpty()) {
            double maxRangeSq = DominatorConfig.blockEspRange * DominatorConfig.blockEspRange;
            for (List<TrackedBlock> list : CHUNK_CACHE.values()) {
                Iterator<TrackedBlock> it = list.iterator();
                while (it.hasNext()) {
                    TrackedBlock tb = it.next();
                    BlockPos bp = tb.pos;

                    // Live check: if block was mined or changed, remove it instantly
                    BlockState liveState = client.world.getBlockState(bp);
                    if (liveState.getBlock() != tb.block) {
                        it.remove();
                        continue;
                    }

                    if (bp.getSquaredDistance(camPos) > maxRangeSq) continue;

                    renderVoxelShapeAndTracer(ctx, client.world, bp, liveState, tb.color, DominatorConfig.blockTracers,
                            camPos, tanHalfFov, aspect, winW, winH, centerX, centerY);
                }
            }
        }
    }

    private static void renderVoxelShapeAndTracer(DrawContext ctx, ClientWorld world, BlockPos bp, BlockState state,
                                                  int color, boolean tracer,
                                                  Vec3d camPos, double tanHalfFov, double aspect,
                                                  int winW, int winH, float centerX, float centerY) {
        VoxelShape shape = state.getOutlineShape(world, bp);
        List<Box> boxes = shape.isEmpty() ? List.of(new Box(0, 0, 0, 1, 1, 1)) : shape.getBoundingBoxes();

        int fillCol = (color & 0x00FFFFFF) | 0x48000000;    // ~28% translucent fill
        int outlineCol = (color & 0x00FFFFFF) | 0xDD000000; // ~86% crisp edge outline

        double bx = bp.getX();
        double by = bp.getY();
        double bz = bp.getZ();

        for (int bIdx = 0; bIdx < boxes.size(); bIdx++) {
            Box box = boxes.get(bIdx);
            double minX = bx + box.minX;
            double minY = by + box.minY;
            double minZ = bz + box.minZ;
            double maxX = bx + box.maxX;
            double maxY = by + box.maxY;
            double maxZ = bz + box.maxZ;

            boolean anyVisible = false;
            for (int c = 0; c < 8; c++) {
                double cx = (c == 1 || c == 2 || c == 5 || c == 6) ? maxX : minX;
                double cy = (c >= 4) ? maxY : minY;
                double cz = (c == 2 || c == 3 || c == 6 || c == 7) ? maxZ : minZ;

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
                if (ndcX >= -1.25 && ndcX <= 1.25 && ndcY >= -1.25 && ndcY <= 1.25) {
                    anyVisible = true;
                }
            }

            if (!anyVisible) continue;

            // Fill all 6 faces of this sub-box
            for (int[] face : BOX_FACES) {
                int i0 = face[0], i1 = face[1], i2 = face[2], i3 = face[3];
                if (BOX_OK[i0] && BOX_OK[i1] && BOX_OK[i2] && BOX_OK[i3]) {
                    fillQuad2D(ctx,
                            BOX_X[i0], BOX_Y[i0],
                            BOX_X[i1], BOX_Y[i1],
                            BOX_X[i2], BOX_Y[i2],
                            BOX_X[i3], BOX_Y[i3],
                            fillCol);
                }
            }

            // Draw crisp edges over the filled faces
            for (int[] edge : BOX_EDGES) {
                int a = edge[0];
                int b = edge[1];
                if (BOX_OK[a] && BOX_OK[b]) {
                    drawLine2D(ctx, BOX_X[a], BOX_Y[a], BOX_X[b], BOX_Y[b], outlineCol);
                }
            }
        }

        if (tracer) {
            Box centerBox = boxes.get(0);
            double txWorld = bx + (centerBox.minX + centerBox.maxX) * 0.5;
            double tyWorld = by + (centerBox.minY + centerBox.maxY) * 0.5;
            double tzWorld = bz + (centerBox.minZ + centerBox.maxZ) * 0.5;

            TEMP_VEC.set((float) (txWorld - camPos.x), (float) (tyWorld - camPos.y), (float) (tzWorld - camPos.z));
            INV_ROT.transform(TEMP_VEC);

            float tx, ty;
            if (TEMP_VEC.z < -0.05f) {
                double depth = -TEMP_VEC.z;
                double ndcX = TEMP_VEC.x / (depth * tanHalfFov * aspect);
                double ndcY = TEMP_VEC.y / (depth * tanHalfFov);
                tx = (float) ((ndcX + 1.0) * 0.5 * winW);
                ty = (float) ((1.0 - ndcY) * 0.5 * winH);
            } else {
                float angle = (float) Math.atan2(-TEMP_VEC.y, TEMP_VEC.x);
                float radius = Math.max(winW, winH);
                tx = centerX + (float) Math.cos(angle) * radius;
                ty = centerY + (float) Math.sin(angle) * radius;
            }

            int tracerCol = (color & 0x00FFFFFF) | 0x88000000;
            drawLine2D(ctx, centerX, centerY, tx, ty, tracerCol);
        }
    }

    private static void fillQuad2D(DrawContext ctx,
                                   float x0, float y0, float x1, float y1,
                                   float x2, float y2, float x3, float y3,
                                   int color) {
        fillTriangle2D(ctx, x0, y0, x1, y1, x2, y2, color);
        fillTriangle2D(ctx, x0, y0, x2, y2, x3, y3, color);
    }

    private static void fillTriangle2D(DrawContext ctx,
                                       float ax, float ay, float bx, float by, float cx, float cy,
                                       int color) {
        // Sort vertices by Y ascending (ay <= by <= cy)
        if (ay > by) { float tx = ax, ty = ay; ax = bx; ay = by; bx = tx; by = ty; }
        if (by > cy) { float tx = bx, ty = by; bx = cx; by = cy; cx = tx; cy = ty; }
        if (ay > by) { float tx = ax, ty = ay; ax = bx; ay = by; bx = tx; by = ty; }

        int minY = (int) Math.ceil(ay);
        int maxY = (int) Math.floor(cy);
        if (maxY < minY) return;

        // Clamp scanline range to avoid off-screen overdraw
        if (maxY - minY > 800) return;

        float totalH = cy - ay;
        if (totalH < 0.001f) return;

        for (int y = minY; y <= maxY; y++) {
            float py = y + 0.5f;
            float xStart = ax + (cx - ax) * ((py - ay) / totalH);
            float xEnd;
            if (py < by) {
                float segH = by - ay;
                xEnd = segH < 0.001f ? bx : ax + (bx - ax) * ((py - ay) / segH);
            } else {
                float segH = cy - by;
                xEnd = segH < 0.001f ? bx : bx + (cx - bx) * ((py - by) / segH);
            }
            if (xStart > xEnd) { float tmp = xStart; xStart = xEnd; xEnd = tmp; }
            int ix1 = (int) Math.round(xStart);
            int ix2 = (int) Math.round(xEnd);
            if (ix2 > ix1) {
                ctx.fill(ix1, y, ix2, y + 1, color);
            }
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
