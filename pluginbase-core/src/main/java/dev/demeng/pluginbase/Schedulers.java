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

package dev.demeng.pluginbase;

import dev.demeng.pluginbase.delegate.Delegate;
import dev.demeng.pluginbase.exceptions.SchedulerTaskException;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.promise.ThreadContext;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import dev.demeng.pluginbase.scheduler.Scheduler;
import dev.demeng.pluginbase.scheduler.Task;
import dev.demeng.pluginbase.scheduler.Ticks;
import dev.demeng.pluginbase.scheduler.builder.TaskBuilder;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitScheduler;
import org.jspecify.annotations.Nullable;

/** Provides common instances of {@link Scheduler}. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Schedulers {

  private static final Scheduler SYNC_SCHEDULER = new SyncScheduler();
  private static final Scheduler ASYNC_SCHEDULER = new AsyncScheduler();

  /**
   * Gets a scheduler for the given context.
   *
   * @param context the context
   * @return a scheduler
   */
  public static Scheduler get(final ThreadContext context) {
    return switch (context) {
      case SYNC -> sync();
      case ASYNC -> async();
    };
  }

  /**
   * Returns a "sync" scheduler, which executes tasks on the main server thread.
   *
   * @return a sync executor instance
   */
  public static Scheduler sync() {
    return SYNC_SCHEDULER;
  }

  /**
   * Returns an "async" scheduler, which executes tasks asynchronously.
   *
   * @return an async executor instance
   */
  public static Scheduler async() {
    return ASYNC_SCHEDULER;
  }

  /**
   * Gets Bukkit's scheduler.
   *
   * @return bukkit's scheduler
   */
  public static BukkitScheduler bukkit() {
    return Bukkit.getScheduler();
  }

  /**
   * Gets a {@link TaskBuilder} instance
   *
   * @return a task builder
   */
  public static TaskBuilder builder() {
    return TaskBuilder.newBuilder();
  }

  private static final class SyncScheduler implements Scheduler {

    @Override
    public void execute(final Runnable runnable) {
      BaseExecutors.sync().execute(runnable);
    }

    @Override
    public ThreadContext getContext() {
      return ThreadContext.SYNC;
    }

    @Override
    public Task runRepeating(
        final Consumer<Task> consumer, final long delayTicks, final long intervalTicks) {
      Objects.requireNonNull(consumer, "consumer");
      final BaseTask task = new BaseTask(consumer);
      task.runTaskTimer(BaseManager.getPlugin(), delayTicks, intervalTicks);
      return task;
    }

    @Override
    public Task runRepeating(
        final Consumer<Task> consumer,
        final long delay,
        final TimeUnit delayUnit,
        final long interval,
        final TimeUnit intervalUnit) {
      return runRepeating(
          consumer, Ticks.from(delay, delayUnit), Ticks.from(interval, intervalUnit));
    }
  }

  private static final class AsyncScheduler implements Scheduler {

    @Override
    public void execute(final Runnable runnable) {
      BaseExecutors.asyncBase().execute(runnable);
    }

    @Override
    public ThreadContext getContext() {
      return ThreadContext.ASYNC;
    }

    @Override
    public Task runRepeating(
        final Consumer<Task> consumer, final long delayTicks, final long intervalTicks) {
      Objects.requireNonNull(consumer, "consumer");
      final BaseTask task = new BaseTask(consumer);
      task.runTaskTimerAsynchronously(BaseManager.getPlugin(), delayTicks, intervalTicks);
      return task;
    }

    @Override
    public Task runRepeating(
        final Consumer<Task> consumer,
        final long delay,
        final TimeUnit delayUnit,
        final long interval,
        final TimeUnit intervalUnit) {
      Objects.requireNonNull(consumer, "consumer");
      final BaseAsyncTask task = new BaseAsyncTask(consumer);
      task.attach(
          BaseExecutors.asyncBase()
              .scheduleAtFixedRate(
                  task,
                  delayUnit.toNanos(delay),
                  intervalUnit.toNanos(interval),
                  TimeUnit.NANOSECONDS));
      return task;
    }
  }

  @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
  private static class BaseTask extends BukkitRunnable implements Task, Delegate<Consumer<Task>> {

    private final Consumer<Task> backingTask;

    private final AtomicInteger counter = new AtomicInteger(0);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    @Override
    public void run() {
      if (this.cancelled.get()) {
        return;
      }

      try {
        this.backingTask.accept(this);
        this.counter.incrementAndGet();
      } catch (final Throwable e) {
        Common.error(
            new SchedulerTaskException(e), "Error whilst executing scheduler task.", false);
      }
    }

    @Override
    public int getTimesRan() {
      return this.counter.get();
    }

    @Override
    public boolean stop() {
      if (this.cancelled.getAndSet(true)) {
        return false;
      }
      cancel();
      return true;
    }

    @Override
    public int getBukkitId() {
      return getTaskId();
    }

    @Override
    public boolean isClosed() {
      return this.cancelled.get();
    }

    @Override
    public Consumer<Task> getDelegate() {
      return this.backingTask;
    }
  }

  @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
  private static class BaseAsyncTask implements Runnable, Task, Delegate<Consumer<Task>> {

    private final Consumer<Task> backingTask;
    private @Nullable ScheduledFuture<?> future;

    private final AtomicInteger counter = new AtomicInteger(0);
    private volatile boolean cancelled;

    // A zero-delay callback can stop itself before scheduleAtFixedRate returns.
    private synchronized void attach(final ScheduledFuture<?> future) {
      if (this.cancelled) {
        future.cancel(false);
      } else {
        this.future = future;
      }
    }

    @Override
    public void run() {
      if (this.cancelled) {
        return;
      }

      try {
        this.backingTask.accept(this);
        this.counter.incrementAndGet();
      } catch (final Throwable e) {
        Common.error(
            new SchedulerTaskException(e), "Error whilst executing scheduler task.", false);
      }
    }

    @Override
    public int getTimesRan() {
      return this.counter.get();
    }

    @Override
    public synchronized boolean stop() {
      if (this.cancelled) {
        return false;
      }
      this.cancelled = true;
      if (this.future != null) {
        this.future.cancel(false);
      }
      return true;
    }

    @Override
    public int getBukkitId() {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean isClosed() {
      return this.cancelled;
    }

    @Override
    public Consumer<Task> getDelegate() {
      return this.backingTask;
    }
  }
}
