package dev.demeng.pluginbase.menu.layout;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import dev.demeng.pluginbase.text.TextMode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@PluginBaseTest
class MenuTest {

  private Menu menu;

  @BeforeEach
  void setUp() {
    menu = new Menu(27, "Test") {};
  }

  @Test
  void preformattedTitle_preservesLiteralValues(final TestServerMock server) {
    final var player = server.addPlayer();
    new Menu(9, "§6R&D <#123456>", TextMode.LITERAL) {}.open(player);

    assertThat(player.getOpenInventory().getTitle()).isEqualTo("§6R&D <#123456>");
  }

  @Test
  void addButton_displaysCopyWithAllFlagsHidden() {
    final ItemStack stack = new ItemStack(Material.DIAMOND_SWORD);

    menu.addButton(3, stack, null);

    assertThat(menu.getInventory().getItem(3).getItemMeta().getItemFlags())
        .containsExactlyInAnyOrder(ItemFlag.values());
    assertThat(stack.getItemMeta().getItemFlags()).isEmpty();
  }

  @Test
  void addButtonWithoutSlot_usesFirstEmptySlot() {
    menu.addButton(0, new ItemStack(Material.STONE), null);

    menu.addButton(new ItemStack(Material.DIRT), null);

    assertThat(menu.getInventory().getItem(1).getType()).isEqualTo(Material.DIRT);
  }

  @Test
  void setBackground_fillsOnlyEmptySlots() {
    menu.addButton(5, new ItemStack(Material.DIAMOND), null);

    menu.setBackground(new ItemStack(Material.GRAY_STAINED_GLASS_PANE));

    assertThat(slotsOf(menu.getInventory(), Material.GRAY_STAINED_GLASS_PANE)).hasSize(26);
    assertThat(menu.getInventory().getItem(0).getItemMeta().isHideTooltip()).isTrue();
    assertThat(menu.getInventory().getItem(5).getType()).isEqualTo(Material.DIAMOND);
    assertThat(menu.getInventory().getItem(5).getItemMeta().isHideTooltip()).isFalse();
  }

  @Test
  void setRowColumnAndBorder_fillExpectedSlots() {
    final Menu rows = new Menu(27, "Rows") {};
    rows.setRow(2, new ItemStack(Material.STONE));
    rows.setRow(4, new ItemStack(Material.DIRT));
    final Menu columns = new Menu(27, "Columns") {};
    columns.setColumn(9, new ItemStack(Material.STONE));
    final Menu border = new Menu(27, "Border") {};
    border.setBorder(new ItemStack(Material.STONE));

    assertThat(slotsOf(rows.getInventory(), Material.STONE)).containsExactly(range(9, 18));
    assertThat(slotsOf(rows.getInventory(), Material.DIRT)).isEmpty();
    assertThat(slotsOf(columns.getInventory(), Material.STONE)).containsExactly(8, 17, 26);
    assertThat(slotsOf(border.getInventory(), Material.STONE))
        .containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26);
  }

  @Test
  void applyFillersFromConfig_appliesEachFillerTypeWithOneIndexedSlots() {
    menu.applyFillersFromConfig(
        yaml(
            """
            custom:
              "14":
                material: DIAMOND
                name: "&bGem"
            row:
              "1": BLACK_STAINED_GLASS_PANE
            column:
              "1-2": WHITE_STAINED_GLASS_PANE
            """));

    final ItemStack custom = menu.getInventory().getItem(13);
    assertThat(custom.getType()).isEqualTo(Material.DIAMOND);
    assertThat(custom.getItemMeta().getDisplayName()).isEqualTo("§bGem");
    assertThat(slotsOf(menu.getInventory(), Material.BLACK_STAINED_GLASS_PANE))
        .containsExactly(range(0, 9));
    assertThat(slotsOf(menu.getInventory(), Material.WHITE_STAINED_GLASS_PANE))
        .containsExactly(9, 10, 18, 19);
  }

  @Test
  void applyFillersFromConfig_resolvesOverlapsEvenWhenBackgroundIsFirst() {
    menu.addButton(0, new ItemStack(Material.PAPER), event -> {});

    menu.applyFillersFromConfig(
        yaml(
            """
            background: STONE
            border: DIRT
            column: {"2": GOLD_INGOT}
            row: {"1": IRON_INGOT}
            custom: {"1-2": {material: DIAMOND}}
            """));

    final Inventory inventory = menu.getInventory();
    assertThat(inventory.getItem(0).getType()).isEqualTo(Material.PAPER);
    assertThat(menu.getActions()).containsOnlyKeys(0);
    assertThat(slotsOf(inventory, Material.DIAMOND)).containsExactly(1);
    assertThat(slotsOf(inventory, Material.IRON_INGOT)).containsExactly(range(2, 9));
    assertThat(slotsOf(inventory, Material.GOLD_INGOT)).containsExactly(10, 19);
    assertThat(slotsOf(inventory, Material.STONE)).containsExactly(range(11, 17));
    assertThat(inventory.getItem(9).getType()).isEqualTo(Material.DIRT);
    assertThat(inventory.getItem(9).getItemMeta().isHideTooltip()).isTrue();
  }

  @Test
  void applyFillers_reusesSnapshotAndTranslatesCustomItemsForEachMenu() {
    final var section =
        yaml(
            """
            custom:
              "1, 27":
                material: diamond
                name: "&b%viewer%"
                lore: ["For %viewer%"]
                amount: 3
                glow: true
            """);
    final MenuFillers fillers = MenuFillers.parse(section, 27, "DIAMOND"::equals);
    section.set("custom.1, 27.name", "Changed");
    final Menu other = new Menu(27, "Other") {};

    menu.applyFillers(fillers, text -> text.replace("%viewer%", "Alice"));
    other.applyFillers(fillers, text -> text.replace("%viewer%", "Bob"));

    final ItemStack first = menu.getInventory().getItem(0);
    assertThat(first.getAmount()).isEqualTo(3);
    assertThat(first.getItemMeta().getDisplayName()).isEqualTo("§bAlice");
    assertThat(first.getItemMeta().getLore()).containsExactly("For Alice");
    assertThat(first.getItemMeta().isHideTooltip()).isFalse();
    assertThat(first.getItemMeta().getEnchantmentGlintOverride()).isTrue();
    assertThat(other.getInventory().getItem(26).getItemMeta().getDisplayName()).isEqualTo("§bBob");
  }

  @Test
  void applyFillers_invalidLaterItemLeavesInventoryAndActionsUntouched() {
    final MenuFillers fillers =
        MenuFillers.parse(
            yaml(
                """
                background: STONE
                custom:
                  "1": {material: STONE}
                  "27": {material: STONE, flags: [BAD]}
                """),
            27,
            "STONE"::equals);
    menu.addButton(5, new ItemStack(Material.PAPER), event -> {});

    assertThatThrownBy(fillers::validateItems)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContainingAll("custom.27", "BAD");
    assertThatThrownBy(() -> menu.applyFillers(fillers, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContainingAll("custom.27", "BAD");
    assertThat(slotsOf(menu.getInventory(), Material.STONE)).isEmpty();
    assertThat(slotsOf(menu.getInventory(), Material.PAPER)).containsExactly(5);
    assertThat(menu.getActions()).containsOnlyKeys(5);
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-1", "1.5", "bad", "65", "{}"})
  void validateItems_rejectsInvalidAmounts(final String amount) {
    final MenuFillers fillers =
        MenuFillers.parse(
            yaml("custom: {'7': {material: STONE, amount: " + amount + "}}"), 27, "STONE"::equals);
    assertThatThrownBy(fillers::validateItems)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContainingAll("custom.7", "amount");
  }

  @Test
  void validateItems_andRenderingRejectInvalidSkullTexturesWithoutLogging(
      final TestServerMock server) {
    final MenuFillers fillers =
        MenuFillers.parse(
            yaml("custom: {'5': {material: PLAYER_HEAD, skull: invalid-texture-!!!}}"),
            27,
            "PLAYER_HEAD"::equals);
    server.drainConsole();
    assertThatThrownBy(fillers::validateItems)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContainingAll("custom.5", "skull texture");
    assertThatThrownBy(() -> menu.applyFillers(fillers, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContainingAll("custom.5", "skull texture");
    assertThat(server.drainConsole()).isEmpty();
    assertThat(menu.getInventory().getItem(4)).isNull();
  }

  @Test
  void validateItems_rejectsEmptySavedItemSection() {
    final MenuFillers fillers =
        MenuFillers.parse(yaml("custom: {'3': {material: STONE, item: {}}}"), 27, "STONE"::equals);
    assertThatThrownBy(fillers::validateItems)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContainingAll("custom.3", "saved item");
  }

  @Test
  void applyFillers_preservesEmptyOverridesAndNestedItemsWithCustomPathSeparators()
      throws Exception {
    final var source = new YamlConfiguration();
    source.options().pathSeparator('/');
    source.loadFromString(
        """
        custom:
          "1": {material: STONE, enchants: {}, enchants.sharpness: 1}
          "2": {material: STONE, enchants: {sharpness: 3}}
        """);
    final var defaults = new YamlConfiguration();
    defaults.options().pathSeparator('/');
    defaults.set("custom/1/enchants/sharpness", 5);
    source.setDefaults(defaults);

    final MenuFillers fillers = MenuFillers.parse(source, 27, "STONE"::equals);
    source.set("custom/2/enchants/sharpness", 1);
    menu.applyFillers(fillers, null);

    assertThat(menu.getInventory().getItem(0).getEnchantments()).isEmpty();
    assertThat(menu.getInventory().getItem(1).getEnchantmentLevel(Enchantment.SHARPNESS))
        .isEqualTo(3);
  }

  @Test
  void parse_requiresExplicitMaterialWithSavedItem() {
    final var source = yaml("custom: {'3': {}}");
    source.set("custom.3.item", List.of(new ItemStack(Material.STONE)));
    source.setDefaults(yaml("custom: {'3': {material: DIAMOND}}"));

    assertThatThrownBy(() -> MenuFillers.parse(source, 27, name -> true))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("custom.3.material");
  }

  @Test
  void applyFillers_copiesDefaultsAndKeepsSavedItemsIndependent() {
    final var source =
        yaml(
            """
            custom:
              "3": {name: Example}
              "4": {material: STONE}
            """);
    final var defaults =
        yaml(
            """
            custom:
              "3": {material: STONE, amount: 4, lore: [Default]}
              "4": {name: Ignored, amount: 19}
            """);
    source.setDefaults(defaults);
    final ItemStack saved = new ItemStack(Material.STONE, 2);
    source.set("custom.4.item", List.of(saved));
    final MenuFillers fillers = MenuFillers.parse(source, 27, "STONE"::equals);

    defaults.set("custom.3.amount", 6);
    saved.setAmount(9);
    fillers.validateItems();
    menu.applyFillers(fillers, null);

    final ItemStack inherited = menu.getInventory().getItem(2);
    assertThat(inherited.getAmount()).isEqualTo(4);
    assertThat(inherited.getItemMeta().getLore()).containsExactly("Default");
    final ItemStack copied = menu.getInventory().getItem(3);
    assertThat(copied.getAmount()).isEqualTo(2);
    assertThat(copied.getItemMeta().hasDisplayName()).isFalse();
  }

  @Test
  void applyFillers_rejectsWrongMenuSizeAndOffThreadRendering() {
    final MenuFillers fillers = MenuFillers.parse(yaml("background: STONE"), 9, "STONE"::equals);
    assertThatThrownBy(() -> menu.applyFillers(fillers, null))
        .isInstanceOf(IllegalArgumentException.class);

    assertThatThrownBy(() -> CompletableFuture.runAsync(fillers::validateItems).join())
        .hasCauseInstanceOf(IllegalStateException.class);
    final Menu matching = new Menu(9, "Matching") {};
    assertThatThrownBy(
            () -> CompletableFuture.runAsync(() -> matching.applyFillers(fillers, null)).join())
        .hasCauseInstanceOf(IllegalStateException.class);
    assertThat(matching.getInventory().firstEmpty()).isZero();
  }

  private static Integer[] range(final int from, final int to) {
    return IntStream.range(from, to).boxed().toArray(Integer[]::new);
  }

  private static List<Integer> slotsOf(final Inventory inventory, final Material material) {
    final List<Integer> slots = new ArrayList<>();
    for (int i = 0; i < inventory.getSize(); i++) {
      final ItemStack item = inventory.getItem(i);
      if (item != null && item.getType() == material) {
        slots.add(i);
      }
    }
    return slots;
  }
}
