package dev.hytalemodding.soulforging;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A single soul trait roll — pairs a {@link SoulTrait} with the
 * randomly-rolled numeric value and the tier at which it was rolled.
 *
 * <p>Flat-scale traits display as absolute values (e.g. "+5"),
 * while percentage-scale traits display as percentages (e.g. "+15%").</p>
 */
public final class SoulTraitRoll {

    @Nonnull public final SoulTrait trait;
    public final double value;
    /** The tier at which this individual stat was rolled (e.g. a Rare-quality stat on a Legendary item). */
    @Nullable public final ItemTier rollTier;

    public SoulTraitRoll(@Nonnull SoulTrait trait, double value) {
        this(trait, value, null);
    }

    public SoulTraitRoll(@Nonnull SoulTrait trait, double value, @Nullable ItemTier rollTier) {
        this.trait = trait;
        this.value = value;
        this.rollTier = rollTier;
    }

    /**
     * Format the value for display.
     * FLAT  → "+5.0" or "-5.0"
     * PERCENTAGE → "+15.00%" or "-15.00%"
     */
    @Nonnull
    public String formatValue() {
        if (trait.getScale() == TraitScale.FLAT) {
            String sign = (value >= 0) ? "+" : "";
            return String.format("%s%.1f", sign, value);
        } else {
            String sign = (value >= 0) ? "+" : "";
            return String.format("%s%.2f%%", sign, value * 100);
        }
    }

    @Override
    public String toString() {
        return trait.getKey() + ":" + value + (rollTier != null ? "@" + rollTier.name() : "");
    }
}
