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

package dev.demeng.pluginbase.menu.layout;

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.serialize.ItemSerializer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/** Parsed decorations for a chest menu. Validate custom items on the server thread before use. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class MenuFillers {

  private static final Set<String> TYPES =
      Set.of("custom", "row", "column", "border", "background");

  private final int size;
  private final Map<Integer, Filler> decorations;
  private final @Nullable Filler background;

  /**
   * Parses plain YAML without accessing the server. Native saved item stacks require the server
   * thread so they can be cloned. Positions are one-based integer sequences, such as {@code 1,
   * 3-5}. Each {@code custom} position takes an {@link ItemSerializer} section with a material.
   * Rows, columns, the border and the background take material names.
   *
   * @param section The fillers section
   * @param size The menu size in slots
   * @param materialExists Tests normalized uppercase names against supported item materials. Use a
   *     snapshot of the server's item names when parsing asynchronously
   * @return Reusable fillers for menus of this size
   * @throws IllegalArgumentException For invalid size, type, material, sequence, out-of-bounds or
   *     duplicate positions within a filler type
   * @throws IllegalStateException If a saved item must be copied outside the server thread
   */
  public static MenuFillers parse(
      final ConfigurationSection section, final int size, final Predicate<String> materialExists) {
    if (size < 9 || size > 54 || size % 9 != 0) {
      throw new IllegalArgumentException("Menu size must be a multiple of 9 from 9 to 54: " + size);
    }

    for (final String key : section.getKeys(false)) {
      if (!TYPES.contains(key)) {
        throw new IllegalArgumentException("Unknown filler type: " + key);
      }
    }

    final Map<Integer, Filler> rows = positions(section, "row", size / 9, materialExists);
    final Map<Integer, Filler> columns = positions(section, "column", 9, materialExists);
    final Map<Integer, Filler> decorations = positions(section, "custom", size, materialExists);
    final Filler border = simple(section, "border", materialExists);
    final Filler background = simple(section, "background", materialExists);

    for (int slot = 0; slot < size; slot++) {
      final Filler row = rows.get(slot / 9);
      final Filler column = columns.get(slot % 9);
      if (row != null) {
        decorations.putIfAbsent(slot, row);
      } else if (column != null) {
        decorations.putIfAbsent(slot, column);
      } else if (border != null && isBorder(slot, size)) {
        decorations.putIfAbsent(slot, border);
      }
    }
    return new MenuFillers(size, Map.copyOf(decorations), background);
  }

  /** Returns the zero-based slots occupied by decorations, excluding the background. */
  public Set<Integer> decorativeSlots() {
    return decorations.keySet();
  }

  /**
   * Deserializes each custom item without a viewer or translator before activating a configuration.
   *
   * @throws IllegalArgumentException If a custom item is invalid, with its one-based slot
   * @throws IllegalStateException If called outside the server thread
   */
  public void validateItems() {
    Menu.checkServerThread();
    for (int slot = 0; slot < size; slot++) {
      final Filler filler = decorations.get(slot);
      if (filler != null && filler.custom() != null) {
        customItem(slot, filler.custom(), null);
      }
    }
  }

  static ItemStack customItem(
      final int slot,
      final ConfigurationSection custom,
      @Nullable final UnaryOperator<String> translator) {
    try {
      final Object amount = custom.get("amount");
      if (amount != null
          && (!(amount instanceof Number number)
              || number.doubleValue() != number.intValue()
              || number.intValue() < 1)) {
        throw new IllegalArgumentException("Expected a positive integer amount");
      }
      final ItemStack stack = ItemSerializer.deserialize(custom, translator);
      if (stack.getType().isAir() || stack.getAmount() < 1) {
        throw new IllegalArgumentException("Item is empty");
      }
      if (stack.getAmount() > stack.getMaxStackSize()) {
        throw new IllegalArgumentException(
            "Item amount exceeds maximum stack size " + stack.getMaxStackSize());
      }
      return stack;
    } catch (final RuntimeException ex) {
      final String reason =
          ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
      throw new IllegalArgumentException("custom." + (slot + 1) + ": " + reason, ex);
    }
  }

  int size() {
    return size;
  }

  @Nullable Filler at(final int slot) {
    return decorations.getOrDefault(slot, background);
  }

  static boolean isBorder(final int slot, final int size) {
    return slot < 9 || slot >= size - 9 || slot % 9 == 0 || slot % 9 == 8;
  }

  private static Map<Integer, Filler> positions(
      final ConfigurationSection section,
      final String type,
      final int limit,
      final Predicate<String> materialExists) {
    final Map<Integer, Filler> result = new HashMap<>();
    final Object configured = section.get(type);
    if (configured == null) {
      return result;
    }
    if (!(configured instanceof ConfigurationSection entries)) {
      throw new IllegalArgumentException(type + " must be a section of positions");
    }

    for (final var entry : entries.getValues(false).entrySet()) {
      final String sequence = entry.getKey();
      final String path = type + "." + sequence;
      final Filler filler =
          type.equals("custom")
              ? custom(entry.getValue(), path, materialExists)
              : new Filler(material(entry.getValue(), path, materialExists), null);
      try {
        Common.forEachInt(
            sequence,
            position -> {
              if (position < 1 || position > limit) {
                throw new IllegalArgumentException("Use positions from 1 to " + limit);
              }
              if (result.putIfAbsent(position - 1, filler) != null) {
                throw new IllegalArgumentException("Duplicate position " + position);
              }
            });
      } catch (final IllegalArgumentException ex) {
        throw new IllegalArgumentException(path + ": " + ex.getMessage(), ex);
      }
    }
    return result;
  }

  private static @Nullable Filler simple(
      final ConfigurationSection section,
      final String key,
      final Predicate<String> materialExists) {
    final Object value = section.get(key);
    return value == null ? null : new Filler(material(value, key, materialExists), null);
  }

  private static Filler custom(
      final Object value, final String path, final Predicate<String> materialExists) {
    if (!(value instanceof ConfigurationSection item)) {
      throw new IllegalArgumentException(path + " must be an item section");
    }
    final boolean saved = item.contains("item", true);
    if (saved && !item.contains("material", true)) {
      throw new IllegalArgumentException(path + ".material is required for a saved item");
    }
    final String name = material(item.get("material"), path + ".material", materialExists);
    final MemoryConfiguration copy = snapshot(item);
    final ConfigurationSection defaults = item.getDefaultSection();
    if (defaults != null && !saved) {
      copy.setDefaults(snapshot(defaults));
    }
    copy.set("material", name);
    return new Filler(name, copy);
  }

  private static MemoryConfiguration snapshot(final ConfigurationSection item) {
    final MemoryConfiguration copy = new MemoryConfiguration();
    final var root = item.getRoot();
    if (root != null) {
      copy.options().pathSeparator(root.options().pathSeparator());
    }
    copySection(item, copy);
    return copy;
  }

  private static void copySection(
      final ConfigurationSection source, final ConfigurationSection copy) {
    source
        .getValues(false)
        .forEach((key, value) -> {
          if (value instanceof ConfigurationSection section) {
            copySection(section, copy.createSection(key));
          } else if (value instanceof List<?> list) {
            if (key.equals("item")
                && list.size() == 1
                && list.getFirst() instanceof ItemStack saved) {
              Menu.checkServerThread();
              copy.set(key, List.of(saved.clone()));
            } else {
              copy.set(key, new ArrayList<>(list));
            }
          } else {
            copy.set(key, value);
          }
        });
  }

  private static String material(
      @Nullable final Object value, final String path, final Predicate<String> materialExists) {
    if (value instanceof String text) {
      final String name =
          text.strip()
              .toUpperCase(Locale.ROOT)
              .replaceAll("\\s+", "_")
              .replaceFirst("^MINECRAFT:", "");
      if (!name.isEmpty() && !name.equals("AIR") && materialExists.test(name)) {
        return name;
      }
    }
    throw new IllegalArgumentException("Invalid material at " + path + ": " + value);
  }

  record Filler(String material, @Nullable ConfigurationSection custom) {}
}
