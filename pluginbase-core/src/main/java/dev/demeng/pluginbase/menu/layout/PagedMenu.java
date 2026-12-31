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
import dev.demeng.pluginbase.menu.IMenu;
import dev.demeng.pluginbase.menu.MenuManager;
import dev.demeng.pluginbase.menu.model.MenuButton;
import dev.demeng.pluginbase.text.TextMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import lombok.Getter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/** A paginated GUI menu that will be displayed to a player. */
public abstract class PagedMenu implements IMenu {

  /** The placeholder that can be used in the inventory title for the current page. */
  private static final String CURRENT_PAGE_PLACEHOLDER = "%current-page%";

  /** The unique ID of this menu. */
  @Getter private final UUID uuid = UUID.randomUUID();

  /** The single-paged menus (pages) related to this paged menu. */
  private final List<Menu> pages = new ArrayList<>();

  public List<Menu> getPages() {
    return Collections.unmodifiableList(pages);
  }

  private final int pageSize;
  private final String title;
  private final TextMode titleMode;
  private final Settings settings;

  /**
   * Creates a new paged menu with the specified size per page and inventory title.
   *
   * @param pageSize The size of each page, in slots; must be greater than or equal to 9 and less
   *     than or equal to 54, and a multiple of 9
   * @param title The menu title, colorized internally and permits page number placeholders
   * @param settings The settings for the paged menu
   */
  protected PagedMenu(final int pageSize, final String title, final Settings settings) {
    this(pageSize, title, settings, TextMode.COLORIZE);
  }

  /**
   * Replaces {@code %current-page%} with the one-based page number before applying the title mode.
   * Use {@link TextMode#LITERAL} for a formatted title containing literal values.
   */
  protected PagedMenu(
      final int pageSize, final String title, final Settings settings, final TextMode titleMode) {
    this.pageSize = pageSize;
    this.title = title;
    this.titleMode = titleMode;
    this.settings = settings;
  }

  /**
   * Fills the menu with pages of buttons. Buttons with slot {@code -1} take the free available
   * slots in ascending order, continuing onto new pages as needed. Buttons with a slot of 0 or more
   * are placed at that slot on the first page. The navigation button slots are kept free on every
   * page, and the slots of first-page buttons are kept free on the first page. The given buttons
   * are not modified. A paged menu can only be filled once.
   *
   * @param buttons The buttons that the menu should be filled with
   * @throws IllegalStateException If the menu has already been filled
   * @throws IllegalArgumentException If a button slot is below {@code -1}, outside the page, or
   *     already used by another button or a navigation button, or if the settings place a slot
   *     outside the page, list an available slot twice, put the previous and next buttons in the
   *     same slot, place a dummy in a different slot from its navigation button, or leave no
   *     available slot free of navigation buttons
   */
  public void fill(final List<MenuButton> buttons) {

    if (!pages.isEmpty()) {
      throw new IllegalStateException("Paged menu is already filled");
    }

    final MenuButton previous = settings.getPreviousButton();
    final MenuButton next = settings.getNextButton();
    final MenuButton dummyPrevious = settings.getDummyPreviousButton();
    final MenuButton dummyNext = settings.getDummyNextButton();

    final int previousSlot = navigationSlot("Previous", previous, dummyPrevious);
    final int nextSlot = navigationSlot("Next", next, dummyNext);
    if (previousSlot == nextSlot) {
      throw new IllegalArgumentException("Previous and next page buttons share slot " + nextSlot);
    }

    final Set<Integer> navigationSlots = Set.of(previousSlot, nextSlot);
    final Set<Integer> availableSlots = new HashSet<>();
    final List<Integer> listingSlots = new ArrayList<>();

    for (final Integer slot : settings.getAvailableSlots()) {

      if (slot == null) {
        continue;
      }

      if (!availableSlots.add(checkSlot(slot, "Available slot"))) {
        throw new IllegalArgumentException("Duplicate available slot " + slot);
      }

      if (!navigationSlots.contains(slot)) {
        listingSlots.add(slot);
      }
    }

    if (listingSlots.isEmpty()) {
      throw new IllegalArgumentException(
          "Available slots must include a slot not used by navigation buttons");
    }

    Collections.sort(listingSlots);

    final List<MenuButton> fixedButtons = new ArrayList<>();
    final Set<Integer> fixedSlots = new HashSet<>();
    final List<MenuButton> listedButtons = new ArrayList<>();

    for (final MenuButton button : buttons) {

      if (button.getSlot() == -1) {
        listedButtons.add(button);
        continue;
      }

      final int slot = checkSlot(button.getSlot(), "Button slot");

      if (navigationSlots.contains(slot)) {
        throw new IllegalArgumentException(
            "Button slot " + slot + " is used by a navigation button");
      }

      if (!fixedSlots.add(slot)) {
        throw new IllegalArgumentException("Duplicate button slot " + slot);
      }

      fixedButtons.add(button);
    }

    Page page = addPage(previous, next);
    fixedButtons.forEach(page::addButton);
    Iterator<Integer> freeSlots =
        listingSlots.stream().filter(slot -> !fixedSlots.contains(slot)).iterator();

    for (final MenuButton button : listedButtons) {

      if (!freeSlots.hasNext()) {
        page = addPage(previous, next);
        freeSlots = listingSlots.iterator();
      }

      page.addButton(MenuButton.create(freeSlots.next(), button.getStack(), button.getConsumer()));
    }

    pages.getFirst().addButton(previousSlot, dummyPrevious.getStack(), null);
    pages.getLast().addButton(nextSlot, dummyNext.getStack(), null);
  }

  private int navigationSlot(
      final String direction, final MenuButton button, final MenuButton dummy) {
    final int slot = checkSlot(button.getSlot(), direction + " page button slot");
    if (dummy.getSlot() != slot) {
      throw new IllegalArgumentException(
          direction + " page dummy must use slot " + slot + ", got " + dummy.getSlot());
    }
    return slot;
  }

  private int checkSlot(final int slot, final String name) {

    if (slot < 0 || slot >= pageSize) {
      throw new IllegalArgumentException(
          name + " " + slot + " is outside the page (0 to " + (pageSize - 1) + ")");
    }

    return slot;
  }

  private Page addPage(final MenuButton previous, final MenuButton next) {
    final Page page =
        new Page(
            title.replace(CURRENT_PAGE_PLACEHOLDER, String.valueOf(pages.size() + 1)),
            previous,
            next);
    pages.add(page);
    return page;
  }

  /**
   * Adds a static item that will be displayed on all pages. Must be done AFTER the {@link
   * #fill(List)} method.
   *
   * @param button The button to set on all pages
   */
  protected void addStaticButton(final MenuButton button) {
    for (final Menu page : pages) {
      page.addButton(button);
    }
  }

  /**
   * Creates and adds a static item that will be displayed on all pages. Must be done AFTER the
   * {@link #fill(List)} method.
   *
   * @param slot The slot of the button
   * @param stack The stack of the button
   * @param actions The actions of the button
   */
  public void addButton(
      final int slot,
      final ItemStack stack,
      @Nullable final Consumer<InventoryClickEvent> actions) {
    for (final Menu page : pages) {
      page.addButton(MenuButton.create(slot, stack, actions));
    }
  }

  @Override
  public void open(final Player... players) {
    open(0, players);
  }

  /**
   * Opens a specific page of the menu to the players. The current page is recorded only for players
   * who end up viewing the page. For players already viewing another page of this menu, the move
   * does not call {@link #onClose(InventoryCloseEvent)}.
   *
   * @param index The index of the page (starts at 0)
   * @param players The players to open the page to
   */
  public void open(final int index, final Player... players) {
    final Menu page = pages.get(index);
    for (final Player player : players) {
      if (isViewingPage(player)) {
        MenuManager.replace(page, player);
      } else {
        page.open(player);
      }
      if (page.getUuid().equals(MenuManager.getOpenedMenus().get(player.getUniqueId()))) {
        MenuManager.getOpenedPages().put(player.getUniqueId(), index);
      }
    }
  }

  private boolean isViewingPage(final Player player) {
    final UUID openMenu = MenuManager.getOpenedMenus().get(player.getUniqueId());
    return openMenu != null && pages.stream().anyMatch(page -> page.getUuid().equals(openMenu));
  }

  private class Page extends Menu {

    Page(final String title, final MenuButton previous, final MenuButton next) {
      super(pageSize, title, titleMode);
      super.addButton(previous.getSlot(), previous.getStack(), event -> navigate(event, -1));
      super.addButton(next.getSlot(), next.getStack(), event -> navigate(event, 1));
    }

    /**
     * Moves the clicking player by the offset from their recorded page. The page is opened on the
     * next tick, as Bukkit does not support opening inventories during a click event, and only if
     * the player is still online and has kept this page open.
     */
    private void navigate(final InventoryClickEvent event, final int offset) {
      final Player player = (Player) event.getWhoClicked();
      final UUID playerUuid = player.getUniqueId();
      final Integer currentPage = MenuManager.getOpenedPages().get(playerUuid);

      if (currentPage == null) {
        return;
      }

      final int targetPage = currentPage + offset;

      if (targetPage < 0 || targetPage >= pages.size()) {
        return;
      }

      MenuManager.deferOnce(event, () -> PagedMenu.this.open(targetPage, player));
    }

    @Override
    public boolean onClose(final InventoryCloseEvent event) {
      return PagedMenu.this.onClose(event);
    }
  }

  /** Settings for the paged menu. */
  public interface Settings {

    /**
     * The previous page button. The provided consumer will be ignored.
     *
     * @return The previous page button
     */
    MenuButton getPreviousButton();

    /**
     * The inactive button on the first page. It must use the same slot as {@link
     * #getPreviousButton()}. Its consumer is ignored.
     *
     * @return The dummy previous page button
     */
    MenuButton getDummyPreviousButton();

    /**
     * The next page button. The provided consumer will be ignored.
     *
     * @return The next page button
     */
    MenuButton getNextButton();

    /**
     * The inactive button on the last page. It must use the same slot as {@link #getNextButton()}.
     * Its consumer is ignored.
     *
     * @return The dummy next page button
     */
    MenuButton getDummyNextButton();

    /**
     * The list of slots that buttons with slot {@code -1} can use. Each page fills these slots in
     * ascending order before a new page is created. Slots used by navigation buttons are skipped on
     * every page, and slots used by first-page buttons are skipped on the first page. Every slot
     * must be within the page and listed once. For a simple range of integers, use {@link
     * IntStream#range(int, int)}.
     *
     * @return The list of slots that buttons can use
     */
    List<Integer> getAvailableSlots();

    /**
     * Reads settings from the section each time a getter is called. To reserve decorations, omit
     * their one-based positions from {@code available-slots}.
     *
     * @param section The configuration section to get the settings from
     * @return The paged settings as defined in the configuration section
     */
    static Settings fromConfig(final ConfigurationSection section) {
      return new Settings() {
        private ConfigurationSection previousPage() {
          return Objects.requireNonNull(
              section.getConfigurationSection("previous-page"), "'Previous page' button is null");
        }

        private ConfigurationSection nextPage() {
          return Objects.requireNonNull(
              section.getConfigurationSection("next-page"), "'Next page' button is null");
        }

        @Override
        public MenuButton getPreviousButton() {
          return MenuButton.create(previousPage(), null);
        }

        @Override
        public MenuButton getDummyPreviousButton() {
          return MenuButton.create(
              getPreviousButton().getSlot(),
              Objects.requireNonNull(
                  previousPage().getConfigurationSection("no-more-pages"),
                  "'No more previous pages' button is null"),
              null);
        }

        @Override
        public MenuButton getNextButton() {
          return MenuButton.create(nextPage(), null);
        }

        @Override
        public MenuButton getDummyNextButton() {
          return MenuButton.create(
              getNextButton().getSlot(),
              Objects.requireNonNull(
                  nextPage().getConfigurationSection("no-more-pages"),
                  "'No more next pages' button is null"),
              null);
        }

        @Override
        public List<Integer> getAvailableSlots() {
          final List<Integer> available = new ArrayList<>();

          final String slots = section.getString("available-slots");
          Common.forEachInt(
              slots == null ? "" : slots,
              slot -> {
                if (slot < 1 || slot > 54) {
                  throw new IllegalArgumentException(
                      "Available slot must be between 1 and 54: " + slot);
                }
                available.add(slot - 1);
              });
          return available;
        }
      };
    }
  }
}
