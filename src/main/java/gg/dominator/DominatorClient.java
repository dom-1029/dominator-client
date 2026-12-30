package gg.dominator;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class DominatorClient implements ClientModInitializer {
    public static final String MOD_ID = "dominator";
    public static KeyBinding menuKey;
    public static final List<String> EVENTS = new ArrayList<>();

    private static final int VIOLET = 0x9161FF;
    private static final int GRAY   = 0xAAAAAA;
    private static final int WHITE  = 0xFFFFFF;
    private static final int AQUA   = 0x38BDF8;

    @Override
    public void onInitializeClient() {
        DominatorConfig.load();

        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.dominator.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT,
                KeyBinding.Category.MISC));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            PerfBoost.onTick(client);
            while (menuKey.wasPressed()) {
                if (client.currentScreen == null) client.setScreen(new DominatorScreen());
            }
            if (client.player == null || client.world == null) return;
            Pvp.onTick(client);
            Detect.onTick(client);
            Scan.onTick(client);
            WorldEsp.onTick(client);
        });

        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> Scan.onChunkLoad(world, chunk));
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> WorldEsp.onChunkUnload(chunk.getPos()));

        HudElementRegistry.addLast(Identifier.of(MOD_ID, "hud"), new DominatorHud());
        WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            PerfBoost.onFrame();
            WorldEsp.renderWorld(ctx);
        });

        log("Dominator Client ready - press Right Shift in game for the GUI");
    }

    public static void log(String msg) {
        String line = LocalTime.now().withNano(0) + " " + msg;
        EVENTS.add(line);
        if (EVENTS.size() > 300) EVENTS.remove(0);
    }

    public static void chat(String module, String message) {
        log("[" + module + "] " + message);
        if (!DominatorConfig.chatAlerts) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        mc.execute(() -> {
            if (mc.inGameHud == null || mc.inGameHud.getChatHud() == null) return;

            MutableText prefix = Text.literal("[")
                .setStyle(Style.EMPTY.withColor(GRAY))
                .append(Text.literal("Dominator").setStyle(Style.EMPTY.withColor(VIOLET).withBold(true)))
                .append(Text.literal("] ").setStyle(Style.EMPTY.withColor(GRAY)))
                .append(Text.literal("[").setStyle(Style.EMPTY.withColor(GRAY)))
                .append(Text.literal(module).setStyle(Style.EMPTY.withColor(AQUA)))
                .append(Text.literal("] ").setStyle(Style.EMPTY.withColor(GRAY)))
                .append(Text.literal(message).setStyle(Style.EMPTY.withColor(WHITE)));

            mc.inGameHud.getChatHud().addMessage(prefix);
        });
    }

    public static void chatFind(String module, String label, int x, int y, int z, String extra) {
        String plain = label + " @ " + x + ", " + y + ", " + z + (extra.isEmpty() ? "" : " [" + extra + "]");
        log("[" + module + "] " + plain);
        if (!DominatorConfig.chatAlerts) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        mc.execute(() -> {
            if (mc.inGameHud == null || mc.inGameHud.getChatHud() == null) return;

            MutableText text = Text.literal("[")
                .setStyle(Style.EMPTY.withColor(GRAY))
                .append(Text.literal("Dominator").setStyle(Style.EMPTY.withColor(VIOLET).withBold(true)))
                .append(Text.literal("] ").setStyle(Style.EMPTY.withColor(GRAY)))
                .append(Text.literal("[").setStyle(Style.EMPTY.withColor(GRAY)))
                .append(Text.literal(module).setStyle(Style.EMPTY.withColor(AQUA)))
                .append(Text.literal("] ").setStyle(Style.EMPTY.withColor(GRAY)))
                .append(Text.literal(label + " at ").setStyle(Style.EMPTY.withColor(WHITE)))
                .append(Text.literal(x + ", " + y + ", " + z).formatted(Formatting.GREEN));

            if (!extra.isEmpty()) {
                text.append(Text.literal(" (" + extra + ")").setStyle(Style.EMPTY.withColor(GRAY)));
            }

            mc.inGameHud.getChatHud().addMessage(text);
        });
    }
}
