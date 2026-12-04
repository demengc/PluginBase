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

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import dev.demeng.pluginbase.exceptions.SchedulerTaskException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Runs tasks on a cached worker pool, using a single timer thread to hand delayed and repeating
 * tasks to the pool.
 *
 * <p>Shutting down stops delayed and repeating tasks that have not reached the worker pool, and
 * rejects later submissions with a {@link java.util.concurrent.RejectedExecutionException}.
 */
final class BaseAsyncExecutor extends AbstractExecutorService implements ScheduledExecutorService {

  private final ExecutorService taskService;
  private final ScheduledThreadPoolExecutor timerExecutionService;

  BaseAsyncExecutor() {
    this.taskService =
        Executors.newCachedThreadPool(
            new ThreadFactoryBuilder()
                .setDaemon(true)
                .setNameFormat("pluginbase-scheduler-%d")
                .build());
    this.timerExecutionService =
        new ScheduledThreadPoolExecutor(
            1,
            new ThreadFactoryBuilder()
                .setDaemon(true)
                .setNameFormat("pluginbase-scheduler-timer")
                .build());
    this.timerExecutionService.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
  }

  /**
   * Shuts down if not already shut down, waits up to the timeout for running tasks to finish, then
   * interrupts any that are still running. Restores the caller's interrupt flag if it is
   * interrupted while waiting.
   *
   * @param timeout how long to wait for running tasks
   */
  void awaitTerminationOrForce(final Duration timeout) {
    shutdown();
    try {
      if (!awaitTermination(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
        shutdownNow();
      }
    } catch (final InterruptedException e) {
      shutdownNow();
      Thread.currentThread().interrupt();
    }
  }

  @Override
  public void execute(final Runnable runnable) {
    this.taskService.execute(SchedulerTaskException.wrap(runnable));
  }

  @Override
  public ScheduledFuture<?> schedule(
      final Runnable command, final long delay, final TimeUnit unit) {
    final Runnable delegate = SchedulerTaskException.wrap(command);
    return this.timerExecutionService.schedule(
        () -> this.taskService.execute(delegate), delay, unit);
  }

  @Override
  public <V> ScheduledFuture<V> schedule(
      final Callable<V> callable, final long delay, final TimeUnit unit) {
    throw new UnsupportedOperationException();
  }

  @Override
  public ScheduledFuture<?> scheduleAtFixedRate(
      final Runnable command, final long initialDelay, final long period, final TimeUnit unit) {
    return this.timerExecutionService.scheduleAtFixedRate(
        new FixedRateWorker(SchedulerTaskException.wrap(command)), initialDelay, period, unit);
  }

  @Override
  public ScheduledFuture<?> scheduleWithFixedDelay(
      final Runnable command, final long initialDelay, final long delay, final TimeUnit unit) {
    return scheduleAtFixedRate(command, initialDelay, delay, unit);
  }

  @Override
  public void shutdown() {
    this.timerExecutionService.shutdown();
    this.taskService.shutdown();
  }

  @Override
  public List<Runnable> shutdownNow() {
    final List<Runnable> pending = new ArrayList<>(this.timerExecutionService.shutdownNow());
    pending.addAll(this.taskService.shutdownNow());
    return pending;
  }

  @Override
  public boolean isShutdown() {
    return this.timerExecutionService.isShutdown() && this.taskService.isShutdown();
  }

  @Override
  public boolean isTerminated() {
    return this.timerExecutionService.isTerminated() && this.taskService.isTerminated();
  }

  @Override
  public boolean awaitTermination(final long timeout, final TimeUnit unit)
      throws InterruptedException {
    final long deadline = System.nanoTime() + unit.toNanos(timeout);
    return this.timerExecutionService.awaitTermination(
            deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
        && this.taskService.awaitTermination(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
  }

  private final class FixedRateWorker implements Runnable {

    private final Runnable delegate;
    private final ReentrantLock lock = new ReentrantLock();
    private final AtomicInteger running = new AtomicInteger(0);

    private FixedRateWorker(final Runnable delegate) {
      this.delegate = delegate;
    }

    // the purpose of 'lock' and 'running' is to prevent concurrent
    // execution on the underlying delegate runnable.
    // only one instance of the worker will "wait" for the previous task to finish

    @Override
    public void run() {
      // assuming a task that takes a really long time:
      // first call: running=1 - we want to run
      // second call: running=2 - we want to wait
      // third call: running=3 - assuming second is still waiting, we want to cancel
      if (this.running.incrementAndGet() > 2) {
        this.running.decrementAndGet();
        return;
      }

      BaseAsyncExecutor.this.taskService.execute(() -> {
        this.lock.lock();
        try {
          this.delegate.run();
        } finally {
          this.lock.unlock();
          this.running.decrementAndGet();
        }
      });
    }
  }
}
