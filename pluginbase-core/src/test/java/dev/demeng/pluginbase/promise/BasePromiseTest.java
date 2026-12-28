package dev.demeng.pluginbase.promise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import dev.demeng.pluginbase.exceptions.PromiseChainException;
import dev.demeng.pluginbase.terminable.composite.CompositeTerminable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class BasePromiseTest {

  private final QueueingRuntime runtime = new QueueingRuntime();
  private PromiseRuntime previousRuntime;

  @BeforeEach
  void installRuntime() {
    previousRuntime = BasePromise.runtime;
    BasePromise.runtime = runtime;
  }

  @AfterEach
  void restoreRuntime() {
    BasePromise.runtime = previousRuntime;
  }

  @ParameterizedTest
  @EnumSource(Mode.class)
  void compose_innerAlreadyFailed_failsWithInnerCause(Mode mode) {
    IllegalStateException boom = new IllegalStateException("boom");

    Promise<Integer> composed =
        mode.compose(Promise.completed(1), v -> Promise.exceptionally(boom));
    runtime.runPending();

    assertFailedWith(composed, boom);
  }

  @ParameterizedTest
  @EnumSource(Mode.class)
  void compose_innerFailsLater_failsWithInnerCause(Mode mode) {
    IllegalStateException boom = new IllegalStateException("boom");

    Promise<Integer> composed =
        mode.compose(
            Promise.completed(1),
            v ->
                Promise.supplyingAsync(() -> {
                  throw boom;
                }));
    runtime.runNext();
    assertThat(composed.isDone()).isFalse();
    runtime.runPending();

    assertFailedWith(composed, boom);
  }

  @ParameterizedTest
  @EnumSource(Mode.class)
  void compose_innerCancelled_isCancelled(Mode mode) {
    Promise<Integer> inner = Promise.empty();

    Promise<Integer> composed = mode.compose(Promise.completed(1), v -> inner);
    runtime.runPending();
    inner.cancel();

    assertThat(composed.isCancelled()).isTrue();
    assertThatThrownBy(composed::join).isInstanceOf(CancellationException.class);
  }

  @ParameterizedTest
  @EnumSource(Mode.class)
  void compose_innerSucceedsLater_completesWithInnerValue(Mode mode) {
    Promise<Integer> composed =
        mode.compose(Promise.completed(1), v -> Promise.supplyingAsync(() -> 42));
    runtime.runNext();
    assertThat(composed.isDone()).isFalse();
    runtime.runPending();

    assertThat(composed.getNow(null)).isEqualTo(42);
  }

  @ParameterizedTest
  @EnumSource(Stage.class)
  void cancel_beforeCallbackStarts_suppressesCallback(Stage stage) {
    AtomicInteger calls = new AtomicInteger();

    Promise<Integer> result =
        stage.attach(Mode.ASYNC, stage.source(), () -> calls.incrementAndGet());
    result.cancel();
    runtime.runPending();

    assertThat(calls).hasValue(0);
    assertThat(result.isCancelled()).isTrue();
  }

  @ParameterizedTest
  @EnumSource(
      value = Stage.class,
      names = {"APPLY", "COMPOSE", "EXCEPTIONALLY"})
  void cancel_onAlreadyCompletedSource_stillRunsQueuedContinuation(Stage stage) {
    Promise<Integer> source = stage.source();

    Promise<Integer> result = stage.attach(Mode.ASYNC, source, () -> 2);
    assertThat(source.cancel()).isFalse();
    runtime.runPending();

    assertThat(result.getNow(null)).isEqualTo(2);
  }

  @ParameterizedTest
  @EnumSource(Mode.class)
  void exceptionally_onCancelledSource_recoversFromCancellation(Mode mode) {
    Promise<String> source = Promise.empty();

    Promise<String> result =
        mode.exceptionally(source, t -> t instanceof CancellationException ? "recovered" : "other");
    source.cancel();
    runtime.runPending();

    assertThat(result.getNow(null)).isEqualTo("recovered");
  }

  @ParameterizedTest
  @MethodSource("modesAndStages")
  void dispatch_rejected_failsPromiseWithRejection(Mode mode, Stage stage) {
    RejectedExecutionException rejection = new RejectedExecutionException("plugin disabled");
    runtime.rejection = rejection;

    Promise<Integer> result = stage.attach(mode, stage.source(), () -> 2);

    assertFailedWith(result, rejection);
  }

  @ParameterizedTest
  @EnumSource(Stage.class)
  void callbackThrows_whenReportingFails_stillFailsPromise(Stage stage) {
    IllegalStateException boom = new IllegalStateException("boom");
    runtime.reportFailure = new IllegalStateException("plugin unset");

    Promise<Integer> result =
        stage.attach(
            Mode.ASYNC,
            stage.source(),
            () -> {
              throw boom;
            });
    runtime.runPending();

    assertFailedWith(result, boom);
    assertThat(runtime.reported)
        .singleElement()
        .isInstanceOf(PromiseChainException.class)
        .extracting(Throwable::getCause)
        .isSameAs(boom);
  }

  @ParameterizedTest
  @EnumSource(Stage.class)
  void cancelAll_taskNotStarted_cancelsPromiseAndSkipsCallback(Stage stage) {
    AtomicInteger calls = new AtomicInteger();

    Promise<Integer> result =
        stage.attach(Mode.ASYNC, stage.source(), () -> calls.incrementAndGet());
    PendingPromises.cancelAll();
    runtime.runPending();

    assertThat(result.isCancelled()).isTrue();
    assertThat(calls).hasValue(0);
  }

  @Test
  void cancelAll_tasksDequeuedDuringCancellation_skipCallbacks() {
    AtomicInteger calls = new AtomicInteger();
    Promise<Integer> first = Promise.supplyingAsync(calls::incrementAndGet);
    Promise<Integer> second = Promise.supplyingAsync(calls::incrementAndGet);

    // Whichever promise is cancelled first, dequeue both tasks before the other is completed.
    for (Promise<Integer> promise : List.of(first, second)) {
      var _ = promise.toCompletableFuture().whenComplete((value, error) -> runtime.runPending());
    }
    PendingPromises.cancelAll();

    assertThat(runtime.queue).isEmpty();
    assertThat(calls).hasValue(0);
    assertThat(first.isCancelled()).isTrue();
    assertThat(second.isCancelled()).isTrue();
  }

  @Test
  void cancelAll_taskAlreadyRunning_completesNormally() {
    Promise<Integer> result =
        Promise.supplyingAsync(() -> {
          PendingPromises.cancelAll();
          return 5;
        });
    runtime.runPending();

    assertThat(result.getNow(null)).isEqualTo(5);
  }

  @Test
  void cancelAll_recoveryStageDispatchedAfterward_stillRuns() {
    Promise<Integer> source = Promise.supplyingAsync(() -> 1);
    Promise<Integer> recovered =
        source.exceptionallyAsync(t -> t instanceof CancellationException ? -1 : 0);

    PendingPromises.cancelAll();
    runtime.runPending();

    assertThat(source.isCancelled()).isTrue();
    assertThat(recovered.getNow(null)).isEqualTo(-1);
  }

  @Test
  void supplyingExceptionallyAsyncUnreported_failure_failsWithoutReporting() {
    IllegalStateException boom = new IllegalStateException("boom");

    Promise<Integer> result =
        Promise.supplyingExceptionallyAsyncUnreported(() -> {
          throw boom;
        });
    runtime.runPending();

    assertFailedWith(result, boom);
    assertThat(runtime.reported).isEmpty();
  }

  @Test
  void cancelAll_unreportedTaskNotStarted_cancelsPromise() {
    AtomicInteger calls = new AtomicInteger();

    Promise<Integer> result =
        Promise.supplyingExceptionallyAsyncUnreported(() -> calls.incrementAndGet());
    PendingPromises.cancelAll();
    runtime.runPending();

    assertThat(result.isCancelled()).isTrue();
    assertThat(calls).hasValue(0);
  }

  @Test
  void cleanup_releasesDonePromisesAndKeepsPendingOnes() throws Exception {
    Promise<Integer> cancelled = Promise.empty();
    cancelled.cancel();
    List<Promise<Integer>> done =
        List.of(
            spy(Promise.completed(1)),
            spy(Promise.exceptionally(new IllegalStateException("boom"))),
            spy(cancelled));
    Promise<Integer> pending = spy(Promise.<Integer>empty());

    CompositeTerminable registry = CompositeTerminable.create();
    done.forEach(registry::bind);
    registry.bind(pending);

    registry.cleanup();
    registry.close();

    for (Promise<Integer> promise : done) {
      verify(promise, never()).close();
    }
    verify(pending).close();
  }

  static Stream<Arguments> modesAndStages() {
    return Arrays.stream(Mode.values())
        .flatMap(mode -> Arrays.stream(Stage.values()).map(stage -> Arguments.of(mode, stage)));
  }

  private static void assertFailedWith(Promise<?> promise, Throwable cause) {
    assertThat(promise.isDone()).isTrue();
    assertThatThrownBy(promise::join)
        .isInstanceOf(CompletionException.class)
        .cause()
        .isSameAs(cause);
  }

  enum Mode {
    SYNC,
    ASYNC,
    DELAYED_SYNC_TICKS,
    DELAYED_SYNC_TIME,
    DELAYED_ASYNC_TICKS,
    DELAYED_ASYNC_TIME;

    <V, U> Promise<U> apply(Promise<V> p, Function<? super V, ? extends U> fn) {
      return switch (this) {
        case SYNC -> p.thenApplySync(fn);
        case ASYNC -> p.thenApplyAsync(fn);
        case DELAYED_SYNC_TICKS -> p.thenApplyDelayedSync(fn, 1);
        case DELAYED_SYNC_TIME -> p.thenApplyDelayedSync(fn, 1, TimeUnit.SECONDS);
        case DELAYED_ASYNC_TICKS -> p.thenApplyDelayedAsync(fn, 1);
        case DELAYED_ASYNC_TIME -> p.thenApplyDelayedAsync(fn, 1, TimeUnit.SECONDS);
      };
    }

    <V, U> Promise<U> compose(Promise<V> p, Function<? super V, ? extends Promise<U>> fn) {
      return switch (this) {
        case SYNC -> p.thenComposeSync(fn);
        case ASYNC -> p.thenComposeAsync(fn);
        case DELAYED_SYNC_TICKS -> p.thenComposeDelayedSync(fn, 1);
        case DELAYED_SYNC_TIME -> p.thenComposeDelayedSync(fn, 1, TimeUnit.SECONDS);
        case DELAYED_ASYNC_TICKS -> p.thenComposeDelayedAsync(fn, 1);
        case DELAYED_ASYNC_TIME -> p.thenComposeDelayedAsync(fn, 1, TimeUnit.SECONDS);
      };
    }

    <V> Promise<V> exceptionally(Promise<V> p, Function<Throwable, ? extends V> fn) {
      return switch (this) {
        case SYNC -> p.exceptionallySync(fn);
        case ASYNC -> p.exceptionallyAsync(fn);
        case DELAYED_SYNC_TICKS -> p.exceptionallyDelayedSync(fn, 1);
        case DELAYED_SYNC_TIME -> p.exceptionallyDelayedSync(fn, 1, TimeUnit.SECONDS);
        case DELAYED_ASYNC_TICKS -> p.exceptionallyDelayedAsync(fn, 1);
        case DELAYED_ASYNC_TIME -> p.exceptionallyDelayedAsync(fn, 1, TimeUnit.SECONDS);
      };
    }

    <V> Promise<V> supply(Promise<V> p, Supplier<V> supplier) {
      return switch (this) {
        case SYNC -> p.supplySync(supplier);
        case ASYNC -> p.supplyAsync(supplier);
        case DELAYED_SYNC_TICKS -> p.supplyDelayedSync(supplier, 1);
        case DELAYED_SYNC_TIME -> p.supplyDelayedSync(supplier, 1, TimeUnit.SECONDS);
        case DELAYED_ASYNC_TICKS -> p.supplyDelayedAsync(supplier, 1);
        case DELAYED_ASYNC_TIME -> p.supplyDelayedAsync(supplier, 1, TimeUnit.SECONDS);
      };
    }

    <V> Promise<V> supplyExceptionally(Promise<V> p, Supplier<V> body) {
      return switch (this) {
        case SYNC -> p.supplyExceptionallySync(body::get);
        case ASYNC -> p.supplyExceptionallyAsync(body::get);
        case DELAYED_SYNC_TICKS -> p.supplyExceptionallyDelayedSync(body::get, 1);
        case DELAYED_SYNC_TIME -> p.supplyExceptionallyDelayedSync(body::get, 1, TimeUnit.SECONDS);
        case DELAYED_ASYNC_TICKS -> p.supplyExceptionallyDelayedAsync(body::get, 1);
        case DELAYED_ASYNC_TIME ->
            p.supplyExceptionallyDelayedAsync(body::get, 1, TimeUnit.SECONDS);
      };
    }
  }

  /** A kind of promise stage, whose callback evaluates the given body to produce its value. */
  enum Stage {
    APPLY,
    COMPOSE,
    EXCEPTIONALLY,
    SUPPLY,
    SUPPLY_EXCEPTIONALLY;

    Promise<Integer> source() {
      return switch (this) {
        case APPLY, COMPOSE -> Promise.completed(1);
        case EXCEPTIONALLY -> Promise.exceptionally(new IllegalStateException("source failed"));
        case SUPPLY, SUPPLY_EXCEPTIONALLY -> Promise.empty();
      };
    }

    Promise<Integer> attach(Mode mode, Promise<Integer> source, Supplier<Integer> body) {
      return switch (this) {
        case APPLY -> mode.apply(source, v -> body.get());
        case COMPOSE -> mode.compose(source, v -> Promise.completed(body.get()));
        case EXCEPTIONALLY -> mode.exceptionally(source, t -> body.get());
        case SUPPLY -> mode.supply(source, body);
        case SUPPLY_EXCEPTIONALLY -> mode.supplyExceptionally(source, body);
      };
    }
  }

  /** Queues every task until {@link #runPending()} so tests control exactly when callbacks run. */
  private static final class QueueingRuntime implements PromiseRuntime {

    private final Deque<Runnable> queue = new ArrayDeque<>();
    private final List<Throwable> reported = new ArrayList<>();
    private RuntimeException rejection;
    private RuntimeException reportFailure;

    private void submit(Runnable task) {
      if (rejection != null) {
        throw rejection;
      }
      queue.add(task);
    }

    void runNext() {
      queue.remove().run();
    }

    void runPending() {
      Runnable task;
      while ((task = queue.poll()) != null) {
        task.run();
      }
    }

    @Override
    public void executeSync(Runnable task) {
      submit(task);
    }

    @Override
    public void executeAsync(Runnable task) {
      submit(task);
    }

    @Override
    public void executeDelayedSync(Runnable task, long delayTicks) {
      submit(task);
    }

    @Override
    public void executeDelayedAsync(Runnable task, long delayTicks) {
      submit(task);
    }

    @Override
    public void executeDelayedAsync(Runnable task, long delay, TimeUnit unit) {
      submit(task);
    }

    @Override
    public void reportError(Throwable error) {
      reported.add(error);
      if (reportFailure != null) {
        throw reportFailure;
      }
    }
  }
}
