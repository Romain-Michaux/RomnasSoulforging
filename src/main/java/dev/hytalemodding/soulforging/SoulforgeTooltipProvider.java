package dev.hytalemodding.soulforging;

import org.herolias.tooltips.api.DynamicTooltipsApi;
import org.herolias.tooltips.api.DynamicTooltipsApiProvider;
import org.herolias.tooltips.api.TooltipData;
import org.herolias.tooltips.api.TooltipPriority;
import org.herolias.tooltips.api.TooltipProvider;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Provides per-instance soul trait tooltips via DynamicTooltipsLib.
 *
 * Each infused weapon gets:
 *   - A custom display name (the forged title) in the tier colour
 *   - A tier badge line (e.g. "◆ LEGENDARY ◆")
 *   - Colour-coded trait stats (green positive, red negative)
 *   - The tier's quality index for rarity glow
 *
 * Locale-aware: trait names resolve from the player's language
 * when translation keys are available.
 */
public final class SoulforgeTooltipProvider implements TooltipProvider {

    private static final String PROVIDER_ID = "romnas-soulforging:soulforge";
    private static final String LOG = "[Soulforge] TooltipProvider: ";

    // Metadata key prefix used by SoulforgeEngine
    private static final String META_FORGED = "soul_forged";
    private static final String META_TIER   = "soul_tier";
    private static final String META_TRAITS = "soul_traits";
    private static final String META_TITLE  = "soul_title";
    private static final String META_LEVEL  = "soul_item_level";

    // Cached API reference for invalidation calls
    private static DynamicTooltipsApi cachedApi;

    // ── Registration ────────────────────────────────────────────────────

    /**
     * Attempt to register this provider with DynamicTooltipsLib.
     * Returns true if registration succeeded, false if the lib is absent.
     */
    public static boolean register() {
        try {
            DynamicTooltipsApi api = DynamicTooltipsApiProvider.get();
            if (api == null) {
                SoulforgeConfig.log(LOG + "DynamicTooltipsLib API not available.");
                return false;
            }
            cachedApi = api;
            api.registerProvider(new SoulforgeTooltipProvider());
            SoulforgeConfig.log(LOG + "Registered with DynamicTooltipsLib.");
            return true;
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "Registration failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * Notify DynamicTooltipsLib that a player's item tooltips need refreshing.
     * Call this after infusing an item so the client sees updated tooltips.
     */
    public static void refreshPlayer(@Nonnull UUID playerUuid) {
        try {
            if (cachedApi != null) {
                cachedApi.invalidatePlayer(playerUuid);
                cachedApi.refreshPlayer(playerUuid);
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "Failed to refresh player " + playerUuid + ": " + e.getMessage());
        }
    }

    // ── TooltipProvider interface ───────────────────────────────────────

    @Override
    public String getProviderId() {
        return PROVIDER_ID;
    }

    @Override
    public int getPriority() {
        return TooltipPriority.DEFAULT;
    }

    @Override
    public TooltipData getTooltipData(String itemId, String metadata) {
        // Debug: log every call so we can see what the lib passes us
        SoulforgeConfig.log(LOG + "getTooltipData called — itemId=" + itemId
                + " metadata=" + (metadata != null ? metadata : "null"));

        if (metadata == null || !metadata.contains(META_FORGED)) return null;

        // Parse metadata fields — they are stored as key=value pairs by the engine
        String tierName   = extractMeta(metadata, META_TIER);
        String traitsRaw  = extractMeta(metadata, META_TRAITS);
        String title      = extractMeta(metadata, META_TITLE);
        String levelStr   = extractMeta(metadata, META_LEVEL);

        if (tierName == null || traitsRaw == null) return null;

        ItemTier tier = ItemTier.fromQualityName(tierName);
        if (tier == null) return null;

        List<SoulTraitRoll> traits = parseTraits(traitsRaw);
        String tierColor    = tier.getColor();
        String tierColorDim = dimColor(tierColor, 0.60);
        String tierLabel    = tier.getDisplayName().toUpperCase();

        // Parse item level for display and range scaling
        int itemLevel = -1;
        double levelMult = 1.0;
        if (levelStr != null) {
            try {
                itemLevel = Integer.parseInt(levelStr);
                levelMult = SoulforgeConfig.getItemLevelMultiplier(itemLevel);
            } catch (NumberFormatException ignored) {}
        }

        // Build hash from all variable state
        String hashInput = "soulforge:" + tierName + ":" + traitsRaw + ":" + itemLevel;

        TooltipData.Builder builder = TooltipData.builder()
                .hashInput(hashInput);

        // Override item name with the forged title in tier colour
        if (title != null && !title.isEmpty()) {
            builder.nameOverride(title);
        }

        // Item level line (if available)
        if (itemLevel >= 0) {
            builder.addLine("<color is=\"#8892a8\">Item Level " + itemLevel + "</color>");
        }

        // "SOUL TRAITS" header
        if (!traits.isEmpty()) {
            builder.addLine("<color is=\"#5c6a82\">SOUL TRAITS</color>");

            // Sort traits by roll tier: Legendary first → Uncommon last
            List<SoulTraitRoll> sorted = new java.util.ArrayList<>(traits);
            sorted.sort((a, b) -> {
                int aOrd = a.rollTier != null ? a.rollTier.ordinal() : -1;
                int bOrd = b.rollTier != null ? b.rollTier.ordinal() : -1;
                return Integer.compare(bOrd, aOrd); // higher ordinal (Legendary=3) first
            });

            for (SoulTraitRoll roll : sorted) {
                // Color the stat line by its roll tier color (green/blue/purple/orange)
                String statColor;
                if (roll.rollTier != null) {
                    statColor = roll.rollTier.getColor();
                } else {
                    statColor = (roll.value >= 0) ? "#6ee7b7" : "#f87171";
                }
                String traitName = roll.trait.getDisplayName();
                // Look up the tier-specific min/max for this trait using the roll's tier
                // and scale by the item level multiplier so the range display matches
                String rollTierName = (roll.rollTier != null) ? roll.rollTier.name() : tierName;
                double tMin = roll.trait.getMinValue(rollTierName) * levelMult;
                double tMax = roll.trait.getMaxValue(rollTierName) * levelMult;
                String rangeStr;
                if (roll.trait.getScale() == TraitScale.FLAT) {
                    rangeStr = String.format("[%.1f - %.1f]", tMin, tMax);
                } else {
                    rangeStr = String.format("[%.0f%% - %.0f%%]", tMin * 100, tMax * 100);
                }
                builder.addLine("<color is=\"" + statColor + "\"> "
                        + esc(traitName) + "  " + esc(roll.formatValue())
                        + "</color> <color is=\"#8892a8\"> " + esc(rangeStr) + "</color>");
            }
        }

        return builder.build();
    }

    // ── Metadata parsing ────────────────────────────────────────────────

    /**
     * Extract a value from the raw metadata string.
     * DynamicTooltipsLib passes the protocol's ItemWithAllMetadata.metadata
     * field directly. This is the BSON document serialised as a string,
     * which typically looks like a JSON object:
     *   {"soul_forged": "true", "soul_tier": "LEGENDARY", ...}
     *
     * We support multiple formats for robustness:
     *   1. JSON-style: "key": "value" or "key":"value"
     *   2. Key=value;key=value (legacy/fallback)
     *   3. Key=value,key=value (legacy/fallback)
     */
    @Nullable
    private static String extractMeta(@Nonnull String metadata, @Nonnull String key) {
        // 1. JSON-style: look for "key":"value" or "key": "value"
        //    Handles both quoted and unquoted values
        String jsonResult = extractJsonValue(metadata, key);
        if (jsonResult != null) return jsonResult;

        // 2. Key=value with semicolon separators
        for (String segment : metadata.split(";")) {
            String[] kv = segment.split("=", 2);
            if (kv.length == 2 && kv[0].trim().equals(key)) {
                return kv[1].trim();
            }
        }

        // 3. Key=value with comma separators
        for (String segment : metadata.split(",")) {
            String[] kv = segment.split("=", 2);
            if (kv.length == 2 && kv[0].trim().equals(key)) {
                return kv[1].trim();
            }
        }

        return null;
    }

    /**
     * Extract a value from a JSON-style metadata string.
     * Handles: "key":"value", "key": "value", "key":value
     */
    @Nullable
    private static String extractJsonValue(@Nonnull String json, @Nonnull String key) {
        // Look for "key" followed by : and a value
        String quotedKey = "\"" + key + "\"";
        int keyIdx = json.indexOf(quotedKey);
        if (keyIdx < 0) return null;

        int colonIdx = json.indexOf(':', keyIdx + quotedKey.length());
        if (colonIdx < 0) return null;

        // Skip whitespace after colon
        int valStart = colonIdx + 1;
        while (valStart < json.length() && json.charAt(valStart) == ' ') valStart++;
        if (valStart >= json.length()) return null;

        if (json.charAt(valStart) == '"') {
            // Quoted value — find closing quote (handle escaped quotes)
            int valEnd = valStart + 1;
            while (valEnd < json.length()) {
                if (json.charAt(valEnd) == '"' && json.charAt(valEnd - 1) != '\\') break;
                valEnd++;
            }
            if (valEnd >= json.length()) return null;
            return json.substring(valStart + 1, valEnd);
        } else {
            // Unquoted value — read until comma, brace, or end
            int valEnd = valStart;
            while (valEnd < json.length()) {
                char c = json.charAt(valEnd);
                if (c == ',' || c == '}' || c == ']') break;
                valEnd++;
            }
            return json.substring(valStart, valEnd).trim();
        }
    }

    /**
     * Parse a traits string like "bonus_damage:0.1500@LEGENDARY,life_steal:0.0800@EPIC" into rolls.
     * Also supports legacy format without @TIER.
     */
    @Nonnull
    private static List<SoulTraitRoll> parseTraits(@Nonnull String raw) {
        if (raw.isEmpty()) return List.of();
        java.util.ArrayList<SoulTraitRoll> list = new java.util.ArrayList<>();
        for (String part : raw.split(",")) {
            String[] kv = part.split(":");
            if (kv.length != 2) continue;
            SoulTrait t = SoulTrait.fromKey(kv[0]);
            if (t == null) continue;
            try {
                String valAndTier = kv[1];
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

    // ── Utility ─────────────────────────────────────────────────────────

    @Nonnull
    private static String esc(@Nonnull String text) {
        return text.replace("&", "&amp;")
                   .replace("<", "&lt;")
                   .replace(">", "&gt;")
                   .replace("\"", "&quot;");
    }

    @Nonnull
    private static String dimColor(@Nonnull String hex, double factor) {
        try {
            String h = hex.startsWith("#") ? hex.substring(1) : hex;
            int r = (int) (Integer.parseInt(h.substring(0, 2), 16) * factor);
            int g = (int) (Integer.parseInt(h.substring(2, 4), 16) * factor);
            int b = (int) (Integer.parseInt(h.substring(4, 6), 16) * factor);
            return String.format("#%02x%02x%02x", clamp(r), clamp(g), clamp(b));
        } catch (Exception e) {
            return hex;
        }
    }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }
}
