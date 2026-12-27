package gg.dominator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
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
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import org.joml.Matrix4f;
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

    private WorldEsp() {}

    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(WorldEsp::onWorldRender);
    }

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

    private static void onWorldRender(WorldRenderContext context) {
        if (!DominatorConfig.storageEspEnabled && !DominatorConfig.blockEspEnabled) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null) return;

        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        Camera camera = context.camera();
        Vec3d camPos = camera.getCameraPos();

        Quaternionf rot = camera.getRotation();
        Vector3f look = new Vector3f(0, 0, -1).rotate(rot);
        double tracerStartX = look.x * 0.5;
        double tracerStartY = look.y * 0.5;
        double tracerStartZ = look.z * 0.5;

        RenderSystem.disableDepthTest();
        VertexConsumer lineBuffer = consumers.getBuffer(RenderLayer.getLines());

        matrices.push();
        matrices.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = matrices.peek().getPositionMatrix();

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
                        double distSq = bp.getSquaredDistance(camPos);
                        if (distSq > maxRangeSq) continue;

                        drawBoxOutline(lineBuffer, mat, bp.getX(), bp.getY(), bp.getZ(), col);
                        if (DominatorConfig.storageTracers) {
                            drawTracer(lineBuffer, mat,
                                    camPos.x + tracerStartX, camPos.y + tracerStartY, camPos.z + tracerStartZ,
                                    bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, col);
                        }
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

                    drawBoxOutline(lineBuffer, mat, bp.getX(), bp.getY(), bp.getZ(), tb.color);
                    if (DominatorConfig.blockTracers) {
                        drawTracer(lineBuffer, mat,
                                camPos.x + tracerStartX, camPos.y + tracerStartY, camPos.z + tracerStartZ,
                                bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, tb.color);
                    }
                }
            }
        }

        matrices.pop();
        RenderSystem.enableDepthTest();
    }

    private static void drawTracer(VertexConsumer vc, Matrix4f mat,
                                   double x1, double y1, double z1,
                                   double x2, double y2, double z2, int argb) {
        float r = ((argb >> 16) & 0xFF) / 255.0f;
        float g = ((argb >> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;

        float nx = (float) (x2 - x1);
        float ny = (float) (y2 - y1);
        float nz = (float) (z2 - z1);
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 0.0001f) {
            nx /= len;
            ny /= len;
            nz /= len;
        }

        vc.vertex(mat, (float) x1, (float) y1, (float) z1).color(r, g, b, 0.85f).normal(nx, ny, nz);
        vc.vertex(mat, (float) x2, (float) y2, (float) z2).color(r, g, b, 0.85f).normal(nx, ny, nz);
    }

    private static void drawBoxOutline(VertexConsumer vc, Matrix4f mat, double x, double y, double z, int argb) {
        float r = ((argb >> 16) & 0xFF) / 255.0f;
        float g = ((argb >> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;

        float x1 = (float) x + 0.005f;
        float y1 = (float) y + 0.005f;
        float z1 = (float) z + 0.005f;
        float x2 = (float) x + 0.995f;
        float y2 = (float) y + 0.995f;
        float z2 = (float) z + 0.995f;

        // Bottom rectangle
        line(vc, mat, x1, y1, z1, x2, y1, z1, r, g, b);
        line(vc, mat, x2, y1, z1, x2, y1, z2, r, g, b);
        line(vc, mat, x2, y1, z2, x1, y1, z2, r, g, b);
        line(vc, mat, x1, y1, z2, x1, y1, z1, r, g, b);

        // Top rectangle
        line(vc, mat, x1, y2, z1, x2, y2, z1, r, g, b);
        line(vc, mat, x2, y2, z1, x2, y2, z2, r, g, b);
        line(vc, mat, x2, y2, z2, x1, y2, z2, r, g, b);
        line(vc, mat, x1, y2, z2, x1, y2, z1, r, g, b);

        // 4 vertical pillars
        line(vc, mat, x1, y1, z1, x1, y2, z1, r, g, b);
        line(vc, mat, x2, y1, z1, x2, y2, z1, r, g, b);
        line(vc, mat, x2, y1, z2, x2, y2, z2, r, g, b);
        line(vc, mat, x1, y1, z2, x1, y2, z2, r, g, b);
    }

    private static void line(VertexConsumer vc, Matrix4f mat,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float r, float g, float b) {
        float nx = x2 - x1;
        float ny = y2 - y1;
        float nz = z2 - z1;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 0.0001f) {
            nx /= len;
            ny /= len;
            nz /= len;
        }
        vc.vertex(mat, x1, y1, z1).color(r, g, b, 0.95f).normal(nx, ny, nz);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, 0.95f).normal(nx, ny, nz);
    }
}
