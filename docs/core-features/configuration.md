---
description: Load YAML files, save changes, and reload settings.
---

# Configuration

## YamlConfig

Place your UTF-8 defaults in `src/main/resources/config.yml`. `YamlConfig` copies them to the plugin data folder if the file is missing. It leaves existing files alone, even when the bundled defaults change.

```java
public final class MyPlugin extends BasePlugin {
    private YamlConfig config;

    @Override
    protected void enable() {
        try {
            config = new YamlConfig("config.yml");
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalStateException("Could not load config.yml", e);
        }
    }
}
```

Use dotted paths to read nested settings from Bukkit's `FileConfiguration`.

```yaml
server:
  name: "Lobby"
  max-players: 100
worlds: [world, world_nether]
```

```java
FileConfiguration settings = config.getConfig();
String name = settings.getString("server.name", "My Server");
int limit = settings.getInt("server.max-players");
List<String> worlds = settings.getStringList("worlds");
```

A fallback such as `"My Server"` applies only to that read.

For keys containing literal dots, set the separator before loading. With `YamlConfig.builder("ranks.yml").pathSeparator('/').load()`, the path `ranks/vip.plus` reads the key `vip.plus` under `ranks`. Bundled defaults, Bukkit's `addDefault`, validation and migrations use the same separator.

## Saving and Reloading

Use `YamlConfig` for file operations. Calling Bukkit's file methods directly bypasses validation and atomic saves.

```java
config.getConfig().set("server.max-players", 150);
config.save();
```

| Operation | On success | On failure |
|---|---|---|
| `save()` | Atomically replaces the file if settings changed | Keeps edits in memory. Throws `IOException`. |
| `reload()` | Updates the same root object and discards unsaved edits | Keeps current values and comments. Throws `IOException` or `InvalidConfigurationException`. |

If the file changed on disk, reload it and reapply your edits before saving. Fetch nested sections again after a successful reload.

Simple edits usually preserve comments, spacing, quotes, and key order. Complex changes can require Bukkit to rewrite the document, which may normalize formatting or drop null placeholders and list comments.

### Reload Command

Register the following method with your [command handler](commands.md#creating-the-command-handler).

```java
@Command("myplugin reload")
@CommandPermission("myplugin.reload")
public void reload(Player sender) {
    try {
        config.reload();
        Text.tell(sender, "&aSettings reloaded.");
    } catch (IOException | InvalidConfigurationException e) {
        getLogger().warning(e.getMessage());
        Text.tell(sender, "&cReload failed. Keeping current settings.");
    }
}
```

## BaseSettings

In `enable()`, set up `BaseSettings` after loading the file. Reading the prefix from the live configuration lets it change on reload.

```java
setBaseSettings(new BaseSettings() {
    @Override
    public String prefix() {
        return config.getConfig().getString("prefix", "&8[&bServer&8]&r ");
    }
});
```

See [color schemes](text-and-localization.md#color-schemes) and [prefix configuration](text-and-localization.md#prefix-configuration) for other message settings.

## Standalone Files

Pass a `Path` to load an exact filename without a plugin instance. The Bukkit API must be on the classpath. A missing file raises `IOException` unless you supply defaults.

```java
YamlConfig existing = new YamlConfig(Path.of("server.yaml"));
YamlConfig local = YamlConfig.builder(Path.of("settings.yml"))
    .defaults(Path.of("examples/settings.yml"))
    .load();
```

## Validation

Use `validate` to check settings on load, reload, and save. Checks use the types Bukkit reads from disk, so `"100"` fails an integer check. Errors identify the file, path, and expected value type or range.

```java
private static void checkServer(YamlValidation settings) {
    settings.require("server.name", String.class);
    settings.requireInt("server.max-players", 1, 1000);
    settings.requireList("worlds", String.class);
}
```

```java
YamlConfig config = YamlConfig.builder("config.yml")
    .validate(MyPlugin::checkServer)
    .load();
```

Use `requireNumber` for a finite number in a range and `requireOneOf` for case-sensitive string choices.

To collect multiple errors, create `new YamlValidation(section)` and catch `YamlValidation.Failure` around each check. Its `path()` includes the index of an invalid list element. An uncaught failure in a validator becomes the cause of the load, reload or save exception.

## Migrations

Set `config-version` in the bundled file to match the target version (here, `2`). Each `migrate(n, ...)` upgrades version `n` to `n + 1`. An unversioned file starts at zero and runs both steps below.

```java
YamlConfig config = YamlConfig.builder("config.yml")
    .version(2)
    .migrate(0, m -> {
        m.rename("server.slots", "server.max-players");
        m.add("server.max-players", 100);
    })
    .migrate(1, m -> {
        m.transform("restart.minutes", Integer.class, n -> Math.multiplyExact(n, 60));
        m.rename("restart.minutes", "restart.seconds");
        m.remove("legacy-mode");
        m.addMissingDefaults();
    })
    .validate(MyPlugin::checkServer)
    .load();
```

`add` and `addMissingDefaults` fill gaps without overwriting existing settings. A rename moves comments with the key and fails if the destination is occupied. Missing source keys are skipped.

When importing a Bukkit section, choose a destination separator that does not appear in its literal keys. A migration rejects a section if a key would become a nested path, even when the section is inside a map.

PluginBase rejects newer versions and missing steps. Before upgrading an existing file, it creates a `.bak` copy beside the original. It replaces the file only after parsing and validating the result.

## Asynchronous Loading

For plugin files, call `loadAsync` on the server thread so PluginBase can resolve bundled resources. Callbacks and deserializers run on the worker and must be thread-safe.

```java
CompletableFuture<YamlConfig> loaded =
    YamlConfig.loadAsync("config.yml", Schedulers.async());
```

For plain YAML such as menu layouts, use `YamlConfig.builder("menus.yml").rejectSerializedObjects().loadAsync(executor)`. This rejects mappings with Bukkit's `==` key before object construction, including mappings inside lists and merges. The setting also applies to reloads and migrations. Callbacks must still be thread-safe.

For shared settings, read the file on a worker and apply it on the server thread. Schedule Bukkit callbacks explicitly because read failures can complete the future on the worker.

```java
config.reloadAsync(Schedulers.async(), Schedulers.sync())
    .whenCompleteAsync((ignored, failure) -> {
        if (failure != null) {
            getLogger().warning("Reload failed. Keeping current settings.");
        }
    }, Schedulers.sync());
```
