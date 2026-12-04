package dev.demeng.pluginbase.menu.layout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.TestServer;
import dev.demeng.pluginbase.menu.model.MenuButton;
import dev.demeng.pluginbase.text.Text;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

class PagedMenuTest {

  private static final int PAGE_SIZE = 9;
  private static final List<Integer> ALL_SLOTS = IntStream.range(0, PAGE_SIZE).boxed().toList();

  private final ItemStack previous = stack("previous");
  private final ItemStack next = stack("next");
  private final ItemStack noPrevious = stack("no-previous");
  private final ItemStack noNext = stack("no-next");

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
  }

  @AfterEach
  void tearDown() {
    text.close();
    bukkit.close();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void fill_reservesFixedAndNavigationSlotsRegardlessOfOrder(final boolean fixedLast) {
    final ItemStack fixed = stack("fixed");
    final List<ItemStack> listed = stacks("listed", 8);
    final List<MenuButton> buttons = new ArrayList<>(listed(listed));
    buttons.add(fixedLast ? buttons.size() : 0, MenuButton.create(1, fixed, null));
    final PagedMenu menu = menu(ALL_SLOTS);

    menu.fill(buttons);

    assertThat(menu.getPages()).hasSize(2);
    assertThat(layout(menu.getPages().get(0)))
        .containsExactly(
            listed.get(0),
            fixed,
            listed.get(1),
            listed.get(2),
            listed.get(3),
            listed.get(4),
            listed.get(5),
            noPrevious,
            next);
    assertThat(layout(menu.getPages().get(1)))
        .containsExactly(
            listed.get(6), listed.get(7), null, null, null, null, null, previous, noNext);
  }

  @Test
  void fill_copiesButtonsSoOneListCanFillSeveralMenus() {
    final List<ItemStack> listed = stacks("listed", 10);
    final List<MenuButton> buttons = listed(listed);
    final PagedMenu first = menu(ALL_SLOTS);
    final PagedMenu second = menu(ALL_SLOTS);

    first.fill(buttons);
    second.fill(buttons);

    assertThat(second.getPages()).hasSize(2);
    for (int page = 0; page < 2; page++) {
      assertThat(layout(second.getPages().get(page)))
          .containsExactlyElementsOf(layout(first.getPages().get(page)));
    }
    assertThat(buttons).extracting(MenuButton::getSlot).containsOnly(-1);
  }

  @Test
  void fill_rejectsRepeatFill() {
    final PagedMenu menu = menu(ALL_SLOTS);
    menu.fill(listed(stacks("listed", 3)));

    assertThatThrownBy(() -> menu.fill(listed(stacks("more", 3))))
        .isInstanceOf(IllegalStateException.class);
    assertThat(menu.getPages()).hasSize(1);
  }

  static Stream<Arguments> invalidSlots() {
    return Stream.of(
        Arguments.of("negative button slot", ALL_SLOTS, List.of(-2)),
        Arguments.of("button slot equal to size", ALL_SLOTS, List.of(PAGE_SIZE)),
        Arguments.of("duplicate button slots", ALL_SLOTS, List.of(3, 3)),
        Arguments.of("button on navigation slot", ALL_SLOTS, List.of(8)),
        Arguments.of("available slot equal to size", List.of(0, PAGE_SIZE), List.of(-1)),
        Arguments.of("negative available slot", List.of(-1, 0), List.of(-1)),
        Arguments.of("duplicate available slots", List.of(0, 1, 1), List.of(-1)),
        Arguments.of("only navigation slots available", List.of(7, 8), List.of(-1)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidSlots")
  void fill_rejectsInvalidSlotsWithoutCreatingPages(
      final String name, final List<Integer> availableSlots, final List<Integer> buttonSlots) {
    final PagedMenu menu = menu(availableSlots);
    final List<MenuButton> buttons =
        buttonSlots.stream().map(slot -> MenuButton.create(slot, stack("button"), null)).toList();

    assertThatThrownBy(() -> menu.fill(buttons)).isInstanceOf(IllegalArgumentException.class);
    assertThat(menu.getPages()).isEmpty();
  }

  private PagedMenu menu(final List<Integer> availableSlots) {
    final PagedMenu.Settings settings =
        new PagedMenu.Settings() {
          @Override
          public @NotNull MenuButton getPreviousButton() {
            return MenuButton.create(7, previous, null);
          }

          @Override
          public @NotNull MenuButton getDummyPreviousButton() {
            return MenuButton.create(7, noPrevious, null);
          }

          @Override
          public @NotNull MenuButton getNextButton() {
            return MenuButton.create(8, next, null);
          }

          @Override
          public @NotNull MenuButton getDummyNextButton() {
            return MenuButton.create(8, noNext, null);
          }

          @Override
          public @NotNull List<Integer> getAvailableSlots() {
            return availableSlots;
          }
        };

    return new PagedMenu(PAGE_SIZE, "Paged", settings) {};
  }

  private static List<MenuButton> listed(final List<ItemStack> stacks) {
    return stacks.stream().map(stack -> MenuButton.create(-1, stack, null)).toList();
  }

  private static List<ItemStack> layout(final Menu page) {
    final Inventory inventory = page.getInventory();
    return Arrays.asList(
        IntStream.range(0, PAGE_SIZE).mapToObj(inventory::getItem).toArray(ItemStack[]::new));
  }

  private static List<ItemStack> stacks(final String prefix, final int count) {
    return IntStream.range(0, count).mapToObj(i -> stack(prefix + i)).toList();
  }

  private static ItemStack stack(final String name) {
    final ItemStack stack = mock(ItemStack.class, name);
    when(stack.clone()).thenReturn(stack);
    return stack;
  }

  private static Inventory inventory(final int size) {
    final Inventory inventory = mock(Inventory.class);
    final Map<Integer, ItemStack> items = new HashMap<>();
    when(inventory.getSize()).thenReturn(size);
    doAnswer(invocation -> items.put(invocation.getArgument(0), invocation.getArgument(1)))
        .when(inventory)
        .setItem(anyInt(), any());
    when(inventory.getItem(anyInt()))
        .thenAnswer(invocation -> items.get(invocation.getArgument(0)));
    return inventory;
  }
}
