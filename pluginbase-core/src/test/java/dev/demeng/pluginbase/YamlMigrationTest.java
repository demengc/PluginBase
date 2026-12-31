package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class YamlMigrationTest {

  @TempDir Path dir;

  @Test
  void load_rejectsHyphenSeparatorBeforeMigrationCanReplaceConfigScalar() throws Exception {
    final String original = "config: custom\n";
    final Path file = settings(original);
    final var builder = YamlConfig.builder(file).pathSeparator('-');
    assertThat(builder.load().getConfig().get("config")).isEqualTo("custom");

    builder.version(1).migrate(0, m -> m.add("limit", 10));
    assertThatThrownBy(builder::load)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("config-version");
    assertThat(Files.readString(file)).isEqualTo(original);
    try (var entries = Files.list(dir)) {
      assertThat(entries).containsExactly(file);
    }
  }

  @Test
  void load_rejectsSeparatorInVersionKeyBeforeReadingEvenAtVersionZero() {
    final var builder =
        YamlConfig.builder(dir.resolve("missing.yml")).version(0).pathSeparator('c');
    assertThatThrownBy(builder::load)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("config-version");
  }

  @Test
  void reload_rejectsChangedSeparatorBeforeWritingTheVersion() throws Exception {
    final Path file = settings("config-version: 1\n");
    final var config =
        YamlConfig.builder(file).version(1).migrate(0, m -> m.add("limit", 10)).load();
    config.getConfig().set("config", "unsaved");
    config.getConfig().options().pathSeparator('-');
    final String original = "config: custom\n";
    Files.writeString(file, original);

    assertThatThrownBy(config::reload)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContaining("separator");
    assertThat(Files.readString(file)).isEqualTo(original);
    assertThat(config.getConfig().get("config")).isEqualTo("unsaved");
    try (var entries = Files.list(dir)) {
      assertThat(entries).containsExactly(file);
    }
  }

  @Test
  void save_rejectsChangedSeparatorAndKeepsUnsavedEdits() throws Exception {
    final String original = "vip.plus: 2\n";
    final Path file = settings(original);
    final var config = YamlConfig.builder(file).pathSeparator('/').load();
    config.getConfig().set("vip.plus", 3);
    config.getConfig().options().pathSeparator('.');

    assertThatThrownBy(config::save)
        .isInstanceOf(IOException.class)
        .hasMessageContaining("separator");
    assertThat(Files.readString(file)).isEqualTo(original);
    config.getConfig().options().pathSeparator('/');
    assertThat(config.getConfig().get("vip.plus")).isEqualTo(3);
    config.save();
    assertThat(Files.readString(file)).isEqualTo("vip.plus: 3\n");
  }

  @Test
  void migrate_rejectsNestedLiteralKeysThatWouldBecomePathsInTheDestination() throws Exception {
    final String source = "ranks:\n  vip.plus: 2\n  vip: 1\n";
    final Path ranks = Files.writeString(dir.resolve("ranks.yml"), source);
    final var imported = YamlConfig.builder(ranks).pathSeparator('/').load().getConfig();
    final String original = "name: Lobby\n";
    final Path file = settings(original);
    final var builder =
        YamlConfig.builder(file).version(1).migrate(0, m -> m.add("imported", imported));

    assertThatThrownBy(builder::load)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContaining("separator");
    assertThat(Files.readString(file)).isEqualTo(original);
    assertThat(Files.readString(ranks)).isEqualTo(source);

    final var config = builder.pathSeparator('/').load();
    config.reload();
    assertThat(config.getConfig().get("imported/ranks/vip.plus")).isEqualTo(2);
    assertThat(config.getConfig().get("imported/ranks/vip")).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void migrate_checksLiteralSectionKeysInNestedMaps(final boolean wrapInSection) throws Exception {
    final Path ranks = Files.writeString(dir.resolve("ranks.yml"), "ranks:\n  vip.plus: 2\n");
    final var imported = YamlConfig.builder(ranks).pathSeparator('/').load().getConfig();
    final var nested = Map.of("imported", imported);
    final var wrapper = new YamlConfiguration();
    wrapper.set("inner", nested);
    final String original = "name: Lobby\n";
    final Path file = settings(original);
    final var builder =
        YamlConfig.builder(file)
            .version(1)
            .migrate(0, m -> m.add("outer", wrapInSection ? wrapper : Map.of("inner", nested)));

    assertThatThrownBy(builder::load)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContaining("separator");
    assertThat(Files.readString(file)).isEqualTo(original);

    final var config = builder.pathSeparator('/').load();
    config.reload();
    assertThat(config.getConfig().get("outer/inner/imported/ranks/vip.plus")).isEqualTo(2);
  }

  @Test
  void migrate_keepsDotPathsInPlainMapsAndLiteralKeysInLists() throws Exception {
    final var entry = new YamlConfiguration();
    entry.options().pathSeparator('/');
    entry.set("vip.plus", 2);
    final var config =
        YamlConfig.builder(settings("name: Lobby\n"))
            .version(1)
            .migrate(0, m -> m.add("data", Map.of("ranks.vip", 1, "entries", List.of(entry))))
            .load();

    config.reload();
    assertThat(config.getConfig().getConfigurationSection("data.ranks").get("vip")).isEqualTo(1);
    assertThat(config.getConfig().get("data.entries")).isEqualTo(List.of(Map.of("vip.plus", 2)));
  }

  @Test
  void customSeparator_appliesToImportedDefaultsAndMigrationMaps() throws Exception {
    final Path file = settings("ranks: {}\n");
    final Path defaults =
        Files.writeString(dir.resolve("defaults.yml"), "ranks: {vip: 1, vip.plus: 2}\n");
    final var config =
        YamlConfig.builder(file)
            .pathSeparator('/')
            .defaults(defaults)
            .version(2)
            .migrate(
                0,
                m -> {
                  m.addMissingDefaults();
                  m.add("reasons", Map.of("Event", 3, "Event.reward", 4));
                })
            .migrate(1, m -> m.transform("reasons/Event.reward", Integer.class, n -> n + 1))
            .load();

    config.reload();
    assertThat(config.getConfig().get("ranks/vip.plus")).isEqualTo(2);
    assertThat(config.getConfig().get("reasons/Event.reward")).isEqualTo(5);
  }

  @Test
  void load_upgradesUnversionedFileInOrderAndBacksUpOriginalOnce() throws Exception {
    final String original =
        "# Chat settings\r\nchat:\r\n  delay: 3  # spam protection\r\n  enabled: false\r\n";
    final Path file = settings(original);

    final YamlConfig config =
        YamlConfig.builder(file)
            .version(2)
            .migrate(1, m -> m.transform("chat.ticks", Integer.class, seconds -> seconds * 20))
            .migrate(
                0,
                m -> {
                  m.rename("chat.delay", "chat.ticks");
                  m.add("chat.enabled", true);
                  m.add("chat.channel", "local");
                })
            .validate(v -> {
              v.requireInt("chat.ticks", 1, 60);
              v.require("chat.enabled", Boolean.class);
              v.requireOneOf("chat.channel", "local", "global");
            })
            .load();

    assertThat(config.getConfig().get("chat.ticks")).isEqualTo(60);
    config.reload();
    final var saved = new YamlConfig(file).getConfig();
    assertThat(saved.get("config-version")).isEqualTo(2);
    assertThat(saved.contains("chat.delay")).isFalse();
    assertThat(saved.get("chat.ticks")).isEqualTo(60);
    assertThat(saved.getInlineComments("chat.ticks")).contains("spam protection");
    assertThat(saved.get("chat.enabled")).isEqualTo(false);
    assertThat(saved.get("chat.channel")).isEqualTo("local");
    try (var backups = Files.newDirectoryStream(dir, "settings.yml.*.bak")) {
      final var files = backups.iterator();
      assertThat(Files.readString(files.next())).isEqualTo(original);
      assertThat(files.hasNext()).isFalse();
    }
  }

  @Test
  void rename_movesNestedValuesAndTheirCommentsAcrossSections() throws Exception {
    final Path file =
        settings(
            """
            config-version: 1
            # Chat controls
            chat:
              filters:
                # Blocked words
                words: [spam, ads]
                limit: 3 # strikes
            features:
              logging: true
            """);

    YamlConfig.builder(file).version(2).migrate(1, m -> m.rename("chat", "features.chat")).load();

    final var saved = new YamlConfig(file).getConfig();
    assertThat(saved.contains("chat")).isFalse();
    assertThat(saved.get("features.logging")).isEqualTo(true);
    assertThat(saved.getComments("features.chat")).contains("Chat controls");
    assertThat(saved.getStringList("features.chat.filters.words")).containsExactly("spam", "ads");
    assertThat(saved.getComments("features.chat.filters.words")).contains("Blocked words");
    assertThat(saved.getInlineComments("features.chat.filters.limit")).contains("strikes");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void migrate_canEditMapChildrenWithOrWithoutAnIntermediateLoad(final boolean sequential)
      throws Exception {
    final Path file = settings("old-timeout: 7\n");
    final var builder =
        YamlConfig.builder(file)
            .migrate(
                0,
                m -> {
                  m.transform("old-timeout", Integer.class, value -> Map.of("seconds", value));
                  m.add("network", Map.of("retries", 3));
                });
    if (sequential) {
      builder.version(1).load();
    }

    builder
        .version(2)
        .migrate(
            1,
            m -> {
              m.transform("old-timeout.seconds", Integer.class, seconds -> seconds * 20);
              m.rename("old-timeout.seconds", "network.timeout-ticks");
              m.remove("old-timeout");
              m.rename("network.retries", "network.attempts");
            })
        .load();

    final var saved = new YamlConfig(file).getConfig();
    assertThat(saved.get("network.timeout-ticks")).isEqualTo(140);
    assertThat(saved.get("network.attempts")).isEqualTo(3);
    assertThat(saved.getConfigurationSection("network").getKeys(false))
        .containsExactly("attempts", "timeout-ticks");
    assertThat(saved.contains("old-timeout")).isFalse();
  }

  @Test
  void migrate_ignoresMissingSources() throws Exception {
    final Path file = settings("name: Lobby\n");
    final YamlConfig config =
        YamlConfig.builder(file)
            .version(1)
            .migrate(
                0,
                m -> {
                  m.rename("missing.name", "name");
                  m.remove("missing.enabled");
                  m.transform("missing.count", Integer.class, value -> value + 1);
                })
            .load();

    assertThat(config.getConfig().getKeys(true))
        .containsExactlyInAnyOrder("name", "config-version");
    assertThat(config.getConfig().get("name")).isEqualTo("Lobby");
  }

  @Test
  void reload_renameCollisionRollsBackEarlierStepsAndPreservesUnsavedEdits() throws Exception {
    final Path file = settings("config-version: 2\nname: Lobby\n");
    final YamlConfig config =
        YamlConfig.builder(file)
            .version(2)
            .migrate(0, m -> m.rename("title", "display"))
            .migrate(1, m -> m.rename("display", "name"))
            .load();
    final var live = config.getConfig();
    live.set("name", "Unsaved");
    live.setComments("name", List.of("Local edit"));
    final String before = live.saveToString();
    final String conflicting = "title: New\nname: Taken\n";
    Files.writeString(file, conflicting);

    assertThatThrownBy(config::reload).isInstanceOf(InvalidConfigurationException.class);
    assertThat(Files.readString(file)).isEqualTo(conflicting);
    assertThat(config.getConfig()).isSameAs(live);
    assertThat(live.saveToString()).isEqualTo(before);
  }

  @ParameterizedTest
  @ValueSource(strings = {"-1", "1.5", "'1'", "private-token", "3"})
  void load_rejectsInvalidOrFutureVersionWithoutWriting(final String version) throws Exception {
    final String original = "config-version: " + version + "\n";
    final Path file = settings(original);
    final var builder =
        YamlConfig.builder(file)
            .version(2)
            .migrate(0, m -> m.add("enabled", true))
            .migrate(1, m -> m.add("limit", 10));

    assertThatThrownBy(builder::load)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageNotContaining("private-token");
    assertThat(Files.readString(file)).isEqualTo(original);
  }

  @Test
  void load_rejectsGapInMigrationChain() throws Exception {
    final String original = "name: Lobby\n";
    final Path file = settings(original);
    final var builder = YamlConfig.builder(file).version(2).migrate(0, m -> m.add("limit", 10));

    assertThatThrownBy(builder::load).isInstanceOf(InvalidConfigurationException.class);
    assertThat(Files.readString(file)).isEqualTo(original);
  }

  @Test
  void reload_validatesMigratedValuesBeforeReplacingDiskOrMemory() throws Exception {
    final Path file = settings("config-version: 1\nlimit: 1\n");
    final YamlConfig config =
        YamlConfig.builder(file)
            .version(1)
            .migrate(0, m -> m.transform("limit", Integer.class, limit -> limit * 2))
            .validate(v -> v.requireInt("limit", 1, 10))
            .load();
    config.getConfig().set("limit", 7);
    final String older = "limit: 6\n";
    Files.writeString(file, older);

    assertThatThrownBy(config::reload)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContaining("limit");
    assertThat(Files.readString(file)).isEqualTo(older);
    assertThat(config.getConfig().get("limit")).isEqualTo(7);
  }

  @Test
  void save_validatesTheTypeThatWouldBeReadBackFromDisk() throws Exception {
    final String original = "seed: 3000000000\n";
    final Path file = settings(original);
    final YamlConfig config =
        YamlConfig.builder(file).validate(v -> v.require("seed", Long.class)).load();

    // Bukkit reads small YAML integers back as Integer, even when set as Long.
    config.getConfig().set("seed", 42L);
    assertThatThrownBy(config::save).isInstanceOf(IOException.class).hasMessageContaining("seed");
    assertThat(Files.readString(file)).isEqualTo(original);
    assertThat(config.getConfig().get("seed")).isEqualTo(42L);
  }

  @Test
  void load_requiresExplicitDefaultsToCreateStandaloneFile() throws Exception {
    final Path file = dir.resolve("server.yaml");
    assertThatThrownBy(() -> new YamlConfig(file)).isInstanceOf(IOException.class);
    assertThat(file).doesNotExist();

    final String original = "# Server\n\nname: 'Lobby'  # display name\n";
    final Path defaults = Files.writeString(dir.resolve("defaults.yml"), original);
    final YamlConfig config = YamlConfig.builder(file).defaults(defaults).load();
    assertThat(config.getFile().toPath()).isEqualTo(file);
    assertThat(Files.readString(file)).isEqualTo(original);
  }

  @Test
  void load_doesNotMergeDefaultsOrRewriteCurrentFile() throws Exception {
    final String original = "config-version: 1\nname: 'Edited'\n";
    final Path file = settings(original);
    final Path defaults = Files.writeString(dir.resolve("defaults.yml"), "limit: 10\n");
    Files.setLastModifiedTime(file, FileTime.fromMillis(0));
    final FileTime modified = Files.getLastModifiedTime(file);

    final YamlConfig config = YamlConfig.builder(file).defaults(defaults).version(1).load();
    config.reload();

    assertThat(config.getConfig().contains("limit")).isFalse();
    assertThat(Files.readString(file)).isEqualTo(original);
    assertThat(Files.getLastModifiedTime(file)).isEqualTo(modified);
  }

  @Test
  void addMissingDefaults_fillsNestedGapsAndKeepsUserValuesAndComments() throws Exception {
    final Path file = settings("server:\n  # Operator choice\n  port: 25566 # custom\n");
    final Path defaults =
        Files.writeString(
            dir.resolve("defaults.yml"),
            """
            config-version: 1
            server:
              port: 25565
              # Maximum players
              limit: 20 # slots
            """);

    YamlConfig.builder(file)
        .defaults(defaults)
        .version(1)
        .migrate(0, YamlMigration::addMissingDefaults)
        .load();

    final var saved = new YamlConfig(file).getConfig();
    assertThat(saved.get("server.port")).isEqualTo(25566);
    assertThat(saved.getComments("server.port")).contains("Operator choice");
    assertThat(saved.getInlineComments("server.port")).contains("custom");
    assertThat(saved.get("server.limit")).isEqualTo(20);
    assertThat(saved.getComments("server.limit")).contains("Maximum players");
    assertThat(saved.getInlineComments("server.limit")).contains("slots");
  }

  private Path settings(final String contents) throws IOException {
    return Files.writeString(dir.resolve("settings.yml"), contents);
  }
}
