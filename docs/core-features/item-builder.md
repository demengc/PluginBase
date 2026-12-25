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
| `itemName(String)` | Item name (color codes auto-applied) | Replaces the default name of the item type. It is not italic, cannot be changed in an anvil, and is hidden by a display name |
| `amount(int)` | Stack size | Sets the stack amount |
| `damage(int)` | Damage taken | Sets the damage, where 0 is fully repaired |
| `lore(String...)` | Lore lines (color codes auto-applied) | Replaces lore; each string is one line |
| `lore(List<String>)` | Lore lines | Same as above, from a list |
| `addLore(String)` | Single line | Appends one line to existing lore |
| `clearLore()` | | Removes all lore |
| `enchant(Enchantment, int)` | Enchantment, level | Adds a safe enchantment |
| `enchant(Enchantment, int, boolean)` | Enchantment, level, safe | Adds an enchantment; `safe=false` allows unsafe levels |
| `enchant(Map<Enchantment, Integer>)` | Enchantment map | Adds all enchantments from the map, skipping unsafe levels |
| `enchant(Map<Enchantment, Integer>, boolean)` | Enchantment map, safe | Same as above; `safe=false` allows unsafe levels |
| `unenchant(Enchantment)` | Enchantment to remove | Removes a specific enchantment |
| `clearEnchants()` | | Removes all enchantments |
| `flags(ItemFlag...)` | Flags to add | Adds item flags |
| `hideAllFlags()` | | Hides every detail that has an item flag, but keeps the names and lore visible |
| `clearFlags()` | | Removes all item flags |
| `hideTooltip(boolean)` | true/false | Hides the entire tooltip, including the name |
| `unbreakable(boolean)` | true/false | Sets unbreakable state |
| `glow(Boolean)` | true/false/null | Overrides the enchantment glint; null clears the override |
| `itemModel(NamespacedKey)` | Item model key | Sets the [item model](#item-models); null clears it |
| `modelData(float...)` | Numbers | Sets the numbers of the [custom model data](#item-models) |
| `modelData(Consumer<CustomModelDataComponent>)` | Editor | Edits the numbers, flags, strings, and colors of the custom model data |
| `clearModelData()` | | Removes the custom model data |
| `data(DataKey<T>, T)` | Key, value | Stores a [persistent value](persistent-data.md) |
| `meta(Consumer<ItemMeta>)` | Editor | Edits the [item meta](#other-item-options) directly |
| `meta(Class<M>, Consumer<M>)` | Meta type, editor | Same as above for a specific meta type; ignored if the item has another type |

### Item-specific

| Method | Parameters | Description |
|---|---|---|
| `skullOwner(String)` | Player name | Sets skull owner by name (player heads only) |
| `skullOwner(UUID)` | Player UUID | Sets skull owner by UUID (player heads only). The skin of an offline player is looked up by the game when the head is shown |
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

## Item models

A resource pack can change the look of an item in two ways:

- `itemModel` picks which item definition is used. The key `myserver:wand` points to `assets/myserver/items/wand.json`. Use it to give an item its own model, regardless of its material.
- `modelData` passes values to that definition, which can use them to choose between models or tints. Use it for variants of one item, such as charge levels, or for packs that add models to a vanilla item.

```java
ItemBuilder.create(Material.STICK)
    .itemModel(NamespacedKey.fromString("myserver:wand"))
    .get();

ItemBuilder.create(Material.STICK)
    .modelData(1)
    .get();

ItemBuilder.create(Material.STICK)
    .modelData(data -> {
        data.setStrings(List.of("ruby"));
        data.setColors(List.of(Color.RED));
    })
    .get();
```

`modelData(float...)` replaces the numbers and keeps any flags, strings, and colors.

## Glow effect

`glow(true)` shows the enchantment glint. `glow(false)` hides it, even on enchanted items. `glow(null)` returns to the default, which shows it only on enchanted items. All of them preserve existing enchantments and item flags.

```java
ItemBuilder.create(Material.DIAMOND)
    .glow(true)
    .get();
```

## Other item options

Use `meta` for anything without its own method, such as rarity, stack size, or food:

```java
ItemBuilder.create(Material.PAPER)
    .meta(meta -> {
        meta.setRarity(ItemRarity.EPIC);
        meta.setMaxStackSize(16);
    })
    .get();

ItemBuilder.create(Material.POTION)
    .meta(PotionMeta.class, meta -> meta.setBasePotionType(PotionType.SWIFTNESS))
    .get();
```

## Static material utilities

Use a case-insensitive item name such as `BLUE_WOOL` or a key such as `minecraft:blue_wool`. Materials that only exist as blocks, such as `WATER`, are invalid.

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

These options are also available:

| Key | Value |
|---|---|
| `item-name` | Item name, which replaces the default name of the item type |
| `damage` | Damage taken |
| `skull` | Player name, UUID, or Base64 texture |
| `hide-tooltip` | `true` to hide the entire tooltip |
| `item-model` | Key of the [item model](#item-models), such as `myserver:wand` |
| `custom-model-data` | A number, a list of numbers, or a section as shown below |

`flags: [ALL]` hides every detail that has an item flag, but keeps the names and lore visible.

```yaml
custom-model-data:
  floats: [1, 2.5]
  flags: [true]
  strings: [ruby]
  colors: ["#FF8000"]
```

An invalid material, enchantment, flag, item model, or custom model data value throws an `IllegalArgumentException`. For translated items, use `ItemSerializer.deserializeLocalized(section, player)` to resolve `#{key}` in text fields.

### Saving items

`ItemSerializer.serialize(stack, section)` writes an item that `deserialize` can read back. The material, amount, names, and lore are written as editable keys. All other data goes under `item`, in Bukkit's own format:

```yaml
material: DIAMOND_SWORD
amount: 1
name: "§bBlade"
item:
  - ==: org.bukkit.inventory.ItemStack
    # ...
```

- **Editing a saved item:** the other keys apply on top of `item`, so you can change the amount or add `enchants` by hand. Changing `material` keeps the data that the new material supports.
- **Text under `item`:** names and lore that color codes cannot recreate exactly stay under `item`. Examples are custom fonts, translated text, and a literal `&` before a color code character, as in `R&D`. Placeholders and `#{key}` are not replaced there.
- **Unreadable data:** `deserialize` throws an `IllegalArgumentException` if `item` cannot be read, for example because it was saved on Paper and is loaded on Spigot.

On Spigot, a head that only has a player name loses it when saved. Use the UUID or a texture instead.

### Storing items in a database

`ItemSerializer.encode(items)` turns any number of items into one Base64 string, and `decode` turns it back into an array of the same length. Empty slots are `null`.

```java
String encoded = ItemSerializer.encode(player.getInventory().getContents());
player.getInventory().setContents(ItemSerializer.decode(encoded));
```

Call both on the main thread, then pass the string to your async query. Use a large text column such as `MEDIUMTEXT`, since a full inventory can exceed 64 KB. `decode` throws an `IllegalArgumentException` if the string is malformed, was cut off, or contains an item that cannot be read, so lost items are never mistaken for empty slots. Data written on Paper may not be readable on Spigot.
