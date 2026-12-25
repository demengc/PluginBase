---
description: Helper utilities for common operations.
---

# Utilities

## Common

General-purpose helpers for plugin metadata, number parsing, and error reporting.

### Plugin information

| Method | Return type | Description |
|---|---|---|
| `getName()` | `String` | Plugin name from plugin.yml. |
| `getVersion()` | `String` | Plugin version from plugin.yml. |

### Number parsing

Each method returns `null` if the string is not a valid number.

| Method | Return type |
|---|---|
| `checkInt(String)` | `Integer` |
| `checkLong(String)` | `Long` |
| `checkFloat(String)` | `Float` |
| `checkDouble(String)` | `Double` |

```java
Integer level = Common.checkInt("42");
if (level != null) {
    player.setLevel(level);
}
```

### Null handling

| Method | Return type | Description |
|---|---|---|
| `getOrDefault(T, T)` | `T` | Returns the first argument if non-null, otherwise the second. |
| `getOrError(T, String, boolean)` | `T` | Returns the first argument if non-null, otherwise throws `PluginErrorException`. The boolean controls whether the plugin is disabled. |

### Other helpers

| Method | Description |
|---|---|
| `formatDecimal(double)` | Formats a double to 2 decimal places (e.g. `"3.14"`). |
| `hasPermission(CommandSender, String)` | Returns `true` if the sender has the permission, or if the permission is null/empty/`"none"`. |
| `checkClass(String)` | Returns the `Class<?>` if it exists on the classpath, otherwise `null`. |
| `forEachInt(String, IntConsumer)` | Parses an integer sequence (`"1"`, `"1-5"`, or `"1,3,7"`) and runs the consumer for each value. |
| `error(Throwable, String, boolean, CommandSender...)` | Logs the exception, if any, with its stack trace through the plugin's logger, then prints a summary to the console. Optionally disables the plugin and notifies players. |

```java
Common.error(ex, "Failed to load data", true);
Common.error(ex, "Failed to save data", false, player);
```

## Players

Bulk operations on online players.

| Method | Return type | Description |
|---|---|---|
| `all()` | `Collection<Player>` | All online players. |
| `stream()` | `Stream<Player>` | Stream of all online players. |
| `forEach(Consumer<Player>)` | `void` | Applies an action to every online player. |
| `streamInRange(Location, double)` | `Stream<Player>` | Stream of players within the given radius of a location. |
| `forEachInRange(Location, double, Consumer<Player>)` | `void` | Applies an action to every player within the radius. |

```java
Players.forEach(p -> p.sendMessage("Server restarting!"));

Players.forEachInRange(location, 50.0, p -> {
    Text.tell(p, "&aYou are near spawn!");
});
```

## Locations

Location manipulation helpers.

| Method | Return type | Description |
|---|---|---|
| `center(Location)` | `Location` | Rounds to the center of the block (+0.5 on X and Z), preserving yaw/pitch. |
| `toBlockLocation(Location)` | `Location` | Converts to integer coordinates with yaw/pitch zeroed. |

```java
Location centered = Locations.center(loc);
Location blockLoc = Locations.toBlockLocation(loc);
```

## Sounds

Play vanilla or custom (resource pack) sounds. The name-based `playTo*` methods silently no-op if the sound name is `null` or `"none"`. The `ConfigurationSection` overloads throw a `NullPointerException` if the `sound` key is missing, so set it to `"none"` to play nothing.

### By name (auto-detecting custom sounds)

Use a Bukkit sound constant name such as `BLOCK_NOTE_BLOCK_PLING` or its registry key, `minecraft:block.note_block.pling`. The `minecraft:` namespace is optional. Names are case-insensitive. Unknown names log an error and play nothing. Prefix resource pack sounds with `custom:`.

| Method | Parameters | Description |
|---|---|---|
| `playToPlayer` | `Player, String, float, float` | Plays to a player by sound name, volume, pitch. |
| `playToPlayer` | `Player, ConfigurationSection` | Reads `sound`, `volume`, `pitch` keys from the section. |
| `playToLocation` | `Location, String, float, float` | Plays at a location by sound name, volume, pitch. |
| `playToLocation` | `Location, ConfigurationSection` | Reads `sound`, `volume`, `pitch` keys from the section. |

```java
Sounds.playToPlayer(player, "ENTITY_PLAYER_LEVELUP", 1.0f, 1.0f);
Sounds.playToPlayer(player, "custom:myplugin.reward", 1.0f, 1.0f);
Sounds.playToLocation(location, "BLOCK_NOTE_BLOCK_PLING", 1.0f, 2.0f);
```

Config section format:

```yaml
sounds:
  levelup:
    sound: "ENTITY_PLAYER_LEVELUP"
    volume: 1.0
    pitch: 1.0
```

```java
Sounds.playToPlayer(player, config.getConfigurationSection("sounds.levelup"));
```

`volume` and `pitch` are optional and default to 1.

### Direct vanilla/custom methods

These skip the name-based dispatch and accept typed arguments directly.

| Method | Parameters |
|---|---|
| `playVanillaToPlayer` | `Player, Sound, float, float` |
| `playVanillaToLocation` | `Location, Sound, float, float` |
| `playCustomToPlayer` | `Player, String, float, float` |
| `playCustomToLocation` | `Location, String, float, float` |

```java
Sounds.playVanillaToPlayer(player, Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
Sounds.playCustomToPlayer(player, "myplugin.reward", 1.0f, 1.0f);
```

The direct custom methods take the raw sound name without the `custom:` prefix.

## Chat input

`ChatInputRequest` asks a player to type a value in chat, parses it, and asks again until the input is valid.

```java
ChatInputRequest.create(Common::checkInt)
    .withTitle("&6Set Price")
    .withSubtitle("&fType the new price in chat.")
    .withInitialMessage("&eEnter a price, or &6cancel&e to go back.")
    .withRetryMessage("That is not a number!")
    .onFinish(price -> shop.setPrice(price))
    .onExit(() -> new ShopMenu(shop).open(player))
    .start(player)
    .bindWith(this);
```

The parser passed to `create` returns `null` for invalid input. If the parser or `onFinish` throws, the error is logged and the request ends. Everything else is optional:

| Method | Default | Description |
|---|---|---|
| `withTitle(String)` | `&6Awaiting Input` | Title shown while waiting. |
| `withSubtitle(String)` | `&fSee chat for details.` | Subtitle shown while waiting. |
| `withInitialMessage(String)` | Empty line | Message sent when input is requested. |
| `withRetryMessage(String)` | `Invalid input! Please try again.` | Message sent in red after invalid input. |
| `withTimeoutMessage(String)` | `You did not respond in time!` | Message sent in red when the player types nothing for 5 minutes. |
| `withExitValue(String)` | `cancel` | Input that cancels the request. Must match exactly, including case. |
| `onFinish(Consumer)` | None | Receives the parsed value. The title is cleared first. It can start another request. |
| `onExit(Runnable)` | None | Runs once when the request ends, whether it was answered, cancelled, timed out, or the player quit. |

`start(Player)` returns a `Terminable`. Closing it cancels the request, and does nothing if the request has already ended. Bind it to the plugin so that open requests are cancelled on disable. One request can be started for several players at once.

The player's messages are echoed back to them but never reach chat or the chat events, so other plugins can't see or change the input. If a player already has a request in progress, the next one asks for input once that one ends.

## UpdateChecker

Checks for plugin updates against the SpigotMC API. The constructor performs a blocking HTTP request, so it should be called asynchronously. If SpigotMC does not connect or respond within 10 seconds, the result is `ERROR`.

| Method | Return type | Description |
|---|---|---|
| `new UpdateChecker(int)` | `UpdateChecker` | Fetches the latest version for the given SpigotMC resource ID. |
| `getResult()` | `UpdateChecker.Result` | `UP_TO_DATE`, `OUTDATED`, or `ERROR`. |
| `getLatestVersion()` | `String` | The version string from SpigotMC (null on error). |
| `getResourceId()` | `int` | The resource ID passed to the constructor. |
| `notifyResult(CommandSender)` | `void` | Sends an update notification if outdated. Pass `null` for console. |

```java
Schedulers.async().run(() -> {
    UpdateChecker checker = new UpdateChecker(spigotResourceId);
    checker.notifyResult(null);
});
```

## Time

Duration parsing, formatting, and timestamp utilities.

### Duration parsing

`Time.parse(String)` accepts human-readable duration strings. Supported units: `y` (years), `mo` (months), `w` (weeks), `d` (days), `h` (hours), `m` (minutes), `s` (seconds). A number without a unit counts as seconds. The whole string must be a duration: each unit can appear once, from largest to smallest, so `30m 1h`, `-1h`, and `1h later` are all rejected. Throws `IllegalArgumentException` on invalid input.

```java
Duration d1 = Time.parse("1h 30m");
Duration d2 = Time.parse("3d 2h");
Duration d3 = Time.parse("1y 2mo 3w 4d 5h 6m 7s");
```

`Time.parseSafely(String)` returns `Optional<Duration>` instead of throwing.

### Duration formatting

| Formatter | Example output for 2h 15m |
|---|---|
| `DurationFormatter.LONG` | `2 hours 15 minutes` |
| `DurationFormatter.CONCISE` | `2h 15m` |
| `DurationFormatter.CONCISE_LOW_ACCURACY` | `2h 15m` (max 3 units) |

```java
long millis = Duration.ofHours(2).plusMinutes(15).toMillis();
String formatted = Time.formatDuration(Time.DurationFormatter.LONG, millis);
```

### Timestamp formatting and conversion

| Method | Description |
|---|---|
| `formatDateTime(long)` | Formats using the configured date-time pattern. |
| `formatDate(long)` | Formats using the configured date pattern. |
| `toSqlTimestamp(long)` | Converts epoch millis to `java.sql.Timestamp`. |
| `fromSqlTimestamp(String)` | Parses an SQL timestamp string to epoch millis. |

The patterns come from `dateTimeFormat()` and `dateFormat()` in your [`BaseSettings`](../overview/getting-started.md) and use [`DateTimeFormatter`](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/time/format/DateTimeFormatter.html#patterns) syntax. Square brackets, braces and `#` are reserved, so quote them to print them, such as `'['HH:mm']'`. Changes to the settings apply to the next call, and times are shown in the system time zone.

```java
String dateTime = Time.formatDateTime(System.currentTimeMillis());
Timestamp sqlTime = Time.toSqlTimestamp(System.currentTimeMillis());
long millis = Time.fromSqlTimestamp("2025-12-13 10:30:00");
```

## Services

Wrapper around Bukkit's `ServicesManager`.

| Method | Return type | Description |
|---|---|---|
| `provide(Class<T>, T)` | `T` | Registers a service at `Normal` priority using the base plugin. |
| `provide(Class<T>, T, ServicePriority)` | `T` | Registers a service at the given priority using the base plugin. |
| `provide(Class<T>, T, Plugin, ServicePriority)` | `T` | Registers a service with an explicit plugin and priority. |
| `get(Class<T>)` | `Optional<T>` | Retrieves a registered service, or empty. |
| `load(Class<T>)` | `T` | Retrieves a registered service, or throws `IllegalStateException`. |

```java
Services.provide(MyService.class, new MyServiceImpl());

Optional<Economy> economy = Services.get(Economy.class);

Economy econ = Services.load(Economy.class);
```
