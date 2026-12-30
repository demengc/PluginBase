package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class YamlIntegrityTest {

  @TempDir Path directory;

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void save_rejectsStaleContentsAfterFailedReload(final boolean edited) throws Exception {
    final Path file = Files.writeString(directory.resolve("settings.yml"), "config-version: 1\n");
    final YamlConfig config = YamlConfig.builder(file).version(1).load();
    final String newer = "config-version: 4\nname: Operator\n";
    Files.writeString(file, newer);
    assertThatThrownBy(config::reload).isInstanceOf(InvalidConfigurationException.class);

    if (edited) {
      config.getConfig().set("name", "Unsaved");
    }
    assertThatThrownBy(config::save).isInstanceOf(IOException.class);
    assertThat(Files.readString(file)).isEqualTo(newer);
    assertThat(config.getConfig().getString("name")).isEqualTo(edited ? "Unsaved" : null);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "config-version: null\n",
        "config-version: 99\n.config-version: 0\n",
        "db..host: old\ndb.host: new\n",
        "db.host: old\n<<: {db: {host: admin}}\n",
        "<<: {db: local}\ndb.port: 3306\n",
        "<<: [{db: {host: secret, host.name: admin}}]\n",
        "config-version: 99\nconfig-version: 0\n",
        "db: {user: operator}\ndb: {port: 3306}\n",
        "db: {port: 3306}\ndb.port: 5432\n",
        "db: local\ndb.port: 3306\n",
        "db.port: 3306\ndb: local\n"
      })
  void load_rejectsAmbiguousInputBeforeMigration(final String original) throws Exception {
    final Path file = Files.writeString(directory.resolve("settings.yml"), original);
    final var builder = YamlConfig.builder(file).version(1).migrate(0, m -> m.add("limit", 10));

    assertThatThrownBy(builder::load).isInstanceOf(InvalidConfigurationException.class);
    assertThat(Files.readString(file)).isEqualTo(original);
    try (var entries = Files.list(directory)) {
      assertThat(entries).containsExactly(file);
    }
  }

  @Test
  void load_reportsDuplicateLocationsWithoutDisclosingDynamicKeys() throws Exception {
    final Path file =
        Files.writeString(
            directory.resolve("settings.yml"),
            "owners:\n  private-token: first\n  private-token: second\n");
    assertThatThrownBy(() -> new YamlConfig(file))
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContainingAll("settings.yml", "duplicate", "line 3")
        .hasMessageNotContaining("private-token");
  }

  @Test
  void load_resolvesSerializedObjectsFromMergedMappings() throws Exception {
    final Path file =
        Files.writeString(
            directory.resolve("world.yml"),
            "lobby: {<<: {spawn: {==: Vector, x: 1.0, y: 2.0, z: 3.0}}}\n");
    assertThat(new YamlConfig(file).getConfig().getVector("lobby.spawn"))
        .isEqualTo(new Vector(1, 2, 3));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"items: [{==: Vector, x: 1.0, y: 2.0, z: 3.0}]", "entry: {<<: {==: UnknownType}}"})
  void rejectSerializedObjects_rejectsMappingsBeforeTypeLookupAndKeepsLiveConfig(final String yaml)
      throws Exception {
    final Path file = Files.writeString(directory.resolve("menus.yml"), "title: '=='");
    final YamlConfig config = YamlConfig.builder(file).rejectSerializedObjects().load();
    Files.writeString(file, yaml);

    assertThatThrownBy(config::reload)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContainingAll("menus.yml", "serialized Bukkit objects", "line 1");
    assertThat(config.getConfig().getString("title")).isEqualTo("==");
  }

  @Test
  void rejectSerializedObjects_blocksMigrationMapsBeforeTheNextStep() throws Exception {
    final Path file = Files.writeString(directory.resolve("menus.yml"), "title: Test");
    final var builder =
        YamlConfig.builder(file)
            .rejectSerializedObjects()
            .version(2)
            .migrate(0, m -> m.add("spawn", Map.of("==", "Vector", "x", 7.0, "y", 2.0, "z", 3.0)))
            .migrate(1, m -> m.remove("spawn"));

    assertThatThrownBy(builder::load)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContainingAll("spawn", "serialized object");
  }

  @Test
  void save_checksPersistedTypesEvenWhenSerializationIsUnchanged() throws Exception {
    final Path file = Files.writeString(directory.resolve("settings.yml"), "seed: 42\n");
    final var config =
        YamlConfig.builder(file).validate(y -> y.require("seed", Integer.class)).load();
    config.getConfig().set("seed", 43L);
    config.save();
    config.save();
    assertThat(Files.readString(file)).isEqualTo("seed: 43\n");
  }

  @Test
  void migration_missingDefaultsReportIoFailureWithoutReplacingOriginal() throws Exception {
    final Path file = Files.writeString(directory.resolve("settings.yml"), "original: true\n");
    final var builder =
        YamlConfig.builder(file)
            .defaults(directory.resolve("missing.yml"))
            .version(1)
            .migrate(0, YamlMigration::addMissingDefaults);
    assertThatThrownBy(builder::load)
        .isInstanceOf(IOException.class)
        .hasMessageContaining("missing.yml");
    assertThat(Files.readString(file)).isEqualTo("original: true\n");
  }

  @ParameterizedTest
  @ValueSource(strings = {"./settings.yml", "Settings.yml"})
  void save_concurrentWritersCannotBothReplaceTheSameSnapshot(final String alias) throws Exception {
    final Path file = Files.writeString(directory.resolve("settings.yml"), "winner: none\n");
    final Path other = directory.resolve(alias);
    assumeTrue(Files.exists(other) && Files.isSameFile(file, other));
    final var start = new CyclicBarrier(2);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      final var first = executor.submit(() -> trySave(file, start, "first"));
      final var second = executor.submit(() -> trySave(other, start, "second"));
      final boolean won = first.get(5, TimeUnit.SECONDS);
      assertThat(second.get(5, TimeUnit.SECONDS)).isNotEqualTo(won);
      assertThat(Files.readString(file)).isEqualTo(won ? "winner: first\n" : "winner: second\n");
    }
  }

  private static boolean trySave(final Path file, final CyclicBarrier start, final String name)
      throws Exception {
    final var config = new YamlConfig(file);
    config.getConfig().set("winner", name);
    start.await(5, TimeUnit.SECONDS);
    try {
      config.save();
      return true;
    } catch (final IOException ex) {
      assertThat(ex).hasMessageContaining("changed on disk");
      return false;
    }
  }

  @Test
  void migration_rejectsConflictingKeysWhenPromotingAListEntryToASection() throws Exception {
    final String original = "profiles: [{db: owner, db.port: 3306}]\n";
    final Path file = Files.writeString(directory.resolve("settings.yml"), original);
    final var builder =
        YamlConfig.builder(file)
            .version(1)
            .migrate(0, m -> m.transform("profiles", List.class, List::getFirst));
    assertThatThrownBy(builder::load)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContaining("profiles");
    assertThat(Files.readString(file)).isEqualTo(original);
  }

  @Test
  void migration_recognizesSerializedMapsBeforeTheNextStep() throws Exception {
    final Path file = Files.writeString(directory.resolve("world.yml"), "name: Lobby\n");
    final var config =
        YamlConfig.builder(file)
            .version(2)
            .migrate(0, m -> m.add("spawn", Map.of("==", "Vector", "x", 7.0, "y", 2.0, "z", 3.0)))
            .migrate(1, m -> m.transform("spawn", Vector.class, v -> v.multiply(2)))
            .load();
    assertThat(config.getConfig().getVector("spawn")).isEqualTo(new Vector(14, 4, 6));
  }

  @Test
  void migration_roundTripsRegisteredTypesAndUsesThePersistedRepresentation() throws Exception {
    final Path file =
        Files.writeString(
            directory.resolve("world.yml"), "spawn: {==: Vector, x: 1.0, y: 2.0, z: 3.0}\n");
    final var config =
        YamlConfig.builder(file)
            .version(1)
            .migrate(0, migration -> migration.add("limit", 10L))
            .validate(v -> v.require("limit", Integer.class))
            .load();

    assertThat(config.getConfig().get("limit")).isEqualTo(10);
    assertThat(config.getConfig().getVector("spawn")).isEqualTo(new Vector(1, 2, 3));
    config.getConfig().set("limit", 20);
    config.save();
    config.reload();
    assertThat(config.getConfig().getVector("spawn")).isEqualTo(new Vector(1, 2, 3));
  }

  @Test
  void reload_rejectsFailedDeserializationOfRegisteredType() throws Exception {
    final Path file = Files.writeString(directory.resolve("world.yml"), "name: Lobby\n");
    final YamlConfig config = new YamlConfig(file);
    config.getConfig().set("name", "Unsaved");
    final String invalid = "position: {==: Vector, x: private-token, y: 2.0, z: 3.0}\n";
    Files.writeString(file, invalid);

    assertThatThrownBy(config::reload)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContainingAll("world.yml", "deserialize", "line 1")
        .hasMessageNotContaining("private-token");
    assertThat(config.getConfig().getString("name")).isEqualTo("Unsaved");
    assertThat(Files.readString(file)).isEqualTo(invalid);
  }
}
