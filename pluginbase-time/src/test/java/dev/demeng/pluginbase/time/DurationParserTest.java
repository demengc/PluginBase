package dev.demeng.pluginbase.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class DurationParserTest {

  @ParameterizedTest
  @ValueSource(strings = {"1y2mo3w4d5h6m7s", " 1Y  2Mo3W 4D 5H6M 7S "})
  void bothGrammarsUseTheSameFixedUnits(final String input) {
    final Duration expected = Duration.ofDays(450).plusHours(5).plusMinutes(6).plusSeconds(7);
    assertThat(DurationParser.parseCompact(input)).contains(expected);
    assertThat(DurationParser.parse(input)).contains(expected);
  }

  @Test
  void compactAcceptsZeroAndTheLargestWholeSecondDuration() {
    assertThat(DurationParser.parseCompact("0mo0m")).contains(Duration.ZERO);
    assertThat(DurationParser.parseCompact("9223372036854775807s"))
        .contains(Duration.ofSeconds(Long.MAX_VALUE));
  }

  @ParameterizedTest
  @ValueSource(strings = {"90", "1h 30", "1 h", "1 hour", "1hr", "1h, 30m", "1h,", "2 months"})
  void compactRequiresExplicitSymbolsAndSpaceOnlySeparators(final String input) {
    assertThat(DurationParser.parseCompact(input)).isEmpty();
    assertThat(DurationParser.parse(input)).isPresent();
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
    assertThat(DurationParser.parseCompact(input)).isEmpty();
    assertThat(DurationParser.parse(input)).isEmpty();
  }
}
