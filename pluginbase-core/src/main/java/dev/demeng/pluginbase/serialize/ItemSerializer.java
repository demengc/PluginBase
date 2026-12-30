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

package dev.demeng.pluginbase.serialize;

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.text.Text;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jspecify.annotations.Nullable;

/**
 * The YAML serializer for Bukkit {@link ItemStack}s.
 *
 * <p>For repeated builds, parse the section once with {@link
 * ItemTemplate#parse(ConfigurationSection)}. All operations here require the server thread.
 *
 * <p>Anything that {@link #serialize} cannot express with the text keys is kept under {@code item}
 * as an item serialized by Bukkit. All other keys apply on top of it, so editing them has an
 * effect. Changing {@code material} keeps the data that the new material supports.
 *
 * <p>To store items where nobody edits them, such as in a database column, use {@link
 * #encode(ItemStack...)} and {@link #decode(String)}.
 */
@NoArgsConstructor(access = AccessLevel.PACKAGE)
public class ItemSerializer {

  private static final String ENCODED_ITEMS_KEY = "items";

  // Bukkit reads an item that it cannot deserialize as null, so an empty slot needs its own value.
  private static final String ENCODED_EMPTY_SLOT = "empty";

  static final List<String> META_KEYS =
      Stream.concat(
              Stream.of(
                  "name",
                  "item-name",
                  "lore",
                  "enchants",
                  "flags",
                  "glow",
                  "unbreakable",
                  "damage",
                  "hide-tooltip",
                  "item-model",
                  "custom-model-data"),
              ItemOptions.KEYS.stream())
          .toList();

  private static final List<String> OPTION_KEYS =
      Stream.concat(META_KEYS.stream(), Stream.of("skull", "item")).toList();

  /**
   * Serializes the item stack into the configuration section. The configuration file is not saved
   * after serialization. If the configuration uses {@code copyDefaults}, Bukkit adds its defaults
   * for the section to the saved item.
   *
   * <p>The names and lore are written as editable text if that text recreates them exactly. Text
   * that it cannot recreate, such as custom fonts, translations or a literal {@code &} before a
   * color code character, is kept under {@code item} with the rest of the item data.
   *
   * @param stack The item stack to serialize
   * @param section The section the item stack will be serialized into
   */
  public static void serialize(final ItemStack stack, final ConfigurationSection section) {
    OPTION_KEYS.forEach(key -> section.set(key, null));
    final boolean hasDefaults = OPTION_KEYS.stream().anyMatch(section::contains);
    section.set("material", stack.getType().name());
    section.set("amount", stack.getAmount());

    ItemStack rest = stack.clone();
    rest.setAmount(1);
    final ItemMeta meta = rest.getItemMeta();
    if (meta != null) {
      if (meta.hasDisplayName()) {
        rest = extractText(rest, section, "name", meta.getDisplayName());
      }
      if (meta.hasItemName()) {
        rest = extractText(rest, section, "item-name", meta.getItemName());
      }
      if (meta.hasLore()) {
        rest = extractText(rest, section, "lore", meta.getLore());
      }
    }
    // The item key also keeps deserialize from adding the configuration's defaults to this item.
    if (hasDefaults || !rest.equals(new ItemStack(rest.getType()))) {
      // Bukkit drops the key of an item that it cannot deserialize, but keeps the list around it.
      section.set("item", List.of(rest));
    }
  }

  /** Moves a text field from the item to the section, unless loading it would change the item. */
  private static ItemStack extractText(
      final ItemStack stack,
      final ConfigurationSection section,
      final String key,
      @Nullable final Object text) {
    final ItemStack stripped =
        ItemBuilder.create(stack)
            .meta(meta -> {
              switch (key) {
                case "name" -> meta.setDisplayName(null);
                case "item-name" -> meta.setItemName(null);
                default -> meta.setLore(null);
              }
            })
            .get();
    final YamlConfiguration extracted = new YamlConfiguration();
    extracted.set(key, text);
    final ItemTemplate.ItemText fields = ItemTemplate.ItemText.parse(extracted);
    final ItemStack restored =
        ItemBuilder.create(stripped).meta(meta -> fields.apply(meta, Text::colorize)).get();
    if (!restored.equals(stack)) {
      return stack;
    }
    section.set(key, text);
    return stripped;
  }

  /**
   * Deserializes the configuration section into an item stack.
   *
   * @param source The configuration section to deserialize. The configuration's defaults apply only
   *     if the section itself has no {@code item} key
   * @param transformer The transformer for the names and lore in the section. Text kept under
   *     {@code item} is not transformed
   * @return The deserialized item stack
   * @throws IllegalArgumentException If an option is invalid or the data under {@code item} cannot
   *     be read, such as when it was written on Paper and is read on Spigot
   */
  public static ItemStack deserialize(
      final ConfigurationSection source, @Nullable final UnaryOperator<String> transformer) {
    return ItemTemplate.parse(source).build(overrides -> overrides.transform(transformer));
  }

  /**
   * Encodes item stacks, such as the contents of an inventory, into a string that can be stored in
   * a database column. The string is the Base64 form of a compressed YAML document in which Bukkit
   * serializes each item natively, so it contains only ASCII characters and no line breaks.
   *
   * <p>Data written on Paper may not be readable on Spigot, as the platforms serialize items
   * differently.
   *
   * @param items The item stacks, where null and air are empty slots
   * @return The encoded item stacks
   */
  public static String encode(@Nullable final ItemStack... items) {
    final List<Object> slots = new ArrayList<>();
    for (final ItemStack item : items) {
      slots.add(item == null || item.getType() == Material.AIR ? ENCODED_EMPTY_SLOT : item);
    }
    final YamlConfiguration yaml = new YamlConfiguration();
    yaml.set(ENCODED_ITEMS_KEY, slots);
    // The start of a YAML list is a valid, shorter list. The length and checksum that GZIP stores
    // reveal a string that was cut off, for example by a column that is too small.
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (final GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
      gzip.write(yaml.saveToString().getBytes(StandardCharsets.UTF_8));
    } catch (final IOException ex) {
      throw new UncheckedIOException(ex);
    }
    return Base64.getEncoder().encodeToString(bytes.toByteArray());
  }

  /**
   * Decodes item stacks from a string created by {@link #encode(ItemStack...)}.
   *
   * @param encoded The encoded item stacks
   * @return The item stacks in an array of the original length, where empty slots are null
   * @throws IllegalArgumentException If the string is malformed or incomplete, or any of its items
   *     cannot be read
   */
  public static @Nullable ItemStack[] decode(final String encoded) {
    final YamlConfiguration yaml = new YamlConfiguration();
    try (final GZIPInputStream gzip =
        new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(encoded)))) {
      yaml.loadFromString(new String(gzip.readAllBytes(), StandardCharsets.UTF_8));
    } catch (final IOException | InvalidConfigurationException | RuntimeException ex) {
      // Bukkit does not wrap the exceptions that YAML objects cause while they are constructed.
      throw new IllegalArgumentException("Malformed encoded items", ex);
    }

    final List<?> slots = yaml.getList(ENCODED_ITEMS_KEY);
    if (slots == null) {
      throw new IllegalArgumentException("Encoded items are missing the item list");
    }
    final @Nullable ItemStack[] items = new ItemStack[slots.size()];
    for (int i = 0; i < items.length; i++) {
      final Object slot = slots.get(i);
      if (slot instanceof ItemStack item && item.getType() != Material.AIR) {
        items[i] = item;
      } else if (!ENCODED_EMPTY_SLOT.equals(slot)) {
        throw new IllegalArgumentException("Encoded slot " + i + " is not a readable item");
      }
    }
    return items;
  }

  /**
   * Deserializes the configuration section into an item stack.
   *
   * @param section The configuration section to deserialize
   * @return The deserialized item stack
   */
  public static ItemStack deserialize(final ConfigurationSection section) {
    return deserialize(section, null);
  }

  /**
   * Deserializes the configuration section into an item stack with localization.
   *
   * @param section The configuration section to deserialize
   * @param locale The locale to use for localization
   * @param transformer The transformer for strings in the item
   * @return The deserialized item stack
   */
  public static ItemStack deserializeLocalized(
      final ConfigurationSection section,
      @Nullable final Locale locale,
      @Nullable final UnaryOperator<String> transformer) {

    return deserialize(
        section, str -> Common.applyOperator(Text.localizePlaceholders(str, locale), transformer));
  }

  public static ItemStack deserializeLocalized(
      final ConfigurationSection section, @Nullable final Locale locale) {
    return deserializeLocalized(section, locale, null);
  }

  public static ItemStack deserializeLocalized(
      final ConfigurationSection section,
      final CommandSender sender,
      @Nullable final UnaryOperator<String> transformer) {
    return deserializeLocalized(section, Text.getLocale(sender), transformer);
  }

  public static ItemStack deserializeLocalized(
      final ConfigurationSection section, final CommandSender sender) {
    return deserializeLocalized(section, Text.getLocale(sender), null);
  }

  public static ItemStack deserializeLocalizedDef(
      final ConfigurationSection section, @Nullable final UnaryOperator<String> transformer) {
    return deserializeLocalized(section, (Locale) null, transformer);
  }

  public static ItemStack deserializeLocalizedDef(final ConfigurationSection section) {
    return deserializeLocalizedDef(section, null);
  }
}
