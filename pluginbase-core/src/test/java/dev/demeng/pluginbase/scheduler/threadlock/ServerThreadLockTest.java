package dev.demeng.pluginbase.scheduler.threadlock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlugin;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.MockedStatic;

@PluginBaseTest
class ServerThreadLockTest {

  @Test
  void obtain_whenSchedulingReturnsMinusOne_failsWithoutWaiting(
      final TestServerMock server, final TestPlugin plugin) {
    final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    when(scheduler.scheduleSyncDelayedTask(eq(plugin), any(Runnable.class))).thenReturn(-1);
    final FutureTask<Void> attempt =
        new FutureTask<>(() -> {
          try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getServer).thenReturn(server);
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
            ServerThreadLock.obtain().close();
          }
          return null;
        });

    new Thread(attempt).start();
    try {
      assertThatThrownBy(() -> attempt.get(5, TimeUnit.SECONDS))
          .hasCauseInstanceOf(IllegalStateException.class);
      assertThat(PendingServerThreadLocks.count()).isZero();
    } finally {
      PendingServerThreadLocks.failAll();
    }
  }

  @Test
  void obtain_duringDisableAfterPendingLocksFailed_failsWithoutWaiting(
      final TestServerMock server, final TestPlugin plugin) {
    final FutureTask<Void> attempt =
        new FutureTask<>(() -> ServerThreadLock.obtain().close(), null);
    plugin.bind(() -> {
      final Thread worker = new Thread(attempt);
      worker.start();
      worker.join(TimeUnit.SECONDS.toMillis(5));
    });

    try {
      server.getPluginManager().disablePlugin(plugin);
      assertThat(attempt.isDone()).isTrue();
      assertThatThrownBy(attempt::get).hasCauseInstanceOf(IllegalStateException.class);
      assertThat(PendingServerThreadLocks.count()).isZero();
    } finally {
      PendingServerThreadLocks.failAll();
    }
  }

  @Test
  @Timeout(10)
  void obtain_whenInterrupted_stillWaitsForMainThread(final TestServerMock server)
      throws InterruptedException {
    final AtomicBoolean ticking = new AtomicBoolean();
    final AtomicBoolean heldMainThread = new AtomicBoolean();
    final AtomicBoolean interruptRestored = new AtomicBoolean();
    final AtomicReference<Throwable> failure = new AtomicReference<>();

    final Thread worker =
        new Thread(() -> {
          Thread.currentThread().interrupt();
          try (ServerThreadLock lock = ServerThreadLock.obtain()) {
            heldMainThread.set(ticking.get());
            interruptRestored.set(Thread.currentThread().isInterrupted());
          } catch (final Throwable t) {
            failure.set(t);
          }
        });
    worker.start();

    awaitPendingOrDone(worker);
    ticking.set(true);
    server.tickUntil(() -> !worker.isAlive());

    assertThat(failure).hasNullValue();
    assertThat(heldMainThread).isTrue();
    assertThat(interruptRestored).isTrue();
  }

  @Test
  @Timeout(10)
  void obtain_whenFailedWhileWaiting_throwsAndLateSignalDoesNotBlock(final TestServerMock server)
      throws InterruptedException {
    final AtomicReference<Throwable> failure = new AtomicReference<>();

    final Thread worker =
        new Thread(() -> {
          try {
            ServerThreadLock.obtain().close();
          } catch (final Throwable t) {
            failure.set(t);
          }
        });
    worker.start();

    awaitPendingOrDone(worker);
    PendingServerThreadLocks.failAll();
    worker.join(TimeUnit.SECONDS.toMillis(5));
    server.getScheduler().performOneTick();

    assertThat(worker.isAlive()).isFalse();
    assertThat(failure.get()).isInstanceOf(IllegalStateException.class);
  }

  /** Waits until the worker's lock is waiting for the main thread, or the worker has finished. */
  private static void awaitPendingOrDone(final Thread worker) throws InterruptedException {
    while (PendingServerThreadLocks.count() == 0 && worker.isAlive()) {
      Thread.sleep(1);
    }
  }
}
