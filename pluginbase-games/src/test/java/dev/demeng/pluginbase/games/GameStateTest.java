package dev.demeng.pluginbase.games;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.exceptions.PluginErrorException;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.terminable.composite.CompositeClosingException;
import dev.demeng.pluginbase.terminable.composite.CompositeTerminable;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class GameStateTest {

  private MockedStatic<Common> common;

  @BeforeEach
  void mockErrorReporting() {
    final JavaPlugin plugin = mock(JavaPlugin.class);
    when(plugin.getDescription()).thenReturn(new PluginDescriptionFile("Test", "1.0", "Test"));
    BaseManager.setPlugin(plugin);
    common = mockStatic(Common.class);
  }

  @AfterEach
  void closeMocks() {
    common.close();
    BaseManager.setPlugin(null);
  }

  @Test
  void start_whenOnStartThrows_closesRegistryOnceAndEndsState() {
    final RuntimeException failure = new IllegalStateException("boom");
    final FailingState state = new FailingState(failure);
    final AtomicInteger closes = new AtomicInteger();
    state.bind(closes::incrementAndGet);

    assertThatThrownBy(state::start).isInstanceOf(PluginErrorException.class);
    common.verify(
        () -> Common.error(same(failure), anyString(), anyBoolean(), any(CommandSender[].class)));

    state.end();
    state.start();

    assertThat(closes).hasValue(1);
    assertThat(state.isEnded()).isTrue();
    assertThat(state.startCalls).isEqualTo(1);
    assertThat(state.endCalls).isZero();
  }

  @Test
  void start_whenOnStartThrowsAndRegistryCloseFails_attachesCloseFailureAsSuppressed() {
    final RuntimeException failure = new IllegalStateException("boom");
    final Exception closeFailure = new Exception("close failed");
    final FailingState state = new FailingState(failure);
    state.bind(() -> {
      throw closeFailure;
    });

    assertThatThrownBy(state::start).isInstanceOf(PluginErrorException.class);
    common.verify(
        () -> Common.error(same(failure), anyString(), anyBoolean(), any(CommandSender[].class)));

    assertThat(failure.getSuppressed())
        .singleElement()
        .isInstanceOfSatisfying(
            CompositeClosingException.class,
            ex -> assertThat(ex.getCauses()).singleElement().isSameAs(closeFailure));
  }

  @Test
  void close_whenBoundToClosedParent_endsStateOnce() throws Exception {
    final CountingState state = new CountingState();
    final AtomicInteger closes = new AtomicInteger();
    state.bind(closes::incrementAndGet);
    final CompositeTerminable parent = CompositeTerminable.create();
    parent.bind(state);

    state.start();
    parent.close();
    state.close();

    assertThat(state.isEnded()).isTrue();
    assertThat(state.isClosed()).isTrue();
    assertThat(state.endCalls).isEqualTo(1);
    assertThat(closes).hasValue(1);
  }

  @Test
  void close_whenNeverStarted_doesNothing() {
    final CountingState state = new CountingState();

    state.close();

    assertThat(state.isEnded()).isFalse();
    assertThat(state.endCalls).isZero();
  }

  private static final class CountingState extends GameState {

    private int endCalls;

    @Override
    protected void onStart() {}

    @Override
    protected void onUpdate() {}

    @Override
    protected void onEnd() {
      endCalls++;
    }

    @Override
    protected long getDuration() {
      return 0;
    }
  }

  private static final class FailingState extends GameState {

    private final RuntimeException failure;
    private int startCalls;
    private int endCalls;

    private FailingState(final RuntimeException failure) {
      this.failure = failure;
    }

    @Override
    protected void onStart() {
      startCalls++;
      throw failure;
    }

    @Override
    protected void onUpdate() {}

    @Override
    protected void onEnd() {
      endCalls++;
    }

    @Override
    protected long getDuration() {
      return 0;
    }
  }
}
