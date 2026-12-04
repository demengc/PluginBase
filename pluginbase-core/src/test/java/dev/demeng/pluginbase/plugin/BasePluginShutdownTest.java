package dev.demeng.pluginbase.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.withSettings;

import dev.demeng.pluginbase.Schedulers;
import dev.demeng.pluginbase.ServerProperties;
import dev.demeng.pluginbase.exceptions.BaseException;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import dev.demeng.pluginbase.scheduler.Task;
import dev.demeng.pluginbase.scheduler.threadlock.PendingServerThreadLocks;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class BasePluginShutdownTest {

  private TestPlugin plugin;
  private List<String> shutdownSteps;
  private Task boundTask;
  private MockedStatic<BaseExecutors> executors;
  private MockedStatic<PendingServerThreadLocks> locks;

  @BeforeEach
  void setUp() {
    plugin = TestPlugin.create();
    plugin.onLoad();

    shutdownSteps = new ArrayList<>();
    plugin.bind(() -> shutdownSteps.add("close resource"));
    boundTask = Schedulers.async().runRepeating(task -> {}, 1, TimeUnit.HOURS, 1, TimeUnit.HOURS);
    plugin.bind(boundTask);

    // The shared async executor cannot be restarted once it is shut down.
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
    BaseManager.setPlugin(null);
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

  /**
   * Instantiated through Mockito without running constructors, because {@code JavaPlugin} refuses
   * construction outside a plugin class loader. All methods call through to the real code.
   */
  static class TestPlugin extends BasePlugin {

    RuntimeException disableFailure;

    static TestPlugin create() {
      return mock(TestPlugin.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
    }

    @Override
    protected void disable() {
      if (disableFailure != null) {
        throw disableFailure;
      }
    }
  }
}
