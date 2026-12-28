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
        // Flat array of world-space line segments: [x1, y1, z1, x2, y2, z2, ...]
        float[] edges;
        boolean ready;

        TrackedBlock(BlockPos pos, Block block, int color) {
            this.pos = pos;
            this.block = block;
            this.color = color;
        }
    }

    private static final Map<Long, List<TrackedBlock>> CHUNK_CACHE = new HashMap<>();
    private static final Set<Long> DIRTY_CHUNKS = new HashSet<>();
    private static final Set<Block> ACTIVE_BLOCKS = new HashSet<>();
    private static final List<TrackedBlock> STORAGE_CACHE = new ArrayList<>();
    private static String lastBlockSig = "";
    private static int tickCounter = 0;

    private static final Vector3f VEC_A = new Vector3f();
    private static final Vector3f VEC_B = new Vector3f();
    private static final Quaternionf INV_ROT = new Quaternionf();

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
            markAllDirty();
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
                            cacheShape(client.world, tb, state);
                            STORAGE_CACHE.add(tb);
                            if (STORAGE_CACHE.size() >= 500) return;
                        }
                    }
                }
            }
        } else {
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
            CHUNK_CACHE.keySet().removeIf(k ->
                Math.abs(ChunkPos.getPackedX(k) - pChunkX) > chunkRadius + 2 ||
                Math.abs(ChunkPos.getPackedZ(k) - pChunkZ) > chunkRadius + 2
            );
        }

        int scanned = 0;
        Iterator<Long> dirtyIt = DIRTY_CHUNKS.iterator();
        while (dirtyIt.hasNext() && scanned < 3) {
            long key = dirtyIt.next();
            dirtyIt.remove();
            WorldChunk chunk = client.world.getChunkManager().getWorldChunk(
                ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key)
            );
            if (chunk == null || chunk.isEmpty()) continue;
            CHUNK_CACHE.put(key, scanChunk(client.world, chunk));
            scanned++;
        }
    }

    private static void cacheShape(ClientWorld world, TrackedBlock tb, BlockState state) {
        VoxelShape shape = state.getOutlineShape(world, tb.pos);
        Box b = shape.isEmpty() ? new Box(0, 0, 0, 1, 1, 1) : shape.getBoundingBox();

        double bx = tb.pos.getX();
        double by = tb.pos.getY();
        double bz = tb.pos.getZ();

        tb.minX = bx + b.minX;
        tb.minY = by + b.minY;
        tb.minZ = bz + b.minZ;
        tb.maxX = bx + b.maxX;
        tb.maxY = by + b.maxY;
        tb.maxZ = bz + b.maxZ;

        // Extract exact exterior edges of the VoxelShape (handles hoppers, chests, slabs, cauldrons, etc.)
        List<Float> edgeList = new ArrayList<>(72);
        if (shape.isEmpty()) {
            addBoxEdges(edgeList, (float) tb.minX, (float) tb.minY, (float) tb.minZ,
                    (float) tb.maxX, (float) tb.maxY, (float) tb.maxZ);
        } else {
            shape.forEachEdge((x1, y1, z1, x2, y2, z2) -> {
                edgeList.add((float) (bx + x1));
                edgeList.add((float) (by + y1));
                edgeList.add((float) (bz + z1));
                edgeList.add((float) (bx + x2));
                edgeList.add((float) (by + y2));
                edgeList.add((float) (bz + z2));
            });
        }

        float[] arr = new float[edgeList.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = edgeList.get(i);
        }
        tb.edges = arr;
        tb.ready = true;
    }

    private static void addBoxEdges(List<Float> out, float x1, float y1, float z1, float x2, float y2, float z2) {
        float[][] segs = {
            {x1, y1, z1, x2, y1, z1}, {x2, y1, z1, x2, y1, z2}, {x2, y1, z2, x1, y1, z2}, {x1, y1, z2, x1, y1, z1},
            {x1, y2, z1, x2, y2, z1}, {x2, y2, z1, x2, y2, z2}, {x2, y2, z2, x1, y2, z2}, {x1, y2, z2, x1, y2, z1},
            {x1, y1, z1, x1, y2, z1}, {x2, y1, z1, x2, y2, z1}, {x2, y1, z2, x2, y2, z2}, {x1, y1, z2, x1, y2, z2}
        };
        for (float[] s : segs) {
            for (float v : s) out.add(v);
        }
    }

    private static List<TrackedBlock> scanChunk(ClientWorld world, WorldChunk chunk) {
        List<TrackedBlock> list = new ArrayList<>();
        int cx = chunk.getPos().x << 4;
        int cz = chunk.getPos().z << 4;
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
                            TrackedBlock tb = new TrackedBlock(new BlockPos(cx + x, baseY + sy, cz + z), b, colorForBlock(b));
                            cacheShape(world, tb, st);
                            list.add(tb);
                            if (list.size() >= 300) return list;
                        }
                    }
                }
            }
        }
        return list;
    }

    private static int colorForBlock(Block b) {
        String name = Registries.BLOCK.getId(b).getPath();
        if (name.contains("diamond")) return 0x38BDF8;
        if (name.contains("emerald")) return 0x34D399;
        if (name.contains("ancient_debris") || name.contains("netherite")) return 0xF43F5E;
        if (name.contains("gold")) return 0xFBBF24;
        if (name.contains("iron")) return 0xE2E8F0;
        if (name.contains("spawner")) return 0xEF4444;
        if (name.contains("beacon")) return 0x22D3EE;
        if (name.contains("end_portal") || name.contains("dragon")) return 0xA855F7;
        return 0x60A5FA;
    }

    private static int colorForStorage(BlockEntity be) {
        if (be instanceof ShulkerBoxBlockEntity) return 0xEC4899;
        if (be instanceof EnderChestBlockEntity) return 0xA855F7;
        if (be instanceof ChestBlockEntity) return 0xF59E0B;
        if (be instanceof BarrelBlockEntity) return 0xFB923C;
        if (be instanceof HopperBlockEntity || be instanceof DispenserBlockEntity || be instanceof FurnaceBlockEntity) {
            return 0x94A3B8;
        }
        return 0;
    }

    private static int toAlpha(double frac) {
        return ((int) Math.round(Math.max(0.0, Math.min(1.0, frac)) * 255.0)) << 24;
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
        int centerX = winW / 2;
        int centerY = winH / 2;

        float fov = client.gameRenderer.getFov(camera, tickDelta, true);
        double tanY = Math.tan(Math.toRadians(fov * 0.5));
        double tanX = tanY * ((double) winW / Math.max(1.0, (double) winH));

        if (DominatorConfig.storageEspEnabled) {
            int fillA = toAlpha(DominatorConfig.storageFillOpacity);
            int lineA = toAlpha(DominatorConfig.storageOutlineOpacity);
            double maxSq = DominatorConfig.storageEspRange * DominatorConfig.storageEspRange;
            renderList(ctx, client.world, STORAGE_CACHE, camPos, tanX, tanY, winW, winH, centerX, centerY, maxSq, fillA, lineA, DominatorConfig.storageTracers);
        }

        if (DominatorConfig.blockEspEnabled) {
            int fillA = toAlpha(DominatorConfig.blockFillOpacity);
            int lineA = toAlpha(DominatorConfig.blockOutlineOpacity);
            double maxSq = DominatorConfig.blockEspRange * DominatorConfig.blockEspRange;
            for (List<TrackedBlock> list : CHUNK_CACHE.values()) {
                renderList(ctx, client.world, list, camPos, tanX, tanY, winW, winH, centerX, centerY, maxSq, fillA, lineA, DominatorConfig.blockTracers);
            }
        }
    }

    private static void renderList(DrawContext ctx, ClientWorld world, List<TrackedBlock> list,
                                   Vec3d camPos, double tanX, double tanY, int winW, int winH,
                                   int centerX, int centerY, double maxRangeSq,
                                   int fillAlpha, int lineAlpha, boolean tracers) {
        if (list.isEmpty() || (fillAlpha == 0 && lineAlpha == 0 && !tracers)) return;

        float camX = (float) camPos.x;
        float camY = (float) camPos.y;
        float camZ = (float) camPos.z;

        Iterator<TrackedBlock> it = list.iterator();
        while (it.hasNext()) {
            TrackedBlock tb = it.next();
            BlockState st = world.getBlockState(tb.pos);
            if (st.getBlock() != tb.block) {
                it.remove();
                continue;
            }
            if (tb.pos.getSquaredDistance(camPos) > maxRangeSq) continue;
            if (!tb.ready || tb.edges == null) cacheShape(world, tb, st);

            int rgb = tb.color & 0x00FFFFFF;

            // 1. Optional subtle translucent fill across the block's screen silhouette
            if (fillAlpha != 0) {
                float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
                float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
                boolean boxOk = true;

                for (int c = 0; c < 8; c++) {
                    double wx = ((c & 1) != 0 ? tb.maxX : tb.minX) - camPos.x;
                    double wy = ((c & 4) != 0 ? tb.maxY : tb.minY) - camPos.y;
                    double wz = ((c & 2) != 0 ? tb.maxZ : tb.minZ) - camPos.z;

                    VEC_A.set((float) wx, (float) wy, (float) wz);
                    INV_ROT.transform(VEC_A);

                    if (VEC_A.z >= -0.25f) {
                        boxOk = false;
                        break;
                    }

                    double depth = -VEC_A.z;
                    float sx = (float) (((VEC_A.x / (depth * tanX)) + 1.0) * 0.5 * winW);
                    float sy = (float) ((1.0 - (VEC_A.y / (depth * tanY))) * 0.5 * winH);
                    if (sx < minX) minX = sx;
                    if (sx > maxX) maxX = sx;
                    if (sy < minY) minY = sy;
                    if (sy > maxY) maxY = sy;
                }

                if (boxOk && maxX >= 0 && minX <= winW && maxY >= 0 && minY <= winH) {
                    int fx1 = Math.max(0, Math.round(minX));
                    int fy1 = Math.max(0, Math.round(minY));
                    int fx2 = Math.min(winW, Math.round(maxX));
                    int fy2 = Math.min(winH, Math.round(maxY));
                    if (fx2 > fx1 && fy2 > fy1) {
                        ctx.fill(fx1, fy1, fx2, fy2, rgb | fillAlpha);
                    }
                }
            }

            // 2. Exact VoxelShape contour lines (surrounds hoppers, chests, slabs, etc. accurately)
            if (lineAlpha != 0) {
                int outCol = rgb | lineAlpha;
                float[] edges = tb.edges;
                for (int i = 0; i < edges.length; i += 6) {
                    VEC_A.set(edges[i] - camX, edges[i + 1] - camY, edges[i + 2] - camZ);
                    VEC_B.set(edges[i + 3] - camX, edges[i + 4] - camY, edges[i + 5] - camZ);
                    INV_ROT.transform(VEC_A);
                    INV_ROT.transform(VEC_B);

                    if (VEC_A.z >= -0.25f || VEC_B.z >= -0.25f) continue;

                    double dA = -VEC_A.z;
                    double dB = -VEC_B.z;
                    int x0 = (int) Math.round(((VEC_A.x / (dA * tanX)) + 1.0) * 0.5 * winW);
                    int y0 = (int) Math.round((1.0 - (VEC_A.y / (dA * tanY))) * 0.5 * winH);
                    int x1 = (int) Math.round(((VEC_B.x / (dB * tanX)) + 1.0) * 0.5 * winW);
                    int y1 = (int) Math.round((1.0 - (VEC_B.y / (dB * tanY))) * 0.5 * winH);

                    if ((x0 < 0 && x1 < 0) || (x0 >= winW && x1 >= winW) ||
                        (y0 < 0 && y1 < 0) || (y0 >= winH && y1 >= winH)) {
                        continue;
                    }

                    drawLineClipped(ctx, x0, y0, x1, y1, outCol, winW, winH);
                }
            }

            // 3. Clean tracer to exact shape center
            if (tracers) {
                float mx = (float) ((tb.minX + tb.maxX) * 0.5 - camPos.x);
                float my = (float) ((tb.minY + tb.maxY) * 0.5 - camPos.y);
                float mz = (float) ((tb.minZ + tb.maxZ) * 0.5 - camPos.z);
                VEC_A.set(mx, my, mz);
                INV_ROT.transform(VEC_A);

                if (VEC_A.z < -0.25f) {
                    double depth = -VEC_A.z;
                    int tx = (int) Math.round(((VEC_A.x / (depth * tanX)) + 1.0) * 0.5 * winW);
                    int ty = (int) Math.round((1.0 - (VEC_A.y / (depth * tanY))) * 0.5 * winH);
                    int tCol = rgb | (lineAlpha != 0 ? lineAlpha : 0x88000000);
                    drawLineClipped(ctx, centerX, centerY, tx, ty, tCol, winW, winH);
                }
            }
        }
    }

    private static void drawLineClipped(DrawContext ctx, int x0, int y0, int x1, int y1, int color, int winW, int winH) {
        // Clamp extreme off-screen endpoints to prevent long iteration loops
        if (Math.abs(x0) > 4000 || Math.abs(y0) > 4000 || Math.abs(x1) > 4000 || Math.abs(y1) > 4000) return;

        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;

        while (true) {
            if (x0 >= 0 && x0 < winW && y0 >= 0 && y0 < winH) {
                ctx.fill(x0, y0, x0 + 1, y0 + 1, color);
            }
            if (x0 == x1 && y0 == y1) break;
            int e2 = err << 1;
            if (e2 > -dy) { err -= dy; x0 += sx; }
            if (e2 < dx) { err += dx; y0 += sy; }
        }
    }
}
