# PluginBase

PluginBase is an extensive library designed to streamline the creation of Spigot plugins. This
library provides a solid foundation to build upon, making plugin development more efficient and
manageable.

The majority of my public Spigot
plugins ([CommandButtons](https://github.com/demengc/CommandButtons), [RankGrant+](https://github.com/demengc/RankGrantPlus), [UltraRepair](https://github.com/demengc/UltraRepair),
etc.) and private projects are using PluginBase!

## Modules

### pluginbase-core

The main module containing the core functionality of PluginBase. A rough, incomplete overview of the
features is as follows:

- Schedulers (async/sync runnables, delayed/repeated tasks, etc.)
- Text utilities (i.e. colorizing strings with HEX and Adventure support, centered messages,
  components,
  etc.)
- Localization/translation system
- Event handling and listener registration
- Serialization from immutable equivalents of Bukkit objects to YAML
- Custom GUIs with deserializable buttons
- Cooldown maps
- Chat input requests
- Item builder
- Typed keys for persistent data on items, entities, and more
- GSON provider
- [YAML configuration files](docs/core-features/configuration.md)
- SpigotMC resource update checker
- Powerful command framework (Lamp)

### pluginbase-time

[Duration parsing](docs/core-features/utilities.md#duration-parsing) for Java 25+ with no runtime
dependencies. The `pluginbase-core` jar already includes this module.

### pluginbase-games

A framework for creating minigames. Uses a state-based system to allow for efficient handling of
games that are composed of multiple stages (i.e. preparation phase, fighting phase, celebration
phase, etc.).

### pluginbase-sql

A module for handling SQL databases using the connection pooling
library [HikariCP](https://github.com/brettwooldridge/HikariCP). Some features include connection
management, credential deserialization, statement handlers (prepared statements), result set
handlers, and sync/async queries/executions.

### pluginbase-mongo

A simple module that allows for easy connections to MongoDB databases.

### pluginbase-redis

A module that facilitates cross-server communication using Redis publish-subscribe messaging.
Capable
of handling objects.

## Requirements

- **Java 25+** for both building your plugin and running the server
- **Spigot or Paper** for the latest Minecraft release. See `spigot-api` in the
  [version catalog](gradle/libs.versions.toml) for this checkout's target.
- **Paper** for Adventure-based APIs (`Text.parseMini`, `Text.tellComponent`, `mini:` message
  prefix). These methods throw `UnsupportedOperationException` on vanilla Spigot. Use
  `BasePlugin#isPaper()` to gate calls if you target both platforms.

## Documentation

[Getting started](docs/overview/getting-started.md) covers installation, shading, and your first
plugin. Browse the [guides for this checkout](docs/SUMMARY.md) or read them on
[GitBook](https://demeng.gitbook.io/pluginbase).

## Contributing

Contributions are welcome! If you have suggestions for improvements or find bugs, feel free to
create a pull request.

## License

This project is licensed under the MIT License. For more details, refer to [LICENSE](LICENSE).
        
## Special Thanks

Special thanks to the following for their contribution to this project:

- [lucko](https://github.com/lucko/helper) for creating helper, a major part of this library
- [Revxrsal](https://github.com/Revxrsal/Lamp) for creating Lamp, a powerful command framework

## Support

If you need help or have any questions, you can create an issue in this repository or find me on
my [Discord server](https://demeng.dev/discord). While support for PluginBase is limited, I'll do my
best to assist where possible.
