package dev.demeng.pluginbase.menu.layout;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.menu.model.MenuButton;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import dev.demeng.pluginbase.text.TextMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@PluginBaseTest
class PagedMenuTest {

  private static final int PAGE_SIZE = 9;
  private static final List<Integer> ALL_SLOTS = IntStream.range(0, PAGE_SIZE).boxed().toList();

  @Test
  void titles_colorizeByDefaultAndPreserveLiteralValuesAcrossPages(final TestServerMock server) {
    final var player = server.addPlayer();
    final PagedMenu.Settings settings = settings(List.of(0));
    final PagedMenu colored = new PagedMenu(PAGE_SIZE, "&6Page %current-page%", settings) {};
    colored.fill(List.of());
    colored.open(player);
    assertThat(player.getOpenInventory().getTitle()).isEqualTo("§6Page 1");

    final PagedMenu literal =
        new PagedMenu(PAGE_SIZE, "§6R&D <#123456> %current-page%", settings, TextMode.LITERAL) {};
    literal.fill(listed("item", 2));
    literal.open(player);
    assertThat(player.getOpenInventory().getTitle()).isEqualTo("§6R&D <#123456> 1");
    literal.open(1, player);
    assertThat(player.getOpenInventory().getTitle()).isEqualTo("§6R&D <#123456> 2");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void fill_reservesFixedAndNavigationSlotsRegardlessOfOrder(final boolean fixedLast) {
    final List<MenuButton> buttons = new ArrayList<>(listed("listed", 8));
    buttons.add(fixedLast ? buttons.size() : 0, MenuButton.create(1, stack("fixed"), null));
    final PagedMenu menu = menu(ALL_SLOTS);

    menu.fill(buttons);

    assertThat(menu.getPages()).hasSize(2);
    assertThat(layout(menu, 0))
        .containsExactly(
            "listed0",
            "fixed",
            "listed1",
            "listed2",
            "listed3",
            "listed4",
            "listed5",
            "no-previous",
            "next");
    assertThat(layout(menu, 1))
        .containsExactly("listed6", "listed7", null, null, null, null, null, "previous", "no-next");
  }

  @Test
  void fill_usesAvailableSlotsInAscendingOrderWhateverTheirListedOrder() {
    final PagedMenu menu = menu(List.of(4, 0, 1));

    menu.fill(listed("listed", 4));

    assertThat(layout(menu, 0))
        .containsExactly(
            "listed0", "listed1", null, null, "listed2", null, null, "no-previous", "next");
    assertThat(layout(menu, 1))
        .containsExactly("listed3", null, null, null, null, null, null, "previous", "no-next");
  }

  @Test
  void fill_usesRealNavigationOnMiddlePages() {
    final PagedMenu menu = menu(List.of(0));

    menu.fill(listed("listed", 3));

    assertThat(menu.getPages()).hasSize(3);
    assertThat(layout(menu, 1).subList(7, 9)).containsExactly("previous", "next");
  }

  @Test
  void fill_keepsOnlyUsableNavigationActionsWhenDummiesHaveHandlers() {
    final PagedMenu menu = menu(List.of(0));
    menu.fill(listed("item", 2));

    assertThat(menu.getPages().getFirst().getActions()).containsOnlyKeys(8);
    assertThat(menu.getPages().getLast().getActions()).containsOnlyKeys(7);
  }

  @ParameterizedTest
  @CsvSource({"8,8", "7,7", "1,8", "7,1"})
  void fill_rejectsMisplacedDummiesBeforeBuildingPages(final int previous, final int next) {
    final PagedMenu menu =
        new PagedMenu(PAGE_SIZE, "Paged", settings(ALL_SLOTS, previous, next)) {};

    assertThatThrownBy(() -> menu.fill(List.of())).isInstanceOf(IllegalArgumentException.class);
    assertThat(menu.getPages()).isEmpty();
  }

  @Test
  void fill_withNoButtons_createsSinglePageWithBothDummies() {
    final PagedMenu menu = menu(ALL_SLOTS);

    menu.fill(List.of());

    assertThat(menu.getPages()).hasSize(1);
    assertThat(layout(menu, 0).subList(7, 9)).containsExactly("no-previous", "no-next");
    assertThat(menu.getPages().getFirst().getActions()).isEmpty();
  }

  @Test
  void fill_copiesButtonsSoOneListCanFillSeveralMenus() {
    final List<MenuButton> buttons = listed("listed", 10);
    final PagedMenu first = menu(ALL_SLOTS);
    final PagedMenu second = menu(ALL_SLOTS);

    first.fill(buttons);
    second.fill(buttons);

    assertThat(second.getPages()).hasSize(2);
    for (int page = 0; page < 2; page++) {
      assertThat(layout(second, page)).containsExactlyElementsOf(layout(first, page));
    }
    assertThat(buttons).extracting(MenuButton::getSlot).containsOnly(-1);
  }

  @Test
  void fill_rejectsRepeatFill() {
    final PagedMenu menu = menu(ALL_SLOTS);
    menu.fill(listed("listed", 3));

    assertThatThrownBy(() -> menu.fill(listed("more", 3)))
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

  @Test
  void settingsFromConfig_usesDefaultSlotsWhenOnlyButtonItemsAreOverridden() {
    final YamlConfiguration config =
        yaml(
            """
            previous-page: {material: DIAMOND}
            next-page: {material: EMERALD}
            """);
    config.setDefaults(
        yaml(
            """
            available-slots: "1-3"
            previous-page: {slot: 8, material: ARROW}
            next-page: {slot: 9, material: ARROW}
            """));

    final PagedMenu.Settings settings = PagedMenu.Settings.fromConfig(config);

    assertThat(settings.getPreviousButton().getSlot()).isEqualTo(7);
    assertThat(settings.getNextButton().getSlot()).isEqualTo(8);
    assertThat(settings.getAvailableSlots()).containsExactly(0, 1, 2);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1, 4-2", "1-2147483647", "3, 0"})
  void settingsFromConfig_rejectsInvalidAvailableSlotsWithoutReturningPartialLists(
      final String slots) {
    final PagedMenu.Settings settings =
        PagedMenu.Settings.fromConfig(yaml("available-slots: " + slots));

    assertThatThrownBy(settings::getAvailableSlots).isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(chars = {'.', '/'})
  void settingsFromConfig_readsOneIndexedSlotsAndButtons(final char separator) throws Exception {
    final var config = new YamlConfiguration();
    config.options().pathSeparator(separator);
    config.loadFromString(
        """
        available-slots: "10-12,20"
        previous-page:
          slot: 19
          material: ARROW
          no-more-pages:
            material: BARRIER
        next-page:
          slot: 27
          material: SPECTRAL_ARROW
          no-more-pages:
            material: STRUCTURE_VOID
        """);
    final PagedMenu.Settings settings = PagedMenu.Settings.fromConfig(config);

    assertThat(settings.getAvailableSlots()).containsExactly(9, 10, 11, 19);
    assertThat(settings.getPreviousButton().getSlot()).isEqualTo(18);
    assertThat(settings.getDummyPreviousButton().getSlot()).isEqualTo(18);
    assertThat(settings.getDummyPreviousButton().getStack().getType()).isEqualTo(Material.BARRIER);
    assertThat(settings.getNextButton().getSlot()).isEqualTo(26);
    assertThat(settings.getNextButton().getStack().getType()).isEqualTo(Material.SPECTRAL_ARROW);
    assertThat(settings.getDummyNextButton().getSlot()).isEqualTo(26);
    assertThat(settings.getDummyNextButton().getStack().getType())
        .isEqualTo(Material.STRUCTURE_VOID);
  }

  private static PagedMenu menu(final List<Integer> availableSlots) {
    return new PagedMenu(PAGE_SIZE, "Paged", settings(availableSlots)) {};
  }

  private static PagedMenu.Settings settings(final List<Integer> availableSlots) {
    return settings(availableSlots, 7, 8);
  }

  private static PagedMenu.Settings settings(
      final List<Integer> availableSlots, final int dummyPrevious, final int dummyNext) {
    return new PagedMenu.Settings() {
      @Override
      public MenuButton getPreviousButton() {
        return MenuButton.create(7, stack("previous"), null);
      }

      @Override
      public MenuButton getDummyPreviousButton() {
        return MenuButton.create(dummyPrevious, stack("no-previous"), event -> {});
      }

      @Override
      public MenuButton getNextButton() {
        return MenuButton.create(8, stack("next"), null);
      }

      @Override
      public MenuButton getDummyNextButton() {
        return MenuButton.create(dummyNext, stack("no-next"), event -> {});
      }

      @Override
      public List<Integer> getAvailableSlots() {
        return availableSlots;
      }
    };
  }

  private static List<MenuButton> listed(final String prefix, final int count) {
    return IntStream.range(0, count)
        .mapToObj(i -> MenuButton.create(-1, stack(prefix + i), null))
        .toList();
  }

  /** Gets the name of the item in each slot of a page, or {@code null} for an empty slot. */
  private static List<String> layout(final PagedMenu menu, final int page) {
    final Inventory inventory = menu.getPages().get(page).getInventory();
    return Arrays.asList(
        IntStream.range(0, PAGE_SIZE)
            .mapToObj(inventory::getItem)
            .map(item -> item == null ? null : item.getItemMeta().getDisplayName())
            .toArray(String[]::new));
  }

  private static ItemStack stack(final String name) {
    return ItemBuilder.create(Material.PAPER).name(name).get();
  }
}
