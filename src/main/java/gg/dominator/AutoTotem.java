package gg.dominator;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;

public final class AutoTotem {
    private static final int OFFHAND = 45;      // PlayerScreenHandler offhand slot
    private static final int SLOT_LO = 9;       // first main-inventory handler slot
    private static final int SLOT_HI = 44;      // last hotbar handler slot (36..44 = inv 0..8)

    private static int origin = -1;             // handler slot the totem was picked up from
    private static long nextActAt = 0L;
    private static long nextCheckAt = 0L;
    private static long pendingSince = 0L;
    private static String pendingSig = "";
    private static int stalls = 0;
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
        double d = Math.max(50.0, DominatorConfig.totemDelayMs);
        return (long) (50.0 + Math.random() * Math.max(0.0, d - 50.0));
    }

    private static String sig(PlayerScreenHandler h, ClientPlayerEntity me) {
        ItemStack c = h.getCursorStack();
        ItemStack o = me.getOffHandStack();
        return c.getItem() + "x" + c.getCount() + "|" + o.getItem() + "x" + o.getCount() + "|" + origin;
    }

    // Track post-click state; if the server reverts it repeatedly for >700ms, back off.
    private static void arm(long now, PlayerScreenHandler h, ClientPlayerEntity me) {
        String s = sig(h, me);
        if (pendingSince > 0 && s.equals(pendingSig)) {
            if (now - pendingSince > 700L) {
                stalls++;
                if (stalls == 1) DominatorClient.log("[totem] click didn't land - retrying");
                if (stalls >= 5) {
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

    private static void done(long now) {
        reset();
        nextActAt = now + gap();
        nextCheckAt = now + Math.max(60L, (long) DominatorConfig.totemDelayMs);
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
            return;
        }

        long now = System.currentTimeMillis();
        PlayerScreenHandler h = me.playerScreenHandler;
        boolean ownHandler = me.currentScreenHandler == h;
        boolean offhandTotem = me.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING);

        if (hadTotem && !offhandTotem && ownHandler) {
            DominatorClient.log("[totem] popped - refilling");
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
            if (origin != -1) refills++;
            reset();
            return;
        }

        // ── nothing on cursor, no totem in offhand: start a refill ──
        if (!DominatorConfig.autoTotemEnabled) return;
        if (now < nextCheckAt) return;
        if (DominatorConfig.totemOnlyLow && me.getHealth() > DominatorConfig.totemHealth) return;

        int inv = findTotem(me.getInventory());
        if (inv < 0) return;

        if (inv < 9) {
            // hotbar totem: one SWAP click on the offhand slot - same as pressing F
            click(client, me, h, OFFHAND, inv, SlotActionType.SWAP);
            swaps++;
            refills++;
            done(now);
            return;
        }

        // main inventory: inv index 9..35 maps 1:1 onto handler slot 9..35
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
