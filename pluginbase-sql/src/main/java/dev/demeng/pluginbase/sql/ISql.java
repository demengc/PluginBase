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
import dev.demeng.pluginbase.promise.Promise;
import dev.demeng.pluginbase.terminable.Terminable;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import org.intellij.lang.annotations.Language;
import org.jspecify.annotations.Nullable;

/**
 * A SQL connection pool. Each operation borrows a connection. Synchronous calls throw on failure,
 * and asynchronous calls complete their promises exceptionally without logging the failure.
 */
public interface ISql extends SqlExecutor, Terminable {

  /** Returns the data source backing this pool. */
  HikariDataSource getHikari();

  /**
   * Borrows a pooled connection. Close it after use.
   *
   * <p>Wrappers must expose the Hikari proxy via {@code unwrap} or {@code
   * getMetaData().getConnection()} so failed transactions can evict it. If eviction fails, the
   * connection can remain checked out until pool shutdown.
   */
  Connection getConnection() throws SQLException;

  /** Provides SQL streams backed by this pool. */
  SqlStream stream();

  @Override
  default void execute(
      @Language("SQL") final String statement, final SqlConsumer<PreparedStatement> preparer)
      throws SQLException {
    try (final Connection connection = getConnection()) {
      new SqlSession(connection).execute(statement, preparer);
    }
  }

  /** Runs {@link #execute(String)} asynchronously. */
  default Promise<Void> executeAsync(@Language("SQL") final String statement) {
    return executeAsync(statement, stmt -> {});
  }

  /** Runs {@link #execute(String, SqlConsumer)} asynchronously. */
  default Promise<Void> executeAsync(
      @Language("SQL") final String statement, final SqlConsumer<PreparedStatement> preparer) {
    return Promise.supplyingExceptionallyAsyncUnreported(() -> {
      execute(statement, preparer);
      return null;
    });
  }

  @Override
  default int update(
      @Language("SQL") final String statement, final SqlConsumer<PreparedStatement> preparer)
      throws SQLException {
    try (final Connection connection = getConnection()) {
      return new SqlSession(connection).update(statement, preparer);
    }
  }

  /** Runs {@link #update(String)} asynchronously. */
  default Promise<Integer> updateAsync(@Language("SQL") final String statement) {
    return updateAsync(statement, stmt -> {});
  }

  /** Runs {@link #update(String, SqlConsumer)} asynchronously. */
  default Promise<Integer> updateAsync(
      @Language("SQL") final String statement, final SqlConsumer<PreparedStatement> preparer) {
    return Promise.supplyingExceptionallyAsyncUnreported(() -> update(statement, preparer));
  }

  @Override
  default <R> Optional<R> query(
      @Language("SQL") final String query,
      final SqlConsumer<PreparedStatement> preparer,
      final SqlFunction<ResultSet, @Nullable R> handler)
      throws SQLException {
    try (final Connection connection = getConnection()) {
      return new SqlSession(connection).query(query, preparer, handler);
    }
  }

  /** Runs {@link #query(String, SqlFunction)} asynchronously. */
  default <R> Promise<Optional<R>> queryAsync(
      @Language("SQL") final String query, final SqlFunction<ResultSet, @Nullable R> handler) {
    return queryAsync(query, stmt -> {}, handler);
  }

  /** Runs {@link #query(String, SqlConsumer, SqlFunction)} asynchronously. */
  default <R> Promise<Optional<R>> queryAsync(
      @Language("SQL") final String query,
      final SqlConsumer<PreparedStatement> preparer,
      final SqlFunction<ResultSet, @Nullable R> handler) {
    return Promise.supplyingExceptionallyAsyncUnreported(() -> query(query, preparer, handler));
  }

  /** Runs the insert in a transaction so a failure reading the key triggers rollback. */
  @Override
  default long insertReturningKey(
      @Language("SQL") final String statement,
      final String keyColumn,
      final SqlConsumer<PreparedStatement> preparer)
      throws SQLException {
    return transaction(session -> session.insertReturningKey(statement, keyColumn, preparer));
  }

  /** Runs {@link #insertReturningKey(String, String)} asynchronously. */
  default Promise<Long> insertReturningKeyAsync(
      @Language("SQL") final String statement, final String keyColumn) {
    return insertReturningKeyAsync(statement, keyColumn, stmt -> {});
  }

  /** Runs {@link #insertReturningKey(String, String, SqlConsumer)} asynchronously. */
  default Promise<Long> insertReturningKeyAsync(
      @Language("SQL") final String statement,
      final String keyColumn,
      final SqlConsumer<PreparedStatement> preparer) {
    return Promise.supplyingExceptionallyAsyncUnreported(
        () -> insertReturningKey(statement, keyColumn, preparer));
  }

  @Override
  default int[] executeBatch(final BatchBuilder builder) throws SQLException {
    if (builder.getHandlers().isEmpty()) {
      return new int[0];
    }
    return transaction(session -> session.executeBatch(builder));
  }

  /** Copies the entries at submission so the builder can be reset immediately afterward. */
  default Promise<int[]> executeBatchAsync(final BatchBuilder builder) {
    final BatchBuilder snapshot = builder.snapshot();
    return Promise.supplyingExceptionallyAsyncUnreported(() -> executeBatch(snapshot));
  }

  /**
   * Runs work in a single transaction on the calling thread. Use the supplied {@link SqlSession}
   * for all statements. PluginBase commits when the callback returns and restores auto-commit after
   * a successful commit or rollback.
   *
   * <p>If the callback or commit throws, PluginBase attempts rollback and rethrows the original
   * exception with cleanup failures suppressed. If rollback or restoring auto-commit fails,
   * PluginBase requests eviction of the connection. A failure restoring auto-commit after a
   * successful commit propagates even though the writes have committed.
   *
   * @param work The work to run, returning a result (or null if there is nothing to return)
   * @param <R> The result type
   * @return The work's result, or null if the work returned null
   * @throws SQLException If acquiring the connection, the work, committing or restoring auto-commit
   *     fails
   * @see #transactionAsync(SqlFunction) to perform this action asynchronously
   */
  default <R extends @Nullable Object> R transaction(final SqlFunction<SqlSession, R> work)
      throws SQLException {
    final Connection connection = this.getConnection();
    final R result;
    boolean evictOnFailure = false;
    try {
      final boolean autoCommit = connection.getAutoCommit();
      connection.setAutoCommit(false);
      evictOnFailure = true;

      try {
        result = work.apply(new SqlSession(connection));
        connection.commit();
      } catch (final Throwable ex) {
        try {
          connection.rollback();
          connection.setAutoCommit(autoCommit);
          evictOnFailure = false;
        } catch (final Throwable cleanupEx) {
          suppress(ex, cleanupEx);
        }
        throw ex;
      }

      connection.setAutoCommit(autoCommit);
    } catch (final Throwable ex) {
      try {
        if (evictOnFailure) {
          // close() can commit pending writes or recycle a connection still in manual-commit mode.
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
   * Runs {@link #transaction(SqlFunction)} asynchronously. Failures complete the promise
   * exceptionally without logging.
   *
   * @param work The work to run, returning a result
   * @param <R> The result type
   * @return A Promise of the work's result
   * @see #transaction(SqlFunction) to perform this action synchronously
   */
  default <R> Promise<R> transactionAsync(final SqlFunction<SqlSession, R> work) {
    return Promise.supplyingExceptionallyAsyncUnreported(() -> transaction(work));
  }
}
