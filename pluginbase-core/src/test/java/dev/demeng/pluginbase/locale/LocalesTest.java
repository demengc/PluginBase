package dev.demeng.pluginbase.locale;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class LocalesTest {

  static Stream<Arguments> codes() {
    return Stream.of(
        Arguments.of("fr", Locales.FRENCH),
        Arguments.of("FR", Locales.FRENCH),
        Arguments.of("zh_CN", Locales.SIMPLIFIED_CHINESE),
        Arguments.of("zh_tw", Locales.TRADITIONAL_CHINESE),
        Arguments.of("en_us", Locales.ENGLISH),
        Arguments.of("pt_br", Locales.PORTUGUESE),
        Arguments.of("nonexistent", null));
  }

  @ParameterizedTest
  @MethodSource("codes")
  void get_resolvesMinecraftLocaleCodes(final String code, final Locale expected) {
    assertThat(Locales.get(code)).isEqualTo(expected);
  }
}
