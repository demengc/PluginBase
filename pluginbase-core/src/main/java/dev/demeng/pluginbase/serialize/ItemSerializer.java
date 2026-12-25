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
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.UnaryOperator;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.Registry;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.jspecify.annotations.Nullable;

/**
 * The YAML serializer for Bukkit {@link ItemStack}s.
 *
 * <p>Items use {@code material}, {@code amount}, {@code name}, {@code item-name} and {@code lore}.
 * Bukkit serializes the remaining {@link ItemMeta} under {@code meta}. Handwritten configurations
 * can also specify {@code enchants}, {@code flags}, {@code glow}, {@code unbreakable}, {@code
 * damage}, numeric {@code custom-model-data} and {@code skull} (username, UUID or Base64 texture).
 */
@NoArgsConstructor(access = AccessLevel.PACKAGE)
public class ItemSerializer {

  /**
   * Serializes the item stack into the configuration section. The configuration file is not saved
   * after serialization.
   *
   * @param section The section the item stack will be serialized into
   */
  public static void serialize(final ItemStack stack, final ConfigurationSection section) {
    section.set("material", stack.getType().name());
    section.set("amount", stack.getAmount());
    for (final String key :
        List.of(
            "enchants", "flags", "glow", "unbreakable", "damage", "custom-model-data", "skull")) {
      section.set(key, null);
    }

    // Keep translatable text editable, and let Bukkit preserve item-specific data.
    final ItemMeta meta = stack.getItemMeta();
    section.set("name", meta != null && meta.hasDisplayName() ? meta.getDisplayName() : null);
    section.set("item-name", meta != null && meta.hasItemName() ? meta.getItemName() : null);
    section.set("lore", meta == null ? null : meta.getLore());
    if (meta != null) {
      meta.setDisplayName(null);
      meta.setItemName(null);
      meta.setLore(null);
    }
    section.set("meta", stack.hasItemMeta() ? meta : null);
  }

  /**
   * Deserializes the configuration section into an item stack.
   *
   * @param section The configuration section to deserialize
   * @param transformer The transformer for strings in the item
   * @return The deserialized item stack
   */
  public static ItemStack deserialize(
      final ConfigurationSection section, @Nullable final UnaryOperator<String> transformer) {
    final String skull = section.getString("skull");
    final String material =
        section.getString("material", skull == null ? "BARRIER" : "PLAYER_HEAD");
    final ItemStack stack =
        ItemBuilder.getMaterialSafe(material)
            .orElseThrow(() -> new IllegalArgumentException("Invalid item material: " + material));
    stack.setAmount(section.getInt("amount", 1));
    if (section.get("meta") instanceof ItemMeta saved) {
      stack.setItemMeta(saved);
    }
    final ItemMeta meta = stack.getItemMeta();
    if (meta == null) {
      return stack;
    }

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
          lore.stream().flatMap(line -> Arrays.stream(line.split("\\R", -1))).map(format).toList());
    }
    applyOptions(section, meta);
    stack.setItemMeta(meta);
    if (!(meta instanceof SkullMeta) || skull == null || skull.isBlank()) {
      return stack;
    }
    final ItemBuilder builder = ItemBuilder.create(stack);
    if (skull.length() == 36) {
      return builder.skullOwner(UUID.fromString(skull)).get();
    }
    return skull.length() <= 16
        ? builder.skullOwner(skull).get()
        : builder.skullTexture(skull).get();
  }

  private static void applyOptions(final ConfigurationSection section, final ItemMeta meta) {
    if (section.isBoolean("unbreakable")) {
      meta.setUnbreakable(section.getBoolean("unbreakable"));
    }
    if (section.isBoolean("glow")) {
      meta.setEnchantmentGlintOverride(section.getBoolean("glow"));
    }
    if (section.isInt("damage") && meta instanceof Damageable damageable) {
      damageable.setDamage(section.getInt("damage"));
    }
    if (section.get("custom-model-data") instanceof Number value) {
      final CustomModelDataComponent data = meta.getCustomModelDataComponent();
      data.setFloats(List.of(value.floatValue()));
      meta.setCustomModelDataComponent(data);
    }
    final ConfigurationSection enchants = section.getConfigurationSection("enchants");
    if (enchants != null) {
      for (final String name : enchants.getKeys(false)) {
        if (name.isBlank()) {
          continue;
        }
        final Enchantment enchant = Registry.ENCHANTMENT.match(name);
        if (enchant != null) {
          meta.addEnchant(enchant, enchants.getInt(name), true);
        }
      }
    }
    final List<String> flags =
        section.get("flags") instanceof String flag
            ? List.of(flag)
            : section.getStringList("flags");
    for (final String flag : flags) {
      if (flag.equalsIgnoreCase("ALL")) {
        meta.addItemFlags(ItemFlag.values());
        break;
      }
      meta.addItemFlags(ItemFlag.valueOf(flag.toUpperCase(Locale.ROOT)));
    }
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
