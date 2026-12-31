package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.Time.DurationFormatter;
import dev.demeng.pluginbase.plugin.BaseManager;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class TimeTest {

  static Stream<Arguments> durations() {
    return Stream.of(
        Arguments.of("90", Duration.ofSeconds(90)),
        Arguments.of("5m", Duration.ofMinutes(5)),
        Arguments.of("1h30m", Duration.ofMinutes(90)),
        Arguments.of("2 days, 3 hours", Duration.ofDays(2).plusHours(3)),
        Arguments.of("1w 1d", Duration.ofDays(8)),
        Arguments.of("1 month", Duration.ofDays(30)),
        Arguments.of("1Y2MO", Duration.ofDays(425)),
        Arguments.of("10 secs", Duration.ofSeconds(10)),
        Arguments.of("  2 hours, 5 mins  ", Duration.ofHours(2).plusMinutes(5)),
        Arguments.of(
            "1y 2mo 3w 4d 5h 6m 7s",
            Duration.ofDays(450).plusHours(5).plusMinutes(6).plusSeconds(7)),
        Arguments.of("0s", Duration.ZERO));
  }

  @ParameterizedTest
  @MethodSource("durations")
  void parse_readsUnitsInAnyCommonSpelling(final String input, final Duration expected) {
    assertThat(Time.parse(input)).isEqualTo(expected);
    assertThat(Time.parseSafely(input)).contains(expected);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "  ",
        ",",
        "abc",
        "-1h",
        "in 1h",
        "1h later",
        "1h 2h",
        "30m 1h",
        "1ms",
        "9223372036854775807d"
      })
  void parse_rejectsPartialOrMalformedInput(final String input) {
    assertThatThrownBy(() -> Time.parse(input)).isInstanceOf(IllegalArgumentException.class);
    assertThat(Time.parseSafely(input)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"1y2mo3w4d5h6m7s", " 1Y  2Mo3W 4D 5H6M 7S "})
  void bothGrammarsUseTheSameFixedUnits(final String input) {
    final Duration expected = Duration.ofDays(450).plusHours(5).plusMinutes(6).plusSeconds(7);
    assertThat(Time.parseCompact(input)).contains(expected);
    assertThat(Time.parseSafely(input)).contains(expected);
  }

  @Test
  void compactAcceptsZeroAndTheLargestWholeSecondDuration() {
    assertThat(Time.parseCompact("0mo0m")).contains(Duration.ZERO);
    assertThat(Time.parseCompact("9223372036854775807s"))
        .contains(Duration.ofSeconds(Long.MAX_VALUE));
  }

  @ParameterizedTest
  @ValueSource(strings = {"90", "1h 30", "1 h", "1 hour", "1hr", "1h, 30m", "1h,", "2 months"})
  void compactRequiresExplicitSymbolsAndSpaceOnlySeparators(final String input) {
    assertThat(Time.parseCompact(input)).isEmpty();
    assertThat(Time.parseSafely(input)).isPresent();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        " ", "1 2h", "1h 3 0m", "1m2mo", "1mo 1MO", "1s1d", "1h1H",
        "1ms", "-1s", "+1d", "1.5h", "x1h", "1h later", "mo",
        "9223372036854775808s", "9223372036854775807y", "1m9223372036854775807s"
      })
  void bothGrammarsRejectMalformedOrOverflowingDurations(final String input) {
    assertThat(Time.parseCompact(input)).isEmpty();
    assertThat(Time.parseSafely(input)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    "LONG, 3661, 1 hour 1 minute 1 second",
    "LONG, 7322, 2 hours 2 minutes 2 seconds",
    "LONG, 0, 0 seconds",
    "CONCISE, 93784, 1d 2h 3m 4s",
    "CONCISE, 0, 0s",
    "CONCISE_LOW_ACCURACY, 93784, 1d 2h 3m",
  })
  void formatDuration_respectsStyleAndAccuracy(
      final DurationFormatter formatter, final long seconds, final String expected) {
    assertThat(Time.formatDuration(formatter, seconds * 1000)).isEqualTo(expected);
  }

  @Test
  void formatDuration_usesFixedMonthsAndYearsInBothStyles() {
    final Duration duration = Duration.ofDays(426);
    final String concise = DurationFormatter.CONCISE.format(duration);
    final String full = DurationFormatter.LONG.format(duration);

    assertThat(concise).isEqualTo("1y 2mo 1d");
    assertThat(full).isEqualTo("1 year 2 months 1 day");
    assertThat(Time.parseCompact(concise)).contains(duration);
    assertThat(Time.parse(full)).isEqualTo(duration);
  }

  @Test
  void formatDate_followsCurrentSettingsInSystemTimeZone() {
    final long time =
        LocalDateTime.of(2024, 3, 9, 15, 4)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli();
    final BaseSettings original = BaseManager.getBaseSettings();

    try {
      BaseManager.setBaseSettings(formats("dd/MM/yyyy HH:mm", "dd/MM/yyyy"));
      assertThat(Time.formatDateTime(time)).isEqualTo("09/03/2024 15:04");
      assertThat(Time.formatDate(time)).isEqualTo("09/03/2024");

      BaseManager.setBaseSettings(formats("yyyy-MM-dd HH.mm", "yyyy-MM-dd"));
      assertThat(Time.formatDateTime(time)).isEqualTo("2024-03-09 15.04");
      assertThat(Time.formatDate(time)).isEqualTo("2024-03-09");
    } finally {
      BaseManager.setBaseSettings(original);
    }
  }

  private static BaseSettings formats(final String dateTime, final String date) {
    return new BaseSettings() {
      @Override
      public String dateTimeFormat() {
        return dateTime;
      }

      @Override
      public String dateFormat() {
        return date;
      }
    };
  }
}
