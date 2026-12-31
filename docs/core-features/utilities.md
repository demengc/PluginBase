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
| `forEachInt(String, IntConsumer)` | Visits integers and inclusive ascending ranges in order, as in `"1, 3 - 5, 7"`. Invalid entries and reversed ranges throw `IllegalArgumentException`. |
| `error(Throwable, String, boolean, CommandSender...)` | Logs the exception, if any, and a summary to the console. Optionally disables the plugin and notifies players. |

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

`ChatInputRequest` prompts a player privately in chat. Return `null` from the parser to prompt again.

```java
ChatInputRequest.create(Common::checkInt)
    .withTitle("&6Set Price")
    .withSubtitle("&fType the new price in chat.")
    .withInitialMessage("&eEnter a price or type &6cancel&e.")
    .withRetryMessage("That is not a number!")
    .onSuccess(shop::setPrice)
    .start(player)
    .bindWith(this);
```

| Method | Default | Description |
|---|---|---|
| `withTitle(String)` | `&6Awaiting Input` | Title shown while waiting. |
| `withSubtitle(String)` | `&fSee chat for details.` | Subtitle shown while waiting. |
| `withInitialMessage(String)` | Empty line | Message sent when input is requested. |
| `withRetryMessage(String)` | `Invalid input! Please try again.` | Message sent in red after invalid input. |
| `withTimeoutMessage(String)` | `You did not respond in time!` | Message sent in red when the player types nothing for 5 minutes. |
| `withExitValue(String)` | `cancel` | Input that cancels the request, case-sensitive. |
| `onSuccess(Consumer<T>)` | None | Receives the accepted value. |
| `onComplete(Consumer<Optional<T>>)` | None | Runs once after any `onSuccess` callback. Receives the value or `Optional.empty()` on cancellation, timeout, disconnect or parser failure. |

Start and close requests on the server thread. A player's requests run one at a time in submission order. Bind the handle returned by `start(player)` to cancel on disable.

## UpdateChecker

Read the installed version on the server thread, then check SpigotMC asynchronously. `notifyResult(null)` alerts the console only when a newer release is available. Pass a player to notify them instead.

```java
String installed = getDescription().getVersion();
Schedulers.async()
    .supply(() -> new UpdateChecker(spigotResourceId, installed))
    .thenAcceptSync(checker -> checker.notifyResult(null));
```

Versions follow Java's `ModuleDescriptor.Version` ordering and may start with `v`. `getLatestVersion()` returns the published version or `null` if unavailable.

| `getResult()` | Meaning |
|---|---|
| `OUTDATED` | SpigotMC has a newer release. |
| `UP_TO_DATE` | The installed version is equal or newer. |
| `ERROR` | The request failed or a version is missing or invalid. |

## Time

### Duration parsing

`Time.parse` returns a `Duration` and throws `IllegalArgumentException` on invalid input or overflow. For player input, `Time.parseSafely` returns an empty `Optional` in those cases.

```java
Duration cooldown = Time.parse("1h30m");
Duration expiry = Time.parse("3 days, 2 hours");
Time.parseSafely("1h 30"); // Empty because 30 has no unit
```

Give each nonnegative whole number a unit. Use each unit at most once, largest first (`y`, `mo`, `w`, `d`, `h`, `m`, `s`). Names and symbols are case-insensitive.

Parsing and formatting use fixed lengths of 365 days per year, 30 days per month and 7 days per week. For example, `12mo` is 360 days.

### Duration formatting

| Formatter | Output for `1d 2h 15m 30s` |
|---|---|
| `DurationFormatter.LONG` | `1 day 2 hours 15 minutes 30 seconds` |
| `DurationFormatter.CONCISE` | `1d 2h 15m 30s` |
| `DurationFormatter.CONCISE_LOW_ACCURACY` | `1d 2h 15m` (first three units) |

```java
Duration duration = Time.parse("1d 2h 15m 30s");
String label = Time.DurationFormatter.CONCISE.format(duration);
String full = Time.formatDuration(Time.DurationFormatter.LONG, duration.toMillis());
```

### Timestamp formatting and conversion

| Method | Description |
|---|---|
| `formatDateTime(long)` | Formats using the configured date-time pattern. |
| `formatDate(long)` | Formats using the configured date pattern. |
| `toSqlTimestamp(long)` | Converts epoch millis to `java.sql.Timestamp`. |
| `fromSqlTimestamp(String)` | Parses an SQL timestamp string to epoch millis. |

The patterns come from `dateTimeFormat()` and `dateFormat()` in your [`BaseSettings`](../overview/getting-started.md) and use [`DateTimeFormatter`](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/time/format/DateTimeFormatter.html#patterns) syntax. Times are shown in the system time zone.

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
