package gg.dominator;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.Vec3d;

public final class Detect {
    public static final class Rec {
        public String name = "";
        public long firstSeen, lastSeen;
        public double dist;
        public int x, y, z;
        public boolean facing, inView, announced;
        public String gear = "";
    }

    public static final Map<Integer, Rec> tracked = new HashMap<>();
    private static final Set<Integer> glowing = new HashSet<>();
    private static int errors = 0;

    private Detect() {}

    /**
     * Filters out local player, Freecam dummy entities, and fake client-side players.
     */
    public static boolean isRealPlayer(ClientPlayerEntity me, PlayerEntity p) {
        if (me == null || p == null || p == me) return false;
        if (p.getId() < 0) return false;
        if (p.getUuid().equals(me.getUuid())) return false;
        if (p.getName().getString().equals(me.getName().getString())) return false;
        if (me.networkHandler != null && me.networkHandler.getPlayerListEntry(p.getUuid()) == null) {
            return false;
        }
        return true;
    }

    static void fail(Throwable t) {
        if (errors++ < 3) DominatorClient.log("detect error: " + t);
    }

    public static void onTick(MinecraftClient client) {
        try { tick(client); } catch (Throwable t) { fail(t); }
    }

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity me = client.player;
        if (me == null || client.world == null) return;
        long now = System.currentTimeMillis();
        Set<Integer> seen = new HashSet<>();

        for (PlayerEntity p : client.world.getPlayers()) {
            if (!isRealPlayer(me, p)) {
                if (glowing.remove(p.getId())) {
                    p.setGlowing(false);
                }
                continue;
            }
            int id = p.getId();
            seen.add(id);
            double dx = p.getX() - me.getX();
            double dy = p.getY() - me.getY();
            double dz = p.getZ() - me.getZ();
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);

            Rec r = tracked.get(id);
            if (r == null) {
                r = new Rec();
                r.name = p.getName().getString();
                r.firstSeen = now;
                tracked.put(id, r);
                if (DominatorConfig.detectorEnabled && DominatorConfig.detectAnnounce
                        && d <= DominatorConfig.detectRadius) {
                    r.announced = true;
                    DominatorClient.log("+ " + r.name + " @ " + Math.round(d) + "m ("
                            + p.getBlockX() + ", " + p.getBlockY() + ", " + p.getBlockZ() + ")");
                }
            }
            if (DominatorConfig.detectorEnabled && !r.announced && DominatorConfig.detectAnnounce
                    && d <= DominatorConfig.detectRadius) {
                r.announced = true;
                DominatorClient.log("+ " + r.name + " @ " + Math.round(d) + "m ("
                        + p.getBlockX() + ", " + p.getBlockY() + ", " + p.getBlockZ() + ")");
            }
            r.lastSeen = now;
            r.dist = d;
            r.x = p.getBlockX();
            r.y = p.getBlockY();
            r.z = p.getBlockZ();
            r.gear = gearOf(p);
            r.facing = facingUs(p, me);
            r.inView = inView(me, p);

            if (DominatorConfig.espEnabled && DominatorConfig.playerGlow && d <= DominatorConfig.detectRadius) {
                p.setGlowing(true);
                glowing.add(id);
            } else if (glowing.contains(id)) {
                p.setGlowing(false);
                glowing.remove(id);
            }
        }

        Iterator<Map.Entry<Integer, Rec>> it = tracked.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Rec> e = it.next();
            Rec r = e.getValue();
            if (seen.contains(e.getKey()) && now - r.lastSeen < 3000) continue;
            it.remove();
            glowing.remove(e.getKey());
            if (r.announced) {
                DominatorClient.log("- " + r.name + " (gone after "
                        + ((now - r.firstSeen) / 1000) + "s)");
            }
        }
    }

    private static String gearOf(PlayerEntity p) {
        StringBuilder sb = new StringBuilder();
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack s = p.getEquippedStack(slot);
            if (s == null || s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Registries.ITEM.getId(s.getItem()).getPath());
        }
        return sb.toString();
    }

    private static boolean facingUs(PlayerEntity p, PlayerEntity me) {
        double yr = Math.toRadians(p.getYaw());
        double pr = Math.toRadians(p.getPitch());
        double c = Math.cos(pr);
        double lx = -Math.sin(yr) * c, ly = -Math.sin(pr), lz = Math.cos(yr) * c;
        Vec3d to = me.getEyePos().subtract(p.getEyePos());
        double len = to.length();
        if (len < 0.01) return true;
        return (lx * to.x + ly * to.y + lz * to.z) / len > 0.97;
    }

    private static boolean inView(ClientPlayerEntity me, PlayerEntity p) {
        double yr = Math.toRadians(me.getYaw());
        double pr = Math.toRadians(me.getPitch());
        double c = Math.cos(pr);
        double lx = -Math.sin(yr) * c, ly = -Math.sin(pr), lz = Math.cos(yr) * c;
        Vec3d to = p.getEyePos().subtract(me.getEyePos());
        double len = to.length();
        if (len < 0.01) return true;
        return (lx * to.x + ly * to.y + lz * to.z) / len > 0.85;
    }
}
