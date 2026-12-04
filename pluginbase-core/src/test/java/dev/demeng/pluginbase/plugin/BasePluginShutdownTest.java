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
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class BasePluginShutdownTest {

  private TestPlugin plugin;
  private AtomicInteger resourceCloses;
  private Task boundTask;
  private ScheduledFuture<?> unboundRepeatingTask;

  @BeforeEach
  void setUp() {
    plugin = TestPlugin.create();
    plugin.onLoad();

    resourceCloses = new AtomicInteger();
    plugin.bind(resourceCloses::incrementAndGet);
    boundTask = Schedulers.async().runRepeating(task -> {}, 1, TimeUnit.HOURS, 1, TimeUnit.HOURS);
    plugin.bind(boundTask);
    unboundRepeatingTask =
        BaseExecutors.asyncBase().scheduleAtFixedRate(() -> {}, 1, 1, TimeUnit.HOURS);
  }

  @AfterEach
  void tearDown() {
    boundTask.stop();
    unboundRepeatingTask.cancel(false);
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
    assertThat(resourceCloses).hasValue(1);
    assertThat(boundTask.isClosed()).isTrue();
    assertThat(unboundRepeatingTask.isCancelled()).isTrue();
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
