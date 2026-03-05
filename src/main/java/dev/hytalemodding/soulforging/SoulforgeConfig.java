package dev.hytalemodding.soulforging;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Data-driven configuration loaded from JSON files.
 * Files are auto-created with defaults and deep-merged on update.
 *
 * Config files (in mods/RomnasSoulforging/):
 *   config.json        — main toggle, tier defs, infusion chance
 *   traits_config.json — soul trait min/max value ranges
 *   names_config.json  — prefix / suffix word lists for title generation
 */
public final class SoulforgeConfig {

    private static final String LOG = "[Soulforge] Config: ";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static String dir;
    private static JsonObject mainCfg;
    private static Map<String, TraitRange> traitRanges;           // global fallbacks
    private static Map<String, Map<String, TraitRange>> tierTraitRanges; // per-tier overrides
    private static JsonObject namesCfg;

    // ── Item level scaling cache ────────────────────────────────────────
    private static boolean itemLevelScalingEnabled = true;
    private static int itemLevelMin = 5;
    private static int itemLevelMax = 75;
    private static double itemLevelMinMult = 0.50;
    private static double itemLevelMaxMult = 1.50;

    private SoulforgeConfig() {}

    // ── Data holder for trait ranges ────────────────────────────────────

    public static class TraitRange {
        public final double min;
        public final double max;
        public TraitRange(double min, double max) { this.min = min; this.max = max; }
    }

    // ════════════════════════════════════════════════════════════════════
    //  Init
    // ════════════════════════════════════════════════════════════════════

    public static void load(@Nonnull String configDir) {
        dir = configDir;
        try { Files.createDirectories(Path.of(dir)); } catch (IOException e) {
            log(LOG + "Cannot create config dir: " + e.getMessage());
        }
        loadMainConfig();
        loadVerboseFlag();
        loadItemLevelScaling();
        loadTraitsConfig();
        loadNamesConfig();
        log(LOG + "All configs loaded from " + dir);
    }

    // ════════════════════════════════════════════════════════════════════
    //  Main config
    // ════════════════════════════════════════════════════════════════════

    private static void loadMainConfig() {
        Path p = Path.of(dir, "config.json");
        String def = GSON.toJson(defaultMain());
        if (!Files.exists(p)) { write(p, def); mainCfg = GSON.fromJson(def, JsonObject.class); }
        else { mainCfg = readMerge(p, def); }
    }

    // ── Verbose logging toggle ─────────────────────────────────────

    private static boolean verboseLogs = false;

    /** Returns true when verbose console logging is enabled in config.json. */
    public static boolean isVerbose() { return verboseLogs; }

    /** Print a message to stdout ONLY if verbose logging is enabled. */
    public static void log(String msg) {
        if (verboseLogs) System.out.println(msg);
    }

    private static JsonObject defaultMain() {
        JsonObject o = new JsonObject();
        o.addProperty("enabled", true);
        o.addProperty("verboseLogs", false);
        o.addProperty("infusionChance", 1.0);

        // Item level scaling: affixes are multiplied by a factor derived
        // from the item's ItemLevel.  At minLevel → minMultiplier,
        // at maxLevel → maxMultiplier (linear interpolation).
        JsonObject ils = new JsonObject();
        ils.addProperty("enabled", true);
        ils.addProperty("minLevel", 5);
        ils.addProperty("maxLevel", 75);
        ils.addProperty("minMultiplier", 0.50);
        ils.addProperty("maxMultiplier", 1.50);
        o.add("itemLevelScaling", ils);

        JsonObject tiers = new JsonObject();
        addTier(tiers, "Uncommon", 1, 0.35, "#62c073");
        addTier(tiers, "Rare",     2, 0.55, "#4a9eff");
        addTier(tiers, "Epic",     3, 0.80, "#c084fc");
        addTier(tiers, "Legendary",4, 1.00, "#ff9f43");
        o.add("tiers", tiers);
        return o;
    }

    private static void addTier(JsonObject parent, String name,
                                 int slots, double cap, String color) {
        JsonObject t = new JsonObject();
        t.addProperty("traitSlots", slots);
        t.addProperty("valueCap", cap);
        t.addProperty("color", color);
        parent.add(name, t);
    }

    public static boolean isEnabled() {
        return mainCfg != null && mainCfg.has("enabled") && mainCfg.get("enabled").getAsBoolean();
    }

    /** Read the verboseLogs flag from mainCfg (called after load). */
    private static void loadVerboseFlag() {
        verboseLogs = mainCfg != null && mainCfg.has("verboseLogs")
                && mainCfg.get("verboseLogs").getAsBoolean();
    }

    // ── Item level scaling ─────────────────────────────────────────

    private static void loadItemLevelScaling() {
        if (mainCfg == null || !mainCfg.has("itemLevelScaling")) return;
        JsonObject ils = mainCfg.getAsJsonObject("itemLevelScaling");
        if (ils.has("enabled"))        itemLevelScalingEnabled = ils.get("enabled").getAsBoolean();
        if (ils.has("minLevel"))       itemLevelMin  = ils.get("minLevel").getAsInt();
        if (ils.has("maxLevel"))       itemLevelMax  = ils.get("maxLevel").getAsInt();
        if (ils.has("minMultiplier"))  itemLevelMinMult = ils.get("minMultiplier").getAsDouble();
        if (ils.has("maxMultiplier"))  itemLevelMaxMult = ils.get("maxMultiplier").getAsDouble();
        log(LOG + "Item level scaling: enabled=" + itemLevelScalingEnabled
                + " range=[" + itemLevelMin + "-" + itemLevelMax + "]"
                + " mult=[" + itemLevelMinMult + "-" + itemLevelMaxMult + "]");
    }

    /** Whether item level scaling is enabled. */
    public static boolean isItemLevelScalingEnabled() { return itemLevelScalingEnabled; }

    /**
     * Compute the item level multiplier for a given item level.
     * Linearly interpolates between minMultiplier (at minLevel) and
     * maxMultiplier (at maxLevel).  Values outside the range are clamped.
     *
     * @param itemLevel the item's level from JSON (e.g. 10 for Copper, 50 for Mithril)
     * @return multiplier to apply to rolled trait values (e.g. 0.54 for lvl 10, 1.50 for lvl 75)
     */
    public static double getItemLevelMultiplier(int itemLevel) {
        if (!itemLevelScalingEnabled || itemLevelMax <= itemLevelMin) return 1.0;
        double t = (double) (itemLevel - itemLevelMin) / (itemLevelMax - itemLevelMin);
        t = Math.max(0.0, Math.min(1.0, t)); // clamp
        return itemLevelMinMult + t * (itemLevelMaxMult - itemLevelMinMult);
    }

    public static double getInfusionChance() {
        if (mainCfg != null && mainCfg.has("infusionChance"))
            return mainCfg.get("infusionChance").getAsDouble();
        return 1.0;
    }

    public static int getTierTraitSlots(@Nonnull String tierName) {
        return getTierInt(tierName, "traitSlots", 1);
    }

    public static double getTierValueCap(@Nonnull String tierName) {
        return getTierDouble(tierName, "valueCap", 0.35);
    }

    @Nonnull
    public static String getTierColor(@Nonnull String tierName) {
        if (mainCfg != null && mainCfg.has("tiers")) {
            JsonObject tiers = mainCfg.getAsJsonObject("tiers");
            // Match enum name (UNCOMMON) to config key (Uncommon)
            for (String key : tiers.keySet()) {
                if (key.equalsIgnoreCase(tierName)) {
                    JsonObject t = tiers.getAsJsonObject(key);
                    if (t.has("color")) return t.get("color").getAsString();
                }
            }
        }
        return "#FFFFFF";
    }

    private static int getTierInt(String tier, String field, int fallback) {
        if (mainCfg != null && mainCfg.has("tiers")) {
            JsonObject tiers = mainCfg.getAsJsonObject("tiers");
            for (String key : tiers.keySet()) {
                if (key.equalsIgnoreCase(tier)) {
                    JsonObject t = tiers.getAsJsonObject(key);
                    if (t.has(field)) return t.get(field).getAsInt();
                }
            }
        }
        return fallback;
    }

    private static double getTierDouble(String tier, String field, double fallback) {
        if (mainCfg != null && mainCfg.has("tiers")) {
            JsonObject tiers = mainCfg.getAsJsonObject("tiers");
            for (String key : tiers.keySet()) {
                if (key.equalsIgnoreCase(tier)) {
                    JsonObject t = tiers.getAsJsonObject(key);
                    if (t.has(field)) return t.get(field).getAsDouble();
                }
            }
        }
        return fallback;
    }

    // ════════════════════════════════════════════════════════════════════
    //  Traits config  — per-tier min/max ranges
    // ════════════════════════════════════════════════════════════════════

    private static void loadTraitsConfig() {
        Path p = Path.of(dir, "traits_config.json");
        String def = GSON.toJson(defaultTraits());
        if (!Files.exists(p)) write(p, def);
        JsonObject json = readMerge(p, def);

        traitRanges     = new HashMap<>();
        tierTraitRanges = new HashMap<>();

        for (String configKey : json.keySet()) {
            JsonObject traitObj = json.getAsJsonObject(configKey);

            // Resolve config key (display name or internal key) to internal key
            String traitKey = SoulTrait.resolveToKey(configKey);

            // Global fallback min/max (from top level of each trait)
            double globalMin = traitObj.has("minValue") ? traitObj.get("minValue").getAsDouble() : 0.05;
            double globalMax = traitObj.has("maxValue") ? traitObj.get("maxValue").getAsDouble() : 0.50;
            traitRanges.put(traitKey, new TraitRange(globalMin, globalMax));

            // Per-tier overrides (nested objects: "Uncommon": { "minValue": ..., "maxValue": ... })
            for (String sub : traitObj.keySet()) {
                JsonElement el = traitObj.get(sub);
                if (el.isJsonObject()) {
                    JsonObject tierObj = el.getAsJsonObject();
                    double tMin = tierObj.has("minValue") ? tierObj.get("minValue").getAsDouble() : globalMin;
                    double tMax = tierObj.has("maxValue") ? tierObj.get("maxValue").getAsDouble() : globalMax;
                    tierTraitRanges
                            .computeIfAbsent(sub.toUpperCase(), k -> new HashMap<>())
                            .put(traitKey, new TraitRange(tMin, tMax));
                }
            }
        }
    }

    private static JsonObject defaultTraits() {
        JsonObject o = new JsonObject();
        addTieredRange(o, "Bonus Damage",      0.03, 0.08,  0.05, 0.15,  0.08, 0.22,  0.12, 0.30);
        addTieredRange(o, "Critical Chance",    0.02, 0.06,  0.04, 0.12,  0.06, 0.18,  0.08, 0.25);
        addTieredRange(o, "Critical Damage",    0.05, 0.15,  0.10, 0.25,  0.15, 0.38,  0.20, 0.50);
        addTieredRange(o, "Energy per Hit",     0.03, 0.06,  0.04, 0.10,  0.06, 0.15,  0.08, 0.20);
        addTieredRange(o, "Life Steal",         0.01, 0.04,  0.03, 0.07,  0.05, 0.10,  0.07, 0.15);
        addTieredRange(o, "Bonus Durability",   0.05, 0.12,  0.10, 0.20,  0.15, 0.30,  0.20, 0.40);
        addTieredRange(o, "Execute (\u226430% HP)", 0.03, 0.08,  0.05, 0.12,  0.08, 0.18,  0.10, 0.25);
        addTieredRange(o, "Knockback Force",    0.03, 0.08,  0.05, 0.15,  0.08, 0.22,  0.12, 0.30);

        // Armor-only traits
        addTieredRange(o, "Damage Resistance",  0.02, 0.06,  0.04, 0.10,  0.06, 0.16,  0.08, 0.22);
        addTieredRange(o, "Fire Resistance",    0.03, 0.08,  0.06, 0.15,  0.10, 0.25,  0.15, 0.35);
        addTieredRange(o, "Poison Resistance",  0.03, 0.08,  0.06, 0.15,  0.10, 0.25,  0.15, 0.35);
        addTieredRange(o, "Blast Protection",   0.03, 0.08,  0.06, 0.15,  0.10, 0.25,  0.15, 0.35);
        addTieredRange(o, "Feather Falling",    0.08, 0.15,  0.12, 0.25,  0.20, 0.35,  0.30, 0.50);
        addTieredRange(o, "Thorns",             0.02, 0.05,  0.04, 0.10,  0.06, 0.15,  0.08, 0.20);
        addTieredRange(o, "Health Boost",       0.02, 0.06,  0.04, 0.10,  0.06, 0.16,  0.08, 0.22);
        addTieredRange(o, "Dodge Chance",       0.01, 0.03,  0.02, 0.06,  0.04, 0.10,  0.06, 0.15);

        // Flat weapon trait (absolute values, not percentage)
        addTieredRange(o, "Flat Damage",        0.50, 1.50,  1.00, 3.00,  2.00, 5.00,  3.50, 8.00);

        // Flat armor trait
        addTieredRange(o, "Flat Health",        1.00, 3.00,  2.00, 5.00,  3.00, 8.00,  5.00, 12.00);

        // Boots-only traits (percentage-based)
        addTieredRange(o, "Jump Height",        0.02, 0.06,  0.04, 0.12,  0.06, 0.18,  0.08, 0.25);
        addTieredRange(o, "Speed Boost",        0.02, 0.05,  0.04, 0.10,  0.06, 0.15,  0.08, 0.20);

        // Stamina traits
        addTieredRange(o, "Flat Stamina",       1.00, 3.00,  2.00, 5.00,  3.00, 8.00,  5.00, 12.00);
        addTieredRange(o, "Stamina Boost",      0.02, 0.06,  0.04, 0.10,  0.06, 0.16,  0.08, 0.22);
        return o;
    }

    private static void addTieredRange(JsonObject parent, String key,
                                        double uMin, double uMax,
                                        double rMin, double rMax,
                                        double eMin, double eMax,
                                        double lMin, double lMax) {
        JsonObject e = new JsonObject();
        // Global fallback = Uncommon values
        e.addProperty("minValue", uMin);
        e.addProperty("maxValue", lMax);

        JsonObject uncommon = new JsonObject();
        uncommon.addProperty("minValue", uMin); uncommon.addProperty("maxValue", uMax);
        e.add("Uncommon", uncommon);

        JsonObject rare = new JsonObject();
        rare.addProperty("minValue", rMin); rare.addProperty("maxValue", rMax);
        e.add("Rare", rare);

        JsonObject epic = new JsonObject();
        epic.addProperty("minValue", eMin); epic.addProperty("maxValue", eMax);
        e.add("Epic", epic);

        JsonObject legendary = new JsonObject();
        legendary.addProperty("minValue", lMin); legendary.addProperty("maxValue", lMax);
        e.add("Legendary", legendary);

        parent.add(key, e);
    }

    @Nullable
    public static TraitRange getTraitRange(@Nonnull String key) {
        return (traitRanges != null) ? traitRanges.get(key) : null;
    }

    /**
     * Get the trait range for a specific tier. Falls back to global range.
     */
    @Nullable
    public static TraitRange getTraitRange(@Nonnull String key, @Nonnull String tierName) {
        if (tierTraitRanges != null) {
            Map<String, TraitRange> forTier = tierTraitRanges.get(tierName.toUpperCase());
            if (forTier != null) {
                TraitRange r = forTier.get(key);
                if (r != null) return r;
            }
        }
        return getTraitRange(key);
    }

    // ════════════════════════════════════════════════════════════════════
    //  Names config
    // ════════════════════════════════════════════════════════════════════

    private static void loadNamesConfig() {
        Path p = Path.of(dir, "names_config.json");
        String def = GSON.toJson(defaultNames());
        if (!Files.exists(p)) { write(p, def); namesCfg = GSON.fromJson(def, JsonObject.class); }
        else { namesCfg = readMerge(p, def); }
    }

    private static JsonObject defaultNames() {
        JsonObject o = new JsonObject();

        // Prefixes — used by the LEGENDARY-tier stat to name the item.
        // One default per stat; server owners can add more to the array for variety.
        JsonObject pre = new JsonObject();
        list(pre, "Bonus Damage",      "Brutal");
        list(pre, "Critical Chance",    "Precise");
        list(pre, "Critical Damage",    "Ruthless");
        list(pre, "Energy per Hit",     "Arcane");
        list(pre, "Life Steal",         "Vampiric");
        list(pre, "Bonus Durability",   "Enduring");
        list(pre, "Execute (\u226430% HP)",  "Predatory");
        list(pre, "Knockback Force",    "Thundering");
        list(pre, "Damage Resistance",  "Fortified");
        list(pre, "Fire Resistance",    "Flameproof");
        list(pre, "Poison Resistance",  "Purified");
        list(pre, "Blast Protection",   "Reinforced");
        list(pre, "Feather Falling",    "Skybound");
        list(pre, "Thorns",             "Barbed");
        list(pre, "Health Boost",       "Vigorous");
        list(pre, "Dodge Chance",       "Elusive");
        list(pre, "Flat Damage",        "Heavy");
        list(pre, "Flat Health",        "Hulking");
        list(pre, "Jump Height",        "Leaping");
        list(pre, "Speed Boost",        "Swift");
        list(pre, "Flat Stamina",       "Tireless");
        list(pre, "Stamina Boost",      "Enduring");
        o.add("prefixes", pre);

        // Suffixes — used by the EPIC-tier stat to name the item.
        // One default per stat; server owners can add more to the array for variety.
        JsonObject suf = new JsonObject();
        list(suf, "Bonus Damage",      "of Destruction");
        list(suf, "Critical Chance",    "of Accuracy");
        list(suf, "Critical Damage",    "of Annihilation");
        list(suf, "Energy per Hit",     "of the Arcane");
        list(suf, "Life Steal",         "of the Leech");
        list(suf, "Bonus Durability",   "of the Mountain");
        list(suf, "Execute (\u226430% HP)",  "of the Hunt");
        list(suf, "Knockback Force",    "of the Storm");
        list(suf, "Damage Resistance",  "of the Sentinel");
        list(suf, "Fire Resistance",    "of the Salamander");
        list(suf, "Poison Resistance",  "of the Serpent");
        list(suf, "Blast Protection",   "of the Fortress");
        list(suf, "Feather Falling",    "of the Feather");
        list(suf, "Thorns",             "of the Bramble");
        list(suf, "Health Boost",       "of Vitality");
        list(suf, "Dodge Chance",       "of the Wind");
        list(suf, "Flat Damage",        "of Impact");
        list(suf, "Flat Health",        "of the Titan");
        list(suf, "Jump Height",        "of the Hare");
        list(suf, "Speed Boost",        "of the Cheetah");
        list(suf, "Flat Stamina",       "of Endurance");
        list(suf, "Stamina Boost",      "of Fortitude");
        o.add("suffixes", suf);

        return o;
    }

    private static void list(JsonObject parent, String key, String... values) {
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        for (String v : values) arr.add(v);
        parent.add(key, arr);
    }

    @Nullable
    public static String pickPrefix(@Nonnull String traitKey) {
        return pick(namesCfg, "prefixes", traitKey);
    }

    @Nullable
    public static String pickSuffix(@Nonnull String traitKey) {
        return pick(namesCfg, "suffixes", traitKey);
    }

    @Nullable
    private static String pick(JsonObject cfg, String category, String key) {
        if (cfg == null || !cfg.has(category)) return null;
        JsonObject cat = cfg.getAsJsonObject(category);

        // Try the display name first (config now uses display names)
        String displayKey = SoulTrait.resolveToDisplayName(key);
        if (cat.has(displayKey)) {
            var arr = cat.getAsJsonArray(displayKey);
            if (arr != null && !arr.isEmpty())
                return arr.get((int) (Math.random() * arr.size())).getAsString();
        }
        // Fallback to raw key for backward compatibility
        if (!displayKey.equals(key) && cat.has(key)) {
            var arr = cat.getAsJsonArray(key);
            if (arr != null && !arr.isEmpty())
                return arr.get((int) (Math.random() * arr.size())).getAsString();
        }
        return null;
    }

    // ════════════════════════════════════════════════════════════════════
    //  File I/O
    // ════════════════════════════════════════════════════════════════════

    private static void write(@Nonnull Path path, @Nonnull String content) {
        try { Files.writeString(path, content); }
        catch (IOException e) { log(LOG + "Write failed " + path + ": " + e.getMessage()); }
    }

    @Nonnull
    private static JsonObject readMerge(@Nonnull Path path, @Nonnull String defaults) {
        try {
            String content = Files.readString(path);
            JsonObject existing = GSON.fromJson(content, JsonObject.class);
            JsonObject defObj = GSON.fromJson(defaults, JsonObject.class);
            JsonObject merged = merge(defObj, existing);
            String mergedStr = GSON.toJson(merged);
            if (!mergedStr.equals(content.strip())) write(path, mergedStr);
            return merged;
        } catch (Exception e) {
            log(LOG + "Read failed " + path + ", using defaults: " + e.getMessage());
            return GSON.fromJson(defaults, JsonObject.class);
        }
    }

    @Nonnull
    private static JsonObject merge(@Nonnull JsonObject defaults, @Nonnull JsonObject existing) {
        JsonObject result = new JsonObject();
        for (String k : defaults.keySet()) result.add(k, defaults.get(k));
        for (String k : existing.keySet()) {
            JsonElement ev = existing.get(k);
            JsonElement dv = result.has(k) ? result.get(k) : null;
            if (ev.isJsonObject() && dv != null && dv.isJsonObject())
                result.add(k, merge(dv.getAsJsonObject(), ev.getAsJsonObject()));
            else
                result.add(k, ev);
        }
        return result;
    }
}
