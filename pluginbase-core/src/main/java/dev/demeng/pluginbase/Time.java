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

/** Utilities for time/duration parsing and formatting. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Time {

  private static final DurationUnit[] UNITS = DurationUnit.values();
  private static final Pattern GENERAL = pattern(false);
  private static final Pattern COMPACT = pattern(true);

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
   * Parses a duration string such as {@code 1h 30m}. Supported time units include years (y), months
   * (mo), weeks (w), days (d), hours (h), minutes (m), and seconds (s). A number without a unit is
   * read as seconds. Years are 365 days and months are 30 days.
   *
   * <p>The whole input, ignoring leading and trailing whitespace, must be a duration. Each unit may
   * appear at most once, from largest to smallest, and at least one number is required.
   *
   * @param input The duration string
   * @return The parsed duration
   * @throws IllegalArgumentException If the input could not be parsed
   */
  public static Duration parse(final String input) throws IllegalArgumentException {
    return parseSafely(input)
        .orElseThrow(() -> new IllegalArgumentException("Unable to parse duration: " + input));
  }

  /**
   * Attempts to parse a {@link Duration} and returns the result as an {@link Optional}-wrapped
   * object.
   *
   * @param input The input string
   * @return An Optional Duration
   * @see #parse(String)
   */
  public static Optional<Duration> parseSafely(final String input) {
    return parse(input, GENERAL);
  }

  /**
   * Requires an explicit case-insensitive {@code y}, {@code mo}, {@code w}, {@code d}, {@code h},
   * {@code m} or {@code s} immediately after each number. Spaces between components are optional,
   * so {@code 1h30m} and {@code 1h 30m} are equivalent. Uses the same unit lengths and ordering as
   * {@link #parse(String)}. Returns an empty result for invalid input or overflow.
   */
  public static Optional<Duration> parseCompact(final String input) {
    return parse(input, COMPACT);
  }

  private static Pattern pattern(final boolean compact) {
    final StringBuilder regex = new StringBuilder();
    for (final DurationUnit unit : UNITS) {
      regex.append("(?:(\\d++)");
      if (compact) {
        regex.append(unit.symbol).append(" *+");
      } else {
        regex.append("\\s*+").append(unit.generalPattern()).append("[,\\s]*+");
      }
      regex.append(")?");
    }
    return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
  }

  private static Optional<Duration> parse(final String input, final Pattern pattern) {
    if (input == null || input.isBlank()) {
      return Optional.empty();
    }
    final Matcher matcher = pattern.matcher(input.strip());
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
    YEAR(Duration.ofDays(365), "y", "(?:ear)?s?"),
    MONTH(Duration.ofDays(30), "mo", "(?:nth)?s?"),
    WEEK(Duration.ofDays(7), "w", "(?:eek)?s?"),
    DAY(Duration.ofDays(1), "d", "(?:ay)?s?"),
    HOUR(Duration.ofHours(1), "h", "(?:our|r)?s?"),
    MINUTE(Duration.ofMinutes(1), "m", "(?:in(?:ute)?s?)?"),
    SECOND(Duration.ofSeconds(1), "s", "(?:econd|ec)?s?");

    private final long seconds;
    private final String symbol;
    private final String suffixPattern;

    DurationUnit(final Duration duration, final String symbol, final String suffixPattern) {
      this.seconds = duration.toSeconds();
      this.symbol = symbol;
      this.suffixPattern = suffixPattern;
    }

    String generalPattern() {
      final String pattern = symbol + suffixPattern;
      return this == SECOND ? "(?:" + pattern + ")?" : pattern;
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
