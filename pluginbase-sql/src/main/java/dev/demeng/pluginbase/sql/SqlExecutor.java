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

package dev.demeng.pluginbase.sql;

import be.bendem.sqlstreams.util.SqlConsumer;
import be.bendem.sqlstreams.util.SqlFunction;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import org.intellij.lang.annotations.Language;
import org.jspecify.annotations.Nullable;

/**
 * Synchronous statements shared by a pool and a transaction session. Calls close their statements
 * and results and propagate failures, including those from preparers and handlers.
 */
public interface SqlExecutor {

  /** Executes a statement without parameters, discarding any results. */
  default void execute(@Language("SQL") final String statement) throws SQLException {
    execute(statement, stmt -> {});
  }

  /** Executes a prepared statement, discarding any results. */
  void execute(@Language("SQL") String statement, SqlConsumer<PreparedStatement> preparer)
      throws SQLException;

  /** Executes an update without parameters and returns the driver's update count. */
  default int update(@Language("SQL") final String statement) throws SQLException {
    return update(statement, stmt -> {});
  }

  /** Returns the driver's update count, including zero when no rows matched. */
  int update(@Language("SQL") String statement, SqlConsumer<PreparedStatement> preparer)
      throws SQLException;

  /** Runs a query without parameters. The handler advances the result set. */
  default <R> Optional<R> query(
      @Language("SQL") final String query, final SqlFunction<ResultSet, @Nullable R> handler)
      throws SQLException {
    return query(query, stmt -> {}, handler);
  }

  /** The handler advances the result set. Returns empty only when the handler returns null. */
  <R> Optional<R> query(
      @Language("SQL") String query,
      SqlConsumer<PreparedStatement> preparer,
      SqlFunction<ResultSet, @Nullable R> handler)
      throws SQLException;

  /** Runs {@link #insertReturningKey(String, String, SqlConsumer)} without parameters. */
  default long insertReturningKey(@Language("SQL") final String statement, final String keyColumn)
      throws SQLException {
    return insertReturningKey(statement, keyColumn, stmt -> {});
  }

  /**
   * Inserts one row and requests its generated key by column name as stored in the database. MySQL
   * Connector/J and MariaDB Connector/J may ignore the requested name and return the auto-increment
   * ID.
   *
   * @throws SQLException if execution fails or the driver does not report exactly one affected row
   *     and one numeric key in a single column that fits in a long
   */
  long insertReturningKey(
      @Language("SQL") String statement, String keyColumn, SqlConsumer<PreparedStatement> preparer)
      throws SQLException;

  /** Creates a reusable batch whose {@link BatchBuilder#execute()} runs on this executor. */
  default BatchBuilder batch(@Language("SQL") final String statement) {
    return new BatchBuilder(this, statement);
  }

  /** Runs the batch in a transaction and returns the driver's update counts in entry order. */
  int[] executeBatch(BatchBuilder builder) throws SQLException;
}
