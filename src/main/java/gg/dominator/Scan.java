package gg.dominator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvents;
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
    public static int chunksScanned, chunksPreMasked, shadowHits, leakHits, paintFloods;

    private static final Deque<Long> scanQueue = new ArrayDeque<>(32);
    private static final Set<BlockPos> stasisFlagged = ConcurrentHashMap.newKeySet();
    private static final Set<BlockPos> soundFlagged = ConcurrentHashMap.newKeySet();
    private static final Map<BlockPos, Integer> bubbleCounts = new ConcurrentHashMap<>();
    private static final Map<BlockPos, Integer> soundCounts = new ConcurrentHashMap<>();

    private static final String[][] STASH_RULES = {
        { "shulker_box", "8" }, { "ender_chest", "5" }, { "chest", "3" }, { "barrel", "3" },
        { "hopper", "2" }, { "spawner", "6" }, { "beacon", "6" },
        { "respawn_anchor", "4" }, { "enchanting_table", "3" }, { "brewing_stand", "2" },
        { "anvil", "2" }, { "player_head", "3" }
    };

    private static final String[][] BYPASS_RULES = {
        { "crafting_table", "4" }, { "furnace", "3" }, { "smoker", "3" }, { "blast_furnace", "3" },
        { "smithing_table", "3" }, { "grindstone", "3" }, { "stonecutter", "3" }, { "loom", "3" },
        { "cartography_table", "3" }, { "lectern", "3" }, { "composter", "2" }, { "_bed", "5" },
        { "respawn_anchor", "5" }, { "lodestone", "5" }, { "conduit", "5" }, { "jukebox", "4" },
        { "note_block", "3" }, { "bookshelf", "3" }, { "chiseled_bookshelf", "3" },
        { "scaffolding", "3" }, { "ladder", "2" }, { "torch", "2" }, { "lantern", "2" },
        { "sea_lantern", "3" }, { "glowstone", "2" }, { "shroomlight", "2" }, { "end_rod", "4" },
        { "glass", "2" }, { "tinted_glass", "3" }, { "iron_bars", "2" }, { "chain", "2" },
        { "cobblestone", "1" }, { "cobbled_deepslate", "1" }, { "stone_bricks", "2" },
        { "deepslate_bricks", "2" }, { "deepslate_tiles", "2" }, { "polished_", "1" },
        { "planks", "2" }, { "_slab", "1" }, { "_stairs", "1" }, { "_door", "3" },
        { "_trapdoor", "2" }, { "_fence", "2" }, { "_wall", "1" }, { "carpet", "2" },
        { "concrete", "2" }, { "terracotta", "2" }, { "wool", "2" }, { "obsidian", "2" },
        { "crying_obsidian", "3" }, { "redstone", "2" }, { "piston", "3" }, { "observer", "3" },
        { "repeater", "3" }, { "comparator", "3" }, { "dispenser", "3" }, { "dropper", "3" },
        { "farmland", "3" }, { "sugar_cane", "2" }, { "bamboo", "2" }, { "kelp", "2" }
    };

    private static final String[] NATURAL = {
        "air", "stone", "granite", "diorite", "andesite", "tuff", "deepslate", "dirt", "gravel",
        "sand", "clay", "bedrock", "water", "lava", "_ore", "sculk", "copper", "calcite",
        "basalt", "amethyst", "dripstone", "moss", "mud", "snow", "ice", "pointed", "geode",
        "leaves", "grass", "vine", "roots", "cave_", "trial_spawner", "vault", "budding",
        "netherrack", "blackstone", "quartz", "magma", "soul_", "end_stone", "purpur",
        "chorus", "prismarine", "log", "wood", "rail", "minecart", "web", "cobweb", "infested_"
    };

    private static IdentityHashMap<Block, Integer> baseW, bypassW;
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

    public static void clearFinds() {
        baseFinds.clear();
        stasisFlagged.clear();
        soundFlagged.clear();
        bubbleCounts.clear();
        soundCounts.clear();
        DominatorClient.log("Cleared all flagged finds and waypoints.");
    }

    public static void onPacketReceive(Object packet) {
        if (!DominatorConfig.deepslateEnabled) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null) return;

        int maxY = DominatorConfig.dsMaxY;

        if (DominatorConfig.dsEntityLeaks && packet instanceof EntitySpawnS2CPacket spawn) {
            if (spawn.getEntityType() == EntityType.ENDER_PEARL) {
                BlockPos pos = BlockPos.ofFloored(spawn.getX(), spawn.getY(), spawn.getZ());
                flagStasis(client, pos, "Ender Pearl", 25);
            }
        }

        if (DominatorConfig.dsEntityLeaks && packet instanceof ParticleS2CPacket particle) {
            if (particle.getY() <= maxY && particle.getParameters().getType() == ParticleTypes.BUBBLE_COLUMN_UP) {
                BlockPos pos = BlockPos.ofFloored(particle.getX(), particle.getY(), particle.getZ());
                int count = bubbleCounts.merge(pos, 1, Integer::sum);
                if (count >= 8) {
                    flagStasis(client, pos, "Bubble Column", 18);
                }
            }
        }

        if (DominatorConfig.soundRadarEnabled && packet instanceof PlaySoundS2CPacket sound) {
            if (sound.getY() > maxY) return;
            var snd = sound.getSound().value();
            BlockPos pos = BlockPos.ofFloored(sound.getX(), sound.getY(), sound.getZ());

            if (snd == SoundEvents.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT) {
                flagStasis(client, pos, "Bubble Sound", 16);
                return;
            }

            String farmType = null;
            if (snd == SoundEvents.BLOCK_PISTON_EXTEND || snd == SoundEvents.BLOCK_PISTON_CONTRACT) {
                farmType = "Piston Farm";
            } else if (snd == SoundEvents.BLOCK_DISPENSER_DISPENSE || snd == SoundEvents.BLOCK_DISPENSER_LAUNCH) {
                farmType = "Dispenser Farm";
            } else if (snd == SoundEvents.ENTITY_MINECART_RIDING) {
                farmType = "Hopper Minecart";
            } else if (snd == SoundEvents.ENTITY_VILLAGER_AMBIENT || snd == SoundEvents.ENTITY_VILLAGER_TRADE) {
                farmType = "Villager Hall";
            }

            if (farmType != null) {
                BlockPos bucket = new BlockPos(pos.getX() & ~3, pos.getY() & ~3, pos.getZ() & ~3);
                int hits = soundCounts.merge(bucket, 1, Integer::sum);
                if (hits >= DominatorConfig.soundThreshold && soundFlagged.add(bucket)) {
                    flagStasis(client, pos, farmType, 20);
                }
            }
        }
    }

    private static void flagStasis(MinecraftClient client, BlockPos pos, String label, int score) {
        if (!stasisFlagged.add(pos)) return;
        client.execute(() -> {
            if (client.world == null) return;
            String dim = client.world.getRegistryKey().getValue().toString();
            int cx = pos.getX() >> 4;
            int cz = pos.getZ() >> 4;
            Map<String, Integer> parts = new HashMap<>();
            parts.put(label, 1);

            Find f = build(client, dim, cx, cz, score, "STASIS", parts,
                    new int[]{ pos.getX(), pos.getY(), pos.getZ() }, true);
            baseFinds.add(f);
            if (baseFinds.size() > 100) baseFinds.remove(0);

            leakHits++;
            shadowHits++;
            WebhookAlert.sendFind(f);
            DominatorClient.log("Stasis/Radar (" + label + ") @ " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ());
        });
    }

    private static void ensureTables() {
        if (names != null) return;
        names = new IdentityHashMap<>();
        baseW = new IdentityHashMap<>();
        bypassW = new IdentityHashMap<>();
        for (Block b : Registries.BLOCK) {
            String n = Registries.BLOCK.getId(b).getPath();
            names.put(b, n);
            int bw = ruleWeight(STASH_RULES, n, 0);
            if (bw > 0) baseW.put(b, bw);
            bypassW.put(b, bypassWeight(n));
        }
    }

    private static int ruleWeight(String[][] rules, String name, int fallback) {
        int best = fallback;
        for (String[] r : rules) {
            if (name.contains(r[0])) best = Math.max(best, Integer.parseInt(r[1]));
        }
        return best;
    }

    private static int bypassWeight(String name) {
        int stashW = ruleWeight(STASH_RULES, name, 0);
        if (stashW > 0) return stashW;
        int playerBlockW = ruleWeight(BYPASS_RULES, name, 0);
        if (playerBlockW > 0) return playerBlockW;
        for (String nat : NATURAL) {
            if (name.contains(nat)) return 0;
        }
        return 1;
    }

    public static void onChunkLoad(ClientWorld world, WorldChunk chunk) {
        if (world == null || chunk == null) return;
        if (!DominatorConfig.baseFinderEnabled && !DominatorConfig.deepslateEnabled) return;
        if (scanQueue.size() < 32) {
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
        boolean pb = DominatorConfig.deepslateEnabled;
        boolean bf = DominatorConfig.baseFinderEnabled;
        int yTop = bf ? (bottom + world.getHeight() - 1) : Math.max(maxY, hideY);

        Map<String, Integer> baseParts = bf ? new HashMap<>() : null;
        Map<String, Integer> bypassParts = pb ? new HashMap<>() : null;
        int baseScore = 0, bypassScore = 0;
        int[] baseLead = new int[3], bypassLead = new int[3];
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
                boolean inBypassZone = y <= maxY;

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
                        if (pb) {
                            if (underHide) {
                                solidBelow++;
                                if (b == Blocks.DEEPSLATE) deepslateBelow++;
                            }
                            if (inBypassZone && DominatorConfig.dsLeaks) {
                                Integer w = bypassW.get(b);
                                if (w != null && w > 0) {
                                    bypassScore += w;
                                    addHit(bypassParts, names.get(b));
                                    if (bypassLead[0] == 0 && bypassLead[1] == 0 && bypassLead[2] == 0) {
                                        bypassLead[0] = (cx << 4) + x; bypassLead[1] = y; bypassLead[2] = (cz << 4) + z;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        boolean maskedNow = false;
        if (pb) {
            chunksScanned++;
            maskedNow = solidBelow > 4000 && ((double) deepslateBelow / Math.max(1, solidBelow)) > 0.97;
            if (maskedNow) chunksPreMasked++;

            if (DominatorConfig.dsLeaks) {
                int be = 0;
                for (BlockPos bp : chunk.getBlockEntities().keySet()) {
                    if (bp.getY() > maxY) continue;
                    be++;
                    if (bypassLead[0] == 0 && bypassLead[1] == 0 && bypassLead[2] == 0) {
                        bypassLead[0] = bp.getX(); bypassLead[1] = bp.getY(); bypassLead[2] = bp.getZ();
                    }
                }
                if (be > 0) {
                    bypassScore += be * 3;
                    addHit(bypassParts, "block-entity", be);
                }
                if (DominatorConfig.dsEntityLeaks) {
                    Integer ent = entityLeaks.get(chunkKey);
                    if (ent != null && ent > 0) {
                        bypassScore += ent;
                        addHit(bypassParts, "entity", ent);
                    }
                }
            }
        }

        if (bf && baseScore >= DominatorConfig.baseMinScore) {
            Find f = build(client, dim, cx, cz, baseScore, "STASH", baseParts, baseLead, maskedNow);
            baseFinds.add(f);
            if (baseFinds.size() > 100) baseFinds.remove(0);
            WebhookAlert.sendFind(f);
            DominatorClient.log("Stash (" + baseScore + " pts) @ " + baseLead[0] + ", " + baseLead[1] + ", " + baseLead[2] + " [" + f.parts + "]");
        }

        if (pb && bypassScore >= DominatorConfig.dsMinScore) {
            leakHits++;
            if (maskedNow) shadowHits++;
            Find f = build(client, dim, cx, cz, bypassScore, "BYPASS", bypassParts, bypassLead, maskedNow);
            baseFinds.add(f);
            if (baseFinds.size() > 100) baseFinds.remove(0);
            WebhookAlert.sendFind(f);
            DominatorClient.log("Player Bypass (" + bypassScore + " pts) @ " + bypassLead[0] + ", " + bypassLead[1] + ", " + bypassLead[2] + " [" + f.parts + "]");
        }

        if (pb && !maskedNow && pending.size() < 32) {
            pending.add(new Pending(chunkKey, tickCounter + 40));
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
                stasisFlagged.clear();
                soundFlagged.clear();
                bubbleCounts.clear();
                soundCounts.clear();
                return;
            }

            if (tickCounter % 100 == 0) {
                bubbleCounts.clear();
                soundCounts.clear();
            }

            int budget = Math.min(1, PerfBoost.scanBudget());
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
                    && DominatorConfig.dsEntityLeaks && tickCounter % 20 == 0) {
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
        int maxY = DominatorConfig.dsMaxY;
        for (Entity e : w.getEntities()) {
            if (e == client.player) continue;
            if (e instanceof EnderPearlEntity) {
                flagStasis(client, e.getBlockPos(), "Ender Pearl", 25);
            }
            if (e.getY() > maxY) continue;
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
