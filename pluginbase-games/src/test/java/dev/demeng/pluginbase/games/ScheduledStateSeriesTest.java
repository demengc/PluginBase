package dev.demeng.pluginbase.games;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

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
}
