/*
 * MIT License
 *
 * Copyright (c) lucko (Luck) <luck@lucko.me>
 * Copyright (c) lucko/helper contributors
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

package dev.demeng.pluginbase.delegate;

import dev.demeng.pluginbase.exceptions.BaseException;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/** A collection of utility methods for delegating Java 8 functions. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Delegates {

  /**
   * Wraps a {@link Runnable} as a {@link Consumer}. The consumer ignores its argument and simply
   * runs the delegate.
   *
   * @param runnable the runnable to wrap
   * @param <T> the type of the consumer's argument
   * @return a consumer that delegates to the given runnable
   */
  public static <T> Consumer<T> runnableToConsumer(final Runnable runnable) {
    return new RunnableToConsumer<>(runnable);
  }

  /**
   * Wraps a {@link Runnable} as a {@link Supplier Supplier&lt;Void&gt;}. Runs the delegate and
   * returns {@code null}.
   *
   * @param runnable the runnable to wrap
   * @return a supplier that runs the delegate and always returns {@code null}
   */
  public static Supplier<Void> runnableToSupplier(final Runnable runnable) {
    return new RunnableToSupplier<>(runnable);
  }

  /**
   * Wraps a {@link Callable} as a {@link Supplier}. Any checked exception thrown by the callable is
   * rethrown wrapped in a {@link BaseException}; unchecked exceptions propagate as-is.
   *
   * @param callable the callable to wrap
   * @param <T> the type of the supplied value
   * @return a supplier that delegates to the given callable
   * @throws BaseException if the callable throws a checked exception
   */
  public static <T> Supplier<T> callableToSupplier(final Callable<T> callable) {
    return new CallableToSupplier<>(callable);
  }

  /**
   * Wraps a {@link Consumer} as a {@link BiConsumer} that applies the consumer to the first
   * argument, ignoring the second.
   *
   * @param consumer the consumer to wrap
   * @param <T> the type of the first argument
   * @param <U> the type of the second argument (ignored)
   * @return a bi-consumer that delegates to the given consumer using the first argument
   */
  public static <T, U> BiConsumer<T, U> consumerToBiConsumerFirst(final Consumer<T> consumer) {
    return new ConsumerToBiConsumerFirst<>(consumer);
  }

  /**
   * Wraps a {@link Consumer} as a {@link BiConsumer} that applies the consumer to the second
   * argument, ignoring the first.
   *
   * @param consumer the consumer to wrap
   * @param <T> the type of the first argument (ignored)
   * @param <U> the type of the second argument
   * @return a bi-consumer that delegates to the given consumer using the second argument
   */
  public static <T, U> BiConsumer<T, U> consumerToBiConsumerSecond(final Consumer<U> consumer) {
    return new ConsumerToBiConsumerSecond<>(consumer);
  }

  /**
   * Wraps a {@link Predicate} as a {@link BiPredicate} that tests the first argument, ignoring the
   * second.
   *
   * @param predicate the predicate to wrap
   * @param <T> the type of the first argument
   * @param <U> the type of the second argument (ignored)
   * @return a bi-predicate that delegates to the given predicate using the first argument
   */
  public static <T, U> BiPredicate<T, U> predicateToBiPredicateFirst(final Predicate<T> predicate) {
    return new PredicateToBiPredicateFirst<>(predicate);
  }

  /**
   * Wraps a {@link Predicate} as a {@link BiPredicate} that tests the second argument, ignoring the
   * first.
   *
   * @param predicate the predicate to wrap
   * @param <T> the type of the first argument (ignored)
   * @param <U> the type of the second argument
   * @return a bi-predicate that delegates to the given predicate using the second argument
   */
  public static <T, U> BiPredicate<T, U> predicateToBiPredicateSecond(
      final Predicate<U> predicate) {
    return new PredicateToBiPredicateSecond<>(predicate);
  }

  /**
   * Wraps a {@link Consumer} as a {@link Function}. Applies the consumer to the argument and
   * returns {@code null}.
   *
   * @param consumer the consumer to wrap
   * @param <T> the type of the function's argument
   * @param <U> the declared return type of the function (always {@code null} at runtime)
   * @return a function that delegates to the given consumer and always returns {@code null}
   */
  public static <T, U> Function<T, @Nullable U> consumerToFunction(final Consumer<T> consumer) {
    return new ConsumerToFunction<>(consumer);
  }

  /**
   * Wraps a {@link Runnable} as a {@link Function}. Runs the delegate, ignores the argument, and
   * returns {@code null}.
   *
   * @param runnable the runnable to wrap
   * @param <T> the type of the function's argument (ignored)
   * @param <U> the declared return type of the function (always {@code null} at runtime)
   * @return a function that delegates to the given runnable and always returns {@code null}
   */
  public static <T, U> Function<T, @Nullable U> runnableToFunction(final Runnable runnable) {
    return new RunnableToFunction<>(runnable);
  }

  private abstract static class AbstractDelegate<T> implements Delegate<T> {

    final T delegate;

    AbstractDelegate(final T delegate) {
      this.delegate = delegate;
    }

    @Override
    public T getDelegate() {
      return delegate;
    }
  }

  private static final class RunnableToConsumer<T> extends AbstractDelegate<Runnable>
      implements Consumer<T> {

    RunnableToConsumer(final Runnable delegate) {
      super(delegate);
    }

    @Override
    public void accept(final T t) {
      delegate.run();
    }
  }

  private static final class CallableToSupplier<T> extends AbstractDelegate<Callable<T>>
      implements Supplier<T> {

    CallableToSupplier(final Callable<T> delegate) {
      super(delegate);
    }

    @Override
    public T get() {
      try {
        return delegate.call();
      } catch (final RuntimeException ex) {
        throw ex;
      } catch (final Exception ex) {
        throw new BaseException(ex);
      }
    }
  }

  private static final class RunnableToSupplier<T> extends AbstractDelegate<Runnable>
      implements Supplier<T> {

    RunnableToSupplier(final Runnable delegate) {
      super(delegate);
    }

    @Override
    public @Nullable T get() {
      delegate.run();
      return null;
    }
  }

  private static final class ConsumerToBiConsumerFirst<T, U> extends AbstractDelegate<Consumer<T>>
      implements BiConsumer<T, U> {

    ConsumerToBiConsumerFirst(final Consumer<T> delegate) {
      super(delegate);
    }

    @Override
    public void accept(final T t, final U u) {
      delegate.accept(t);
    }
  }

  private static final class ConsumerToBiConsumerSecond<T, U> extends AbstractDelegate<Consumer<U>>
      implements BiConsumer<T, U> {

    ConsumerToBiConsumerSecond(final Consumer<U> delegate) {
      super(delegate);
    }

    @Override
    public void accept(final T t, final U u) {
      delegate.accept(u);
    }
  }

  private static final class PredicateToBiPredicateFirst<T, U>
      extends AbstractDelegate<Predicate<T>> implements BiPredicate<T, U> {

    PredicateToBiPredicateFirst(final Predicate<T> delegate) {
      super(delegate);
    }

    @Override
    public boolean test(final T t, final U u) {
      return delegate.test(t);
    }
  }

  private static final class PredicateToBiPredicateSecond<T, U>
      extends AbstractDelegate<Predicate<U>> implements BiPredicate<T, U> {

    PredicateToBiPredicateSecond(final Predicate<U> delegate) {
      super(delegate);
    }

    @Override
    public boolean test(final T t, final U u) {
      return delegate.test(u);
    }
  }

  private static final class ConsumerToFunction<T, R> extends AbstractDelegate<Consumer<T>>
      implements Function<T, @Nullable R> {

    ConsumerToFunction(final Consumer<T> delegate) {
      super(delegate);
    }

    @Override
    public @Nullable R apply(final T t) {
      delegate.accept(t);
      return null;
    }
  }

  private static final class RunnableToFunction<T, R> extends AbstractDelegate<Runnable>
      implements Function<T, @Nullable R> {

    RunnableToFunction(final Runnable delegate) {
      super(delegate);
    }

    @Override
    public @Nullable R apply(final T t) {
      delegate.run();
      return null;
    }
  }
}
