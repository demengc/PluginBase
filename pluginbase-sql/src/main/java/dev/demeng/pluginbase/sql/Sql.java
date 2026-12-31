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
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** A SQL pool. Close it when all work, including asynchronous operations, has finished. */
public class Sql implements ISql {

  private static final int MAXIMUM_POOL_SIZE = (Runtime.getRuntime().availableProcessors() * 2) + 1;
  private static final int MINIMUM_IDLE = Math.min(MAXIMUM_POOL_SIZE, 10);

  private static final long MAX_LIFETIME = TimeUnit.MINUTES.toMillis(30);
  private static final long CONNECTION_TIMEOUT = TimeUnit.SECONDS.toMillis(10);

  private final HikariDataSource source;
  private final SqlStream stream;

  /** Opens a pool with the driver's default connection and socket timeouts. */
  public static Sql open(final SqlDriver driver, final SqlCredentials credentials) {
    return open(driver.createConfig(credentials));
  }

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
  public void close() {
    this.source.close();
  }
}
