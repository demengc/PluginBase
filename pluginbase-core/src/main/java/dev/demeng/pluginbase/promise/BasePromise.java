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

package dev.demeng.pluginbase.promise;

import dev.demeng.pluginbase.delegate.Delegate;
import dev.demeng.pluginbase.exceptions.PromiseChainException;
import dev.demeng.pluginbase.scheduler.Ticks;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Implementation of {@link Promise} using the server scheduler.
 *
 * <p>A callback that throws, a task the runtime refuses to schedule, and a composed promise that
 * fails or is cancelled all complete the returned promise exceptionally. A promise whose task has
 * not started when the plugin is disabled is cancelled (see {@link PendingPromises}). Cancelling a
 * promise before its callback starts prevents the callback from running.
 *
 * @param <V> the result type
 */
final class BasePromise<V> implements Promise<V> {

  /**
   * The runtime used to schedule tasks and report callback errors. Package-private so tests can run
   * promises without a server.
   */
  static volatile PromiseRuntime runtime = PromiseRuntime.SERVER;

  static <U> BasePromise<U> empty() {
    return new BasePromise<>();
  }

  static <U> BasePromise<U> completed(@Nullable final U value) {
    return new BasePromise<>(value);
  }

  static <U> BasePromise<U> exceptionally(final Throwable t) {
    return new BasePromise<>(t);
  }

  /** If the promise is currently being supplied */
  private final AtomicBoolean supplied = new AtomicBoolean(false);

  /** The completable future backing this promise */
  private final CompletableFuture<V> fut;

  private BasePromise() {
    this.fut = new CompletableFuture<>();
  }

  private BasePromise(@Nullable final V v) {
    this.fut = CompletableFuture.completedFuture(v);
    this.supplied.set(true);
  }

  private BasePromise(final Throwable t) {
    this.fut = new CompletableFuture<>();
    this.fut.completeExceptionally(t);
    this.supplied.set(true);
  }

  /* utility methods */

  private void executeSync(final Runnable runnable) {
    runtime.executeSync(runnable);
  }

  private void executeAsync(final Runnable runnable) {
    runtime.executeAsync(runnable);
  }

  private void executeDelayedSync(final Runnable runnable, final long delayTicks) {
    if (delayTicks <= 0) {
      executeSync(runnable);
    } else {
      runtime.executeDelayedSync(runnable, delayTicks);
    }
  }

  private void executeDelayedAsync(final Runnable runnable, final long delayTicks) {
    if (delayTicks <= 0) {
      executeAsync(runnable);
    } else {
      runtime.executeDelayedAsync(runnable, delayTicks);
    }
  }

  private void executeDelayedSync(final Runnable runnable, final long delay, final TimeUnit unit) {
    if (delay <= 0) {
      executeSync(runnable);
    } else {
      runtime.executeDelayedSync(runnable, Ticks.from(delay, unit));
    }
  }

  private void executeDelayedAsync(final Runnable runnable, final long delay, final TimeUnit unit) {
    if (delay <= 0) {
      executeAsync(runnable);
    } else {
      runtime.executeDelayedAsync(runnable, delay, unit);
    }
  }

  private boolean complete(@Nullable final V value) {
    return this.fut.complete(value);
  }

  boolean completeExceptionally(final Throwable t) {
    return this.fut.completeExceptionally(t);
  }

  /**
   * Completes this promise with the outcome of another stage, unwrapping the {@link
   * CompletionException} that a derived {@link CompletableFuture} wraps failures in.
   */
  private void completeWith(@Nullable final V value, @Nullable final Throwable t) {
    if (t == null) {
      complete(value);
    } else if (t instanceof CompletionException && t.getCause() != null) {
      completeExceptionally(t.getCause());
    } else {
      completeExceptionally(t);
    }
  }

  /**
   * Completes this promise exceptionally with an error thrown by a callback, then reports the error
   * on a best-effort basis.
   */
  private void fail(final Throwable t) {
    completeExceptionally(t);
    try {
      runtime.reportError(new PromiseChainException(t));
    } catch (final Throwable ignored) {
      // The failure is already observable through this promise, so a broken logger is not fatal.
    }
  }

  /**
   * Hands a task that completes this promise to the executor, completing this promise exceptionally
   * if the executor rejects it. Until the task starts, this promise is tracked by {@link
   * PendingPromises} so that it can be cancelled if the task is dropped on shutdown.
   */
  private void dispatch(final Consumer<Runnable> executor, final Runnable task) {
    PendingPromises.add(this);
    try {
      executor.accept(new TrackedTask(task));
    } catch (final Throwable t) {
      if (PendingPromises.claim(this)) {
        completeExceptionally(t);
      }
    }
  }

  private void markAsSupplied() {
    if (!this.supplied.compareAndSet(false, true)) {
      throw new IllegalStateException("Promise is already being supplied.");
    }
  }

  /**
   * Creates a promise that fails when this promise fails, and otherwise dispatches the task built
   * from this promise's value.
   */
  private <U> Promise<U> chain(
      final Consumer<Runnable> executor, final BiFunction<BasePromise<U>, V, Runnable> task) {
    final BasePromise<U> promise = empty();
    var _ =
        this.fut.whenComplete((value, t) -> {
          if (t != null) {
            promise.completeExceptionally(t);
          } else {
            promise.dispatch(executor, task.apply(promise, value));
          }
        });
    return promise;
  }

  /**
   * Creates a promise that completes with this promise's value, or with the result of the function
   * applied to this promise's failure.
   */
  private Promise<V> recover(
      final Consumer<Runnable> executor, final Function<Throwable, ? extends V> fn) {
    final BasePromise<V> promise = empty();
    var _ =
        this.fut.whenComplete((value, t) -> {
          if (t == null) {
            promise.complete(value);
          } else {
            promise.dispatch(executor, new ExceptionallyRunnable<>(promise, fn, t));
          }
        });
    return promise;
  }

  /* future methods */

  @Override
  public boolean cancel(final boolean mayInterruptIfRunning) {
    return this.fut.cancel(mayInterruptIfRunning);
  }

  @Override
  public boolean isCancelled() {
    return this.fut.isCancelled();
  }

  @Override
  public boolean isDone() {
    return this.fut.isDone();
  }

  @Override
  public V get() throws InterruptedException, ExecutionException {
    return this.fut.get();
  }

  @Override
  public V get(final long timeout, final TimeUnit unit)
      throws InterruptedException, ExecutionException, TimeoutException {
    return this.fut.get(timeout, unit);
  }

  @Override
  public V join() {
    return this.fut.join();
  }

  @Override
  public V getNow(final V valueIfAbsent) {
    return this.fut.getNow(valueIfAbsent);
  }

  @Override
  public CompletableFuture<V> toCompletableFuture() {
    return this.fut.copy();
  }

  @Override
  public void close() {
    cancel();
  }

  @Override
  public boolean isClosed() {
    return isDone();
  }

  /* implementation */

  @Override
  public Promise<V> supply(@Nullable final V value) {
    markAsSupplied();
    complete(value);
    return this;
  }

  @Override
  public Promise<V> supplyException(final Throwable exception) {
    markAsSupplied();
    completeExceptionally(exception);
    return this;
  }

  @Override
  public Promise<V> supplySync(final Supplier<V> supplier) {
    markAsSupplied();
    dispatch(this::executeSync, new SupplyRunnable(supplier));
    return this;
  }

  @Override
  public Promise<V> supplyAsync(final Supplier<V> supplier) {
    markAsSupplied();
    dispatch(this::executeAsync, new SupplyRunnable(supplier));
    return this;
  }

  @Override
  public Promise<V> supplyDelayedSync(final Supplier<V> supplier, final long delayTicks) {
    markAsSupplied();
    dispatch(r -> executeDelayedSync(r, delayTicks), new SupplyRunnable(supplier));
    return this;
  }

  @Override
  public Promise<V> supplyDelayedSync(
      final Supplier<V> supplier, final long delay, final TimeUnit unit) {
    markAsSupplied();
    dispatch(r -> executeDelayedSync(r, delay, unit), new SupplyRunnable(supplier));
    return this;
  }

  @Override
  public Promise<V> supplyDelayedAsync(final Supplier<V> supplier, final long delayTicks) {
    markAsSupplied();
    dispatch(r -> executeDelayedAsync(r, delayTicks), new SupplyRunnable(supplier));
    return this;
  }

  @Override
  public Promise<V> supplyDelayedAsync(
      final Supplier<V> supplier, final long delay, final TimeUnit unit) {
    markAsSupplied();
    dispatch(r -> executeDelayedAsync(r, delay, unit), new SupplyRunnable(supplier));
    return this;
  }

  @Override
  public Promise<V> supplyExceptionallySync(final Callable<V> callable) {
    markAsSupplied();
    dispatch(this::executeSync, new ThrowingSupplyRunnable(callable, true));
    return this;
  }

  @Override
  public Promise<V> supplyExceptionallyAsync(final Callable<V> callable) {
    markAsSupplied();
    dispatch(this::executeAsync, new ThrowingSupplyRunnable(callable, true));
    return this;
  }

  /**
   * Same as {@link #supplyExceptionallyAsync(Callable)}, but a failure only completes this promise
   * and is not reported.
   */
  Promise<V> supplyExceptionallyAsyncUnreported(final Callable<V> callable) {
    markAsSupplied();
    dispatch(this::executeAsync, new ThrowingSupplyRunnable(callable, false));
    return this;
  }

  @Override
  public Promise<V> supplyExceptionallyDelayedSync(
      final Callable<V> callable, final long delayTicks) {
    markAsSupplied();
    dispatch(r -> executeDelayedSync(r, delayTicks), new ThrowingSupplyRunnable(callable, true));
    return this;
  }

  @Override
  public Promise<V> supplyExceptionallyDelayedSync(
      final Callable<V> callable, final long delay, final TimeUnit unit) {
    markAsSupplied();
    dispatch(r -> executeDelayedSync(r, delay, unit), new ThrowingSupplyRunnable(callable, true));
    return this;
  }

  @Override
  public Promise<V> supplyExceptionallyDelayedAsync(
      final Callable<V> callable, final long delayTicks) {
    markAsSupplied();
    dispatch(r -> executeDelayedAsync(r, delayTicks), new ThrowingSupplyRunnable(callable, true));
    return this;
  }

  @Override
  public Promise<V> supplyExceptionallyDelayedAsync(
      final Callable<V> callable, final long delay, final TimeUnit unit) {
    markAsSupplied();
    dispatch(r -> executeDelayedAsync(r, delay, unit), new ThrowingSupplyRunnable(callable, true));
    return this;
  }

  @Override
  public <U> Promise<U> thenApplySync(final Function<? super V, ? extends U> fn) {
    return chain(this::executeSync, (promise, value) -> new ApplyRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenApplyAsync(final Function<? super V, ? extends U> fn) {
    return chain(this::executeAsync, (promise, value) -> new ApplyRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenApplyDelayedSync(
      final Function<? super V, ? extends U> fn, final long delayTicks) {
    return chain(
        r -> executeDelayedSync(r, delayTicks),
        (promise, value) -> new ApplyRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenApplyDelayedSync(
      final Function<? super V, ? extends U> fn, final long delay, final TimeUnit unit) {
    return chain(
        r -> executeDelayedSync(r, delay, unit),
        (promise, value) -> new ApplyRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenApplyDelayedAsync(
      final Function<? super V, ? extends U> fn, final long delayTicks) {
    return chain(
        r -> executeDelayedAsync(r, delayTicks),
        (promise, value) -> new ApplyRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenApplyDelayedAsync(
      final Function<? super V, ? extends U> fn, final long delay, final TimeUnit unit) {
    return chain(
        r -> executeDelayedAsync(r, delay, unit),
        (promise, value) -> new ApplyRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenComposeSync(final Function<? super V, ? extends Promise<U>> fn) {
    return chain(this::executeSync, (promise, value) -> new ComposeRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenComposeAsync(final Function<? super V, ? extends Promise<U>> fn) {
    return chain(this::executeAsync, (promise, value) -> new ComposeRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenComposeDelayedSync(
      final Function<? super V, ? extends Promise<U>> fn, final long delayTicks) {
    return chain(
        r -> executeDelayedSync(r, delayTicks),
        (promise, value) -> new ComposeRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenComposeDelayedSync(
      final Function<? super V, ? extends Promise<U>> fn, final long delay, final TimeUnit unit) {
    return chain(
        r -> executeDelayedSync(r, delay, unit),
        (promise, value) -> new ComposeRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenComposeDelayedAsync(
      final Function<? super V, ? extends Promise<U>> fn, final long delayTicks) {
    return chain(
        r -> executeDelayedAsync(r, delayTicks),
        (promise, value) -> new ComposeRunnable<>(promise, fn, value));
  }

  @Override
  public <U> Promise<U> thenComposeDelayedAsync(
      final Function<? super V, ? extends Promise<U>> fn, final long delay, final TimeUnit unit) {
    return chain(
        r -> executeDelayedAsync(r, delay, unit),
        (promise, value) -> new ComposeRunnable<>(promise, fn, value));
  }

  @Override
  public Promise<V> exceptionallySync(final Function<Throwable, ? extends V> fn) {
    return recover(this::executeSync, fn);
  }

  @Override
  public Promise<V> exceptionallyAsync(final Function<Throwable, ? extends V> fn) {
    return recover(this::executeAsync, fn);
  }

  @Override
  public Promise<V> exceptionallyDelayedSync(
      final Function<Throwable, ? extends V> fn, final long delayTicks) {
    return recover(r -> executeDelayedSync(r, delayTicks), fn);
  }

  @Override
  public Promise<V> exceptionallyDelayedSync(
      final Function<Throwable, ? extends V> fn, final long delay, final TimeUnit unit) {
    return recover(r -> executeDelayedSync(r, delay, unit), fn);
  }

  @Override
  public Promise<V> exceptionallyDelayedAsync(
      final Function<Throwable, ? extends V> fn, final long delayTicks) {
    return recover(r -> executeDelayedAsync(r, delayTicks), fn);
  }

  @Override
  public Promise<V> exceptionallyDelayedAsync(
      final Function<Throwable, ? extends V> fn, final long delay, final TimeUnit unit) {
    return recover(r -> executeDelayedAsync(r, delay, unit), fn);
  }

  /* delegating behaviour runnables */

  private final class TrackedTask implements Runnable, Delegate<Runnable> {

    private final Runnable task;

    private TrackedTask(final Runnable task) {
      this.task = task;
    }

    @Override
    public Runnable getDelegate() {
      return this.task;
    }

    @Override
    public void run() {
      if (PendingPromises.claim(BasePromise.this)) {
        this.task.run();
      }
    }
  }

  private final class ThrowingSupplyRunnable implements Runnable, Delegate<Callable<V>> {

    private final Callable<V> supplier;
    private final boolean report;

    private ThrowingSupplyRunnable(final Callable<V> supplier, final boolean report) {
      this.supplier = supplier;
      this.report = report;
    }

    @Override
    public Callable<V> getDelegate() {
      return this.supplier;
    }

    @Override
    public void run() {
      if (BasePromise.this.isDone()) {
        return;
      }
      try {
        BasePromise.this.complete(this.supplier.call());
      } catch (final Throwable t) {
        if (this.report) {
          BasePromise.this.fail(t);
        } else {
          BasePromise.this.completeExceptionally(t);
        }
      }
    }
  }

  private final class SupplyRunnable implements Runnable, Delegate<Supplier<V>> {

    private final Supplier<V> supplier;

    private SupplyRunnable(final Supplier<V> supplier) {
      this.supplier = supplier;
    }

    @Override
    public Supplier<V> getDelegate() {
      return this.supplier;
    }

    @Override
    public void run() {
      if (BasePromise.this.isDone()) {
        return;
      }
      try {
        BasePromise.this.complete(this.supplier.get());
      } catch (final Throwable t) {
        BasePromise.this.fail(t);
      }
    }
  }

  private final class ApplyRunnable<U> implements Runnable, Delegate<Function> {

    private final BasePromise<U> promise;
    private final Function<? super V, ? extends U> function;
    private final V value;

    private ApplyRunnable(
        final BasePromise<U> promise,
        final Function<? super V, ? extends U> function,
        final V value) {
      this.promise = promise;
      this.function = function;
      this.value = value;
    }

    @Override
    public Function getDelegate() {
      return this.function;
    }

    @Override
    public void run() {
      if (this.promise.isDone()) {
        return;
      }
      try {
        this.promise.complete(this.function.apply(this.value));
      } catch (final Throwable t) {
        this.promise.fail(t);
      }
    }
  }

  private final class ComposeRunnable<U> implements Runnable, Delegate<Function> {

    private final BasePromise<U> promise;
    private final Function<? super V, ? extends Promise<U>> function;
    private final V value;

    private ComposeRunnable(
        final BasePromise<U> promise,
        final Function<? super V, ? extends Promise<U>> function,
        final V value) {
      this.promise = promise;
      this.function = function;
      this.value = value;
    }

    @Override
    public Function getDelegate() {
      return this.function;
    }

    @Override
    public void run() {
      if (this.promise.isDone()) {
        return;
      }
      try {
        final Promise<U> p = this.function.apply(this.value);
        if (p == null) {
          this.promise.complete(null);
        } else {
          var _ = p.toCompletableFuture().whenComplete(this.promise::completeWith);
        }
      } catch (final Throwable t) {
        this.promise.fail(t);
      }
    }
  }

  private static final class ExceptionallyRunnable<U> implements Runnable, Delegate<Function> {

    private final BasePromise<U> promise;
    private final Function<Throwable, ? extends U> function;
    private final Throwable t;

    private ExceptionallyRunnable(
        final BasePromise<U> promise,
        final Function<Throwable, ? extends U> function,
        final Throwable t) {
      this.promise = promise;
      this.function = function;
      this.t = t;
    }

    @Override
    public Function getDelegate() {
      return this.function;
    }

    @Override
    public void run() {
      if (this.promise.isDone()) {
        return;
      }
      try {
        this.promise.complete(this.function.apply(this.t));
      } catch (final Throwable t) {
        this.promise.fail(t);
      }
    }
  }
}
