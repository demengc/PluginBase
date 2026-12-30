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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

/**
 * Tracks pending promises and futures awaiting the server thread.
 *
 * <p>The server scheduler drops a plugin's queued tasks when the plugin is disabled, and the
 * framework cancels its own scheduled tasks during shutdown. Without intervention, promises waiting
 * on those tasks would never complete. {@link #cancelAll()} cancels them instead.
 */
@ApiStatus.Internal
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PendingPromises {

  private static final Set<BasePromise<?>> PENDING = ConcurrentHashMap.newKeySet();
  private static final Set<CompletableFuture<?>> SERVER_FUTURES = ConcurrentHashMap.newKeySet();

  /** Tracks the actual scheduled stage so cancellation prevents its queued action from running. */
  public static <T extends @Nullable Object> CompletableFuture<T> track(
      final CompletableFuture<T> future) {
    return track(future, SERVER_FUTURES);
  }

  /** Tracks a future until completion in the registry for its shutdown phase. */
  @SuppressWarnings("UndefinedEquals") // Registration and cleanup use the same future instance.
  public static <T extends @Nullable Object> CompletableFuture<T> track(
      final CompletableFuture<T> future, final Set<CompletableFuture<?>> pending) {
    pending.add(future);
    var _ = future.whenComplete((value, error) -> pending.remove(future));
    return future;
  }

  static void add(final BasePromise<?> promise) {
    PENDING.add(promise);
  }

  /** Only the first of task execution, rejection and shutdown can claim a pending promise. */
  static boolean claim(final BasePromise<?> promise) {
    return PENDING.remove(promise);
  }

  /**
   * Cancels tracked server futures and promises whose tasks have not started. A cancelled task that
   * starts later does nothing. Running tasks are not interrupted.
   *
   * <p>Dependent stages react as they would to any failure: most complete exceptionally, and
   * recovery stages such as {@link Promise#exceptionallyAsync} are dispatched normally. Those new
   * tasks are not cancelled by this call.
   */
  public static void cancelAll() {
    final List<BasePromise<?>> snapshot = new ArrayList<>(PENDING);
    final var futures = List.copyOf(SERVER_FUTURES);
    // Claim the whole batch before completing any promise, since completion can run callbacks.
    snapshot.removeIf(promise -> !claim(promise));

    for (final var future : futures) {
      future.cancel(false);
    }
    for (final BasePromise<?> promise : snapshot) {
      promise.completeExceptionally(
          new CancellationException("The plugin was disabled before the promise's task ran."));
    }
  }
}
