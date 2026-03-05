package dev.hytalemodding.soulforging;

import com.hypixel.hytale.builtin.crafting.BenchRecipeRegistry;
import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import org.bson.BsonDocument;

import javax.annotation.Nonnull;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages dynamic salvage recipes for soul-infused items.
 *
 * Problem: the processing bench uses {@code ItemStack.isEquivalentType()}
 * to match input items against recipe inputs.  That method compares both
 * itemId AND metadata.  Since our infused items carry soul_ metadata keys,
 * they never match the vanilla recipe's clean (null-metadata) input.
 *
 * Solution: when an infused item is placed into a salvage bench we clone the
 * existing salvage recipe for that base item and register a variant whose
 * input {@link MaterialQuantity} carries the same metadata.  The recipe is
 * removed when the item leaves the bench (player takes it back) or when the
 * salvage completes.  This keeps the number of dynamic recipes minimal —
 * only items currently sitting in a bench have a recipe registered.
 */
public final class SoulforgeRecipeManager {

    private static final String LOG = "[Soulforge] RecipeManager: ";
    private static final String RECIPE_PREFIX = "soulforge_salvage_";

    /**
     * Maps a metadata fingerprint → dynamic recipe ID.
     * Fingerprint = itemId + "#" + metadata.hashCode().
     * This deduplicates: two identical items share one recipe.
     */
    private static final ConcurrentHashMap<String, String> FINGERPRINT_TO_RECIPE =
            new ConcurrentHashMap<>();

    /** Reverse map: recipe ID → fingerprint (for easy removal). */
    private static final ConcurrentHashMap<String, String> RECIPE_TO_FINGERPRINT =
            new ConcurrentHashMap<>();

    /** Cached reflection handle to CraftingPlugin.registries. */
    private static volatile Map<String, BenchRecipeRegistry> cachedRegistries;

    /** Cached reflection handle to CraftingRecipe.id field. */
    private static volatile Field idField;

    /** Cached reflection handle to CraftingRecipe.input field. */
    private static volatile Field inputField;

    /** Cached reflection handle to DefaultAssetMap.assetMap (the mutable inner map). */
    private static volatile Field assetMapField;

    private SoulforgeRecipeManager() {}

    // ════════════════════════════════════════════════════════════════════
    //  Public API
    // ════════════════════════════════════════════════════════════════════

    /**
     * Register a dynamic salvage recipe that matches the given infused item.
     * Call this when a soul-infused item enters a processing bench slot.
     * If a recipe already exists for this exact (itemId + metadata), it is reused.
     */
    public static void registerRecipeForItem(@Nonnull ItemStack infusedItem) {
        try {
            String itemId = infusedItem.getItemId();
            BsonDocument metadata = infusedItem.getMetadata();
            if (itemId == null || metadata == null) return;

            String fingerprint = fingerprint(itemId, metadata);

            // Already registered — nothing to do
            if (FINGERPRINT_TO_RECIPE.containsKey(fingerprint)) {
                SoulforgeConfig.log(LOG + "Recipe already exists for " + fingerprint);
                return;
            }

            // Find an existing (vanilla) salvage recipe for this base item
            CraftingRecipe original = findSalvageRecipe(itemId);
            if (original == null) {
                SoulforgeConfig.log(LOG + "No existing salvage recipe found for " + itemId);
                return;
            }

            // Build a unique recipe ID
            String recipeId = RECIPE_PREFIX + itemId + "_" + Long.toHexString(System.nanoTime());

            // Clone the original and patch the input to include our metadata
            CraftingRecipe clone = new CraftingRecipe(original);
            setId(clone, recipeId);
            patchInput(clone, itemId, metadata);

            // Register the recipe in the global (mutable) asset map
            getMutableAssetMap().put(recipeId, clone);

            // Register in the appropriate BenchRecipeRegistry and recompute
            Map<String, BenchRecipeRegistry> registries = getRegistries();
            if (registries != null && clone.getBenchRequirement() != null) {
                for (BenchRequirement br : clone.getBenchRequirement()) {
                    BenchRecipeRegistry reg = registries.get(br.id);
                    if (reg != null) {
                        reg.addRecipe(br, clone);
                        reg.recompute();
                    }
                }
            }

            // Track both directions
            FINGERPRINT_TO_RECIPE.put(fingerprint, recipeId);
            RECIPE_TO_FINGERPRINT.put(recipeId, fingerprint);

            SoulforgeConfig.log(LOG + "Registered: " + recipeId
                    + " (" + RECIPE_TO_FINGERPRINT.size() + " active)");
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "Failed to register recipe: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Remove the dynamic salvage recipe associated with the given item.
     * Call this when a soul-infused item leaves a processing bench
     * (player retrieves it) or when salvage completes.
     */
    public static void unregisterForItem(@Nonnull ItemStack infusedItem) {
        try {
            String itemId = infusedItem.getItemId();
            BsonDocument metadata = infusedItem.getMetadata();
            if (itemId == null || metadata == null) return;

            String fingerprint = fingerprint(itemId, metadata);
            String recipeId = FINGERPRINT_TO_RECIPE.remove(fingerprint);
            if (recipeId == null) return; // nothing registered

            RECIPE_TO_FINGERPRINT.remove(recipeId);
            removeFromStores(recipeId);

            SoulforgeConfig.log(LOG + "Unregistered: " + recipeId
                    + " (" + RECIPE_TO_FINGERPRINT.size() + " active)");
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "Unregister failed: " + e.getMessage());
        }
    }

    /**
     * Remove a single dynamic recipe by ID (e.g. from a craft-complete event).
     */
    public static void unregisterRecipe(@Nonnull String recipeId) {
        try {
            String fingerprint = RECIPE_TO_FINGERPRINT.remove(recipeId);
            if (fingerprint != null) {
                FINGERPRINT_TO_RECIPE.remove(fingerprint);
            }
            removeFromStores(recipeId);
            SoulforgeConfig.log(LOG + "Unregistered recipe: " + recipeId
                    + " (" + RECIPE_TO_FINGERPRINT.size() + " active)");
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "Unregister failed: " + e.getMessage());
        }
    }

    /**
     * Remove ALL dynamic recipes.  Call on plugin shutdown.
     */
    public static void cleanupAll() {
        List<String> ids = new ArrayList<>(RECIPE_TO_FINGERPRINT.keySet());
        FINGERPRINT_TO_RECIPE.clear();
        RECIPE_TO_FINGERPRINT.clear();
        int count = 0;
        for (String id : ids) {
            try { removeFromStores(id); count++; }
            catch (Exception ignored) {}
        }
        SoulforgeConfig.log(LOG + "Cleaned up " + count + " dynamic recipes.");
    }

    /**
     * Returns true if the given recipe ID is one of our dynamic recipes.
     */
    public static boolean isDynamicRecipe(@Nonnull String recipeId) {
        return RECIPE_TO_FINGERPRINT.containsKey(recipeId);
    }

    /**
     * How many dynamic recipes are currently registered.
     */
    public static int activeCount() {
        return RECIPE_TO_FINGERPRINT.size();
    }

    // ════════════════════════════════════════════════════════════════════
    //  Internals
    // ════════════════════════════════════════════════════════════════════

    /** Produce a dedup key from itemId + metadata hash. */
    private static String fingerprint(@Nonnull String itemId,
                                       @Nonnull BsonDocument metadata) {
        return itemId + "#" + metadata.hashCode();
    }

    /**
     * Find an existing salvage recipe that takes the given itemId as input.
     * Searches all recipes in the asset store.
     */
    private static CraftingRecipe findSalvageRecipe(@Nonnull String itemId) {
        try {
            Map<String, CraftingRecipe> assets = CraftingRecipe.getAssetMap().getAssetMap();
            for (CraftingRecipe recipe : assets.values()) {
                // Skip our own dynamic recipes
                String rid = recipe.getId();
                if (rid != null && rid.startsWith(RECIPE_PREFIX)) continue;

                MaterialQuantity[] inputs = recipe.getInput();
                if (inputs == null) continue;
                for (MaterialQuantity mq : inputs) {
                    if (itemId.equals(mq.getItemId())) return recipe;
                }
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "findSalvageRecipe error: " + e.getMessage());
        }
        return null;
    }

    /**
     * Patch the clone's input array: replace any MaterialQuantity whose
     * itemId matches with a new one that carries the given metadata.
     */
    private static void patchInput(@Nonnull CraftingRecipe clone,
                                    @Nonnull String itemId,
                                    @Nonnull BsonDocument metadata) throws Exception {
        MaterialQuantity[] origInputs = clone.getInput();
        MaterialQuantity[] newInputs = new MaterialQuantity[origInputs.length];
        for (int i = 0; i < origInputs.length; i++) {
            MaterialQuantity mq = origInputs[i];
            if (itemId.equals(mq.getItemId())) {
                newInputs[i] = new MaterialQuantity(
                        mq.getItemId(),
                        mq.getResourceTypeId(),
                        null, // tag not exposed publicly; salvage recipes use itemId
                        mq.getQuantity(),
                        metadata
                );
            } else {
                newInputs[i] = mq;
            }
        }
        getInputField().set(clone, newInputs);
    }

    /**
     * Remove a recipe from the CraftingRecipe asset map and all bench registries.
     */
    private static void removeFromStores(@Nonnull String recipeId) {
        try {
            getMutableAssetMap().remove(recipeId);
        } catch (Exception ignored) {}

        try {
            Map<String, BenchRecipeRegistry> regs = getRegistries();
            if (regs != null) {
                for (BenchRecipeRegistry reg : regs.values()) {
                    reg.removeRecipe(recipeId);
                }
                for (BenchRecipeRegistry reg : regs.values()) {
                    reg.recompute();
                }
            }
        } catch (Exception ignored) {}
    }

    // ── Reflection helpers ──────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private static Map<String, BenchRecipeRegistry> getRegistries() {
        if (cachedRegistries != null) return cachedRegistries;
        try {
            Field f = CraftingPlugin.class.getDeclaredField("registries");
            f.setAccessible(true);
            cachedRegistries = (Map<String, BenchRecipeRegistry>) f.get(null);
            return cachedRegistries;
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "Cannot access CraftingPlugin.registries: " + e.getMessage());
            return null;
        }
    }

    private static void setId(@Nonnull CraftingRecipe recipe, @Nonnull String id) throws Exception {
        if (idField == null) {
            idField = CraftingRecipe.class.getDeclaredField("id");
            idField.setAccessible(true);
        }
        idField.set(recipe, id);
    }

    private static Field getInputField() throws Exception {
        if (inputField == null) {
            inputField = CraftingRecipe.class.getDeclaredField("input");
            inputField.setAccessible(true);
        }
        return inputField;
    }

    /**
     * Access the mutable internal map inside DefaultAssetMap via reflection.
     * DefaultAssetMap.getAssetMap() wraps it with Collections.unmodifiableMap(),
     * so we need the raw field for put/remove operations.
     */
    @SuppressWarnings("unchecked")
    private static Map<String, CraftingRecipe> getMutableAssetMap() throws Exception {
        Object defaultAssetMap = CraftingRecipe.getAssetMap();
        if (assetMapField == null) {
            assetMapField = defaultAssetMap.getClass().getDeclaredField("assetMap");
            assetMapField.setAccessible(true);
        }
        return (Map<String, CraftingRecipe>) assetMapField.get(defaultAssetMap);
    }
}
