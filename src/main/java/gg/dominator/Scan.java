package gg.dominator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

public final class Scan {
    public static final class Find {
        public String dim = "", source = "", parts = "";
        public int cx, cz, score, x, y, z, dist;
        public long time;
        public boolean masked;
    }

    public static final List<Find> baseFinds = new ArrayList<>();
    public static final List<Find> deepFinds = new ArrayList<>();
    public static int chunksScanned, chunksPreMasked, shadowHits, leakHits, paintFloods;

    // Store packed chunk coords instead of live WorldChunk refs so unloaded chunks are GC'd cleanly
    private static final Deque<Long> scanQueue = new ArrayDeque<>(128);

    private static final String[][] STASH_RULES = {
        { "shulker_box", "8" }, { "ender_chest", "5" }, { "chest", "3" }, { "barrel", "3" },
        { "hopper", "2" }, { "spawner", "6" }, { "beacon", "6" },
        { "respawn_anchor", "4" }, { "enchanting_table", "3" }, { "brewing_stand", "2" },
        { "anvil", "2" }, { "player_head", "3" }
    };

    private static final String[] NATURAL = {
        "air", "stone", "granite", "diorite", "andesite", "tuff", "deepslate", "dirt", "gravel",
        "sand", "clay", "bedrock", "water", "lava", "_ore", "sculk", "copper", "calcite",
        "basalt", "amethyst", "dripstone", "moss", "mud", "snow", "ice", "pointed", "geode",
        "leaves", "grass", "vine", "roots", "cave_", "trial_spawner", "vault", "budding",
        "obsidian", "crying_obsidian", "cobblestone", "netherrack", "blackstone", "quartz",
        "glowstone", "magma", "soul_", "end_stone", "purpur", "chorus", "prismarine",
        "wood", "log", "planks", "fence", "stairs", "slab", "wall", "glass", "terracotta",
        "concrete", "wool", "carpet", "torch", "lantern", "rail", "minecart", "web"
    };

    private static IdentityHashMap<Block, Integer> baseW, shadowW, leakW;
    private static IdentityHashMap<Block, String> names;
    private static final Map<Long, Integer> entityLeaks = new HashMap<>();

    private static final class Pending {
        final long chunkKey;
        final int due;
        Pending(long chunkKey, int due) {
            this.chunkKey = chunkKey;
            this.due = due;
        }
    }

    private static final List<Pending> pending = new ArrayList<>();
    private static int tickCounter = 0;
    private static int errors = 0;

    private Scan() {}

    static void fail(Throwable t) {
        if (errors++ < 3) DominatorClient.log("scan error: " + t);
    }

    private static void ensureTables() {
        if (names != null) return;
        names = new IdentityHashMap<>();
        baseW = new IdentityHashMap<>();
        shadowW = new IdentityHashMap<>();
        leakW = new IdentityHashMap<>();
        for (Block b : Registries.BLOCK) {
            String n = Registries.BLOCK.getId(b).getPath();
            names.put(b, n);
            int bw = ruleWeight(STASH_RULES, n, 0);
            if (bw > 0) baseW.put(b, bw);
            shadowW.put(b, bw);
            leakW.put(b, leakWeight(n));
        }
    }

    private static int ruleWeight(String[][] rules, String name, int fallback) {
        int best = fallback;
        for (String[] r : rules) {
            if (name.contains(r[0])) best = Math.max(best, Integer.parseInt(r[1]));
        }
        return best;
    }

    private static int leakWeight(String name) {
        int w = ruleWeight(STASH_RULES, name, 0);
        if (w > 0) return w;
        for (String nat : NATURAL) if (name.contains(nat)) return 0;
        return 1;
    }

    public static void onChunkLoad(ClientWorld world, WorldChunk chunk) {
        if (world == null || chunk == null) return;
        if (!DominatorConfig.baseFinderEnabled && !DominatorConfig.deepslateEnabled) return;
        if (scanQueue.size() < 128) {
            scanQueue.addLast(chunk.getPos().toLong());
        }
    }

    private static void scan(ClientWorld world, WorldChunk chunk) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (world == null || chunk == null || client.world != world || chunk.isEmpty()) return;
        if (!DominatorConfig.baseFinderEnabled && !DominatorConfig.deepslateEnabled) return;
        ensureTables();

        int cx = chunk.getPos().x;
        int cz = chunk.getPos().z;
        long chunkKey = chunk.getPos().toLong();
        String dim = world.getRegistryKey().getValue().toString();
        int bottom = world.getBottomY();
        int hideY = DominatorConfig.dsHideBelowY;
        int maxY = DominatorConfig.dsMaxY;
        boolean ds = DominatorConfig.deepslateEnabled;
        boolean bf = DominatorConfig.baseFinderEnabled;
        int yTop = bf ? (bottom + world.getHeight() - 1) : Math.max(maxY, hideY);

        Map<String, Integer> baseParts = bf ? new HashMap<>() : null;
        Map<String, Integer> shadowParts = ds ? new HashMap<>() : null;
        Map<String, Integer> leakParts = (ds && DominatorConfig.dsLeaks) ? new HashMap<>() : null;
        int baseScore = 0, shadowScore = 0, leakScore = 0;
        int[] baseLead = new int[3], shadowLead = new int[3], leakLead = new int[3];
        int solidBelow = 0, deepslateBelow = 0;

        ChunkSection[] sections = chunk.getSectionArray();
        for (int sIdx = 0; sIdx < sections.length; sIdx++) {
            ChunkSection sec = sections[sIdx];
            if (sec == null || sec.isEmpty()) continue;

            int secBaseY = bottom + (sIdx << 4);
            if (secBaseY > yTop) break;

            for (int sy = 0; sy < 16; sy++) {
                int y = secBaseY + sy;
                if (y > yTop) break;
                boolean underHide = y <= hideY;
                boolean inShadow = y <= maxY;

                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        BlockState st = sec.getBlockState(x, sy, z);
                        if (st.isAir()) continue;
                        Block b = st.getBlock();
                        if (bf) {
                            Integer w = baseW.get(b);
                            if (w != null && w > 0) {
                                baseScore += w;
                                addHit(baseParts, names.get(b));
                                if (baseLead[0] == 0 && baseLead[1] == 0 && baseLead[2] == 0) {
                                    baseLead[0] = (cx << 4) + x; baseLead[1] = y; baseLead[2] = (cz << 4) + z;
                                }
                            }
                        }
                        if (ds) {
                            if (underHide) {
                                solidBelow++;
                                if (b == Blocks.DEEPSLATE) deepslateBelow++;
                            }
                            if (inShadow) {
                                Integer w = shadowW.get(b);
                                if (w != null && w > 0) {
                                    shadowScore += w;
                                    addHit(shadowParts, names.get(b));
                                    if (shadowLead[0] == 0 && shadowLead[1] == 0 && shadowLead[2] == 0) {
                                        shadowLead[0] = (cx << 4) + x; shadowLead[1] = y; shadowLead[2] = (cz << 4) + z;
                                    }
                                }
                            }
                            if (underHide && DominatorConfig.dsLeaks) {
                                Integer w = leakW.get(b);
                                if (w != null && w > 0) {
                                    leakScore += w;
                                    addHit(leakParts, names.get(b));
                                    if (leakLead[0] == 0 && leakLead[1] == 0 && leakLead[2] == 0) {
                                        leakLead[0] = (cx << 4) + x; leakLead[1] = y; leakLead[2] = (cz << 4) + z;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        boolean maskedNow = false;
        if (ds) {
            chunksScanned++;
            maskedNow = solidBelow > 4000 && ((double) deepslateBelow / Math.max(1, solidBelow)) > 0.97;
            if (maskedNow) chunksPreMasked++;
            if (DominatorConfig.dsLeaks) {
                int be = 0;
                for (BlockPos bp : chunk.getBlockEntities().keySet()) {
                    if (bp.getY() > hideY) continue;
                    be++;
                    if (leakLead[0] == 0 && leakLead[1] == 0 && leakLead[2] == 0) {
                        leakLead[0] = bp.getX(); leakLead[1] = bp.getY(); leakLead[2] = bp.getZ();
                    }
                }
                if (be > 0) { leakScore += be * 3; addHit(leakParts, "block-entity", be); }
                if (DominatorConfig.dsEntityLeaks) {
                    Integer ent = entityLeaks.get(chunkKey);
                    if (ent != null && ent > 0) { leakScore += ent; addHit(leakParts, "entity", ent); }
                }
            }
        }

        if (bf && baseScore >= DominatorConfig.baseMinScore) {
            Find f = build(client, dim, cx, cz, baseScore, "stash", baseParts, baseLead, maskedNow);
            baseFinds.add(f);
            if (baseFinds.size() > 100) baseFinds.remove(0);
            DominatorClient.log("Stash (" + baseScore + " pts) @ " + baseLead[0] + ", " + baseLead[1] + ", " + baseLead[2] + " [" + f.parts + "]");
        }

        if (ds) {
            if (DominatorConfig.dsShadow && shadowScore >= DominatorConfig.dsMinScore) {
                shadowHits++;
                Find f = build(client, dim, cx, cz, shadowScore, maskedNow ? "pre-masked" : "shadow", shadowParts, shadowLead, maskedNow);
                deepFinds.add(f);
                DominatorClient.log("Deepslate Hit (" + shadowScore + " pts) @ " + shadowLead[0] + ", " + shadowLead[1] + ", " + shadowLead[2]);
            }
            if (DominatorConfig.dsLeaks && leakScore >= DominatorConfig.dsMinScore) {
                leakHits++;
                Find f = build(client, dim, cx, cz, leakScore, "leak", leakParts, leakLead, false);
                deepFinds.add(f);
            }
            while (deepFinds.size() > 100) deepFinds.remove(0);
            if (!maskedNow && pending.size() < 32) {
                pending.add(new Pending(chunkKey, tickCounter + 40));
            }
        }
    }

    private static void addHit(Map<String, Integer> parts, String name) {
        if (parts == null || name == null) return;
        Integer c = parts.get(name);
        parts.put(name, c == null ? 1 : c + 1);
    }

    private static void addHit(Map<String, Integer> parts, String name, int count) {
        if (parts == null || name == null) return;
        Integer c = parts.get(name);
        parts.put(name, (c == null ? 0 : c) + count);
    }

    private static Find build(MinecraftClient client, String dim, int cx, int cz, int score,
                              String source, Map<String, Integer> parts, int[] lead, boolean masked) {
        Find f = new Find();
        f.time = System.currentTimeMillis();
        f.dim = dim.replace("minecraft:", "");
        f.cx = cx;
        f.cz = cz;
        f.score = score;
        f.source = source;
        f.masked = masked;
        f.x = lead[0];
        f.y = lead[1];
        f.z = lead[2];
        if (client.player != null) {
            double dx = client.player.getX() - lead[0];
            double dy = client.player.getY() - lead[1];
            double dz = client.player.getZ() - lead[2];
            f.dist = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        StringBuilder sb = new StringBuilder();
        if (parts != null) {
            for (Map.Entry<String, Integer> e : parts.entrySet()) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(e.getValue()).append("x ").append(e.getKey());
            }
        }
        f.parts = sb.toString();
        return f;
    }

    public static void onTick(MinecraftClient client) {
        try {
            tickCounter++;
            if (client.player == null || client.world == null) {
                scanQueue.clear();
                pending.clear();
                entityLeaks.clear();
                return;
            }

            int budget = PerfBoost.scanBudget();
            int processed = 0;
            while (!scanQueue.isEmpty() && processed < budget) {
                Long key = scanQueue.pollFirst();
                if (key == null) break;
                WorldChunk chunk = client.world.getChunkManager().getWorldChunk(
                        ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key));
                if (chunk != null && !chunk.isEmpty()) {
                    scan(client.world, chunk);
                    processed++;
                }
            }

            if (DominatorConfig.deepslateEnabled && DominatorConfig.dsLeaks
                    && DominatorConfig.dsEntityLeaks && tickCounter % 40 == 0) {
                refreshEntityLeaks(client);
            }
            if (pending.isEmpty()) return;
            if (!DominatorConfig.deepslateEnabled) {
                pending.clear();
                return;
            }
            Iterator<Pending> it = pending.iterator();
            while (it.hasNext()) {
                Pending p = it.next();
                if (tickCounter < p.due) continue;
                it.remove();
                evaluateLatePaint(client, p);
            }
        } catch (Throwable t) { fail(t); }
    }

    private static void refreshEntityLeaks(MinecraftClient client) {
        entityLeaks.clear();
        ClientWorld w = client.world;
        int hideY = DominatorConfig.dsHideBelowY;
        for (Entity e : w.getEntities()) {
            if (e == client.player || e.getY() > hideY) continue;
            long key = ChunkPos.toLong(e.getBlockX() >> 4, e.getBlockZ() >> 4);
            int add = e instanceof PlayerEntity ? 4 : 2;
            Integer cur = entityLeaks.get(key);
            entityLeaks.put(key, (cur == null ? 0 : cur) + add);
        }
    }

    private static void evaluateLatePaint(MinecraftClient client, Pending p) {
        if (client.world == null) return;
        WorldChunk chunk = client.world.getChunkManager().getWorldChunk(
                ChunkPos.getPackedX(p.chunkKey), ChunkPos.getPackedZ(p.chunkKey));
        if (chunk == null || chunk.isEmpty()) return;
        int hideY = DominatorConfig.dsHideBelowY;
        int bottom = client.world.getBottomY();
        int solid = 0, ds = 0;
        ChunkSection[] sections = chunk.getSectionArray();
        for (int sIdx = 0; sIdx < sections.length; sIdx++) {
            ChunkSection sec = sections[sIdx];
            if (sec == null || sec.isEmpty()) continue;
            int secBaseY = bottom + (sIdx << 4);
            if (secBaseY > hideY) break;
            for (int sy = 0; sy < 16; sy++) {
                if (secBaseY + sy > hideY) break;
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        BlockState st = sec.getBlockState(x, sy, z);
                        if (st.isAir()) continue;
                        solid++;
                        if (st.getBlock() == Blocks.DEEPSLATE) ds++;
                    }
                }
            }
        }
        if (solid > 4000 && ((double) ds / Math.max(1, solid)) > 0.97) {
            paintFloods++;
        }
    }
}
