package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class YamlFormatTest {

  @TempDir Path dir;

  @Test
  void customSeparator_keepsLiteralDotsFromDefaultsThroughSaveAndReload() throws Exception {
    final String original = "ranks:\n  vip: 1\n  vip.plus:   2  # levels\n";
    final Path defaults = Files.writeString(dir.resolve("defaults.yml"), original);
    final Path file = dir.resolve("ranks.yml");
    final var config =
        YamlConfig.builder(file)
            .defaults(defaults)
            .pathSeparator('\0')
            .validate(v -> v.requireInt("ranks\0vip.plus", 1, 5))
            .load();

    config.getConfig().set("ranks\0vip.plus", 3);
    config.save();
    assertThat(Files.readString(file)).isEqualTo(original.replace("2", "3"));
    config.getConfig().set("ranks\0vip.plus", 4);
    config.reload();
    assertThat(config.getConfig().get("ranks\0vip.plus")).isEqualTo(3);
    assertThat(config.getConfig().get("ranks\0vip")).isEqualTo(1);
  }

  @Test
  void migrate_renamesLiteralDottedKeysInPlace() throws Exception {
    final String original = "config-version: 1\nranks:\n    'vip.plus':   5   # levels\n";
    final Path file = Files.writeString(dir.resolve("ranks.yml"), original);
    YamlConfig.builder(file)
        .pathSeparator('/')
        .version(2)
        .migrate(1, m -> m.rename("ranks/vip.plus", "ranks/vip.gold"))
        .load();

    assertThat(Files.readString(file))
        .isEqualTo(original.replace("vip.plus", "vip.gold").replace("version: 1", "version: 2"));
  }

  @Test
  void save_editsScalarsInPlaceWithoutReformattingSurroundingYaml() throws Exception {
    final String original =
        """
        # Lobby settings

        server:
            name:   "Lobby #1"   # public name
            enabled: true
            limit:  20  # slots
            worlds: [spawn, 'event world']

        motd: |-
          Welcome!
          Type /help to get started.
        # End of settings
        """;
    final Path file = Files.writeString(dir.resolve("settings.yml"), original);
    final YamlConfig config = new YamlConfig(file);

    config.getConfig().set("server.name", "Lobby #2");
    config.getConfig().set("server.enabled", false);
    config.getConfig().set("server.limit", 50);
    config.save();

    assertThat(Files.readString(file))
        .isEqualTo(
            original.replace("Lobby #1", "Lobby #2").replace("true", "false").replace("20", "50"));
  }

  @Test
  void saveAndUpgrade_preserveNullPlaceholdersMissingFromBukkit() throws Exception {
    final String original =
        """
        config-version: 1
        database:
            host:  'localhost'
            password: null   # Set on production
            port:    3306
        auth:
            token: ~  # Optional
        """;
    final Path file = Files.writeString(dir.resolve("database.yml"), original);
    final YamlConfig config = new YamlConfig(file);
    config.getConfig().set("database.port", 3307);
    config.save();

    final String updated = original.replace("3306", "3307");
    assertThat(Files.readString(file)).isEqualTo(updated);

    YamlConfig.builder(file)
        .version(2)
        .migrate(
            1,
            migration -> {
              migration.rename("database.host", "database.address");
              migration.add("auth.enabled", true);
            })
        .load();

    assertThat(Files.readString(file))
        .isEqualTo(
            updated.replace("config-version: 1", "config-version: 2").replace("host:", "address:")
                + "    enabled: true\n");
  }

  @Test
  void save_appendsToFileWithOnlyANullPlaceholderWithoutRepeatingHeader() throws Exception {
    final String original = "# Database\r\n\r\npassword: null  # Optional";
    final Path file = Files.writeString(dir.resolve("database.yml"), original);
    final YamlConfig config = new YamlConfig(file);
    config.getConfig().set("port", 3306);
    config.save();

    assertThat(Files.readString(file)).isEqualTo(original + "\r\nport: 3306");
  }

  @Test
  void save_changesScalarCommentsWithoutReformattingListItemsOrQuotes() throws Exception {
    final String original =
        """
        server:
            # Old label
            name:   'Lobby'  # public
            worlds:
              - "spawn"  # default world
              - 'arena'  # PvP
        """;
    final Path file = Files.writeString(dir.resolve("server.yml"), original);
    final YamlConfig config = new YamlConfig(file);
    config.getConfig().setComments("server.name", List.of("Display name", "Shown in chat"));
    config.save();

    assertThat(Files.readString(file))
        .isEqualTo(original.replace("# Old label", "# Display name\n    # Shown in chat"));
  }

  @Test
  void save_editsInlineCommentsWithoutRewritingNearbySettings() throws Exception {
    final String original =
        """
        server:
            secret: null  # Optional
            worlds:
              - 'spawn'  # default world
              - "arena"  # PvP
            name:   "Lobby #1"   # old label
        """;
    final Path file = Files.writeString(dir.resolve("server.yml"), original);
    final YamlConfig config = new YamlConfig(file);

    config.getConfig().setInlineComments("server.name", List.of("public name"));
    config.save();
    assertThat(Files.readString(file)).isEqualTo(original.replace("old label", "public name"));

    config.getConfig().setInlineComments("server.name", List.of());
    config.save();
    assertThat(Files.readString(file)).isEqualTo(original.replace("   # old label", ""));

    config.getConfig().setInlineComments("server.name", List.of("display name"));
    config.save();
    assertThat(Files.readString(file))
        .isEqualTo(original.replace("   # old label", " # display name"));
  }

  @Test
  void save_preservesCrLfAndMissingFinalNewlineAcrossSaves() throws Exception {
    final String original = "# Server\r\n\r\nname: 'Hub'  # public\r\nport: 25565";
    final Path file = Files.writeString(dir.resolve("server.yml"), original);
    final YamlConfig config = new YamlConfig(file);

    config.save();
    assertThat(Files.readString(file)).isEqualTo(original);
    config.getConfig().set("name", "Main lobby");
    config.save();
    config.getConfig().set("port", 25566);
    config.save();

    assertThat(Files.readString(file))
        .isEqualTo(original.replace("Hub", "Main lobby").replace("25565", "25566"));
  }

  @Test
  void migrate_renamesInPlaceAndEditsOnlyAffectedLines() throws Exception {
    final Path file =
        Files.writeString(
            dir.resolve("settings.yml"),
            """
            # Network settings

            config-version: 1   # schema
            chat:
              # Shown before each message
              prefix:  '&a[Hub]'   # keep color codes
              delay:  5  # seconds
              # Old chat handler
              legacy: true
              channels: [local, global]

            # Other plugin settings
            worlds: ["spawn", 'arena']
            """);

    YamlConfig.builder(file)
        .version(2)
        .migrate(
            1,
            m -> {
              m.rename("chat.prefix", "chat.label");
              m.transform("chat.delay", Integer.class, seconds -> seconds * 2);
              m.remove("chat.legacy");
              m.add("chat.enabled", true);
            })
        .load();

    assertThat(Files.readString(file))
        .isEqualTo(
            """
            # Network settings

            config-version: 2   # schema
            chat:
              # Shown before each message
              label:  '&a[Hub]'   # keep color codes
              delay:  10  # seconds
              channels: [local, global]
              enabled: true

            # Other plugin settings
            worlds: ["spawn", 'arena']
            """);
  }
}
