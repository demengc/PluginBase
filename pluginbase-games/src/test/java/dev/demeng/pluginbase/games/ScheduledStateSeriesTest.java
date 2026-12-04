package dev.demeng.pluginbase.games;

import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.games.GameStateTest.TestState;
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
