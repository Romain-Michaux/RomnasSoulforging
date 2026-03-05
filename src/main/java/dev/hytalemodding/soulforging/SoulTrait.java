package dev.hytalemodding.soulforging;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Soul traits that can manifest on weapons and armor.
 *
 * Each trait belongs to a {@link GearSlot} — WEAPON, ARMOR,
 * or BOTH — so that infusion rolls pick from the correct pool
 * depending on the item type.
 *
 * Value ranges are loaded from traits_config.json via
 * {@link SoulforgeConfig}.
 */
public enum SoulTrait {

    // ── Weapon-only traits ────────────────────────────────────────────
    /** Bonus damage multiplier. */
    BONUS_DAMAGE("bonus_damage", TraitScale.PERCENTAGE, "Bonus Damage", GearSlot.WEAPON),

    /** Critical strike chance (0.0–1.0). Rolls on weapons and gloves. */
    CRITICAL_CHANCE("critical_chance", TraitScale.PERCENTAGE, "Critical Chance", GearSlot.WEAPON_GLOVES),

    /** Critical damage multiplier bonus. Rolls on weapons and gloves. */
    CRITICAL_DAMAGE("critical_damage", TraitScale.PERCENTAGE, "Critical Damage", GearSlot.WEAPON_GLOVES),

    /** Energy gained per hit. */
    ENERGY_PER_HIT("energy_per_hit", TraitScale.PERCENTAGE, "Energy per Hit", GearSlot.WEAPON),

    /** Percentage of damage healed to attacker. */
    LIFE_STEAL("life_steal", TraitScale.PERCENTAGE, "Life Steal", GearSlot.WEAPON),

    /** Bonus damage when target is below 30% HP. */
    EXECUTE("execute", TraitScale.PERCENTAGE, "Execute (\u226430% HP)", GearSlot.WEAPON),

    /** Knockback force bonus. */
    KNOCKBACK_FORCE("knockback_force", TraitScale.PERCENTAGE, "Knockback Force", GearSlot.WEAPON),

    /** Flat bonus damage added to each hit. */
    FLAT_DAMAGE("flat_damage", TraitScale.FLAT, "Flat Damage", GearSlot.WEAPON),

    // ── Shared traits ─────────────────────────────────────────────────
    /** Bonus durability percentage. */
    BONUS_DURABILITY("bonus_durability", TraitScale.PERCENTAGE, "Bonus Durability", GearSlot.BOTH),

    // ── Armor-only traits ─────────────────────────────────────────────
    /** General incoming damage reduction. */
    DAMAGE_RESISTANCE("damage_resistance", TraitScale.PERCENTAGE, "Damage Resistance", GearSlot.ARMOR),

    /** Fire / burn damage reduction. */
    FIRE_RESISTANCE("fire_resistance", TraitScale.PERCENTAGE, "Fire Resistance", GearSlot.ARMOR),

    /** Poison / toxic damage reduction. */
    POISON_RESISTANCE("poison_resistance", TraitScale.PERCENTAGE, "Poison Resistance", GearSlot.ARMOR),

    /** Explosion damage reduction.  DISABLED — blast is environmental damage. */
    BLAST_PROTECTION("blast_protection", TraitScale.PERCENTAGE, "Blast Protection", GearSlot.DISABLED),

    /** Fall damage reduction. Boots-only trait. */
    FEATHER_FALLING("feather_falling", TraitScale.PERCENTAGE, "Feather Falling", GearSlot.BOOTS),

    /** Reflects a percentage of melee damage back to the attacker. */
    THORNS("thorns", TraitScale.PERCENTAGE, "Thorns", GearSlot.ARMOR),

    /** Bonus max health percentage. */
    HEALTH_BOOST("health_boost", TraitScale.PERCENTAGE, "Health Boost", GearSlot.ARMOR),

    /** Chance to completely dodge incoming damage. */
    DODGE_CHANCE("dodge_chance", TraitScale.PERCENTAGE, "Dodge Chance", GearSlot.ARMOR),

    /** Flat bonus to max health. */
    FLAT_HEALTH("flat_health", TraitScale.FLAT, "Flat Health", GearSlot.ARMOR),

    // ── Boots-only traits ─────────────────────────────────────────────
    /** Jump height bonus percentage. */
    JUMP_HEIGHT("jump_height", TraitScale.PERCENTAGE, "Jump Height", GearSlot.BOOTS),

    /** Movement speed bonus percentage. */
    SPEED_BOOST("speed_boost", TraitScale.PERCENTAGE, "Speed Boost", GearSlot.BOOTS),

    // ── Armor stamina traits ──────────────────────────────────────────
    /** Flat bonus to max stamina. */
    FLAT_STAMINA("flat_stamina", TraitScale.FLAT, "Flat Stamina", GearSlot.ARMOR),

    /** Bonus max stamina percentage. */
    STAMINA_BOOST("stamina_boost", TraitScale.PERCENTAGE, "Stamina Boost", GearSlot.ARMOR);

    // ── Gear-slot classification ──────────────────────────────────────
    public enum GearSlot { WEAPON, ARMOR, BOTH, BOOTS, GLOVES, WEAPON_GLOVES, DISABLED }

    private final String key;
    private final TraitScale scale;
    private final String displayName;
    private final GearSlot gearSlot;

    SoulTrait(String key, TraitScale scale, String displayName, GearSlot gearSlot) {
        this.key = key;
        this.scale = scale;
        this.displayName = displayName;
        this.gearSlot = gearSlot;
    }

    @Nonnull public String getKey()         { return key; }
    @Nonnull public TraitScale getScale()   { return scale; }
    @Nonnull public String getDisplayName() { return displayName; }
    @Nonnull public GearSlot getGearSlot()  { return gearSlot; }

    /** Returns true if this trait can appear on weapons. */
    public boolean isWeaponTrait() { return gearSlot == GearSlot.WEAPON || gearSlot == GearSlot.BOTH || gearSlot == GearSlot.WEAPON_GLOVES; }

    /** Returns true if this trait can appear on non-boot armor. */
    public boolean isArmorTrait()  { return gearSlot == GearSlot.ARMOR  || gearSlot == GearSlot.BOTH; }

    /** Returns true if this trait can appear on boots. */
    public boolean isBootsTrait()  { return gearSlot == GearSlot.BOOTS  || gearSlot == GearSlot.BOTH; }

    /** Returns true if this trait can appear on gloves. */
    public boolean isGlovesTrait() { return gearSlot == GearSlot.GLOVES || gearSlot == GearSlot.BOTH || gearSlot == GearSlot.WEAPON_GLOVES; }

    /** All traits eligible for weapon infusion. */
    @Nonnull
    public static List<SoulTrait> weaponPool() {
        List<SoulTrait> pool = new ArrayList<>();
        for (SoulTrait t : values()) if (t.isWeaponTrait()) pool.add(t);
        return pool;
    }

    /** All traits eligible for non-boot armor infusion. */
    @Nonnull
    public static List<SoulTrait> armorPool() {
        List<SoulTrait> pool = new ArrayList<>();
        for (SoulTrait t : values()) if (t.isArmorTrait()) pool.add(t);
        return pool;
    }

    /** All traits eligible for boots infusion (armor + boots-specific). */
    @Nonnull
    public static List<SoulTrait> bootsPool() {
        List<SoulTrait> pool = new ArrayList<>();
        for (SoulTrait t : values()) if (t.isBootsTrait() || t.isArmorTrait()) pool.add(t);
        return pool;
    }

    /** All traits eligible for gloves infusion (armor + gloves-specific like crit). */
    @Nonnull
    public static List<SoulTrait> glovesPool() {
        List<SoulTrait> pool = new ArrayList<>();
        for (SoulTrait t : values()) if (t.isGlovesTrait() || t.isArmorTrait()) pool.add(t);
        return pool;
    }

    /** Min value from config (fallback 0.05). Uses global range. */
    public double getMinValue() {
        SoulforgeConfig.TraitRange r = SoulforgeConfig.getTraitRange(key);
        return (r != null) ? r.min : 0.05;
    }

    /** Max value from config (fallback 0.50). Uses global range. */
    public double getMaxValue() {
        SoulforgeConfig.TraitRange r = SoulforgeConfig.getTraitRange(key);
        return (r != null) ? r.max : 0.50;
    }

    /** Min value for a specific tier. */
    public double getMinValue(@Nonnull String tierName) {
        SoulforgeConfig.TraitRange r = SoulforgeConfig.getTraitRange(key, tierName);
        return (r != null) ? r.min : getMinValue();
    }

    /** Max value for a specific tier. */
    public double getMaxValue(@Nonnull String tierName) {
        SoulforgeConfig.TraitRange r = SoulforgeConfig.getTraitRange(key, tierName);
        return (r != null) ? r.max : getMaxValue();
    }

    /** Roll a random value between min and max for the global range. */
    public double roll() {
        double min = getMinValue();
        double max = getMaxValue();
        return min + Math.random() * (max - min);
    }

    /** Roll a random value between tier-specific min and max. */
    public double roll(@Nonnull String tierName) {
        double min = getMinValue(tierName);
        double max = getMaxValue(tierName);
        return min + Math.random() * (max - min);
    }

    @Nullable
    public static SoulTrait fromKey(@Nonnull String key) {
        for (SoulTrait t : values()) {
            if (t.key.equals(key)) return t;
        }
        return null;
    }

    /** Resolve by display name (case-insensitive). */
    @Nullable
    public static SoulTrait fromDisplayName(@Nonnull String name) {
        for (SoulTrait t : values()) {
            if (t.displayName.equalsIgnoreCase(name)) return t;
        }
        return null;
    }

    /**
     * Resolve a config key that may be either an internal key ("bonus_damage")
     * or a display name ("Bonus Damage") to the internal key.
     * Returns the input unchanged if no match is found.
     */
    @Nonnull
    public static String resolveToKey(@Nonnull String configKey) {
        SoulTrait t = fromKey(configKey);
        if (t != null) return t.key;
        t = fromDisplayName(configKey);
        if (t != null) return t.key;
        return configKey;
    }

    /**
     * Resolve an internal key to its display name.
     * Returns the input unchanged if no match is found.
     */
    @Nonnull
    public static String resolveToDisplayName(@Nonnull String key) {
        SoulTrait t = fromKey(key);
        if (t != null) return t.displayName;
        return key;
    }
}
