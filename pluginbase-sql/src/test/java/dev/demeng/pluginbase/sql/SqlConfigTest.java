package dev.demeng.pluginbase.sql;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariConfig;
import org.junit.jupiter.api.Test;

class SqlConfigTest {

  private static final String DRIVER = "org.h2.Driver";

  @Test
  void createConfig_withSsl_requiresVerifiedTls() {
    final HikariConfig config =
        Sql.createConfig(
            DRIVER, null, SqlCredentials.of("db.example.com", 3306, "mc", "user", "pass", true));

    assertThat(config.getDataSourceProperties()).containsEntry("sslMode", "VERIFY_IDENTITY");
  }

  @Test
  void createConfig_withoutSsl_leavesDefaultUrlUnencrypted() {
    final HikariConfig config =
        Sql.createConfig(DRIVER, null, SqlCredentials.of("localhost", 3306, "mc", "user", "pass"));

    assertThat(config.getJdbcUrl())
        .isEqualTo("jdbc:mysql://localhost:3306/mc?autoReconnect=true&useSSL=false");
    assertThat(config.getDataSourceProperties()).doesNotContainKey("sslMode");
  }
}
