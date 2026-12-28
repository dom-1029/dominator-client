package gg.dominator;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Items;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;

public final class AutoTotem {
    private static final int OFFHAND_HANDLER_SLOT = 45;

    private static int phase = 0;        // 0 idle, 1 totem on cursor, 2 returning old offhand item
    private static int pickupSlot = -1;
    private static long nextActionAt = 0L;
    private static long nextCheckAt = 0L;
    private static boolean hadTotem = false;
    private static int errors = 0;
    public static int swaps = 0;

    private AutoTotem() {}

    private static void fail(Throwable t) {
        if (errors++ < 3) DominatorClient.log("totem error: " + t);
    }

    private static void reset() {
        phase = 0;
        pickupSlot = -1;
        nextActionAt = 0L;
        nextCheckAt = 0L;
        hadTotem = false;
    }

    private static long gap() {
        double d = Math.max(50.0, DominatorConfig.totemDelayMs);
        return (long) (50.0 + Math.random() * Math.max(0.0, d - 50.0));
    }

    public static void onTick(MinecraftClient client) {
        try { tick(client); } catch (Throwable t) { fail(t); }
    }

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity me = client.player;
        if (me == null || client.world == null || client.interactionManager == null) { reset(); return; }

        long now = System.currentTimeMillis();
        boolean offhandTotem = me.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING);

        if (hadTotem && !offhandTotem) {
            DominatorClient.log("[totem] popped - refilling offhand");
        }
        hadTotem = offhandTotem;

        // Abort mid-swap if another container screen opened so we don't desync syncId
        if (client.currentScreen != null || me.currentScreenHandler != me.playerScreenHandler) {
            if (phase != 0) {
                phase = 0;
                pickupSlot = -1;
            }
            return;
        }

        // Finish a swap already in flight even if the module was toggled off
        if (phase != 0) { advance(client, me, now); return; }

        if (!DominatorConfig.autoTotemEnabled) return;
        if (offhandTotem) return;
        if (now < nextCheckAt) return;
        if (DominatorConfig.totemOnlyLow && me.getHealth() > DominatorConfig.totemHealth) return;

        int invSlot = findTotem(me.getInventory());
        if (invSlot < 0) return;
        startSwap(client, me, invSlot, now);
    }

    private static int findTotem(PlayerInventory inv) {
        for (int i = 0; i < 36; i++) {
            if (inv.getStack(i).isOf(Items.TOTEM_OF_UNDYING)) return i; // hotbar (0-8) first, then main
        }
        return -1;
    }

    private static void startSwap(MinecraftClient client, ClientPlayerEntity me, int invSlot, long now) {
        PlayerScreenHandler h = me.playerScreenHandler;

        if (invSlot < 9) {
            // F-key swap: target slot is offhand (45), button is hotbar index (0-8)
            click(client, me, h, OFFHAND_HANDLER_SLOT, invSlot, SlotActionType.SWAP);
            swaps++;
            nextCheckAt = now + (long) Math.max(40.0, DominatorConfig.totemDelayMs);
            return;
        }

        click(client, me, h, invSlot, 0, SlotActionType.PICKUP); // totem to cursor
        pickupSlot = invSlot;
        phase = 1;
        nextActionAt = now + gap();
    }

    private static void advance(MinecraftClient client, ClientPlayerEntity me, long now) {
        if (now < nextActionAt) return;
        PlayerScreenHandler h = me.playerScreenHandler;

        if (phase == 1) {
            click(client, me, h, OFFHAND_HANDLER_SLOT, 0, SlotActionType.PICKUP); // cursor <-> offhand
            if (h.getCursorStack().isEmpty()) {
                phase = 0;
                pickupSlot = -1;
                swaps++;
                nextCheckAt = now + (long) Math.max(40.0, DominatorConfig.totemDelayMs);
            } else {
                phase = 2;
                nextActionAt = now + gap();
            }
            return;
        }

        if (phase == 2) {
            if (!h.getCursorStack().isEmpty()) {
                click(client, me, h, pickupSlot, 0, SlotActionType.PICKUP); // return old offhand item
            }
            phase = 0;
            pickupSlot = -1;
            swaps++;
            nextCheckAt = now + (long) Math.max(40.0, DominatorConfig.totemDelayMs);
        }
    }

    private static void click(MinecraftClient client, ClientPlayerEntity me, PlayerScreenHandler h,
                              int slot, int button, SlotActionType type) {
        client.interactionManager.clickSlot(h.syncId, slot, button, type, me);
    }
}
