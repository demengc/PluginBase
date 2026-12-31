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

import com.zaxxer.hikari.HikariConfig;
import java.net.Inet6Address;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Driver-specific configurations for {@link Sql#open}. Supply the selected JDBC driver at runtime.
 */
public enum SqlDriver {
  MYSQL("com.mysql.cj.jdbc.Driver", "jdbc:mysql://"),
  MARIADB("org.mariadb.jdbc.Driver", "jdbc:mariadb://"),
  POSTGRESQL("org.postgresql.Driver", "jdbc:postgresql://");

  private final String driver;
  private final String prefix;

  SqlDriver(final String driver, final String prefix) {
    this.driver = driver;
    this.prefix = prefix;
  }

  /** Uses a 10-second connect timeout and a 30-second socket timeout. */
  public HikariConfig createConfig(final SqlCredentials credentials) {
    return createConfig(credentials, Duration.ofSeconds(10), Duration.ofSeconds(30));
  }

  /**
   * Creates a pool configuration with TCP keepalive and the requested driver timeouts. Positive
   * timeouts round up to whole seconds for PostgreSQL and milliseconds for MySQL and MariaDB. Zero
   * disables the corresponding timeout.
   *
   * <p>Enabling SSL requires verified TLS. Otherwise MariaDB uses {@code sslMode=allow} and the
   * other drivers use their defaults. The MariaDB configuration requires Connector/J 4 or newer.
   *
   * @param credentials The database address, credentials and TLS setting
   * @param connectTimeout Time to establish a connection, separate from Hikari's pool wait timeout
   * @param socketTimeout Time to wait for a socket read
   * @return A new configuration with {@link Sql#createConfig()} pool settings
   */
  public HikariConfig createConfig(
      final SqlCredentials credentials,
      final Duration connectTimeout,
      final Duration socketTimeout) {
    final HikariConfig config = Sql.createConfig();
    config.setJdbcUrl(url(credentials));
    config.setDriverClassName(driver);
    config.setUsername(credentials.getUser());
    config.setPassword(credentials.getPassword());
    final boolean ssl = credentials.isSsl();
    switch (this) {
      case MYSQL -> configureMySql(config, ssl);
      case MARIADB -> config.addDataSourceProperty("sslMode", ssl ? "verify-full" : "allow");
      case POSTGRESQL -> {
        if (ssl) {
          config.addDataSourceProperty("sslmode", "verify-full");
          config.addDataSourceProperty("sslfactory", "org.postgresql.ssl.DefaultJavaSSLFactory");
        }
      }
    }
    config.addDataSourceProperty("tcpKeepAlive", "true");
    config.addDataSourceProperty("connectTimeout", timeout(connectTimeout));
    config.addDataSourceProperty("socketTimeout", timeout(socketTimeout));
    return config;
  }

  /**
   * Checks whether a single host can be used in this driver's URL without looking it up. Accepts
   * host names and IP addresses, including bracketed or bare IPv6 literals without a scope ID.
   */
  public boolean isValidHost(final String host) {
    if (!host.contains(":")) {
      return host.matches("[\\p{L}\\p{N}._-]+");
    }
    if (host.contains("%")) {
      return false;
    }
    try {
      var _ = Inet6Address.ofLiteral(host);
      return true;
    } catch (final IllegalArgumentException ex) {
      return false;
    }
  }

  /**
   * Checks whether a nonblank, unencoded database name can be used in this driver's URL. This does
   * not check the server's identifier rules or whether the database exists.
   */
  public boolean isValidDatabase(final String database) {
    if (database.isBlank()
        || database.indexOf('\0') >= 0
        || !StandardCharsets.UTF_8.newEncoder().canEncode(database)) {
      return false;
    }
    if (this == POSTGRESQL) {
      return true;
    }
    // MariaDB uses the raw name at the end of the URL, which Hikari trims.
    if (this == MARIADB && database.charAt(database.length() - 1) <= ' ') {
      return false;
    }
    // MySQL Connector/J trims the decoded database name.
    return !database.contains("?")
        && !database.contains("/")
        && !database.contains("#")
        && (this != MYSQL || database.equals(database.trim()));
  }

  private static void configureMySql(final HikariConfig config, final boolean ssl) {
    config.addDataSourceProperty("characterEncoding", "utf8");
    config.addDataSourceProperty("cachePrepStmts", "true");
    config.addDataSourceProperty("prepStmtCacheSize", "250");
    config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
    config.addDataSourceProperty("useServerPrepStmts", "true");
    config.addDataSourceProperty("useLocalSessionState", "true");
    config.addDataSourceProperty("rewriteBatchedStatements", "true");
    config.addDataSourceProperty("cacheResultSetMetadata", "true");
    config.addDataSourceProperty("cacheServerConfiguration", "true");
    config.addDataSourceProperty("elideSetAutoCommits", "true");
    config.addDataSourceProperty("maintainTimeStats", "false");
    config.addDataSourceProperty("alwaysSendSetIsolation", "false");
    config.addDataSourceProperty("cacheCallableStmts", "true");
    if (ssl) {
      config.addDataSourceProperty("sslMode", "VERIFY_IDENTITY");
    }
  }

  private String url(final SqlCredentials credentials) {
    String host = credentials.getHost();
    if (!isValidHost(host)) {
      throw new IllegalArgumentException("Invalid database host");
    }
    if (host.contains(":") && !host.startsWith("[")) {
      host = "[" + host + "]";
    }
    String database = credentials.getDatabase();
    if (!isValidDatabase(database)) {
      throw new IllegalArgumentException("Invalid database name");
    }
    if (this == MYSQL || this == POSTGRESQL) {
      database = URLEncoder.encode(database, StandardCharsets.UTF_8);
    }
    return prefix + host + ":" + credentials.getPort() + "/" + database;
  }

  private String timeout(final Duration duration) {
    if (duration.isNegative()) {
      throw new IllegalArgumentException("Driver timeouts cannot be negative");
    }
    final long nanosPerUnit = this == POSTGRESQL ? 1_000_000_000L : 1_000_000L;
    return Integer.toString(Math.toIntExact(Math.ceilDiv(duration.toNanos(), nanosPerUnit)));
  }
}
