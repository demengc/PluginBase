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

`ChatInputRequest` asks a player to type a value in chat, parses it, and asks again until the input is valid.

```java
ChatInputRequest.create(Common::checkInt)
    .withTitle("&6Set Price")
    .withSubtitle("&fType the new price in chat.")
    .withInitialMessage("&eEnter a price or type &6cancel&e.")
    .withRetryMessage("That is not a number!")
    .onFinish(price -> shop.setPrice(price))
    .start(player)
    .bindWith(this);
```

Return `null` from the parser to prompt again.

| Method | Default | Description |
|---|---|---|
| `withTitle(String)` | `&6Awaiting Input` | Title shown while waiting. |
| `withSubtitle(String)` | `&fSee chat for details.` | Subtitle shown while waiting. |
| `withInitialMessage(String)` | Empty line | Message sent when input is requested. |
| `withRetryMessage(String)` | `Invalid input! Please try again.` | Message sent in red after invalid input. |
| `withTimeoutMessage(String)` | `You did not respond in time!` | Message sent in red when the player types nothing for 5 minutes. |
| `withExitValue(String)` | `cancel` | Input that cancels the request, case-sensitive. |
| `onFinish(Consumer)` | None | Receives the parsed value. Can start another request. |
| `onComplete(Consumer)` | None | Receives the accepted value or `null` once per start when the conversation ends, before `onExit`. |
| `onExit(Runnable)` | None | Runs whenever the request ends, including after `onFinish`, on disconnect, or on cancellation. |

Start and close requests on the server thread. Bind the `Terminable` returned by `start(player)` to cancel the request on disable.

The player's input is not sent to chat, and chat plugins can't intercept it. If the player already has a request in progress, the next one starts once it ends.

## UpdateChecker

Checks for plugin updates against the SpigotMC API. The constructor performs a blocking HTTP request, so it should be called asynchronously. If SpigotMC does not connect or respond within 10 seconds, the result is `ERROR`.

| Method | Return type | Description |
|---|---|---|
| `new UpdateChecker(int)` | `UpdateChecker` | Reports any difference from the installed version as an update. |
| `new UpdateChecker(int, String, Comparison)` | `UpdateChecker` | Compares the published version with the supplied installed version. Use `Comparison.NEWER` for Java module version ordering or `Comparison.DIFFERENT` for exact string comparison. |
| `getResult()` | `UpdateChecker.Result` | `UP_TO_DATE`, `OUTDATED`, or `ERROR`. |
| `getLatestVersion()` | `String` | The version string from SpigotMC, or null if unavailable. |
| `getResourceId()` | `int` | The resource ID passed to the constructor. |
| `notifyResult(CommandSender)` | `void` | Sends an update notification if outdated. Pass `null` for console. |

Capture the installed version on the server thread. With `NEWER`, equal or older releases return `UP_TO_DATE` and unparseable versions return `ERROR`.

```java
String installed = getDescription().getVersion();
Schedulers.async()
    .supply(() -> new UpdateChecker(spigotResourceId, installed, UpdateChecker.Comparison.NEWER))
    .thenAcceptSync(checker -> checker.notifyResult(null));
```

## Time

Duration parsing, formatting, and timestamp utilities.

### Duration parsing

Parsing and formatting use fixed lengths. A year (`y`) is 365 days, a month (`mo`) is 30 days, and a week (`w`) is 7 days. The smaller units are days (`d`), hours (`h`), minutes (`m`), and seconds (`s`). Use nonnegative whole numbers and list each unit at most once, largest first. Units are case-insensitive.

`Time.parse(String)` accepts full names, commas and unitless seconds. It throws `IllegalArgumentException` for invalid input or overflow. `Time.parseSafely(String)` returns an empty `Optional` in those cases.

```java
Duration d1 = Time.parse("1h 30m");
Duration d2 = Time.parse("3 days, 2 hours");
Duration d3 = Time.parse("1y 2mo 3w 4d 5h 6m 7s");
```

For compact input, use `dev.demeng.pluginbase.time.DurationParser.parseCompact(String)`. Each number needs an adjacent unit symbol. Spaces between components are optional. The result is an `Optional<Duration>` that accepts zero and is empty for invalid input or overflow.

```java
DurationParser.parseCompact("1mo2d 3h"); // 32 days and 3 hours
DurationParser.parseCompact("1 2h");     // empty
DurationParser.parseCompact("90");       // empty
```

`pluginbase-core` includes the parser. For Java applications without a server API, depend on `dev.demeng.pluginbase:pluginbase-time:VERSION` alone. Its `DurationParser.parse(String)` accepts the same input as `Time.parseSafely(String)`.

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
