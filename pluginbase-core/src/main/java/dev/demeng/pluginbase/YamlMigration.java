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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Edits a staged configuration during an upgrade. The root config-version key is reserved. */
public final class YamlMigration {

  private static final String VERSION_KEY = "config-version";

  private final YamlConfiguration config;
  private final Supplier<YamlConfiguration> defaults;
  private final String separator;
  private final boolean rejectSerializedObjects;
  private final Map<String, String> paths = new LinkedHashMap<>();

  YamlMigration(
      final YamlConfiguration config,
      final Supplier<YamlConfiguration> defaults,
      final boolean rejectSerializedObjects) {
    this.rejectSerializedObjects = rejectSerializedObjects;
    this.config = config;
    this.defaults = defaults;
    separator = String.valueOf(config.options().pathSeparator());
    config.getKeys(true).forEach(path -> paths.put(path, path));
  }

  /** Adds a missing value without replacing a setting at the path or any of its parents. */
  public void add(final String path, final Object value) {
    checkPath(path);
    if (available(path)) {
      put(config, path, value);
    }
  }

  /** Moves an existing value or section, failing if the destination conflicts with a setting. */
  public void rename(final String from, final String to) {
    checkPath(from);
    checkPath(to);
    final Object value = config.get(from, null);
    if (value == null || from.equals(to)) {
      return;
    }
    if (!available(to) || to.startsWith(from + separator)) {
      throw new YamlConfig.Problem("Cannot rename " + from + " to " + to + ": path conflict");
    }

    final String parentPath = parentPath(from);
    if (parentPath.equals(parentPath(to))) {
      // Bukkit appends new keys. Reinsert the following siblings in their original order.
      final var parent = Objects.requireNonNull(config.getConfigurationSection(parentPath));
      final String prefix = parentPath.isEmpty() ? "" : parentPath + separator;
      boolean moved = false;
      for (final var entry : parent.getValues(false).entrySet()) {
        final String path = prefix + entry.getKey();
        if (path.equals(from)) {
          move(from, to, value);
          moved = true;
        } else if (moved) {
          move(path, path, entry.getValue());
        }
      }
    } else {
      move(from, to, value);
    }
    paths.replaceAll((original, path) ->
        path.equals(from) || path.startsWith(from + separator)
            ? to + path.substring(from.length())
            : path);
  }

  private String parentPath(final String path) {
    return path.substring(0, Math.max(0, path.lastIndexOf(separator)));
  }

  private void move(final String from, final String to, final Object value) {
    final var comments = config.getComments(from);
    final var inline = config.getInlineComments(from);
    config.set(from, null);
    if (from.equals(to)) {
      config.set(to, value);
    } else {
      put(config, to, value);
    }
    config.setComments(to, comments);
    config.setInlineComments(to, inline);
  }

  /** Removes the value or section at the path if present. */
  public void remove(final String path) {
    checkPath(path);
    config.set(path, null);
    paths
        .values()
        .removeIf(current -> current.equals(path) || current.startsWith(path + separator));
  }

  /** Converts a present value of the given type. The non-null result may have a different type. */
  public <T> void transform(
      final String path, final Class<T> type, final Function<? super T, ?> transform) {
    checkPath(path);
    final Object value = config.get(path, null);
    if (value == null) {
      return;
    }
    if (!type.isInstance(value)) {
      throw new YamlConfig.Problem(path + ": expected " + type.getSimpleName());
    }

    final Object result;
    try {
      result = Objects.requireNonNull(transform.apply(type.cast(value)));
    } catch (final Exception | StackOverflowError ex) {
      throw new YamlConfig.Problem(path + ": transform failed");
    }
    final var comments = config.getComments(path);
    final var inline = config.getInlineComments(path);
    put(config, path, result);
    config.setComments(path, comments);
    config.setInlineComments(path, inline);
    if (value instanceof ConfigurationSection && !result.equals(value)) {
      paths.values().removeIf(current -> current.startsWith(path + separator));
    }
  }

  /** Copies missing defaults and their comments, leaving existing settings untouched. */
  public void addMissingDefaults() {
    merge(defaults.get(), config);
  }

  private void merge(final ConfigurationSection source, final ConfigurationSection target) {
    source
        .getValues(false)
        .forEach((key, value) -> {
          if (target.getParent() == null && key.equals(VERSION_KEY)) {
            return;
          }
          final Object current = target.get(key, null);
          if (current == null) {
            put(target, key, value);
            target.setComments(key, source.getComments(key));
            target.setInlineComments(key, source.getInlineComments(key));
          } else if (current instanceof ConfigurationSection existing
              && value instanceof ConfigurationSection section) {
            merge(section, existing);
          }
        });
  }

  private void put(final ConfigurationSection target, final String path, final Object value) {
    final Object stored = value instanceof Map<?, ?> map ? normalizeMap(path, map) : value;
    if (stored instanceof ConfigurationSection section) {
      LiveYamlConfiguration.copy(section, target.createSection(path));
    } else {
      target.set(path, stored);
    }
  }

  // Creating a section directly can collapse conflicting paths and bypass Bukkit object
  // deserialization. Apply the same checks and conversions that the next reload would use.
  private Object normalizeMap(final String path, final Map<?, ?> map) {
    LiveYamlConfiguration.checkMap(map, config.options().pathSeparator());
    final YamlConfiguration raw = new YamlConfiguration();
    final String key = separator.equals("_") ? "-" : "_";
    raw.set(key, map);
    final YamlConfiguration parsed = new YamlConfiguration();
    parsed.options().pathSeparator(config.options().pathSeparator());
    try {
      YamlStructure.load(parsed, raw.saveToString(), false, rejectSerializedObjects);
      return Objects.requireNonNull(parsed.get(key));
    } catch (final InvalidConfigurationException | RuntimeException ex) {
      throw new YamlConfig.Problem(path + ": invalid mapping or serialized object");
    }
  }

  private boolean available(final String path) {
    for (int i = path.indexOf(separator); i >= 0; i = path.indexOf(separator, i + 1)) {
      final Object parent = config.get(path.substring(0, i), null);
      if (parent != null && !(parent instanceof ConfigurationSection)) {
        return false;
      }
    }
    return !config.contains(path, true);
  }

  private void checkPath(final String path) {
    if (path.isBlank()
        || path.startsWith(separator)
        || path.endsWith(separator)
        || path.contains(separator + separator)) {
      throw new YamlConfig.Problem("Invalid migration path");
    }
    if (path.equals(VERSION_KEY) || path.startsWith(VERSION_KEY + separator)) {
      throw new YamlConfig.Problem(VERSION_KEY + " is reserved");
    }
  }

  Map<String, String> renames() {
    final Map<String, String> renamed = new LinkedHashMap<>();
    paths.forEach((original, current) -> {
      if (!original.equals(current)) {
        renamed.put(original, current);
      }
    });
    return renamed;
  }
}
