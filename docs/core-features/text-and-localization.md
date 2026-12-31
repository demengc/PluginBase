---
description: Color formatting, message sending, MiniMessage, titles, action bars, and ResourceBundle-based i18n.
---

# Text and Localization

The `Text` utility class handles all message formatting and sending. It supports legacy `&` color codes, HEX colors (`<#RRGGBB>`), MiniMessage markup, and a built-in localization system backed by Java `ResourceBundle` files.

## Color Formats

| Format | Syntax | Example | Requires |
|---|---|---|---|
| Legacy codes | `&` + code | `&a` (green), `&l` (bold) | Spigot or Paper |
| HEX colors | `<#RRGGBB>` | `<#FF5733>` | Spigot or Paper |
| MiniMessage | `mini:` prefix | `mini:<gradient:red:blue>text</gradient>` | Paper (Adventure) |
| Color scheme | `&p`, `&s`, `&t` | `&pPrimary color` | `ColorScheme` configured |

### Legacy and HEX Colors

`Text.colorize()` translates both `&` color codes and `<#RRGGBB>` hex colors.

```java
String colored = Text.colorize("&aGreen &cRed &bBlue");
String hex = Text.colorize("<#FF5733>Custom orange text!");
```

### Literal Values

Colorize the template first, then use `Placeholders.literal` to insert values such as `R&D`. It takes a snapshot of the replacements, matches the longest token at each position and inserts values in one pass. Bukkit still interprets section signs, so remove them from untrusted values.

```java
import dev.demeng.pluginbase.menu.layout.Menu;
import dev.demeng.pluginbase.model.Placeholders;
import dev.demeng.pluginbase.text.Text;
import dev.demeng.pluginbase.text.TextMode;
import java.util.Map;
import org.bukkit.inventory.ItemStack;

Placeholders names = Placeholders.literal(Map.of("%name%", name.replace("§", "")));
String title = names.replace(Text.colorize("&6Shop for %name%"));
Menu shop = new Menu(27, title, TextMode.LITERAL) {};
ItemStack item = names.replace(templateItem);
shop.addButton(0, item, null);
```

`TextMode.LITERAL` prevents [menus](menus.md) from colorizing the title again. For regex tokens, `Placeholders.replace(text, pattern, values)` uses the first capture group as the key, or the whole match if there are no groups.

`Common.applyOperator(stack, operator)` and `Placeholders.of(operator)` use `TextMode.COLORIZE` for changed display names, item names and lore. Pass `TextMode.LITERAL` as the last argument to preserve color-like text. `Placeholders.literal` selects this mode automatically for items.

`Text.wrapLegacy(lines, width)` wraps formatted lines by visible Unicode code points, preferring spaces and carrying colors and styles across wraps. Explicit blank lines are preserved. Trailing color and reset codes never create an extra line.

### Color Schemes

Define a three-color palette (`&p` primary, `&s` secondary, `&t` tertiary) through `BaseSettings`:

```java
setBaseSettings(new BaseSettings() {
    @Override
    public ColorScheme colorScheme() {
        return new ColorScheme("&6", "&7", "&f");
    }
});

Text.tell(player, "&pPrimary &sSecondary &tTertiary");
```

`ColorScheme.fromConfig(ConfigurationSection)` can load colors from a YAML config section with `primary`, `secondary`, and `tertiary` keys.

## Sending Messages

### Player Messages

| Method | Prefix | Color | Notes |
|---|---|---|---|
| `tell(CommandSender, String)` | Yes | Yes | Standard message |
| `tellRaw(CommandSender, String)` | No | Yes | Colors only, no prefix |
| `tellComponent(Player, Component)` | No | No | Sends an Adventure `Component` directly (Paper only) |
| `tellCentered(Player, String)` | No | Yes | Centered in chat; may not work with custom fonts or a changed chat size |

```java
Text.tell(player, "&aWelcome!");
Text.tellRaw(player, "&aHello!");
Text.tellCentered(player, "&6&lWELCOME");

Component component = Text.parseMini("<gradient:red:blue>Rainbow!</gradient>");
Text.tellComponent(player, component);
```

### Console Messages

| Method | Prefix | Color | Notes |
|---|---|---|---|
| `console(String)` | Yes | Yes | Formatted console output |
| `consoleRaw(String)` | No | Yes | Colors only, no prefix |
| `log(String)` | No | No | Plain logger output at INFO level |
| `log(Level, String)` | No | No | Plain logger output at specified level |

```java
Text.console("&aPlugin loaded successfully!");
Text.consoleRaw("&7Running background task...");
Text.log("Starting initialization");
Text.log(Level.WARNING, "This is a warning");
```

### Broadcasting

| Method | Prefix | Color |
|---|---|---|
| `broadcast(String permission, String)` | Yes | Yes |
| `broadcastRaw(String permission, String)` | No | Yes |

Pass `null` as the permission to broadcast to all players.

```java
Text.broadcast(null, "&aServer event started!");
Text.broadcast("myplugin.admin", "&cAdmin announcement!");
Text.broadcastRaw(null, "&eGlobal message!");
```

## Titles

```java
Text.sendTitle(player, "&6Welcome!", "&eEnjoy your stay");
Text.sendTitle(player, "&6Welcome!", "&eEnjoy your stay", 10, 70, 20);
Text.sendTitle(player, "&6&lHELLO", null);
Text.sendTitle(player, null, "&7Welcome back");
Text.clearTitle(player);
```

| Method | Parameters |
|---|---|
| `sendTitle(Player, String title, String subtitle)` | Fade in for 10 ticks, stay for 20, fade out for 10 |
| `sendTitle(Player, String title, String subtitle, int fadeIn, int stay, int fadeOut)` | Timing in ticks |
| `clearTitle(Player)` | Clears current title and subtitle |

Pass `null` for either `title` or `subtitle` to send only one.

## Action Bar

```java
Text.sendActionBar(player, "&aLevel up!");
Text.sendActionBar(player, "");
```

`sendActionBar(Player, String)` shows a message above the hotbar, with colors but no prefix. An empty string clears it.

## MiniMessage

Prefix any message string with `"mini:"` to parse it as [MiniMessage](https://docs.papermc.io/adventure/minimessage/) instead of legacy color codes. This works with `tell`, `tellRaw`, `tellLocalized`, `tellLocalizedRaw`, `broadcast`, `broadcastRaw`, `sendTitle`, and `sendActionBar`.

```java
Text.tell(player, "mini:<gradient:red:blue>Rainbow text!</gradient>");
Text.tell(player, "mini:<click:run_command:/help>Click for help!</click>");
Text.tell(player, "mini:<hover:show_text:'More info'>Hover me!</hover>");
```

`tell`, `tellLocalized`, and `broadcast` still add the plugin prefix to `mini:` messages. The prefix keeps its legacy format (`&` codes and `<#RRGGBB>`) and is placed in front of the parsed message, so the two formats don't mix. With `includePrefixOnEachLine()` enabled, each literal `\n` line gets the prefix and is parsed on its own, so tags don't carry over to the next line. Use `<newline>` instead of `\n` if a tag needs to span lines.

### Placeholders in MiniMessage

Text that you concatenate into a `mini:` message, or pass as a `{0}` argument to `tellLocalized`, is parsed as MiniMessage along with the rest of the message. A player named `<red>Steve` would show up red, and anything from chat or other untrusted sources can inject click or hover tags. Pass those values as Adventure `TagResolver`s instead, using `Placeholder.unparsed` so they are inserted as plain text:

```java
Text.tell(player, "mini:<green>Welcome, <name>!", Placeholder.unparsed("name", player.getName()));
Text.tellRaw(player, "mini:<gray><message>", Placeholder.unparsed("message", chatMessage));

// welcome=mini:<green>Welcome, <name>! You have {0} coins.
Text.tellLocalized(player, "welcome", Placeholder.unparsed("name", player.getName()), coins);
```

| Method | Prefix |
|---|---|
| `tell(CommandSender, String, TagResolver...)` | Yes |
| `tellRaw(CommandSender, String, TagResolver...)` | No |
| `sendActionBar(Player, String, TagResolver...)` | No |
| `tellLocalized(CommandSender, String key, TagResolver, Object... args)` | Yes |
| `tellLocalizedRaw(CommandSender, String key, TagResolver, Object... args)` | No |

The localized variants take a single resolver; combine several with `TagResolver.resolver(...)`. Resolvers only apply to `mini:` messages. Other messages are sent exactly as the overloads without resolvers would send them. `broadcast`, `broadcastRaw`, and `sendTitle` don't take resolvers, so don't put untrusted text in their `mini:` messages.

To parse MiniMessage directly to a `Component`:

```java
Component comp = Text.parseMini("<gradient:red:blue>Text</gradient>");
Text.tellComponent(player, comp);
```

Call `Text.miniMessage()` to access the underlying `MiniMessage` instance directly.

> **Paper required.** `parseMini`, `legacyParseMini`, `legacySerialize`, `tellComponent`,
> `miniMessage()`, the `TagResolver` overloads, and the `mini:` prefix all require a Paper-derived
> server (Paper, Folia, Pufferfish, Purpur). They throw `UnsupportedOperationException` on vanilla Spigot, where
> Adventure is not provided. Use
> `BasePlugin#isPaper()` to gate calls if you target both platforms.

## Formatting Utilities

| Method | Returns | Description |
|---|---|---|
| `colorize(String)` | `String` | Translates `&` codes and `<#HEX>` colors |
| `colorize(List<String>)` | `List<String>` | Batch colorize |
| `format(String)` | `String` | Prepends prefix, then colorizes |
| `error(String)` | `String` | Prepends prefix + `&c`, then colorizes |
| `strip(String)` | `String` | Removes all color codes |
| `strip(List<String>)` | `List<String>` | Batch strip |
| `parseMini(String)` | `Component` | Parses MiniMessage to an Adventure Component |
| `legacyParseMini(String)` | `String` | Parses MiniMessage, serializes to legacy string |
| `legacySerialize(Component)` | `String` | Serializes a Component to legacy format |

## Text Manipulation

| Method | Returns | Example |
|---|---|---|
| `capitalizeFirst(String)` | `String` | `"hello"` -> `"Hello"` |
| `titleCase(String, String)` | `String` | `"hello_world", "_"` -> `"Hello World"` |
| `splitLines(String)` | `List<String>` | Splits on `\n` |
| `line(CommandSender)` | `String` | `CHAT_LINE` for players, `CONSOLE_LINE` for console |
| `getPrefix()` | `String` | Current plugin prefix |
| `getLocale(CommandSender)` | `Locale` | Player's client locale, or default locale for console/null |

Constants: `Text.CHAT_LINE` (player chat separator), `Text.CONSOLE_LINE` (console separator).

## Ignoring Messages

Any message with the value `"ignore"` (case-insensitive) is silently discarded. This applies to `tell`, `tellRaw`, `console`, `consoleRaw`, `broadcast`, `broadcastRaw`, `tellCentered`, `tellLocalized`, `tellLocalizedRaw`, and `sendActionBar`.

Useful for letting users disable messages in config files:

```yaml
# config.yml
join-message: "ignore"
```

```java
String msg = config.getString("join-message");
Text.tell(player, msg);
```

## Prefix Configuration

```java
setBaseSettings(new BaseSettings() {
    @Override
    public String prefix() {
        return "&8[&bMyPlugin&8]&r ";
    }

    @Override
    public boolean includePrefixOnEachLine() {
        return true;
    }
});
```

When `includePrefixOnEachLine()` returns `true` (the default), multi-line messages split on `\n` will have the prefix prepended to each line.

## Localization (i18n)

PluginBase uses Java `ResourceBundle` files (`.properties`) for localization. The player's Minecraft client locale is automatically detected and matched against registered bundles.

### Setup

Create `.properties` files in `src/main/resources/`:

`messages_en.properties`:
```properties
welcome=Welcome, {0}!
goodbye=Goodbye, {0}!
error.permission=You don''t have permission!
```

`messages_es.properties`:
```properties
welcome=Bienvenido, {0}!
goodbye=Adios, {0}!
error.permission=No tienes permiso!
```

Register the bundle in your plugin's `enable()`:

```java
@Override
protected void enable() {
    BaseManager.getTranslator().addResourceBundle("messages");
}
```

`addResourceBundle(String)` automatically scans for all locales defined in `Locales`. To register a regional file such as `messages_pt_BR.properties`, or only specific locales, pass the locales explicitly:

```java
BaseManager.getTranslator()
    .addResourceBundle("messages", Locales.ENGLISH, Locales.SPANISH, Locale.of("pt", "BR"));
```

### Lookup Order

A key is looked up in the requested locale first (the player's client locale, or the locale you pass in), then in its parents (such as `fr` for `fr_CA`), then in the translator's default locale, and finally in the root bundle (`messages.properties`, with no locale suffix). If none of them has the key, the key itself is returned.

### Sending Localized Messages

If `javac` reports `cannot access TagResolver` with the Spigot API, add `net.kyori:adventure-text-minimessage` as `compileOnly` (Gradle) or `provided` (Maven). Java needs that type to resolve overloads even when you pass plain text.

| Method | Prefix | Description |
|---|---|---|
| `tellLocalized(CommandSender, String key, Object... args)` | Yes | Sends a localized, formatted message |
| `tellLocalizedRaw(CommandSender, String key, Object... args)` | No | Sends a localized, colorized message without prefix |

```java
Text.tellLocalized(player, "welcome", player.getName());
Text.tellLocalizedRaw(player, "goodbye", player.getName());
```

### Retrieving Localized Strings

| Method | Locale source | Description |
|---|---|---|
| `localized(String key, CommandSender, Object... args)` | Sender's client locale | Primary lookup method |
| `localized(String key, Locale, Object... args)` | Explicit `Locale` | For non-player contexts |
| `localizedDef(String key, Object... args)` | Default translator locale | Ignores sender locale |
| `localizedOrDefault(CommandSender, String key, String default, Object... args)` | Sender's client locale | Falls back to `default` if key is missing; `default` is formatted with the same arguments |
| `tl(String key, CommandSender, Object... args)` | Sender's client locale | Alias for `localized` |
| `tl(String key, Locale, Object... args)` | Explicit `Locale` | Alias for `localized` |

```java
String msg = Text.localized("welcome", player, player.getName());
String def = Text.localizedDef("welcome", "Steve");
String safe = Text.localizedOrDefault(player, "welcome.back", "It''s good to see you, {0}!", player.getName());
```

Placeholders use `java.text.MessageFormat` syntax: `{0}`, `{1}`, etc. Arguments are formatted for the requested locale, so `{0,number}` renders `1234.5` as `1,234.5` for an English player and `1 234,5` for a French one.

The fallback in `localizedOrDefault` is also a `MessageFormat` pattern. In both Java defaults and translations, write `''` for a literal apostrophe and `'{example}'` for literal braces. The fallback above displays `It's good to see you, Steve!` for Steve.

### Inline Localization Placeholders

Embed localized keys within strings using `#{key}` syntax:

```java
String message = "#{greeting} player! #{welcome}";
String result = Text.localizePlaceholders(message, player);
```

| Method | Locale source |
|---|---|
| `localizePlaceholders(String, CommandSender, Object... args)` | Sender's locale |
| `localizePlaceholders(String, Locale, Object... args)` | Explicit locale |
| `localizePlaceholdersDef(String, Object... args)` | Default locale |

The same `args` are applied to every placeholder in the string.

### Loading Bundles from the Data Folder

`addResourceBundleFromFolder(String)` loads `.properties` files from the `plugins/<YourPlugin>/locales/` directory instead of from the JAR's classpath. This lets server administrators add or override translations at runtime. Only the locales in `Locales` are loaded, so regional files such as `messages_pt_BR.properties` are ignored.

```java
BaseManager.getTranslator().addResourceBundleFromFolder("messages");
```

### Translator API

`BaseManager.getTranslator()` returns the `Translator` instance. Key methods beyond `addResourceBundle`:

| Method | Description |
|---|---|
| `get(String key)` | Gets message for key using default locale |
| `get(String key, Locale)` | Gets message for key using specified locale |
| `containsKey(String key)` | Checks if `get(key)` would find a message (default locale, then root) |
| `containsKey(String key, Locale)` | Checks if `get(key, locale)` would find a message (specified locale and its parents, then default locale, then root) |
| `setLocale(Locale)` | Changes the default locale |
| `getLocale()` | Returns the current default locale |
| `add(LocaleReader)` | Registers a custom `LocaleReader` |
| `add(ResourceBundle)` | Registers the bundle under its locale or the root locale if unset |
| `clear()` | Removes all registered locale data |

### ConfigLocaleReader (YAML-based Localization)

For plugins that prefer a single YAML file over `.properties` bundles, `ConfigLocaleReader` wraps a Bukkit `FileConfiguration` as a `LocaleReader`:

```java
FileConfiguration langConfig = YamlConfiguration.loadConfiguration(langFile);
LocaleReader reader = new ConfigLocaleReader(langConfig, Locales.ENGLISH);
BaseManager.getTranslator().add(reader);
```

This is useful when your plugin already uses YAML for all configuration and you want a consistent `messages.yml` approach rather than `.properties` files.

## Complete Example

```java
public class MyPlugin extends BasePlugin {

    @Override
    protected void enable() {
        setBaseSettings(new BaseSettings() {
            @Override
            public String prefix() {
                return "&8[&bMyPlugin&8]&r ";
            }

            @Override
            public ColorScheme colorScheme() {
                return new ColorScheme("&6", "&7", "&e");
            }
        });

        BaseManager.getTranslator().addResourceBundle("messages");

        Text.console("&aPlugin initialized!");

        Events.subscribe(PlayerJoinEvent.class)
            .handler(e -> {
                Player player = e.getPlayer();
                Text.tellLocalized(player, "welcome.message", player.getName());
                Text.sendTitle(player, "&pWelcome!", "&s" + player.getName(), 10, 70, 20);
                Text.tell(player, isPaper()
                    ? "mini:<gradient:gold:yellow>Enjoy your stay!</gradient>"
                    : "&6Enjoy your stay!");
                Text.broadcast(null, "&a" + player.getName() + " joined the server!");
            })
            .bindWith(this);
    }

    @Override
    protected void disable() {
        Text.console("&cPlugin shutting down...");
    }
}
```

`messages_en.properties`:

```properties
welcome.message=&pWelcome back, &s{0}&p!
goodbye.message=&sSee you later, &t{0}&s!
error.no-permission=&cYou don''t have permission to do that!
```
