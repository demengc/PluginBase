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
import com.zaxxer.hikari.pool.ProxyConnection;
import dev.demeng.pluginbase.delegate.Delegates;
import dev.demeng.pluginbase.promise.Promise;
import dev.demeng.pluginbase.terminable.Terminable;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.Callable;
import org.intellij.lang.annotations.Language;
import org.jspecify.annotations.Nullable;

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
  HikariDataSource getHikari();

  /**
   * Gets a connection from the datasource.
   *
   * <p>The connection should be returned once it has been used.
   *
   * @return A connection
   */
  Connection getConnection() throws SQLException;

  /**
   * Gets a {@link SqlStream} instance for this {@link ISql}.
   *
   * @return An instance of the stream library for this connection
   */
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
  default Promise<Void> executeAsync(@Language("SQL") final String statement) {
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
  default void execute(@Language("SQL") final String statement) {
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
  default Promise<Void> executeAsync(
      @Language("SQL") final String statement, final SqlConsumer<PreparedStatement> preparer) {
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
  void execute(@Language("SQL") String statement, SqlConsumer<PreparedStatement> preparer);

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
  default <R> Promise<Optional<R>> queryAsync(
      @Language("SQL") final String query, final SqlFunction<ResultSet, R> handler) {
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
  default <R> Optional<R> query(
      @Language("SQL") final String query, final SqlFunction<ResultSet, R> handler) {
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
  default <R> Promise<Optional<R>> queryAsync(
      @Language("SQL") final String query,
      final SqlConsumer<PreparedStatement> preparer,
      final SqlFunction<ResultSet, R> handler) {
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
  <R> Optional<R> query(
      @Language("SQL") String query,
      SqlConsumer<PreparedStatement> preparer,
      SqlFunction<ResultSet, R> handler);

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
  default Promise<Void> executeBatchAsync(final BatchBuilder builder) {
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
  void executeBatch(BatchBuilder builder);

  /**
   * Executes a database statement with no preparation, on the calling thread, propagating any
   * failure.
   *
   * @param statement The statement to be executed
   * @throws SQLException If acquiring a connection, preparing or executing the statement fails
   * @see #executeStrictAsync(String) to perform this action asynchronously
   */
  default void executeStrict(@Language("SQL") final String statement) throws SQLException {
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
      @Language("SQL") final String statement, final SqlConsumer<PreparedStatement> preparer)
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
  default Promise<Void> executeStrictAsync(@Language("SQL") final String statement) {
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
  default Promise<Void> executeStrictAsync(
      @Language("SQL") final String statement, final SqlConsumer<PreparedStatement> preparer) {
    return supplyStrictAsync(() -> {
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
  default <R> Optional<R> queryStrict(
      @Language("SQL") final String query, final SqlFunction<ResultSet, R> handler)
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
  default <R> Optional<R> queryStrict(
      @Language("SQL") final String query,
      final SqlConsumer<PreparedStatement> preparer,
      final SqlFunction<ResultSet, R> handler)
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
  default <R> Promise<Optional<R>> queryStrictAsync(
      @Language("SQL") final String query, final SqlFunction<ResultSet, R> handler) {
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
  default <R> Promise<Optional<R>> queryStrictAsync(
      @Language("SQL") final String query,
      final SqlConsumer<PreparedStatement> preparer,
      final SqlFunction<ResultSet, R> handler) {
    return supplyStrictAsync(() -> this.queryStrict(query, preparer, handler));
  }

  /**
   * Executes a batch atomically, on the calling thread, propagating any failure.
   *
   * <p>All entries run in a single {@linkplain #transaction(SqlFunction) transaction}. If an entry
   * or the commit fails, rollback is attempted for the whole batch.
   *
   * @param builder The builder to be used
   * @return The update counts reported by the driver, one per entry in order (empty if the builder
   *     has no entries)
   * @throws SQLException If acquiring a connection, preparing, binding or executing any entry, or
   *     committing fails
   * @see #executeBatchStrictAsync(BatchBuilder) to perform this action asynchronously
   */
  default int[] executeBatchStrict(final BatchBuilder builder) throws SQLException {
    if (builder.getHandlers().isEmpty()) {
      return new int[0];
    }

    return this.transaction(connection -> {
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
   * <p>See {@link #executeBatchStrict(BatchBuilder)}. If the batch fails, the promise completes
   * exceptionally with the cause. Failures are not logged, so attach a handler (for example {@link
   * Promise#exceptionallySync}).
   *
   * <p>The batch is copied when this method is called, so changing or resetting the builder
   * afterward does not affect this execution.
   *
   * @param builder The builder to be used
   * @return A Promise of the update counts, one per entry in order
   * @see #executeBatchStrict(BatchBuilder) to perform this action synchronously
   */
  default Promise<int[]> executeBatchStrictAsync(final BatchBuilder builder) {
    final BatchBuilder snapshot = builder.snapshot();
    return supplyStrictAsync(() -> this.executeBatchStrict(snapshot));
  }

  /**
   * Runs work in a single transaction, on the calling thread.
   *
   * <p>The work receives one connection with auto-commit disabled and should do all of its
   * statements on that connection; it must not close the connection or change its auto-commit
   * setting. If the work returns normally, the transaction is committed. If the work or the commit
   * throws anything, rollback is attempted and the original exception is rethrown. After a
   * successful commit or rollback, the previous auto-commit setting is restored before closing the
   * connection. If rollback fails, its failure is attached as suppressed and eviction replaces
   * normal connection close, which could commit pending writes when resetting auto-commit.
   *
   * <p>Connection wrappers must expose the Hikari proxy through JDBC unwrapping or their database
   * metadata for eviction. If eviction fails, the connection is deliberately left checked out until
   * pool shutdown to prevent reuse.
   *
   * @param work The work to run, returning a result (or null if there is nothing to return)
   * @param <R> The result type
   * @return The work's result, or null if the work returned null
   * @throws SQLException If acquiring the connection, the work, committing or restoring auto-commit
   *     fails
   * @see #transactionAsync(SqlFunction) to perform this action asynchronously
   */
  default <R extends @Nullable Object> R transaction(final SqlFunction<Connection, R> work)
      throws SQLException {
    final Connection connection = this.getConnection();
    final R result;
    boolean rollbackFailed = false;
    try {
      final boolean autoCommit = connection.getAutoCommit();
      connection.setAutoCommit(false);

      try {
        result = work.apply(connection);
        connection.commit();
      } catch (final Throwable ex) {
        try {
          connection.rollback();
        } catch (final Throwable rollbackEx) {
          rollbackFailed = true;
          suppress(ex, rollbackEx);
          throw ex;
        }
        try {
          connection.setAutoCommit(autoCommit);
        } catch (final Throwable restoreEx) {
          suppress(ex, restoreEx);
        }
        throw ex;
      }

      connection.setAutoCommit(autoCommit);
    } catch (final Throwable ex) {
      try {
        if (rollbackFailed) {
          // Even during shutdown, close() can reset auto-commit and commit pending writes.
          this.getHikari().evictConnection(hikariConnection(connection));
        } else {
          connection.close();
        }
      } catch (final Throwable cleanupEx) {
        suppress(ex, cleanupEx);
      }
      throw ex;
    }
    connection.close();
    return result;
  }

  private static ProxyConnection hikariConnection(final Connection connection) throws SQLException {
    if (connection instanceof ProxyConnection proxy) {
      return proxy;
    }
    if (connection.isWrapperFor(ProxyConnection.class)) {
      return connection.unwrap(ProxyConnection.class);
    }
    // Forwarding wrappers may delegate unwrap straight through Hikari to the driver.
    if (connection.getMetaData().getConnection() instanceof ProxyConnection proxy) {
      return proxy;
    }
    throw new SQLException("Cannot evict connection because its wrapper hides the Hikari proxy");
  }

  @SuppressWarnings("ReferenceEquality") // Throwable rejects self-suppression by identity.
  private static void suppress(final Throwable failure, final Throwable cleanupFailure) {
    if (failure != cleanupFailure) {
      failure.addSuppressed(cleanupFailure);
    }
  }

  /**
   * Runs work in a single transaction, on an asynchronous thread.
   *
   * <p>See {@link #transaction(SqlFunction)}. If the transaction fails, the promise completes
   * exceptionally with the cause. Failures are not logged, so attach a handler (for example {@link
   * Promise#exceptionallySync}).
   *
   * @param work The work to run, returning a result
   * @param <R> The result type
   * @return A Promise of the work's result
   * @see #transaction(SqlFunction) to perform this action synchronously
   */
  default <R> Promise<R> transactionAsync(final SqlFunction<Connection, R> work) {
    return supplyStrictAsync(() -> this.transaction(work));
  }

  /**
   * Gets a {@link BatchBuilder} for the provided statement.
   *
   * @param statement the statement to prepare for batching.
   * @return a BatchBuilder
   */
  BatchBuilder batch(@Language("SQL") String statement);

  /**
   * Runs the task on the async executor and completes the returned promise with its result or
   * exception. Unlike {@link Promise#supplyingExceptionallyAsync(Callable)}, failures are not
   * logged, because strict callers handle them. If the executor rejects the task, the promise
   * completes exceptionally with the rejection.
   */
  private static <T> Promise<T> supplyStrictAsync(final Callable<T> task) {
    return Promise.supplyingExceptionallyAsyncUnreported(task);
  }
}
