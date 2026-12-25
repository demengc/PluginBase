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

package dev.demeng.pluginbase.data;

import dev.demeng.pluginbase.plugin.BaseManager;
import org.bukkit.NamespacedKey;
import org.bukkit.block.TileState;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataHolder;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;

/**
 * A typed key for a value that Bukkit saves with an entity, item, chunk, world or tile entity. Keys
 * are stateless and are best kept in static constants.
 *
 * <p>Changes to a {@link TileState} are saved only once {@link TileState#update()} is called.
 *
 * <p>Reading throws an {@link IllegalArgumentException} if the stored value has a different
 * primitive type, or if the {@link #type()} cannot convert it. {@link #has} is false for a value
 * with a different primitive type.
 *
 * @param <T> The value type
 * @see DataTypes
 */
public final class DataKey<T> {

  private final PersistentDataType<?, T> type;
  private final String name;
  private volatile @Nullable NamespacedKey key;

  private DataKey(
      final String name, @Nullable final NamespacedKey key, final PersistentDataType<?, T> type) {
    this.name = name;
    this.key = key;
    this.type = type;
  }

  /**
   * Creates a key in the namespace of your plugin. The namespace is resolved on first use, so the
   * key can be created before the plugin is loaded.
   *
   * @param <T> The value type
   * @param name The name of the key, made of lowercase letters, digits, and the characters {@code
   *     /._-}
   * @param type The data type, from {@link PersistentDataType} or {@link DataTypes}
   * @return The key
   * @throws IllegalArgumentException If the name is invalid
   */
  public static <T> DataKey<T> of(final String name, final PersistentDataType<?, T> type) {
    if (name.isEmpty()) {
      throw new IllegalArgumentException("Data key name cannot be empty");
    }
    // The plugin's namespace is unknown at this point, but the name can already be validated.
    return new DataKey<>(NamespacedKey.minecraft(name).getKey(), null, type);
  }

  /**
   * Creates a key with an explicit namespace, such as one that belongs to another plugin.
   *
   * @param <T> The value type
   * @param key The namespaced key
   * @param type The data type, from {@link PersistentDataType} or {@link DataTypes}
   * @return The key
   */
  public static <T> DataKey<T> of(final NamespacedKey key, final PersistentDataType<?, T> type) {
    return new DataKey<>(key.getKey(), key, type);
  }

  /**
   * Gets the namespaced key.
   *
   * @return The namespaced key
   * @throws RuntimeException If the key uses the namespace of the plugin and the plugin is not set
   */
  public NamespacedKey key() {
    NamespacedKey current = key;
    if (current == null) {
      current = new NamespacedKey(BaseManager.getPlugin(), name);
      key = current;
    }
    return current;
  }

  /**
   * Gets the data type.
   *
   * @return The data type
   */
  public PersistentDataType<?, T> type() {
    return type;
  }

  // ---------------------------------------------------------------------------------
  // HOLDERS
  // ---------------------------------------------------------------------------------

  /**
   * Gets the value stored on the holder.
   *
   * @param holder The holder
   * @return The value, or null if there is none
   */
  public @Nullable T get(final PersistentDataHolder holder) {
    return holder.getPersistentDataContainer().get(key(), type);
  }

  /**
   * Gets the value stored on the holder, or the default if there is none.
   *
   * @param holder The holder
   * @param def The default value
   * @return The value or the default
   */
  public T getOrDefault(final PersistentDataHolder holder, final T def) {
    final T value = get(holder);
    return value == null ? def : value;
  }

  /**
   * Checks if a value of this type is stored on the holder.
   *
   * @param holder The holder
   * @return True if there is a value, false otherwise
   */
  public boolean has(final PersistentDataHolder holder) {
    return holder.getPersistentDataContainer().has(key(), type);
  }

  /**
   * Stores the value on the holder, replacing any existing value.
   *
   * @param holder The holder
   * @param value The value to store
   */
  public void set(final PersistentDataHolder holder, final T value) {
    holder.getPersistentDataContainer().set(key(), type, value);
  }

  /**
   * Removes the value from the holder, regardless of its type.
   *
   * @param holder The holder
   */
  public void remove(final PersistentDataHolder holder) {
    holder.getPersistentDataContainer().remove(key());
  }

  // ---------------------------------------------------------------------------------
  // ITEMS
  // ---------------------------------------------------------------------------------

  /**
   * Gets the value stored on the item.
   *
   * @param stack The item stack
   * @return The value, or null if there is none or the item is null or air
   */
  public @Nullable T get(@Nullable final ItemStack stack) {
    final ItemMeta meta = existingMeta(stack);
    return meta == null ? null : get(meta);
  }

  /**
   * Gets the value stored on the item, or the default if there is none.
   *
   * @param stack The item stack
   * @param def The default value
   * @return The value, or the default if there is none or the item is null or air
   */
  public T getOrDefault(@Nullable final ItemStack stack, final T def) {
    final T value = get(stack);
    return value == null ? def : value;
  }

  /**
   * Checks if a value of this type is stored on the item.
   *
   * @param stack The item stack
   * @return True if there is a value, false if there is none or the item is null or air
   */
  public boolean has(@Nullable final ItemStack stack) {
    final ItemMeta meta = existingMeta(stack);
    return meta != null && has(meta);
  }

  /**
   * Stores the value on the item, replacing any existing value.
   *
   * @param stack The item stack to modify
   * @param value The value to store
   * @throws IllegalArgumentException If the item cannot store data because it is air
   */
  public void set(final ItemStack stack, final T value) {
    final ItemMeta meta = stack.getItemMeta();
    if (meta == null) {
      throw new IllegalArgumentException("Cannot store data on " + stack.getType());
    }
    set(meta, value);
    stack.setItemMeta(meta);
  }

  /**
   * Removes the value from the item, regardless of its type. Does nothing if the item is null or
   * air.
   *
   * @param stack The item stack to modify
   */
  public void remove(@Nullable final ItemStack stack) {
    final ItemMeta meta = existingMeta(stack);
    if (stack != null && meta != null) {
      remove(meta);
      stack.setItemMeta(meta);
    }
  }

  private static @Nullable ItemMeta existingMeta(@Nullable final ItemStack stack) {
    return stack != null && stack.hasItemMeta() ? stack.getItemMeta() : null;
  }
}
