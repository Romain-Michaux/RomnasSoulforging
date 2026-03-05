package dev.hytalemodding.soulforging;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;

/**
 * Generates flavour titles for infused items.
 *
 * Naming rules:
 *   - Legendary-tier stat → adds a PREFIX  (e.g. "Ferocious")
 *   - Epic-tier stat      → adds a SUFFIX  (e.g. "of Fortitude")
 *   - Rare / Uncommon stats do NOT affect the name
 *   - Only Epic and Legendary items can therefore have special names
 *
 * Examples:
 *   Uncommon:  "Copper Helmet"       (no affix)
 *   Rare:      "Copper Helmet"       (no affix)
 *   Epic:      "Copper Helmet of Fortitude"  (suffix from epic stat)
 *   Legendary: "Ferocious Copper Sword of Fortitude" (prefix from legendary stat, suffix from epic stat)
 */
public final class TitleForge {

    private TitleForge() {}

    /**
     * Forge a title for the given base name, tier and traits.
     */
    @Nonnull
    public static String forge(@Nonnull String baseName,
                               @Nonnull ItemTier tier,
                               @Nonnull List<SoulTraitRoll> traits) {

        // Find the legendary-tier roll (for prefix) and epic-tier roll (for suffix)
        SoulTraitRoll legendaryRoll = findRollAtTier(traits, ItemTier.LEGENDARY);
        SoulTraitRoll epicRoll      = findRollAtTier(traits, ItemTier.EPIC);

        StringBuilder sb = new StringBuilder();

        // Prefix from legendary stat
        if (legendaryRoll != null) {
            String prefix = SoulforgeConfig.pickPrefix(legendaryRoll.trait.getKey());
            if (prefix != null) sb.append(prefix).append(' ');
        }

        sb.append(baseName);

        // Suffix from epic stat
        if (epicRoll != null) {
            String suffix = SoulforgeConfig.pickSuffix(epicRoll.trait.getKey());
            if (suffix != null) sb.append(' ').append(suffix);
        }

        return sb.toString();
    }

    @Nullable
    private static SoulTraitRoll findRollAtTier(@Nonnull List<SoulTraitRoll> rolls,
                                                 @Nonnull ItemTier tier) {
        for (SoulTraitRoll r : rolls) {
            if (r.rollTier == tier) return r;
        }
        return null;
    }
}
