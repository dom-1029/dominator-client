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
        double minX, minY, minZ, maxX, maxY, maxZ;
        boolean boundsReady;

        TrackedBlock(BlockPos pos, Block block, int color) {
            this.pos = pos;
            this.block = block;
            this.color = color;
        }
    }

    // Safe near-plane distance prevents extreme 1/z coordinate blow-up on peripheral boxes
    private static final float NEAR_PLANE = 0.45f;
    private static final float MAX_PROJ_COORD = 6000.0f;

    private static final Map<Long, List<TrackedBlock>> CHUNK_CACHE = new HashMap<>();
    private static final Set<Long> DIRTY_CHUNKS = new HashSet<>();
    private static final Set<Block> ACTIVE_BLOCKS = new HashSet<>();
    private static final List<TrackedBlock> STORAGE_CACHE = new ArrayList<>();
    private static String lastBlockSig = "";
    private static int tickCounter = 0;

    private static final Vector3f TEMP_VEC = new Vector3f();
    private static final Vector3f CAM_FWD = new Vector3f();
    private static final Quaternionf INV_ROT = new Quaternionf();

    private static final float[] CAM_X = new float[8];
    private static final float[] CAM_Y = new float[8];
    private static final float[] CAM_Z = new float[8];

    private static final float[] POLY_IN_X = new float[8];
    private static final float[] POLY_IN_Y = new float[8];
    private static final float[] POLY_IN_Z = new float[8];
    private static final float[] POLY_OUT_X = new float[8];
    private static final float[] POLY_OUT_Y = new float[8];
    private static final float[] POLY_OUT_Z = new float[8];
    private static final float[] SCR_X = new float[8];
    private static final float[] SCR_Y = new float[8];

    private static final int[][] BOX_EDGES = {
        {0, 1}, {1, 2}, {2, 3}, {3, 0},
        {4, 5}, {5, 6}, {6, 7}, {7, 4},
        {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };

    private static final int[][] BOX_FACES = {
        {0, 1, 2, 3},
        {4, 5, 6, 7},
        {0, 1, 5, 4},
        {2, 3, 7, 6},
        {1, 2, 6, 5},
        {3, 0, 4, 7}
    };

    private WorldEsp() {}

    public static void markAllDirty() {
        CHUNK_CACHE.clear();
        DIRTY_CHUNKS.clear();
        STORAGE_CACHE.clear();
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
            STORAGE_CACHE.clear();
            return;
        }

        tickCounter++;
        int pChunkX = client.player.getBlockX() >> 4;
        int pChunkZ = client.player.getBlockZ() >> 4;

        if (DominatorConfig.storageEspEnabled) {
            if (tickCounter % 10 == 0 || STORAGE_CACHE.isEmpty()) {
                STORAGE_CACHE.clear();
                double maxRangeSq = DominatorConfig.storageEspRange * DominatorConfig.storageEspRange;
                int cRad = Math.max(2, (int) Math.ceil(DominatorConfig.storageEspRange / 16.0));
                Vec3d pPos = client.player.getEntityPos();

                for (int dx = -cRad; dx <= cRad; dx++) {
                    for (int dz = -cRad; dz <= cRad; dz++) {
                        WorldChunk chunk = client.world.getChunkManager().getWorldChunk(pChunkX + dx, pChunkZ + dz);
                        if (chunk == null) continue;

                        for (BlockEntity be : chunk.getBlockEntities().values()) {
                            if (be.isRemoved()) continue;
                            int col = colorForStorage(be);
                            if (col == 0) continue;

                            BlockPos bp = be.getPos();
                            if (bp.getSquaredDistance(pPos) > maxRangeSq) continue;

                            BlockState state = client.world.getBlockState(bp);
                            if (state.isAir()) continue;

                            TrackedBlock tb = new TrackedBlock(bp, state.getBlock(), col);
                            cacheBounds(client.world, tb, state);
                            STORAGE_CACHE.add(tb);
                            if (STORAGE_CACHE.size() >= 600) break;
                        }
                        if (STORAGE_CACHE.size() >= 600) break;
                    }
                    if (STORAGE_CACHE.size() >= 600) break;
                }
            }
        } else if (!STORAGE_CACHE.isEmpty()) {
            STORAGE_CACHE.clear();
        }

        if (!DominatorConfig.blockEspEnabled) return;

        syncActiveBlocks();
        if (ACTIVE_BLOCKS.isEmpty()) {
            CHUNK_CACHE.clear();
            return;
        }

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

    private static void cacheBounds(ClientWorld world, TrackedBlock tb, BlockState state) {
        VoxelShape shape = state.getOutlineShape(world, tb.pos);
        Box b = shape.isEmpty() ? new Box(0, 0, 0, 1, 1, 1) : shape.getBoundingBox();
        tb.minX = tb.pos.getX() + b.minX;
        tb.minY = tb.pos.getY() + b.minY;
        tb.minZ = tb.pos.getZ() + b.minZ;
        tb.maxX = tb.pos.getX() + b.maxX;
        tb.maxY = tb.pos.getY() + b.maxY;
        tb.maxZ = tb.pos.getZ() + b.maxZ;
        tb.boundsReady = true;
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
                            TrackedBlock tb = new TrackedBlock(pos, b, colorForBlock(b));
                            cacheBounds(world, tb, st);
                            list.add(tb);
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

    private static int alphaFromFrac(double frac) {
        int a = (int) Math.round(Math.max(0.0, Math.min(1.0, frac)) * 255.0);
        return a << 24;
    }

    public static void renderHud(DrawContext ctx, float tickDelta) {
        if (!DominatorConfig.storageEspEnabled && !DominatorConfig.blockEspEnabled) return;
        if (STORAGE_CACHE.isEmpty() && CHUNK_CACHE.isEmpty()) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null || client.options.hudHidden) return;

        Camera camera = client.gameRenderer.getCamera();
        Vec3d camPos = camera.getCameraPos();
        INV_ROT.set(camera.getRotation()).conjugate();
        CAM_FWD.set(0.0f, 0.0f, -1.0f);
        camera.getRotation().transform(CAM_FWD);

        int winW = client.getWindow().getScaledWidth();
        int winH = client.getWindow().getScaledHeight();
        if (winW <= 0 || winH <= 0) return;

        float centerX = winW * 0.5f;
        float centerY = winH * 0.5f;

        float fov = client.gameRenderer.getFov(camera, tickDelta, true);
        double tanHalfFovY = Math.tan(Math.toRadians(fov * 0.5));
        double tanHalfFovX = tanHalfFovY * ((double) winW / (double) winH);

        if (DominatorConfig.storageEspEnabled && !STORAGE_CACHE.isEmpty()) {
            int fillAlpha = alphaFromFrac(DominatorConfig.storageFillOpacity);
            int outlineAlpha = alphaFromFrac(DominatorConfig.storageOutlineOpacity);
            boolean drawTracers = DominatorConfig.storageTracers;

            if (fillAlpha != 0 || outlineAlpha != 0 || drawTracers) {
                double maxRangeSq = DominatorConfig.storageEspRange * DominatorConfig.storageEspRange;
                Iterator<TrackedBlock> it = STORAGE_CACHE.iterator();
                while (it.hasNext()) {
                    TrackedBlock tb = it.next();
                    BlockState liveState = client.world.getBlockState(tb.pos);
                    if (liveState.getBlock() != tb.block) {
                        it.remove();
                        continue;
                    }
                    if (tb.pos.getSquaredDistance(camPos) > maxRangeSq) continue;
                    if (!tb.boundsReady) cacheBounds(client.world, tb, liveState);

                    renderBoxAndTracer(ctx, tb, fillAlpha, outlineAlpha, drawTracers,
                            camPos, tanHalfFovX, tanHalfFovY, winW, winH, centerX, centerY);
                }
            }
        }

        if (DominatorConfig.blockEspEnabled && !CHUNK_CACHE.isEmpty()) {
            int fillAlpha = alphaFromFrac(DominatorConfig.blockFillOpacity);
            int outlineAlpha = alphaFromFrac(DominatorConfig.blockOutlineOpacity);
            boolean drawTracers = DominatorConfig.blockTracers;

            if (fillAlpha != 0 || outlineAlpha != 0 || drawTracers) {
                double maxRangeSq = DominatorConfig.blockEspRange * DominatorConfig.blockEspRange;
                for (List<TrackedBlock> list : CHUNK_CACHE.values()) {
                    if (list.isEmpty()) continue;
                    Iterator<TrackedBlock> it = list.iterator();
                    while (it.hasNext()) {
                        TrackedBlock tb = it.next();
                        BlockState liveState = client.world.getBlockState(tb.pos);
                        if (liveState.getBlock() != tb.block) {
                            it.remove();
                            continue;
                        }
                        if (tb.pos.getSquaredDistance(camPos) > maxRangeSq) continue;
                        if (!tb.boundsReady) cacheBounds(client.world, tb, liveState);

                        renderBoxAndTracer(ctx, tb, fillAlpha, outlineAlpha, drawTracers,
                                camPos, tanHalfFovX, tanHalfFovY, winW, winH, centerX, centerY);
                    }
                }
            }
        }
    }

    private static void renderBoxAndTracer(DrawContext ctx, TrackedBlock tb,
                                           int fillAlpha, int outlineAlpha, boolean tracer,
                                           Vec3d camPos, double tanHalfFovX, double tanHalfFovY,
                                           int winW, int winH, float centerX, float centerY) {
        double relMinX = tb.minX - camPos.x;
        double relMinY = tb.minY - camPos.y;
        double relMinZ = tb.minZ - camPos.z;
        double relMaxX = tb.maxX - camPos.x;
        double relMaxY = tb.maxY - camPos.y;
        double relMaxZ = tb.maxZ - camPos.z;

        double midX = (relMinX + relMaxX) * 0.5;
        double midY = (relMinY + relMaxY) * 0.5;
        double midZ = (relMinZ + relMaxZ) * 0.5;

        int rgb = tb.color & 0x00FFFFFF;
        double forwardDot = midX * CAM_FWD.x + midY * CAM_FWD.y + midZ * CAM_FWD.z;

        if ((fillAlpha != 0 || outlineAlpha != 0) && forwardDot > 0.25) {
            boolean anyInFront = false;
            for (int c = 0; c < 8; c++) {
                double cx = (c == 1 || c == 2 || c == 5 || c == 6) ? relMaxX : relMinX;
                double cy = (c >= 4) ? relMaxY : relMinY;
                double cz = (c == 2 || c == 3 || c == 6 || c == 7) ? relMaxZ : relMinZ;

                TEMP_VEC.set((float) cx, (float) cy, (float) cz);
                INV_ROT.transform(TEMP_VEC);

                CAM_X[c] = TEMP_VEC.x;
                CAM_Y[c] = TEMP_VEC.y;
                CAM_Z[c] = TEMP_VEC.z;
                if (TEMP_VEC.z < -NEAR_PLANE) {
                    anyInFront = true;
                }
            }

            if (anyInFront) {
                if (fillAlpha != 0) {
                    int fillCol = rgb | fillAlpha;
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
                        boolean validPoly = true;

                        for (int i = 0; i < polyCount; i++) {
                            double depth = -POLY_OUT_Z[i];
                            float sx = (float) (((POLY_OUT_X[i] / (depth * tanHalfFovX)) + 1.0) * 0.5 * winW);
                            float sy = (float) ((1.0 - (POLY_OUT_Y[i] / (depth * tanHalfFovY))) * 0.5 * winH);
                            if (Math.abs(sx) > MAX_PROJ_COORD || Math.abs(sy) > MAX_PROJ_COORD) {
                                validPoly = false;
                                break;
                            }
                            SCR_X[i] = sx;
                            SCR_Y[i] = sy;
                            if (sx < minScrX) minScrX = sx;
                            if (sx > maxScrX) maxScrX = sx;
                            if (sy < minScrY) minScrY = sy;
                            if (sy > maxScrY) maxScrY = sy;
                        }

                        if (!validPoly || maxScrX < 0 || minScrX > winW || maxScrY < 0 || minScrY > winH) continue;

                        for (int i = 1; i < polyCount - 1; i++) {
                            fillTriangle2D(ctx,
                                    SCR_X[0], SCR_Y[0],
                                    SCR_X[i], SCR_Y[i],
                                    SCR_X[i + 1], SCR_Y[i + 1],
                                    fillCol, winW, winH);
                        }
                    }
                }

                if (outlineAlpha != 0) {
                    int outlineCol = rgb | outlineAlpha;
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
                            x0 += t * (x1 - x0);
                            y0 += t * (y1 - y0);
                            z0 = -NEAR_PLANE;
                        } else if (!in1) {
                            float t = (-NEAR_PLANE - z1) / (z0 - z1);
                            x1 += t * (x0 - x1);
                            y1 += t * (y0 - y1);
                            z1 = -NEAR_PLANE;
                        }

                        float sx0 = (float) (((x0 / (-z0 * tanHalfFovX)) + 1.0) * 0.5 * winW);
                        float sy0 = (float) ((1.0 - (y0 / (-z0 * tanHalfFovY))) * 0.5 * winH);
                        float sx1 = (float) (((x1 / (-z1 * tanHalfFovX)) + 1.0) * 0.5 * winW);
                        float sy1 = (float) ((1.0 - (y1 / (-z1 * tanHalfFovY))) * 0.5 * winH);

                        if (Math.abs(sx0) > MAX_PROJ_COORD || Math.abs(sy0) > MAX_PROJ_COORD
                                || Math.abs(sx1) > MAX_PROJ_COORD || Math.abs(sy1) > MAX_PROJ_COORD) {
                            continue;
                        }

                        drawLine2DClipped(ctx, sx0, sy0, sx1, sy1, outlineCol, winW, winH);
                    }
                }
            }
        }

        if (tracer) {
            TEMP_VEC.set((float) midX, (float) midY, (float) midZ);
            INV_ROT.transform(TEMP_VEC);

            if (TEMP_VEC.z < -NEAR_PLANE) {
                double depth = -TEMP_VEC.z;
                float tx = (float) (((TEMP_VEC.x / (depth * tanHalfFovX)) + 1.0) * 0.5 * winW);
                float ty = (float) ((1.0 - (TEMP_VEC.y / (depth * tanHalfFovY))) * 0.5 * winH);

                if (Math.abs(tx) <= MAX_PROJ_COORD && Math.abs(ty) <= MAX_PROJ_COORD) {
                    int tracerAlpha = outlineAlpha != 0 ? outlineAlpha : 0x88000000;
                    drawLine2DClipped(ctx, centerX, centerY, tx, ty, rgb | tracerAlpha, winW, winH);
                }
            }
        }
    }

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
        int clipSteps = 0;

        while (true) {
            if ((code0 | code1) == 0) {
                break;
            } else if ((code0 & code1) != 0 || ++clipSteps > 8) {
                return;
            } else {
                int out = code0 != 0 ? code0 : code1;
                float x = 0, y = 0;

                if ((out & 8) != 0) {
                    if (Math.abs(y1 - y0) < 1e-4f) return;
                    x = x0 + (x1 - x0) * (winH - y0) / (y1 - y0);
                    y = winH;
                } else if ((out & 4) != 0) {
                    if (Math.abs(y1 - y0) < 1e-4f) return;
                    x = x0 + (x1 - x0) * (0 - y0) / (y1 - y0);
                    y = 0;
                } else if ((out & 2) != 0) {
                    if (Math.abs(x1 - x0) < 1e-4f) return;
                    y = y0 + (y1 - y0) * (winW - x0) / (x1 - x0);
                    x = winW;
                } else if ((out & 1) != 0) {
                    if (Math.abs(x1 - x0) < 1e-4f) return;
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

        int ix0 = Math.max(0, Math.min(winW - 1, Math.round(x0)));
        int iy0 = Math.max(0, Math.min(winH - 1, Math.round(y0)));
        int ix1 = Math.max(0, Math.min(winW - 1, Math.round(x1)));
        int iy1 = Math.max(0, Math.min(winH - 1, Math.round(y1)));

        int dx = Math.abs(ix1 - ix0);
        int dy = Math.abs(iy1 - iy0);
        if (dx == 0 && dy == 0) return;

        if (dy == 0) {
            ctx.fill(Math.min(ix0, ix1), iy0, Math.max(ix0, ix1) + 1, iy0 + 1, color);
            return;
        }
        if (dx == 0) {
            ctx.fill(ix0, Math.min(iy0, iy1), ix0 + 1, Math.max(iy0, iy1) + 1, color);
            return;
        }

        int sx = ix0 < ix1 ? 1 : -1;
        int sy = iy0 < iy1 ? 1 : -1;
        int err = dx - dy;
        int maxSteps = dx + dy + 2;

        if (dx >= dy) {
            int runStartX = ix0;
            int runY = iy0;
            while (maxSteps-- > 0) {
                if (ix0 == ix1 && iy0 == iy1) {
                    ctx.fill(Math.min(runStartX, ix0), runY, Math.max(runStartX, ix0) + 1, runY + 1, color);
                    break;
                }
                int e2 = err << 1;
                int nextX = ix0;
                int nextY = iy0;
                if (e2 > -dy) {
                    err -= dy;
                    nextX += sx;
                }
                if (e2 < dx) {
                    err += dx;
                    nextY += sy;
                }
                if (nextY != runY) {
                    ctx.fill(Math.min(runStartX, ix0), runY, Math.max(runStartX, ix0) + 1, runY + 1, color);
                    runStartX = nextX;
                    runY = nextY;
                }
                ix0 = nextX;
                iy0 = nextY;
            }
        } else {
            int runX = ix0;
            int runStartY = iy0;
            while (maxSteps-- > 0) {
                if (ix0 == ix1 && iy0 == iy1) {
                    ctx.fill(runX, Math.min(runStartY, iy0), runX + 1, Math.max(runStartY, iy0) + 1, color);
                    break;
                }
                int e2 = err << 1;
                int nextX = ix0;
                int nextY = iy0;
                if (e2 > -dy) {
                    err -= dy;
                    nextX += sx;
                }
                if (e2 < dx) {
                    err += dx;
                    nextY += sy;
                }
                if (nextX != runX) {
                    ctx.fill(runX, Math.min(runStartY, iy0), runX + 1, Math.max(runStartY, iy0) + 1, color);
                    runX = nextX;
                    runStartY = nextY;
                }
                ix0 = nextX;
                iy0 = nextY;
            }
        }
    }
}
