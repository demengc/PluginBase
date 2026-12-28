package dev.demeng.pluginbase.games;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

import dev.demeng.pluginbase.exceptions.PluginErrorException;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import dev.demeng.pluginbase.terminable.composite.CompositeClosingException;
import dev.demeng.pluginbase.terminable.composite.CompositeTerminable;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class GameStateTest {

  @Test
  void lifecycle_startsOnceUpdatesUntilDurationThenEnds() {
    final TestState state = new TestState(60_000);

    state.update();
    state.start();
    state.start();
    state.update();
    state.end();
    state.update();
    state.end();

    assertThat(state.startCalls).isEqualTo(1);
    assertThat(state.updateCalls).isEqualTo(1);
    assertThat(state.endCalls).isEqualTo(1);
    assertThat(state.isEnded()).isTrue();
  }

  @Test
  void update_endsStateOnceDurationHasElapsed() {
    final TestState state = new TestState(0);
    final AtomicInteger closes = new AtomicInteger();
    state.bind(closes::incrementAndGet);

    state.start();
    state.update();

    assertThat(state.isEnded()).isTrue();
    assertThat(state.updateCalls).isZero();
    assertThat(state.endCalls).isEqualTo(1);
    assertThat(closes).hasValue(1);
  }

  @Test
  void start_whenCleanupSchedulingIsRejected_closesRegistryWithoutStartingState() {
    final TestState state = new TestState(60_000);
    final AtomicInteger closes = new AtomicInteger();
    state.bind(closes::incrementAndGet);
    final var executor = new ScheduledThreadPoolExecutor(1);
    executor.shutdown();

    try (var executors = mockStatic(BaseExecutors.class)) {
      executors.when(BaseExecutors::asyncBase).thenReturn(executor);
      assertThatThrownBy(state::start).isInstanceOf(RejectedExecutionException.class);
    }

    assertThat(state.isEnded()).isTrue();
    assertThat(closes).hasValue(1);
    assertThat(state.startCalls).isZero();
    assertThat(state.endCalls).isZero();
  }

  @Test
  void start_whenOnStartThrows_closesRegistryOnceAndEndsState(final TestServerMock server) {
    final RuntimeException failure = new IllegalStateException("boom");
    final TestState state = new TestState(60_000);
    state.startFailure = failure;
    final AtomicInteger closes = new AtomicInteger();
    state.bind(closes::incrementAndGet);

    assertThatThrownBy(state::start).isInstanceOf(PluginErrorException.class);
    assertThat(server.drainConsole()).contains("Description: Exception during state start.");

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
    final TestState state = new TestState(60_000);
    state.startFailure = failure;
    state.bind(() -> {
      throw closeFailure;
    });

    assertThatThrownBy(state::start).isInstanceOf(PluginErrorException.class);

    assertThat(failure.getSuppressed())
        .singleElement()
        .isInstanceOfSatisfying(
            CompositeClosingException.class,
            ex -> assertThat(ex.getCauses()).singleElement().isSameAs(closeFailure));
  }

  @Test
  void close_whenBoundToClosedParent_endsStateOnce() throws Exception {
    final TestState state = new TestState(60_000);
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
    final TestState state = new TestState(60_000);

    state.close();

    assertThat(state.isEnded()).isFalse();
    assertThat(state.endCalls).isZero();
  }

  static class TestState extends GameState {

    private final long duration;
    private RuntimeException startFailure;
    int startCalls;
    int updateCalls;
    int endCalls;

    TestState(final long duration) {
      this.duration = duration;
    }

    @Override
    protected void onStart() {
      startCalls++;
      if (startFailure != null) {
        throw startFailure;
      }
    }

    @Override
    protected void onUpdate() {
      updateCalls++;
    }

    @Override
    protected void onEnd() {
      endCalls++;
    }

    @Override
    protected long getDuration() {
      return duration;
    }
  }
}
