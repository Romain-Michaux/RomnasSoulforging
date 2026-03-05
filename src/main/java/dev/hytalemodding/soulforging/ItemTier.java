package dev.hytalemodding.soulforging;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Rarity tiers for soul-forged items.
 *
 * Each tier has a configurable number of trait slots, a value cap,
 * a display colour, and a human-readable name.  Configuration values
 * are loaded from {@link SoulforgeConfig} at runtime.
 */
public enum ItemTier {

    UNCOMMON("Uncommon"),
    RARE("Rare"),
    EPIC("Epic"),
    LEGENDARY("Legendary");

    private final String displayName;

    ItemTier(String displayName) {
        this.displayName = displayName;
    }

    /** Human-readable name (e.g. "Legendary"). */
    @Nonnull
    public String getDisplayName() { return displayName; }

    /** Number of trait slots this tier allows (from config, default 1). */
    public int getTraitSlots() {
        return SoulforgeConfig.getTierTraitSlots(name());
    }

    /** Maximum stat value cap for rolls (from config, default 0.35). */
    public double getValueCap() {
        return SoulforgeConfig.getTierValueCap(name());
    }

    /** Hex colour string for this tier (from config). */
    @Nonnull
    public String getColor() {
        return SoulforgeConfig.getTierColor(name());
    }

    /**
     * Look up a tier by its quality / display name (case-insensitive).
     * Matches against both {@link #name()} and {@link #getDisplayName()}.
     */
    @Nullable
    public static ItemTier fromQualityName(@Nonnull String name) {
        for (ItemTier t : values()) {
            if (t.name().equalsIgnoreCase(name) || t.displayName.equalsIgnoreCase(name)) {
                return t;
            }
        }
        return null;
    }
}
