package dev.demeng.pluginbase.sql;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SqlCredentialsTest {

  @Test
  void toString_omitsPassword() {
    assertThat(SqlCredentials.of("localhost", 3306, "mc", "user", "hunter2").toString())
        .doesNotContain("hunter2");
  }
}
