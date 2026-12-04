package dev.demeng.pluginbase.mongo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MongoCredentialsTest {

  @Test
  void toString_omitsUri() {
    assertThat(MongoCredentials.of("mongodb://user:hunter2@localhost:27017", "mc").toString())
        .doesNotContain("hunter2");
  }
}
