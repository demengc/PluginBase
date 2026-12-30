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

import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.menu.IMenu;
import dev.demeng.pluginbase.menu.MenuManager;
import dev.demeng.pluginbase.menu.model.MenuButton;
import dev.demeng.pluginbase.text.Text;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/** A GUI menu (custom inventory) that will be displayed to a player. */
public abstract class Menu implements IMenu {

  /** The unique ID of this menu. */
  @Getter private final UUID uuid = UUID.randomUUID();

  /** The {@link Inventory} related to this menu. */
  @Getter private final Inventory inventory;

  /**
   * A map of all the actions for the menu buttons, with the key being the slot number, and the
   * value being the consumer for the click event if the slot clicked matches the key.
   */
  private final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();

  public Map<Integer, Consumer<InventoryClickEvent>> getActions() {
    return Collections.unmodifiableMap(actions);
  }

  /**
   * Creates a new menu with the specified size and inventory title.
   *
   * @param size The size of the menu, in slots; must be greater than or equal to 9 and less than or
   *     equal to 54, and a multiple of 9
   * @param title The menu title, colorized internally
   */
  protected Menu(final int size, final String title) {
    this(size, title, true);
  }

  /**
   * Creates a menu with optional title colorization. Disable it for a preformatted title that
   * already contains literal player input.
   */
  protected Menu(final int size, final String title, final boolean colorizeTitle) {
    this.inventory =
        Bukkit.createInventory(null, size, colorizeTitle ? Text.colorize(title) : title);
  }

  /**
   * Adds a new button to the menu, replacing the item and action of any button already in that
   * slot. A button without a consumer leaves the slot with no action.
   *
   * @param button The button to add
   */
  public void addButton(@Nullable final MenuButton button) {

    if (button == null || button.getSlot() < 0) {
      return;
    }

    inventory.setItem(button.getSlot(), ItemBuilder.create(button.getStack()).hideAllFlags().get());

    if (button.getConsumer() == null) {
      actions.remove(button.getSlot());
    } else {
      actions.put(button.getSlot(), button.getConsumer());
    }
  }

  /**
   * Creates and adds a new button to the menu.
   *
   * @param slot The slot of the button
   * @param stack The stack of the button
   * @param actions The actions of the button
   */
  public void addButton(
      final int slot,
      final ItemStack stack,
      @Nullable final Consumer<InventoryClickEvent> actions) {
    addButton(MenuButton.create(slot, stack, actions));
  }

  /**
   * Creates and adds a new button to the menu. The first empty slot will be used.
   *
   * @param stack The stack of the button
   * @param actions The actions of the button
   */
  public void addButton(
      final ItemStack stack, @Nullable final Consumer<InventoryClickEvent> actions) {
    final int slot = inventory.firstEmpty();
    addButton(MenuButton.create(slot, stack, actions));
  }

  /**
   * Applies a background filler, which sets all empty slots in the menu with the dummy button.
   *
   * @param stack The background material
   */
  public void setBackground(@Nullable final ItemStack stack) {

    if (stack == null || stack.getType() == Material.AIR) {
      return;
    }

    for (int slot = 0; slot < inventory.getSize(); slot++) {
      addFiller(slot, stack);
    }
  }

  /**
   * Applies a row filler, which sets all empty slots in a row with the dummy button.
   *
   * @param row The row to fill (top to bottom)
   * @param stack The fill material
   */
  public void setRow(final int row, @Nullable final ItemStack stack) {

    if (stack == null
        || stack.getType() == Material.AIR
        || row <= 0
        || row > inventory.getSize() / 9) {
      return;
    }

    for (int i = 0; i < 9; i++) {
      addFiller(((row - 1) * 9) + i, stack);
    }
  }

  /**
   * Applies a column filler, which sets all empty slots in a column with the dummy button.
   *
   * @param column The column to fill (left to right)
   * @param stack The fill material
   */
  public void setColumn(final int column, @Nullable final ItemStack stack) {

    if (stack == null || stack.getType() == Material.AIR || column <= 0 || column > 9) {
      return;
    }

    for (int i = 0; i < (inventory.getSize() / 9); i++) {
      addFiller((i * 9) + (column - 1), stack);
    }
  }

  /**
   * Applies a border filler, which sets all empty slots on the edges of the menu with a dummy
   * button.
   *
   * @param stack The fill material
   */
  public void setBorder(@Nullable final ItemStack stack) {

    if (stack == null || stack.getType() == Material.AIR) {
      return;
    }

    for (int i = 0; i < inventory.getSize(); i++) {
      if (MenuFillers.isBorder(i, inventory.getSize())) {
        addFiller(i, stack);
      }
    }
  }

  /**
   * Parses and applies the configured fillers on the server thread.
   *
   * @param section The configuration containing the fillers to set
   * @throws IllegalArgumentException If the fillers are invalid
   * @throws IllegalStateException If called outside the server thread
   */
  public void applyFillersFromConfig(final ConfigurationSection section) {
    applyFillersFromConfig(section, null);
  }

  /**
   * Parses and applies the configured fillers on the server thread.
   *
   * @param section The configuration containing the fillers to set
   * @param translator Optional trusted transformation of names and lore before colorization
   * @throws IllegalArgumentException If the fillers are invalid
   * @throws IllegalStateException If called outside the server thread
   */
  public void applyFillersFromConfig(
      final ConfigurationSection section, @Nullable final UnaryOperator<String> translator) {

    checkServerThread();
    applyFillers(
        MenuFillers.parse(
            section, inventory.getSize(), name -> ItemBuilder.getMaterialSafe(name).isPresent()),
        translator);
  }

  /**
   * Fills vacant slots on the server thread. Custom items take precedence over rows, then columns,
   * then the border, then the background. All items are prepared before any slots are changed.
   *
   * @param fillers The parsed fillers for this menu size
   * @param translator Optional trusted transformation of names and lore before colorization
   * @throws IllegalArgumentException If the size does not match or an item cannot be deserialized
   * @throws IllegalStateException If called outside the server thread
   */
  public void applyFillers(
      final MenuFillers fillers, @Nullable final UnaryOperator<String> translator) {
    checkServerThread();
    if (fillers.size() != inventory.getSize()) {
      throw new IllegalArgumentException(
          "Fillers require a menu with " + fillers.size() + " slots");
    }

    final Map<String, ItemStack> materials = new HashMap<>();
    final Map<Integer, ItemStack> prepared = new LinkedHashMap<>();
    for (int slot = 0; slot < inventory.getSize(); slot++) {
      final MenuFillers.Filler filler = fillers.at(slot);
      if (filler == null || !isVacant(slot)) {
        continue;
      }
      final MenuFillers.CustomItem custom = filler.custom();
      final ItemStack stack =
          custom == null
              ? materials.computeIfAbsent(filler.material(), Menu::createFiller)
              : MenuFillers.customItem(slot, custom, translator);
      prepared.put(slot, stack);
    }
    prepared.forEach((slot, stack) -> addButton(slot, stack, null));
  }

  private static ItemStack createFiller(final String name) {
    final ItemStack stack =
        ItemBuilder.getMaterialSafe(name)
            .orElseThrow(() -> new IllegalArgumentException("Invalid filler material: " + name));
    return ItemBuilder.create(stack).hideTooltip(true).get();
  }

  static void checkServerThread() {
    if (Bukkit.getServer() == null || !Bukkit.isPrimaryThread()) {
      throw new IllegalStateException("Menu items require the server thread");
    }
  }

  private boolean isVacant(final int slot) {
    final ItemStack current = inventory.getItem(slot);
    return current == null || current.getType() == Material.AIR;
  }

  private void addFiller(final int slot, final ItemStack stack) {
    if (isVacant(slot)) {
      addButton(slot, ItemBuilder.create(stack).hideTooltip(true).get(), null);
    }
  }

  @Override
  public void open(final Player... players) {
    for (final Player player : players) {
      MenuManager.open(this, player);
    }
  }
}
