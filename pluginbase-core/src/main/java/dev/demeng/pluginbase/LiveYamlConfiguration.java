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

import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.error.MarkedYAMLException;

/** Keeps the root used by locale readers while discarding the parser after each load. */
final class LiveYamlConfiguration extends YamlConfiguration {

  private final Path file;
  private final boolean versioned;
  final boolean rejectSerializedObjects;

  LiveYamlConfiguration(
      final Path file, final boolean versioned, final boolean rejectSerializedObjects) {
    this.rejectSerializedObjects = rejectSerializedObjects;
    this.versioned = versioned;
    this.file = file;
  }

  @Override
  public void addDefault(final String path, final @Nullable Object value) {
    // Bukkit otherwise creates a defaults tree with its own dot separator.
    if (getDefaults() == null && options().pathSeparator() != '.') {
      final var tree = new MemoryConfiguration();
      tree.options().pathSeparator(options().pathSeparator());
      setDefaults(tree);
    }
    super.addDefault(path, value);
  }

  @Override
  public void loadFromString(final String contents) throws InvalidConfigurationException {
    replace(parse(contents));
  }

  YamlConfiguration parse(final String contents) throws InvalidConfigurationException {
    // Bukkit calls construct() per node, bypassing SnakeYAML's per-document cache cleanup.
    final YamlConfiguration parsed = new YamlConfiguration();
    parsed
        .options()
        .width(options().width())
        .indent(options().indent())
        .pathSeparator(options().pathSeparator())
        .parseComments(options().parseComments());
    try {
      YamlStructure.load(parsed, contents, versioned, rejectSerializedObjects);
      return parsed;
    } catch (final YamlConfig.Problem ex) {
      throw new InvalidConfigurationException(file + ": " + ex.getMessage());
    } catch (final InvalidConfigurationException | RuntimeException | StackOverflowError ex) {
      // Parser and deserializer messages can contain entire lines of private configuration.
      final Throwable cause = ex.getCause() == null ? ex : ex.getCause();
      String location = "";
      if (cause instanceof MarkedYAMLException yaml && yaml.getProblemMark() != null) {
        final var mark = yaml.getProblemMark();
        location = " at line " + (mark.getLine() + 1) + ", column " + (mark.getColumn() + 1);
      }
      throw new InvalidConfigurationException(
          file + ": invalid YAML or serialized value" + location);
    }
  }

  void replace(final YamlConfiguration parsed) {
    final var old = new LinkedHashMap<>(map);
    map.clear();
    try {
      copy(parsed, this);
    } catch (final RuntimeException | StackOverflowError ex) {
      map.clear();
      map.putAll(old);
      throw ex;
    }
    options().setHeader(parsed.options().getHeader()).setFooter(parsed.options().getFooter());
  }

  private static void checkSectionKey(final String key, final char separator) {
    if (key.indexOf(separator) >= 0) {
      throw new YamlConfig.Problem("Section key contains the destination path separator");
    }
  }

  // Serialization turns embedded sections into plain maps, losing which keys were literal.
  static void checkMap(final Map<?, ?> map, final char separator) {
    checkMap(map, separator, Collections.newSetFromMap(new IdentityHashMap<>()));
  }

  private static void checkMap(
      final Map<?, ?> map, final char separator, final Set<Object> visited) {
    // Bukkit leaves keys in lists and serialized object data literal.
    if (!visited.add(map)
        || map.keySet().stream().anyMatch(ConfigurationSerialization.SERIALIZED_TYPE_KEY::equals)) {
      return;
    }
    for (final Object child : map.values()) {
      if (child instanceof ConfigurationSection section && visited.add(section)) {
        final var entries = section.getValues(false);
        entries.keySet().forEach(key -> checkSectionKey(key, separator));
        checkMap(entries, separator, visited);
      } else if (child instanceof Map<?, ?> nested) {
        checkMap(nested, separator, visited);
      }
    }
  }

  // A shallow copy would leave nested sections attached to the disposable parser.
  static void copy(final ConfigurationSection source, final ConfigurationSection target) {
    final char separator = Objects.requireNonNull(target.getRoot()).options().pathSeparator();
    source
        .getValues(false)
        .forEach((key, value) -> {
          checkSectionKey(key, separator);
          if (value instanceof ConfigurationSection section) {
            copy(section, target.createSection(key));
          } else {
            if (value instanceof Map<?, ?> map) {
              checkMap(map, separator);
            }
            target.set(key, value);
          }
          target.setComments(key, source.getComments(key));
          target.setInlineComments(key, source.getInlineComments(key));
        });
  }
}
