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
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.jspecify.annotations.Nullable;

/**
 * The YAML serializer for Bukkit {@link ItemStack}s.
 *
 * <p>Items use {@code material}, {@code amount}, {@code name}, {@code item-name} and {@code lore}.
 * Handwritten configurations can also specify {@code enchants}, {@code flags}, {@code glow}, {@code
 * unbreakable}, {@code damage}, {@code hide-tooltip}, {@code item-model}, {@code custom-model-data}
 * and {@code skull} (username, UUID or Base64 texture).
 *
 * <p>The {@code custom-model-data} is a number, a list of numbers, or a section with any of the
 * lists {@code floats}, {@code flags}, {@code strings} and {@code colors}. Colors use the {@code
 * #RRGGBB} format.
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

  private static final List<String> OPTION_KEYS =
      List.of(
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
          "custom-model-data",
          "skull",
          "item");

  private static final Pattern COLOR_PATTERN = Pattern.compile("#[A-Fa-f0-9]{6}");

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
    final ItemStack restored =
        ItemBuilder.create(stripped).meta(meta -> applyText(extracted, meta, null)).get();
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
    final ConfigurationSection section = source.isSet("item") ? withoutDefaults(source) : source;
    final String skull = section.getString("skull");
    final ItemStack stack = readBaseItem(section, skull == null ? "BARRIER" : "PLAYER_HEAD");
    final ItemMeta meta = stack.getItemMeta();
    if (meta == null) {
      return stack;
    }

    applyText(section, meta, transformer);
    applyOptions(section, meta);
    stack.setItemMeta(meta);
    final ItemBuilder builder = ItemBuilder.create(stack);
    if (section.isInt("damage")) {
      builder.damage(section.getInt("damage"));
    }
    if (!(meta instanceof SkullMeta) || skull == null || skull.isBlank()) {
      return builder.get();
    }
    if (skull.length() == 36) {
      return builder.skullOwner(UUID.fromString(skull)).get();
    }
    return skull.length() <= 16
        ? builder.skullOwner(skull).get()
        : builder.skullTextureOrThrow(skull).get();
  }

  private static ConfigurationSection withoutDefaults(final ConfigurationSection section) {
    final YamlConfiguration copy = new YamlConfiguration();
    section.getValues(false).forEach(copy::set);
    return copy;
  }

  private static ItemStack readBaseItem(
      final ConfigurationSection section, final String defaultMaterial) {
    final ItemStack saved = readSavedItem(section);
    // getString(key, fallback) would skip the value from the configuration's defaults.
    final String configured = section.getString("material");
    if (configured == null && saved != null) {
      return withAmount(saved, section);
    }

    final String material = configured == null ? defaultMaterial : configured;
    final ItemStack stack =
        ItemBuilder.getMaterialSafe(material)
            .orElseThrow(() -> new IllegalArgumentException("Invalid item material: " + material));
    if (saved == null) {
      return withAmount(stack, section);
    }
    if (saved.getType() != stack.getType()) {
      // Setting meta made for another material directly can discard all of it.
      final ItemMeta meta = saved.getItemMeta();
      stack.setItemMeta(meta == null ? null : Bukkit.getItemFactory().asMetaFor(meta, stack));
      stack.setAmount(saved.getAmount());
      return withAmount(stack, section);
    }
    return withAmount(saved, section);
  }

  private static ItemStack withAmount(final ItemStack stack, final ConfigurationSection section) {
    final Number amount = section.getObject("amount", Number.class);
    if (amount != null) {
      stack.setAmount(amount.intValue());
    }
    return stack;
  }

  private static @Nullable ItemStack readSavedItem(final ConfigurationSection section) {
    if (!section.contains("item")) {
      return null;
    }
    if (section.get("item") instanceof List<?> list
        && list.size() == 1
        && list.getFirst() instanceof ItemStack item
        && item.getType() != Material.AIR) {
      return item.clone();
    }
    throw new IllegalArgumentException(
        "The saved item data cannot be read. It may be damaged, or written by another server"
            + " platform or version");
  }

  private static void applyText(
      final ConfigurationSection section,
      final ItemMeta meta,
      @Nullable final UnaryOperator<String> transformer) {
    final UnaryOperator<String> format =
        str -> Text.colorize(Common.applyOperator(str, transformer));
    final String name = section.getString("name");
    if (name != null) {
      meta.setDisplayName(name.isEmpty() ? " " : format.apply(name));
    }
    final String itemName = section.getString("item-name");
    if (itemName != null) {
      meta.setItemName(itemName.isEmpty() ? " " : format.apply(itemName));
    }
    if (section.contains("lore")) {
      final List<String> lore =
          section.get("lore") instanceof String line
              ? List.of(line)
              : section.getStringList("lore");
      meta.setLore(
          lore.stream().map(format).flatMap(line -> Arrays.stream(line.split("\\R", -1))).toList());
    }
  }

  private static void applyOptions(final ConfigurationSection section, final ItemMeta meta) {
    if (section.isBoolean("unbreakable")) {
      meta.setUnbreakable(section.getBoolean("unbreakable"));
    }
    if (section.isBoolean("glow")) {
      // An explicit false would keep the item from stacking with items that have no override.
      meta.setEnchantmentGlintOverride(section.getBoolean("glow") ? true : null);
    }
    if (section.isBoolean("hide-tooltip")) {
      meta.setHideTooltip(section.getBoolean("hide-tooltip"));
    }
    final String itemModel = section.getString("item-model");
    if (itemModel != null) {
      final NamespacedKey key = parseKey(itemModel);
      if (key == null) {
        throw new IllegalArgumentException("Invalid item model: " + itemModel);
      }
      meta.setItemModel(key);
    }
    applyModelData(section, meta);
    // getConfigurationSection would return an empty section for one from the configuration's
    // defaults.
    final Object enchantments = section.get("enchants");
    if (enchantments != null) {
      if (!(enchantments instanceof ConfigurationSection enchants)) {
        throw new IllegalArgumentException("Enchantments must be a section of names and levels");
      }
      for (final String name : enchants.getKeys(false)) {
        final NamespacedKey key = parseKey(name);
        final Enchantment enchant = key == null ? null : Registry.ENCHANTMENT.get(key);
        if (enchant == null) {
          throw new IllegalArgumentException("Invalid enchantment: " + name);
        }
        if (!(enchants.get(name) instanceof Number level)
            || level.doubleValue() != level.intValue()) {
          throw new IllegalArgumentException("Invalid level of enchantment: " + name);
        }
        meta.addEnchant(enchant, level.intValue(), true);
      }
    }
    final List<?> flags =
        switch (section.get("flags")) {
          case null -> List.of();
          case List<?> list -> list;
          case Object flag -> List.of(flag);
        };
    for (final Object flag : flags) {
      final String name = String.valueOf(flag).toUpperCase(Locale.ROOT);
      meta.addItemFlags(
          name.equals("ALL")
              ? ItemBuilder.getHideableFlags()
              : new ItemFlag[] {ItemFlag.valueOf(name)});
    }
  }

  private static void applyModelData(final ConfigurationSection section, final ItemMeta meta) {
    final CustomModelDataComponent data = meta.getCustomModelDataComponent();
    switch (section.get("custom-model-data")) {
      case Number number ->
          data.setFloats(parseModelData(List.of(number), ItemSerializer::parseFloat));
      case List<?> floats -> data.setFloats(parseModelData(floats, ItemSerializer::parseFloat));
      case ConfigurationSection lists -> {
        if (lists.contains("floats")) {
          data.setFloats(parseModelData(lists.get("floats"), ItemSerializer::parseFloat));
        }
        if (lists.contains("flags")) {
          data.setFlags(
              parseModelData(
                  lists.get("flags"), flag -> flag instanceof Boolean bool ? bool : null));
        }
        if (lists.contains("strings")) {
          data.setStrings(parseModelData(lists.get("strings"), ItemSerializer::parseString));
        }
        if (lists.contains("colors")) {
          data.setColors(parseModelData(lists.get("colors"), ItemSerializer::parseColor));
        }
      }
      case null -> {
        return;
      }
      case Object invalid ->
          throw new IllegalArgumentException("Invalid custom model data: " + invalid);
    }
    meta.setCustomModelDataComponent(data);
  }

  // Item models refer to these values by index, so an invalid value cannot be skipped.
  private static <T> List<T> parseModelData(
      @Nullable final Object values, final Function<Object, @Nullable T> parser) {
    if (!(values instanceof List<?> list)) {
      throw new IllegalArgumentException("Custom model data must be a list: " + values);
    }
    final List<T> parsed = new ArrayList<>();
    for (final Object value : list) {
      final T result = value == null ? null : parser.apply(value);
      if (result == null) {
        throw new IllegalArgumentException("Invalid custom model data: " + value);
      }
      parsed.add(result);
    }
    return parsed;
  }

  private static @Nullable Float parseFloat(final Object value) {
    return value instanceof Number number && Float.isFinite(number.floatValue())
        ? number.floatValue()
        : null;
  }

  private static @Nullable String parseString(final Object value) {
    // YAML reads unquoted text such as 1 or true as another type.
    return value instanceof String || value instanceof Number || value instanceof Boolean
        ? value.toString()
        : null;
  }

  private static @Nullable Color parseColor(final Object value) {
    return value instanceof String str && COLOR_PATTERN.matcher(str).matches()
        ? Color.fromRGB(Integer.parseInt(str.substring(1), 16))
        : null;
  }

  private static @Nullable NamespacedKey parseKey(final String str) {
    final String normalized = str.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", "_");
    return normalized.isEmpty() ? null : NamespacedKey.fromString(normalized);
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
