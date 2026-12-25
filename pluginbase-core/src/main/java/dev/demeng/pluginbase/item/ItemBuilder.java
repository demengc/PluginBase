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

package dev.demeng.pluginbase.item;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.text.Text;
import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ItemType;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;
import org.jspecify.annotations.Nullable;

/** A utility for quickly creating {@link ItemStack}s. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public class ItemBuilder {

  private static final Material DEFAULT_MATERIAL = Material.STONE;

  /** The current item stack. */
  private final ItemStack stack;

  // ---------------------------------------------------------------------------------
  // STATIC FACTORY
  // ---------------------------------------------------------------------------------

  /**
   * Creates a new builder from an existing item stack.
   *
   * @param stack The item stack to clone, replaced with STONE item stack if null
   * @return The builder
   */
  public static ItemBuilder create(@Nullable final ItemStack stack) {
    return new ItemBuilder(stack == null ? new ItemStack(DEFAULT_MATERIAL) : stack.clone());
  }

  /**
   * Creates a new builder from a material, amount, and damage.
   *
   * @param material The material of the stack, replaced with STONE if null
   * @param amount The amount of the stack
   * @param damage The damage (a.k.a. the durability) of the stack
   * @return The builder
   */
  public static ItemBuilder create(
      @Nullable final Material material, final int amount, final short damage) {
    return create(material, amount).durability(damage);
  }

  /**
   * Creates a new builder from a material and an amount.
   *
   * @param material The material of the stack, replaced with STONE if null
   * @param amount The amount of the stack
   * @return The builder
   */
  public static ItemBuilder create(@Nullable final Material material, final int amount) {
    return new ItemBuilder(new ItemStack(Common.getOrDefault(material, DEFAULT_MATERIAL), amount));
  }

  /**
   * Creates a new builder from a simple material.
   *
   * @param material The material of the stack, replaced with STONE if null
   * @return The builder
   */
  public static ItemBuilder create(@Nullable final Material material) {
    return create(material, 1);
  }

  // ---------------------------------------------------------------------------------
  // GENERAL OPTIONS
  // ---------------------------------------------------------------------------------

  /**
   * Changes the amount of the item.
   *
   * @param amount The new amount
   * @return this
   */
  public ItemBuilder amount(final int amount) {
    stack.setAmount(amount);
    return this;
  }

  /**
   * Changes the durability of the item.
   *
   * @param durability The new durability
   * @return this
   */
  public ItemBuilder durability(final short durability) {
    if (stack.getItemMeta() instanceof Damageable meta) {
      meta.setDamage(durability);
      stack.setItemMeta(meta);
    }
    return this;
  }

  /**
   * Sets the display name of the item.
   *
   * @param name The new display name, colorized internally
   * @return this
   */
  public ItemBuilder name(final String name) {
    updateMeta(meta -> meta.setDisplayName(Text.colorize(name)));
    return this;
  }

  /**
   * Adds an enchantment with customizable safety.
   *
   * @param enchant The enchantment to add
   * @param level The level of the enchantment
   * @param safe If the enchantment should be safe
   * @return this
   */
  public ItemBuilder enchant(final Enchantment enchant, final int level, final boolean safe) {
    updateMeta(meta -> meta.addEnchant(enchant, level, !safe));
    return this;
  }

  /**
   * Adds a safe enchantment.
   *
   * @param enchant The enchantment to add
   * @param level The level of the enchantment
   * @return this
   */
  public ItemBuilder enchant(final Enchantment enchant, final int level) {
    return enchant(enchant, level, true);
  }

  /**
   * Adds all the enchants specified in the map, with the key being the enchantment and the value
   * being the level.
   *
   * @param enchants The enchants to add
   * @return this
   */
  public ItemBuilder enchant(final Map<Enchantment, Integer> enchants) {
    stack.addEnchantments(enchants);
    return this;
  }

  /**
   * Removes the specified enchantment.
   *
   * @param enchant The enchantment to remove
   * @return this
   */
  public ItemBuilder unenchant(final Enchantment enchant) {
    updateMeta(meta -> meta.removeEnchant(enchant));
    return this;
  }

  /**
   * Clears any enchantments that have been applied.
   *
   * @return this
   */
  public ItemBuilder clearEnchants() {
    updateMeta(ItemMeta::removeEnchantments);
    return this;
  }

  /**
   * Sets the lore to the specified list.
   *
   * @param lore The lore lines, colorized internally
   * @return this
   */
  public ItemBuilder lore(final List<String> lore) {
    updateMeta(meta -> meta.setLore(Text.colorize(lore)));
    return this;
  }

  /**
   * Sets the lore to the specified string(s). Each string represents a new line.
   *
   * @param lore The lore line(s), colorized internally
   * @return this
   */
  public ItemBuilder lore(final String... lore) {
    return lore(Arrays.asList(lore));
  }

  /**
   * Adds a single line of lore on top of the current lore.
   *
   * @param line The lore line to add, colorized internally
   * @return this
   */
  public ItemBuilder addLore(final String line) {

    updateMeta(meta -> {
      final List<String> lore =
          new ArrayList<>(Common.getOrDefault(meta.getLore(), Collections.emptyList()));
      lore.add(Text.colorize(line));
      meta.setLore(lore);
    });

    return this;
  }

  /**
   * Clears the item lore.
   *
   * @return this
   */
  public ItemBuilder clearLore() {
    updateMeta(meta -> meta.setLore(Collections.emptyList()));
    return this;
  }

  /**
   * Sets whether the item is unbreakable.
   *
   * @param unbreakable If the item should be unbreakable
   * @return this
   */
  public ItemBuilder unbreakable(final boolean unbreakable) {
    updateMeta(meta -> meta.setUnbreakable(unbreakable));
    return this;
  }

  /**
   * Sets the item flags.
   *
   * @param flags The flags to set
   * @return this
   */
  public ItemBuilder flags(final ItemFlag... flags) {
    updateMeta(meta -> meta.addItemFlags(flags));
    return this;
  }

  /**
   * Clears all current item flags.
   *
   * @return this
   */
  public ItemBuilder clearFlags() {
    updateMeta(meta -> meta.removeItemFlags(ItemFlag.values()));
    return this;
  }

  /**
   * Overrides the enchantment glint without changing enchantments or item flags.
   *
   * @param glow Whether to show the glint
   * @return this
   */
  public ItemBuilder glow(final boolean glow) {
    updateMeta(meta -> meta.setEnchantmentGlintOverride(glow));
    return this;
  }

  /**
   * Sets the custom model data of the item.
   *
   * @param modelData The model number, or null to clear the component
   * @return this
   */
  public ItemBuilder modelData(@Nullable final Integer modelData) {
    updateMeta(meta -> {
      if (modelData == null) {
        meta.setCustomModelDataComponent(null);
      } else {
        final CustomModelDataComponent data = meta.getCustomModelDataComponent();
        data.setFloats(List.of(modelData.floatValue()));
        meta.setCustomModelDataComponent(data);
      }
    });
    return this;
  }

  // ---------------------------------------------------------------------------------
  // ITEM-SPECIFIC OPTIONS
  // ---------------------------------------------------------------------------------

  /**
   * Sets the skull owner of a skull item. Ignored if the item type is not a player skull.
   *
   * @param owner The username of the skull owner
   * @return this
   */
  public ItemBuilder skullOwner(final String owner) {
    if (stack.getItemMeta() instanceof SkullMeta meta) {
      meta.setOwnerProfile(Bukkit.createPlayerProfile(owner));
      stack.setItemMeta(meta);
    }
    return this;
  }

  /**
   * Sets the skull owner of a skull item. Ignored if the item type is not a player skull.
   *
   * @param owner The UUID of the skull owner
   * @return this
   */
  public ItemBuilder skullOwner(final UUID owner) {
    if (stack.getItemMeta() instanceof SkullMeta meta) {
      meta.setOwningPlayer(Bukkit.getOfflinePlayer(owner));
      stack.setItemMeta(meta);
    }
    return this;
  }

  /**
   * Sets the skull texture to the provided base64 encoded texture value. Ignored if the item type
   * is not a player skull. If the texture cannot be applied, such as when the value is not a valid
   * base64 encoded texture, an error is logged and the item is left unchanged.
   *
   * @param texture The base64 encoded texture
   * @return this
   */
  public ItemBuilder skullTexture(final String texture) {
    if (!(stack.getItemMeta() instanceof SkullMeta meta)) {
      return this;
    }

    try {
      final URI skin = decodeSkin(texture);
      final UUID id = UUID.nameUUIDFromBytes(skin.toString().getBytes(StandardCharsets.UTF_8));
      final PlayerProfile profile = Bukkit.createPlayerProfile(id);
      final PlayerTextures textures = profile.getTextures();
      textures.setSkin(skin.toURL());
      profile.setTextures(textures);
      meta.setOwnerProfile(profile);
      stack.setItemMeta(meta);
    } catch (final JsonParseException | IllegalArgumentException | MalformedURLException ex) {
      Common.error(ex, "Failed to apply skull texture.", false);
    }
    return this;
  }

  private static URI decodeSkin(final String texture) {
    final String json = new String(Base64.getDecoder().decode(texture), StandardCharsets.UTF_8);
    if (!(JsonParser.parseString(json) instanceof JsonObject root)
        || !(root.get("textures") instanceof JsonObject textures)
        || !(textures.get("SKIN") instanceof JsonObject skin)
        || !(skin.get("url") instanceof JsonPrimitive url)
        || !url.isString()) {
      throw new IllegalArgumentException("Missing skin URL in skull texture");
    }
    final URI uri = URI.create(url.getAsString());
    if (!"textures.minecraft.net".equalsIgnoreCase(uri.getHost())
        || !("https".equalsIgnoreCase(uri.getScheme())
            || "http".equalsIgnoreCase(uri.getScheme()))) {
      throw new IllegalArgumentException("Invalid Minecraft skin URL");
    }
    return uri;
  }

  /**
   * Sets the color of leather armor. Ignored if the item type is not leather armor.
   *
   * @param color The color to change the armor to
   * @return this
   */
  public ItemBuilder armorColor(@Nullable final Color color) {
    if (stack.getItemMeta() instanceof LeatherArmorMeta meta) {
      meta.setColor(color);
      stack.setItemMeta(meta);
    }
    return this;
  }

  // ---------------------------------------------------------------------------------
  // UTILITIES
  // ---------------------------------------------------------------------------------

  /**
   * Gets the current item stack.
   *
   * @return The current item stack
   */
  public ItemStack get() {
    return stack;
  }

  /**
   * Clones this item builder.
   *
   * @return The cloned instance
   */
  public ItemBuilder copy() {
    return new ItemBuilder(stack.clone());
  }

  private void updateMeta(final Consumer<ItemMeta> consumer) {
    final ItemMeta meta = stack.getItemMeta();
    if (meta == null) {
      return;
    }
    consumer.accept(meta);
    stack.setItemMeta(meta);
  }

  // ---------------------------------------------------------------------------------
  // DESERIALIZATION
  // ---------------------------------------------------------------------------------

  /**
   * Looks up an item by its case-insensitive name or namespaced key.
   *
   * @param strMaterial The item name to parse
   * @return A new item stack, or an empty optional if the name does not identify an item
   */
  public static Optional<ItemStack> getMaterialSafe(@Nullable final String strMaterial) {
    if (strMaterial == null || strMaterial.isBlank()) {
      return Optional.empty();
    }
    return Optional.ofNullable(Registry.ITEM.match(strMaterial.strip()))
        .map(ItemType::createItemStack);
  }

  /**
   * Looks up an item, logging an error and returning stone if the name is invalid.
   *
   * @param strMaterial The item name to parse
   * @return A new item stack, or stone if the name is invalid
   * @see #getMaterialSafe(String)
   */
  public static ItemStack getMaterial(@Nullable final String strMaterial) {
    return getMaterialSafe(strMaterial)
        .orElseGet(() -> {
          Common.error(null, "Invalid material: " + strMaterial, false);
          return new ItemStack(DEFAULT_MATERIAL);
        });
  }

  /**
   * Looks up an item, returning the supplied default if the name is invalid.
   *
   * @param strMaterial The item name to parse
   * @param def The default item stack
   * @return A new item stack, or the default if the name is invalid
   * @see #getMaterialSafe(String)
   */
  public static ItemStack getMaterialOrDef(
      @Nullable final String strMaterial, final ItemStack def) {
    return getMaterialSafe(strMaterial).orElse(def);
  }
}
