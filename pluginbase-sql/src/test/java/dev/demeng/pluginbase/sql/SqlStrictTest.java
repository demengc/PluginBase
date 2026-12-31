package dev.demeng.pluginbase.sql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import be.bendem.sqlstreams.util.SqlConsumer;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.pool.ProxyConnection;
import dev.demeng.pluginbase.promise.Promise;
import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;

class SqlStrictTest {

  private static final String INSERT = "INSERT INTO players (id, name) VALUES (?, ?)";

  private static SqlConsumer<PreparedStatement> row(final int id, final String name) {
    return stmt -> {
      stmt.setInt(1, id);
      stmt.setString(2, name);
    };
  }

  private static Throwable failureOf(final Promise<?> promise) {
    final Throwable thrown = catchThrowable(() -> promise.get(10, TimeUnit.SECONDS));
    assertThat(thrown).isInstanceOf(ExecutionException.class);
    return thrown.getCause();
  }

  @Nested
  class AgainstH2 {

    private Sql sql;

    @BeforeEach
    void setUp() throws SQLException {
      final HikariConfig config = new HikariConfig();
      config.setJdbcUrl("jdbc:h2:mem:" + UUID.randomUUID());
      config.setMaximumPoolSize(2);
      sql = Sql.open(config);
      sql.executeStrict("CREATE TABLE players (id INT PRIMARY KEY, name VARCHAR(16) NOT NULL)");
    }

    @AfterEach
    void tearDown() {
      sql.close();
    }

    private int countRows() throws SQLException {
      return sql.queryStrict(
              "SELECT COUNT(*) FROM players",
              rs -> {
                rs.next();
                return rs.getInt(1);
              })
          .orElseThrow();
    }

    @Test
    void callerOwnsTheTransactionAcrossStatements() throws SQLException {
      sql.executeStrict(
          "CREATE TABLE items (owner_id BIGINT DEFAULT 42, id BIGINT GENERATED ALWAYS AS IDENTITY,"
              + " name VARCHAR)");
      try (final Connection connection = sql.getConnection()) {
        connection.setAutoCommit(false);
        final long id =
            SqlStatements.insertReturningKey(
                connection,
                "INSERT INTO items (name) VALUES (?)",
                "id",
                stmt -> stmt.setString(1, "a"));
        assertThat(id).isOne();
        final String update = "UPDATE items SET name = 'b' WHERE id = ?";
        assertThat(SqlStatements.update(connection, update, stmt -> stmt.setLong(1, id))).isOne();
        assertThat(SqlStatements.update(connection, update, stmt -> stmt.setLong(1, id + 1)))
            .isZero();
        final String name =
            SqlStatements.query(
                connection,
                "SELECT name FROM items WHERE id = ?",
                stmt -> stmt.setLong(1, id),
                rs -> rs.next() ? rs.getString(1) : null);
        assertThat(name).isEqualTo("b");
        assertThat(connection.getAutoCommit()).isFalse();
        connection.rollback();
      }
      assertThat(sql.queryStrict("SELECT * FROM items", ResultSet::next)).contains(false);
    }

    @Test
    void multipleInsertedRowsRollBackTheTransaction() throws SQLException {
      sql.executeStrict(
          "CREATE TABLE items (id BIGINT GENERATED ALWAYS AS IDENTITY, name VARCHAR)");
      assertThatThrownBy(() ->
              sql.transaction(connection ->
                  SqlStatements.insertReturningKey(
                      connection,
                      "INSERT INTO items (name) VALUES ('a'), ('b')",
                      "id",
                      stmt -> {})))
          .isInstanceOf(SQLException.class)
          .hasMessageContaining("Expected one inserted row, got 2");
      assertThat(sql.queryStrict("SELECT * FROM items", ResultSet::next)).contains(false);
    }

    @Test
    void nullGeneratedKeyFailsTheTransaction() throws SQLException {
      sql.executeStrict("CREATE TABLE items (id BIGINT, name VARCHAR)");
      assertThatThrownBy(() ->
              sql.transaction(connection ->
                  SqlStatements.insertReturningKey(
                      connection,
                      "INSERT INTO items (name) VALUES (?)",
                      "id",
                      stmt -> stmt.setString(1, "a"))))
          .isInstanceOf(SQLException.class)
          .hasMessageContaining("non-null generated key");
      assertThat(sql.queryStrict("SELECT * FROM items", ResultSet::next)).contains(false);
    }

    @Test
    void queryStrictReturnsEmptyOnlyWhenHandlerReturnsNull() throws SQLException {
      sql.executeStrict(INSERT, row(1, "alice"));

      final Optional<String> found =
          sql.queryStrict(
              "SELECT name FROM players WHERE id = ?",
              stmt -> stmt.setInt(1, 1),
              rs -> rs.next() ? rs.getString(1) : null);
      final Optional<String> missing =
          sql.queryStrict(
              "SELECT name FROM players WHERE id = ?",
              stmt -> stmt.setInt(1, 2),
              rs -> rs.next() ? rs.getString(1) : null);

      assertThat(found).contains("alice");
      assertThat(missing).isEmpty();
    }

    @Test
    void prepareFailurePropagates() {
      final String badSql = "INSERT INTO missing_table (id) VALUES (1)";

      assertThatThrownBy(() -> sql.executeStrict(badSql)).isInstanceOf(SQLException.class);
      assertThat(failureOf(sql.executeStrictAsync(badSql))).isInstanceOf(SQLException.class);
      assertThat(failureOf(sql.queryStrictAsync("SELECT * FROM missing_table", rs -> 1)))
          .isInstanceOf(SQLException.class);
    }

    @Test
    void executeFailurePropagates() throws SQLException {
      sql.executeStrict(INSERT, row(1, "alice"));

      assertThatThrownBy(() -> sql.executeStrict(INSERT, row(1, "bob")))
          .isInstanceOf(SQLException.class);
      assertThat(failureOf(sql.executeStrictAsync(INSERT, row(1, "bob"))))
          .isInstanceOf(SQLException.class);
    }

    @Test
    void mapperFailurePropagates() throws SQLException {
      sql.executeStrict(INSERT, row(1, "alice"));
      final String query = "SELECT name FROM players WHERE id = ?";

      assertThatThrownBy(() ->
              sql.queryStrict(
                  query,
                  stmt -> stmt.setInt(1, 1),
                  rs -> {
                    rs.next();
                    return rs.getInt("no_such_column");
                  }))
          .isInstanceOf(SQLException.class);
      assertThat(
              failureOf(
                  sql.queryStrictAsync(
                      query,
                      stmt -> stmt.setInt(1, 1),
                      rs -> {
                        rs.next();
                        return rs.getInt("no_such_column");
                      })))
          .isInstanceOf(SQLException.class);
    }

    @Test
    void strictBatchCommitsAllEntriesAndReturnsUpdateCounts() throws SQLException {
      final BatchBuilder batch =
          sql.batch(INSERT).batch(row(1, "alice")).batch(row(2, "bob")).batch(row(3, "carol"));

      assertThat(sql.executeBatchStrict(batch)).containsExactly(1, 1, 1);
      assertThat(countRows()).isEqualTo(3);
    }

    @Test
    void strictBatchRollsBackEarlierEntriesWhenOneFails() throws SQLException {
      final BatchBuilder batch =
          sql.batch(INSERT)
              .batch(row(1, "alice"))
              .batch(row(2, "bob"))
              .batch(row(1, "duplicate"))
              .batch(row(3, "carol"));

      assertThatThrownBy(() -> sql.executeBatchStrict(batch))
          .isInstanceOf(BatchUpdateException.class);
      assertThat(countRows()).isZero();

      assertThat(failureOf(sql.executeBatchStrictAsync(batch)))
          .isInstanceOf(BatchUpdateException.class);
      assertThat(countRows()).isZero();
    }

    @Test
    void strictAsyncBatchRunsEntriesAsSubmitted() throws Exception {
      final CountDownLatch bound = new CountDownLatch(1);
      final CountDownLatch changed = new CountDownLatch(1);
      final BatchBuilder batch = blockingBatch(bound, changed);

      final Promise<int[]> result = sql.executeBatchStrictAsync(batch);
      changeWhileRunning(batch, bound, changed);

      assertThat(result.get(10, TimeUnit.SECONDS)).containsExactly(1, 1);
      assertThat(names()).containsExactly("alice", "bob");
    }

    @Test
    void bestEffortAsyncBatchRunsEntriesAsSubmitted() throws Exception {
      final CountDownLatch bound = new CountDownLatch(1);
      final CountDownLatch changed = new CountDownLatch(1);
      final BatchBuilder batch = blockingBatch(bound, changed);

      final Promise<Void> result = sql.executeBatchAsync(batch);
      changeWhileRunning(batch, bound, changed);

      result.get(10, TimeUnit.SECONDS);
      assertThat(names()).containsExactly("alice", "bob");
    }

    /**
     * Creates a two-entry batch whose first entry signals {@code bound} and then waits for {@code
     * changed}, so the builder can be changed while the batch is running.
     */
    private BatchBuilder blockingBatch(final CountDownLatch bound, final CountDownLatch changed) {
      return sql.batch(INSERT)
          .batch(stmt -> {
            bound.countDown();
            try {
              changed.await(10, TimeUnit.SECONDS);
            } catch (final InterruptedException ex) {
              Thread.currentThread().interrupt();
            }
            row(1, "alice").accept(stmt);
          })
          .batch(row(2, "bob"));
    }

    private static void changeWhileRunning(
        final BatchBuilder batch, final CountDownLatch bound, final CountDownLatch changed)
        throws InterruptedException {
      assertThat(bound.await(10, TimeUnit.SECONDS)).isTrue();
      batch.reset().batch(row(3, "carol"));
      changed.countDown();
    }

    private List<String> names() throws SQLException {
      return sql.queryStrict(
              "SELECT name FROM players ORDER BY id",
              rs -> {
                final List<String> names = new ArrayList<>();
                while (rs.next()) {
                  names.add(rs.getString(1));
                }
                return names;
              })
          .orElseThrow();
    }

    @Test
    void transactionRollsBackAndRethrowsWhenWorkFails() throws SQLException {
      final IllegalStateException failure = new IllegalStateException("boom");

      assertThatThrownBy(() ->
              sql.transaction(connection -> {
                try (PreparedStatement stmt = connection.prepareStatement(INSERT)) {
                  row(1, "alice").accept(stmt);
                  stmt.execute();
                }
                throw failure;
              }))
          .isSameAs(failure);
      assertThat(countRows()).isZero();
    }

    private Connection driverConnection() throws SQLException {
      return DriverManager.getConnection(sql.getHikari().getJdbcUrl());
    }

    private HikariDataSource singleConnectionPool(final Connection first) throws SQLException {
      final DataSource driver = mock(DataSource.class);
      when(driver.getConnection()).thenReturn(first).thenAnswer(call -> driverConnection());

      final HikariConfig config = new HikariConfig();
      config.setDataSource(driver);
      config.setMaximumPoolSize(1);
      config.setConnectionTimeout(2000);
      return new HikariDataSource(config);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedRollbackDoesNotCommitOrLeakPendingWritesToTheNextBorrower(final boolean wrapped)
        throws SQLException {
      final Connection broken = mock(Connection.class, delegatesTo(driverConnection()));
      final SQLException rollbackFailure = new SQLException("rollback failed");
      doThrow(rollbackFailure).when(broken).rollback();
      try (final Sql pool =
          new Sql(singleConnectionPool(broken)) {
            @Override
            public Connection getConnection() throws SQLException {
              final Connection connection = super.getConnection();
              return wrapped ? mock(Connection.class, delegatesTo(connection)) : connection;
            }
          }) {
        final SQLException failure = new SQLException("work failed");
        assertThatThrownBy(() ->
                pool.transaction(connection -> {
                  assertThat(mockingDetails(connection).isMock()).isEqualTo(wrapped);
                  try (PreparedStatement stmt = connection.prepareStatement(INSERT)) {
                    row(1, "alice").accept(stmt);
                    stmt.execute();
                  }
                  throw failure;
                }))
            .isSameAs(failure)
            .hasSuppressedException(rollbackFailure);

        verify(broken).rollback();
        verify(broken, never()).setAutoCommit(true);
        assertThat(countRows()).isZero();
        try (final Connection next = pool.getConnection()) {
          assertThat(next.getAutoCommit()).isTrue();
          assertThat(next.unwrap(Connection.class)).isNotSameAs(broken);
        }
      }
    }

    @Test
    void failedCommitAndRollbackWithSameCauseDoNotTriggerProxyReset() throws SQLException {
      final Connection broken = mock(Connection.class, delegatesTo(driverConnection()));
      final SQLException failure = new SQLException("connection lost");
      doThrow(failure).when(broken).commit();
      doThrow(failure).when(broken).rollback();
      try (final Sql pool = new Sql(singleConnectionPool(broken))) {
        final Throwable thrown = catchThrowable(() -> pool.transaction(c -> null));
        assertThat(thrown).isSameAs(failure);
        assertThat(thrown.getSuppressed()).isEmpty();
        verify(broken).rollback();
        verify(broken, never()).setAutoCommit(true);
      }
    }

    @Test
    void failedRollbackDoesNotCommitUntrackedWritesWhenShutdownSkipsEviction() throws SQLException {
      try (final Connection physical = driverConnection()) {
        final Connection broken = mock(Connection.class, delegatesTo(physical));
        final SQLException rollbackFailure = new SQLException("rollback failed");
        doThrow(rollbackFailure).when(broken).rollback();
        try (final HikariDataSource pool = singleConnectionPool(broken)) {
          // Once shutdown starts, Hikari ignores evictConnection on outstanding loans.
          final HikariDataSource closing = mock(HikariDataSource.class);
          final Connection borrowed = pool.getConnection();
          when(closing.getConnection()).thenReturn(borrowed);
          final Sql database = new Sql(closing);
          final SQLException failure = new SQLException("work failed");
          final Throwable thrown =
              catchThrowable(() ->
                  database.transaction(connection -> {
                    try (PreparedStatement stmt =
                        connection.unwrap(Connection.class).prepareStatement(INSERT)) {
                      row(1, "alice").accept(stmt);
                      stmt.execute();
                    }
                    throw failure;
                  }));

          assertThat(thrown).isSameAs(failure);
          assertThat(thrown.getSuppressed()).containsExactly(rollbackFailure);
          verify(closing).evictConnection(borrowed);
          verify(broken, never()).setAutoCommit(true);
          assertThat(countRows()).isZero();
        }
      }
    }
  }

  @Nested
  class AgainstMockedDataSource {

    private final HikariDataSource source = mock(HikariDataSource.class);
    private final Sql sql = new Sql(source);

    @ParameterizedTest
    @CsvSource({"0, 1, 1", "2, 1, 1", "1, 0, 1", "1, 2, 1", "1, 1, 2"})
    void insertRequiresOneAffectedRowAndOneKey(
        final int count, final int keyRows, final int keyColumns) throws SQLException {
      final Connection connection = mock(Connection.class);
      final PreparedStatement statement = mock(PreparedStatement.class);
      final ResultSet keys = mock(ResultSet.class);
      final ResultSetMetaData metadata = mock(ResultSetMetaData.class);
      when(connection.prepareStatement(INSERT, new String[] {"id"})).thenReturn(statement);
      when(statement.executeUpdate()).thenReturn(count);
      when(statement.getGeneratedKeys()).thenReturn(keys);
      when(keys.next()).thenReturn(keyRows > 0, keyRows == 2, false);
      when(keys.getMetaData()).thenReturn(metadata);
      when(metadata.getColumnCount()).thenReturn(keyColumns);
      when(keys.getLong(1)).thenReturn(42L);

      assertThatThrownBy(
              () -> SqlStatements.insertReturningKey(connection, INSERT, "id", row(1, "alice")))
          .isInstanceOf(SQLException.class)
          .hasMessageContaining("Expected one");
      verify(statement).close();
    }

    @Test
    void handlerFailureClosesOnlyTheQueryResources() throws SQLException {
      final Connection connection = mock(Connection.class);
      final PreparedStatement statement = mock(PreparedStatement.class);
      final ResultSet rows = mock(ResultSet.class);
      when(connection.prepareStatement("SELECT 1")).thenReturn(statement);
      when(statement.executeQuery()).thenReturn(rows);
      final SQLException failure = new SQLException("mapping failed");

      assertThatThrownBy(() ->
              SqlStatements.query(
                  connection,
                  "SELECT 1",
                  stmt -> {},
                  rs -> {
                    throw failure;
                  }))
          .isSameAs(failure);
      verify(rows).close();
      verify(statement).close();
      verify(connection, never()).close();
      verify(connection, never()).rollback();
      verify(connection, never()).commit();
    }

    @Test
    void connectionAcquisitionFailurePropagates() throws SQLException {
      final SQLException unavailable = new SQLTransientConnectionException("pool exhausted");
      when(source.getConnection()).thenThrow(unavailable);

      assertThatThrownBy(() -> sql.executeStrict("DELETE FROM players")).isSameAs(unavailable);
      assertThatThrownBy(() -> sql.queryStrict("SELECT 1", rs -> 1)).isSameAs(unavailable);
      assertThatThrownBy(() -> sql.executeBatchStrict(sql.batch(INSERT).batch(row(1, "alice"))))
          .isSameAs(unavailable);
      assertThat(failureOf(sql.executeStrictAsync("DELETE FROM players"))).isSameAs(unavailable);
      assertThat(failureOf(sql.queryStrictAsync("SELECT 1", rs -> 1))).isSameAs(unavailable);
      assertThat(failureOf(sql.transactionAsync(connection -> null))).isSameAs(unavailable);
    }

    @Test
    void transactionPreservesCommitFailureWhenRollbackAndEvictionFail() throws SQLException {
      final Connection connection = mock(Connection.class);
      final ProxyConnection proxy = mock(ProxyConnection.class);
      when(connection.isWrapperFor(ProxyConnection.class)).thenReturn(true);
      when(connection.unwrap(ProxyConnection.class)).thenReturn(proxy);
      when(source.getConnection()).thenReturn(connection);
      when(connection.getAutoCommit()).thenReturn(true);
      final SQLException failure = new SQLException("connection lost");
      doThrow(failure).when(connection).commit();
      doThrow(failure).when(connection).rollback();
      final IllegalStateException evictionFailure = new IllegalStateException("eviction failed");
      doThrow(evictionFailure).when(source).evictConnection(proxy);

      assertThatThrownBy(() -> sql.transaction(c -> null))
          .isSameAs(failure)
          .hasSuppressedException(evictionFailure);

      final InOrder order = inOrder(connection, source);
      order.verify(connection).setAutoCommit(false);
      order.verify(connection).commit();
      order.verify(connection).rollback();
      order.verify(source).evictConnection(proxy);
      verify(connection, never()).close();
      verify(connection, never()).setAutoCommit(true);
    }
  }
}
