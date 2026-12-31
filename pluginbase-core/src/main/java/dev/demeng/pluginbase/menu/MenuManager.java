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

package dev.demeng.pluginbase.menu;

import dev.demeng.pluginbase.Events;
import dev.demeng.pluginbase.Schedulers;
import dev.demeng.pluginbase.event.filter.EventFilters;
import dev.demeng.pluginbase.menu.layout.Menu;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.promise.Promise;
import dev.demeng.pluginbase.terminable.Terminable;
import dev.demeng.pluginbase.terminable.TerminableConsumer;
import dev.demeng.pluginbase.terminable.module.TerminableModule;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;

/** Internal listener for handling menu interactions. */
public class MenuManager implements TerminableModule {

  /**
   * A map of all menus created within the plugin, with the key being the UUID of the menu, and the
   * value being the menu object.
   */
  @Getter private static final Map<UUID, Menu> menus = new HashMap<>();

  /**
   * A map of the menu a player has open, with the key being the UUID of the player, and the value
   * being the UUID of the menu they have open.
   */
  @Getter private static final Map<UUID, UUID> openedMenus = new HashMap<>();

  /**
   * The current page of the menu each player is on, with the key being the player and the value
   * being the page index. Used for paged menus.
   */
  @Getter private static final Map<UUID, Integer> openedPages = new HashMap<>();

  /**
   * Players whose open menu is being replaced within the same session, either by the same menu or
   * by another page of the same paged menu. The close event fired for their current view during
   * that switch is not treated as the menu being closed.
   */
  private static final Set<UUID> switching = new HashSet<>();

  /** A closed menu must not receive events while it waits to reopen on the next tick. */
  private static final Map<UUID, Promise<Void>> pendingReopens = new HashMap<>();

  private static final Map<UUID, BukkitTask> pendingActions = new HashMap<>();

  /** Chat input can open a menu after quit. Finish cleanup by the next tick or the next join. */
  private static final Map<UUID, Promise<Void>> pendingQuits = new HashMap<>();

  @Override
  public void setup(final TerminableConsumer consumer) {

    final Terminable closeMenus = MenuManager::closeAll;
    consumer.bind(closeMenus);

    Events.subscribe(InventoryClickEvent.class, EventPriority.HIGH)
        .filter(event -> event.getClickedInventory() != null)
        .handler(this::handleClick)
        .bindWith(consumer);

    Events.subscribe(InventoryDragEvent.class, EventPriority.HIGH)
        .handler(this::handleDrag)
        .bindWith(consumer);

    Events.subscribe(InventoryCloseEvent.class, EventPriority.MONITOR)
        .handler(this::handleClose)
        .bindWith(consumer);

    Events.subscribe(InventoryOpenEvent.class, EventPriority.MONITOR)
        .filter(EventFilters.ignoreCancelled())
        .handler(event -> cancelReopen(event.getPlayer().getUniqueId()))
        .bindWith(consumer);

    Events.subscribe(PlayerQuitEvent.class, EventPriority.MONITOR)
        .handler(event -> {
          final UUID playerUuid = event.getPlayer().getUniqueId();
          endSession(playerUuid);
          final Runnable cleanup =
              () -> {
                pendingQuits.remove(playerUuid);
                endSession(playerUuid);
              };
          pendingQuits.put(playerUuid, Schedulers.sync().runLater(cleanup, 1L));
        })
        .bindWith(consumer);

    Events.subscribe(PlayerJoinEvent.class, EventPriority.LOWEST)
        .handler(event -> {
          final Player player = event.getPlayer();
          final UUID playerUuid = player.getUniqueId();
          final Promise<Void> pending = pendingQuits.remove(playerUuid);
          if (pending == null) {
            return;
          }
          pending.cancel();
          // Another LOWEST listener may have opened a menu for the new connection already.
          final Menu menu = menus.get(openedMenus.get(playerUuid));
          if (menu == null || !isViewing(player, menu)) {
            endSession(playerUuid);
          }
        })
        .bindWith(consumer);
  }

  /**
   * Opens a menu for a player. The player's session is recorded only if the menu's inventory is the
   * player's open top inventory once {@link Player#openInventory(Inventory)} returns, so an open
   * cancelled by another listener leaves no session behind. Reopening the menu the player already
   * has open keeps the session and does not call {@link IMenu#onClose(InventoryCloseEvent)}. Does
   * nothing if the player is offline.
   *
   * @param menu The menu to open
   * @param player The player to open the menu for
   */
  public static void open(final Menu menu, final Player player) {
    open(menu, player, false);
  }

  /**
   * Opens a menu in place of the menu the player has open, continuing the same session: {@link
   * IMenu#onClose(InventoryCloseEvent)} is not called for the menu being replaced. Paged menus use
   * this to move between pages. If the player has no menu open, this is the same as {@link
   * #open(Menu, Player)}. If the open is cancelled, the session ends without calling {@code
   * onClose}.
   *
   * @param menu The menu to open
   * @param player The player to open the menu for
   */
  public static void replace(final Menu menu, final Player player) {
    open(menu, player, true);
  }

  private static void open(final Menu menu, final Player player, final boolean replacing) {
    if (!player.isOnline()) {
      return;
    }

    final UUID playerUuid = player.getUniqueId();
    final UUID menuUuid = menu.getUuid();
    final UUID previousUuid = openedMenus.get(playerUuid);
    final boolean sameSession =
        previousUuid != null && (replacing || menuUuid.equals(previousUuid));

    menus.put(menuUuid, menu);

    if (sameSession) {
      switching.add(playerUuid);
    }

    try {
      player.openInventory(menu.getInventory());
    } finally {
      if (sameSession) {
        switching.remove(playerUuid);
      }
    }

    if (isViewing(player, menu)) {
      cancelAction(playerUuid);
      openedMenus.put(playerUuid, menuUuid);
      if (sameSession && !openedMenus.containsValue(previousUuid)) {
        menus.remove(previousUuid);
      }
      return;
    }

    if (sameSession) {
      cleanup(playerUuid, previousUuid);
    }

    if (!openedMenus.containsValue(menuUuid)) {
      menus.remove(menuUuid);
    }
  }

  /**
   * Queues a menu button action for the next tick. Call after filtering clicks. While an action is
   * pending, further calls for the same viewer and view are ignored, even for other buttons.
   * Closing or replacing the view, reopening the same menu, or disconnecting cancels the action.
   *
   * @param event The accepted menu click
   * @param action The action to run on the server thread
   */
  @SuppressWarnings("ReferenceEquality") // Reopening the same menu creates a new view.
  public static void deferOnce(final InventoryClickEvent event, final Runnable action) {
    final Player player = (Player) event.getWhoClicked();
    final UUID id = player.getUniqueId();
    final UUID menu = openedMenus.get(id);
    final InventoryView view = event.getView();
    if (menu == null || player.getOpenInventory() != view) {
      return;
    }
    final BukkitTask pending = pendingActions.get(id);
    if (pending != null && !pending.isCancelled()) {
      return;
    }
    final Runnable run =
        () -> {
          pendingActions.remove(id);
          if (player.isOnline()
              && player.getOpenInventory() == view
              && menu.equals(openedMenus.get(id))) {
            action.run();
          }
        };
    pendingActions.put(id, Schedulers.bukkit().runTask(BaseManager.getPlugin(), run));
  }

  private static void cancelAction(final UUID playerUuid) {
    final BukkitTask pending = pendingActions.remove(playerUuid);
    if (pending != null) {
      pending.cancel();
    }
  }

  void handleClick(final InventoryClickEvent event) {
    final Player p = (Player) event.getWhoClicked();
    final UUID inventoryUuid = openedMenus.get(p.getUniqueId());

    if (inventoryUuid == null) {
      return;
    }

    event.setCancelled(true);

    final Inventory clicked = event.getClickedInventory();
    if (clicked == null || clicked.getType() == InventoryType.PLAYER) {
      return;
    }

    final Menu menu = menus.get(inventoryUuid);

    if (menu == null) {
      return;
    }

    final Consumer<InventoryClickEvent> actions = menu.getActions().get(event.getSlot());

    if (actions != null) {
      actions.accept(event);
    }
  }

  void handleDrag(final InventoryDragEvent event) {
    if (!openedMenus.containsKey(event.getWhoClicked().getUniqueId())) {
      return;
    }

    final int topSize = event.getView().getTopInventory().getSize();

    if (event.getRawSlots().stream().anyMatch(slot -> slot < topSize)) {
      event.setCancelled(true);
    }
  }

  void handleClose(final InventoryCloseEvent event) {
    final Player p = (Player) event.getPlayer();
    final UUID playerUuid = p.getUniqueId();

    if (switching.contains(playerUuid)) {
      return;
    }

    final UUID inventoryUuid = openedMenus.get(playerUuid);
    if (inventoryUuid == null) {
      return;
    }

    final Menu menu = menus.get(inventoryUuid);
    final Integer page = openedPages.get(playerUuid);
    cleanup(playerUuid, inventoryUuid);
    if (menu == null || !menu.onClose(event) || openedMenus.containsKey(playerUuid)) {
      return;
    }

    final Runnable reopen =
        () -> {
          pendingReopens.remove(playerUuid);
          menu.open(p);
          if (page != null && inventoryUuid.equals(openedMenus.get(playerUuid))) {
            openedPages.put(playerUuid, page);
          }
        };
    pendingReopens.put(playerUuid, Schedulers.sync().runLater(reopen, 1L));
  }

  private static void cancelReopen(final UUID playerUuid) {
    final Promise<Void> pending = pendingReopens.remove(playerUuid);
    if (pending != null) {
      pending.cancel();
    }
  }

  /**
   * Ends every menu session, then closes the menus players still have open. Called when the module
   * is closed, after its listeners are unregistered, so no player is left in a menu without click
   * protection. {@link IMenu#onClose(InventoryCloseEvent)} is not called for these menus.
   */
  static void closeAll() {
    final Map<UUID, Menu> viewed = new HashMap<>();
    openedMenus.forEach((playerUuid, menuUuid) -> {
      final Menu menu = menus.get(menuUuid);
      if (menu != null) {
        viewed.put(playerUuid, menu);
      }
    });

    menus.clear();
    openedMenus.clear();
    openedPages.clear();
    switching.clear();
    pendingActions.values().forEach(BukkitTask::cancel);
    pendingActions.clear();
    pendingQuits.values().forEach(Promise::cancel);
    pendingQuits.clear();
    pendingReopens.values().forEach(Promise::cancel);
    pendingReopens.clear();

    viewed.forEach((playerUuid, menu) -> {
      final Player player = Bukkit.getPlayer(playerUuid);
      if (player != null && isViewing(player, menu)) {
        player.closeInventory();
      }
    });
  }

  private static boolean isViewing(final Player player, final Menu menu) {
    return menu.getInventory().equals(player.getOpenInventory().getTopInventory());
  }

  private static void endSession(final UUID playerUuid) {
    cancelReopen(playerUuid);
    cleanup(playerUuid, openedMenus.get(playerUuid));
  }

  private static void cleanup(final UUID playerUuid, @Nullable final UUID menuUuid) {
    cancelAction(playerUuid);
    openedMenus.remove(playerUuid);
    openedPages.remove(playerUuid);

    if (menuUuid != null && !openedMenus.containsValue(menuUuid)) {
      menus.remove(menuUuid);
    }
  }
}
