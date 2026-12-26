---
description: Typed keys for data saved on items, entities, and other Bukkit objects.
---

# Persistent Data

Bukkit can save custom values on items, entities, chunks, worlds, and tile entities such as chests. A `DataKey<T>` combines the name and type of such a value, so you define both once and reuse them.

```java
public final class Keys {

    public static final DataKey<Integer> LEVEL =
        DataKey.of("level", PersistentDataType.INTEGER);
    public static final DataKey<UUID> OWNER =
        DataKey.of("owner", DataTypes.UUID);
}
```

`DataKey.of(String, type)` uses your plugin's namespace. Names may contain lowercase letters, digits, and `/._-`. To access a value of another plugin, pass a `NamespacedKey` instead.

## Reading and writing

```java
Keys.LEVEL.set(player, 5);
int level = Keys.LEVEL.getOrDefault(player, 1);
Keys.LEVEL.remove(player);
```

| Method | Description |
|---|---|
| `get(target)` | Returns the value, or `null` if there is none |
| `getOrDefault(target, def)` | Returns the value, or the default if there is none |
| `has(target)` | Checks if there is a value |
| `set(target, value)` | Stores the value, replacing any existing one |
| `remove(target)` | Removes the value |

`get` throws an `IllegalArgumentException` if the stored value has another type or cannot be converted.

## Items

The same methods accept an `ItemStack` and update its meta for you. Null and air items have no values, and `set` on air throws an `IllegalArgumentException`.

```java
ItemStack sword = ItemBuilder.create(Material.DIAMOND_SWORD)
    .data(Keys.OWNER, player.getUniqueId())
    .get();

UUID owner = Keys.OWNER.get(player.getInventory().getItemInMainHand());
```

## Tile entities

Changes to a block state are saved only after you call `update()`:

```java
if (block.getState() instanceof TileState state) {
    Keys.OWNER.set(state, player.getUniqueId());
    state.update();
}
```

## Data types

Use the constants in Bukkit's `PersistentDataType` for numbers, strings, booleans, and arrays. `DataTypes` adds the following:

| Type | Stored as |
|---|---|
| `DataTypes.UUID` | Two longs |
| `DataTypes.enumOf(MyEnum.class)` | The name of the constant, so renaming it breaks saved values |
| `DataTypes.json(MyClass.class)` | JSON, converted by Gson |

For lists, wrap any type with Bukkit's own list type:

```java
DataKey<List<UUID>> members =
    DataKey.of("members", PersistentDataType.LIST.listTypeFrom(DataTypes.UUID));
```
