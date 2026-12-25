package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TrimmedUuidsTest {

  @Test
  void toString_keepsLeadingZerosAndParsesBack() {
    final UUID uuid = UUID.fromString("00a1b2c3-d4e5-4f60-8a9b-00000000000f");

    assertThat(TrimmedUuids.toString(uuid)).isEqualTo("00a1b2c3d4e54f608a9b00000000000f");
    assertThat(TrimmedUuids.fromString("00A1b2c3d4e54f608a9b00000000000f")).isEqualTo(uuid);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "00a1b2c3d4e54f608a9b00000000000",
        "00a1b2c3d4e54f608a9b00000000000g",
        "+0a1b2c3d4e54f608a9b00000000000f"
      })
  void fromString_rejectsMalformedInput(final String input) {
    assertThatThrownBy(() -> TrimmedUuids.fromString(input))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
