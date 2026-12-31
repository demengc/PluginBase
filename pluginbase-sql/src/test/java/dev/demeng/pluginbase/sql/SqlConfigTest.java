package dev.demeng.pluginbase.sql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import be.bendem.sqlstreams.SqlStream;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SqlConfigTest {

  private static final String DRIVER = "org.h2.Driver";

  @Test
  void createConfig_withoutCredentials_onlySetsPoolDefaults() {
    final HikariConfig config = Sql.createConfig();
    final int maximum = Runtime.getRuntime().availableProcessors() * 2 + 1;

    assertThat(config.getMaximumPoolSize()).isEqualTo(maximum);
    assertThat(config.getMinimumIdle()).isEqualTo(Math.min(maximum, 10));
    assertThat(config.getConnectionTimeout()).isEqualTo(10_000);
    assertThat(config.getMaxLifetime()).isEqualTo(1_800_000);
    assertThat(config.getDriverClassName()).isNull();
    assertThat(config.getJdbcUrl()).isNull();
    assertThat(config.getDataSourceProperties()).isEmpty();
  }

  @Test
  void open_rejectsDisabledAutoCommitBeforeStartingPool() {
    final HikariConfig config = Sql.createConfig();
    config.setAutoCommit(false);

    assertThatThrownBy(() -> Sql.open(config))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("auto-commit");
  }

  @Test
  void open_preservesCustomSettingsAndOwnsPool() {
    final HikariConfig config = Sql.createConfig();
    config.setJdbcUrl("jdbc:h2:mem:configured");
    config.setPoolName("configured");
    config.setMaximumPoolSize(2);
    config.setMinimumIdle(1);
    config.setConnectionTimeout(5_000);
    config.addDataSourceProperty("MODE", "MariaDB");

    final HikariDataSource pool;
    try (final Sql sql = Sql.open(config)) {
      pool = sql.getHikari();
      assertThat(pool.getPoolName()).isEqualTo("configured");
      assertThat(pool.getMaximumPoolSize()).isEqualTo(2);
      assertThat(pool.getMinimumIdle()).isEqualTo(1);
      assertThat(pool.getConnectionTimeout()).isEqualTo(5_000);
      assertThat(pool.getDataSourceProperties()).hasSize(1).containsEntry("MODE", "MariaDB");
    }
    assertThat(pool.isClosed()).isTrue();
  }

  @Test
  void open_closesPoolIfStreamInitializationFails() {
    final HikariConfig config = new HikariConfig();
    config.setJdbcUrl("jdbc:h2:mem:failed");
    final IllegalStateException failure = new IllegalStateException("stream failed");
    final ArgumentCaptor<HikariDataSource> pool = ArgumentCaptor.captor();
    try (var streams = mockStatic(SqlStream.class)) {
      streams.when(() -> SqlStream.connect(pool.capture())).thenThrow(failure);
      assertThatThrownBy(() -> Sql.open(config)).isSameAs(failure);
      assertThat(pool.getValue().isClosed()).isTrue();
    }
  }

  @Test
  void createConfig_withSsl_requiresVerifiedTls() {
    final HikariConfig config =
        Sql.createConfig(
            DRIVER, null, SqlCredentials.of("db.example.com", 3306, "mc", "user", "pass", true));

    assertThat(config.getDataSourceProperties()).containsEntry("sslMode", "VERIFY_IDENTITY");
  }

  @Test
  void createConfig_withoutSsl_leavesTlsToDriverDefault() {
    final HikariConfig config =
        Sql.createConfig(DRIVER, null, SqlCredentials.of("localhost", 3306, "mc", "user", "pass"));

    assertThat(config.getJdbcUrl()).isEqualTo("jdbc:mysql://localhost:3306/mc");
    assertThat(config.getDataSourceProperties()).doesNotContainKey("sslMode");
  }

  @Test
  void mysqlConfigKeepsMySqlOptimizationsAndUsesMillisecondTimeouts() {
    final HikariConfig config = driverConfig(SqlDriver.MYSQL, "mc", true);
    verify(config).setDriverClassName(Sql.MYSQL_DRIVER);
    assertThat(config.getJdbcUrl()).isEqualTo("jdbc:mysql://[::1]:5432/mc");
    assertThat(config.getDataSourceProperties())
        .containsEntry("connectTimeout", "500")
        .containsEntry("socketTimeout", "20000")
        .containsEntry("sslMode", "VERIFY_IDENTITY")
        .containsEntry("cachePrepStmts", "true");
  }

  @Test
  void legacyUrlsKeepEscapedDatabaseNamesWhileMysqlDriverAcceptsRawNames() {
    final SqlCredentials credentials =
        SqlCredentials.of("[::1]", 5432, "mc%2Bprod", "user", "pass");
    final String url = "jdbc:mysql://[::1]:5432/mc%2Bprod";
    assertThat(Sql.createConfig(DRIVER, null, credentials).getJdbcUrl()).isEqualTo(url);
    assertThat(Sql.createConfig(DRIVER, Sql.DEFAULT_JDBC_URL, credentials).getJdbcUrl())
        .isEqualTo(url);
    final String custom = Sql.DEFAULT_JDBC_URL + "?connectTimeout=500";
    assertThat(Sql.createConfig(DRIVER, custom, credentials).getJdbcUrl())
        .isEqualTo(url + "?connectTimeout=500");
    assertThat(driverConfig(SqlDriver.MYSQL, "mc+prod", false).getJdbcUrl()).isEqualTo(url);
  }

  @Test
  void mysqlDriverEncodesLiteralSpacesPlusSignsAndPercentEscapes() {
    assertThat(driverConfig(SqlDriver.MYSQL, "mc +%23", false).getJdbcUrl())
        .isEqualTo("jdbc:mysql://[::1]:5432/mc+%2B%2523");
  }

  @Test
  void urlValidationRejectsAmbiguousComponentsBeforeLoadingTheDriver() {
    for (final SqlDriver driver : SqlDriver.values()) {
      assertThat(driver.isValidHost(" ")).isFalse();
      assertThat(driver.isValidDatabase(" ")).isFalse();
      assertThat(driver.isValidHost("db#other")).isFalse();
      assertThat(driver.isValidHost("::invalid")).isFalse();
    }
    assertThat(SqlDriver.MYSQL.isValidDatabase(" mc")).isFalse();
    assertThat(SqlDriver.MYSQL.isValidDatabase("mc#other")).isFalse();
    final SqlCredentials credentials = SqlCredentials.of("db", 3306, "mc#other", "user", "pass");
    assertThatThrownBy(
            () -> SqlDriver.MYSQL.createConfig(credentials, Duration.ZERO, Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Invalid database name");
  }

  @Test
  void mariaDbConfigUsesMillisecondTimeoutsWithoutMySqlOptimizations() {
    final HikariConfig config = driverConfig(SqlDriver.MARIADB, "mc", true);
    verify(config).setDriverClassName("org.mariadb.jdbc.Driver");
    assertThat(config.getJdbcUrl()).isEqualTo("jdbc:mariadb://[::1]:5432/mc");
    assertThat(config.getDataSourceProperties())
        .containsEntry("connectTimeout", "500")
        .containsEntry("socketTimeout", "20000")
        .containsEntry("sslMode", "verify-full")
        .doesNotContainKey("cachePrepStmts");
  }

  @Test
  void postgresConfigEncodesTheDatabaseAndRoundsTimeoutsUpToSeconds() {
    final HikariConfig config = driverConfig(SqlDriver.POSTGRESQL, "a +/b?", true);
    verify(config).setDriverClassName("org.postgresql.Driver");
    assertThat(config.getJdbcUrl()).isEqualTo("jdbc:postgresql://[::1]:5432/a+%2B%2Fb%3F");
    assertThat(config.getUsername()).isEqualTo("user");
    assertThat(config.getPassword()).isEqualTo("pass");
    assertThat(config.getDataSourceProperties())
        .containsEntry("tcpKeepAlive", "true")
        .containsEntry("connectTimeout", "1")
        .containsEntry("socketTimeout", "20")
        .containsEntry("sslmode", "verify-full")
        .containsEntry("sslfactory", "org.postgresql.ssl.DefaultJavaSSLFactory")
        .doesNotContainKeys("sslMode", "cachePrepStmts");
  }

  @Test
  void optionalTlsUsesDriverDefaultsExceptOnMariaDb() {
    assertThat(driverConfig(SqlDriver.POSTGRESQL, "mc", false).getDataSourceProperties())
        .doesNotContainKeys("sslmode", "sslfactory");
    assertThat(driverConfig(SqlDriver.MARIADB, "mc", false).getDataSourceProperties())
        .containsEntry("sslMode", "allow");
    assertThat(driverConfig(SqlDriver.MYSQL, "mc", false).getDataSourceProperties())
        .doesNotContainKey("sslMode");
  }

  private static HikariConfig driverConfig(
      final SqlDriver driver, final String database, final boolean ssl) {
    // Hikari loads the driver eagerly. Only H2 is on the test classpath.
    final HikariConfig config = spy(Sql.createConfig());
    doNothing().when(config).setDriverClassName(anyString());
    try (var sql = mockStatic(Sql.class, CALLS_REAL_METHODS)) {
      sql.when(Sql::createConfig).thenReturn(config);
      return driver.createConfig(
          SqlCredentials.of("::1", 5432, database, "user", "pass", ssl),
          Duration.ofMillis(500),
          Duration.ofSeconds(20));
    }
  }
}
