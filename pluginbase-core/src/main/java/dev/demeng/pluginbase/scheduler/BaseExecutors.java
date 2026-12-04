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
  private static final BaseAsyncExecutor ASYNC_BASE = new BaseAsyncExecutor();
  private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(3);

  public static Executor sync() {
    return SYNC_BUKKIT;
  }

  public static ScheduledExecutorService asyncBase() {
    return ASYNC_BASE;
  }

  public static Executor asyncBukkit() {
    return ASYNC_BUKKIT;
  }

  /**
   * Stops the {@link #asyncBase()} executor from accepting work, without waiting. Delayed and
   * repeating tasks that have not started are cancelled, and later submissions are rejected with a
   * {@link java.util.concurrent.RejectedExecutionException}. Tasks that are already running
   * continue. The executor cannot be restarted.
   *
   * <p>Called by the framework when the plugin is disabled, after {@code disable()} returns and the
   * plugin's bound terminables are closed, so async work started from a terminable's {@code
   * close()} is still accepted.
   *
   * @see #awaitTermination()
   */
  public static void shutdown() {
    ASYNC_BASE.shutdown();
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
    ASYNC_BASE.awaitTerminationOrForce(SHUTDOWN_TIMEOUT);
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
