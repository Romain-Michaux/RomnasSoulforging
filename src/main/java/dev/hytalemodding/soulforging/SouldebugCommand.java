package dev.hytalemodding.soulforging;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.entity.entities.Player;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * /souldebug — toggles real-time combat debug output in chat.
 *
 * When enabled, every damage event processed by the Soulforge combat
 * system sends detailed modifier breakdowns to the player's chat
 * (attacker AND defender sides).
 */
public final class SouldebugCommand extends AbstractCommand {

    /** Players with debug mode enabled (by UUID). */
    private static final Set<UUID> DEBUG_PLAYERS = Collections.synchronizedSet(new HashSet<>());

    public SouldebugCommand() {
        super("souldebug", "Toggle soulforge combat debug output in chat");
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

            UUID uuid = player.getUuid();
            if (DEBUG_PLAYERS.contains(uuid)) {
                DEBUG_PLAYERS.remove(uuid);
                ctx.sendMessage(
                    Message.raw("⚙ Soulforge debug ").color("gold").bold(true)
                           .insert(Message.raw("DISABLED").color("red").bold(true))
                );
            } else {
                DEBUG_PLAYERS.add(uuid);
                ctx.sendMessage(
                    Message.raw("⚙ Soulforge debug ").color("gold").bold(true)
                           .insert(Message.raw("ENABLED").color("green").bold(true))
                );
                ctx.sendMessage(
                    Message.raw("  Combat modifiers will appear in chat.").color("gray")
                );
            }
        } catch (Exception e) {
            SoulforgeConfig.log("[Soulforge] SouldebugCommand error: " + e.getMessage());
            ctx.sendMessage(Message.raw("Error: " + e.getMessage()).color("red"));
        }
        return CompletableFuture.completedFuture(null);
    }

    // ── Static helpers used by SoulforgeCombat ────────────────────────

    /** Check if a player has debug enabled. */
    public static boolean isDebugEnabled(UUID uuid) {
        return uuid != null && DEBUG_PLAYERS.contains(uuid);
    }

    /** Check if a Player object has debug enabled. */
    public static boolean isDebugEnabled(Player player) {
        try {
            return player != null && isDebugEnabled(player.getUuid());
        } catch (Exception e) {
            return false;
        }
    }
}
