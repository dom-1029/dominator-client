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

    private static final float NEAR_PLANE = 0.1f;

    private static final Map<Long, List<TrackedBlock>> CHUNK_CACHE = new HashMap<>();
    private static final Set<Long> DIRTY_CHUNKS = new HashSet<>();
    private static final Set<Block> ACTIVE_BLOCKS = new HashSet<>();
    private static String lastBlockSig = "";
    private static int tickCounter = 0;

    private static final Vector3f TEMP_VEC = new Vector3f();
    private static final Quaternionf INV_ROT = new Quaternionf();

    // Camera-space 3D corners of the current sub-box
    private static final float[] CAM_X = new float[8];
    private static final float[] CAM_Y = new float[8];
    private static final float[] CAM_Z = new float[8];

    // Reusable buffers for near-plane polygon clipping (max 8 vertices after clipping a quad)
    private static final float[] POLY_IN_X = new float[8];
    private static final float[] POLY_IN_Y = new float[8];
    private static final float[] POLY_IN_Z = new float[8];
    private static final float[] POLY_OUT_X = new float[8];
    private static final float[] POLY_OUT_Y = new float[8];
    private static final float[] POLY_OUT_Z = new float[8];
    private static final float[] SCR_X = new float[8];
    private static final float[] SCR_Y = new float[8];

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

        // 2. Render Custom Block ESP
        if (DominatorConfig.blockEspEnabled && !CHUNK_CACHE.isEmpty()) {
            double maxRangeSq = DominatorConfig.blockEspRange * DominatorConfig.blockEspRange;
            for (List<TrackedBlock> list : CHUNK_CACHE.values()) {
                Iterator<TrackedBlock> it = list.iterator();
                while (it.hasNext()) {
                    TrackedBlock tb = it.next();
                    BlockPos bp = tb.pos;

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

        int fillCol = (color & 0x00FFFFFF) | 0x48000000;
        int outlineCol = (color & 0x00FFFFFF) | 0xDD000000;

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

            boolean anyInFront = false;
            for (int c = 0; c < 8; c++) {
                double cx = (c == 1 || c == 2 || c == 5 || c == 6) ? maxX : minX;
                double cy = (c >= 4) ? maxY : minY;
                double cz = (c == 2 || c == 3 || c == 6 || c == 7) ? maxZ : minZ;

                TEMP_VEC.set((float) (cx - camPos.x), (float) (cy - camPos.y), (float) (cz - camPos.z));
                INV_ROT.transform(TEMP_VEC);

                CAM_X[c] = TEMP_VEC.x;
                CAM_Y[c] = TEMP_VEC.y;
                CAM_Z[c] = TEMP_VEC.z;
                if (TEMP_VEC.z < -NEAR_PLANE) {
                    anyInFront = true;
                }
            }

            // Entire sub-box is behind the near plane
            if (!anyInFront) continue;

            // Clip and fill each of the 6 faces against z <= -NEAR_PLANE
            for (int[] face : BOX_FACES) {
                for (int i = 0; i < 4; i++) {
                    int idx = face[i];
                    POLY_IN_X[i] = CAM_X[idx];
                    POLY_IN_Y[i] = CAM_Y[idx];
                    POLY_IN_Z[i] = CAM_Z[idx];
                }

                int polyCount = clipPolygonNearPlane(4);
                if (polyCount < 3) continue;

                float minScrX = Float.POSITIVE_INFINITY, maxScrX = Float.NEGATIVE_INFINITY;
                float minScrY = Float.POSITIVE_INFINITY, maxScrY = Float.NEGATIVE_INFINITY;

                for (int i = 0; i < polyCount; i++) {
                    double depth = -POLY_OUT_Z[i];
                    double ndcX = POLY_OUT_X[i] / (depth * tanHalfFov * aspect);
                    double ndcY = POLY_OUT_Y[i] / (depth * tanHalfFov);
                    float sx = (float) ((ndcX + 1.0) * 0.5 * winW);
                    float sy = (float) ((1.0 - ndcY) * 0.5 * winH);
                    SCR_X[i] = sx;
                    SCR_Y[i] = sy;
                    if (sx < minScrX) minScrX = sx;
                    if (sx > maxScrX) maxScrX = sx;
                    if (sy < minScrY) minScrY = sy;
                    if (sy > maxScrY) maxScrY = sy;
                }

                // Skip faces completely outside the screen bounds
                if (maxScrX < 0 || minScrX > winW || maxScrY < 0 || minScrY > winH) continue;

                // Triangulate clipped convex polygon as a fan from vertex 0
                for (int i = 1; i < polyCount - 1; i++) {
                    fillTriangle2D(ctx,
                            SCR_X[0], SCR_Y[0],
                            SCR_X[i], SCR_Y[i],
                            SCR_X[i + 1], SCR_Y[i + 1],
                            fillCol, winW, winH);
                }
            }

            // Clip each of the 12 edges against z <= -NEAR_PLANE before projecting
            for (int[] edge : BOX_EDGES) {
                int a = edge[0];
                int b = edge[1];
                float x0 = CAM_X[a], y0 = CAM_Y[a], z0 = CAM_Z[a];
                float x1 = CAM_X[b], y1 = CAM_Y[b], z1 = CAM_Z[b];

                boolean in0 = z0 <= -NEAR_PLANE;
                boolean in1 = z1 <= -NEAR_PLANE;
                if (!in0 && !in1) continue;

                if (!in0) {
                    float t = (-NEAR_PLANE - z0) / (z1 - z0);
                    x0 = x0 + t * (x1 - x0);
                    y0 = y0 + t * (y1 - y0);
                    z0 = -NEAR_PLANE;
                } else if (!in1) {
                    float t = (-NEAR_PLANE - z1) / (z0 - z1);
                    x1 = x1 + t * (x0 - x1);
                    y1 = y1 + t * (y0 - y1);
                    z1 = -NEAR_PLANE;
                }

                float sx0 = (float) (((x0 / (-z0 * tanHalfFov * aspect)) + 1.0) * 0.5 * winW);
                float sy0 = (float) ((1.0 - (y0 / (-z0 * tanHalfFov))) * 0.5 * winH);
                float sx1 = (float) (((x1 / (-z1 * tanHalfFov * aspect)) + 1.0) * 0.5 * winW);
                float sy1 = (float) ((1.0 - (y1 / (-z1 * tanHalfFov))) * 0.5 * winH);

                drawLine2DClipped(ctx, sx0, sy0, sx1, sy1, outlineCol, winW, winH);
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
            if (TEMP_VEC.z < -NEAR_PLANE) {
                double depth = -TEMP_VEC.z;
                double ndcX = TEMP_VEC.x / (depth * tanHalfFov * aspect);
                double ndcY = TEMP_VEC.y / (depth * tanHalfFov);
                tx = (float) ((ndcX + 1.0) * 0.5 * winW);
                ty = (float) ((1.0 - ndcY) * 0.5 * winH);
            } else {
                // Smoothly project points at or behind the camera onto a large screen-space circle
                // with matching screen-Y orientation (positive camera Y = up = negative screen Y)
                float len2D = (float) Math.hypot(TEMP_VEC.x, TEMP_VEC.y);
                float radius = Math.max(winW, winH) * 1.5f;
                if (len2D > 1e-4f) {
                    tx = centerX + (TEMP_VEC.x / len2D) * radius;
                    ty = centerY - (TEMP_VEC.y / len2D) * radius;
                } else {
                    tx = centerX;
                    ty = centerY + radius;
                }
            }

            int tracerCol = (color & 0x00FFFFFF) | 0x88000000;
            drawLine2DClipped(ctx, centerX, centerY, tx, ty, tracerCol, winW, winH);
        }
    }

    /**
     * Sutherland-Hodgman clip of POLY_IN (length n) against z <= -NEAR_PLANE into POLY_OUT.
     */
    private static int clipPolygonNearPlane(int n) {
        int outCount = 0;
        for (int i = 0; i < n; i++) {
            int prev = (i + n - 1) % n;
            float x0 = POLY_IN_X[prev], y0 = POLY_IN_Y[prev], z0 = POLY_IN_Z[prev];
            float x1 = POLY_IN_X[i],    y1 = POLY_IN_Y[i],    z1 = POLY_IN_Z[i];

            boolean in0 = z0 <= -NEAR_PLANE;
            boolean in1 = z1 <= -NEAR_PLANE;

            if (in0 && in1) {
                POLY_OUT_X[outCount] = x1;
                POLY_OUT_Y[outCount] = y1;
                POLY_OUT_Z[outCount] = z1;
                outCount++;
            } else if (in0) {
                float t = (-NEAR_PLANE - z0) / (z1 - z0);
                POLY_OUT_X[outCount] = x0 + t * (x1 - x0);
                POLY_OUT_Y[outCount] = y0 + t * (y1 - y0);
                POLY_OUT_Z[outCount] = -NEAR_PLANE;
                outCount++;
            } else if (in1) {
                float t = (-NEAR_PLANE - z0) / (z1 - z0);
                POLY_OUT_X[outCount] = x0 + t * (x1 - x0);
                POLY_OUT_Y[outCount] = y0 + t * (y1 - y0);
                POLY_OUT_Z[outCount] = -NEAR_PLANE;
                outCount++;

                POLY_OUT_X[outCount] = x1;
                POLY_OUT_Y[outCount] = y1;
                POLY_OUT_Z[outCount] = z1;
                outCount++;
            }
        }
        return outCount;
    }

    private static void fillTriangle2D(DrawContext ctx,
                                       float ax, float ay, float bx, float by, float cx, float cy,
                                       int color, int winW, int winH) {
        if (ay > by) { float tx = ax, ty = ay; ax = bx; ay = by; bx = tx; by = ty; }
        if (by > cy) { float tx = bx, ty = by; bx = cx; by = cy; cx = tx; cy = ty; }
        if (ay > by) { float tx = ax, ty = ay; ax = bx; ay = by; bx = tx; by = ty; }

        int minY = Math.max(0, (int) Math.ceil(ay));
        int maxY = Math.min(winH - 1, (int) Math.floor(cy));
        if (maxY < minY) return;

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
            int ix1 = Math.max(0, (int) Math.round(xStart));
            int ix2 = Math.min(winW, (int) Math.round(xEnd));
            if (ix2 > ix1) {
                ctx.fill(ix1, y, ix2, y + 1, color);
            }
        }
    }

    private static int outCode(float x, float y, int winW, int winH) {
        int code = 0;
        if (x < 0) code |= 1;
        else if (x > winW) code |= 2;
        if (y < 0) code |= 4;
        else if (y > winH) code |= 8;
        return code;
    }

    private static void drawLine2DClipped(DrawContext ctx, float x0, float y0, float x1, float y1,
                                          int color, int winW, int winH) {
        if (!Float.isFinite(x0) || !Float.isFinite(y0) || !Float.isFinite(x1) || !Float.isFinite(y1)) return;

        int code0 = outCode(x0, y0, winW, winH);
        int code1 = outCode(x1, y1, winW, winH);

        while (true) {
            if ((code0 | code1) == 0) {
                break;
            } else if ((code0 & code1) != 0) {
                return;
            } else {
                int out = code0 != 0 ? code0 : code1;
                float x = 0, y = 0;

                if ((out & 8) != 0) {
                    x = x0 + (x1 - x0) * (winH - y0) / (y1 - y0);
                    y = winH;
                } else if ((out & 4) != 0) {
                    x = x0 + (x1 - x0) * (0 - y0) / (y1 - y0);
                    y = 0;
                } else if ((out & 2) != 0) {
                    y = y0 + (y1 - y0) * (winW - x0) / (x1 - x0);
                    x = winW;
                } else if ((out & 1) != 0) {
                    y = y0 + (y1 - y0) * (0 - x0) / (x1 - x0);
                    x = 0;
                }

                if (out == code0) {
                    x0 = x;
                    y0 = y;
                    code0 = outCode(x0, y0, winW, winH);
                } else {
                    x1 = x;
                    y1 = y;
                    code1 = outCode(x1, y1, winW, winH);
                }
            }
        }

        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.hypot(dx, dy);
        if (len < 0.5f) return;

        float angle = (float) Math.atan2(dy, dx);
        var matrices = ctx.getMatrices();
        matrices.pushMatrix();
        matrices.translate(x0, y0);
        matrices.rotate(angle);
        ctx.fill(0, 0, (int) Math.ceil(len), 1, color);
        matrices.popMatrix();
    }
}
