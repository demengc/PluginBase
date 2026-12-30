package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlugin;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.List;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class YamlConfigTest {

  @Test
  void create_copiesBundledDefaultIntoDataFolder(final TestPlugin plugin) throws Exception {
    final YamlConfig config = new YamlConfig("settings");

    assertThat(config.getFile()).isEqualTo(new File(plugin.getDataFolder(), "settings.yml"));
    assertThat(config.getFile()).exists();
    assertThat(config.getConfig().getString("greeting")).isEqualTo("&aHello");
  }

  @Test
  void create_keepsExistingFileInsteadOfOverwritingIt(final TestPlugin plugin) throws Exception {
    final File file = new File(plugin.getDataFolder(), "settings.yml");
    file.getParentFile().mkdirs();
    Files.writeString(file.toPath(), "config-version: 1\ngreeting: Edited\n");

    final YamlConfig config = new YamlConfig("settings.yml");

    assertThat(config.getConfig().getString("greeting")).isEqualTo("Edited");
    assertThat(config.isOutdated(2)).isTrue();
    assertThat(config.isOutdated(1)).isFalse();
  }

  @Test
  void reload_keepsLiveValuesWhenASerializedObjectCannotBeRead() throws Exception {
    final YamlConfig config = new YamlConfig("settings");
    final FileConfiguration live = config.getConfig();
    live.set("greeting", "Unsaved");
    live.options().setHeader(List.of("Settings")).setFooter(List.of("End"));
    final String before = live.saveToString();
    Files.writeString(config.getFile().toPath(), "greeting: Partial\nitem: {==: UnknownItem}\n");

    assertThatThrownBy(config::reload).isInstanceOf(InvalidConfigurationException.class);
    assertThat(live.saveToString()).isEqualTo(before);

    Files.writeString(config.getFile().toPath(), "greeting: Fixed\n");
    config.reload();
    assertThat(live.getString("greeting")).isEqualTo("Fixed");
    assertThat(live.contains("config-version")).isFalse();
  }

  @Test
  void loadAsync_resolvesBundledDefaultsBeforeLeavingTheCaller(final TestPlugin plugin)
      throws Exception {
    final var pending = new ArrayDeque<Runnable>();
    final var future =
        YamlConfig.builder("settings")
            .version(2)
            .migrate(1, YamlMigration::addMissingDefaults)
            .loadAsync(pending::add);
    BaseManager.setPlugin(null);
    try {
      pending.remove().run();
      final var config = future.join();
      assertThat(config.getConfig().getString("greeting")).isEqualTo("&aHello");
      Files.writeString(config.getFile().toPath(), "config-version: 1\ncustom: true\n");
      config.reloadAsync(Runnable::run).join();
      assertThat(config.getConfig().getString("greeting")).isEqualTo("&aHello");
      assertThat(config.getConfig().getBoolean("custom")).isTrue();
    } finally {
      BaseManager.setPlugin(plugin);
    }
  }

  @Test
  void saveAndReload_roundTripThroughDisk() throws Exception {
    final YamlConfig config = new YamlConfig("settings");

    config.getConfig().set("greeting", "Saved");
    config.save();
    assertThat(YamlConfiguration.loadConfiguration(config.getFile()).getString("greeting"))
        .isEqualTo("Saved");

    Files.writeString(config.getFile().toPath(), "greeting: FromDisk\n");
    config.reload();
    assertThat(config.getConfig().getString("greeting")).isEqualTo("FromDisk");
  }
}
