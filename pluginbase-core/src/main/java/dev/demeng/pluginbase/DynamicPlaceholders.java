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

import dev.demeng.pluginbase.text.TextMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/** Applies string replacements to strings, lists and item stacks. */
public interface DynamicPlaceholders {

  /**
   * Sets the placeholders in the string.
   *
   * @param str The string to replace
   * @return The replaced string
   */
  String setPlaceholders(String str);

  /**
   * Sets the placeholders in the string.
   *
   * @param str The string to replace
   * @return The replaced string, or an empty string if the provided string is null
   */
  default String replace(@Nullable final String str) {

    if (str == null) {
      return "";
    }

    return setPlaceholders(str);
  }

  /**
   * Sets the placeholders in a string list.
   *
   * @param list The list to replace
   * @return The replaced list, or an empty list if the provided list is null
   */
  default List<String> replace(@Nullable final List<String> list) {

    if (list == null) {
      return new ArrayList<>();
    }

    final List<String> replaced = new ArrayList<>();

    for (final String str : list) {
      replaced.add(setPlaceholders(str));
    }

    return replaced;
  }

  /** Controls formatting of changed item text. String and list replacements never add colors. */
  default TextMode getItemTextMode() {
    return TextMode.COLORIZE;
  }

  /**
   * Sets placeholders in the display name, item name and lore of an item stack. Only changed text
   * is formatted according to {@link #getItemTextMode()}.
   *
   * @param stack The item stack to replace
   * @return The replaced item stack, or air if the provided stack is null
   */
  default ItemStack replace(@Nullable final ItemStack stack) {
    return Common.applyOperator(stack, this::setPlaceholders, getItemTextMode());
  }

  /**
   * Gets the function for setting the placeholders.
   *
   * @return The replacing function
   */
  default Function<String, String> toFunction() {
    return this::replace;
  }

  /**
   * Gets the unary operator for setting the placeholders.
   *
   * @return The replacing operator
   */
  default UnaryOperator<String> toOperator() {
    return this::replace;
  }
}
