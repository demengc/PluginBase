package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.promise.Promise;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import dev.demeng.pluginbase.scheduler.Task;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class SchedulersTest {

  @Test
  void syncRun_onMainThread_runsImmediately() {
    final AtomicInteger runs = new AtomicInteger();

    final Promise<Void> promise = Schedulers.sync().run(runs::incrementAndGet);

    assertThat(runs).hasValue(1);
    assertThat(promise.isDone()).isTrue();
  }

  @Test
  void syncRunLater_waitsForDelayTicks(final TestServerMock server) {
    final AtomicInteger runs = new AtomicInteger();

    final Promise<Void> promise = Schedulers.sync().runLater(runs::incrementAndGet, 5);
    server.getScheduler().performTicks(4);
    assertThat(runs).hasValue(0);

    server.getScheduler().performTicks(1);
    assertThat(runs).hasValue(1);
    assertThat(promise.isDone()).isTrue();
  }

  @Test
  void syncRunLater_withTimeUnit_convertsToTicks(final TestServerMock server) {
    final AtomicInteger runs = new AtomicInteger();

    Schedulers.sync().runLater(runs::incrementAndGet, 2, TimeUnit.SECONDS);
    server.getScheduler().performTicks(39);
    assertThat(runs).hasValue(0);

    server.getScheduler().performTicks(1);
    assertThat(runs).hasValue(1);
  }

  @Test
  void syncRunRepeating_runsEveryIntervalUntilStopped(final TestServerMock server) {
    final List<Long> ranAt = new ArrayList<>();

    final Task task =
        Schedulers.sync()
            .runRepeating(() -> ranAt.add(server.getScheduler().getCurrentTick()), 2, 10);
    server.getScheduler().performTicks(25);
    task.stop();
    server.getScheduler().performTicks(30);

    assertThat(ranAt).containsExactly(2L, 12L, 22L);
    assertThat(task.getTimesRan()).isEqualTo(3);
    assertThat(task.isClosed()).isTrue();
  }

  @Test
  void asyncRunRepeating_firstRunCanStopBeforeSchedulingReturns() {
    final var executor = mock(ScheduledExecutorService.class);
    final ScheduledFuture<?> future = mock(ScheduledFuture.class);
    when(executor.scheduleAtFixedRate(any(), anyLong(), anyLong(), any()))
        .thenAnswer(call -> {
          call.getArgument(0, Runnable.class).run();
          return future;
        });

    try (var executors = mockStatic(BaseExecutors.class)) {
      executors.when(BaseExecutors::asyncBase).thenReturn(executor);
      final Task task =
          Schedulers.async().runRepeating(Task::stop, 0, TimeUnit.SECONDS, 1, TimeUnit.SECONDS);

      assertThat(task.getTimesRan()).isOne();
      assertThat(task.stop()).isFalse();
      verify(future).cancel(false);
    }
  }

  @Test
  void stop_cancelsBukkitTaskBeforeItsFirstTick(final TestServerMock server) {
    final Task task = Schedulers.sync().runRepeating(() -> {}, 1000, 1000);
    assertThat(server.getScheduler().isQueued(task.getBukkitId())).isTrue();

    assertThat(task.stop()).isTrue();

    assertThat(server.getScheduler().isQueued(task.getBukkitId())).isFalse();
    assertThat(task.stop()).isFalse();
  }

  @Test
  void syncRunRepeating_stoppedFromInsideTask_doesNotRunAgain(final TestServerMock server) {
    final Task task =
        Schedulers.sync()
            .runRepeating(
                current -> {
                  if (current.getTimesRan() == 1) {
                    current.stop();
                  }
                },
                0,
                1);

    server.getScheduler().performTicks(10);

    assertThat(task.getTimesRan()).isEqualTo(2);
  }

  @Test
  void syncRunRepeating_failingRunIsReportedAndTaskKeepsRunning(final TestServerMock server) {
    final AtomicInteger attempts = new AtomicInteger();

    final Task task =
        Schedulers.sync()
            .runRepeating(
                () -> {
                  if (attempts.incrementAndGet() == 1) {
                    throw new IllegalStateException("boom");
                  }
                },
                0,
                1);
    server.getScheduler().performTicks(3);

    assertThat(attempts).hasValue(3);
    assertThat(task.getTimesRan()).isEqualTo(2);
    assertThat(server.drainConsole())
        .anyMatch(line -> line.contains("Error whilst executing scheduler task."));
  }

  @Test
  void builder_afterAndEvery_schedulesWithTicks(final TestServerMock server) {
    final AtomicInteger runs = new AtomicInteger();

    Schedulers.builder().sync().after(5).every(5).run(runs::incrementAndGet);
    server.getScheduler().performTicks(4);
    assertThat(runs).hasValue(0);

    server.getScheduler().performTicks(11);
    assertThat(runs).hasValue(3);
  }

  @Test
  void asyncSupply_thenApplySync_returnsToMainThread(final TestServerMock server) {
    final List<Boolean> primaryThread = new ArrayList<>();

    final Promise<Integer> promise =
        Schedulers.async()
            .supply(() -> {
              primaryThread.add(Bukkit.isPrimaryThread());
              return 20;
            })
            .thenApplySync(value -> {
              primaryThread.add(Bukkit.isPrimaryThread());
              return value + 1;
            });
    server.tickUntil(promise::isDone);

    assertThat(promise.join()).isEqualTo(21);
    assertThat(primaryThread).containsExactly(false, true);
  }
}
