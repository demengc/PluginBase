package dev.demeng.pluginbase.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.Events;
import dev.demeng.pluginbase.Schedulers;
import dev.demeng.pluginbase.Services;
import dev.demeng.pluginbase.command.BaseFailureHandler;
import dev.demeng.pluginbase.event.SingleSubscription;
import dev.demeng.pluginbase.exceptions.BaseException;
import dev.demeng.pluginbase.promise.Promise;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlugin;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import revxrsal.commands.bukkit.BukkitLampConfig;
import revxrsal.commands.bukkit.actor.BukkitCommandActor;

@PluginBaseTest
class BasePluginTest {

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
  void cancelOnDisable_cancelsTheQueuedStageBeforeClosingResources(
      final TestServerMock server, final TestPlugin plugin) {
    final var queue = new ArrayList<Runnable>();
    final var activations = new AtomicInteger();
    final var activation = CompletableFuture.supplyAsync(activations::incrementAndGet, queue::add);
    final var completed = plugin.cancelOnDisable(CompletableFuture.completedFuture("done"));
    final var cancellations = new ArrayList<Boolean>();
    plugin.bind(() -> cancellations.add(activation.isCancelled()));

    assertThat(plugin.cancelOnDisable(activation)).isSameAs(activation).isNotDone();
    server.getPluginManager().disablePlugin(plugin);
    queue.forEach(Runnable::run);

    assertThat(cancellations).containsExactly(true);
    assertThat(activations).hasValue(0);
    assertThat(completed).isCompletedWithValue("done");
    assertThat(plugin.cancelOnDisable(new CompletableFuture<>())).isCancelled();
  }

  @Test
  void createCommandHandler_customBukkitConfigurationKeepsTheFailureHandler(
      final TestPlugin plugin) {
    final var config =
        BukkitLampConfig.<BukkitCommandActor>builder(plugin).disableBrigadier().build();
    final var lamp = plugin.createCommandHandler(config).build();

    assertThat(lamp.dispatcherSettings().failureHandler())
        .isSameAs(BaseFailureHandler.baseFailureHandler());
  }

  @Test
  void load_failureReleasesResourcesAndKeepsPluginDisabled(
      final TestServerMock server, final TestPlugin plugin) {
    server.getPluginManager().disablePlugin(plugin);
    final Greeter fallback = () -> "fallback";
    Services.provide(
        Greeter.class, fallback, MockBukkit.createMockPlugin("Other"), ServicePriority.Low);
    final var description =
        new PluginDescriptionFile("Broken", "1.0.0", FailingLoadPlugin.class.getName());

    assertThatThrownBy(() -> MockBukkit.loadWith(FailingLoadPlugin.class, description))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("load failed");

    final var failed = (FailingLoadPlugin) server.getPluginManager().getPlugin("Broken");
    assertThat(Services.load(Greeter.class)).isSameAs(fallback);
    assertThat(server.getServicesManager().getRegistrations(failed)).isEmpty();
    assertThat(failed.getDependencyContainer().isClosed()).isTrue();
    assertThat(failed.pending.isCancelled()).isTrue();
    assertThat(failed.future).isCancelled();
    assertThat(BaseExecutors.asyncBase().isShutdown()).isTrue();
    assertThatThrownBy(BaseManager::getPlugin).isInstanceOf(BaseException.class);

    assertThatThrownBy(() -> server.getPluginManager().enablePlugin(failed))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Cannot enable a plugin that failed to load");
    assertThat(failed.isEnabled()).isFalse();
    assertThat(failed.closes).isEqualTo(1);
    assertThat(failed.disableCalls).isZero();
  }

  @Test
  void enable_preservesStartupFailureWhenDisableAlsoThrows(
      final TestServerMock server, final TestPlugin plugin) {
    final FailingEnablePlugin failed = loadFailingEnablePlugin(server, plugin);
    failed.disableFailure = new IllegalStateException("disable failed");

    assertThatThrownBy(() -> server.getPluginManager().enablePlugin(failed))
        .isSameAs(failed.enableFailure);

    // MockBukkit propagates disable failures that Spigot and Paper normally log.
    assertThat(failed.enableFailure.getSuppressed()).containsExactly(failed.disableFailure);
    assertThat(failed.isEnabled()).isFalse();
    assertThat(failed.getDependencyContainer().isClosed()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void enable_failureDisablesOnceEvenIfPluginAlreadyDisabledItself(
      final boolean selfDisable, final TestServerMock server, final TestPlugin plugin) {
    final FailingEnablePlugin failed = loadFailingEnablePlugin(server, plugin);
    failed.selfDisable = selfDisable;

    assertThatThrownBy(() -> server.getPluginManager().enablePlugin(failed))
        .isSameAs(failed.enableFailure);

    assertThat(failed.isEnabled()).isFalse();
    assertThat(failed.disableCalls).isEqualTo(1);
    assertThat(failed.closes).isEqualTo(1);
    assertThat(failed.getDependencyContainer().isClosed()).isTrue();
    assertThat(server.getServicesManager().getRegistrations(failed)).isEmpty();
    assertThat(BaseExecutors.asyncBase().isShutdown()).isTrue();
    assertThatThrownBy(BaseManager::getPlugin).isInstanceOf(BaseException.class);
  }

  private static FailingEnablePlugin loadFailingEnablePlugin(
      final TestServerMock server, final TestPlugin plugin) {
    server.getPluginManager().disablePlugin(plugin);
    final var description =
        new PluginDescriptionFile("Broken", "1.0.0", FailingEnablePlugin.class.getName());
    return (FailingEnablePlugin)
        server.getPluginManager().loadPlugin(FailingEnablePlugin.class, description, new Object[0]);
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

  public static class FailingLoadPlugin extends BasePlugin {

    private Promise<Integer> pending;
    private final CompletableFuture<Void> future = cancelOnDisable(new CompletableFuture<>());
    private int closes;
    private int disableCalls;

    @Override
    protected void load() {
      bind(() -> closes++);
      provideService(Greeter.class, () -> "broken");
      pending = Promise.supplyingDelayedAsync(() -> 1, 1, TimeUnit.HOURS);
      assertThat(future).isNotDone();
      throw new IllegalStateException("load failed");
    }

    @Override
    protected void disable() {
      disableCalls++;
    }
  }

  public static class FailingEnablePlugin extends BasePlugin {

    private final RuntimeException enableFailure = new IllegalStateException("enable failed");
    private RuntimeException disableFailure;
    private boolean selfDisable;
    private int closes;
    private int disableCalls;

    @Override
    protected void enable() {
      bind(() -> closes++);
      getServer()
          .getServicesManager()
          .register(Greeter.class, () -> "hello", this, ServicePriority.Normal);
      if (selfDisable) {
        getServer().getPluginManager().disablePlugin(this);
      }
      throw enableFailure;
    }

    @Override
    protected void disable() {
      disableCalls++;
      if (disableFailure != null) {
        throw disableFailure;
      }
    }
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
