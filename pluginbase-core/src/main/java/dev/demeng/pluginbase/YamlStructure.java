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

import java.io.StringReader;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.file.YamlConstructor;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

/** Checks information that Bukkit would silently discard while constructing a configuration. */
final class YamlStructure {

  private final YamlConstructor keys;
  private final char separator;
  private final boolean versioned;
  private final boolean rejectSerializedObjects;
  private int remaining;
  private boolean hasSerializedObjects;

  private YamlStructure(
      final LoaderOptions options,
      final char separator,
      final boolean versioned,
      final boolean rejectSerializedObjects,
      final int length) {
    this.rejectSerializedObjects = rejectSerializedObjects;
    keys = new YamlConstructor(options);
    this.separator = separator;
    this.versioned = versioned;
    // Permit large files and commonly reused anchors, but bound alias expansion before Bukkit
    // builds a separate MemorySection for every reference.
    remaining = Math.max(100_000, length);
  }

  static void load(
      final YamlConfiguration parsed,
      final String text,
      final boolean versioned,
      final boolean rejectSerializedObjects)
      throws InvalidConfigurationException {
    final LoaderOptions options = new LoaderOptions();
    options.setNestingDepthLimit(100);
    options.setCodePointLimit(Integer.MAX_VALUE);
    options.setMaxAliasesForCollections(Integer.MAX_VALUE);
    final Node root = new Yaml(options).compose(new StringReader(text));
    final YamlStructure structure =
        new YamlStructure(
            options,
            parsed.options().pathSeparator(),
            versioned,
            rejectSerializedObjects,
            text.length());
    if (root != null) {
      structure.check(root, true, true);
    }
    parsed.loadFromString(text);
    if (structure.hasSerializedObjects && root != null) {
      structure.checkObjects(root, parsed);
    }
  }

  private void check(final Node node, final boolean root, final boolean section) {
    if (node.isTwoStepsConstruction() || --remaining < 0) {
      throw problem(node, "recursive or excessively expanded YAML alias");
    }
    if (node instanceof SequenceNode sequence) {
      for (final Node item : sequence.getValue()) {
        check(item, false, section);
      }
    } else if (node instanceof MappingNode map) {
      final Set<String> names = new HashSet<>();
      final boolean paths = section && (root || !serialized(map));
      for (final var pair : map.getValue()) {
        final String name = key(pair.getKeyNode());
        if (rejectSerializedObjects
            && name.equals(ConfigurationSerialization.SERIALIZED_TYPE_KEY)) {
          throw problem(pair.getKeyNode(), "serialized Bukkit objects are not allowed");
        }
        if (!names.add(name)) {
          throw problem(pair.getKeyNode(), "duplicate key");
        }
        // A merge sequence supplies section keys. Ordinary list items remain literal maps.
        final Node child = pair.getValueNode();
        final boolean merge = Tag.MERGE.equals(pair.getKeyNode().getTag());
        check(child, false, paths && (merge || !(child instanceof SequenceNode)));
      }
      // Bukkit resolves merge keys before interpreting dotted paths. Check both the raw
      // mapping above and the effective keys below so neither operation can hide a collision.
      if (map.isMerged()) {
        keys.flattenMapping(map);
        names.clear();
        for (final var pair : map.getValue()) {
          if (!names.add(key(pair.getKeyNode()))) {
            throw problem(pair.getKeyNode(), "conflicting merged keys");
          }
        }
      }
      for (final var pair : map.getValue()) {
        final String name = key(pair.getKeyNode());
        final Node value = pair.getValueNode();
        if (paths) {
          checkPath(pair.getKeyNode(), name, names);
        }
        if (versioned && root && name.equals("config-version") && Tag.NULL.equals(value.getTag())) {
          throw new YamlConfig.Problem("config-version: expected a non-negative integer");
        }
        if (!root && name.equals(ConfigurationSerialization.SERIALIZED_TYPE_KEY)) {
          hasSerializedObjects = true;
          if (!(value instanceof ScalarNode type)
              || !Tag.STR.equals(type.getTag())
              || ConfigurationSerialization.getClassByAlias(type.getValue()) == null) {
            throw problem(value, "unknown Bukkit object type");
          }
        }
      }
    }
  }

  private void checkPath(final Node node, final String name, final Set<String> names) {
    if (name.isEmpty()) {
      throw problem(node, "empty configuration key");
    }
    for (int i = name.indexOf(separator); i >= 0; i = name.indexOf(separator, i + 1)) {
      if (i == 0 || i + 1 == name.length() || name.charAt(i - 1) == separator) {
        throw problem(node, "empty configuration path component");
      }
      if (names.contains(name.substring(0, i))) {
        throw problem(node, "conflicting configuration paths");
      }
    }
  }

  // Data can be used as mapping keys, so only report source locations for structural errors.
  private static YamlConfig.Problem problem(final Node node, final String reason) {
    final var mark = node.getStartMark();
    return new YamlConfig.Problem(
        reason + " at line " + (mark.getLine() + 1) + ", column " + (mark.getColumn() + 1));
  }

  private String key(final Node node) {
    if (!(node instanceof ScalarNode key)) {
      throw problem(node, "expected a scalar key");
    }
    return Tag.STR.equals(key.getTag()) || Tag.MERGE.equals(key.getTag())
        ? key.getValue()
        : String.valueOf(keys.construct(key));
  }

  private static boolean serialized(final MappingNode map) {
    return map.getValue().stream()
        .anyMatch(pair ->
            pair.getKeyNode() instanceof ScalarNode key
                && key.getValue().equals(ConfigurationSerialization.SERIALIZED_TYPE_KEY));
  }

  // Registered Bukkit deserializers can log a failure and return null instead of throwing.
  private void checkObjects(final Node node, final @Nullable Object value) {
    if (node instanceof MappingNode map) {
      if (!(value instanceof ConfigurationSection) && serialized(map)) {
        if (value == null) {
          throw problem(node, "could not deserialize Bukkit object");
        }
        return;
      }
      for (final var pair : map.getValue()) {
        final String key = key(pair.getKeyNode());
        final Object child =
            switch (value) {
              case ConfigurationSection section -> section.get(key, null);
              case Map<?, ?> values -> values.get(keys.construct(pair.getKeyNode()));
              case null, default -> null;
            };
        checkObjects(pair.getValueNode(), child);
      }
    } else if (node instanceof SequenceNode sequence && value instanceof List<?> list) {
      for (int i = 0; i < list.size(); i++) {
        checkObjects(sequence.getValue().get(i), list.get(i));
      }
    }
  }
}
