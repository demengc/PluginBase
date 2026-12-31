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
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.demeng.pluginbase.Common;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.Getter;
import org.intellij.lang.annotations.Language;
import org.jspecify.annotations.Nullable;

/**
 * Represents an SQL database. Contains several useful utilities such as quickly querying and
 * executing (prepared) statements as well as initializing the database with optimal settings.
 */
public class Sql implements ISql {

  public static final String MYSQL_DRIVER = "com.mysql.cj.jdbc.Driver";

  /**
   * The JDBC URL used when none is given. It leaves TLS to the driver's default, which encrypts the
   * connection if the server offers TLS but does not verify the server's identity. Enable the
   * {@code ssl} option of {@link SqlCredentials} to require verified TLS.
   */
  public static final String DEFAULT_JDBC_URL = "jdbc:mysql://{host}:{port}/{database}";

  private static final AtomicInteger POOL_COUNTER = new AtomicInteger(0);

  private static final int MAXIMUM_POOL_SIZE = (Runtime.getRuntime().availableProcessors() * 2) + 1;
  private static final int MINIMUM_IDLE = Math.min(MAXIMUM_POOL_SIZE, 10);

  private static final long MAX_LIFETIME = TimeUnit.MINUTES.toMillis(30);
  private static final long CONNECTION_TIMEOUT = TimeUnit.SECONDS.toMillis(10);

  @Getter private final HikariDataSource source;
  @Getter private final SqlStream stream;

  /**
   * Opens a new pool using the supplied configuration. HikariCP applies its usual validation and
   * defaults. PluginBase adds no MySQL properties or pool settings and does not access Bukkit.
   *
   * @param config The HikariCP configuration for the new pool
   * @return The SQL manager that owns the pool. Call {@link #close()} to shut it down.
   * @throws IllegalArgumentException if auto-commit is disabled, since writes outside a transaction
   *     rely on it
   */
  public static Sql open(final HikariConfig config) {
    if (!config.isAutoCommit()) {
      throw new IllegalArgumentException("Sql requires auto-commit to be enabled");
    }

    final HikariDataSource source = new HikariDataSource(config);
    try {
      return new Sql(source);
    } catch (final RuntimeException | Error ex) {
      source.close();
      throw ex;
    }
  }

  /**
   * Creates a new SQL database manager instance with the optimized settings. Initializes a new
   * Hikari data source and SQL stream.
   *
   * <p>The default JDBC URL uses TLS only if the server offers it, and never verifies the server.
   * That does not stop an attacker who can intercept the connection, so it is only suitable for a
   * database on the same machine or a trusted private network. For any other database, enable the
   * {@code ssl} option of {@link SqlCredentials} so that the connection is always encrypted and the
   * server's certificate and host name are verified.
   *
   * @param driverClass The driver class name (ex. com.mysql.cj.jdbc.Driver)
   * @param jdbcUrl The JDBC URL, or null for the default URL
   * @param credentials The database credentials
   */
  public Sql(
      @Nullable final String driverClass,
      @Nullable final String jdbcUrl,
      final SqlCredentials credentials) {

    final HikariConfig hikari = createConfig(driverClass, jdbcUrl, credentials);
    hikari.setPoolName(Common.getName() + "-" + POOL_COUNTER.getAndIncrement());

    this.source = new HikariDataSource(hikari);
    this.stream = SqlStream.connect(this.source);
  }

  /**
   * Creates a configuration with PluginBase's pool sizes, maximum lifetime and connection timeout.
   * Set the JDBC URL or data source before calling {@link #open(HikariConfig)}.
   *
   * @return A new configuration without a driver, credentials or database-specific properties
   */
  public static HikariConfig createConfig() {
    final HikariConfig hikari = new HikariConfig();
    hikari.setMaximumPoolSize(MAXIMUM_POOL_SIZE);
    hikari.setMinimumIdle(MINIMUM_IDLE);
    hikari.setMaxLifetime(MAX_LIFETIME);
    hikari.setConnectionTimeout(CONNECTION_TIMEOUT);
    return hikari;
  }

  /**
   * Creates the credentials-based constructor's configuration without assigning a pool name.
   * Includes the pool settings from {@link #createConfig()} and MySQL properties even when a custom
   * driver or URL is supplied. URL placeholders are replaced literally, so supply any required
   * escaping. Use {@link SqlDriver} for driver-specific URLs and properties.
   *
   * @param driverClass The driver class name, or null for {@link #MYSQL_DRIVER}
   * @param jdbcUrl The JDBC URL, or null for {@link #DEFAULT_JDBC_URL}
   * @param credentials The credentials used for authentication and URL placeholders
   * @return A new configuration to customize before calling {@link #open(HikariConfig)}
   */
  public static HikariConfig createConfig(
      @Nullable final String driverClass,
      @Nullable final String jdbcUrl,
      final SqlCredentials credentials) {

    final HikariConfig hikari = createConfig();

    hikari.setDriverClassName(Objects.requireNonNullElse(driverClass, MYSQL_DRIVER));
    hikari.setJdbcUrl(
        Objects.requireNonNullElse(jdbcUrl, DEFAULT_JDBC_URL)
            .replace("{host}", credentials.getHost())
            .replace("{port}", "" + credentials.getPort())
            .replace("{database}", credentials.getDatabase()));

    hikari.setUsername(credentials.getUser());
    hikari.setPassword(credentials.getPassword());
    configureMySql(hikari, credentials.isSsl());
    hikari.addDataSourceProperty("socketTimeout", String.valueOf(TimeUnit.SECONDS.toMillis(30)));
    return hikari;
  }

  static void configureMySql(final HikariConfig hikari, final boolean ssl) {
    final Map<String, String> properties = new HashMap<>();
    properties.put("characterEncoding", "utf8");
    properties.put("cachePrepStmts", "true");
    properties.put("prepStmtCacheSize", "250");
    properties.put("prepStmtCacheSqlLimit", "2048");
    properties.put("useServerPrepStmts", "true");
    properties.put("useLocalSessionState", "true");
    properties.put("rewriteBatchedStatements", "true");
    properties.put("cacheResultSetMetadata", "true");
    properties.put("cacheServerConfiguration", "true");
    properties.put("elideSetAutoCommits", "true");
    properties.put("maintainTimeStats", "false");
    properties.put("alwaysSendSetIsolation", "false");
    properties.put("cacheCallableStmts", "true");

    if (ssl) {
      properties.put("sslMode", "VERIFY_IDENTITY");
    }

    for (final Map.Entry<String, String> property : properties.entrySet()) {
      hikari.addDataSourceProperty(property.getKey(), property.getValue());
    }
  }

  /**
   * Creates a new SQL database manager backed by an existing data source.
   *
   * @param source The data source, which this instance closes when it is closed
   */
  Sql(final HikariDataSource source) {
    this.source = source;
    this.stream = SqlStream.connect(source);
  }

  @Override
  public HikariDataSource getHikari() {
    return this.source;
  }

  @Override
  public Connection getConnection() throws SQLException {
    return Objects.requireNonNull(this.source.getConnection(), "Connection is null");
  }

  @Override
  public SqlStream stream() {
    return this.stream;
  }

  @Override
  public void execute(
      @Language("SQL") final String statement, final SqlConsumer<PreparedStatement> preparer) {
    try {
      this.executeStrict(statement, preparer);
    } catch (final SQLException ex) {
      Common.error(ex, "Failed to execute SQL statement.", false);
    }
  }

  @Override
  public <R> Optional<R> query(
      @Language("SQL") final String query,
      final SqlConsumer<PreparedStatement> preparer,
      final SqlFunction<ResultSet, R> handler) {
    try {
      return this.queryStrict(query, preparer, handler);
    } catch (final SQLException ex) {
      Common.error(ex, "Failed to query SQL statement.", false);
      return Optional.empty();
    }
  }

  @Override
  public void executeBatch(final BatchBuilder builder) {

    if (builder.getHandlers().isEmpty()) {
      return;
    }

    if (builder.getHandlers().size() == 1) {
      this.execute(builder.getStatement(), builder.getHandlers().iterator().next());
      return;
    }

    try (final Connection c = this.getConnection();
        final PreparedStatement s = c.prepareStatement(builder.getStatement())) {
      for (final SqlConsumer<PreparedStatement> handlers : builder.getHandlers()) {
        handlers.accept(s);
        s.addBatch();
      }
      s.executeBatch();
    } catch (final SQLException ex) {
      Common.error(ex, "Failed to batch execute SQL statement.", false);
    }
  }

  @Override
  public BatchBuilder batch(@Language("SQL") final String statement) {
    return new BatchBuilder(this, statement);
  }

  @Override
  public void close() {
    this.source.close();
  }
}
