package dev.hytalemodding.soulforging;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;

import javax.annotation.Nonnull;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * /soulstats — shows the player's combined soul trait stats
 * from the held weapon and all equipped armor pieces.
 *
 * Uses the Hytale {@link Message} API for proper chat formatting
 * (colour, bold) instead of legacy § codes.
 */
public final class SoulstatsCommand extends AbstractCommand {

    public SoulstatsCommand() {
        super("soulstats", "Show combined soul trait stats from weapon + armor");
    }

    @Override
    protected CompletableFuture<Void> execute(CommandContext ctx) {
        try {
            if (!ctx.isPlayer()) {
                ctx.sendMessage(Message.raw("This command can only be used by a player."));
                return CompletableFuture.completedFuture(null);
            }

            Player player = ctx.senderAs(Player.class);
            if (player == null) {
                ctx.sendMessage(Message.raw("Could not resolve player."));
                return CompletableFuture.completedFuture(null);
            }

            var inv = player.getInventory();
            if (inv == null) {
                ctx.sendMessage(Message.raw("No inventory found."));
                return CompletableFuture.completedFuture(null);
            }

            // ── Collect stats from weapon + armor ──────────────────────
            Map<String, Double> weaponCombined = new LinkedHashMap<>();
            Map<String, Double> armorCombined  = new LinkedHashMap<>();
            Map<String, Double> bootsCombined  = new LinkedHashMap<>();

            ItemStack heldItem = inv.getActiveHotbarItem();
            if (heldItem != null && !heldItem.isEmpty() && SoulforgeEngine.isInfused(heldItem)) {
                Map<String, Double> stats = SoulforgeEngine.getStats(heldItem);
                for (var entry : stats.entrySet()) {
                    weaponCombined.merge(entry.getKey(), entry.getValue(), Double::sum);
                }
            }

            ItemContainer armor = inv.getArmor();
            if (armor != null) {
                short cap = armor.getCapacity();
                for (short slot = 0; slot < cap; slot++) {
                    ItemStack piece = armor.getItemStack(slot);
                    if (piece == null || piece.isEmpty()) continue;
                    if (!SoulforgeEngine.isInfused(piece)) continue;
                    Map<String, Double> stats = SoulforgeEngine.getStats(piece);
                    boolean isBoots = SoulforgeEngine.isBoots(piece);
                    for (var entry : stats.entrySet()) {
                        if (isBoots) {
                            bootsCombined.merge(entry.getKey(), entry.getValue(), Double::sum);
                        } else {
                            armorCombined.merge(entry.getKey(), entry.getValue(), Double::sum);
                        }
                    }
                }
            }

            // ── Header ────────────────────────────────────────────────
            ctx.sendMessage(Message.raw("═══ Soul Stats ═══").color("gold").bold(true));

            if (weaponCombined.isEmpty() && armorCombined.isEmpty() && bootsCombined.isEmpty()) {
                ctx.sendMessage(Message.raw("No soul traits active. Equip infused gear!").color("gray"));
                return CompletableFuture.completedFuture(null);
            }

            // ── Weapon traits ─────────────────────────────────────────
            if (!weaponCombined.isEmpty()) {
                int weaponLevel = SoulforgeEngine.getStoredItemLevel(heldItem);
                String levelStr = (weaponLevel >= 0) ? " (iLvl " + weaponLevel + ")" : "";
                ctx.sendMessage(Message.raw("  Weapon" + levelStr).color("white").bold(true));
                printTraitLines(ctx, weaponCombined);
            }

            // ── Armor traits ──────────────────────────────────────────
            if (!armorCombined.isEmpty()) {
                ctx.sendMessage(Message.raw("  Armor").color("white").bold(true));
                printTraitLines(ctx, armorCombined);
            }

            // ── Boots traits ──────────────────────────────────────────
            if (!bootsCombined.isEmpty()) {
                ctx.sendMessage(Message.raw("  Boots").color("white").bold(true));
                printTraitLines(ctx, bootsCombined);
            }

        } catch (Exception e) {
            SoulforgeConfig.log("[Soulforge] Command error: " + e.getMessage());
            e.printStackTrace();
            ctx.sendMessage(Message.raw("Error reading soul stats: " + e.getMessage()).color("red"));
        }

        return CompletableFuture.completedFuture(null);
    }

    // ── Helpers ────────────────────────────────────────────────────────

    private void printTraitLines(@Nonnull CommandContext ctx,
                                 @Nonnull Map<String, Double> stats) {
        List<Map.Entry<String, Double>> sorted = new ArrayList<>(stats.entrySet());
        sorted.sort(Comparator.comparing(e -> {
            SoulTrait t = SoulTrait.fromKey(e.getKey());
            return (t != null) ? t.getDisplayName() : e.getKey();
        }));

        for (var entry : sorted) {
            SoulTrait trait = SoulTrait.fromKey(entry.getKey());
            String name = (trait != null) ? trait.getDisplayName() : entry.getKey();
            double value = entry.getValue();

            String formatted;
            if (trait != null && trait.getScale() == TraitScale.PERCENTAGE) {
                formatted = String.format("%+.1f%%", value * 100.0);
            } else {
                formatted = String.format("%+.1f", value);
            }

            String color = (value >= 0) ? "green" : "red";
            ctx.sendMessage(
                Message.raw("    " + pad(name, 22) + " ")
                       .color(color)
                       .insert(Message.raw(formatted).color(color))
            );
        }
    }

    @Nonnull
    private static String pad(@Nonnull String s, int width) {
        if (s.length() >= width) return s;
        return s + " ".repeat(width - s.length());
    }
}
