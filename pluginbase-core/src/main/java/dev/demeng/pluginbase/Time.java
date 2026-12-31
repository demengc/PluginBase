/*
 * MIT License
 *
 * Copyright (c) 2026 Demeng Chen
 * Copyright (c) lucko (Luck) <luck@lucko.me>
 * Copyright (c) lucko/helper contributors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package dev.demeng.pluginbase;

import dev.demeng.pluginbase.plugin.BaseManager;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/** Utilities for time/duration parsing and formatting. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Time {

  private static final DurationUnit[] UNITS = DurationUnit.values();
  private static final Pattern DURATION = durationPattern();

  /**
   * Formats the date and time using {@link BaseSettings#dateTimeFormat()} and the system time zone.
   *
   * @param time The time to format
   * @return The formatted date and time
   */
  public static String formatDateTime(final long time) {
    return format(time, BaseManager.getBaseSettings().dateTimeFormat());
  }

  /**
   * Formats the date using {@link BaseSettings#dateFormat()} and the system time zone.
   *
   * @param time The time to format
   * @return The formatted date
   */
  public static String formatDate(final long time) {
    return format(time, BaseManager.getBaseSettings().dateFormat());
  }

  /**
   * Parses nonnegative whole amounts with explicit units, as in {@code 1h30m} or {@code 1 hour, 30
   * minutes}. Use each unit at most once, largest first. Units are case-insensitive and range from
   * years (y, 365 days) and months (mo, 30 days) through weeks (w), days (d), hours (h), minutes
   * (m) and seconds (s).
   *
   * @throws IllegalArgumentException If the input is invalid or overflows
   */
  public static Duration parse(@Nullable final String input) {
    return parseSafely(input)
        .orElseThrow(() -> new IllegalArgumentException("Unable to parse duration: " + input));
  }

  private static Pattern durationPattern() {
    final StringBuilder regex = new StringBuilder();
    // One optional group per unit enforces order. A comma must precede another amount.
    for (final DurationUnit unit : UNITS) {
      regex.append("(?:(\\d++)\\s*+").append(unit.pattern).append("\\s*+(?:,\\s*+(?=\\d))?)?");
    }
    return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
  }

  /** Like {@link #parse(String)}, returning an empty result for invalid input or overflow. */
  public static Optional<Duration> parseSafely(@Nullable final String input) {
    if (input == null || input.isBlank()) {
      return Optional.empty();
    }
    final Matcher matcher = DURATION.matcher(input.strip());
    if (!matcher.matches()) {
      return Optional.empty();
    }

    long seconds = 0;
    try {
      for (int i = 0; i < UNITS.length; i++) {
        final String amount = matcher.group(i + 1);
        if (amount != null) {
          final long component = Math.multiplyExact(Long.parseLong(amount), UNITS[i].seconds);
          seconds = Math.addExact(seconds, component);
        }
      }
    } catch (final NumberFormatException | ArithmeticException ignored) {
      return Optional.empty();
    }
    return Optional.of(Duration.ofSeconds(seconds));
  }

  /**
   * Formats the duration using the selected formatter.
   *
   * @param formatter The formatter to use
   * @param duration The duration to format
   * @return The formatted duration
   */
  public static String formatDuration(final DurationFormatter formatter, final long duration) {
    return formatter.format(Duration.ofMillis(duration));
  }

  /**
   * Converts the long timestamp into an SQL timestamp.
   *
   * @param timestamp The long timestamp
   * @return The equivalent timestamp, as one used by SQL
   */
  public static Timestamp toSqlTimestamp(final long timestamp) {
    return new Timestamp(timestamp);
  }

  /**
   * Converts the SQL timestamp into a long.
   *
   * @param timestamp The SQL timestamp
   * @return The equivalent timestamp, as a long
   */
  public static long fromSqlTimestamp(final String timestamp) {
    return Timestamp.valueOf(timestamp).getTime();
  }

  private static String format(final long time, final String pattern) {
    return DateTimeFormatter.ofPattern(pattern)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(time));
  }

  private enum DurationUnit {
    YEAR(Duration.ofDays(365), "y", "years?"),
    MONTH(Duration.ofDays(30), "mo", "months?"),
    WEEK(Duration.ofDays(7), "w", "weeks?"),
    DAY(Duration.ofDays(1), "d", "days?"),
    HOUR(Duration.ofHours(1), "h", "hours?|hrs?"),
    MINUTE(Duration.ofMinutes(1), "m", "minutes?|mins?"),
    SECOND(Duration.ofSeconds(1), "s", "seconds?|secs?");

    private final long seconds;
    private final String symbol;
    private final String pattern;

    DurationUnit(final Duration duration, final String symbol, final String names) {
      this.seconds = duration.toSeconds();
      this.symbol = symbol;
      this.pattern = "(?:" + names + "|" + symbol + ")";
    }
  }

  /** The duration formatters. */
  public enum DurationFormatter {

    /** The long format: 3 weeks 2 days 1 hour. */
    LONG(false, Integer.MAX_VALUE),
    /** The concise format: 3w 2d 1h. */
    CONCISE(true, Integer.MAX_VALUE),
    /** The concise, but low accuracy (maximum 3 time units) format. */
    CONCISE_LOW_ACCURACY(true, 3);

    private final int accuracy;
    private final boolean concise;

    DurationFormatter(final boolean concise, final int accuracy) {
      this.concise = concise;
      this.accuracy = accuracy;
    }

    /**
     * Convenience method for accessing {@link #format(Duration, boolean, int)} through existing
     * enumeration implementations.
     *
     * @param duration the duration
     * @return the formatted string
     */
    public String format(final Duration duration) {
      return format(duration, concise, accuracy);
    }

    /**
     * Formats {@code duration} as a string, either in a {@code concise} or full length format,
     * displaying up to the specified number of {@code elements}.
     *
     * @param duration The duration
     * @param concise If the output should be concisely formatted
     * @param elements The maximum number of elements to display
     * @return the formatted string
     */
    public static String format(
        final Duration duration, final boolean concise, final int elements) {
      long seconds = duration.toSeconds();
      final StringBuilder output = new StringBuilder();
      int outputSize = 0;

      for (final DurationUnit unit : UNITS) {
        final long n = seconds / unit.seconds;
        if (n > 0) {
          seconds -= unit.seconds * n;
          output.append(' ').append(n).append(label(unit, concise, n));
          outputSize++;
        }
        if (seconds <= 0 || outputSize >= elements) {
          break;
        }
      }

      if (output.isEmpty()) {
        return "0" + label(DurationUnit.SECOND, concise, 0);
      }
      return output.substring(1);
    }

    /**
     * Formats {@code duration} as a string, either in a {@code concise} or full length format,
     * displaying all possible elements.
     *
     * @param duration The duration
     * @param concise If the output should be concisely formatted
     * @return The formatted string
     */
    public static String format(final Duration duration, final boolean concise) {
      return format(duration, concise, Integer.MAX_VALUE);
    }

    private static String label(final DurationUnit unit, final boolean concise, final long n) {
      if (concise) {
        return unit.symbol;
      }
      return " " + unit.name().toLowerCase(Locale.ROOT) + (n == 1 ? "" : "s");
    }
  }
}
