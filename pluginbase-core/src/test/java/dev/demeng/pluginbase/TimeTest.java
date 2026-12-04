package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class TimeTest {

  static Stream<Arguments> validDurations() {
    return Stream.of(
        Arguments.of("1h 30m", Duration.ofMinutes(90)),
        Arguments.of("3d 2h", Duration.ofDays(3).plusHours(2)),
        Arguments.of(
            "1y 2mo 3w 4d 5h 6m 7s",
            ChronoUnit.YEARS
                .getDuration()
                .plus(ChronoUnit.MONTHS.getDuration().multipliedBy(2))
                .plusDays(25)
                .plusHours(5)
                .plusMinutes(6)
                .plusSeconds(7)),
        Arguments.of("  2 hours, 5 mins  ", Duration.ofHours(2).plusMinutes(5)),
        Arguments.of("1H", Duration.ofHours(1)),
        Arguments.of("45", Duration.ofSeconds(45)),
        Arguments.of("0s", Duration.ZERO));
  }

  @ParameterizedTest
  @MethodSource("validDurations")
  void parse_acceptsDocumentedForms(final String input, final Duration expected) {
    assertThat(Time.parse(input)).isEqualTo(expected);
    assertThat(Time.parseSafely(input)).contains(expected);
  }

  @ParameterizedTest
  @ValueSource(strings = {"-1h", "in 1h", "1h later", "1h 2h", "30m 1h", "1ms", "", "  ", ","})
  void parse_rejectsPartialOrMalformedInput(final String input) {
    assertThatThrownBy(() -> Time.parse(input)).isInstanceOf(IllegalArgumentException.class);
    assertThat(Time.parseSafely(input)).isEmpty();
  }
}
