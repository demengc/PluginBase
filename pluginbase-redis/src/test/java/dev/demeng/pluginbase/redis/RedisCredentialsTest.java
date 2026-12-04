package dev.demeng.pluginbase.redis;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RedisCredentialsTest {

  @Test
  void toString_omitsPassword() {
    assertThat(RedisCredentials.of("localhost", 6379, "user", "hunter2", false).toString())
        .doesNotContain("hunter2");
  }
}
