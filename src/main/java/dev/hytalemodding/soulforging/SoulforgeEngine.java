package dev.hytalemodding.soulforging;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemArmor;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import org.bson.BsonDocument;
import org.bson.BsonString;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.*;

/**
 * Core engine that infuses weapons with randomised soul traits
 * and persists them on ItemStack metadata.
 *
 * Metadata keys (soul_ prefix):
 *   soul_forged  — "true" marker
 *   soul_tier    — tier name (e.g. "LEGENDARY")
 *   soul_traits  — serialized trait rolls (e.g. "bonus_damage:0.1500,life_steal:0.0800")
 *   soul_stats   — computed stats map
 *   soul_title   — generated item title
 */
public final class SoulforgeEngine {

    private static final String FORGED_KEY = "soul_forged";
    private static final String TIER_KEY   = "soul_tier";
    private static final String TRAITS_KEY = "soul_traits";
    private static final String STATS_KEY  = "soul_stats";
    private static final String TITLE_KEY  = "soul_title";
    private static final String LEVEL_KEY  = "soul_item_level";

    private static final Random RNG = new Random();

    /** Cached reflection field for Item.itemLevel. */
    private static volatile Field itemLevelField;

    private SoulforgeEngine() {}

    // ════════════════════════════════════════════════════════════════════
    //  Item detection
    // ════════════════════════════════════════════════════════════════════

    /** True if the stack holds a weapon (has a weapon component). */
    public static boolean isWeapon(@Nonnull ItemStack stack) {
        if (stack.isEmpty()) return false;
        try { var item = stack.getItem(); return item != null && item.getWeapon() != null; }
        catch (Exception e) { return false; }
    }

    /** True if the stack holds an armor piece (has an armor component). */
    public static boolean isArmor(@Nonnull ItemStack stack) {
        if (stack.isEmpty()) return false;
        try { var item = stack.getItem(); return item != null && item.getArmor() != null; }
        catch (Exception e) { return false; }
    }

    /** True if the stack is boots (armor slot = Legs). */
    public static boolean isBoots(@Nonnull ItemStack stack) {
        if (stack.isEmpty()) return false;
        try {
            var item = stack.getItem();
            if (item == null) return false;
            ItemArmor armor = item.getArmor();
            return armor != null && armor.getArmorSlot() == ItemArmorSlot.Legs;
        } catch (Exception e) { return false; }
    }

    /** True if the stack is gloves (armor slot = Hands). */
    public static boolean isGloves(@Nonnull ItemStack stack) {
        if (stack.isEmpty()) return false;
        try {
            var item = stack.getItem();
            if (item == null) return false;
            ItemArmor armor = item.getArmor();
            return armor != null && armor.getArmorSlot() == ItemArmorSlot.Hands;
        } catch (Exception e) { return false; }
    }

    /** True if the stack is a weapon or armor — anything eligible for soul infusion. */
    public static boolean isInfusable(@Nonnull ItemStack stack) {
        return isWeapon(stack) || isArmor(stack);
    }

    /** True if the stack is an arrow / bolt (excluded from infusion). */
    public static boolean isProjectile(@Nonnull ItemStack stack) {
        String id = stack.getItemId();
        return id != null && (id.contains("Arrow") || id.contains("Bolt"));
    }

    /** True if the stack has already been infused. */
    public static boolean isInfused(@Nonnull ItemStack stack) {
        try {
            String v = stack.getFromMetadataOrNull(FORGED_KEY, Codec.STRING);
            return "true".equals(v);
        } catch (Exception e) { return false; }
    }

    // ════════════════════════════════════════════════════════════════════
    //  Item Level (via reflection)
    // ════════════════════════════════════════════════════════════════════

    /**
     * Retrieve the item level from the Item asset definition using reflection.
     * The "itemLevel" field is defined in the JSON configs (e.g. Weapon_Sword_Copper has ItemLevel: 10)
     * and deserialized onto the Item class. There is no public getter, so we access it reflectively.
     *
     * @return the item level, or -1 if unavailable
     */
    public static int getItemLevel(@Nonnull ItemStack stack) {
        try {
            var item = stack.getItem();
            if (item == null) return -1;
            if (itemLevelField == null) {
                itemLevelField = resolveField(item.getClass(), "itemLevel");
                if (itemLevelField == null) return -1;
                itemLevelField.setAccessible(true);
            }
            Object val = itemLevelField.get(item);
            if (val instanceof Number n) return n.intValue();
        } catch (Exception e) {
            SoulforgeConfig.log("[Soulforge] Engine: Failed to read itemLevel: " + e.getMessage());
        }
        return -1;
    }

    /** Walk the class hierarchy to find a declared field. */
    @Nullable
    private static Field resolveField(@Nonnull Class<?> clazz, @Nonnull String name) {
        Class<?> c = clazz;
        while (c != null && c != Object.class) {
            try { return c.getDeclaredField(name); }
            catch (NoSuchFieldException e) { c = c.getSuperclass(); }
        }
        SoulforgeConfig.log("[Soulforge] Engine: Field '" + name + "' not found on " + clazz.getName());
        return null;
    }

    /**
     * Returns a copy of the ItemStack with all soul_ metadata keys removed.
     * Used when placing infused items into processing benches so that
     * {@code isEquivalentType()} no longer sees a metadata mismatch.
     *
     * If the item has no soulforge metadata, the original stack is returned.
     */
    @Nonnull
    public static ItemStack stripSoulforgeMetadata(@Nonnull ItemStack stack) {
        if (!isInfused(stack)) return stack;

        BsonDocument meta = stack.getMetadata();
        if (meta == null) return stack;

        // Build a new doc without our soul_ keys
        BsonDocument cleaned = new BsonDocument();
        boolean stripped = false;
        for (var entry : meta.entrySet()) {
            if (entry.getKey().startsWith("soul_")) {
                stripped = true;
            } else {
                cleaned.put(entry.getKey(), entry.getValue());
            }
        }
        if (!stripped) return stack;

        // If no other keys remain, set metadata to null to match recipe expectations
        BsonDocument newMeta = cleaned.isEmpty() ? null : cleaned;
        return stack.withMetadata(newMeta);
    }

    // ════════════════════════════════════════════════════════════════════
    //  RQC quality detection
    // ════════════════════════════════════════════════════════════════════

    private static final String[] QUALITY_SUFFIXES =
            { "_Uncommon", "_Rare", "_Epic", "_Legendary" };

    /** True if the item ID is an RQC quality variant eligible for infusion. */
    public static boolean isQualityVariant(@Nonnull String itemId) {
        for (String s : QUALITY_SUFFIXES) if (itemId.endsWith(s)) return true;
        return false;
    }

    /** Extract quality name from item ID, e.g. "...Copper_Legendary" → "Legendary". */
    @Nullable
    public static String extractQuality(@Nonnull String itemId) {
        for (String s : QUALITY_SUFFIXES) if (itemId.endsWith(s)) return s.substring(1);
        return null;
    }

    /**
     * Resolve the item's display name via the translation system.
     * Looks up the base (non-quality) item's translation key in en-US.
     * Falls back to a simple underscore-to-space conversion if translation fails.
     */
    @Nonnull
    public static String resolveItemName(@Nonnull ItemStack stack) {
        try {
            var item = stack.getItem();
            if (item != null) {
                String translationKey = item.getTranslationKey();
                if (translationKey != null && !translationKey.isEmpty()) {
                    String translated = I18nModule.get().getMessage("en-US", translationKey);
                    if (translated != null && !translated.isEmpty() && !translated.equals(translationKey)) {
                        return translated;
                    }
                }
            }
        } catch (Exception e) {
            SoulforgeConfig.log("[Soulforge] Engine: Translation lookup failed: " + e.getMessage());
        }
        // Fallback: strip quality suffix and underscores
        return fallbackName(stack.getItemId());
    }

    /** Fallback name extraction when translation is unavailable. */
    @Nonnull
    private static String fallbackName(@Nullable String itemId) {
        if (itemId == null) return "Unknown";
        String name = itemId;
        for (String s : QUALITY_SUFFIXES)
            if (name.endsWith(s)) { name = name.substring(0, name.length() - s.length()); break; }
        if (name.startsWith("Weapon_")) name = name.substring(7);
        else if (name.startsWith("Armor_"))  name = name.substring(6);
        else if (name.startsWith("Tool_"))   name = name.substring(5);
        return name.replace('_', ' ');
    }

    // ════════════════════════════════════════════════════════════════════
    //  Infusion — the main entry point
    // ════════════════════════════════════════════════════════════════════

    /**
     * Infuse the given item with random soul traits.
     * The item's RQC quality directly determines its tier (Quality = Tier).
     * Returns the NEW ItemStack with metadata written.
     */
    @Nonnull
    public static ItemStack infuseItem(@Nonnull ItemStack stack) {
        if (stack.isEmpty() || isInfused(stack)) return stack;

        String itemId = stack.getItemId();
        if (itemId == null) return stack;

        SoulforgeConfig.log("[Soulforge] Engine: Infusing item " + itemId
                + " (isWeapon=" + isWeapon(stack) + " isArmor=" + isArmor(stack) + ")");

        // Quality directly maps to Tier — no random rarity rolling
        String qualityName = extractQuality(itemId);
        if (qualityName == null) {
            SoulforgeConfig.log("[Soulforge] Engine: No quality suffix found on " + itemId);
            return stack;
        }

        ItemTier tier = ItemTier.fromQualityName(qualityName);
        if (tier == null) {
            SoulforgeConfig.log("[Soulforge] Engine: Unknown tier for quality " + qualityName);
            return stack;
        }

        // Roll traits based on tier, item type, and item level
        boolean isWeapon = isWeapon(stack);
        boolean isBootsItem = isBoots(stack);
        boolean isGlovesItem = isGloves(stack);

        int itemLevel = getItemLevel(stack);
        double levelMult = SoulforgeConfig.getItemLevelMultiplier(itemLevel);
        SoulforgeConfig.log("[Soulforge] Engine: ItemLevel=" + itemLevel
                + " → multiplier=" + String.format("%.3f", levelMult));

        List<SoulTraitRoll> traits = rollTraits(tier, isWeapon, isBootsItem, isGlovesItem, levelMult);

        // Compute stat map
        Map<String, Double> stats = computeStats(traits);

        SoulforgeConfig.log("[Soulforge] Engine: Tier=" + tier.name()
                + " Traits=" + packTraits(traits) + " Stats=" + packStats(stats));

        // Forge the title using translation system for proper item name
        String baseName = resolveItemName(stack);
        String title = TitleForge.forge(baseName, tier, traits);

        SoulforgeConfig.log("[Soulforge] Engine: Title=\"" + title + "\" Base=\"" + baseName + "\"");

        // Persist to metadata (immutable chain)
        try {
            stack = stack.withMetadata(FORGED_KEY, new BsonString("true"));
            stack = stack.withMetadata(TIER_KEY,   new BsonString(tier.name()));
            stack = stack.withMetadata(TRAITS_KEY, new BsonString(packTraits(traits)));
            stack = stack.withMetadata(STATS_KEY,  new BsonString(packStats(stats)));
            stack = stack.withMetadata(TITLE_KEY,  new BsonString(title));
            if (itemLevel >= 0) {
                stack = stack.withMetadata(LEVEL_KEY, new BsonString(String.valueOf(itemLevel)));
            }
            SoulforgeConfig.log("[Soulforge] Engine: Metadata written successfully for " + itemId);
        } catch (Exception e) {
            SoulforgeConfig.log("[Soulforge] Engine: Infuse FAILED: " + e.getMessage());
            e.printStackTrace();
        }

        // Apply bonus durability by increasing the item's max durability
        Double bonusDurability = stats.get("bonus_durability");
        if (bonusDurability != null && bonusDurability > 0) {
            try {
                double baseMax = stack.getMaxDurability();
                if (baseMax > 0) {
                    double newMax = baseMax * (1.0 + bonusDurability);
                    stack = stack.withMaxDurability(newMax);
                    // Also top up current durability to the new max
                    stack = stack.withDurability(newMax);
                    SoulforgeConfig.log("[Soulforge] Engine: Bonus Durability +"
                            + String.format("%.1f%%", bonusDurability * 100)
                            + "  max " + String.format("%.0f", baseMax)
                            + " → " + String.format("%.0f", newMax));
                }
            } catch (Exception e) {
                SoulforgeConfig.log("[Soulforge] Engine: Bonus Durability FAILED: " + e.getMessage());
            }
        }

        return stack;
    }

    // ════════════════════════════════════════════════════════════════════
    //  Trait rolling — tiered cascade
    // ════════════════════════════════════════════════════════════════════

    /**
     * Tier order for cascading rolls.
     * Legendary item → rolls at: LEGENDARY, EPIC, RARE, UNCOMMON
     * Epic item      → rolls at: EPIC, RARE, UNCOMMON
     * Rare item      → rolls at: RARE, UNCOMMON
     * Uncommon item  → rolls at: UNCOMMON
     */
    private static final ItemTier[] TIER_CASCADE = {
            ItemTier.LEGENDARY, ItemTier.EPIC, ItemTier.RARE, ItemTier.UNCOMMON
    };

    private static List<SoulTraitRoll> rollTraits(@Nonnull ItemTier tier, boolean isWeapon,
                                                   boolean isBoots, boolean isGloves,
                                                   double levelMultiplier) {
        int slots = tier.getTraitSlots();

        List<SoulTrait> pool;
        if (isWeapon)     pool = SoulTrait.weaponPool();
        else if (isBoots)  pool = SoulTrait.bootsPool();
        else if (isGloves) pool = SoulTrait.glovesPool();
        else               pool = SoulTrait.armorPool();
        Collections.shuffle(pool, RNG);

        // Build the descending tier list for this item's tier
        // e.g. EPIC → [EPIC, RARE, UNCOMMON]
        List<ItemTier> rollTiers = new ArrayList<>();
        boolean found = false;
        for (ItemTier t : TIER_CASCADE) {
            if (t == tier) found = true;
            if (found) rollTiers.add(t);
        }

        List<SoulTraitRoll> result = new ArrayList<>();
        for (int i = 0; i < slots && !pool.isEmpty() && i < rollTiers.size(); i++) {
            SoulTrait trait = pool.remove(0);
            ItemTier rollAt = rollTiers.get(i);
            double value = trait.roll(rollAt.name());
            // Apply item level scaling: higher level items get stronger affixes
            value *= levelMultiplier;
            result.add(new SoulTraitRoll(trait, value, rollAt));
        }
        return result;
    }

    private static Map<String, Double> computeStats(@Nonnull List<SoulTraitRoll> rolls) {
        Map<String, Double> m = new HashMap<>();
        for (SoulTraitRoll r : rolls) m.merge(r.trait.getKey(), r.value, Double::sum);
        return m;
    }

    // ════════════════════════════════════════════════════════════════════
    //  Metadata readers
    // ════════════════════════════════════════════════════════════════════

    @Nullable
    public static ItemTier getTier(@Nonnull ItemStack stack) {
        try {
            String v = stack.getFromMetadataOrNull(TIER_KEY, Codec.STRING);
            return v != null ? ItemTier.fromQualityName(v) : null;
        } catch (Exception e) { return null; }
    }

    @Nonnull
    public static List<SoulTraitRoll> getTraits(@Nonnull ItemStack stack) {
        try {
            String v = stack.getFromMetadataOrNull(TRAITS_KEY, Codec.STRING);
            return v != null ? unpackTraits(v) : Collections.emptyList();
        } catch (Exception e) { return Collections.emptyList(); }
    }

    @Nonnull
    public static Map<String, Double> getStats(@Nonnull ItemStack stack) {
        try {
            String v = stack.getFromMetadataOrNull(STATS_KEY, Codec.STRING);
            return v != null ? unpackStats(v) : Collections.emptyMap();
        } catch (Exception e) { return Collections.emptyMap(); }
    }

    @Nullable
    public static String getTitle(@Nonnull ItemStack stack) {
        try { return stack.getFromMetadataOrNull(TITLE_KEY, Codec.STRING); }
        catch (Exception e) { return null; }
    }

    /**
     * Get the stored item level from metadata.
     * @return the item level, or -1 if not stored
     */
    public static int getStoredItemLevel(@Nonnull ItemStack stack) {
        try {
            String v = stack.getFromMetadataOrNull(LEVEL_KEY, Codec.STRING);
            return v != null ? Integer.parseInt(v) : -1;
        } catch (Exception e) { return -1; }
    }

    // ════════════════════════════════════════════════════════════════════
    //  Serialization helpers
    // ════════════════════════════════════════════════════════════════════

    @Nonnull
    private static String packTraits(@Nonnull List<SoulTraitRoll> rolls) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rolls.size(); i++) {
            if (i > 0) sb.append(',');
            SoulTraitRoll r = rolls.get(i);
            sb.append(r.trait.getKey()).append(':').append(String.format("%.4f", r.value));
            if (r.rollTier != null) sb.append('@').append(r.rollTier.name());
        }
        return sb.toString();
    }

    @Nonnull
    private static List<SoulTraitRoll> unpackTraits(@Nonnull String s) {
        if (s.isEmpty()) return Collections.emptyList();
        List<SoulTraitRoll> list = new ArrayList<>();
        for (String part : s.split(",")) {
            // Format: key:value or key:value@TIER
            String[] kv = part.split(":");
            if (kv.length != 2) continue;
            String traitKey = kv[0];
            String valAndTier = kv[1];
            SoulTrait t = SoulTrait.fromKey(traitKey);
            if (t == null) continue;
            try {
                ItemTier rollTier = null;
                String valStr = valAndTier;
                int atIdx = valAndTier.indexOf('@');
                if (atIdx >= 0) {
                    valStr = valAndTier.substring(0, atIdx);
                    rollTier = ItemTier.fromQualityName(valAndTier.substring(atIdx + 1));
                }
                list.add(new SoulTraitRoll(t, Double.parseDouble(valStr), rollTier));
            } catch (NumberFormatException ignored) {}
        }
        return list;
    }

    @Nonnull
    private static String packStats(@Nonnull Map<String, Double> stats) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (var entry : stats.entrySet()) {
            if (!first) sb.append(',');
            sb.append(entry.getKey()).append(':').append(String.format("%.4f", entry.getValue()));
            first = false;
        }
        return sb.toString();
    }

    @Nonnull
    private static Map<String, Double> unpackStats(@Nonnull String s) {
        if (s.isEmpty()) return Collections.emptyMap();
        Map<String, Double> m = new HashMap<>();
        for (String part : s.split(",")) {
            String[] kv = part.split(":");
            if (kv.length != 2) continue;
            try { m.put(kv[0], Double.parseDouble(kv[1])); }
            catch (NumberFormatException ignored) {}
        }
        return m;
    }
}
