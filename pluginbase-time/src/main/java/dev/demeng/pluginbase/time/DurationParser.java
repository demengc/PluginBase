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

package dev.demeng.pluginbase.time;

import java.time.Duration;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses nonnegative whole units in descending order, each at most once. A year is 365 days and a
 * month is 30 days. Invalid input and durations exceeding {@link Long#MAX_VALUE} seconds yield an
 * empty result.
 */
public final class DurationParser {

  private static final DurationUnit[] UNITS = DurationUnit.values();
  private static final Pattern GENERAL = pattern(false);
  private static final Pattern COMPACT = pattern(true);

  private DurationParser() {}

  /**
   * Accepts short and long unit names, optional commas and unitless seconds, such as {@code 2
   * hours, 5 mins} or {@code 90}.
   */
  public static Optional<Duration> parse(final String input) {
    return parse(input, GENERAL);
  }

  /**
   * Requires an explicit case-insensitive {@code y}, {@code mo}, {@code w}, {@code d}, {@code h},
   * {@code m} or {@code s} immediately after each number. Spaces between components are optional,
   * so {@code 1h30m} and {@code 1h 30m} are equivalent.
   */
  public static Optional<Duration> parseCompact(final String input) {
    return parse(input, COMPACT);
  }

  private static Pattern pattern(final boolean compact) {
    final StringBuilder regex = new StringBuilder();
    for (final DurationUnit unit : UNITS) {
      regex.append("(?:(\\d++)");
      if (compact) {
        regex.append(unit.symbol()).append(" *+");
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
          final long component = Math.multiplyExact(Long.parseLong(amount), UNITS[i].seconds());
          seconds = Math.addExact(seconds, component);
        }
      }
    } catch (final NumberFormatException | ArithmeticException ignored) {
      return Optional.empty();
    }
    return Optional.of(Duration.ofSeconds(seconds));
  }
}
