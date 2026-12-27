package gg.dominator;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

public final class Pvp {
    private static final double TRACK_RANGE = 6.5;

    private static int targetId = -1;
    private static long engageAt = 0L;
    private static long jitterAt = 0L;
    private static double jitterYaw = 0, jitterPitch = 0;
    private static long pauseUntil = 0L;
    private static double yaw = 0, pitch = 0;
    private static long nextSwingAt = 0L;
    private static int sprintRestore = 0;
    private static int errors = 0;

    private Pvp() {}

    static void fail(Throwable t) {
        if (errors++ < 3) DominatorClient.log("pvp error: " + t);
    }

    public static void onTick(MinecraftClient client) {
        try { tick(client); } catch (Throwable t) { fail(t); }
    }

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity me = client.player;
        if (me == null || client.interactionManager == null) return;
        if (!DominatorConfig.pvpEnabled) { targetId = -1; return; }

        if (sprintRestore > 0 && --sprintRestore == 0) me.setSprinting(true);

        Entity target = pickTarget(client, me);
        if (target == null) { targetId = -1; return; }

        long now = System.currentTimeMillis();
        boolean human = DominatorConfig.humanizerEnabled;

        if (targetId != target.getId()) {
            targetId = target.getId();
            yaw = me.getYaw();
            pitch = me.getPitch();
            pauseUntil = 0L;
            jitterAt = 0L;
            engageAt = now + (human ? (long) rnd(DominatorConfig.reactionMsMin, DominatorConfig.reactionMsMax) : 0L);
        }
        if (human && now < engageAt) return;

        double headY = target.getY() + target.getHeight() * 0.85;
        Vec3d eye = me.getEyePos();
        double dx = target.getX() - eye.x;
        double dy = headY - eye.y;
        double dz = target.getZ() - eye.z;

        double goalYaw = Math.toDegrees(Math.atan2(-dx, dz));
        double goalPitch = -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));

        if (human) {
            if (now >= jitterAt) {
                jitterAt = now + (long) (1000.0 / Math.max(0.1, DominatorConfig.jitterHz));
                double j = Math.toDegrees(DominatorConfig.jitterRad);
                jitterYaw = rnd(-j, j);
                jitterPitch = rnd(-j, j);
            }
            goalYaw += jitterYaw;
            goalPitch += jitterPitch;
        }

        double errYaw = wrapDeg(goalYaw - yaw);
        double errPitch = goalPitch - pitch;
        double errBefore = Math.hypot(errYaw, errPitch);

        double maxStep = DominatorConfig.pvpSmoothDeg;
        double speed = human ? maxStep * rnd(0.7, 1.0) : maxStep;
        double nextYaw = yaw + clamp(errYaw, -speed, speed);
        double nextPitch = clamp(pitch + clamp(errPitch, -speed, speed), -90.0, 90.0);

        boolean hold = false;
        if (human) {
            if (now < pauseUntil) hold = true;
            else if (errBefore <= Math.toDegrees(DominatorConfig.pvpOnTargetRad)
                    && Math.random() < DominatorConfig.pauseChance) {
                pauseUntil = now + 50L + (long) (Math.random() * 100.0);
                hold = true;
            }
        }
        if (!hold && human && Math.hypot(nextYaw - yaw, nextPitch - pitch) < DominatorConfig.minMoveDeg) hold = true;
        if (!hold) {
            yaw = nextYaw;
            pitch = nextPitch;
            me.setYaw((float) yaw);
            me.setPitch((float) pitch);
        }

        double errAfter = Math.toRadians(Math.hypot(wrapDeg(goalYaw - yaw), goalPitch - pitch));
        if (errAfter > DominatorConfig.pvpOnTargetRad) return;

        double ddx = me.getX() - target.getX();
        double ddy = me.getY() - target.getY();
        double ddz = me.getZ() - target.getZ();
        if (Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz) > DominatorConfig.pvpRange) return;
        if (human && !me.canSee(target)) return;
        if (now < nextSwingAt) return;
        if (me.getAttackCooldownProgress(0.5f) < 0.95f) return;

        double cd = 1000.0 / attackSpeed(me) * DominatorConfig.pvpCooldownPad;
        if (DominatorConfig.pvpSprintReset && me.isSprinting()) {
            me.setSprinting(false);
            sprintRestore = 2;
        }
        client.interactionManager.attackEntity(me, target);
        me.swingHand(Hand.MAIN_HAND);
        nextSwingAt = now + (long) (cd * (1.0 + (human ? Math.random() * DominatorConfig.swingJitter : 0.0)));
    }

    private static Entity pickTarget(MinecraftClient client, ClientPlayerEntity me) {
        Entity best = null;
        double bestD = TRACK_RANGE;
        for (Entity e : client.world.getPlayers()) {
            if (e == me) continue;
            double dx = e.getX() - me.getX();
            double dy = e.getY() - me.getY();
            double dz = e.getZ() - me.getZ();
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d <= bestD) { bestD = d; best = e; }
        }
        return best;
    }

    private static double attackSpeed(ClientPlayerEntity me) {
        String n = Registries.ITEM.getId(me.getMainHandStack().getItem()).getPath();
        if (n.endsWith("_sword")) return 1.6;
        if (n.endsWith("_axe")) return 0.9;
        if (n.endsWith("_pickaxe")) return 1.2;
        if (n.endsWith("_shovel")) return 1.0;
        if (n.endsWith("_hoe")) return 2.0;
        if (n.equals("trident")) return 1.1;
        if (n.equals("mace")) return 0.6;
        return 4.0;
    }

    private static double clamp(double v, double a, double b) { return v < a ? a : (v > b ? b : v); }

    private static double wrapDeg(double a) { return a - 360.0 * Math.floor((a + 180.0) / 360.0); }

    private static double rnd(double a, double b) { return a + Math.random() * Math.max(0.0, b - a); }
}
