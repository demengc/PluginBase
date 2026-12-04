/*
 * MIT License
 *
 * Copyright (c) 2026 Demeng Chen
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

package dev.demeng.pluginbase.sql;

import be.bendem.sqlstreams.SqlStream;
import be.bendem.sqlstreams.util.SqlConsumer;
import be.bendem.sqlstreams.util.SqlFunction;
import com.zaxxer.hikari.HikariDataSource;
import dev.demeng.pluginbase.delegate.Delegates;
import dev.demeng.pluginbase.promise.Promise;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import dev.demeng.pluginbase.terminable.Terminable;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.Callable;
import org.intellij.lang.annotations.Language;
import org.jetbrains.annotations.NotNull;

/**
 * An SQL database with helpers for executing statements, running queries and batching.
 *
 * <p>The helpers come in two modes:
 *
 * <ul>
 *   <li><b>Best-effort</b> ({@code execute}, {@code query}, {@code executeBatch} and their {@code
 *       Async} variants): an {@link SQLException} is logged and swallowed. A failed execution looks
 *       the same as a successful one, and a failed query looks the same as one that found nothing.
 *       An {@link SQLException} never fails the returned promises, but an unchecked exception
 *       thrown by a preparer or handler still does.
 *   <li><b>Strict</b> ({@code executeStrict}, {@code queryStrict}, {@code executeBatchStrict},
 *       {@link #transaction(SqlFunction)} and their {@code Async} variants): every failure is
 *       propagated to the caller, either thrown or as an exceptionally completed promise, and is
 *       not logged. Use these whenever a failure must not be mistaken for success or for missing
 *       data.
 * </ul>
 */
public interface ISql extends Terminable {

  /**
   * Gets the Hikari instance backing the datasource.
   *
   * @return The hikari instance
   */
  @NotNull
  HikariDataSource getHikari();

  /**
   * Gets a connection from the datasource.
   *
   * <p>The connection should be returned once it has been used.
   *
   * @return A connection
   */
  @NotNull
  Connection getConnection() throws SQLException;

  /**
   * Gets a {@link SqlStream} instance for this {@link ISql}.
   *
   * @return An instance of the stream library for this connection
   */
  @NotNull
  SqlStream stream();

  /**
   * Executes a database statement with no preparation, on an asynchronous thread.
   *
   * <p>Best-effort: an {@link SQLException} is logged and does not fail the promise. Use {@link
   * #executeStrictAsync(String)} to observe failures.
   *
   * @param statement The statement to be executed
   * @return A Promise of an asynchronous database execution
   * @see #execute(String) to perform this action synchronously
   */
  @NotNull
  default Promise<Void> executeAsync(@Language("SQL") @NotNull final String statement) {
    return Promise.supplyingAsync(Delegates.runnableToSupplier(() -> this.execute(statement)));
  }

  /**
   * Executes a database statement with no preparation, on the calling thread.
   *
   * <p>Best-effort: an {@link SQLException} is logged and swallowed. Use {@link
   * #executeStrict(String)} to observe failures.
   *
   * @param statement The statement to be executed
   * @see #executeAsync(String) to perform the same action asynchronously
   */
  default void execute(@Language("SQL") @NotNull final String statement) {
    this.execute(statement, stmt -> {});
  }

  /**
   * Executes a database statement with preparation, on an asynchronous thread.
   *
   * <p>Best-effort: an {@link SQLException} is logged and does not fail the promise. Use {@link
   * #executeStrictAsync(String, SqlConsumer)} to observe failures.
   *
   * @param statement The statement to be executed
   * @param preparer The preparation used for this statement
   * @return A Promise of an asynchronous database execution
   * @see #execute(String, SqlConsumer) to perform this action synchronously
   */
  @NotNull
  default Promise<Void> executeAsync(
      @Language("SQL") @NotNull final String statement,
      @NotNull final SqlConsumer<PreparedStatement> preparer) {
    return Promise.supplyingAsync(
        Delegates.runnableToSupplier(() -> this.execute(statement, preparer)));
  }

  /**
   * Executes a database statement with preparation, on the calling thread.
   *
   * <p>Best-effort: an {@link SQLException} is logged and swallowed. Use {@link
   * #executeStrict(String, SqlConsumer)} to observe failures.
   *
   * @param statement The statement to be executed
   * @param preparer The preparation used for this statement
   * @see #executeAsync(String, SqlConsumer) to perform this action asynchronously
   */
  void execute(
      @Language("SQL") @NotNull String statement, @NotNull SqlConsumer<PreparedStatement> preparer);

  /**
   * Executes a database query with no preparation, on an asynchronous thread.
   *
   * <p>Best-effort: the promise completes with {@link Optional#empty()} if the handler returns null
   * <b>or</b> if an {@link SQLException} occurs (which is logged). The two cases cannot be told
   * apart. Use {@link #queryStrictAsync(String, SqlFunction)} when a failed load must not be
   * mistaken for missing data.
   *
   * @param query The query to be executed
   * @param handler The handler for the data returned by the query
   * @param <R> The returned type
   * @return A Promise of an asynchronous database query
   * @see #query(String, SqlFunction) to perform this query synchronously
   */
  @NotNull
  default <R> Promise<Optional<R>> queryAsync(
      @Language("SQL") @NotNull final String query,
      @NotNull final SqlFunction<ResultSet, R> handler) {
    return Promise.supplyingAsync(() -> this.query(query, handler));
  }

  /**
   * Executes a database query with no preparation, on the calling thread.
   *
   * <p>Best-effort: returns {@link Optional#empty()} if the handler returns null <b>or</b> if an
   * {@link SQLException} occurs (which is logged). The two cases cannot be told apart. Use {@link
   * #queryStrict(String, SqlFunction)} when a failed load must not be mistaken for missing data.
   *
   * @param query The query to be executed
   * @param handler The handler for the data returned by the query
   * @param <R> The returned type
   * @return The results of the database query
   * @see #queryAsync(String, SqlFunction) to perform this query asynchronously
   */
  @NotNull
  default <R> Optional<R> query(
      @Language("SQL") @NotNull final String query,
      @NotNull final SqlFunction<ResultSet, R> handler) {
    return this.query(query, stmt -> {}, handler);
  }

  /**
   * Executes a database query with preparation, on an asynchronous thread.
   *
   * <p>Best-effort: the promise completes with {@link Optional#empty()} if the handler returns null
   * <b>or</b> if an {@link SQLException} occurs (which is logged). The two cases cannot be told
   * apart. Use {@link #queryStrictAsync(String, SqlConsumer, SqlFunction)} when a failed load must
   * not be mistaken for missing data.
   *
   * @param query The query to be executed
   * @param preparer The preparation used for this statement
   * @param handler The handler for the data returned by the query
   * @param <R> The returned type
   * @return A Promise of an asynchronous database query
   * @see #query(String, SqlConsumer, SqlFunction) to perform this query synchronously
   */
  @NotNull
  default <R> Promise<Optional<R>> queryAsync(
      @Language("SQL") @NotNull final String query,
      @NotNull final SqlConsumer<PreparedStatement> preparer,
      @NotNull final SqlFunction<ResultSet, R> handler) {
    return Promise.supplyingAsync(() -> this.query(query, preparer, handler));
  }

  /**
   * Executes a database query with preparation, on the calling thread.
   *
   * <p>Best-effort: returns {@link Optional#empty()} if the handler returns null <b>or</b> if an
   * {@link SQLException} occurs (which is logged). The two cases cannot be told apart. Use {@link
   * #queryStrict(String, SqlConsumer, SqlFunction)} when a failed load must not be mistaken for
   * missing data.
   *
   * @param query The query to be executed
   * @param preparer The preparation used for this statement
   * @param handler The handler for the data returned by the query
   * @param <R> The returned type
   * @return The results of the database query
   * @see #queryAsync(String, SqlConsumer, SqlFunction) to perform this query asynchronously
   */
  @NotNull
  <R> Optional<R> query(
      @Language("SQL") @NotNull String query,
      @NotNull SqlConsumer<PreparedStatement> preparer,
      @NotNull SqlFunction<ResultSet, R> handler);

  /**
   * Executes a batched database execution, on an asynchronous thread.
   *
   * <p>Best-effort: see {@link #executeBatch(BatchBuilder)}. An {@link SQLException} does not fail
   * the promise. Use {@link #executeBatchStrictAsync(BatchBuilder)} for an atomic batch that
   * reports failures.
   *
   * <p>The batch is copied when this method is called, so changing or resetting the builder
   * afterward does not affect this execution.
   *
   * @param builder The builder to be used.
   * @return A Promise of an asynchronous batched database execution
   * @see #executeBatch(BatchBuilder) to perform this action synchronously
   */
  @NotNull
  default Promise<Void> executeBatchAsync(@NotNull final BatchBuilder builder) {
    final BatchBuilder snapshot = builder.snapshot();
    return Promise.supplyingAsync(Delegates.runnableToSupplier(() -> this.executeBatch(snapshot)));
  }

  /**
   * Executes a batched database execution, on the calling thread.
   *
   * <p>Best-effort: an {@link SQLException} is logged and swallowed, and update counts are
   * discarded. The batch runs with the connection's default auto-commit setting, so it is not
   * atomic: depending on the driver, entries before (or even after) a failing one may remain
   * applied. Use {@link #executeBatchStrict(BatchBuilder)} for an atomic batch that reports
   * failures.
   *
   * <p>Note that proper implementations of this method should determine if the provided {@link
   * BatchBuilder} is actually worth of being a batched statement. For instance, a BatchBuilder with
   * only one handler can safely be referred to {@link #execute(String, SqlConsumer)}
   *
   * @param builder The builder to be used.
   * @see #executeBatchAsync(BatchBuilder) to perform this action asynchronously
   */
  void executeBatch(@NotNull BatchBuilder builder);

  /**
   * Executes a database statement with no preparation, on the calling thread, propagating any
   * failure.
   *
   * @param statement The statement to be executed
   * @throws SQLException If acquiring a connection, preparing or executing the statement fails
   * @see #executeStrictAsync(String) to perform this action asynchronously
   */
  default void executeStrict(@Language("SQL") @NotNull final String statement) throws SQLException {
    this.executeStrict(statement, stmt -> {});
  }

  /**
   * Executes a database statement with preparation, on the calling thread, propagating any failure.
   *
   * @param statement The statement to be executed
   * @param preparer The preparation used for this statement
   * @throws SQLException If acquiring a connection, preparing, binding or executing the statement
   *     fails
   * @see #executeStrictAsync(String, SqlConsumer) to perform this action asynchronously
   */
  default void executeStrict(
      @Language("SQL") @NotNull final String statement,
      @NotNull final SqlConsumer<PreparedStatement> preparer)
      throws SQLException {
    try (final Connection connection = this.getConnection();
        final PreparedStatement stmt = connection.prepareStatement(statement)) {
      preparer.accept(stmt);
      stmt.execute();
    }
  }

  /**
   * Executes a database statement with no preparation, on an asynchronous thread, propagating any
   * failure.
   *
   * <p>If the execution fails, the promise completes exceptionally with the cause. Failures are not
   * logged, so attach a handler (for example {@link Promise#exceptionallySync}).
   *
   * @param statement The statement to be executed
   * @return A Promise that completes once the statement has executed
   * @see #executeStrict(String) to perform this action synchronously
   */
  @NotNull
  default Promise<Void> executeStrictAsync(@Language("SQL") @NotNull final String statement) {
    return this.executeStrictAsync(statement, stmt -> {});
  }

  /**
   * Executes a database statement with preparation, on an asynchronous thread, propagating any
   * failure.
   *
   * <p>If the execution fails, the promise completes exceptionally with the cause. Failures are not
   * logged, so attach a handler (for example {@link Promise#exceptionallySync}).
   *
   * @param statement The statement to be executed
   * @param preparer The preparation used for this statement
   * @return A Promise that completes once the statement has executed
   * @see #executeStrict(String, SqlConsumer) to perform this action synchronously
   */
  @NotNull
  default Promise<Void> executeStrictAsync(
      @Language("SQL") @NotNull final String statement,
      @NotNull final SqlConsumer<PreparedStatement> preparer) {
    return supplyStrictAsync(
        () -> {
          this.executeStrict(statement, preparer);
          return null;
        });
  }

  /**
   * Executes a database query with no preparation, on the calling thread, propagating any failure.
   *
   * @param query The query to be executed
   * @param handler The handler for the data returned by the query
   * @param <R> The returned type
   * @return The handler's result, or {@link Optional#empty()} only if the handler returned null
   * @throws SQLException If acquiring a connection, preparing or executing the query, or the
   *     handler fails
   * @see #queryStrictAsync(String, SqlFunction) to perform this query asynchronously
   */
  @NotNull
  default <R> Optional<R> queryStrict(
      @Language("SQL") @NotNull final String query,
      @NotNull final SqlFunction<ResultSet, R> handler)
      throws SQLException {
    return this.queryStrict(query, stmt -> {}, handler);
  }

  /**
   * Executes a database query with preparation, on the calling thread, propagating any failure.
   *
   * @param query The query to be executed
   * @param preparer The preparation used for this statement
   * @param handler The handler for the data returned by the query
   * @param <R> The returned type
   * @return The handler's result, or {@link Optional#empty()} only if the handler returned null
   * @throws SQLException If acquiring a connection, preparing, binding or executing the query, or
   *     the handler fails
   * @see #queryStrictAsync(String, SqlConsumer, SqlFunction) to perform this query asynchronously
   */
  @NotNull
  default <R> Optional<R> queryStrict(
      @Language("SQL") @NotNull final String query,
      @NotNull final SqlConsumer<PreparedStatement> preparer,
      @NotNull final SqlFunction<ResultSet, R> handler)
      throws SQLException {
    try (final Connection connection = this.getConnection();
        final PreparedStatement stmt = connection.prepareStatement(query)) {
      preparer.accept(stmt);
      try (final ResultSet result = stmt.executeQuery()) {
        return Optional.ofNullable(handler.apply(result));
      }
    }
  }

  /**
   * Executes a database query with no preparation, on an asynchronous thread, propagating any
   * failure.
   *
   * <p>If the query fails, the promise completes exceptionally with the cause, so {@link
   * Optional#empty()} only ever means the handler returned null. Failures are not logged, so attach
   * a handler (for example {@link Promise#exceptionallySync}).
   *
   * @param query The query to be executed
   * @param handler The handler for the data returned by the query
   * @param <R> The returned type
   * @return A Promise of the handler's result
   * @see #queryStrict(String, SqlFunction) to perform this query synchronously
   */
  @NotNull
  default <R> Promise<Optional<R>> queryStrictAsync(
      @Language("SQL") @NotNull final String query,
      @NotNull final SqlFunction<ResultSet, R> handler) {
    return supplyStrictAsync(() -> this.queryStrict(query, handler));
  }

  /**
   * Executes a database query with preparation, on an asynchronous thread, propagating any failure.
   *
   * <p>If the query fails, the promise completes exceptionally with the cause, so {@link
   * Optional#empty()} only ever means the handler returned null. Failures are not logged, so attach
   * a handler (for example {@link Promise#exceptionallySync}).
   *
   * @param query The query to be executed
   * @param preparer The preparation used for this statement
   * @param handler The handler for the data returned by the query
   * @param <R> The returned type
   * @return A Promise of the handler's result
   * @see #queryStrict(String, SqlConsumer, SqlFunction) to perform this query synchronously
   */
  @NotNull
  default <R> Promise<Optional<R>> queryStrictAsync(
      @Language("SQL") @NotNull final String query,
      @NotNull final SqlConsumer<PreparedStatement> preparer,
      @NotNull final SqlFunction<ResultSet, R> handler) {
    return supplyStrictAsync(() -> this.queryStrict(query, preparer, handler));
  }

  /**
   * Executes a batch atomically, on the calling thread, propagating any failure.
   *
   * <p>All entries run in a single {@linkplain #transaction(SqlFunction) transaction}: either every
   * entry is committed or, if any step fails, the whole batch is rolled back.
   *
   * @param builder The builder to be used
   * @return The update counts reported by the driver, one per entry in order (empty if the builder
   *     has no entries)
   * @throws SQLException If acquiring a connection, preparing, binding or executing any entry, or
   *     committing fails
   * @see #executeBatchStrictAsync(BatchBuilder) to perform this action asynchronously
   */
  default int @NotNull [] executeBatchStrict(@NotNull final BatchBuilder builder)
      throws SQLException {
    if (builder.getHandlers().isEmpty()) {
      return new int[0];
    }

    return this.transaction(
        connection -> {
          try (final PreparedStatement stmt = connection.prepareStatement(builder.getStatement())) {
            for (final SqlConsumer<PreparedStatement> handler : builder.getHandlers()) {
              handler.accept(stmt);
              stmt.addBatch();
            }
            return stmt.executeBatch();
          }
        });
  }

  /**
   * Executes a batch atomically, on an asynchronous thread, propagating any failure.
   *
   * <p>See {@link #executeBatchStrict(BatchBuilder)}. If the batch fails, it is rolled back and the
   * promise completes exceptionally with the cause. Failures are not logged, so attach a handler
   * (for example {@link Promise#exceptionallySync}).
   *
   * <p>The batch is copied when this method is called, so changing or resetting the builder
   * afterward does not affect this execution.
   *
   * @param builder The builder to be used
   * @return A Promise of the update counts, one per entry in order
   * @see #executeBatchStrict(BatchBuilder) to perform this action synchronously
   */
  @NotNull
  default Promise<int[]> executeBatchStrictAsync(@NotNull final BatchBuilder builder) {
    final BatchBuilder snapshot = builder.snapshot();
    return supplyStrictAsync(() -> this.executeBatchStrict(snapshot));
  }

  /**
   * Runs work in a single transaction, on the calling thread.
   *
   * <p>The work receives one connection with auto-commit disabled and should do all of its
   * statements on that connection; it must not close the connection or change its auto-commit
   * setting. If the work returns normally, the transaction is committed. If the work or the commit
   * throws anything, the transaction is rolled back and the original exception is rethrown, with
   * any rollback failure attached as suppressed. The connection's previous auto-commit setting is
   * restored afterward and the connection is then closed.
   *
   * @param work The work to run, returning a result (or null if there is nothing to return)
   * @param <R> The result type
   * @return The work's result
   * @throws SQLException If acquiring the connection, the work, committing or restoring auto-commit
   *     fails
   * @see #transactionAsync(SqlFunction) to perform this action asynchronously
   */
  default <R> R transaction(@NotNull final SqlFunction<Connection, R> work) throws SQLException {
    try (final Connection connection = this.getConnection()) {
      final boolean autoCommit = connection.getAutoCommit();
      connection.setAutoCommit(false);

      final R result;
      try {
        result = work.apply(connection);
        connection.commit();
      } catch (final Throwable ex) {
        try {
          connection.rollback();
        } catch (final SQLException rollbackEx) {
          ex.addSuppressed(rollbackEx);
        }
        try {
          connection.setAutoCommit(autoCommit);
        } catch (final SQLException restoreEx) {
          ex.addSuppressed(restoreEx);
        }
        throw ex;
      }

      connection.setAutoCommit(autoCommit);
      return result;
    }
  }

  /**
   * Runs work in a single transaction, on an asynchronous thread.
   *
   * <p>See {@link #transaction(SqlFunction)}. If the transaction fails, it is rolled back and the
   * promise completes exceptionally with the cause. Failures are not logged, so attach a handler
   * (for example {@link Promise#exceptionallySync}).
   *
   * @param work The work to run, returning a result (or null if there is nothing to return)
   * @param <R> The result type
   * @return A Promise of the work's result
   * @see #transaction(SqlFunction) to perform this action synchronously
   */
  @NotNull
  default <R> Promise<R> transactionAsync(@NotNull final SqlFunction<Connection, R> work) {
    return supplyStrictAsync(() -> this.transaction(work));
  }

  /**
   * Gets a {@link BatchBuilder} for the provided statement.
   *
   * @param statement the statement to prepare for batching.
   * @return a BatchBuilder
   */
  @NotNull
  BatchBuilder batch(@Language("SQL") @NotNull String statement);

  /**
   * Runs the task on the async executor and completes the returned promise with its result or
   * exception. Unlike {@link Promise#supplyingExceptionallyAsync(Callable)}, failures are not
   * logged, because strict callers handle them, and completion does not depend on the plugin being
   * available for logging. If the executor rejects the task, the promise completes exceptionally
   * with the rejection.
   */
  @NotNull
  @SuppressWarnings("FutureReturnValueIgnored")
  private static <T> Promise<T> supplyStrictAsync(@NotNull final Callable<T> task) {
    final Promise<T> promise = Promise.empty();
    try {
      BaseExecutors.asyncBase()
          .execute(
              () -> {
                final T result;
                try {
                  result = task.call();
                } catch (final Throwable ex) {
                  promise.supplyException(ex);
                  return;
                }
                promise.supply(result);
              });
    } catch (final RuntimeException rejected) {
      promise.supplyException(rejected);
    }
    return promise;
  }
}
