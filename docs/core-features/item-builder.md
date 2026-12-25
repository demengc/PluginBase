---
description: Fluent API for creating ItemStacks.
---

# ItemBuilder

`ItemBuilder` wraps Bukkit's `ItemStack` and `ItemMeta` manipulation into a chainable builder. Call `.get()` to retrieve the final `ItemStack`.

## Creating a builder

| Factory method | Description |
|---|---|
| `ItemBuilder.create(ItemStack stack)` | Clones an existing item stack (null defaults to `STONE`) |
| `ItemBuilder.create(Material material)` | Creates a new stack with amount 1 |
| `ItemBuilder.create(Material material, int amount)` | Creates a new stack with the given amount |
| `ItemBuilder.create(Material material, int amount, short damage)` | Creates a new stack with amount and damage value |

All `Material` parameters default to `STONE` if null.

```java
ItemBuilder.create(Material.DIAMOND_SWORD)
    .name("&bLegendary Sword")
    .lore("&7A powerful weapon")
    .enchant(Enchantment.SHARPNESS, 5)
    .flags(ItemFlag.HIDE_ATTRIBUTES)
    .unbreakable(true)
    .glow(true)
    .get();
```

## Builder methods

### General

| Method | Parameters | Description |
|---|---|---|
| `name(String)` | Display name (color codes auto-applied) | Sets the display name |
| `amount(int)` | Stack size | Sets the stack amount |
| `durability(short)` | Damage value | Sets damage on items with damageable metadata |
| `lore(String...)` | Lore lines (color codes auto-applied) | Replaces lore; each string is one line |
| `lore(List<String>)` | Lore lines | Same as above, from a list |
| `addLore(String)` | Single line | Appends one line to existing lore |
| `clearLore()` | | Removes all lore |
| `enchant(Enchantment, int)` | Enchantment, level | Adds a safe enchantment |
| `enchant(Enchantment, int, boolean)` | Enchantment, level, safe | Adds an enchantment; `safe=false` allows unsafe levels |
| `enchant(Map<Enchantment, Integer>)` | Enchantment map | Adds all enchantments from the map |
| `unenchant(Enchantment)` | Enchantment to remove | Removes a specific enchantment |
| `clearEnchants()` | | Removes all enchantments |
| `flags(ItemFlag...)` | Flags to add | Adds item flags |
| `clearFlags()` | | Removes all item flags |
| `unbreakable(boolean)` | true/false | Sets unbreakable state |
| `glow(boolean)` | true/false | Overrides the enchantment glint |
| `modelData(Integer)` | Custom model data | Sets custom model data for resource packs |

### Item-specific

| Method | Parameters | Description |
|---|---|---|
| `skullOwner(String)` | Player name | Sets skull owner by name (player heads only) |
| `skullOwner(UUID)` | Player UUID | Sets skull owner by UUID (player heads only) |
| `skullTexture(String)` | Base64-encoded texture | Sets a custom skull texture using a Bukkit player profile (player heads only). Logs an error and leaves the item unchanged if the texture is invalid |
| `armorColor(Color)` | Bukkit `Color` | Sets leather armor color (leather armor only) |

### Utilities

| Method | Returns | Description |
|---|---|---|
| `get()` | `ItemStack` | Returns the built item stack |
| `copy()` | `ItemBuilder` | Returns a new builder wrapping a clone of the current `ItemStack`, so changes to one do not affect the other |

## Player heads

```java
ItemBuilder.create(Material.PLAYER_HEAD)
    .skullOwner("Notch")
    .name("&eNotch's Head")
    .get();

ItemBuilder.create(Material.PLAYER_HEAD)
    .skullOwner(player.getUniqueId())
    .name("&e" + player.getName())
    .get();

ItemBuilder.create(Material.PLAYER_HEAD)
    .skullTexture("eyJ0ZXh0dXJlcyI6ey...")
    .name("&6Custom Head")
    .get();
```

## Modifying an existing item

`create(ItemStack)` clones the input, so the original is not modified.

```java
ItemStack existing = player.getInventory().getItemInMainHand();
ItemStack modified = ItemBuilder.create(existing)
    .name("&aModified Item")
    .addLore("&7New line")
    .get();
```

## Leather armor color

```java
ItemBuilder.create(Material.LEATHER_CHESTPLATE)
    .name("&cRed Armor")
    .armorColor(Color.RED)
    .get();
```

## Custom model data

The model number is stored as a single float in the custom model data component. Pass `null` to clear the component.

```java
ItemBuilder.create(Material.STICK)
    .modelData(1)
    .get();
```

## Glow effect

`glow(true)` shows the enchantment glint. `glow(false)` hides it, even on enchanted items. Both preserve existing enchantments and item flags.

```java
ItemBuilder.create(Material.DIAMOND)
    .glow(true)
    .get();
```

## Static material utilities

Use a case-insensitive item name such as `BLUE_WOOL` or a key such as `minecraft:blue_wool`. The methods look up the item in the server registry and create an `ItemStack`.

| Method | Returns | On invalid input |
|---|---|---|
| `getMaterialSafe(String)` | `Optional<ItemStack>` | Returns empty optional |
| `getMaterial(String)` | `ItemStack` | Logs error, returns `STONE` |
| `getMaterialOrDef(String, ItemStack)` | `ItemStack` | Returns the provided default |

## Items in YAML

`ItemSerializer.deserialize(section)` reads an item from a configuration section. Use modern item and enchantment names.

```yaml
material: minecraft:diamond_sword
amount: 1
name: "&bBlade"
lore:
  - "&7Sharp"
enchants:
  sharpness: 3
flags: [HIDE_ATTRIBUTES]
unbreakable: true
glow: true
custom-model-data: 12
```

You can also set `item-name`, `damage`, and `skull` (player name, UUID, or Base64 texture). For translated items, use `ItemSerializer.deserializeLocalized(section, player)` to resolve `#{key}` in text fields.

`ItemSerializer.serialize(stack, section)` writes the material, amount, and text fields directly. It saves the remaining Bukkit item metadata under `meta`. When migrating existing configurations, replace numeric data values such as `WOOL:11` with `BLUE_WOOL`. Recreate specialized items that used the previous serializer's custom sections, such as potion effects or fireworks, and save them with the new serializer.
