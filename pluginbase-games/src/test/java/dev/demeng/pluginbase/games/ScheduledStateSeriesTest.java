package dev.demeng.pluginbase.games;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.Schedulers;
import dev.demeng.pluginbase.exceptions.PluginErrorException;
import dev.demeng.pluginbase.games.GameStateTest.TestState;
import dev.demeng.pluginbase.scheduler.Scheduler;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class ScheduledStateSeriesTest {

  @Test
  void start_withNoStates_endsAndClosesRegistry() {
    final ScheduledStateSeries series = new ScheduledStateSeries();
    final AtomicInteger closes = new AtomicInteger();
    series.bind(closes::incrementAndGet);

    series.start();

    assertThat(series.isEnded()).isTrue();
    assertThat(closes).hasValue(1);
  }

  @Test
  void start_whenFirstStateClosesSeries_doesNotScheduleUpdates() {
    final ScheduledStateSeries series = new ScheduledStateSeries();
    series.addNext(
        new TestState(60_000) {
          @Override
          protected void onStart() {
            series.close();
          }
        });

    series.start();

    assertThat(series.isEnded()).isTrue();
    assertThat(series.scheduledTask).isNull();
  }

  @Test
  void start_whenSchedulingUpdatesFails_endsFirstStateAndSuppressesEndFailure() {
    final TestState first =
        new TestState(60_000) {
          @Override
          protected void onEnd() {
            super.onEnd();
            throw new IllegalStateException("cleanup failed");
          }
        };
    final AtomicInteger closes = new AtomicInteger();
    first.bind(closes::incrementAndGet);
    final ScheduledStateSeries series = new ScheduledStateSeries(first);
    final Scheduler scheduler = mock(Scheduler.class);
    final RuntimeException failure = new IllegalStateException("scheduler unavailable");
    when(scheduler.runRepeating(any(Runnable.class), eq(0L), eq(1L))).thenThrow(failure);

    try (var schedulers = mockStatic(Schedulers.class, CALLS_REAL_METHODS)) {
      schedulers.when(Schedulers::sync).thenReturn(scheduler);
      assertThatThrownBy(series::start).isInstanceOf(PluginErrorException.class);
    }

    assertThat(series.isEnded()).isTrue();
    assertThat(first.endCalls).isOne();
    assertThat(closes).hasValue(1);
    assertThat(failure.getSuppressed()).singleElement().isInstanceOf(PluginErrorException.class);
  }

  @Test
  void tick_whenNextStateFailsToStart_stopsSeriesEvenIfStateIsNeverReady(
      final TestServerMock server) {
    final TestState failed =
        new TestState(60_000) {
          @Override
          protected void onStart() {
            throw new IllegalStateException("failed to start");
          }

          @Override
          protected boolean isReadyToEnd() {
            return false;
          }
        };
    final TestState last = new TestState(60_000);
    final ScheduledStateSeries series = new ScheduledStateSeries(new TestState(0), failed, last);
    final AtomicInteger closes = new AtomicInteger();
    series.bind(closes::incrementAndGet);

    series.start();
    server.getScheduler().performTicks(10);

    assertThat(failed.isEnded()).isTrue();
    assertThat(failed.endCalls).isZero();
    assertThat(series.isEnded()).isTrue();
    assertThat(series.scheduledTask.isClosed()).isTrue();
    assertThat(closes).hasValue(1);
    assertThat(last.isStarted()).isFalse();
  }

  @Test
  void tick_whenStateCleanupClosesSeries_doesNotStartNextState(final TestServerMock server) {
    final TestState first = new TestState(0);
    final TestState next = new TestState(60_000);
    final ScheduledStateSeries series = new ScheduledStateSeries(first, next);
    first.bind(series);

    series.start();
    server.getScheduler().performOneTick();

    assertThat(series.isEnded()).isTrue();
    assertThat(first.endCalls).isEqualTo(1);
    assertThat(next.isStarted()).isFalse();
  }

  @Test
  void end_whenStateEndThrows_stopsScheduledUpdates() {
    final TestState state =
        new TestState(60_000) {
          @Override
          protected void onEnd() {
            throw new IllegalStateException("boom");
          }
        };
    final ScheduledStateSeries series = new ScheduledStateSeries(state);
    series.start();

    assertThatThrownBy(series::end).isInstanceOf(PluginErrorException.class);

    assertThat(series.scheduledTask)
        .isNotNull()
        .satisfies(task -> assertThat(task.isClosed()).isTrue());
  }

  @Test
  void tick_advancesThroughStatesInOrder(final TestServerMock server) {
    final TestState first = new TestState(0);
    final TestState second = new TestState(0);
    final ScheduledStateSeries series = new ScheduledStateSeries(first, second);

    series.start();
    assertThat(first.startCalls).isEqualTo(1);
    assertThat(second.startCalls).isZero();

    server.getScheduler().performOneTick();
    assertThat(first.isEnded()).isTrue();
    assertThat(second.startCalls).isEqualTo(1);
    assertThat(series.isEnded()).isFalse();

    server.getScheduler().performOneTick();
    assertThat(second.isEnded()).isTrue();
    assertThat(series.isEnded()).isTrue();
  }

  @Test
  void tick_keepsUpdatingCurrentStateUntilItsDurationElapses(final TestServerMock server) {
    final TestState longState = new TestState(60_000);
    final ScheduledStateSeries series = new ScheduledStateSeries(5, longState);

    series.start();
    server.getScheduler().performTicks(20);

    assertThat(longState.updateCalls).isEqualTo(4);
    assertThat(series.isEnded()).isFalse();

    series.end();
    server.getScheduler().performTicks(20);

    assertThat(longState.isEnded()).isTrue();
    assertThat(longState.updateCalls).isEqualTo(4);
  }

  @Test
  void addNext_insertsAfterCurrentState() {
    final TestState first = new TestState(60_000);
    final TestState last = new TestState(0);
    final TestState inserted = new TestState(0);
    final ScheduledStateSeries series = new ScheduledStateSeries(first, last);

    series.start();
    series.addNext(inserted);

    assertThat(series.getStates()).containsExactly(first, inserted, last);
  }
}
