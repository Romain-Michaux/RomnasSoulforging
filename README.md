# Romna's Soulforging

**Diablo-style random soul traits for Hytale weapons and armor.**

Works alongside [RomnasQualityCrafting](../RomnasQualityCrafting) — when an item receives a
quality tier (Uncommon / Rare / Epic / Legendary), Soulforging infuses it with randomised
stat bonuses stored in item metadata. Every infused item is unique.

## How It Works

When a quality-tier item enters a player's inventory (craft, pickup, or loot),
the mod rolls random **soul traits** based on the item's tier:

| Tier       | Trait Slots | Roll Tiers (cascading)                     | Naming                                      |
|------------|-------------|--------------------------------------------|----------------------------------------------|
| Uncommon   | 1           | Uncommon                                   | *Copper Sword* (plain)                       |
| Rare       | 2           | Rare → Uncommon                            | *Copper Sword* (plain)                       |
| Epic       | 3           | Epic → Rare → Uncommon                     | *Copper Sword of the Storm* (suffix)         |
| Legendary  | 4           | Legendary → Epic → Rare → Uncommon         | *Brutal Copper Sword of the Storm* (prefix + suffix) |

Each trait slot rolls at a **descending quality tier** — a Legendary item's first stat
rolls in the Legendary range, the second in Epic, the third in Rare, and the fourth in
Uncommon. This creates a natural power curve within a single item.

### Naming System

- The **Legendary-tier** stat determines the item's **prefix** (e.g. *Brutal*, *Vampiric*, *Swift*)
- The **Epic-tier** stat determines the item's **suffix** (e.g. *of Destruction*, *of Vitality*)
- Rare and Uncommon items keep their plain base name

### Tooltip Display

Traits are listed from highest to lowest roll tier, and each line is **color-coded**
to match its roll tier:
- <span style="color:#ff9f43">**Orange**</span> — Legendary roll
- <span style="color:#c084fc">**Purple**</span> — Epic roll
- <span style="color:#4a9eff">**Blue**</span> — Rare roll
- <span style="color:#62c073">**Green**</span> — Uncommon roll

## Soul Traits

### Weapon Traits
| Trait | Scale | Description |
|-------|-------|-------------|
| Bonus Damage | % | Multiplier on outgoing damage |
| Critical Chance | % | Chance to land a critical hit (also rolls on gloves) |
| Critical Damage | % | Bonus damage on critical hits (also rolls on gloves) |
| Energy per Hit | % | Energy gained per melee hit |
| Life Steal | % | Percentage of damage healed to attacker |
| Execute | % | Bonus damage when target is below 30% HP |
| Knockback Force | % | Knockback force multiplier |
| Flat Damage | Flat | Absolute bonus damage per hit |

### Armor Traits
| Trait | Scale | Description |
|-------|-------|-------------|
| Damage Resistance | % | General incoming damage reduction |
| Fire Resistance | % | Fire / burn damage reduction |
| Poison Resistance | % | Poison / toxic damage reduction |
| Thorns | % | Reflects melee damage back to the attacker |
| Health Boost | % | Bonus max health (percentage) |
| Dodge Chance | % | Chance to completely dodge incoming damage |
| Flat Health | Flat | Absolute bonus to max health |
| Flat Stamina | Flat | Absolute bonus to max stamina |
| Stamina Boost | % | Bonus max stamina (percentage) |

> **Blast Protection** is currently disabled — blast damage is treated as environmental.

### Boots Traits
Boots can roll from **both** the armor pool and boots-specific traits:

| Trait | Scale | Description |
|-------|-------|-------------|
| Speed Boost | % | Movement speed multiplier |
| Jump Height | % | Jump force multiplier |
| Feather Falling | % | Fall damage reduction (up to 50% at Legendary) |

### Gloves Traits
Gloves can roll from **both** the armor pool and gloves-specific traits:

| Trait | Scale | Description |
|-------|-------|-------------|
| Critical Chance | % | Chance to land a critical hit |
| Critical Damage | % | Bonus damage on critical hits |

### Shared Traits
| Trait | Scale | Description |
|-------|-------|-------------|
| Bonus Durability | % | Increases item max durability at infusion time |

**22 traits total** — 8 weapon, 9 armor, 3 boots-specific, 1 shared, 1 disabled.
Critical Chance and Critical Damage are shared between weapons and gloves.

## Passive Stats

Health, stamina, speed, and jump traits are **passively applied** whenever the player's
equipment changes — not just during combat. Equipping an armor piece with Health Boost
immediately raises your max health; unequipping it returns you to normal.

## Requirements

- **RomnasQualityCrafting** must be installed (provides quality-tier item variants)
- **DynamicTooltipsLib v1.3.0+** (bundled in `libs/`)
- Hytale Server (matching ServerVersion in `manifest.json`)

## Installation

1. Build with `mvn package`
2. Copy `target/RomnasSoulforging-1.0.0.jar` to your server's `mods/` folder
3. Ensure RomnasQualityCrafting and DynamicTooltipsLib are also in `mods/`
4. Start the server — traits are assigned automatically on item pickup/craft

## Configuration

Three JSON config files are auto-generated in `mods/RomnasSoulforging/` on first launch.
Existing configs are deep-merged with new defaults on update.

### config.json — Main settings

```json
{
  "enabled": true,
  "infusionChance": 1.0,
  "tiers": {
    "Uncommon":  { "traitSlots": 1, "valueCap": 0.35, "color": "#62c073" },
    "Rare":      { "traitSlots": 2, "valueCap": 0.55, "color": "#4a9eff" },
    "Epic":      { "traitSlots": 3, "valueCap": 0.80, "color": "#c084fc" },
    "Legendary": { "traitSlots": 4, "valueCap": 1.00, "color": "#ff9f43" }
  }
}
```

### traits_config.json — Per-tier min/max value ranges

Each trait has tier-specific roll ranges so higher-tier rolls produce stronger values:

```json
{
  "Bonus Damage": {
    "minValue": 0.03, "maxValue": 0.30,
    "Uncommon":  { "minValue": 0.03, "maxValue": 0.08 },
    "Rare":      { "minValue": 0.05, "maxValue": 0.15 },
    "Epic":      { "minValue": 0.08, "maxValue": 0.22 },
    "Legendary": { "minValue": 0.12, "maxValue": 0.30 }
  }
}
```

### names_config.json — Prefix / suffix word lists

Each stat has an array of prefixes (for Legendary rolls) and suffixes (for Epic rolls).
Server owners can add more entries for variety:

```json
{
  "prefixes": {
    "Bonus Damage": ["Brutal"],
    "Life Steal":   ["Vampiric"],
    "Speed Boost":  ["Swift"]
  },
  "suffixes": {
    "Bonus Damage": ["of Destruction"],
    "Life Steal":   ["of the Leech"],
    "Speed Boost":  ["of the Cheetah"]
  }
}
```

## Commands

| Command | Description |
|---------|-------------|
| `/soulstats` | Shows all active soul trait bonuses on your equipped gear |
| `/souldebug <player>` | Admin command — dumps raw soulforge metadata for a player's held item |

## Architecture

```
Player crafts / picks up item
        │
        ▼
RomnasQualityCrafting assigns quality variant
(e.g. Weapon_Sword_Copper → Weapon_Sword_Copper_Legendary)
        │
        ▼
SoulforgeEngine intercepts the item, reads quality → tier,
rolls cascading soul traits, writes metadata:
  soul_forged  = "true"
  soul_tier    = "LEGENDARY"
  soul_traits  = "bonus_damage:0.1500@LEGENDARY,life_steal:0.0800@EPIC,..."
  soul_stats   = "bonus_damage:0.1500,life_steal:0.0800,..."
  soul_title   = "Brutal Copper Sword of the Leech"
        │
        ▼
SoulforgeCombat applies combat traits (damage, crit, etc.)
  via ECS DamageEventSystem at fight-time
        │
SoulforgeCombat applies passive traits (health, stamina, speed, jump)
  via EntityStatMap + MovementManager on equipment change
        │
        ▼
SoulforgeTooltipProvider renders tier-colored stats in tooltip
  via DynamicTooltipsLib
```

## Project Structure

```
src/main/java/dev/hytalemodding/
├── RomnasSoulforging.java      Main plugin entry point
└── soulforging/
    ├── ItemTier.java            Tier enum (Uncommon → Legendary)
    ├── SoulTrait.java           22 trait definitions + gear-slot pools
    ├── SoulTraitRoll.java       Single rolled trait (trait + value + rollTier)
    ├── TraitScale.java          FLAT vs PERCENTAGE scaling
    ├── SoulforgeEngine.java     Core infusion engine + metadata I/O
    ├── SoulforgeConfig.java     JSON config loader (3 files, deep-merge)
    ├── SoulforgeCombat.java     ECS damage system + passive stat application
    ├── SoulforgeEvents.java     Inventory/craft/pickup event handlers
    ├── SoulforgeRecipeManager.java  Strips metadata for recipe matching
    ├── SoulforgeTooltipProvider.java  Tier-colored tooltip rendering
    ├── TitleForge.java          Prefix/suffix name generation
    ├── SouldebugCommand.java    /souldebug admin command
    └── SoulstatsCommand.java    /soulstats player command
```
