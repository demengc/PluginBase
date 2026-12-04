package dev.demeng.pluginbase.scheduler.threadlock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.TestServer;
import dev.demeng.pluginbase.plugin.BaseManager;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class ServerThreadLockTest {

  private final BukkitScheduler scheduler = mock(BukkitScheduler.class);
  private final CompletableFuture<Runnable> signalTask = new CompletableFuture<>();

  @BeforeEach
  void setUp() {
    TestServer.install();
    BaseManager.setPlugin(mock(JavaPlugin.class));
    when(scheduler.scheduleSyncDelayedTask(any(Plugin.class), any(Runnable.class)))
        .thenAnswer(inv -> {
          signalTask.complete(inv.getArgument(1));
          return 1;
        });
  }

  @AfterEach
  void tearDown() {
    BaseManager.setPlugin(null);
  }

  @Test
  void obtain_whenInterrupted_stillWaitsForMainThread() throws Exception {
    final AtomicBoolean mainThreadEntered = new AtomicBoolean();
    final AtomicBoolean heldMainThread = new AtomicBoolean();
    final AtomicBoolean interruptRestored = new AtomicBoolean();
    final AtomicReference<Throwable> failure = new AtomicReference<>();

    final Thread worker =
        new Thread(() -> {
          try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS)) {
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
            Thread.currentThread().interrupt();

            try (ServerThreadLock lock = ServerThreadLock.obtain()) {
              heldMainThread.set(mainThreadEntered.get());
              interruptRestored.set(Thread.currentThread().isInterrupted());
            }
          } catch (final Throwable t) {
            failure.set(t);
          }
        });
    worker.start();

    final Runnable signal = signalTask.get(5, TimeUnit.SECONDS);
    mainThreadEntered.set(true);
    signal.run();
    worker.join(TimeUnit.SECONDS.toMillis(5));

    assertThat(failure).hasNullValue();
    assertThat(heldMainThread).isTrue();
    assertThat(interruptRestored).isTrue();
  }

  @Test
  void obtain_whenFailedWhileWaiting_throwsAndLateSignalDoesNotBlock() throws Exception {
    final AtomicReference<Throwable> failure = new AtomicReference<>();

    final Thread worker =
        new Thread(() -> {
          try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS)) {
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
            ServerThreadLock.obtain().close();
          } catch (final Throwable t) {
            failure.set(t);
          }
        });
    worker.start();

    final Runnable signal = signalTask.get(5, TimeUnit.SECONDS);
    PendingServerThreadLocks.failAll();
    worker.join(TimeUnit.SECONDS.toMillis(5));

    assertThat(worker.isAlive()).isFalse();
    assertThat(failure.get()).isInstanceOf(IllegalStateException.class);
    assertTimeoutPreemptively(Duration.ofSeconds(5), signal::run);
  }
}
