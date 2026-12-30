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

/** Fixed-length units in descending order, shared by duration parsing and formatting. */
public enum DurationUnit {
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

  /** Returns the number of seconds in one unit. */
  public long seconds() {
    return seconds;
  }

  /** Returns the lowercase compact symbol. */
  public String symbol() {
    return symbol;
  }

  String generalPattern() {
    final String pattern = symbol + suffixPattern;
    return this == SECOND ? "(?:" + pattern + ")?" : pattern;
  }
}
