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

package dev.demeng.pluginbase.model;

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.DynamicPlaceholders;
import java.util.Comparator;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.Data;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * A shorthand version of {@link DynamicPlaceholders}, allowing for string placeholders to be easily
 * applied on strings, lists, and item stacks.
 */
@Data(staticConstructor = "of")
public class Placeholders implements DynamicPlaceholders {

  private final UnaryOperator<String> placeholderReplacer;

  /**
   * Snapshots literal tokens for simultaneous replacement, preferring the longest token at each
   * position. Apply to formatted text so inserted values are never colorized or expanded again.
   *
   * @throws IllegalArgumentException If a token is empty
   */
  public static Placeholders literal(final Map<String, String> replacements) {
    final Map<String, String> values = Map.copyOf(replacements);
    if (values.isEmpty()) {
      return of(UnaryOperator.identity());
    }
    if (values.containsKey("")) {
      throw new IllegalArgumentException("Replacement token cannot be empty");
    }
    final Pattern tokens =
        Pattern.compile(
            values.keySet().stream()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote)
                .collect(Collectors.joining("|")));
    return new Placeholders(text -> replace(text, tokens, values)) {
      @Override
      public ItemStack replace(@Nullable final ItemStack stack) {
        return Common.applyOperator(stack, this::setPlaceholders, false);
      }
    };
  }

  /**
   * Replaces placeholders in one pass using the first capture group as the key, or the entire match
   * if the pattern has no groups. Unknown placeholders remain intact. Values are inserted verbatim,
   * including any existing section-sign formatting.
   */
  public static String replace(
      final String text, final Pattern tokens, final Map<String, String> values) {
    return tokens
        .matcher(text)
        .replaceAll(match -> {
          final String key = match.group(match.groupCount() == 0 ? 0 : 1);
          return Matcher.quoteReplacement(
              key == null ? match.group() : values.getOrDefault(key, match.group()));
        });
  }

  @Override
  public String setPlaceholders(final String str) {
    return placeholderReplacer.apply(str);
  }
}
