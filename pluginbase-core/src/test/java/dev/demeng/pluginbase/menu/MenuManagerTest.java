package dev.demeng.pluginbase.menu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.TestServer;
import dev.demeng.pluginbase.menu.layout.Menu;
import dev.demeng.pluginbase.menu.layout.PagedMenu;
import dev.demeng.pluginbase.menu.model.MenuButton;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.text.Text;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType.SlotType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;

class MenuManagerTest {

  private static final int MENU_SIZE = 9;

  private final MenuManager manager = new MenuManager();
  private final Queue<Runnable> nextTick = new ArrayDeque<>();

  private MockedStatic<Bukkit> bukkit;
  private MockedStatic<Text> text;

  @BeforeAll
  static void setUpServer() {
    TestServer.install();
  }

  @BeforeEach
  void setUp() {
    bukkit = mockStatic(Bukkit.class);
    text = mockStatic(Text.class);

    bukkit
        .when(() -> Bukkit.createInventory(isNull(), anyInt(), any()))
        .thenAnswer(invocation -> inventory(invocation.getArgument(1)));

    final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    when(scheduler.runTaskLater(any(Plugin.class), any(Runnable.class), anyLong()))
        .thenAnswer(invocation -> {
          nextTick.add(invocation.getArgument(1));
          return null;
        });
    bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
    BaseManager.setPlugin(mock(JavaPlugin.class));
  }

  @AfterEach
  void tearDown() {
    MenuManager.getMenus().clear();
    MenuManager.getOpenedMenus().clear();
    MenuManager.getOpenedPages().clear();
    BaseManager.setPlugin(null);
    text.close();
    bukkit.close();
  }

  @ParameterizedTest
  @CsvSource({"'0,4', true", "'4,9,10', true", "'9,10', false"})
  void drag_isCancelledOnlyWhenItTouchesTheMenu(final String rawSlots, final boolean cancelled) {
    final FakePlayer player = new FakePlayer();
    final Menu menu = new TestMenu();
    menu.addButton(0, stack(), null);
    menu.open(player.player);

    final Map<Integer, ItemStack> added = new HashMap<>();
    Arrays.stream(rawSlots.split(","))
        .map(Integer::parseInt)
        .forEach(slot -> added.put(slot, stack()));
    final InventoryDragEvent event =
        new InventoryDragEvent(player.view, null, stack(), false, added);

    manager.handleDrag(event);

    assertThat(event.isCancelled()).isEqualTo(cancelled);
  }

  @Test
  void replacingButtonWithoutConsumer_removesPreviousAction() {
    final FakePlayer player = new FakePlayer();
    final AtomicInteger clicks = new AtomicInteger();
    final Menu menu = new TestMenu();
    menu.addButton(0, stack(), event -> clicks.incrementAndGet());
    menu.addButton(0, stack(), null);
    menu.open(player.player);

    final InventoryClickEvent event = player.click(0);

    assertThat(event.isCancelled()).isTrue();
    assertThat(clicks).hasValue(0);
  }

  @Test
  void reopeningForSoleViewer_keepsSessionAndDispatchesClicks() {
    final FakePlayer player = new FakePlayer();
    final AtomicInteger clicks = new AtomicInteger();
    final TestMenu menu = new TestMenu();
    menu.addButton(0, stack(), event -> clicks.incrementAndGet());

    menu.open(player.player);
    menu.open(player.player);
    menu.open(player.player);
    player.click(0);

    assertThat(clicks).hasValue(1);
    assertThat(menu.closes).hasValue(0);
    assertThat(MenuManager.getMenus()).containsEntry(menu.getUuid(), menu);
    assertThat(MenuManager.getOpenedMenus()).containsEntry(player.uuid, menu.getUuid());
  }

  @Test
  void openingAnotherMenu_closesPreviousAndDispatchesToNewOne() {
    final FakePlayer player = new FakePlayer();
    final AtomicInteger firstClicks = new AtomicInteger();
    final AtomicInteger secondClicks = new AtomicInteger();
    final TestMenu first = new TestMenu();
    first.addButton(0, stack(), event -> firstClicks.incrementAndGet());
    final TestMenu second = new TestMenu();
    second.addButton(0, stack(), event -> secondClicks.incrementAndGet());

    first.open(player.player);
    second.open(player.player);
    player.click(0);

    assertThat(first.closes).hasValue(1);
    assertThat(firstClicks).hasValue(0);
    assertThat(secondClicks).hasValue(1);
    assertThat(MenuManager.getMenus()).containsOnlyKeys(second.getUuid());
  }

  @Test
  void cancelledOpen_leavesNoSession() {
    final FakePlayer player = new FakePlayer();
    final Menu menu = new TestMenu();

    player.cancelNextOpen = true;
    menu.open(player.player);

    assertThat(MenuManager.getOpenedMenus()).isEmpty();
    assertThat(MenuManager.getMenus()).isEmpty();
  }

  @Test
  void cancelledReopen_leavesNoSession() {
    final FakePlayer player = new FakePlayer();
    final Menu menu = new TestMenu();
    menu.open(player.player);

    player.cancelNextOpen = true;
    menu.open(player.player);

    assertThat(MenuManager.getOpenedMenus()).isEmpty();
    assertThat(MenuManager.getMenus()).isEmpty();
  }

  @Test
  void pagedNavigation_movesBetweenPagesAndStopsAtEnds() {
    final FakePlayer player = new FakePlayer();
    final PagedMenu menu = pagedMenu(10);
    final List<Menu> pages = menu.getPages();

    menu.open(player.player);
    player.click(8);
    assertThat(player.view.getTopInventory()).isSameAs(pages.get(0).getInventory());
    tick();
    assertThat(player.view.getTopInventory()).isSameAs(pages.get(1).getInventory());
    assertThat(MenuManager.getOpenedPages()).containsEntry(player.uuid, 1);

    player.click(8);
    tick();
    assertThat(player.view.getTopInventory()).isSameAs(pages.get(1).getInventory());

    player.click(7);
    tick();
    assertThat(player.view.getTopInventory()).isSameAs(pages.get(0).getInventory());
    assertThat(MenuManager.getOpenedPages()).containsEntry(player.uuid, 0);
  }

  @Test
  void pagedNavigation_doesNotTreatPageChangeAsClose() {
    final FakePlayer player = new FakePlayer();
    final AtomicInteger closes = new AtomicInteger();
    final PagedMenu menu =
        pagedMenu(
            10,
            event -> {
              closes.incrementAndGet();
              return true;
            });
    final List<Menu> pages = menu.getPages();

    menu.open(player.player);
    player.click(8);
    tick();
    tick();

    assertThat(closes).hasValue(0);
    assertThat(player.view.getTopInventory()).isSameAs(pages.get(1).getInventory());
    assertThat(MenuManager.getOpenedPages()).containsEntry(player.uuid, 1);
    assertThat(MenuManager.getMenus()).containsOnlyKeys(pages.get(1).getUuid());

    player.close();
    assertThat(closes).hasValue(1);
  }

  @Test
  void pagedNavigation_afterMenuClosedBeforeNextTick_doesNotReopen() {
    final FakePlayer player = new FakePlayer();
    final PagedMenu menu = pagedMenu(10);

    menu.open(player.player);
    player.click(8);
    player.close();
    tick();

    assertThat(player.view).isSameAs(player.craftingView);
    assertThat(MenuManager.getOpenedMenus()).isEmpty();
  }

  @Test
  void pagedNavigation_withoutRecordedPage_doesNothing() {
    final FakePlayer player = new FakePlayer();
    final PagedMenu menu = pagedMenu(10);
    final Menu page = menu.getPages().get(1);
    page.open(player.player);

    assertThatCode(() -> player.click(7)).doesNotThrowAnyException();
    tick();
    assertThat(player.view.getTopInventory()).isSameAs(page.getInventory());
  }

  @Test
  void closeAll_closesOpenMenusAndClearsSessionsWithoutOnClose() {
    final FakePlayer viewer = new FakePlayer();
    final FakePlayer pagedViewer = new FakePlayer();
    final TestMenu menu = new TestMenu();
    final PagedMenu pagedMenu = pagedMenu(10);
    menu.open(viewer.player);
    pagedMenu.open(pagedViewer.player);

    MenuManager.closeAll();

    verify(viewer.player).closeInventory();
    verify(pagedViewer.player).closeInventory();
    assertThat(viewer.view).isSameAs(viewer.craftingView);
    assertThat(menu.closes).hasValue(0);
    assertThat(MenuManager.getMenus()).isEmpty();
    assertThat(MenuManager.getOpenedMenus()).isEmpty();
    assertThat(MenuManager.getOpenedPages()).isEmpty();
  }

  private void tick() {
    final List<Runnable> tasks = new ArrayList<>(nextTick);
    nextTick.clear();
    tasks.forEach(Runnable::run);
  }

  private static PagedMenu pagedMenu(final int buttons) {
    return pagedMenu(buttons, event -> false);
  }

  private static PagedMenu pagedMenu(
      final int buttons, final Predicate<InventoryCloseEvent> onClose) {
    final PagedMenu.Settings settings =
        new PagedMenu.Settings() {
          @Override
          public @NotNull MenuButton getPreviousButton() {
            return MenuButton.create(7, stack(), null);
          }

          @Override
          public @NotNull MenuButton getDummyPreviousButton() {
            return MenuButton.create(7, stack(), null);
          }

          @Override
          public @NotNull MenuButton getNextButton() {
            return MenuButton.create(8, stack(), null);
          }

          @Override
          public @NotNull MenuButton getDummyNextButton() {
            return MenuButton.create(8, stack(), null);
          }

          @Override
          public @NotNull List<Integer> getAvailableSlots() {
            return IntStream.range(0, 7).boxed().collect(Collectors.toList());
          }
        };

    final PagedMenu menu =
        new PagedMenu(MENU_SIZE, "Paged", settings) {
          @Override
          public boolean onClose(@NotNull final InventoryCloseEvent event) {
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
    final ItemStack stack = mock(ItemStack.class);
    when(stack.clone()).thenReturn(stack);
    return stack;
  }

  private static Inventory inventory(final int size) {
    final Inventory inventory = mock(Inventory.class);
    when(inventory.getSize()).thenReturn(size);
    return inventory;
  }

  private static final class TestMenu extends Menu {

    private final AtomicInteger closes = new AtomicInteger();

    private TestMenu() {
      super(MENU_SIZE, "Test");
    }

    @Override
    public boolean onClose(@NotNull final InventoryCloseEvent event) {
      closes.incrementAndGet();
      return false;
    }
  }

  /**
   * A player whose {@code openInventory} behaves like CraftBukkit's: the currently open container
   * is closed (firing its close event synchronously) before the new one is shown, and a cancelled
   * open leaves the player with only their own inventory.
   */
  private final class FakePlayer {

    private final UUID uuid = UUID.randomUUID();
    private final Player player = mock(Player.class);
    private final Inventory bottom = inventory(36);
    private final InventoryView craftingView = view(inventory(5));
    private InventoryView view = craftingView;
    private boolean cancelNextOpen;

    private FakePlayer() {
      when(player.getUniqueId()).thenReturn(uuid);
      when(player.isOnline()).thenReturn(true);
      bukkit.when(() -> Bukkit.getPlayer(uuid)).thenReturn(player);
      doAnswer(
              invocation -> {
                close();
                return null;
              })
          .when(player)
          .closeInventory();
      when(player.getOpenInventory()).thenAnswer(invocation -> view);
      when(player.openInventory(any(Inventory.class)))
          .thenAnswer(invocation -> {
            if (!view.equals(craftingView)) {
              final InventoryView closing = view;
              manager.handleClose(new InventoryCloseEvent(closing));
              view = craftingView;
            }

            if (cancelNextOpen) {
              cancelNextOpen = false;
              return null;
            }

            view = view(invocation.getArgument(0));
            return view;
          });
    }

    private void close() {
      manager.handleClose(new InventoryCloseEvent(view));
      view = craftingView;
    }

    private InventoryClickEvent click(final int rawSlot) {
      final InventoryClickEvent event =
          new InventoryClickEvent(
              view, SlotType.CONTAINER, rawSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
      manager.handleClick(event);
      return event;
    }

    private InventoryView view(final Inventory top) {
      final InventoryView view = mock(InventoryView.class);
      when(view.getTopInventory()).thenReturn(top);
      when(view.getBottomInventory()).thenReturn(bottom);
      when(view.getPlayer()).thenReturn(player);
      when(view.getInventory(anyInt()))
          .thenAnswer(invocation -> (int) invocation.getArgument(0) < top.getSize() ? top : bottom);
      when(view.convertSlot(anyInt()))
          .thenAnswer(invocation -> {
            final int raw = invocation.getArgument(0);
            return raw < top.getSize() ? raw : raw - top.getSize();
          });
      return view;
    }
  }
}
