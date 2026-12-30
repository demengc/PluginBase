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
| `itemName(String)` | Item name (color codes auto-applied) | Replaces the default name of the item type, which shows when there is no display name |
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
| `hideAllFlags()` | | Hides all details, such as attributes and enchantments, except the names and lore |
| `clearFlags()` | | Removes all item flags |
| `hideTooltip(boolean)` | true/false | Hides the entire tooltip, including the name |
| `unbreakable(boolean)` | true/false | Sets unbreakable state |
| `glow(Boolean)` | true/false/null | Overrides the enchantment glint; null clears the override |
| `itemModel(NamespacedKey)` | Item model key | Sets the [item model](#item-models); null clears it |
| `modelData(float...)` | Numbers | Sets the numbers of the [custom model data](#item-models), keeping its other values |
| `modelData(Consumer<CustomModelDataComponent>)` | Editor | Edits the numbers, flags, strings, and colors of the custom model data |
| `clearModelData()` | | Removes the custom model data |
| `data(DataKey<T>, T)` | Key, value | Stores a [persistent value](persistent-data.md) |
| `meta(Consumer<ItemMeta>)` | Editor | Edits the [item meta](#other-item-options) directly |
| `meta(Class<M>, Consumer<M>)` | Meta type, editor | Same as above for a specific meta type; ignored if the item has another type |

### Item-specific

| Method | Parameters | Description |
|---|---|---|
| `skullOwner(String)` | Player name | Sets skull owner by name (player heads only) |
| `skullOwner(UUID)` | Player UUID | Sets skull owner by UUID (player heads only) |
| `skullTexture(String)` | Base64-encoded texture | Sets a custom skull texture (player heads only). Logs an error and leaves the item unchanged if the texture is invalid |
| `skullTextureOrThrow(String)` | Base64-encoded texture | Sets a player head texture and throws `IllegalArgumentException` for an invalid texture |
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

- `itemModel` picks the item definition. The key `myserver:wand` points to `assets/myserver/items/wand.json`.
- `modelData` passes values to the definition, which can use them to choose between models or tints.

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

## Glow effect

`glow(true)` shows the enchantment glint, `glow(false)` hides it even on enchanted items, and `glow(null)` restores the default.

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

`ItemSerializer.deserialize(section)` reads an item from a configuration section:

```yaml
material: diamond_sword
amount: 1
name: "&bBlade"
item-name: "Sword"
lore:
  - "&7Sharp"
enchants:
  sharpness: 3
flags: [HIDE_ATTRIBUTES] # ALL hides everything except the names and lore
hide-tooltip: false
unbreakable: true
glow: true # false restores the default glint
damage: 10
item-model: myserver:wand
custom-model-data: # Or a number, or a list of numbers
  floats: [1, 2.5]
  flags: [true]
  strings: [ruby]
  colors: ["#FF8000"]
```

For player heads, set `skull` to a player name, UUID, or Base64 texture.

An invalid material, enchantment, flag, skull texture, item model, or custom model data value throws an `IllegalArgumentException`. For translated items, use `ItemSerializer.deserializeLocalized(section, player)` to resolve `#{key}` in the names and lore.

### Saving items

`ItemSerializer.serialize(stack, section)` writes an item that `deserialize` can read back. The material, amount, names, and lore are written as editable keys, and everything else under `item` in Bukkit's own format:

```yaml
material: DIAMOND_SWORD
amount: 1
name: "§bBlade"
item:
  - ==: org.bukkit.inventory.ItemStack
    # ...
```

Keys that you change or add by hand apply on top of `item`. Names and lore that color codes can't represent, such as custom fonts and translated text, stay under `item`.

Items saved on Paper can't be loaded on Spigot, and `deserialize` throws an `IllegalArgumentException` for them. On Spigot, a head that only has a player name loses it when saved, so use the UUID or a texture.

### Storing items in a database

`ItemSerializer.encode(items)` turns any number of items into one Base64 string, and `decode` turns it back into an array of the same length. Empty slots are `null`.

```java
String encoded = ItemSerializer.encode(player.getInventory().getContents());
player.getInventory().setContents(ItemSerializer.decode(encoded));
```

Call both on the main thread, then pass the string to your async query. Use a large text column such as `MEDIUMTEXT`, since a full inventory can exceed 64 KB. `decode` throws an `IllegalArgumentException` if the data is damaged, cut off, or from an incompatible server, such as Paper data on Spigot.
