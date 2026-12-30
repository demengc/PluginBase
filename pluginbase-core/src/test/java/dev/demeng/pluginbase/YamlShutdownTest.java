package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.promise.PendingPromises;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlugin;
import dev.demeng.pluginbase.testing.TestServerMock;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class YamlShutdownTest {

  @Test
  void disable_cancelsLoadAndReloadWaitingForTheServerThread(
      final TestServerMock server, final TestPlugin plugin) throws Exception {
    final var config = new YamlConfig("settings");
    final var load = YamlConfig.loadAsync("settings", Schedulers.sync());
    final var reload = config.reloadAsync(Runnable::run, Schedulers.sync());
    assertThat(load).isNotDone();
    assertThat(reload).isNotDone();

    server.getPluginManager().disablePlugin(plugin);

    assertThat(load).isCancelled();
    assertThat(reload).isCancelled();
  }

  @Test
  void cancelAll_skipsReloadEvenIfTheServerRunsTheQueuedTask(final TestServerMock server)
      throws Exception {
    final var config = new YamlConfig("settings");
    config.getConfig().set("greeting", "Unsaved");
    final var reload = config.reloadAsync(Runnable::run, Schedulers.sync());

    PendingPromises.cancelAll();
    server.getScheduler().performOneTick();

    assertThat(reload).isCancelled();
    assertThat(config.getConfig().getString("greeting")).isEqualTo("Unsaved");
  }
}
