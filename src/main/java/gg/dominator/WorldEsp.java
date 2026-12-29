package gg.dominator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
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
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LayeringTransform;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderSetup;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexRendering;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class WorldEsp {
    private static final class TrackedBlock {
        final BlockPos pos;
        final Block block;
        final int color;
        VoxelShape shape;
        List<Box> boxes;
        Box bounds;
        boolean ready;

        TrackedBlock(BlockPos pos, Block block, int color) {
            this.pos = pos;
            this.block = block;
            this.color = color;
        }
    }

    private static final RenderPipeline ESP_FILL_PIPELINE = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.POSITION_COLOR_SNIPPET)
            .withLocation(Identifier.of("dominator", "pipeline/esp_fill"))
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .withCull(false)
            .build()
    );

    private static final RenderPipeline ESP_LINES_PIPELINE = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.RENDERTYPE_LINES_SNIPPET)
            .withLocation(Identifier.of("dominator", "pipeline/esp_lines"))
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .build()
    );

    private static final RenderLayer ESP_FILL_LAYER = RenderLayer.of(
        "dominator_esp_fill",
        RenderSetup.builder(ESP_FILL_PIPELINE)
            .layeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
            .translucent()
            .build()
    );

    private static final RenderLayer ESP_LINES_LAYER = RenderLayer.of(
        "dominator_esp_lines",
        RenderSetup.builder(ESP_LINES_PIPELINE)
            .layeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
            .translucent()
            .build()
    );

    private static final Map<Long, List<TrackedBlock>> CHUNK_CACHE = new HashMap<>();
    private static final Set<Long> DIRTY_CHUNKS = new HashSet<>();
    private static final Set<Block> ACTIVE_BLOCKS = new HashSet<>();
    private static final List<TrackedBlock> STORAGE_CACHE = new ArrayList<>();
    private static String lastBlockSig = "";
    private static int tickCounter = 0;

    private static final Vector3f LOOK_VEC = new Vector3f();
    private static final VoxelShape PLAYER_SHAPE = VoxelShapes.cuboid(0.0, 0.0, 0.0, 0.6, 1.8, 0.6);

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
            if (tickCounter % 15 == 0 || STORAGE_CACHE.isEmpty()) {
                STORAGE_CACHE.clear();
                double maxRangeSq = DominatorConfig.storageEspRange * DominatorConfig.storageEspRange;
                int cRad = Math.max(2, (int) Math.ceil(DominatorConfig.storageEspRange / 16.0));
                Vec3d pPos = client.player.getEntityPos();

                outer:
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
                            if (STORAGE_CACHE.size() >= 350) break outer;
                        }
                    }
                }
            } else {
                STORAGE_CACHE.removeIf(tb -> client.world.getBlockState(tb.pos).getBlock() != tb.block);
            }
        } else if (!STORAGE_CACHE.isEmpty()) {
            STORAGE_CACHE.clear();
        }

        if (!DominatorConfig.blockEspEnabled) {
            if (!CHUNK_CACHE.isEmpty()) CHUNK_CACHE.clear();
            return;
        }

        syncActiveBlocks();
        if (ACTIVE_BLOCKS.isEmpty()) {
            CHUNK_CACHE.clear();
            return;
        }

        for (List<TrackedBlock> list : CHUNK_CACHE.values()) {
            list.removeIf(tb -> client.world.getBlockState(tb.pos).getBlock() != tb.block);
        }

        int chunkRadius = Math.max(2, (int) Math.ceil(DominatorConfig.blockEspRange / 16.0));

        if (tickCounter % 15 == 0) {
            for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
                for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                    long key = ChunkPos.toLong(pChunkX + dx, pChunkZ + dz);
                    if (!CHUNK_CACHE.containsKey(key) || (Math.abs(dx) <= 1 && Math.abs(dz) <= 1 && tickCounter % 30 == 0)) {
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
        while (dirtyIt.hasNext() && scanned < 2) {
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
        VoxelShape s = state.getOutlineShape(world, tb.pos);
        if (s.isEmpty()) {
            Box full = new Box(0, 0, 0, 1, 1, 1);
            tb.shape = VoxelShapes.cuboid(full);
            tb.boxes = List.of(full);
            tb.bounds = full;
        } else {
            tb.shape = s;
            tb.boxes = s.getBoundingBoxes();
            tb.bounds = s.getBoundingBox();
        }
        tb.ready = true;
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
                            if (list.size() >= 250) return list;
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

    private static float clampAlpha(double v) {
        return (float) Math.max(0.0, Math.min(1.0, v));
    }

    public static void renderWorld(WorldRenderContext context) {
        boolean hasFlaggedChunks = (DominatorConfig.deepslateEnabled || DominatorConfig.baseFinderEnabled) && !Scan.baseFinds.isEmpty();
        if (!DominatorConfig.storageEspEnabled && !DominatorConfig.blockEspEnabled && !DominatorConfig.espEnabled && !hasFlaggedChunks) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null) return;

        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        Camera camera = client.gameRenderer.getCamera();
        Vec3d camPos = camera.getCameraPos();
        float tickDelta = client.getRenderTickCounter().getTickProgress(true);

        LOOK_VEC.set(0.0f, 0.0f, -1.0f);
        camera.getRotation().transform(LOOK_VEC);
        float fwdX = LOOK_VEC.x;
        float fwdY = LOOK_VEC.y;
        float fwdZ = LOOK_VEC.z;
        float startX = fwdX * 0.25f;
        float startY = fwdY * 0.25f;
        float startZ = fwdZ * 0.25f;

        VertexConsumer fillConsumer = consumers.getBuffer(ESP_FILL_LAYER);
        VertexConsumer lineConsumer = consumers.getBuffer(ESP_LINES_LAYER);

        if (hasFlaggedChunks) {
            renderFlaggedChunks3D(matrices, fillConsumer, lineConsumer, client.world, camPos, startX, startY, startZ);
        }

        if (DominatorConfig.storageEspEnabled && !STORAGE_CACHE.isEmpty()) {
            float fillA = clampAlpha(DominatorConfig.storageFillOpacity);
            float lineA = clampAlpha(DominatorConfig.storageOutlineOpacity);
            double maxSq = DominatorConfig.storageEspRange * DominatorConfig.storageEspRange;
            renderList3D(matrices, fillConsumer, lineConsumer, STORAGE_CACHE,
                    camPos, maxSq, fillA, lineA, DominatorConfig.storageTracers,
                    fwdX, fwdY, fwdZ, startX, startY, startZ);
        }

        if (DominatorConfig.blockEspEnabled && !CHUNK_CACHE.isEmpty()) {
            float fillA = clampAlpha(DominatorConfig.blockFillOpacity);
            float lineA = clampAlpha(DominatorConfig.blockOutlineOpacity);
            double maxSq = DominatorConfig.blockEspRange * DominatorConfig.blockEspRange;
            for (List<TrackedBlock> list : CHUNK_CACHE.values()) {
                renderList3D(matrices, fillConsumer, lineConsumer, list,
                        camPos, maxSq, fillA, lineA, DominatorConfig.blockTracers,
                        fwdX, fwdY, fwdZ, startX, startY, startZ);
            }
        }

        if (DominatorConfig.espEnabled) {
            renderPlayers3D(matrices, fillConsumer, lineConsumer, client, camPos, tickDelta, startX, startY, startZ);
        }
    }

    private static void renderFlaggedChunks3D(MatrixStack matrices, VertexConsumer fillConsumer, VertexConsumer lineConsumer,
                                              ClientWorld world, Vec3d camPos,
                                              float startX, float startY, float startZ) {
        String currentDim = world.getRegistryKey().getValue().getPath();
        Matrix4f mat = matrices.peek().getPositionMatrix();
        MatrixStack.Entry entry = matrices.peek();
        Set<Long> drawnChunks = new HashSet<>();

        float minY = (float) (world.getBottomY() - camPos.y);
        float maxY = (float) (Math.max(world.getBottomY() + 16, DominatorConfig.dsMaxY) - camPos.y);

        for (int i = Scan.baseFinds.size() - 1; i >= 0; i--) {
            Scan.Find f = Scan.baseFinds.get(i);
            if (!f.dim.isEmpty() && !f.dim.equals(currentDim)) continue;

            boolean isStasis = "STASIS".equals(f.source);
            boolean isBypass = "BYPASS".equals(f.source) || isStasis;
            if (isBypass && !DominatorConfig.deepslateEnabled) continue;
            if (!isBypass && !DominatorConfig.baseFinderEnabled) continue;

            long key = ChunkPos.toLong(f.cx, f.cz);
            if (!drawnChunks.add(key)) continue;

            double centerX = (f.cx << 4) + 8.0;
            double centerZ = (f.cz << 4) + 8.0;
            double distSq = (centerX - camPos.x) * (centerX - camPos.x) + (centerZ - camPos.z) * (centerZ - camPos.z);
            if (distSq > 256.0 * 256.0) continue;

            int color = isStasis ? 0xEC4899 : (isBypass ? 0x38BDF8 : 0xFBBF24);
            float r = ((color >> 16) & 0xFF) / 255.0f;
            float g = ((color >> 8) & 0xFF) / 255.0f;
            float b = (color & 0xFF) / 255.0f;

            float x1 = (float) ((f.cx << 4) - camPos.x);
            float z1 = (float) ((f.cz << 4) - camPos.z);
            float x2 = x1 + 16.0f;
            float z2 = z1 + 16.0f;

            emitFilledBox(mat, fillConsumer, x1, minY, z1, x2, maxY, z2, r, g, b, 0.14f);
            drawWireBox(entry, lineConsumer, x1, minY, z1, x2, maxY, z2, r, g, b, 0.80f);

            float leadY = (float) (f.y - camPos.y);
            drawHorizontalRing(entry, lineConsumer, x1, leadY, z1, x2, z2, r, g, b, 0.95f);

            if (isStasis) {
                float bx1 = (float) (f.x - camPos.x);
                float by1 = (float) (f.y - camPos.y);
                float bz1 = (float) (f.z - camPos.z);
                emitFilledBox(mat, fillConsumer, bx1, by1, bz1, bx1 + 1.0f, by1 + 1.0f, bz1 + 1.0f, r, g, b, 0.35f);
                drawWireBox(entry, lineConsumer, bx1, by1, bz1, bx1 + 1.0f, by1 + 1.0f, bz1 + 1.0f, r, g, b, 1.0f);
                emitLine(entry, lineConsumer, startX, startY, startZ, bx1 + 0.5f, by1 + 0.5f, bz1 + 0.5f, r, g, b, 0.85f);
            }
        }
    }

    private static void drawWireBox(MatrixStack.Entry entry, VertexConsumer vc,
                                    float x1, float y1, float z1, float x2, float y2, float z2,
                                    float r, float g, float b, float a) {
        drawHorizontalRing(entry, vc, x1, y1, z1, x2, z2, r, g, b, a);
        drawHorizontalRing(entry, vc, x1, y2, z1, x2, z2, r, g, b, a);
        emitLine(entry, vc, x1, y1, z1, x1, y2, z1, r, g, b, a);
        emitLine(entry, vc, x2, y1, z1, x2, y2, z1, r, g, b, a);
        emitLine(entry, vc, x2, y1, z2, x2, y2, z2, r, g, b, a);
        emitLine(entry, vc, x1, y1, z2, x1, y2, z2, r, g, b, a);
    }

    private static void drawHorizontalRing(MatrixStack.Entry entry, VertexConsumer vc,
                                           float x1, float y, float z1, float x2, float z2,
                                           float r, float g, float b, float a) {
        emitLine(entry, vc, x1, y, z1, x2, y, z1, r, g, b, a);
        emitLine(entry, vc, x2, y, z1, x2, y, z2, r, g, b, a);
        emitLine(entry, vc, x2, y, z2, x1, y, z2, r, g, b, a);
        emitLine(entry, vc, x1, y, z2, x1, y, z1, r, g, b, a);
    }

    private static void emitLine(MatrixStack.Entry entry, VertexConsumer vc,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 float r, float g, float b, float a) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float dz = z2 - z1;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len <= 1e-4f) return;
        float inv = 1.0f / len;
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a).normal(entry, dx * inv, dy * inv, dz * inv).lineWidth(1.5f);
        vc.vertex(entry, x2, y2, z2).color(r, g, b, a).normal(entry, dx * inv, dy * inv, dz * inv).lineWidth(1.5f);
    }

    private static void renderPlayers3D(MatrixStack matrices, VertexConsumer fillConsumer, VertexConsumer lineConsumer,
                                        MinecraftClient client, Vec3d camPos, float tickDelta,
                                        float startX, float startY, float startZ) {
        float fillA = clampAlpha(DominatorConfig.playerFillOpacity);
        float lineA = clampAlpha(DominatorConfig.playerOutlineOpacity);
        boolean tracers = DominatorConfig.playerTracers;
        if (fillA <= 0.005f && lineA <= 0.005f && !tracers) return;

        double maxSq = DominatorConfig.detectRadius * DominatorConfig.detectRadius;
        for (PlayerEntity p : client.world.getPlayers()) {
            if (!p.isAlive() || p == client.getCameraEntity()) continue;
            if (!Detect.isRealPlayer(client.player, p)) continue;
            if (p.squaredDistanceTo(camPos) > maxSq) continue;

            Detect.Rec rec = Detect.tracked.get(p.getId());
            int color = (rec != null && rec.facing) ? 0xFF5555 : 0x6EE7B7;
            float r = ((color >> 16) & 0xFF) / 255.0f;
            float g = ((color >> 8) & 0xFF) / 255.0f;
            float b = (color & 0xFF) / 255.0f;

            Vec3d lerped = p.getLerpedPos(tickDelta);
            Box bb = p.getBoundingBox();
            double halfW = (bb.maxX - bb.minX) * 0.5;
            double height = bb.maxY - bb.minY;
            double halfD = (bb.maxZ - bb.minZ) * 0.5;

            float x1 = (float) (lerped.x - halfW - camPos.x);
            float y1 = (float) (lerped.y - camPos.y);
            float z1 = (float) (lerped.z - halfD - camPos.z);
            float x2 = (float) (lerped.x + halfW - camPos.x);
            float y2 = (float) (lerped.y + height - camPos.y);
            float z2 = (float) (lerped.z + halfD - camPos.z);

            if (fillA > 0.005f) {
                emitFilledBox(matrices.peek().getPositionMatrix(), fillConsumer, x1, y1, z1, x2, y2, z2, r, g, b, fillA);
            }

            if (lineA > 0.005f) {
                int argb = ((int) (lineA * 255.0f) << 24) | color;
                VoxelShape boxShape = (Math.abs(halfW - 0.3) < 0.01 && Math.abs(height - 1.8) < 0.01)
                        ? PLAYER_SHAPE
                        : VoxelShapes.cuboid(0.0, 0.0, 0.0, halfW * 2.0, height, halfD * 2.0);
                VertexRendering.drawOutline(matrices, lineConsumer, boxShape, x1, y1, z1, argb, 1.5f);
            }

            if (tracers) {
                float tracerA = lineA > 0.005f ? lineA : 0.75f;
                float endX = (x1 + x2) * 0.5f;
                float endY = (y1 + y2) * 0.5f;
                float endZ = (z1 + z2) * 0.5f;

                float dx = endX - startX;
                float dy = endY - startY;
                float dz = endZ - startZ;
                float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (len > 1e-4f) {
                    float inv = 1.0f / len;
                    MatrixStack.Entry entry = matrices.peek();
                    lineConsumer.vertex(entry, startX, startY, startZ).color(r, g, b, tracerA).normal(entry, dx * inv, dy * inv, dz * inv).lineWidth(1.5f);
                    lineConsumer.vertex(entry, endX, endY, endZ).color(r, g, b, tracerA).normal(entry, dx * inv, dy * inv, dz * inv).lineWidth(1.5f);
                }
            }
        }
    }

    private static void renderList3D(MatrixStack matrices, VertexConsumer fillConsumer, VertexConsumer lineConsumer,
                                     List<TrackedBlock> list, Vec3d camPos,
                                     double maxRangeSq, float fillA, float lineA, boolean tracers,
                                     float fwdX, float fwdY, float fwdZ,
                                     float startX, float startY, float startZ) {
        if (list.isEmpty() || (fillA <= 0.005f && lineA <= 0.005f && !tracers)) return;

        Matrix4f mat = matrices.peek().getPositionMatrix();
        MatrixStack.Entry entry = matrices.peek();

        for (int idx = 0; idx < list.size(); idx++) {
            TrackedBlock tb = list.get(idx);
            if (!tb.ready) continue;
            if (tb.pos.getSquaredDistance(camPos) > maxRangeSq) continue;

            double offX = tb.pos.getX() - camPos.x;
            double offY = tb.pos.getY() - camPos.y;
            double offZ = tb.pos.getZ() - camPos.z;

            double dot = (offX + 0.5) * fwdX + (offY + 0.5) * fwdY + (offZ + 0.5) * fwdZ;
            boolean inView = dot > -1.2;
            if (!inView && !tracers) continue;

            float r = ((tb.color >> 16) & 0xFF) / 255.0f;
            float g = ((tb.color >> 8) & 0xFF) / 255.0f;
            float b = (tb.color & 0xFF) / 255.0f;

            if (inView) {
                if (fillA > 0.005f) {
                    for (int i = 0; i < tb.boxes.size(); i++) {
                        Box box = tb.boxes.get(i);
                        emitFilledBox(mat, fillConsumer,
                                (float) (offX + box.minX), (float) (offY + box.minY), (float) (offZ + box.minZ),
                                (float) (offX + box.maxX), (float) (offY + box.maxY), (float) (offZ + box.maxZ),
                                r, g, b, fillA);
                    }
                }

                if (lineA > 0.005f) {
                    int argb = ((int) (lineA * 255.0f) << 24) | (tb.color & 0x00FFFFFF);
                    VertexRendering.drawOutline(matrices, lineConsumer, tb.shape, offX, offY, offZ, argb, 1.5f);
                }
            }

            if (tracers) {
                float tracerA = lineA > 0.005f ? lineA : 0.70f;
                float endX = (float) (offX + (tb.bounds.minX + tb.bounds.maxX) * 0.5);
                float endY = (float) (offY + (tb.bounds.minY + tb.bounds.maxY) * 0.5);
                float endZ = (float) (offZ + (tb.bounds.minZ + tb.bounds.maxZ) * 0.5);

                float dx = endX - startX;
                float dy = endY - startY;
                float dz = endZ - startZ;
                float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (len > 1e-4f) {
                    float inv = 1.0f / len;
                    lineConsumer.vertex(entry, startX, startY, startZ).color(r, g, b, tracerA).normal(entry, dx * inv, dy * inv, dz * inv).lineWidth(1.5f);
                    lineConsumer.vertex(entry, endX, endY, endZ).color(r, g, b, tracerA).normal(entry, dx * inv, dy * inv, dz * inv).lineWidth(1.5f);
                }
            }
        }
    }

    private static void emitFilledBox(Matrix4f mat, VertexConsumer vc,
                                      float x1, float y1, float z1, float x2, float y2, float z2,
                                      float r, float g, float b, float a) {
        vc.vertex(mat, x1, y1, z1).color(r, g, b, a);
        vc.vertex(mat, x2, y1, z1).color(r, g, b, a);
        vc.vertex(mat, x2, y1, z2).color(r, g, b, a);
        vc.vertex(mat, x1, y1, z2).color(r, g, b, a);

        vc.vertex(mat, x1, y2, z1).color(r, g, b, a);
        vc.vertex(mat, x1, y2, z2).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z1).color(r, g, b, a);

        vc.vertex(mat, x1, y1, z1).color(r, g, b, a);
        vc.vertex(mat, x1, y2, z1).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z1).color(r, g, b, a);
        vc.vertex(mat, x2, y1, z1).color(r, g, b, a);

        vc.vertex(mat, x1, y1, z2).color(r, g, b, a);
        vc.vertex(mat, x2, y1, z2).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a);
        vc.vertex(mat, x1, y2, z2).color(r, g, b, a);

        vc.vertex(mat, x1, y1, z1).color(r, g, b, a);
        vc.vertex(mat, x1, y1, z2).color(r, g, b, a);
        vc.vertex(mat, x1, y2, z2).color(r, g, b, a);
        vc.vertex(mat, x1, y2, z1).color(r, g, b, a);

        vc.vertex(mat, x2, y1, z1).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z1).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a);
        vc.vertex(mat, x2, y1, z2).color(r, g, b, a);
    }
}
