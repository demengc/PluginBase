/*
 * MIT License
 *
 * Copyright (c) 2026 Demeng Chen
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.bukkit.configuration.ConfigurationSection;
import org.jspecify.annotations.Nullable;

/** Checks required YAML values without Bukkit's type conversions or fallback defaults. */
public final class YamlValidation {

  private final ConfigurationSection config;

  /** Checks the current values in a section without modifying it. */
  public YamlValidation(final ConfigurationSection config) {
    this.config = config;
  }

  /** A failed requirement. Catch individual failures to collect multiple diagnostics. */
  public static final class Failure extends RuntimeException {
    private final String path;

    private Failure(final String path, final String expectation) {
      super(path + ": " + expectation);
      this.path = path;
    }

    /** Returns the failing path, including the index for an invalid list element. */
    public String path() {
      return path;
    }
  }

  /** Requires a value of the given type. Use boxed types for primitives. */
  public <T> T require(final String path, final Class<T> type) {
    return checked(path, config.get(path, null), type);
  }

  /** Requires an integer in the inclusive range. */
  public int requireInt(final String path, final int min, final int max) {
    final int value = require(path, Integer.class);
    if (value < min || value > max) {
      throw new Failure(path, "expected an integer between " + min + " and " + max);
    }
    return value;
  }

  /** Requires a finite number in the inclusive range. */
  public double requireNumber(final String path, final double min, final double max) {
    final double value = require(path, Number.class).doubleValue();
    if (!(value >= min && value <= max)) {
      throw new Failure(path, "expected a number between " + min + " and " + max);
    }
    return value;
  }

  /** Requires an exact, case-sensitive match to one of the allowed strings. */
  public String requireOneOf(final String path, final String... allowed) {
    final String value = require(path, String.class);
    if (!Arrays.asList(allowed).contains(value)) {
      throw new Failure(path, "expected one of " + Arrays.toString(allowed));
    }
    return value;
  }

  /** Requires every list element to have the given type and returns an immutable copy. */
  public <T> List<T> requireList(final String path, final Class<T> elementType) {
    final List<?> values = require(path, List.class);
    final List<T> result = new ArrayList<>(values.size());
    for (final Object value : values) {
      result.add(checked(path + "[" + result.size() + "]", value, elementType));
    }
    return List.copyOf(result);
  }

  private static <T> T checked(
      final String path, final @Nullable Object value, final Class<T> type) {
    if (value == null || !type.isInstance(value)) {
      throw new Failure(path, "expected " + type.getSimpleName());
    }
    if (value instanceof Number number && !Double.isFinite(number.doubleValue())) {
      throw new Failure(path, "expected a finite number");
    }
    return type.cast(value);
  }
}
