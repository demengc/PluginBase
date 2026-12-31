package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class YamlFileTest {

  @TempDir Path directory;

  @Test
  void addDefault_usesTheCustomSeparatorForLiteralKeysAndNestedSections() throws Exception {
    final Path file = Files.writeString(directory.resolve("ranks.yml"), "ranks: {}\n");
    final var config = YamlConfig.builder(file).pathSeparator('/').load();
    final var live = config.getConfig();
    live.addDefault("ranks/vip", 1);
    live.getConfigurationSection("ranks").addDefault("vip.plus", 2);

    assertThat(live.get("ranks/vip")).isEqualTo(1);
    assertThat(live.get("ranks/vip.plus")).isEqualTo(2);
    live.options().copyDefaults(true);
    config.save();
    final var saved = YamlConfig.builder(file).pathSeparator('/').load().getConfig();
    assertThat(saved.get("ranks/vip")).isEqualTo(1);
    assertThat(saved.get("ranks/vip.plus")).isEqualTo(2);
  }

  @Test
  void standalone_reloadsOnWorkerWithoutAPluginAndKeepsTheLiveRoot() throws Exception {
    final Path file = Files.writeString(directory.resolve("world.yaml"), "old: true\n");
    try (var worker = Executors.newSingleThreadExecutor()) {
      final YamlConfig config = YamlConfig.loadAsync(file, worker).get(5, TimeUnit.SECONDS);
      final var live = config.getConfig();
      Files.writeString(file, "# World\n\nworld:\n  center:\n    x: 3 # blocks\n");
      config.reloadAsync(worker).get(5, TimeUnit.SECONDS);

      assertThat(config.getConfig()).isSameAs(live);
      assertThat(live.contains("old")).isFalse();
      final var center = live.getConfigurationSection("world.center");
      assertThat(center.getRoot()).isSameAs(live);
      assertThat(center.getParent()).isSameAs(live.getConfigurationSection("world"));
      assertThat(center.getInlineComments("x")).containsExactly("blocks");
      assertThat(live.options().getHeader()).containsExactly("World");
    }
  }

  @Test
  void reloadAsync_defersPublicationAndRejectsAStaleRead() throws Exception {
    final Path file = Files.writeString(directory.resolve("world.yml"), "name: Original\n");
    final YamlConfig config = new YamlConfig(file);
    final var pending = new ArrayDeque<Runnable>();
    Files.writeString(file, "name: Stale\n");
    final var first = config.reloadAsync(Runnable::run, pending::add);
    assertThat(config.getConfig().getString("name")).isEqualTo("Original");

    Files.writeString(file, "name: Latest\n");
    config.reload();
    pending.remove().run();
    assertThatThrownBy(first::join).cause().isInstanceOf(IOException.class);
    assertThat(config.getConfig().getString("name")).isEqualTo("Latest");
  }

  @Test
  void reloadAsync_rejectsMalformedUtf8WithoutLosingEdits() throws Exception {
    final Path file = Files.writeString(directory.resolve("messages.yml"), "key: original\n");
    final YamlConfig config = new YamlConfig(file);
    config.getConfig().set("key", "Unsaved");
    Files.write(file, new byte[] {'k', ':', ' ', (byte) 0xc3, 0x28});

    assertThatThrownBy(config.reloadAsync(Runnable::run)::join)
        .cause()
        .isInstanceOf(IOException.class)
        .hasMessageContainingAll("messages.yml", "UTF-8");
    assertThat(config.getConfig().getString("key")).isEqualTo("Unsaved");
    assertThatThrownBy(() -> new YamlConfig(file)).isInstanceOf(IOException.class);
  }

  @Test
  void reload_hidesParserInputAndHandlesRecursiveAliases() throws Exception {
    final Path file = Files.writeString(directory.resolve("private.yml"), "key: original\n");
    final YamlConfig config = new YamlConfig(file);
    for (final String invalid :
        List.of("password: [sensitive-token\n", "key: &loop {nested: *loop}\n")) {
      Files.writeString(file, invalid);
      assertThatThrownBy(config::reload)
          .isInstanceOf(InvalidConfigurationException.class)
          .hasMessageContaining("private.yml")
          .hasMessageNotContaining("sensitive-token")
          .hasNoCause();
      assertThat(config.getConfig().getString("key")).isEqualTo("original");
    }
  }

  @Test
  void save_rejectsCommentsThatCouldInjectSettings() throws Exception {
    final String original = "name: Lobby\n";
    final Path file = Files.writeString(directory.resolve("config.yml"), original);
    final YamlConfig config = new YamlConfig(file);
    config.getConfig().setInlineComments("name", List.of("Label\nextra: private-token"));

    assertThatThrownBy(config::save)
        .isInstanceOf(IOException.class)
        .hasMessageContaining("name")
        .hasMessageNotContaining("private-token");
    assertThat(Files.readString(file)).isEqualTo(original);
  }

  @Test
  void load_acceptsRepeatedReferencesToASmallAnchor() throws Exception {
    final StringBuilder text = new StringBuilder("stock: &stock {cost: 10}\n");
    for (int i = 1; i <= 60; i++) {
      text.append("item-").append(i).append(": *stock\n");
    }
    final Path file = Files.writeString(directory.resolve("shop.yml"), text);
    final var config = new YamlConfig(file);
    assertThat(config.getConfig().getInt("item-60.cost")).isEqualTo(10);
  }

  @Test
  void save_replacesTheFileInsteadOfTruncatingIt() throws Exception {
    final Path file = Files.writeString(directory.resolve("config.yml"), "key: original\n");
    final YamlConfig config = new YamlConfig(file);
    try (var original = Files.newInputStream(file)) {
      config.getConfig().set("key", "replacement");
      config.save();
      assertThat(original.readAllBytes())
          .isEqualTo("key: original\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
      assertThat(Files.readString(file)).isEqualTo("key: replacement\n");
    }
  }

  @Test
  void save_cleansUpTheTemporaryFileWhenReplacementFails() throws Exception {
    final Path file = Files.writeString(directory.resolve("config.yml"), "key: original\n");
    final YamlConfig config = new YamlConfig(file);
    config.getConfig().set("key", "replacement");
    Files.delete(file);
    Files.createDirectory(file);
    assertThatThrownBy(config::save).isInstanceOf(IOException.class);
    assertThat(file).isDirectory();
    try (var entries = Files.list(directory)) {
      assertThat(entries).containsExactly(file);
    }
  }
}
