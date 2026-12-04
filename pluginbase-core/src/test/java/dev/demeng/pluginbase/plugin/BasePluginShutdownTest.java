package dev.demeng.pluginbase.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

import dev.demeng.pluginbase.Schedulers;
import dev.demeng.pluginbase.ServerProperties;
import dev.demeng.pluginbase.exceptions.BaseException;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import dev.demeng.pluginbase.scheduler.Task;
import dev.demeng.pluginbase.scheduler.threadlock.PendingServerThreadLocks;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

/**
 * Calls {@link BasePlugin#onDisable()} directly, because the plugin manager swallows anything it
 * throws. {@link ServerProperties#clearCache()} is the one teardown stage that can be made to fail.
 */
@PluginBaseTest(plugin = BasePluginShutdownTest.FailingPlugin.class)
class BasePluginShutdownTest {

  private FailingPlugin plugin;
  private List<String> shutdownSteps;
  private Task boundTask;
  private MockedStatic<BaseExecutors> executors;
  private MockedStatic<PendingServerThreadLocks> locks;

  @BeforeEach
  void setUp(final FailingPlugin plugin) {
    this.plugin = plugin;
    shutdownSteps = new ArrayList<>();
    plugin.bind(() -> shutdownSteps.add("close resource"));
    boundTask = Schedulers.async().runRepeating(task -> {}, 1, TimeUnit.HOURS, 1, TimeUnit.HOURS);
    plugin.bind(boundTask);

    executors = mockStatic(BaseExecutors.class);
    executors.when(BaseExecutors::shutdown).thenAnswer(inv -> shutdownSteps.add("stop executor"));
    executors
        .when(BaseExecutors::awaitTermination)
        .thenAnswer(inv -> shutdownSteps.add("await executor"));
    locks = mockStatic(PendingServerThreadLocks.class);
    locks
        .when(PendingServerThreadLocks::failAll)
        .thenAnswer(inv -> shutdownSteps.add("fail locks"));
  }

  @AfterEach
  void tearDown() {
    locks.close();
    executors.close();
    boundTask.stop();
  }

  @Test
  void onDisable_runsEveryTeardownStage_whenDisableThrows() {
    final RuntimeException disableFailure = new IllegalStateException("disable");
    plugin.disableFailure = disableFailure;

    try (MockedStatic<ServerProperties> properties = mockStatic(ServerProperties.class)) {
      assertThatThrownBy(plugin::onDisable).isSameAs(disableFailure);
      properties.verify(ServerProperties::clearCache);
    }

    assertThat(disableFailure.getSuppressed()).isEmpty();
    assertFrameworkTornDown();
  }

  @Test
  void onDisable_attachesTeardownFailureAsSuppressed_whenDisableThrows() {
    final RuntimeException disableFailure = new IllegalStateException("disable");
    final RuntimeException clearFailure = new IllegalStateException("clear cache");
    plugin.disableFailure = disableFailure;

    try (MockedStatic<ServerProperties> properties = mockStatic(ServerProperties.class)) {
      properties.when(ServerProperties::clearCache).thenThrow(clearFailure);
      assertThatThrownBy(plugin::onDisable).isSameAs(disableFailure);
    }

    assertThat(disableFailure.getSuppressed()).containsExactly(clearFailure);
    assertFrameworkTornDown();
  }

  @Test
  void onDisable_rethrowsTeardownFailure_afterRemainingStagesRun() {
    final RuntimeException clearFailure = new IllegalStateException("clear cache");

    try (MockedStatic<ServerProperties> properties = mockStatic(ServerProperties.class)) {
      properties.when(ServerProperties::clearCache).thenThrow(clearFailure);
      assertThatThrownBy(plugin::onDisable).isSameAs(clearFailure);
    }

    assertFrameworkTornDown();
  }

  private void assertFrameworkTornDown() {
    assertThat(shutdownSteps)
        .containsExactly("fail locks", "close resource", "stop executor", "await executor");
    assertThat(boundTask.isClosed()).isTrue();
    assertThatThrownBy(BaseManager::getPlugin).isInstanceOf(BaseException.class);
  }

  /** Throws from {@link #disable()} once, so the harness can still disable it afterwards. */
  public static class FailingPlugin extends BasePlugin {

    private RuntimeException disableFailure;

    @Override
    protected void disable() {
      final RuntimeException failure = disableFailure;
      disableFailure = null;
      if (failure != null) {
        throw failure;
      }
    }
  }
}
