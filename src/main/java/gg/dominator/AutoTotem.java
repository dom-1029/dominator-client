package gg.dominator;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;

public final class AutoTotem {
    private static final int OFFHAND = 45;      // PlayerScreenHandler offhand slot
    private static final int SLOT_LO = 9;       // first main-inventory handler slot
    private static final int SLOT_HI = 44;      // last hotbar handler slot (36..44 = inv 0..8)

    private static int origin = -1;
    private static long nextActAt = 0L;
    private static long nextCheckAt = 0L;
    private static long lastRefillAt = 0L;
    private static long pendingSince = 0L;
    private static String pendingSig = "";
    private static int stalls = 0;
    private static int rollbacks = 0;
    private static int errors = 0;
    private static boolean hadTotem = false;

    public static int swaps = 0;
    public static int refills = 0;

    private AutoTotem() {}

    private static void fail(Throwable t) {
        if (errors++ < 3) DominatorClient.log("totem error: " + t);
    }

    private static void reset() {
        origin = -1;
        pendingSince = 0L;
        pendingSig = "";
        stalls = 0;
    }

    private static long gap() {
        double d = Math.max(60.0, DominatorConfig.totemDelayMs);
        return (long) (60.0 + Math.random() * Math.max(0.0, d - 60.0));
    }

    private static String sig(PlayerScreenHandler h, ClientPlayerEntity me) {
        ItemStack c = h.getCursorStack();
        ItemStack o = me.getOffHandStack();
        return c.getItem() + "x" + c.getCount() + "|" + o.getItem() + "x" + o.getCount() + "|" + origin;
    }

    private static void arm(long now, PlayerScreenHandler h, ClientPlayerEntity me) {
        String s = sig(h, me);
        if (pendingSince > 0 && s.equals(pendingSig)) {
            if (now - pendingSince > 700L) {
                stalls++;
                if (stalls == 1) DominatorClient.log("[totem] click didn't land - retrying");
                if (stalls >= 4) {
                    DominatorClient.log("[totem] stuck, backing off 1.5s");
                    nextCheckAt = now + 1500L;
                    reset();
                    return;
                }
            }
        } else {
            pendingSince = now;
            pendingSig = s;
            stalls = 0;
        }
        nextActAt = now + gap();
    }

    private static void closeInventoryPacket(ClientPlayerEntity me, PlayerScreenHandler h) {
        if (me.networkHandler != null) {
            me.networkHandler.sendPacket(new CloseHandledScreenC2SPacket(h.syncId));
        }
    }

    private static void done(ClientPlayerEntity me, PlayerScreenHandler h, long now) {
        closeInventoryPacket(me, h);
        reset();
        lastRefillAt = now;
        nextActAt = now + gap();
        nextCheckAt = now + Math.max(80L, (long) DominatorConfig.totemDelayMs);
    }

    private static void click(MinecraftClient client, ClientPlayerEntity me, PlayerScreenHandler h,
                              int slot, int button, SlotActionType type) {
        client.interactionManager.clickSlot(h.syncId, slot, button, type, me);
    }

    public static void onTick(MinecraftClient client) {
        try { tick(client); } catch (Throwable t) { fail(t); }
    }

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity me = client.player;
        if (me == null || client.world == null || client.interactionManager == null) {
            reset();
            hadTotem = false;
            rollbacks = 0;
            return;
        }

        long now = System.currentTimeMillis();
        PlayerScreenHandler h = me.playerScreenHandler;
        boolean ownHandler = me.currentScreenHandler == h;
        boolean offhandTotem = me.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING);

        if (hadTotem && !offhandTotem && ownHandler) {
            // If offhand lost its totem within 450ms of our refill, the server rolled it back
            if (now - lastRefillAt < 450L) {
                rollbacks++;
                long backoff = Math.min(1500L, 300L * rollbacks);
                DominatorClient.log("[totem] server rollback detected - waiting " + backoff + "ms");
                nextCheckAt = now + backoff;
                reset();
            } else {
                rollbacks = 0;
                DominatorClient.log("[totem] popped - refilling");
            }
        }
        hadTotem = offhandTotem;

        // Hands off whenever any GUI (including InventoryScreen) or container is open
        if (!ownHandler || client.currentScreen != null) {
            reset();
            return;
        }

        // ── finish whatever is already in flight, read straight from the cursor ──
        ItemStack cursor = h.getCursorStack();
        if (!cursor.isEmpty()) {
            boolean cursorTotem = cursor.isOf(Items.TOTEM_OF_UNDYING);

            if (cursorTotem && !offhandTotem) {
                if (now >= nextActAt) {
                    click(client, me, h, OFFHAND, 0, SlotActionType.PICKUP);
                    swaps++;
                    arm(now, h, me);
                }
                return;
            }

            // some other item is on the cursor - put it back
            if (now >= nextActAt) {
                int dest = putbackSlot(h, cursor);
                if (dest >= 0) {
                    click(client, me, h, dest, 0, SlotActionType.PICKUP);
                    arm(now, h, me);
                } else {
                    DominatorClient.log("[totem] inventory full - leaving item on cursor");
                    reset();
                }
            }
            return;
        }

        if (offhandTotem) {
            if (origin != -1) {
                refills++;
                done(me, h, now);
            }
            return;
        }

        // ── nothing on cursor, no totem in offhand: start a refill ──
        if (!DominatorConfig.autoTotemEnabled) return;
        if (now < nextCheckAt) return;
        if (DominatorConfig.totemOnlyLow && me.getHealth() > DominatorConfig.totemHealth) return;

        int inv = findTotem(me.getInventory());
        if (inv < 0) return;

        // 1. Hotbar totem: single SWAP click on offhand (same as pressing F)
        if (inv < 9) {
            click(client, me, h, OFFHAND, inv, SlotActionType.SWAP);
            swaps++;
            refills++;
            done(me, h, now);
            return;
        }

        // 2. Main inventory totem & empty offhand: single QUICK_MOVE (Shift-Click) straight to offhand
        if (me.getOffHandStack().isEmpty()) {
            click(client, me, h, inv, 0, SlotActionType.QUICK_MOVE);
            swaps++;
            if (me.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                refills++;
                done(me, h, now);
                return;
            }
        }

        // 3. Fallback when offhand has a non-totem item: 2-step PICKUP swap
        click(client, me, h, inv, 0, SlotActionType.PICKUP);
        origin = inv;
        arm(now, h, me);
    }

    private static int findTotem(PlayerInventory inv) {
        for (int i = 0; i < 36; i++) {
            if (inv.getStack(i).isOf(Items.TOTEM_OF_UNDYING)) return i;  // hotbar first
        }
        return -1;
    }

    private static int putbackSlot(PlayerScreenHandler h, ItemStack cursor) {
        if (origin >= SLOT_LO && origin <= SLOT_HI) {
            ItemStack cur = h.getSlot(origin).getStack();
            if (cur.isEmpty() || (ItemStack.areItemsEqual(cur, cursor)
                    && cur.getCount() + cursor.getCount() <= cur.getMaxCount())) {
                return origin;
            }
        }
        for (int s = SLOT_LO; s <= SLOT_HI; s++) {
            if (h.getSlot(s).getStack().isEmpty()) return s;
        }
        for (int s = SLOT_LO; s <= SLOT_HI; s++) {
            ItemStack st = h.getSlot(s).getStack();
            if (!st.isEmpty() && ItemStack.areItemsEqual(st, cursor)
                    && st.getCount() + cursor.getCount() <= st.getMaxCount()) {
                return s;
            }
        }
        return -1;
    }
}
