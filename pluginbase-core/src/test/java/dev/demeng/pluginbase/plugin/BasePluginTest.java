package dev.demeng.pluginbase.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

import dev.demeng.pluginbase.Events;
import dev.demeng.pluginbase.Schedulers;
import dev.demeng.pluginbase.Services;
import dev.demeng.pluginbase.event.SingleSubscription;
import dev.demeng.pluginbase.exceptions.BaseException;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlugin;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import revxrsal.commands.bukkit.util.BukkitVersion;

@PluginBaseTest
class BasePluginTest {

  @Test
  void createCommandHandler_on26_4_buildsWithoutNativeBrigadierArguments(final TestPlugin plugin) {
    try (var version = mockStatic(BukkitVersion.class, CALLS_REAL_METHODS)) {
      version.when(() -> BukkitVersion.supports(26, 4)).thenReturn(true);
      assertThat(plugin.createCommandHandler().build()).isNotNull();
    }
  }

  @Test
  void enable_exposesPluginThroughBaseManager(final TestPlugin plugin) {
    assertThat(BaseManager.getPlugin()).isSameAs(plugin);
    assertThat(plugin.getTranslator()).isSameAs(BaseManager.getTranslator());
  }

  @Test
  void isPaper_isTrueOnPaperServer(final TestPlugin plugin) {
    assertThat(plugin.isPaper()).isTrue();
  }

  @Test
  void detectPaper_isFalseWithoutPaperBuildInfo() {
    assertThat(BasePlugin.detectPaper(name -> null)).isFalse();
    assertThat(
            BasePlugin.detectPaper(name -> name.equals("java.lang.String") ? String.class : null))
        .isFalse();
  }

  @Test
  void disable_closesBoundResourcesAndSubscriptionsThenUnsetsPlugin(
      final TestServerMock server, final TestPlugin plugin) {
    final AtomicInteger closes = new AtomicInteger();
    plugin.bind(closes::incrementAndGet);
    final SingleSubscription<PlayerJoinEvent> subscription =
        Events.subscribe(PlayerJoinEvent.class).handler(event -> {});
    subscription.bindWith(plugin);

    server.getPluginManager().disablePlugin(plugin);

    assertThat(closes).hasValue(1);
    assertThat(subscription.isActive()).isFalse();
    assertThatThrownBy(BaseManager::getPlugin).isInstanceOf(BaseException.class);
  }

  @Test
  void load_afterAnotherPluginWasDisabled_canRunAsyncTasksAgain(
      final TestServerMock server, final TestPlugin plugin) {
    server.getPluginManager().disablePlugin(plugin);
    assertThat(BaseExecutors.asyncBase().isShutdown()).isTrue();

    MockBukkit.loadWith(
        TestPlugin.class,
        new PluginDescriptionFile("Reloaded", "1.0.0", TestPlugin.class.getName()));

    assertThat(Schedulers.async().supply(() -> "ran").join()).isEqualTo("ran");
  }

  @Test
  void registerListener_receivesEvents(final TestServerMock server, final TestPlugin plugin) {
    final JoinListener listener = plugin.registerListener(new JoinListener());

    server.addPlayer("Steve");

    assertThat(listener.joined).containsExactly("Steve");
  }

  @Test
  void provideService_registersWithServicesManager(final TestPlugin plugin) {
    final Greeter low = () -> "low";
    final Greeter high = () -> "high";

    plugin.provideService(Greeter.class, low, ServicePriority.Low);
    plugin.provideService(Greeter.class, high, ServicePriority.High);

    assertThat(plugin.getService(Greeter.class)).isSameAs(high);
    assertThat(Services.get(Runnable.class)).isEmpty();
    assertThatThrownBy(() -> Services.load(Runnable.class))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void isPluginPresent_checksPluginManager(final TestPlugin plugin) {
    MockBukkit.createMockPlugin("Vault");

    assertThat(plugin.isPluginPresent("Vault")).isTrue();
    assertThat(plugin.isPluginPresent("PlaceholderAPI")).isFalse();
  }

  interface Greeter {
    String greet();
  }

  static final class JoinListener implements Listener {

    private final List<String> joined = new ArrayList<>();

    @EventHandler
    void onJoin(final PlayerJoinEvent event) {
      joined.add(event.getPlayer().getName());
    }
  }
}
