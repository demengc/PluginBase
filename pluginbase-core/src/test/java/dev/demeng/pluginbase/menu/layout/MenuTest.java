package dev.demeng.pluginbase.menu.layout;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.testing.PluginBaseTest;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class MenuTest {

  private Menu menu;

  @BeforeEach
  void setUp() {
    menu = new Menu(27, "Test") {};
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
