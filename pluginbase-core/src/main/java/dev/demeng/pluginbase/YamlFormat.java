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
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.DumperOptions.FlowStyle;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.comments.CommentType;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.nodes.CollectionNode;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

/** Splices simple changes into the original text. The caller verifies the result with Bukkit. */
final class YamlFormat {

  private final String source;
  private final String before;
  private final String after;
  private final Map<String, String> renames;
  private final char separator;
  private final String newline;
  private final Yaml yaml;
  private final StringBuilder output = new StringBuilder();
  private int cursor;

  private YamlFormat(
      final String source,
      final String before,
      final String after,
      final Map<String, String> renames,
      final char separator) {
    final LoaderOptions options = new LoaderOptions();
    options.setProcessComments(true);
    yaml = new Yaml(options);
    newline = source.contains("\r\n") ? "\r\n" : "\n";
    this.source = source.endsWith("\n") ? source : source + newline;
    this.before = before;
    this.after = after;
    this.renames = renames;
    this.separator = separator;
  }

  static String render(
      final String source,
      final String before,
      final String after,
      final Map<String, String> renames,
      final char separator) {
    try {
      return new YamlFormat(source, before, after, renames, separator)
          .render(source.endsWith("\n"));
    } catch (final RuntimeException | StackOverflowError unsupported) {
      return after;
    }
  }

  private String render(final boolean finalNewline) {
    section(
        "",
        yaml.compose(new StringReader(source)),
        yaml.compose(new StringReader(before)),
        yaml.compose(new StringReader(after)));
    output.append(source, cursor, source.length());
    if (!finalNewline && !output.isEmpty()) {
      output.setLength(output.length() - newline.length());
    }
    return output.toString();
  }

  private void section(
      final String prefix, final Node raw, final @Nullable Node original, final Node desired) {
    if (raw instanceof MappingNode map && map.getValue().isEmpty()) {
      throw new IllegalArgumentException();
    }
    final Map<String, NodeTuple> old = original == null ? Map.of() : entries(original);
    final var remaining = entries(desired);
    for (final var entry : entries(raw).entrySet()) {
      final String key = entry.getKey();
      final String path = prefix + key;
      final String renamed = renames.getOrDefault(path, path);
      final String name = renamed.substring(renamed.lastIndexOf(separator) + 1);
      final NodeTuple pair = entry.getValue();
      final NodeTuple previous = old.get(key);
      if (previous == null) {
        // Bukkit omits null values, sometimes leaving the whole section empty.
        if (Tag.NULL.equals(pair.getValueNode().getTag()) && !remaining.containsKey(key)) {
          continue;
        }
        throw new IllegalArgumentException();
      }
      final NodeTuple next = remaining.remove(name);
      final boolean first = isFirstKey(prefix, raw, pair);
      if (next == null) {
        replace(start(source, pair, first), end(source, pair.getValueNode()), "");
        continue;
      }
      final String comments = comments(after, next, isFirstKey(prefix, desired, next));
      if (!comments.equals(comments(before, previous, isFirstKey(prefix, original, previous)))) {
        replace(start(source, pair, first), lineStart(source, pair), reindent(comments, next, raw));
      }
      if (!key.equals(name)) {
        scalar(pair.getKeyNode(), next.getKeyNode());
      }
      final Node value = pair.getValueNode();
      final Node from = previous.getValueNode();
      final Node to = next.getValueNode();
      if (from instanceof ScalarNode a && to instanceof ScalarNode b) {
        if (!a.getTag().equals(b.getTag()) || !a.getValue().equals(b.getValue())) {
          scalar(value, to);
        }
        inlineComment(value, a, b);
      } else if (value instanceof MappingNode a
          && to instanceof MappingNode b
          && a.getValue().isEmpty() != b.getValue().isEmpty()
          && a.getValue().stream()
              .noneMatch(child -> Tag.NULL.equals(child.getValueNode().getTag()))) {
        // Switching between {} and a block changes the parent line too.
        final int colon = offset(after, next.getKeyNode().getEndMark());
        replace(
            offset(source, pair.getKeyNode().getEndMark()),
            end(source, value),
            fragment(next, raw, colon).stripLeading());
      } else if (!slice(before, from).equals(slice(after, to))) {
        section(path + separator, value, from, to);
      }
    }

    if (!remaining.isEmpty()) {
      final int at = end(source, raw);
      for (final NodeTuple pair : remaining.values()) {
        final int start = start(after, pair, isFirstKey(prefix, desired, pair));
        replace(at, at, fragment(pair, raw, start));
      }
    }
  }

  private String fragment(final NodeTuple pair, final Node parent, final int start) {
    return reindent(after.substring(start, end(after, pair.getValueNode())), pair, parent);
  }

  private String reindent(final String text, final NodeTuple pair, final Node parent) {
    final int indent =
        parent.getStartMark().getColumn() - pair.getKeyNode().getStartMark().getColumn();
    return text.indent(indent).replace("\n", newline);
  }

  private Map<String, NodeTuple> entries(final Node node) {
    if (!(node instanceof MappingNode map)
        || (map.getFlowStyle() != FlowStyle.BLOCK && !map.getValue().isEmpty())) {
      throw new IllegalArgumentException();
    }
    final Map<String, NodeTuple> result = new LinkedHashMap<>();
    for (final NodeTuple pair : map.getValue()) {
      if (!(pair.getKeyNode() instanceof ScalarNode key)
          || !Tag.STR.equals(key.getTag())
          || key.getValue().indexOf(separator) >= 0
          || pair.getValueNode().getAnchor() != null
          || result.put(key.getValue(), pair) != null) {
        throw new IllegalArgumentException();
      }
    }
    return result;
  }

  private void scalar(final Node raw, final Node desired) {
    if (!(raw instanceof ScalarNode from)
        || !(desired instanceof ScalarNode to)
        || from.getStartMark().getLine() != from.getEndMark().getLine()
        || to.getStartMark().getLine() != to.getEndMark().getLine()) {
      throw new IllegalArgumentException();
    }
    String text = slice(after, to);
    if (Tag.STR.equals(to.getTag()) && !from.isPlain()) {
      final StringWriter writer = new StringWriter();
      yaml.serialize(
          new ScalarNode(Tag.STR, to.getValue(), null, null, from.getScalarStyle()), writer);
      text = writer.toString().stripTrailing();
    }
    replace(offset(source, from.getStartMark()), offset(source, from.getEndMark()), text);
  }

  private void inlineComment(final Node raw, final ScalarNode from, final ScalarNode to) {
    final var old = from.getInLineComments();
    final var next = to.getInLineComments();
    if (!(raw instanceof ScalarNode)
        || old.size() > 1
        || next.size() > 1
        || raw.getStartMark().getLine() != raw.getEndMark().getLine()) {
      return;
    }
    final String comment = next.isEmpty() ? "" : "#" + next.getFirst().getValue();
    if (comment.equals(old.isEmpty() ? "" : "#" + old.getFirst().getValue())) {
      return;
    }
    final int at = offset(source, raw.getEndMark());
    if (raw.getInLineComments().isEmpty()) {
      replace(at, at, " " + comment);
    } else {
      final var existing = raw.getInLineComments().getFirst();
      replace(
          comment.isEmpty() ? at : offset(source, existing.getStartMark()),
          offset(source, existing.getEndMark()),
          comment);
    }
  }

  private void replace(final int start, final int end, final String text) {
    output.append(source, cursor, start).append(text);
    cursor = end;
  }

  private static String slice(final String text, final Node node) {
    if (node instanceof MappingNode map && map.getFlowStyle() == FlowStyle.BLOCK) {
      return text.substring(start(text, map.getValue().getFirst(), false), end(text, map));
    }
    return text.substring(offset(text, node.getStartMark()), offset(text, last(node).getEndMark()));
  }

  private static boolean isFirstKey(
      final String prefix, final @Nullable Node parent, final NodeTuple pair) {
    return prefix.isEmpty()
        && parent != null
        && pair.getKeyNode().getStartMark().getIndex() == parent.getStartMark().getIndex();
  }

  private static String comments(final String text, final NodeTuple pair, final boolean first) {
    final var comments = pair.getKeyNode().getBlockComments();
    if (comments == null || comments.isEmpty()) {
      return "";
    }
    return text.substring(start(text, pair, first), lineStart(text, pair));
  }

  private static int lineStart(final String text, final NodeTuple pair) {
    final Mark key = pair.getKeyNode().getStartMark();
    return offset(text, key) - key.getColumn();
  }

  private static int start(final String text, final NodeTuple pair, final boolean first) {
    final Node key = pair.getKeyNode();
    Mark mark = key.getStartMark();
    if (key.getBlockComments() != null) {
      for (final var comment : key.getBlockComments().reversed()) {
        // Bukkit treats the comments above the last blank line as the file header.
        if (first && comment.getCommentType() == CommentType.BLANK_LINE) {
          break;
        }
        mark = comment.getStartMark();
      }
    }
    return offset(text, mark) - mark.getColumn();
  }

  private static int end(final String text, final Node node) {
    final Mark mark = last(node).getEndMark();
    final int offset = offset(text, mark);
    if (mark.getColumn() == 0) {
      return offset;
    }
    final int lf = text.indexOf('\n', offset);
    return lf < 0 ? text.length() : lf + 1;
  }

  // Block collection end marks can extend past the following key's comments.
  private static Node last(final Node node) {
    if (node instanceof CollectionNode<?> collection
        && collection.getFlowStyle() == FlowStyle.BLOCK) {
      return last(
          node instanceof MappingNode map
              ? map.getValue().getLast().getValueNode()
              : ((SequenceNode) node).getValue().getLast());
    }
    return node;
  }

  private static int offset(final String text, final Mark mark) {
    // SnakeYAML counts Unicode code points, Java string offsets count UTF-16 units.
    return text.offsetByCodePoints(0, mark.getIndex());
  }
}
