/*
 * This file is part of helper, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) lucko/helper contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package dev.demeng.pluginbase.scheduler;

import dev.demeng.pluginbase.exceptions.SchedulerTaskException;
import dev.demeng.pluginbase.plugin.BaseManager;
import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.Bukkit;

/** Provides common {@link Executor} instances. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class BaseExecutors {

  private static final Executor SYNC_BUKKIT = new BukkitSyncExecutor();
  private static final Executor ASYNC_BUKKIT = new BukkitAsyncExecutor();
  private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(3);

  private static volatile BaseAsyncExecutor asyncBase = new BaseAsyncExecutor();

  public static Executor sync() {
    return SYNC_BUKKIT;
  }

  /**
   * Gets the executor that PluginBase runs async tasks on. A plugin that is loaded again by the
   * same class loader after being disabled gets a new executor, so look this up on each use rather
   * than keeping a reference.
   *
   * @return The current async executor
   */
  public static ScheduledExecutorService asyncBase() {
    return asyncBase;
  }

  public static Executor asyncBukkit() {
    return ASYNC_BUKKIT;
  }

  /**
   * Stops the {@link #asyncBase()} executor from accepting work, without waiting. Delayed and
   * repeating tasks that have not started are cancelled, and later submissions are rejected with a
   * {@link java.util.concurrent.RejectedExecutionException}. Tasks that are already running
   * continue. The executor cannot be restarted, but {@link #start()} replaces it when the plugin
   * loads again.
   *
   * <p>Called by the framework when the plugin is disabled, after {@code disable()} returns and the
   * plugin's bound terminables are closed, so async work started from a terminable's {@code
   * close()} is still accepted.
   *
   * @see #awaitTermination()
   */
  public static void shutdown() {
    asyncBase.shutdown();
  }

  /**
   * Replaces the {@link #asyncBase()} executor with a new one if it has been shut down, so that a
   * plugin loaded again by the same class loader after being disabled can still run async tasks. A
   * server reload creates a new class loader, and with it a new executor, so this only matters when
   * one class loader loads the plugin more than once, as test harnesses do.
   *
   * <p>Called by the framework when the plugin loads.
   */
  public static synchronized void start() {
    if (asyncBase.isShutdown()) {
      asyncBase = new BaseAsyncExecutor();
    }
  }

  /**
   * Waits up to 3 seconds for tasks still running on the {@link #asyncBase()} executor to finish,
   * then interrupts any that remain. Shuts the executor down first if {@link #shutdown()} has not
   * been called.
   *
   * <p>Called by the framework when the plugin is disabled, after {@link #shutdown()}. The plugin's
   * bound terminables are already closed by then, so workers which end when their resource closes
   * do not hold up the wait.
   */
  public static void awaitTermination() {
    asyncBase.awaitTerminationOrForce(SHUTDOWN_TIMEOUT);
  }

  private static final class BukkitSyncExecutor implements Executor {

    @Override
    public void execute(final Runnable runnable) {
      Bukkit.getScheduler()
          .scheduleSyncDelayedTask(BaseManager.getPlugin(), SchedulerTaskException.wrap(runnable));
    }
  }

  private static final class BukkitAsyncExecutor implements Executor {

    @Override
    public void execute(final Runnable runnable) {
      Bukkit.getScheduler()
          .runTaskAsynchronously(BaseManager.getPlugin(), SchedulerTaskException.wrap(runnable));
    }
  }
}
