package dev.hytalemodding.soulforging;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.knockback.KnockbackComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.*;

/**
 * ECS damage system that applies soul trait modifiers at runtime.
 *
 * Weapon traits (attacker):
 *   BONUS_DAMAGE     — +X% base damage
 *   FLAT_DAMAGE      — +X flat damage added
 *   CRITICAL_CHANCE  — chance to land a critical hit
 *   CRITICAL_DAMAGE  — bonus crit damage multiplier
 *   EXECUTE          — +X% damage when target is below 30% HP
 *   LIFE_STEAL       — heal attacker for X% of damage dealt
 *   ENERGY_PER_HIT   — energy tracking on hit
 *   KNOCKBACK_FORCE  — +X% knockback on hit
 *
 * Armor traits (defender):
 *   DAMAGE_RESISTANCE  — -X% all incoming damage
 *   FIRE_RESISTANCE    — -X% fire damage
 *   POISON_RESISTANCE  — -X% poison damage
 *   BLAST_PROTECTION   — -X% explosion damage
 *   FEATHER_FALLING    — -X% fall damage
 *   THORNS             — reflect X% of melee damage back
 *   HEALTH_BOOST       — +X% max HP (passive)
 *   DODGE_CHANCE       — X% chance to negate incoming damage
 *   FLAT_HEALTH        — +X flat max HP (passive)
 *
 * Boots traits (passive — applied on inventory change):
 *   JUMP_HEIGHT        — +X% jump force
 *   SPEED_BOOST        — +X% movement speed
 *
 * Armor stamina traits (passive):
 *   FLAT_STAMINA       — +X flat max stamina
 *   STAMINA_BOOST      — +X% max stamina
 *
 * Shared: BONUS_DURABILITY — (passive, not a damage modifier)
 */
public class SoulforgeCombat extends DamageEventSystem {

    private static final String LOG = "[Soulforge] Combat: ";
    private static final Random RNG = new Random();
    private static final Map<UUID, Integer> COMBO_TRACKER = new HashMap<>();

    // Modifier name constants for EntityStatMap
    private static final String HEALTH_MOD_NAME   = "soulforge_flat_health";
    private static final String HEALTH_PCT_MOD    = "soulforge_health_boost";
    private static final String STAMINA_MOD_NAME  = "soulforge_flat_stamina";
    private static final String STAMINA_PCT_MOD   = "soulforge_stamina_boost";

    // Known damage type keywords for typed resistance matching
    private static final Set<String> FIRE_TYPES    = Set.of("fire", "burn", "lava", "flame", "magma");
    private static final Set<String> POISON_TYPES  = Set.of("poison", "toxic", "venom", "wither");
    private static final Set<String> BLAST_TYPES   = Set.of("explosion", "blast", "tnt", "creeper");
    private static final Set<String> FALL_TYPES    = Set.of("fall", "falling", "gravity");

    public SoulforgeCombat() {}

    // ── Debug helpers ──────────────────────────────────────────────────

    /**
     * Log to console AND send to the player's chat if they have
     * /souldebug enabled.  The 'players' vararg accepts null entries.
     */
    private static void debug(String msg, Player... players) {
        SoulforgeConfig.log(msg);
        for (Player p : players) {
            if (p != null && SouldebugCommand.isDebugEnabled(p)) {
                try {
                    p.sendMessage(Message.raw(msg).color("gray"));
                } catch (Exception ignored) {}
            }
        }
    }

    /** Coloured debug line — header in gold, detail in the given colour. */
    private static void debugColored(String header, String detail,
                                     String detailColor, Player... players) {
        SoulforgeConfig.log(header + detail);
        for (Player p : players) {
            if (p != null && SouldebugCommand.isDebugEnabled(p)) {
                try {
                    p.sendMessage(
                        Message.raw(header).color("gold")
                               .insert(Message.raw(detail).color(detailColor))
                    );
                } catch (Exception ignored) {}
            }
        }
    }

    // ── Must return the DamageModule's filter group so this system
    //    is invoked during the damage pipeline ──
    @Override
    public SystemGroup<EntityStore> getGroup() {
        try {
            DamageModule dm = DamageModule.get();
            if (dm != null) {
                SystemGroup<EntityStore> group = dm.getFilterDamageGroup();
                SoulforgeConfig.log(LOG + "getGroup() → filterDamageGroup=" + group);
                return group;
            }
            SoulforgeConfig.log(LOG + "getGroup() → DamageModule.get() returned null!");
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "getGroup() ERROR: " + e.getMessage());
        }
        return null;
    }

    @Override public Set<Dependency<EntityStore>> getDependencies() { return Set.of(); }
    @Override public Query<EntityStore> getQuery() { return Query.any(); }

    @Override
    public void handle(int entityIndex,
                       ArchetypeChunk<EntityStore> chunk,
                       Store<EntityStore> store,
                       CommandBuffer<EntityStore> commandBuffer,
                       Damage damage) {
        try {
            float base = damage.getAmount();
            float modified = base;

            // ════════════════════════════════════════════════════════════
            //  Attacker weapon traits
            // ════════════════════════════════════════════════════════════

            Damage.Source source = damage.getSource();
            Ref<EntityStore> attackerRef = null;
            Player attacker = null;
            Map<String, Double> weaponStats = Collections.emptyMap();

            if (source instanceof Damage.EntitySource es) {
                attackerRef = es.getRef();
                if (attackerRef != null) {
                    attacker = store.getComponent(attackerRef, Player.getComponentType());
                }
            }

            // Resolve defender early so we can send debug to both sides
            Ref<EntityStore> defenderRef = chunk.getReferenceTo(entityIndex);
            Player defender = (defenderRef != null)
                    ? store.getComponent(defenderRef, Player.getComponentType())
                    : null;

            if (attacker != null) {
                ItemStack weapon = getHeldWeapon(attacker);
                if (weapon != null && !weapon.isEmpty() && SoulforgeEngine.isInfused(weapon)) {
                    weaponStats = SoulforgeEngine.getStats(weapon);
                    debugColored("═══ ", "Damage dealt ═══", "yellow", attacker, defender);
                    debug(LOG + "  Weapon: " + weapon.getItemId(), attacker, defender);
                    debug(LOG + "  Base damage: " + String.format("%.1f", base), attacker, defender);

                    // ── Bonus Damage ──
                    Double bonusDmg = weaponStats.get("bonus_damage");
                    if (bonusDmg != null && bonusDmg > 0) {
                        float before = modified;
                        modified *= (1f + bonusDmg.floatValue());
                        debugColored("  [Bonus Damage] ",
                                "+" + String.format("%.1f%%", bonusDmg * 100)
                                + "  " + String.format("%.1f", before) + " → " + String.format("%.1f", modified),
                                "green", attacker, defender);
                    }

                    // ── Flat Damage ──
                    Double flatDmg = weaponStats.get("flat_damage");
                    if (flatDmg != null && flatDmg > 0) {
                        float before = modified;
                        modified += flatDmg.floatValue();
                        debugColored("  [Flat Damage] ",
                                "+" + String.format("%.1f", flatDmg)
                                + "  " + String.format("%.1f", before) + " → " + String.format("%.1f", modified),
                                "green", attacker, defender);
                    }

                    // ── Execute ──
                    Double exec = weaponStats.get("execute");
                    if (exec != null && exec > 0) {
                        if (defenderRef != null) {
                            boolean low = isLowHealth(defenderRef, store, 0.30f);
                            if (low) {
                                float before = modified;
                                modified *= (1f + exec.floatValue());
                                debugColored("  [Execute] ",
                                        "+" + String.format("%.1f%%", exec * 100)
                                        + " (target ≤30% HP)  " + String.format("%.1f", before) + " → " + String.format("%.1f", modified),
                                        "red", attacker, defender);
                            }
                        }
                    }

                    // ── Critical Chance + Critical Damage ──
                    Double critChance = weaponStats.get("critical_chance");
                    Double critDamage = weaponStats.get("critical_damage");
                    if (critChance != null && critChance > 0) {
                        double roll = RNG.nextDouble();
                        boolean crit = roll < critChance;
                        if (crit) {
                            float critMul = 1.5f;
                            if (critDamage != null && critDamage > 0) critMul += critDamage.floatValue();
                            float before = modified;
                            modified *= critMul;
                            debugColored("  [CRIT!] ",
                                    "x" + String.format("%.2f", critMul)
                                    + "  " + String.format("%.1f", before) + " → " + String.format("%.1f", modified),
                                    "yellow", attacker, defender);
                        }
                    }

                    // ── Knockback Force ──
                    Double knockback = weaponStats.get("knockback_force");
                    if (knockback != null && knockback > 0) {
                        try {
                            KnockbackComponent kb = damage.getIfPresentMetaObject(
                                    Damage.KNOCKBACK_COMPONENT);
                            if (kb != null) {
                                kb.addModifier(1.0 + knockback);
                                debugColored("  [Knockback] ",
                                        "+" + String.format("%.1f%%", knockback * 100)
                                        + " (scale " + String.format("%.2f", 1.0 + knockback) + ")",
                                        "aqua", attacker, defender);
                            }
                        } catch (Exception e) {
                            SoulforgeConfig.log(LOG + "  [Knockback Force] ERROR: " + e.getMessage());
                        }
                    }

                    // ── Energy per Hit ──
                    Double energyPerHit = weaponStats.get("energy_per_hit");
                    if (energyPerHit != null && energyPerHit > 0) {
                        try {
                            UUID id = attacker.getUuid();
                            int combo = COMBO_TRACKER.getOrDefault(id, 0) + 1;
                            COMBO_TRACKER.put(id, combo);
                            debugColored("  [Energy/Hit] ",
                                    "combo #" + combo,
                                    "aqua", attacker);
                        } catch (Exception e) {
                            SoulforgeConfig.log(LOG + "  [Energy per Hit] error: " + e.getMessage());
                        }
                    }
                }
            }

            // ════════════════════════════════════════════════════════════
            //  Defender armor traits
            // ════════════════════════════════════════════════════════════

            if (defender != null) {
                Map<String, Double> armorStats = collectArmorStats(defender);

                if (!armorStats.isEmpty()) {
                    debugColored("═══ ", "Damage received ═══", "yellow", defender, attacker);
                    String damageType = getDamageTypeName(damage);

                    // ── Dodge Chance: chance to negate all damage ──
                    Double dodge = armorStats.get("dodge_chance");
                    if (dodge != null && dodge > 0) {
                        double roll = RNG.nextDouble();
                        boolean dodged = roll < dodge;
                        if (dodged) {
                            debugColored("  [DODGE!] ",
                                    String.format("%.1f", modified) + " damage negated!",
                                    "green", defender, attacker);
                            modified = 0;
                            damage.setAmount(0);
                            return;
                        }
                    }

                    // ── Damage Resistance: flat % reduction to all damage ──
                    Double dmgResist = armorStats.get("damage_resistance");
                    if (dmgResist != null && dmgResist > 0) {
                        float before = modified;
                        modified *= (1f - Math.min(dmgResist.floatValue(), 0.80f));
                        debugColored("  [Damage Resist] ",
                                "-" + String.format("%.1f%%", dmgResist * 100)
                                + "  " + String.format("%.1f", before) + " → " + String.format("%.1f", modified),
                                "aqua", defender, attacker);
                    }

                    // ── Typed resistances based on damage type ──
                    if (damageType != null) {
                        String typeLower = damageType.toLowerCase();

                        if (matchesAny(typeLower, FIRE_TYPES)) {
                            modified = applyTypedResistance(armorStats, "fire_resistance", "Fire Resist", modified, defender, attacker);
                        }
                        if (matchesAny(typeLower, POISON_TYPES)) {
                            modified = applyTypedResistance(armorStats, "poison_resistance", "Poison Resist", modified, defender, attacker);
                        }
                        if (matchesAny(typeLower, BLAST_TYPES)) {
                            modified = applyTypedResistance(armorStats, "blast_protection", "Blast Protect", modified, defender, attacker);
                        }
                        if (matchesAny(typeLower, FALL_TYPES)) {
                            modified = applyTypedResistance(armorStats, "feather_falling", "Feather Fall", modified, defender, attacker);
                        }
                    }

                    // ── Thorns: reflect damage back to attacker ──
                    Double thorns = armorStats.get("thorns");
                    if (thorns != null && thorns > 0 && attackerRef != null && modified > 0) {
                        float reflected = modified * thorns.floatValue();
                        debugColored("  [Thorns] ",
                                String.format("%.1f%%", thorns * 100) + " of "
                                + String.format("%.1f", modified) + " = " + String.format("%.1f", reflected) + " reflected",
                                "red", defender, attacker);
                        if (reflected > 0) {
                            hurtEntity(attackerRef, store, reflected);
                        }
                    }

                    // ── Flat Health: add flat max HP modifier ──
                    Double flatHealth = armorStats.get("flat_health");
                    applyFlatHealthModifier(defenderRef, store, flatHealth, defender, attacker);

                    // ── Health Boost: percentage max HP modifier ──
                    Double healthBoost = armorStats.get("health_boost");
                    applyHealthBoostModifier(defenderRef, store, healthBoost, defender, attacker);

                    // ── Flat Stamina: add flat max stamina modifier ──
                    Double flatStamina = armorStats.get("flat_stamina");
                    applyFlatStaminaModifier(defenderRef, store, flatStamina, defender, attacker);

                    // ── Stamina Boost: percentage max stamina modifier ──
                    Double staminaBoost = armorStats.get("stamina_boost");
                    applyStaminaBoostModifier(defenderRef, store, staminaBoost, defender, attacker);

                    // ── Boots passives: apply movement modifiers ──
                    applyBootsPassives(defender, defenderRef, store, armorStats);
                }
            }

            // ── Boots passives for attacker too ──
            if (attacker != null && attackerRef != null) {
                Map<String, Double> attackerArmor = collectArmorStats(attacker);
                if (!attackerArmor.isEmpty()) {
                    Double atkFlatHealth = attackerArmor.get("flat_health");
                    applyFlatHealthModifier(attackerRef, store, atkFlatHealth, attacker);
                    Double atkHealthBoost = attackerArmor.get("health_boost");
                    applyHealthBoostModifier(attackerRef, store, atkHealthBoost, attacker);
                    Double atkFlatStamina = attackerArmor.get("flat_stamina");
                    applyFlatStaminaModifier(attackerRef, store, atkFlatStamina, attacker);
                    Double atkStaminaBoost = attackerArmor.get("stamina_boost");
                    applyStaminaBoostModifier(attackerRef, store, atkStaminaBoost, attacker);
                    applyBootsPassives(attacker, attackerRef, store, attackerArmor);
                }
            }

            // ════════════════════════════════════════════════════════════
            //  Final damage application
            // ════════════════════════════════════════════════════════════

            if (modified != base) {
                damage.setAmount(modified);
                debugColored("  Final: ",
                        String.format("%.1f", base) + " → " + String.format("%.1f", modified),
                        "white", attacker, defender);
            }

            // ── Life Steal: heal attacker (after final damage is known) ──
            if (attacker != null && attackerRef != null) {
                Double lifeSteal = weaponStats.get("life_steal");
                if (lifeSteal != null && lifeSteal > 0 && modified > 0) {
                    float heal = modified * lifeSteal.floatValue();
                    if (heal > 0) {
                        boolean healed = healEntity(attackerRef, store, heal);
                        debugColored("  [Life Steal] ",
                                String.format("%.1f%%", lifeSteal * 100) + " of "
                                + String.format("%.1f", modified) + " = +" + String.format("%.1f", heal) + " HP"
                                + (healed ? "" : " (full HP)"),
                                "green", attacker, defender);
                    }
                }
            }

        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "ERROR in damage handler: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private ItemStack getHeldWeapon(Player player) {
        try {
            var inv = player.getInventory();
            if (inv == null) {
                SoulforgeConfig.log(LOG + "Player inventory is null.");
                return null;
            }
            return inv.getActiveHotbarItem();
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "Failed to get held weapon: " + e.getMessage());
            return null;
        }
    }

    // ── Armor stat collection ──────────────────────────────────────────

    /**
     * Collect combined soul trait stats from all infused armor pieces
     * the player is currently wearing.
     */
    private Map<String, Double> collectArmorStats(@javax.annotation.Nonnull Player player) {
        Map<String, Double> combined = new HashMap<>();
        try {
            var inv = player.getInventory();
            if (inv == null) return combined;
            ItemContainer armor = inv.getArmor();
            if (armor == null) return combined;
            short cap = armor.getCapacity();
            for (short slot = 0; slot < cap; slot++) {
                ItemStack piece = armor.getItemStack(slot);
                if (piece == null || piece.isEmpty()) continue;
                if (!SoulforgeEngine.isInfused(piece)) continue;
                Map<String, Double> stats = SoulforgeEngine.getStats(piece);
                for (var entry : stats.entrySet()) {
                    combined.merge(entry.getKey(), entry.getValue(), Double::sum);
                }
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [Armor Stats] Failed to collect: " + e.getMessage());
        }
        return combined;
    }

    // ── Damage type detection ──────────────────────────────────────────

    /**
     * Resolve the damage cause ID and its inheritance chain into a
     * lowercase string used for typed resistance matching.
     *
     * Uses {@link DamageCause#getId()} — the built-in causes are:
     *   physical, projectile, command, drowning, environment,
     *   fall, out_of_world, suffocation.
     * Custom / modded causes carry their own ID and may use
     * {@code inherits} to extend a base cause (e.g. "fire_damage"
     * inherits "environment").
     *
     * We concatenate {@code id + " " + inherits} so that the keyword
     * sets (FIRE_TYPES, POISON_TYPES, etc.) can match on either.
     */
    @javax.annotation.Nullable
    private String getDamageTypeName(Damage damage) {
        try {
            DamageCause cause = damage.getCause();
            if (cause == null) return null;
            StringBuilder sb = new StringBuilder();
            String id = (String) cause.getId();
            if (id != null) sb.append(id.toLowerCase());
            String inherits = cause.getInherits();
            if (inherits != null && !inherits.isEmpty()) {
                if (!sb.isEmpty()) sb.append(' ');
                sb.append(inherits.toLowerCase());
            }
            String result = sb.toString();
            SoulforgeConfig.log(LOG + "  [DamageType] cause=" + id
                    + " inherits=" + inherits + " resolved=\"" + result + "\"");
            return result.isEmpty() ? null : result;
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [DamageType] ERROR: " + e.getMessage());
            return null;
        }
    }

    /** Check if the damage type string matches any of the given keywords. */
    private static boolean matchesAny(String damageType, Set<String> keywords) {
        for (String kw : keywords) if (damageType.contains(kw)) return true;
        return false;
    }

    /**
     * Apply a typed resistance reduction.
     * Returns the new modified damage.
     */
    private float applyTypedResistance(Map<String, Double> armorStats,
                                       String statKey, String label, float modified,
                                       Player... debugPlayers) {
        Double resist = armorStats.get(statKey);
        if (resist != null && resist > 0) {
            float before = modified;
            modified *= (1f - Math.min(resist.floatValue(), 0.90f)); // cap at 90%
            debugColored("  [" + label + "] ",
                    "-" + String.format("%.1f%%", resist * 100)
                    + "  " + String.format("%.1f", before) + " → " + String.format("%.1f", modified),
                    "aqua", debugPlayers);
        }
        return modified;
    }

    // ── Entity damage / heal helpers ───────────────────────────────────

    /**
     * Deal damage to an entity (used for Thorns reflection).
     */
    private void hurtEntity(Ref<EntityStore> ref, Store<EntityStore> store, float amount) {
        try {
            EntityStatMap map = store.getComponent(ref, EntityStatMap.getComponentType());
            if (map == null) {
                SoulforgeConfig.log(LOG + "  [Thorns] EntityStatMap is null — cannot hurt.");
                return;
            }
            int idx = DefaultEntityStatTypes.getHealth();
            EntityStatValue hv = map.get(idx);
            if (hv == null) {
                SoulforgeConfig.log(LOG + "  [Thorns] Health stat value is null.");
                return;
            }
            float before = hv.get();
            float after = map.addStatValue(idx, -amount);
            SoulforgeConfig.log(LOG + "  [Thorns] " + before + " - " + amount + " → " + after);
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [Thorns] ERROR: " + e.getMessage());
        }
    }

    private boolean healEntity(Ref<EntityStore> ref, Store<EntityStore> store, float amount) {
        try {
            EntityStatMap map = store.getComponent(ref, EntityStatMap.getComponentType());
            if (map == null) {
                SoulforgeConfig.log(LOG + "  [Heal] EntityStatMap is null — cannot heal.");
                return false;
            }
            int idx = DefaultEntityStatTypes.getHealth();
            EntityStatValue hv = map.get(idx);
            if (hv == null) {
                SoulforgeConfig.log(LOG + "  [Heal] Health stat value is null.");
                return false;
            }
            float before = hv.get();
            float max = hv.getMax();
            float clampedHeal = Math.min(amount, max - before);
            if (clampedHeal <= 0) {
                SoulforgeConfig.log(LOG + "  [Heal] Already at max HP (" + before + "/" + max + "), nothing to heal.");
                return false;
            }
            float after = map.addStatValue(idx, clampedHeal);
            SoulforgeConfig.log(LOG + "  [Heal] " + before + " + " + clampedHeal + " → " + after + " (max " + max + ")");
            return true;
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [Heal] ERROR: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    private boolean isLowHealth(Ref<EntityStore> ref, Store<EntityStore> store, float threshold) {
        try {
            EntityStatMap map = store.getComponent(ref, EntityStatMap.getComponentType());
            if (map == null) {
                SoulforgeConfig.log(LOG + "  [isLowHealth] EntityStatMap is null.");
                return false;
            }
            int idx = DefaultEntityStatTypes.getHealth();
            EntityStatValue hv = map.get(idx);
            if (hv == null) {
                SoulforgeConfig.log(LOG + "  [isLowHealth] Health stat is null.");
                return false;
            }
            float cur = hv.get(), max = hv.getMax();
            boolean low = max > 0 && (cur / max) < threshold;
            SoulforgeConfig.log(LOG + "  [isLowHealth] cur=" + cur + " max=" + max
                    + " ratio=" + (max > 0 ? String.format("%.2f", cur / max) : "N/A")
                    + " threshold=" + threshold + " → " + low);
            return low;
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [isLowHealth] ERROR: " + e.getMessage());
        }
        return false;
    }

    // ── Passive trait application ──────────────────────────────────────

    /**
     * Apply a flat health modifier to the given entity.
     * Uses a named StaticModifier so it stacks / replaces cleanly.
     */
    private void applyFlatHealthModifier(Ref<EntityStore> ref,
                                          Store<EntityStore> store,
                                          Double flatHealth,
                                          Player... debugPlayers) {
        try {
            EntityStatMap stats = store.getComponent(ref, EntityStatMap.getComponentType());
            if (stats == null) return;
            int healthIdx = DefaultEntityStatTypes.getHealth();

            if (flatHealth != null && flatHealth > 0) {
                StaticModifier mod = new StaticModifier(
                        Modifier.ModifierTarget.MAX,
                        StaticModifier.CalculationType.ADDITIVE,
                        flatHealth.floatValue()
                );
                stats.putModifier(healthIdx, HEALTH_MOD_NAME, mod);
                debugColored("  [Flat Health] ",
                        "+" + String.format("%.0f", flatHealth) + " max HP",
                        "green", debugPlayers);
            } else {
                try { stats.removeModifier(healthIdx, HEALTH_MOD_NAME); }
                catch (Exception ignored) {}
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [Flat Health] ERROR: " + e.getMessage());
        }
    }

    /**
     * Apply a percentage health boost modifier to the given entity.
     * Uses MULTIPLICATIVE modifier on MAX health.
     */
    private void applyHealthBoostModifier(Ref<EntityStore> ref,
                                           Store<EntityStore> store,
                                           Double healthBoost,
                                           Player... debugPlayers) {
        try {
            EntityStatMap stats = store.getComponent(ref, EntityStatMap.getComponentType());
            if (stats == null) return;
            int healthIdx = DefaultEntityStatTypes.getHealth();

            if (healthBoost != null && healthBoost > 0) {
                // Multiplicative: base * (1 + boost). Pass 1+boost so 10% = *1.10.
                StaticModifier mod = new StaticModifier(
                        Modifier.ModifierTarget.MAX,
                        StaticModifier.CalculationType.MULTIPLICATIVE,
                        1.0f + healthBoost.floatValue()
                );
                stats.putModifier(healthIdx, HEALTH_PCT_MOD, mod);
                debugColored("  [Health Boost] ",
                        "+" + String.format("%.1f%%", healthBoost * 100) + " max HP",
                        "green", debugPlayers);
            } else {
                try { stats.removeModifier(healthIdx, HEALTH_PCT_MOD); }
                catch (Exception ignored) {}
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [Health Boost] ERROR: " + e.getMessage());
        }
    }

    /**
     * Apply a flat stamina modifier to the given entity.
     */
    private void applyFlatStaminaModifier(Ref<EntityStore> ref,
                                           Store<EntityStore> store,
                                           Double flatStamina,
                                           Player... debugPlayers) {
        try {
            EntityStatMap stats = store.getComponent(ref, EntityStatMap.getComponentType());
            if (stats == null) return;
            int staminaIdx = DefaultEntityStatTypes.getStamina();

            if (flatStamina != null && flatStamina > 0) {
                StaticModifier mod = new StaticModifier(
                        Modifier.ModifierTarget.MAX,
                        StaticModifier.CalculationType.ADDITIVE,
                        flatStamina.floatValue()
                );
                stats.putModifier(staminaIdx, STAMINA_MOD_NAME, mod);
                debugColored("  [Flat Stamina] ",
                        "+" + String.format("%.0f", flatStamina) + " max stamina",
                        "green", debugPlayers);
            } else {
                try { stats.removeModifier(staminaIdx, STAMINA_MOD_NAME); }
                catch (Exception ignored) {}
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [Flat Stamina] ERROR: " + e.getMessage());
        }
    }

    /**
     * Apply a percentage stamina boost modifier to the given entity.
     */
    private void applyStaminaBoostModifier(Ref<EntityStore> ref,
                                            Store<EntityStore> store,
                                            Double staminaBoost,
                                            Player... debugPlayers) {
        try {
            EntityStatMap stats = store.getComponent(ref, EntityStatMap.getComponentType());
            if (stats == null) return;
            int staminaIdx = DefaultEntityStatTypes.getStamina();

            if (staminaBoost != null && staminaBoost > 0) {
                // Multiplicative: base * (1 + boost). Pass 1+boost so 10% = *1.10.
                StaticModifier mod = new StaticModifier(
                        Modifier.ModifierTarget.MAX,
                        StaticModifier.CalculationType.MULTIPLICATIVE,
                        1.0f + staminaBoost.floatValue()
                );
                stats.putModifier(staminaIdx, STAMINA_PCT_MOD, mod);
                debugColored("  [Stamina Boost] ",
                        "+" + String.format("%.1f%%", staminaBoost * 100) + " max stamina",
                        "green", debugPlayers);
            } else {
                try { stats.removeModifier(staminaIdx, STAMINA_PCT_MOD); }
                catch (Exception ignored) {}
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [Stamina Boost] ERROR: " + e.getMessage());
        }
    }

    /**
     * Apply boots movement traits (jump height, speed boost) to the player.
     * Follows the Runeforging pattern: reset to defaults first via
     * {@code applyDefaultSettings()}, then multiply, then sync with
     * {@code manager.update(conn)}.
     */
    private void applyBootsPassives(Player player,
                                     Ref<EntityStore> ref,
                                     Store<EntityStore> store,
                                     Map<String, Double> armorStats) {
        try {
            double jumpBoost  = armorStats.getOrDefault("jump_height", 0.0);
            double speedBoost = armorStats.getOrDefault("speed_boost", 0.0);

            MovementManager mm = store.getComponent(ref, MovementManager.getComponentType());
            if (mm == null) return;

            // Reset to defaults first to prevent stacking
            mm.applyDefaultSettings();

            MovementSettings settings = mm.getSettings();
            if (settings == null) return;

            if (jumpBoost > 0) {
                settings.jumpForce *= (1.0f + (float) jumpBoost);
                debugColored("  [Jump Height] ",
                        "+" + String.format("%.0f%%", jumpBoost * 100)
                        + " (force " + String.format("%.3f", settings.jumpForce) + ")",
                        "aqua", player);
            }

            if (speedBoost > 0) {
                float mul = 1.0f + (float) speedBoost;
                settings.forwardSprintSpeedMultiplier *= mul;
                settings.climbUpSprintSpeed *= mul;
                settings.climbDownSprintSpeed *= mul;
                debugColored("  [Speed Boost] ",
                        "+" + String.format("%.0f%%", speedBoost * 100)
                        + " (sprint multiplier " + String.format("%.2f", settings.forwardSprintSpeedMultiplier) + ")",
                        "aqua", player);
            }

            // Sync updated settings to the client
            var conn = player.getPlayerConnection();
            if (conn != null) {
                mm.update(conn);
            }
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "  [Boots Passives] ERROR: " + e.getMessage());
        }
    }

    // ── Public static method for inventory-change-triggered passives ──

    /**
     * Called from SoulforgeEvents on inventory change to apply all passive
     * stats (health, stamina, speed, jump) without waiting for combat.
     * Obtains ECS refs via Universe/PlayerRef like Runeforging does.
     */
    public static void applyPassiveStatsOnEquipChange(Player player) {
        try {
            UUID uuid = player.getUuid();
            PlayerRef playerRef = Universe.get().getPlayer(uuid);
            if (playerRef == null) return;
            Ref<EntityStore> ref = playerRef.getReference();
            if (ref == null || !ref.isValid()) return;
            Store<EntityStore> store = ref.getStore();
            if (store == null) return;

            SoulforgeCombat instance = new SoulforgeCombat();
            Map<String, Double> armorStats = instance.collectArmorStats(player);

            // Health modifiers
            Double flatHealth = armorStats.get("flat_health");
            instance.applyFlatHealthModifier(ref, store, flatHealth);

            Double healthBoost = armorStats.get("health_boost");
            instance.applyHealthBoostModifier(ref, store, healthBoost);

            // Stamina modifiers
            Double flatStamina = armorStats.get("flat_stamina");
            instance.applyFlatStaminaModifier(ref, store, flatStamina);

            Double staminaBoost = armorStats.get("stamina_boost");
            instance.applyStaminaBoostModifier(ref, store, staminaBoost);

            // Movement modifiers
            instance.applyBootsPassives(player, ref, store, armorStats);

            SoulforgeConfig.log(LOG + "Passive stats applied for " + uuid
                    + " — armor stats: " + armorStats);
        } catch (Exception e) {
            SoulforgeConfig.log(LOG + "applyPassiveStatsOnEquipChange ERROR: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
