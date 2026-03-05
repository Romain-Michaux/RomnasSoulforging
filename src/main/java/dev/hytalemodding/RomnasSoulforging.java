package dev.hytalemodding;

import com.hypixel.hytale.server.core.event.events.ecs.InteractivelyPickupItemEvent;
import com.hypixel.hytale.server.core.event.events.entity.LivingEntityInventoryChangeEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerCraftEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import dev.hytalemodding.soulforging.SoulforgeCombat;
import dev.hytalemodding.soulforging.SoulforgeConfig;
import dev.hytalemodding.soulforging.SoulforgeEvents;
import dev.hytalemodding.soulforging.SoulforgeRecipeManager;
import dev.hytalemodding.soulforging.SoulforgeTooltipProvider;
import dev.hytalemodding.soulforging.SouldebugCommand;
import dev.hytalemodding.soulforging.SoulstatsCommand;

import javax.annotation.Nonnull;

/**
 * Romna's Soulforging v1.0.0
 *
 * Items picked up from the world are infused with randomised soul traits
 * whose power is determined by the item's RQC quality tier.
 * Quality IS the tier: an Epic-quality weapon is an Epic-tier weapon.
 *
 * 8 soul traits:  Bonus Damage · Critical Chance · Critical Damage · Energy per Hit
 *                  Life Steal · Bonus Durability · Execute · Knockback Force
 *
 * 4 tiers (from RQC):
 *   Uncommon (1 trait) · Rare (2) · Epic (3) · Legendary (4)
 *
 * Dependency: DynamicTooltipsLib for per-item tooltip display.
 */
public class RomnasSoulforging extends JavaPlugin {

    private static final String TAG = "[Soulforge] ";

    public RomnasSoulforging(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        long t0 = System.currentTimeMillis();

        // 1 — Load configs
        SoulforgeConfig.load("mods/RomnasSoulforging");

        if (!SoulforgeConfig.isEnabled()) {
            SoulforgeConfig.log(TAG + "Disabled via config — skipping setup.");
            return;
        }

        // 2 — ECS combat system
        try {
            this.getEntityStoreRegistry().registerSystem(new SoulforgeCombat());
            SoulforgeConfig.log(TAG + "Combat system registered.");
        } catch (Exception e) {
            SoulforgeConfig.log(TAG + "Combat system failed: " + e.getMessage());
        }

        // 3 — Infusion event listeners
        this.getEventRegistry().registerGlobal(InteractivelyPickupItemEvent.class, SoulforgeEvents::onPickup);
        this.getEventRegistry().registerGlobal(LivingEntityInventoryChangeEvent.class, SoulforgeEvents::onInventoryChange);
        this.getEventRegistry().registerGlobal(PlayerCraftEvent.class, SoulforgeEvents::onPlayerCraft);
        SoulforgeConfig.log(TAG + "Infusion listeners registered.");

        // 4 — DynamicTooltipsLib provider
        if (SoulforgeTooltipProvider.register()) {
            SoulforgeConfig.log(TAG + "Tooltip provider registered.");
        } else {
            SoulforgeConfig.log(TAG + "Tooltip provider unavailable — tooltips disabled.");
        }

        // 5 — Migration for existing items on join
        this.getEventRegistry().registerGlobal(PlayerReadyEvent.class, SoulforgeEvents::onPlayerReady);
        SoulforgeConfig.log(TAG + "Migration handler registered.");

        // 6 — Commands
        try {
            this.getCommandRegistry().registerCommand(new SoulstatsCommand());
            SoulforgeConfig.log(TAG + "/soulstats command registered.");
            this.getCommandRegistry().registerCommand(new SouldebugCommand());
            SoulforgeConfig.log(TAG + "/souldebug command registered.");
        } catch (Exception e) {
            SoulforgeConfig.log(TAG + "Command registration failed: " + e.getMessage());
        }

        SoulforgeConfig.log(TAG + "=== Soulforge v1.0.0 ready in " + (System.currentTimeMillis() - t0) + " ms ===");
    }

    @Override
    protected void start() {
        SoulforgeConfig.log(TAG + "Soulforge started.");
    }

    @Override
    public void shutdown() {
        SoulforgeRecipeManager.cleanupAll();
        SoulforgeConfig.log(TAG + "Soulforge shutting down.");
    }
}
