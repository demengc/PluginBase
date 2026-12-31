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
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.intellij.lang.annotations.Language;
import org.jspecify.annotations.Nullable;

/**
 * Strict statements on a caller-owned connection, including one supplied by {@link
 * ISql#transaction}. Each call closes its statement and results and propagates failures. The caller
 * controls auto-commit, commit, rollback and connection lifetime.
 */
public final class SqlStatements {

  private SqlStatements() {}

  /** Executes a statement, discarding any results. */
  public static void execute(
      final Connection connection,
      @Language("SQL") final String sql,
      final SqlConsumer<PreparedStatement> preparer)
      throws SQLException {
    try (final PreparedStatement statement = connection.prepareStatement(sql)) {
      preparer.accept(statement);
      statement.execute();
    }
  }

  /** Returns the handler's value, including null. The handler advances the result set itself. */
  public static <R extends @Nullable Object> R query(
      final Connection connection,
      @Language("SQL") final String sql,
      final SqlConsumer<PreparedStatement> preparer,
      final SqlFunction<ResultSet, R> handler)
      throws SQLException {
    try (final PreparedStatement statement = connection.prepareStatement(sql)) {
      preparer.accept(statement);
      try (final ResultSet result = statement.executeQuery()) {
        return handler.apply(result);
      }
    }
  }

  /** Returns the driver's update count, including zero when no rows matched. */
  public static int update(
      final Connection connection,
      @Language("SQL") final String sql,
      final SqlConsumer<PreparedStatement> preparer)
      throws SQLException {
    try (final PreparedStatement statement = connection.prepareStatement(sql)) {
      preparer.accept(statement);
      return statement.executeUpdate();
    }
  }

  /**
   * Inserts one row and requests its generated numeric key by column name.
   *
   * @param keyColumn The generated column name as stored in the database
   * @throws SQLException if execution fails or the driver does not report exactly one affected row
   *     and one non-null key in a single column
   */
  public static long insertReturningKey(
      final Connection connection,
      @Language("SQL") final String sql,
      final String keyColumn,
      final SqlConsumer<PreparedStatement> preparer)
      throws SQLException {
    if (keyColumn.isBlank()) {
      throw new IllegalArgumentException("Expected a generated key column name");
    }
    try (final PreparedStatement statement =
        connection.prepareStatement(sql, new String[] {keyColumn})) {
      preparer.accept(statement);
      final int count = statement.executeUpdate();
      if (count != 1) {
        throw new SQLException("Expected one inserted row, got " + count);
      }
      try (final ResultSet keys = statement.getGeneratedKeys()) {
        if (!keys.next() || keys.getMetaData().getColumnCount() != 1) {
          throw new SQLException("Expected one generated key column in one row");
        }
        final long key = keys.getLong(1);
        if (keys.wasNull() || keys.next()) {
          throw new SQLException("Expected one non-null generated key");
        }
        return key;
      }
    }
  }
}
