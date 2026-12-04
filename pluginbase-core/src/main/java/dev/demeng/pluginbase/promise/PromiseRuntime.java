/*
 * MIT License
 *
 * Copyright (c) 2026 Demeng Chen
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package dev.demeng.pluginbase.promise;

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.exceptions.SchedulerTaskException;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;

/**
 * Runs the tasks scheduled by {@link BasePromise} and reports the errors thrown by promise
 * callbacks. Any method may throw if the task cannot be scheduled or the error cannot be reported.
 */
interface PromiseRuntime {

  /** Runs tasks on the server scheduler and reports errors through {@link Common#error}. */
  PromiseRuntime SERVER =
      new PromiseRuntime() {
        @Override
        public void executeSync(@NotNull final Runnable task) {
          if (ThreadContext.forCurrentThread() == ThreadContext.SYNC) {
            SchedulerTaskException.wrap(task).run();
          } else {
            BaseExecutors.sync().execute(task);
          }
        }

        @Override
        public void executeAsync(@NotNull final Runnable task) {
          BaseExecutors.asyncBase().execute(task);
        }

        @Override
        public void executeDelayedSync(@NotNull final Runnable task, final long delayTicks) {
          Bukkit.getScheduler()
              .runTaskLater(BaseManager.getPlugin(), SchedulerTaskException.wrap(task), delayTicks);
        }

        @Override
        public void executeDelayedAsync(@NotNull final Runnable task, final long delayTicks) {
          Bukkit.getScheduler()
              .runTaskLaterAsynchronously(
                  BaseManager.getPlugin(), SchedulerTaskException.wrap(task), delayTicks);
        }

        @Override
        public void executeDelayedAsync(
            @NotNull final Runnable task, final long delay, @NotNull final TimeUnit unit) {
          var _ =
              BaseExecutors.asyncBase().schedule(SchedulerTaskException.wrap(task), delay, unit);
        }

        @Override
        public void reportError(@NotNull final Throwable error) {
          Common.error(error, "Error whilst executing promise chain.", false);
        }
      };

  /**
   * Runs the task on the main thread, immediately if the caller is already on it.
   *
   * @param task the task
   */
  void executeSync(@NotNull Runnable task);

  /**
   * Runs the task on an asynchronous worker thread.
   *
   * @param task the task
   */
  void executeAsync(@NotNull Runnable task);

  /**
   * Runs the task on the main thread after the delay.
   *
   * @param task the task
   * @param delayTicks the delay in ticks
   */
  void executeDelayedSync(@NotNull Runnable task, long delayTicks);

  /**
   * Runs the task on an asynchronous thread after the delay.
   *
   * @param task the task
   * @param delayTicks the delay in ticks
   */
  void executeDelayedAsync(@NotNull Runnable task, long delayTicks);

  /**
   * Runs the task on an asynchronous worker thread after the delay.
   *
   * @param task the task
   * @param delay the delay
   * @param unit the unit of the delay
   */
  void executeDelayedAsync(@NotNull Runnable task, long delay, @NotNull TimeUnit unit);

  /**
   * Reports an error thrown by a promise callback.
   *
   * @param error the error
   */
  void reportError(@NotNull Throwable error);
}
