package dev.demeng.pluginbase.redis;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MessageTransferObjectTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"message\":\"hello\",\"timestamp\":1}",
        "{\"serverId\":\"server\",\"timestamp\":1}"
      })
  void fromJson_withMissingRequiredField_returnsEmpty(final String json) {
    assertThat(MessageTransferObject.fromJson(json)).isEmpty();
  }
}
