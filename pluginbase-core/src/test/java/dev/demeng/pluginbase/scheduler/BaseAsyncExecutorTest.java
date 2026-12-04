package dev.demeng.pluginbase.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BaseAsyncExecutorTest {

  private final BaseAsyncExecutor executor = new BaseAsyncExecutor();

  @AfterEach
  void tearDown() {
    executor.shutdownNow();
  }

  @Test
  void shutdown_rejectsSubmissions_andAwaitLetsRunningWorkFinish() {
    final AtomicBoolean finished = new AtomicBoolean();
    final AtomicBoolean interrupted = new AtomicBoolean();
    executor.execute(() -> {
      while (!executor.isShutdown()) {
        Thread.onSpinWait();
      }
      interrupted.set(Thread.currentThread().isInterrupted());
      finished.set(true);
    });
    final ScheduledFuture<?> delayed = executor.schedule(() -> {}, 1, TimeUnit.HOURS);
    final ScheduledFuture<?> repeating =
        executor.scheduleAtFixedRate(() -> {}, 1, 1, TimeUnit.HOURS);

    executor.shutdown();

    assertThat(delayed.isCancelled()).isTrue();
    assertThat(repeating.isCancelled()).isTrue();
    assertThatThrownBy(() -> executor.execute(() -> {}))
        .isInstanceOf(RejectedExecutionException.class);
    assertThatThrownBy(() -> executor.schedule(() -> {}, 1, TimeUnit.SECONDS))
        .isInstanceOf(RejectedExecutionException.class);

    executor.awaitTerminationOrForce(Duration.ofSeconds(5));

    assertThat(finished).isTrue();
    assertThat(interrupted).isFalse();
    assertThat(executor.isTerminated()).isTrue();
  }

  @Test
  void awaitTerminationOrForce_interruptsWorkStillRunningAfterTimeout()
      throws InterruptedException {
    final CountDownLatch started = new CountDownLatch(1);
    final CountDownLatch held = new CountDownLatch(1);
    final CountDownLatch interrupted = new CountDownLatch(1);
    executor.execute(() -> {
      started.countDown();
      try {
        held.await();
      } catch (final InterruptedException e) {
        interrupted.countDown();
      }
    });
    started.await();

    executor.shutdown();
    executor.awaitTerminationOrForce(Duration.ofMillis(50));

    assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
  }
}
