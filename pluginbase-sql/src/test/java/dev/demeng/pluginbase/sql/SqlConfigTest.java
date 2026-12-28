package dev.demeng.pluginbase.sql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

import be.bendem.sqlstreams.SqlStream;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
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
}
