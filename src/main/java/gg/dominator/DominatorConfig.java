package gg.dominator;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;

public final class DominatorConfig {
    // module switches
    public static boolean pvpEnabled = false;
    public static boolean humanizerEnabled = true;
    public static boolean detectorEnabled = true;
    public static boolean espEnabled = true;
    public static boolean playerTagsEnabled = true;
    public static boolean itemTagsEnabled = true;
    public static boolean storageEspEnabled = true;
    public static boolean blockEspEnabled = false;
    public static boolean baseFinderEnabled = true;
    public static boolean deepslateEnabled = true;
    public static boolean soundRadarEnabled = true;
    public static boolean chatAlerts = true;
    public static boolean perfBoostEnabled = true;

    // performance
    public static boolean unfocusedFpsLimit = true;

    // pvp
    public static double pvpRange = 3.0;
    public static double pvpSmoothDeg = 24.0;
    public static double pvpOnTargetRad = 0.10;
    public static double pvpCooldownPad = 1.08;
    public static boolean pvpSprintReset = true;

    // humanizer
    public static double reactionMsMin = 140;
    public static double reactionMsMax = 320;
    public static double jitterRad = 0.03;
    public static double jitterHz = 5;
    public static double pauseChance = 0.15;
    public static double minMoveDeg = 0.6;
    public static double swingJitter = 0.07;

    // detector / player esp / player nametags / item tags
    public static double detectRadius = 160;
    public static boolean detectAnnounce = true;
    public static double playerFillOpacity = 0.25;
    public static double playerOutlineOpacity = 0.85;
    public static boolean playerTracers = false;
    public static boolean playerGlow = true;

    public static double playerTagScale = 1.15;
    public static boolean playerTagItems = true;
    public static int playerTagDurability = 1; // 0 = Off, 1 = Percent (%), 2 = Raw points
    public static boolean playerTagHealth = true;
    public static boolean playerTagDistance = true;

    public static double itemTagRange = 64;
    public static double itemTagScale = 0.85;

    // storage esp & block esp
    public static double storageEspRange = 128;
    public static boolean storageTracers = true;
    public static double storageFillOpacity = 0.25;
    public static double storageOutlineOpacity = 0.85;
    public static double blockEspRange = 64;
    public static boolean blockTracers = true;
    public static double blockFillOpacity = 0.25;
    public static double blockOutlineOpacity = 0.85;

    // Preset list of blocks shown in the BLOCKS tab + currently activated ones
    public static final List<String> PRESET_ESP_BLOCKS = new ArrayList<>(Arrays.asList(
        "spawner",
        "beacon",
        "ancient_debris",
        "diamond_ore",
        "deepslate_diamond_ore",
        "emerald_ore",
        "deepslate_emerald_ore",
        "respawn_anchor",
        "enchanting_table",
        "brewing_stand",
        "anvil",
        "lodestone",
        "vault",
        "trial_spawner",
        "end_portal_frame",
        "dragon_egg",
        "player_head",
        "budding_amethyst"
    ));

    public static final Set<String> enabledEspBlocks = new LinkedHashSet<>(Arrays.asList(
        "spawner",
        "beacon",
        "ancient_debris",
        "diamond_ore",
        "deepslate_diamond_ore"
    ));

    // base finder
    public static int baseMinScore = 15;

    // player bypass & sound/stasis radar
    public static int dsMinScore = 15;
    public static int dsHideBelowY = 0;
    public static int dsMaxY = 16;
    public static boolean dsShadow = true;
    public static boolean dsLeaks = true;
    public static boolean dsEntityLeaks = true;
    public static int soundThreshold = 6;
    public static String discordWebhookUrl = "";

    // { field, title, risky }
    public static final String[][] MODULES = {
        { "perfBoostEnabled", "FPS Boost", "0" },
        { "pvpEnabled", "PvP", "1" },
        { "humanizerEnabled", "Humanizer", "0" },
        { "detectorEnabled", "Player Detector", "0" },
        { "espEnabled", "Player ESP", "0" },
        { "playerTagsEnabled", "Player Nametags", "0" },
        { "itemTagsEnabled", "Item Nametags", "0" },
        { "storageEspEnabled", "Storage ESP", "0" },
        { "blockEspEnabled", "Block ESP", "0" },
        { "baseFinderEnabled", "Stash Finder", "0" },
        { "deepslateEnabled", "Player Bypass", "0" },
        { "soundRadarEnabled", "Sound Radar", "0" },
        { "chatAlerts", "Chat Alerts", "0" }
    };

    private DominatorConfig() {}

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("dominator.json");
    }

    public static double num(String key) {
        try { return DominatorConfig.class.getDeclaredField(key).getDouble(null); }
        catch (Throwable t) { return 0; }
    }

    public static boolean flag(String key) {
        try { return DominatorConfig.class.getDeclaredField(key).getBoolean(null); }
        catch (Throwable t) { return false; }
    }

    public static void set(String key, double v) {
        try {
            Field f = DominatorConfig.class.getDeclaredField(key);
            if (f.getType() == boolean.class) f.setBoolean(null, v > 0.5);
            else if (f.getType() == int.class) f.setInt(null, (int) Math.round(v));
            else f.setDouble(null, v);
        } catch (Throwable ignored) {}
    }

    public static void toggleEspBlock(String rawId) {
        String clean = rawId.trim().toLowerCase().replace("minecraft:", "");
        if (clean.isEmpty()) return;
        if (!PRESET_ESP_BLOCKS.contains(clean)) {
            PRESET_ESP_BLOCKS.add(0, clean);
        }
        if (enabledEspBlocks.contains(clean)) {
            enabledEspBlocks.remove(clean);
        } else {
            enabledEspBlocks.add(clean);
        }
        WorldEsp.markAllDirty();
        save();
    }

    public static void addCustomEspBlock(String rawId) {
        String clean = rawId.trim().toLowerCase().replace("minecraft:", "");
        if (clean.isEmpty()) return;
        if (!PRESET_ESP_BLOCKS.contains(clean)) {
            PRESET_ESP_BLOCKS.add(0, clean);
        }
        enabledEspBlocks.add(clean);
        WorldEsp.markAllDirty();
        save();
    }

    public static void save() {
        try {
            JsonObject o = new JsonObject();
            for (Field f : DominatorConfig.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) || !Modifier.isPublic(f.getModifiers())) continue;
                Class<?> t = f.getType();
                if (t == boolean.class) o.addProperty(f.getName(), f.getBoolean(null));
                else if (t == int.class) o.addProperty(f.getName(), f.getInt(null));
                else if (t == double.class) o.addProperty(f.getName(), f.getDouble(null));
                else if (t == String.class) o.addProperty(f.getName(), (String) f.get(null));
            }
            JsonArray presets = new JsonArray();
            for (String s : PRESET_ESP_BLOCKS) presets.add(s);
            o.add("presetEspBlocks", presets);

            JsonArray enabled = new JsonArray();
            for (String s : enabledEspBlocks) enabled.add(s);
            o.add("enabledEspBlocks", enabled);

            Files.writeString(path(), o.toString());
        } catch (Throwable ignored) {}
    }

    public static void load() {
        try {
            Path p = path();
            if (!Files.exists(p)) return;
            JsonObject o = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
            for (Field f : DominatorConfig.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) || !Modifier.isPublic(f.getModifiers())) continue;
                if (!o.has(f.getName())) continue;
                Class<?> t = f.getType();
                if (t == boolean.class) f.setBoolean(null, o.get(f.getName()).getAsBoolean());
                else if (t == int.class) f.setInt(null, o.get(f.getName()).getAsInt());
                else if (t == double.class) f.setDouble(null, o.get(f.getName()).getAsDouble());
                else if (t == String.class) f.set(null, o.get(f.getName()).getAsString());
            }
            if (o.has("presetEspBlocks")) {
                PRESET_ESP_BLOCKS.clear();
                for (JsonElement el : o.getAsJsonArray("presetEspBlocks")) {
                    PRESET_ESP_BLOCKS.add(el.getAsString());
                }
            }
            if (o.has("enabledEspBlocks")) {
                enabledEspBlocks.clear();
                for (JsonElement el : o.getAsJsonArray("enabledEspBlocks")) {
                    enabledEspBlocks.add(el.getAsString());
                }
            }
        } catch (Throwable ignored) {}
    }
}
