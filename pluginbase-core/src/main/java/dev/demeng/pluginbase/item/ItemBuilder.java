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

import com.google.common.primitives.Floats;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.data.DataKey;
import dev.demeng.pluginbase.text.Text;
import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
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

  // Spigot has a flag for every tooltip component. Paper lacks these three, so referencing the
  // constants directly would throw NoSuchFieldError there.
  private static final Set<String> TEXT_FLAGS =
      Set.of("HIDE_CUSTOM_NAME", "HIDE_ITEM_NAME", "HIDE_LORE");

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
   * Sets the damage taken by the item. Ignored if the item cannot be damaged.
   *
   * @param damage The damage, where 0 is a fully repaired item
   * @return this
   */
  public ItemBuilder damage(final int damage) {
    // The meta of every item is Damageable, including items without durability.
    return meta(
        Damageable.class,
        meta -> {
          if (stack.getType().getMaxDurability() > 0 || meta.hasMaxDamage()) {
            meta.setDamage(damage);
          }
        });
  }

  /**
   * Sets the display name of the item.
   *
   * @param name The new display name, colorized internally
   * @return this
   */
  public ItemBuilder name(final String name) {
    return meta(meta -> meta.setDisplayName(Text.colorize(name)));
  }

  /**
   * Sets the item name, which replaces the default name of the item type. Unlike {@link
   * #name(String)}, it is not italic, cannot be changed in an anvil, and is hidden by a display
   * name.
   *
   * @param name The new item name, colorized internally
   * @return this
   */
  public ItemBuilder itemName(final String name) {
    return meta(meta -> meta.setItemName(Text.colorize(name)));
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
    return meta(meta -> meta.addEnchant(enchant, level, !safe));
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
   * Adds all the enchants specified in the map with customizable safety.
   *
   * @param enchants The enchants to add, with the key being the enchantment and the value being the
   *     level
   * @param safe If the enchantments should be safe. Levels outside the allowed range are skipped
   * @return this
   */
  public ItemBuilder enchant(final Map<Enchantment, Integer> enchants, final boolean safe) {
    return meta(
        meta -> enchants.forEach((enchant, level) -> meta.addEnchant(enchant, level, !safe)));
  }

  /**
   * Adds all the enchants specified in the map as safe enchantments.
   *
   * @param enchants The enchants to add, with the key being the enchantment and the value being the
   *     level
   * @return this
   */
  public ItemBuilder enchant(final Map<Enchantment, Integer> enchants) {
    return enchant(enchants, true);
  }

  /**
   * Removes the specified enchantment.
   *
   * @param enchant The enchantment to remove
   * @return this
   */
  public ItemBuilder unenchant(final Enchantment enchant) {
    return meta(meta -> meta.removeEnchant(enchant));
  }

  /**
   * Clears any enchantments that have been applied.
   *
   * @return this
   */
  public ItemBuilder clearEnchants() {
    return meta(ItemMeta::removeEnchantments);
  }

  /**
   * Sets the lore to the specified list.
   *
   * @param lore The lore lines, colorized internally
   * @return this
   */
  public ItemBuilder lore(final List<String> lore) {
    return meta(meta -> meta.setLore(Text.colorize(lore)));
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

    return meta(meta -> {
      final List<String> lore =
          new ArrayList<>(Common.getOrDefault(meta.getLore(), Collections.emptyList()));
      lore.add(Text.colorize(line));
      meta.setLore(lore);
    });
  }

  /**
   * Clears the item lore.
   *
   * @return this
   */
  public ItemBuilder clearLore() {
    return meta(meta -> meta.setLore(Collections.emptyList()));
  }

  /**
   * Sets whether the item is unbreakable.
   *
   * @param unbreakable If the item should be unbreakable
   * @return this
   */
  public ItemBuilder unbreakable(final boolean unbreakable) {
    return meta(meta -> meta.setUnbreakable(unbreakable));
  }

  /**
   * Sets the item flags.
   *
   * @param flags The flags to set
   * @return this
   */
  public ItemBuilder flags(final ItemFlag... flags) {
    return meta(meta -> meta.addItemFlags(flags));
  }

  /**
   * Hides every tooltip detail that can be hidden with an item flag, such as attributes and
   * enchantments. The display name, item name and lore stay visible.
   *
   * @return this
   * @see #hideTooltip(boolean)
   */
  public ItemBuilder hideAllFlags() {
    return flags(getHideableFlags());
  }

  /**
   * Clears all current item flags.
   *
   * @return this
   */
  public ItemBuilder clearFlags() {
    return meta(meta -> meta.removeItemFlags(ItemFlag.values()));
  }

  /**
   * Sets whether the entire tooltip, including the name, is hidden.
   *
   * @param hideTooltip If the tooltip should be hidden
   * @return this
   */
  public ItemBuilder hideTooltip(final boolean hideTooltip) {
    return meta(meta -> meta.setHideTooltip(hideTooltip));
  }

  /**
   * Overrides the enchantment glint without changing enchantments or item flags.
   *
   * @param glow Whether to show the glint, or null to show it only when the item is enchanted
   * @return this
   */
  public ItemBuilder glow(@Nullable final Boolean glow) {
    return meta(meta -> meta.setEnchantmentGlintOverride(glow));
  }

  /**
   * Sets the item model, which selects an item definition from a resource pack.
   *
   * @param model The key of the item definition, or null to use the default of the item type
   * @return this
   */
  public ItemBuilder itemModel(@Nullable final NamespacedKey model) {
    return meta(meta -> meta.setItemModel(model));
  }

  /**
   * Sets the numbers of the custom model data, which the item model can use to pick its appearance.
   * Existing flags, strings and colors are kept.
   *
   * @param floats The numbers
   * @return this
   */
  public ItemBuilder modelData(final float... floats) {
    return modelData(data -> data.setFloats(List.copyOf(Floats.asList(floats))));
  }

  /**
   * Edits the custom model data, which the item model can use to pick its appearance.
   *
   * @param editor The editor, which receives the current data or empty data if there is none
   * @return this
   */
  public ItemBuilder modelData(final Consumer<? super CustomModelDataComponent> editor) {
    return meta(meta -> {
      final CustomModelDataComponent data = meta.getCustomModelDataComponent();
      editor.accept(data);
      meta.setCustomModelDataComponent(data);
    });
  }

  /**
   * Clears the custom model data.
   *
   * @return this
   */
  public ItemBuilder clearModelData() {
    return meta(meta -> meta.setCustomModelDataComponent(null));
  }

  /**
   * Stores a persistent value on the item.
   *
   * @param <T> The value type
   * @param key The key of the value
   * @param value The value to store
   * @return this
   */
  public <T> ItemBuilder data(final DataKey<T> key, final T value) {
    return meta(meta -> key.set(meta, value));
  }

  /**
   * Edits the item meta directly, for options without a dedicated method. Ignored if the item
   * cannot have meta.
   *
   * @param editor The editor
   * @return this
   */
  public ItemBuilder meta(final Consumer<? super ItemMeta> editor) {
    return meta(ItemMeta.class, editor);
  }

  /**
   * Edits the item meta directly as a specific type, such as {@link SkullMeta}. Ignored if the item
   * does not have that type of meta.
   *
   * @param <M> The meta type
   * @param type The meta type
   * @param editor The editor
   * @return this
   */
  public <M extends ItemMeta> ItemBuilder meta(
      final Class<M> type, final Consumer<? super M> editor) {
    final ItemMeta meta = stack.getItemMeta();
    if (type.isInstance(meta)) {
      editor.accept(type.cast(meta));
      stack.setItemMeta(meta);
    }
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
    return meta(SkullMeta.class, meta -> meta.setOwnerProfile(Bukkit.createPlayerProfile(owner)));
  }

  /**
   * Sets the skull owner of a skull item. Ignored if the item type is not a player skull.
   *
   * @param owner The UUID of the skull owner
   * @return this
   */
  public ItemBuilder skullOwner(final UUID owner) {
    return meta(
        SkullMeta.class,
        meta -> {
          final Player player = Bukkit.getPlayer(owner);
          if (player == null) {
            // Spigot stores an OfflinePlayer as a complete profile, so its skin is never looked up.
            meta.setOwnerProfile(Bukkit.createPlayerProfile(owner));
          } else {
            meta.setOwningPlayer(player);
          }
        });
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
    try {
      return skullTextureOrThrow(texture);
    } catch (final IllegalArgumentException ex) {
      Common.error(ex, "Failed to apply skull texture.", false);
      return this;
    }
  }

  /**
   * Sets the texture of a player head. Other item types are unchanged.
   *
   * @param texture The Base64 encoded texture
   * @return this
   * @throws IllegalArgumentException If the texture cannot be decoded or applied
   */
  public ItemBuilder skullTextureOrThrow(final String texture) {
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
      throw new IllegalArgumentException("Invalid skull texture", ex);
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
    return meta(LeatherArmorMeta.class, meta -> meta.setColor(color));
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

  /**
   * Gets every item flag of the server platform, except the ones that hide the display name, item
   * name or lore.
   *
   * @return The item flags
   */
  public static ItemFlag[] getHideableFlags() {
    return Arrays.stream(ItemFlag.values())
        .filter(flag -> !hidesText(flag.name()))
        .toArray(ItemFlag[]::new);
  }

  static boolean hidesText(final String flagName) {
    return TEXT_FLAGS.contains(flagName);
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
    final String name = strMaterial.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", "_");
    return Optional.ofNullable(NamespacedKey.fromString(name))
        .map(Registry.MATERIAL::get)
        .filter(Material::isItem)
        .map(ItemStack::new);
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
