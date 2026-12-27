package gg.dominator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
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

    private static final String[][] SHADOW_RULES = {
        { "shulker_box", "6" }, { "ender_chest", "4" }, { "chest", "3" }, { "barrel", "3" },
        { "hopper", "2" }, { "dispenser", "2" }, { "dropper", "2" },
        { "furnace", "2" }, { "enchanting_table", "3" }, { "brewing_stand", "2" }, { "smithing_table", "2" },
        { "anvil", "2" }, { "cauldron", "1" }, { "spawner", "3" }, { "beacon", "4" },
        { "respawn_anchor", "3" }, { "lodestone", "2" }, { "player_head", "2" }, { "skull", "2" },
        { "obsidian", "1" }, { "deepslate_bricks", "1" }, { "deepslate_tiles", "1" },
        { "polished_deepslate", "1" }, { "chiseled_deepslate", "1" },
        { "piston", "1" }, { "redstone_block", "1" }, { "observer", "1" },
        { "glowstone", "1" }, { "sea_lantern", "1" }, { "shroomlight", "1" }
    };

    private static final String[][] LEAK_RULES = {
        { "shulker_box", "5" }, { "chest", "4" }, { "barrel", "4" }, { "ender_chest", "3" },
        { "hopper", "2" }, { "furnace", "2" }, { "anvil", "2" }, { "spawner", "4" },
        { "obsidian", "2" }, { "deepslate_bricks", "2" }, { "deepslate_tiles", "2" },
        { "polished_deepslate", "2" }, { "chiseled_deepslate", "2" },
        { "cobblestone", "1" }, { "cobbled_deepslate", "1" }, { "end_stone", "2" },
        { "stairs", "1" }, { "slab", "1" }, { "glass", "1" }, { "iron_bars", "1" },
        { "chain", "1" }, { "ladder", "1" }, { "scaffolding", "1" }, { "rail", "1" },
        { "redstone_block", "2" }, { "piston", "2" }, { "beacon", "4" }, { "respawn_anchor", "3" },
        { "player_head", "2" }, { "skull", "2" }, { "glowstone", "1" }, { "sea_lantern", "1" }
    };

    private static final String[] NATURAL = {
        "air", "stone", "granite", "diorite", "andesite", "tuff", "deepslate", "dirt", "gravel",
        "sand", "clay", "bedrock", "water", "lava", "_ore", "sculk", "copper", "calcite",
        "basalt", "amethyst", "dripstone", "moss", "mud", "snow", "ice", "pointed", "geode",
        "leaves", "grass", "vine", "roots", "cave_", "trial_spawner", "vault", "budding"
    };

    private static IdentityHashMap<Block, Integer> baseW, shadowW, leakW;
    private static IdentityHashMap<Block, String> names;
    private static final Map<String, Integer> entityLeaks = new HashMap<>();

    private static final class Pending {
        final WorldChunk chunk;
        final String dim;
        final int cx, cz, due;
        Pending(WorldChunk chunk, String dim, int cx, int cz, int due) {
            this.chunk = chunk; this.dim = dim; this.cx = cx; this.cz = cz; this.due = due;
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
            int bw = ruleWeight(SHADOW_RULES, n, 0);
            if (bw > 0) baseW.put(b, bw);
            shadowW.put(b, ruleWeight(SHADOW_RULES, n, 0));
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
        int w = ruleWeight(LEAK_RULES, name, 0);
        if (w > 0) return w;
        for (String nat : NATURAL) if (name.contains(nat)) return 0;
        return 1;
    }

    public static void onChunkLoad(ClientWorld world, WorldChunk chunk) {
        try { scan(world, chunk); } catch (Throwable t) { fail(t); }
    }

    private static void scan(ClientWorld world, WorldChunk chunk) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (world == null || chunk == null || client.world != world) return;
        if (!DominatorConfig.baseFinderEnabled && !DominatorConfig.deepslateEnabled) return;
        ensureTables();

        int cx = chunk.getPos().x;
        int cz = chunk.getPos().z;
        String dim = world.getRegistryKey().getValue().toString();
        int bottom = world.getBottomY();
        int top = world.getBottomY() + world.getHeight() - 1;
        int hideY = DominatorConfig.dsHideBelowY;
        int maxY = DominatorConfig.dsMaxY;
        boolean ds = DominatorConfig.deepslateEnabled;
        boolean bf = DominatorConfig.baseFinderEnabled;
        int yTop = bf ? top : Math.max(maxY, hideY);

        Map<String, Integer> baseParts = new HashMap<>();
        Map<String, Integer> shadowParts = new HashMap<>();
        Map<String, Integer> leakParts = new HashMap<>();
        int baseScore = 0, shadowScore = 0, leakScore = 0;
        int[] baseLead = new int[3], shadowLead = new int[3], leakLead = new int[3];
        int solidBelow = 0, deepslateBelow = 0;

        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int y = bottom; y <= yTop; y++) {
            boolean underHide = y <= hideY;
            boolean inShadow = y <= maxY;
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    BlockState st = chunk.getBlockState(pos.set(x, y, z));
                    if (st.isAir()) continue;
                    Block b = st.getBlock();
                    String name = names.get(b);
                    if (name == null) continue;
                    if (bf) {
                        Integer w = baseW.get(b);
                        if (w != null && w > 0) {
                            baseScore += w;
                            addHit(baseParts, name);
                            if (baseLead[0] == 0 && baseLead[1] == 0 && baseLead[2] == 0) {
                                baseLead[0] = (cx << 4) + x; baseLead[1] = y; baseLead[2] = (cz << 4) + z;
                            }
                        }
                    }
                    if (ds) {
                        if (underHide) {
                            solidBelow++;
                            if (name.equals("deepslate")) deepslateBelow++;
                        }
                        if (inShadow) {
                            Integer w = shadowW.get(b);
                            if (w != null && w > 0) {
                                shadowScore += w;
                                addHit(shadowParts, name);
                                if (shadowLead[0] == 0 && shadowLead[1] == 0 && shadowLead[2] == 0) {
                                    shadowLead[0] = (cx << 4) + x; shadowLead[1] = y; shadowLead[2] = (cz << 4) + z;
                                }
                            }
                        }
                        if (underHide && DominatorConfig.dsLeaks) {
                            Integer w = leakW.get(b);
                            if (w != null && w > 0) {
                                leakScore += w;
                                addHit(leakParts, name);
                                if (leakLead[0] == 0 && leakLead[1] == 0 && leakLead[2] == 0) {
                                    leakLead[0] = (cx << 4) + x; leakLead[1] = y; leakLead[2] = (cz << 4) + z;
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
                    Integer ent = entityLeaks.get(dim + "|" + cx + "|" + cz);
                    if (ent != null && ent > 0) { leakScore += ent; addHit(leakParts, "entity", ent); }
                }
            }
        }

        if (bf && baseScore >= DominatorConfig.baseMinScore) {
            Find f = build(client, dim, cx, cz, baseScore, "base", baseParts, baseLead, maskedNow);
            baseFinds.add(f);
            if (baseFinds.size() > 200) baseFinds.remove(0);
            DominatorClient.log("[base] " + baseScore + " @ " + baseLead[0] + ", " + baseLead[1] + ", " + baseLead[2] + " " + f.parts);
        }

        if (ds) {
            if (DominatorConfig.dsShadow && shadowScore >= DominatorConfig.dsMinScore) {
                shadowHits++;
                Find f = build(client, dim, cx, cz, shadowScore, maskedNow ? "shadow (pre-masked)" : "shadow", shadowParts, shadowLead, maskedNow);
                deepFinds.add(f);
                DominatorClient.log("[deep] " + f.source + " " + shadowScore + " @ " + shadowLead[0] + ", " + shadowLead[1] + ", " + shadowLead[2] + " " + f.parts);
            }
            if (DominatorConfig.dsLeaks && leakScore >= DominatorConfig.dsMinScore) {
                leakHits++;
                Find f = build(client, dim, cx, cz, leakScore, "leaks", leakParts, leakLead, false);
                deepFinds.add(f);
                DominatorClient.log("[deep] leaks " + leakScore + " @ " + leakLead[0] + ", " + leakLead[1] + ", " + leakLead[2] + " " + f.parts);
            }
            if (deepFinds.size() > 200) while (deepFinds.size() > 200) deepFinds.remove(0);
            if (!maskedNow) {
                pending.add(new Pending(chunk, dim, cx, cz, tickCounter + 40));
                if (pending.size() > 64) pending.remove(0);
            }
        }
    }

    private static void addHit(Map<String, Integer> parts, String name) {
        Integer c = parts.get(name);
        parts.put(name, c == null ? 1 : c + 1);
    }

    private static void addHit(Map<String, Integer> parts, String name, int count) {
        Integer c = parts.get(name);
        parts.put(name, (c == null ? 0 : c) + count);
    }

    private static Find build(MinecraftClient client, String dim, int cx, int cz, int score,
                              String source, Map<String, Integer> parts, int[] lead, boolean masked) {
        Find f = new Find();
        f.time = System.currentTimeMillis();
        f.dim = dim;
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
        for (Map.Entry<String, Integer> e : parts.entrySet()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(e.getValue()).append("x ").append(e.getKey());
        }
        f.parts = sb.toString();
        return f;
    }

    public static void onTick(MinecraftClient client) {
        try {
            tickCounter++;
            if (client.player == null || client.world == null) return;
            if (DominatorConfig.deepslateEnabled && DominatorConfig.dsLeaks
                    && DominatorConfig.dsEntityLeaks && tickCounter % 40 == 0) {
                refreshEntityLeaks(client);
            }
            if (pending.isEmpty()) return;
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
        Map<String, Integer> next = new HashMap<>();
        ClientWorld w = client.world;
        String dim = w.getRegistryKey().getValue().toString();
        int hideY = DominatorConfig.dsHideBelowY;
        for (Entity e : w.getEntities()) {
            if (e == client.player || e.getY() > hideY) continue;
            int cx = e.getBlockX() >> 4;
            int cz = e.getBlockZ() >> 4;
            String key = dim + "|" + cx + "|" + cz;
            int add = e instanceof PlayerEntity ? 4 : 2;
            Integer cur = next.get(key);
            next.put(key, (cur == null ? 0 : cur) + add);
        }
        entityLeaks.clear();
        entityLeaks.putAll(next);
    }

    private static void evaluateLatePaint(MinecraftClient client, Pending p) {
        if (client.world == null || p.chunk == null) return;
        int hideY = DominatorConfig.dsHideBelowY;
        int bottom = client.world.getBottomY();
        int solid = 0, ds = 0;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int y = bottom; y <= hideY; y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    BlockState st = p.chunk.getBlockState(pos.set(x, y, z));
                    if (st.isAir()) continue;
                    solid++;
                    if (st.getBlock() == net.minecraft.block.Blocks.DEEPSLATE) ds++;
                }
            }
        }
        if (solid > 4000 && ((double) ds / Math.max(1, solid)) > 0.97) {
            paintFloods++;
            DominatorClient.log("[deep] chunk " + p.cx + ", " + p.cz + " got painted over after load");
        }
    }
}
