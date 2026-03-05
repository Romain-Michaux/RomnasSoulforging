package dev.hytalemodding.soulforging;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.InteractivelyPickupItemEvent;
import com.hypixel.hytale.server.core.event.events.entity.LivingEntityInventoryChangeEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerCraftEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.*;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Listens for inventory events and triggers soul infusion.
 *
 * Items are infused when:
 *   1. Picked up from the world
 *   2. Entering an inventory via crafting / trade / move
 *   3. Already present when a player joins (migration)
 */
public final class SoulforgeEvents {

    private static final String LOG = "[Soulforge] Events: ";
    private static final Set<UUID> MIGRATED = new HashSet<>();

    private SoulforgeEvents() {}

    // ── Pickup ──────────────────────────────────────────────────────────

    public static void onPickup(@Nonnull InteractivelyPickupItemEvent event) {
        try {
            ItemStack stack = event.getItemStack();
            if (stack == null || stack.isEmpty()) return;

            String itemId = stack.getItemId();
            SoulforgeConfig.log(LOG + "Pickup check: " + itemId
                    + " isWeapon=" + SoulforgeEngine.isWeapon(stack)
                    + " isArmor=" + SoulforgeEngine.isArmor(stack)
                    + " isQuality=" + (itemId != null && SoulforgeEngine.isQualityVariant(itemId))
                    + " isInfused=" + SoulforgeEngine.isInfused(stack));

            if (!eligible(stack)) {
                SoulforgeConfig.log(LOG + "Not eligible for infusion: " + itemId);
                return;
            }

            double chance = SoulforgeConfig.getInfusionChance();
            if (chance < 1.0 && Math.random() > chance) {
                SoulforgeConfig.log(LOG + "Infusion chance roll failed for " + itemId);
                return;
            }

            ItemStack infused = SoulforgeEngine.infuseItem(stack);
            event.setItemStack(infused);

            // Note: no player ref available on ECS pickup events.
            // The LivingEntityInventoryChangeEvent that follows will trigger the refresh.

            logInfusion(infused);
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "Pickup error: " + e.getMessage());
            e.printStackTrace();
        }
    }

    // ── Craft complete (cleanup dynamic salvage recipes) ──────────────

    public static void onPlayerCraft(@Nonnull PlayerCraftEvent event) {
        try {
            var recipe = event.getCraftedRecipe();
            if (recipe == null) return;
            String recipeId = recipe.getId();
            if (recipeId != null && SoulforgeRecipeManager.isDynamicRecipe(recipeId)) {
                SoulforgeRecipeManager.unregisterRecipe(recipeId);
                SoulforgeConfig.log(LOG + "Salvage complete — removed recipe: " + recipeId);
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "onPlayerCraft error: " + e.getMessage());
        }
    }

    // ── Inventory change ────────────────────────────────────────────────

    public static void onInventoryChange(@Nonnull LivingEntityInventoryChangeEvent event) {
        Transaction tx = event.getTransaction();
        if (!tx.succeeded()) return;

        ItemContainer container = event.getItemContainer();
        boolean changed = false;

        if (tx instanceof SlotTransaction st) {
            changed = handleSlot(st.getSlotAfter(), container, st.getSlot());
        } else if (tx instanceof ItemStackTransaction ist) {
            changed = handleStack(ist, container);
        } else if (tx instanceof MoveTransaction<?> mt) {
            changed = handleMove(mt, container);
        }

        // Refresh tooltip cache if we infused anything
        if (changed) {
            var entity = event.getEntity();
            if (entity instanceof Player player) {
                SoulforgeTooltipProvider.refreshPlayer(player.getUuid());
            }
        }

        // Always re-apply passive stats (health, stamina, speed, jump)
        // when equipment changes — even if no new infusion happened
        var entity = event.getEntity();
        if (entity instanceof Player player) {
            try {
                SoulforgeCombat.applyPassiveStatsOnEquipChange(player);
            } catch (Exception e) {
                SoulforgeConfig.log(LOG + "Passive stats update error: " + e.getMessage());
            }
        }
    }

    private static boolean handleSlot(ItemStack item, ItemContainer container, short slot) {
        if (item == null || item.isEmpty()) return false;
        ItemStack result = tryInfuse(item);
        if (result != null) {
            container.setItemStackForSlot(slot, result);
            return true;
        }
        return false;
    }

    private static boolean handleStack(ItemStackTransaction tx, ItemContainer container) {
        var slots = tx.getSlotTransactions();
        if (slots == null) return false;
        boolean changed = false;
        for (var st : slots) {
            if (!st.succeeded()) continue;
            if (handleSlot(st.getSlotAfter(), container, st.getSlot())) changed = true;
        }
        return changed;
    }

    private static boolean handleMove(MoveTransaction<?> mt, ItemContainer container) {
        Transaction add = mt.getAddTransaction();
        if (add == null || !add.succeeded()) return false;

        ItemContainer otherContainer = mt.getOtherContainer();
        ItemContainer dest = otherContainer != null ? otherContainer : container;

        boolean changed = false;
        if (add instanceof SlotTransaction st) {
            changed = handleSlot(st.getSlotAfter(), dest, st.getSlot());
        } else if (add instanceof ItemStackTransaction ist) {
            changed = handleStack(ist, dest);
        }

        // Manage dynamic salvage recipes for bench interactions
        if (otherContainer != null) {
            handleBenchRecipes(mt);
        }

        return changed;
    }

    /**
     * When an infused item leaves the player heading to another container
     * (likely a processing bench), register a dynamic salvage recipe.
     * When an infused item returns to the player, unregister it.
     */
    private static void handleBenchRecipes(MoveTransaction<?> mt) {
        try {
            Object moveType = mt.getMoveType();
            if (moveType == null) return;
            String direction = moveType.toString(); // "MOVE_FROM_SELF" or "MOVE_TO_SELF"

            if ("MOVE_FROM_SELF".equals(direction)) {
                // Item leaving the player → going to another container (bench)
                SlotTransaction remove = mt.getRemoveTransaction();
                if (remove == null) return;
                ItemStack item = remove.getSlotBefore();
                if (item != null && !item.isEmpty() && SoulforgeEngine.isInfused(item)) {
                    SoulforgeRecipeManager.registerRecipeForItem(item);
                    SoulforgeConfig.log(LOG + "Infused item placed in bench — recipe registered.");
                }
            } else if ("MOVE_TO_SELF".equals(direction)) {
                // Item entering the player ← from another container (bench)
                Transaction addTx = mt.getAddTransaction();
                if (addTx instanceof SlotTransaction st) {
                    ItemStack item = st.getSlotAfter();
                    if (item != null && !item.isEmpty() && SoulforgeEngine.isInfused(item)) {
                        SoulforgeRecipeManager.unregisterForItem(item);
                        SoulforgeConfig.log(LOG + "Infused item retrieved from bench — recipe removed.");
                    }
                } else if (addTx instanceof ItemStackTransaction ist) {
                    var slots = ist.getSlotTransactions();
                    if (slots != null) {
                        for (var s : slots) {
                            if (!s.succeeded()) continue;
                            ItemStack item = s.getSlotAfter();
                            if (item != null && !item.isEmpty() && SoulforgeEngine.isInfused(item)) {
                                SoulforgeRecipeManager.unregisterForItem(item);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "Bench recipe handling error: " + e.getMessage());
        }
    }

    @Nullable
    private static ItemStack tryInfuse(@Nonnull ItemStack stack) {
        if (!eligible(stack)) return null;
        double chance = SoulforgeConfig.getInfusionChance();
        if (chance < 1.0 && Math.random() > chance) return null;
        return SoulforgeEngine.infuseItem(stack);
    }

    // ── Player join migration ───────────────────────────────────────────

    public static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUuid();
        if (MIGRATED.contains(id)) return;
        MIGRATED.add(id);

        SoulforgeConfig.log(LOG + "Scanning inventory for " + id);
        int count = 0;
        count += scanContainer(player, "getStorage");
        count += scanContainer(player, "getHotbar");
        count += scanContainer(player, "getEquipment");
        count += scanContainer(player, "getTools");
        if (count > 0) {
            SoulforgeConfig.log(LOG + "Infused " + count + " existing items for " + id);
            SoulforgeTooltipProvider.refreshPlayer(id);
        }
    }

    private static int scanContainer(@Nonnull Player player, @Nonnull String getter) {
        int n = 0;
        try {
            var method = player.getClass().getMethod(getter);
            Object obj = method.invoke(player);
            if (!(obj instanceof ItemContainer container)) return 0;
            short cap = container.getCapacity();
            for (short slot = 0; slot < cap; slot++) {
                ItemStack item = container.getItemStack(slot);
                if (item == null || item.isEmpty()) continue;
                if (!eligible(item)) continue;
                ItemStack infused = SoulforgeEngine.infuseItem(item);
                container.setItemStackForSlot(slot, infused);
                n++;
            }
        } catch (Exception ignored) {}
        return n;
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    private static boolean eligible(@Nonnull ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (!SoulforgeEngine.isInfusable(stack)) return false;
        if (SoulforgeEngine.isProjectile(stack)) return false;
        if (SoulforgeEngine.isInfused(stack)) return false;
        String id = stack.getItemId();
        return id != null && SoulforgeEngine.isQualityVariant(id);
    }

    private static void logInfusion(@Nonnull ItemStack stack) {
        String title = SoulforgeEngine.getTitle(stack);
        ItemTier tier = SoulforgeEngine.getTier(stack);
        SoulforgeConfig.log(LOG + "Infused: "
                + (tier != null ? tier.name() : "?") + " "
                + (title != null ? title : "(unnamed)"));
    }
}
