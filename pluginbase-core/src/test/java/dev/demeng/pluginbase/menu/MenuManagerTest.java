package dev.demeng.pluginbase.menu;

import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.Events;
import dev.demeng.pluginbase.input.ChatInputRequest;
import dev.demeng.pluginbase.menu.layout.Menu;
import dev.demeng.pluginbase.menu.layout.PagedMenu;
import dev.demeng.pluginbase.menu.model.MenuButton;
import dev.demeng.pluginbase.plugin.BasePlugin;
import dev.demeng.pluginbase.terminable.Terminable;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.simulate.entity.PlayerSimulation;

@PluginBaseTest
class MenuManagerTest {

  private static final int MENU_SIZE = 9;

  private TestServerMock server;
  private TestPlayerMock player;
  private PlayerSimulation simulation;

  @BeforeEach
  void setUp(final TestServerMock server) {
    this.server = server;
    this.player = server.addPlayer();
    this.simulation = new PlayerSimulation(player);
  }

  @Test
  void click_dispatchesToButtonAndIsCancelled() {
    final AtomicInteger clicks = new AtomicInteger();
    final Menu menu = new TestMenu();
    menu.addButton(4, stack(), event -> clicks.incrementAndGet());

    menu.open(player);
    final InventoryClickEvent event = simulation.simulateInventoryClick(4);

    assertThat(clicks).hasValue(1);
    assertThat(event.isCancelled()).isTrue();
  }

  @Test
  void deferOnce_acceptsFirstMatchingClickPerViewerUntilNextTick() {
    final TestPlayerMock other = server.addPlayer();
    final List<String> actions = new ArrayList<>();
    final Menu menu = new TestMenu();
    menu.addButton(
        0,
        stack(),
        event -> {
          if (event.getClick() == ClickType.LEFT) {
            MenuManager.deferOnce(event, () -> actions.add("first"));
          }
        });
    menu.addButton(1, stack(), event -> MenuManager.deferOnce(event, () -> actions.add("second")));
    menu.open(player, other);

    simulation.simulateInventoryClick(player.getOpenInventory(), ClickType.RIGHT, 0);
    simulation.simulateInventoryClick(1);
    simulation.simulateInventoryClick(0);
    new PlayerSimulation(other).simulateInventoryClick(0);
    assertThat(actions).isEmpty();
    server.getScheduler().performOneTick();
    assertThat(actions).containsExactlyInAnyOrder("second", "first");

    simulation.simulateInventoryClick(0);
    server.getScheduler().performOneTick();
    assertThat(actions).hasSize(3).endsWith("first");
  }

  @Test
  void deferOnce_ignoresClicksFromAnEarlierViewOfTheSameMenu() {
    final List<String> actions = new ArrayList<>();
    final Menu menu = new TestMenu();
    menu.addButton(0, stack(), event -> MenuManager.deferOnce(event, () -> actions.add("old")));
    menu.addButton(1, stack(), event -> MenuManager.deferOnce(event, () -> actions.add("new")));
    menu.open(player);
    final InventoryClickEvent previous = simulation.simulateInventoryClick(0);

    menu.open(player);
    MenuManager.deferOnce(previous, () -> actions.add("stale"));
    simulation.simulateInventoryClick(1);
    server.getScheduler().performOneTick();

    assertThat(actions).containsExactly("new");
  }

  @Test
  void deferOnce_discardsActionsOnReplacementAndQuit() {
    final AtomicInteger actions = new AtomicInteger();
    final Menu menu = new TestMenu();
    menu.addButton(0, stack(), event -> MenuManager.deferOnce(event, actions::incrementAndGet));
    menu.open(player);
    simulation.simulateInventoryClick(0);
    MenuManager.replace(new TestMenu(), player);
    server.getScheduler().performOneTick();

    menu.open(player);
    simulation.simulateInventoryClick(0);
    fireQuitEvent();
    server.getScheduler().performOneTick();
    assertThat(actions).hasValue(0);
  }

  @Test
  void clickInOwnInventory_isCancelledButNotDispatched() {
    final AtomicInteger clicks = new AtomicInteger();
    final Menu menu = new TestMenu();
    menu.addButton(0, stack(), event -> clicks.incrementAndGet());
    menu.open(player);

    final InventoryClickEvent event =
        simulation.simulateInventoryClick(player.getOpenInventory(), ClickType.LEFT, MENU_SIZE);

    assertThat(event.isCancelled()).isTrue();
    assertThat(clicks).hasValue(0);
  }

  @Test
  void clickWithoutOpenMenu_isNotCancelled() {
    player.openInventory(server.createInventory(null, MENU_SIZE));

    assertThat(simulation.simulateInventoryClick(0).isCancelled()).isFalse();
  }

  @ParameterizedTest
  @CsvSource({"'0,4', true", "'4,9,10', true", "'9,10', false"})
  void drag_isCancelledOnlyWhenItTouchesTheMenu(final String rawSlots, final boolean cancelled) {
    new TestMenu().open(player);
    final Map<Integer, ItemStack> added = new HashMap<>();
    Arrays.stream(rawSlots.split(","))
        .map(Integer::parseInt)
        .forEach(slot -> added.put(slot, stack()));

    final InventoryDragEvent event =
        Events.callAndReturn(
            new InventoryDragEvent(player.getOpenInventory(), null, stack(), false, added));

    assertThat(event.isCancelled()).isEqualTo(cancelled);
  }

  @Test
  void replacingButtonWithoutConsumer_removesPreviousAction() {
    final AtomicInteger clicks = new AtomicInteger();
    final Menu menu = new TestMenu();
    menu.addButton(0, stack(), event -> clicks.incrementAndGet());
    menu.addButton(0, stack(), null);
    menu.open(player);

    simulation.simulateInventoryClick(0);

    assertThat(clicks).hasValue(0);
  }

  @Test
  void reopeningForSoleViewer_keepsSessionWithoutCallingOnClose() {
    final AtomicInteger clicks = new AtomicInteger();
    final TestMenu menu = new TestMenu();
    menu.addButton(0, stack(), event -> clicks.incrementAndGet());

    menu.open(player);
    menu.open(player);
    menu.open(player);
    simulation.simulateInventoryClick(0);

    assertThat(clicks).hasValue(1);
    assertThat(menu.closes).hasValue(0);
    assertThat(MenuManager.getOpenedMenus()).containsEntry(player.getUniqueId(), menu.getUuid());
  }

  @Test
  void openingAnotherMenu_closesPreviousAndDispatchesToNewOne() {
    final AtomicInteger firstClicks = new AtomicInteger();
    final AtomicInteger secondClicks = new AtomicInteger();
    final TestMenu first = new TestMenu();
    first.addButton(0, stack(), event -> firstClicks.incrementAndGet());
    final TestMenu second = new TestMenu();
    second.addButton(0, stack(), event -> secondClicks.incrementAndGet());

    first.open(player);
    second.open(player);
    simulation.simulateInventoryClick(0);

    assertThat(first.closes).hasValue(1);
    assertThat(firstClicks).hasValue(0);
    assertThat(secondClicks).hasValue(1);
    assertThat(MenuManager.getMenus()).containsOnlyKeys(second.getUuid());
  }

  @Test
  void cancelledOpen_leavesNoSession() {
    Events.subscribe(InventoryOpenEvent.class).handler(event -> event.setCancelled(true));

    new TestMenu().open(player);

    assertThat(MenuManager.getOpenedMenus()).isEmpty();
    assertThat(MenuManager.getMenus()).isEmpty();
  }

  @Test
  void cancelledReopen_leavesNoSession() {
    final Menu menu = new TestMenu();
    menu.open(player);
    Events.subscribe(InventoryOpenEvent.class).handler(event -> event.setCancelled(true));

    menu.open(player);

    assertThat(MenuManager.getOpenedMenus()).isEmpty();
    assertThat(MenuManager.getMenus()).isEmpty();
  }

  @Test
  void onCloseReturningTrue_reopensMenuNextTick() {
    final TestMenu menu = new TestMenu();
    menu.reopenOnClose.set(true);
    menu.open(player);

    player.closeInventory();
    assertThat(player.getOpenInventory().getTopInventory()).isNotSameAs(menu.getInventory());

    menu.reopenOnClose.set(false);
    server.getScheduler().performOneTick();
    assertThat(player.getOpenInventory().getTopInventory()).isSameAs(menu.getInventory());
  }

  @Test
  void pendingReopen_doesNotHandleClicksInAnotherInventory() {
    final AtomicInteger clicks = new AtomicInteger();
    final TestMenu menu = new TestMenu();
    menu.reopenOnClose.set(true);
    menu.addButton(0, stack(), event -> clicks.incrementAndGet());
    menu.open(player);

    final Inventory other = server.createInventory(null, MENU_SIZE);
    player.openInventory(other);
    final InventoryClickEvent event = simulation.simulateInventoryClick(0);

    assertThat(clicks).hasValue(0);
    assertThat(event.isCancelled()).isFalse();
    server.getScheduler().performOneTick();
    assertThat(openTopInventory()).isSameAs(other);
  }

  @Test
  void pendingReopen_doesNotReplaceANewerMenu() {
    final TestMenu first = new TestMenu();
    first.reopenOnClose.set(true);
    first.open(player);
    final TestMenu second = new TestMenu();

    second.open(player);
    server.getScheduler().performOneTick();

    assertThat(openTopInventory()).isSameAs(second.getInventory());
    assertThat(MenuManager.getMenus()).containsOnlyKeys(second.getUuid());
    assertThat(second.closes).hasValue(0);
  }

  @Test
  void pendingReopen_isDiscardedOnCloseAll() {
    final TestMenu menu = new TestMenu();
    menu.reopenOnClose.set(true);
    menu.open(player);
    player.closeInventory();

    MenuManager.closeAll();
    server.getScheduler().performOneTick();

    assertThat(player.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
    assertThat(MenuManager.getMenus()).isEmpty();
  }

  @Test
  void pendingReopen_isDiscardedOnQuitEvenIfThePlayerReconnects() {
    final TestMenu menu = new TestMenu();
    menu.reopenOnClose.set(true);
    menu.open(player);
    player.closeInventory();

    player.disconnect();
    player.reconnect();
    server.getScheduler().performOneTick();

    assertThat(player.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
  }

  @Test
  void reopeningAPage_preservesNavigation() {
    final PagedMenu menu = pagedMenu(10, event -> true);
    menu.open(1, player);
    player.closeInventory();
    server.getScheduler().performOneTick();

    simulation.simulateInventoryClick(7);
    server.getScheduler().performOneTick();

    assertThat(openTopInventory()).isSameAs(menu.getPages().getFirst().getInventory());
  }

  @Test
  void quit_cleansUpSession() {
    new TestMenu().open(player);

    player.disconnect();

    assertThat(MenuManager.getOpenedMenus()).isEmpty();
    assertThat(MenuManager.getMenus()).isEmpty();
  }

  @Test
  void quit_cleansUpMenuOpenedByChatCompletionAfterEvent() throws Exception {
    final Terminable request =
        ChatInputRequest.create(input -> input)
            .onComplete(result -> new TestMenu().open(player))
            .start(player);
    fireQuitEvent();
    request.close();
    assertThat(MenuManager.getOpenedMenus()).isNotEmpty();

    server.getScheduler().performOneTick();

    assertThat(MenuManager.getOpenedMenus()).isEmpty();
    assertThat(MenuManager.getMenus()).isEmpty();
  }

  @Test
  void sameTickReconnect_keepsMenuOpenedByEarlierJoinListener() {
    final PagedMenu menu = pagedMenu(10);
    fireQuitEvent();

    // An earlier LOWEST listener has already opened a menu when our join handler runs.
    menu.open(1, player);
    server.getPluginManager().callEvent(new PlayerJoinEvent(player, Component.empty()));
    server.getScheduler().performOneTick();

    assertThat(simulation.simulateInventoryClick(7).isCancelled()).isTrue();
    server.getScheduler().performOneTick();
    assertThat(openTopInventory()).isSameAs(menu.getPages().getFirst().getInventory());
  }

  @Test
  void sameTickReconnect_discardsMenuOpenedForDepartingPlayer() {
    fireQuitEvent();
    new TestMenu().open(player);
    final TestPlayerMock joining =
        new TestPlayerMock(server, player.getName(), player.getUniqueId());

    server.getPluginManager().callEvent(new PlayerJoinEvent(joining, Component.empty()));

    assertThat(MenuManager.getOpenedMenus()).isEmpty();
    assertThat(MenuManager.getMenus()).isEmpty();
  }

  @Test
  void sameTickReconnect_keepsNewMenuProtectedAndNavigable() {
    final PagedMenu menu = pagedMenu(10);
    Events.subscribe(PlayerJoinEvent.class).handler(event -> menu.open(1, event.getPlayer()));

    menu.open(1, player);
    simulation.simulateInventoryClick(7);
    player.disconnect();
    player.reconnect();
    server.getScheduler().performOneTick();

    assertThat(openTopInventory()).isSameAs(menu.getPages().get(1).getInventory());
    assertThat(simulation.simulateInventoryClick(7).isCancelled()).isTrue();
    server.getScheduler().performOneTick();
    assertThat(openTopInventory()).isSameAs(menu.getPages().getFirst().getInventory());
  }

  @Test
  void pagedNavigation_movesBetweenPagesOnNextTickAndStopsAtEnds() {
    final PagedMenu menu = pagedMenu(10);
    final List<Menu> pages = menu.getPages();

    menu.open(player);
    simulation.simulateInventoryClick(8);
    assertThat(openTopInventory()).isSameAs(pages.get(0).getInventory());
    server.getScheduler().performOneTick();
    assertThat(openTopInventory()).isSameAs(pages.get(1).getInventory());
    assertThat(MenuManager.getOpenedPages()).containsEntry(player.getUniqueId(), 1);

    simulation.simulateInventoryClick(8);
    server.getScheduler().performOneTick();
    assertThat(openTopInventory()).isSameAs(pages.get(1).getInventory());

    simulation.simulateInventoryClick(7);
    server.getScheduler().performOneTick();
    assertThat(openTopInventory()).isSameAs(pages.get(0).getInventory());
    assertThat(MenuManager.getOpenedPages()).containsEntry(player.getUniqueId(), 0);
  }

  @Test
  void pagedNavigation_doesNotTreatPageChangeAsClose() {
    final AtomicInteger closes = new AtomicInteger();
    final PagedMenu menu =
        pagedMenu(
            10,
            event -> {
              closes.incrementAndGet();
              return true;
            });
    final List<Menu> pages = menu.getPages();

    menu.open(player);
    simulation.simulateInventoryClick(8);
    server.getScheduler().performTicks(2);

    assertThat(closes).hasValue(0);
    assertThat(openTopInventory()).isSameAs(pages.get(1).getInventory());
    assertThat(MenuManager.getOpenedPages()).containsEntry(player.getUniqueId(), 1);
    assertThat(MenuManager.getMenus()).containsOnlyKeys(pages.get(1).getUuid());

    player.closeInventory();
    assertThat(closes).hasValue(1);
  }

  @Test
  void pagedNavigation_afterMenuClosedBeforeNextTick_doesNotReopen() {
    final PagedMenu menu = pagedMenu(10);

    menu.open(player);
    simulation.simulateInventoryClick(8);
    player.closeInventory();
    server.getScheduler().performOneTick();

    assertThat(player.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
    assertThat(MenuManager.getOpenedMenus()).isEmpty();
  }

  @Test
  void pagedNavigation_doesNotMoveAReopenedPage() {
    final PagedMenu menu = pagedMenu(10);
    menu.open(player);
    simulation.simulateInventoryClick(8);

    player.closeInventory();
    menu.open(player);
    server.getScheduler().performOneTick();

    assertThat(openTopInventory()).isSameAs(menu.getPages().getFirst().getInventory());
  }

  @Test
  void pagedNavigation_directPageReopenOnlyAcceptsNewClicks() {
    final PagedMenu menu = pagedMenu(15);
    menu.open(1, player);
    simulation.simulateInventoryClick(7);

    menu.getPages().get(1).open(player);
    simulation.simulateInventoryClick(8);
    server.getScheduler().performOneTick();

    assertThat(openTopInventory()).isSameAs(menu.getPages().getLast().getInventory());
  }

  @Test
  void pagedNavigation_cancelledTaskDoesNotBlockLaterClicks(final BasePlugin plugin) {
    final PagedMenu menu = pagedMenu(10);
    menu.open(player);
    simulation.simulateInventoryClick(8);
    server.getScheduler().cancelTasks(plugin);
    server.getScheduler().performOneTick();
    assertThat(openTopInventory()).isSameAs(menu.getPages().getFirst().getInventory());

    simulation.simulateInventoryClick(8);
    server.getScheduler().performOneTick();

    assertThat(openTopInventory()).isSameAs(menu.getPages().getLast().getInventory());
  }

  @Test
  void pagedNavigation_replacingOneViewKeepsNewClicksAndOtherViewersClicks() {
    final PagedMenu menu = pagedMenu(15);
    final TestPlayerMock other = server.addPlayer();
    menu.open(1, player, other);
    simulation.simulateInventoryClick(7);
    new PlayerSimulation(other).simulateInventoryClick(7);

    menu.open(1, player);
    simulation.simulateInventoryClick(8);
    server.getScheduler().performOneTick();

    assertThat(openTopInventory()).isSameAs(menu.getPages().getLast().getInventory());
    assertThat(other.getOpenInventory().getTopInventory())
        .isSameAs(menu.getPages().getFirst().getInventory());
  }

  @Test
  void pagedNavigation_withoutRecordedPage_doesNothing() {
    final Menu page = pagedMenu(10).getPages().get(1);
    page.open(player);

    simulation.simulateInventoryClick(7);
    server.getScheduler().performOneTick();

    assertThat(openTopInventory()).isSameAs(page.getInventory());
  }

  @Test
  void closeAll_closesOpenMenusAndClearsSessionsWithoutOnClose() {
    final TestPlayerMock pagedViewer = server.addPlayer();
    final TestMenu menu = new TestMenu();
    menu.open(player);
    pagedMenu(10).open(pagedViewer);

    MenuManager.closeAll();

    assertThat(player.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
    assertThat(pagedViewer.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
    assertThat(menu.closes).hasValue(0);
    assertThat(MenuManager.getMenus()).isEmpty();
    assertThat(MenuManager.getOpenedMenus()).isEmpty();
    assertThat(MenuManager.getOpenedPages()).isEmpty();
  }

  private void fireQuitEvent() {
    server
        .getPluginManager()
        .callEvent(
            new PlayerQuitEvent(
                player, Component.empty(), PlayerQuitEvent.QuitReason.DISCONNECTED));
  }

  private Inventory openTopInventory() {
    return player.getOpenInventory().getTopInventory();
  }

  private static PagedMenu pagedMenu(final int buttons) {
    return pagedMenu(buttons, event -> false);
  }

  private static PagedMenu pagedMenu(
      final int buttons, final Predicate<InventoryCloseEvent> onClose) {
    final PagedMenu.Settings settings =
        new PagedMenu.Settings() {
          @Override
          public MenuButton getPreviousButton() {
            return MenuButton.create(7, stack(), null);
          }

          @Override
          public MenuButton getDummyPreviousButton() {
            return MenuButton.create(7, stack(), null);
          }

          @Override
          public MenuButton getNextButton() {
            return MenuButton.create(8, stack(), null);
          }

          @Override
          public MenuButton getDummyNextButton() {
            return MenuButton.create(8, stack(), null);
          }

          @Override
          public List<Integer> getAvailableSlots() {
            return IntStream.range(0, 7).boxed().collect(Collectors.toList());
          }
        };

    final PagedMenu menu =
        new PagedMenu(MENU_SIZE, "Paged", settings) {
          @Override
          public boolean onClose(final InventoryCloseEvent event) {
            return onClose.test(event);
          }
        };
    final List<MenuButton> list = new ArrayList<>();
    for (int i = 0; i < buttons; i++) {
      list.add(MenuButton.create(-1, stack(), null));
    }
    menu.fill(list);
    return menu;
  }

  private static ItemStack stack() {
    return new ItemStack(Material.DIAMOND);
  }

  private static final class TestMenu extends Menu {

    private final AtomicInteger closes = new AtomicInteger();
    private final AtomicBoolean reopenOnClose = new AtomicBoolean();

    private TestMenu() {
      super(MENU_SIZE, "Test");
    }

    @Override
    public boolean onClose(final InventoryCloseEvent event) {
      closes.incrementAndGet();
      return reopenOnClose.get();
    }
  }
}
