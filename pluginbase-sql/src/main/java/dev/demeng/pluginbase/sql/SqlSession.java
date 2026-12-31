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
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import org.intellij.lang.annotations.Language;
import org.jspecify.annotations.Nullable;

/**
 * Synchronous access to one transaction's connection. Use the session only inside the callback. The
 * pool manages commit, rollback and connection lifetime.
 */
public final class SqlSession implements SqlExecutor {

  private final Connection connection;

  SqlSession(final Connection connection) {
    this.connection = connection;
  }

  /** Returns the current connection for direct JDBC work. Leave it open with auto-commit off. */
  public Connection getConnection() {
    return connection;
  }

  @Override
  public void execute(
      @Language("SQL") final String sql, final SqlConsumer<PreparedStatement> preparer)
      throws SQLException {
    try (final PreparedStatement statement = connection.prepareStatement(sql)) {
      preparer.accept(statement);
      statement.execute();
    }
  }

  @Override
  public <R> Optional<R> query(
      @Language("SQL") final String sql,
      final SqlConsumer<PreparedStatement> preparer,
      final SqlFunction<ResultSet, @Nullable R> handler)
      throws SQLException {
    try (final PreparedStatement statement = connection.prepareStatement(sql)) {
      preparer.accept(statement);
      try (final ResultSet result = statement.executeQuery()) {
        return Optional.ofNullable(handler.apply(result));
      }
    }
  }

  @Override
  public int update(
      @Language("SQL") final String sql, final SqlConsumer<PreparedStatement> preparer)
      throws SQLException {
    try (final PreparedStatement statement = connection.prepareStatement(sql)) {
      preparer.accept(statement);
      return statement.executeUpdate();
    }
  }

  @Override
  public long insertReturningKey(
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
        final Object key = keys.getObject(1);
        if (!(key instanceof Number number) || keys.next()) {
          throw new SQLException("Expected one non-null numeric generated key");
        }
        // JDBC getLong can silently round or truncate a key.
        try {
          if (number instanceof Long || number instanceof Integer) {
            return number.longValue();
          }
          if (number instanceof Float || number instanceof Double) {
            return new BigDecimal(number.doubleValue()).longValueExact();
          }
          return new BigDecimal(number.toString()).longValueExact();
        } catch (final ArithmeticException | NumberFormatException ex) {
          throw new SQLException("Generated key must be an exact long", ex);
        }
      }
    }
  }

  @Override
  public int[] executeBatch(final BatchBuilder builder) throws SQLException {
    if (builder.getHandlers().isEmpty()) {
      return new int[0];
    }
    try (final PreparedStatement statement = connection.prepareStatement(builder.getStatement())) {
      for (final SqlConsumer<PreparedStatement> handler : builder.getHandlers()) {
        statement.clearParameters();
        handler.accept(statement);
        statement.addBatch();
      }
      return statement.executeBatch();
    }
  }
}
