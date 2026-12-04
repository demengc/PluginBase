package dev.demeng.pluginbase.item;

import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@PluginBaseTest
class ItemBuilderTest {

  @Test
  void nameAndLore_areColorized() {
    final ItemStack stack =
        ItemBuilder.create(Material.DIAMOND)
            .name("&bGem")
            .lore("&7First", "&7Second")
            .addLore("&eThird")
            .get();

    assertThat(stack.getItemMeta().getDisplayName()).isEqualTo("§bGem");
    assertThat(stack.getItemMeta().getLore()).containsExactly("§7First", "§7Second", "§eThird");
  }

  @Test
  void clearLore_removesAllLines() {
    final ItemStack stack = ItemBuilder.create(Material.DIAMOND).lore("a", "b").clearLore().get();

    assertThat(stack.getItemMeta().hasLore()).isFalse();
  }

  @Test
  void enchant_safeRespectsMaxLevelAndUnsafeDoesNot() {
    final ItemStack safe =
        ItemBuilder.create(Material.DIAMOND_SWORD).enchant(Enchantment.SHARPNESS, 10).get();
    final ItemStack unsafe =
        ItemBuilder.create(Material.DIAMOND_SWORD).enchant(Enchantment.SHARPNESS, 10, false).get();

    assertThat(safe.getEnchantments()).isEmpty();
    assertThat(unsafe.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(10);
  }

  @Test
  void unenchantAndClearEnchants_removeEnchantments() {
    final ItemBuilder builder =
        ItemBuilder.create(Material.DIAMOND_SWORD)
            .enchant(Enchantment.SHARPNESS, 1)
            .enchant(Enchantment.LOOTING, 1);

    builder.unenchant(Enchantment.SHARPNESS);
    assertThat(builder.get().getEnchantments()).containsOnlyKeys(Enchantment.LOOTING);

    builder.clearEnchants();
    assertThat(builder.get().getEnchantments()).isEmpty();
  }

  @Test
  void glow_addsHiddenEnchantAndRemovesItAgain() {
    final ItemBuilder builder = ItemBuilder.create(Material.PAPER).glow(true);

    assertThat(builder.get().getEnchantmentLevel(Enchantment.UNBREAKING)).isEqualTo(1);
    assertThat(builder.get().getItemMeta().getItemFlags()).contains(ItemFlag.HIDE_ENCHANTS);

    builder.glow(false);

    assertThat(builder.get().getEnchantments()).isEmpty();
    assertThat(builder.get().getItemMeta().getItemFlags()).doesNotContain(ItemFlag.HIDE_ENCHANTS);
  }

  @Test
  void flagsAndUnbreakable_areApplied() {
    final ItemBuilder builder =
        ItemBuilder.create(Material.DIAMOND_SWORD)
            .flags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE)
            .unbreakable(true);

    assertThat(builder.get().getItemMeta().isUnbreakable()).isTrue();
    assertThat(builder.get().getItemMeta().getItemFlags())
        .containsExactlyInAnyOrder(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);

    builder.clearFlags();
    assertThat(builder.get().getItemMeta().getItemFlags()).isEmpty();
  }

  @Test
  void armorColor_appliesToLeatherAndIsIgnoredOtherwise() {
    final ItemStack leather =
        ItemBuilder.create(Material.LEATHER_CHESTPLATE).armorColor(Color.RED).get();
    final ItemStack iron = ItemBuilder.create(Material.IRON_CHESTPLATE).armorColor(Color.RED).get();

    assertThat(((LeatherArmorMeta) leather.getItemMeta()).getColor()).isEqualTo(Color.RED);
    assertThat(iron).isEqualTo(new ItemStack(Material.IRON_CHESTPLATE));
  }

  @Test
  void createFromStack_andCopy_doNotShareTheUnderlyingStack() {
    final ItemStack original = new ItemStack(Material.STONE, 3);

    final ItemBuilder builder = ItemBuilder.create(original).amount(5);
    final ItemBuilder copy = builder.copy().amount(7);

    assertThat(original.getAmount()).isEqualTo(3);
    assertThat(builder.get().getAmount()).isEqualTo(5);
    assertThat(copy.get().getAmount()).isEqualTo(7);
  }

  @Test
  void create_withNullMaterial_fallsBackToStone() {
    assertThat(ItemBuilder.create((Material) null).get().getType()).isEqualTo(Material.STONE);
  }

  @ParameterizedTest
  @CsvSource({
    "DIAMOND, DIAMOND",
    "stained_glass_pane:14, RED_STAINED_GLASS_PANE",
    "WOOL:11, BLUE_WOOL",
    "SKULL_ITEM:3, PLAYER_HEAD",
  })
  void getMaterial_resolvesModernAndLegacyNames(final String input, final Material expected) {
    assertThat(ItemBuilder.getMaterial(input).getType()).isEqualTo(expected);
  }

  @Test
  void getMaterial_invalidName_fallsBackToStoneAndReportsError(final TestServerMock server) {
    assertThat(ItemBuilder.getMaterial("NOT_A_MATERIAL").getType()).isEqualTo(Material.STONE);
    assertThat(server.drainConsole())
        .anyMatch(line -> line.contains("Invalid material: NOT_A_MATERIAL"));
  }

  @Test
  void getMaterialOrDef_andSafe_doNotReportErrors(final TestServerMock server) {
    final ItemStack def = new ItemStack(Material.BEDROCK);

    assertThat(ItemBuilder.getMaterialOrDef("NOT_A_MATERIAL", def)).isSameAs(def);
    assertThat(ItemBuilder.getMaterialOrDef(null, def)).isSameAs(def);
    assertThat(ItemBuilder.getMaterialSafe("NOT_A_MATERIAL")).isEmpty();
    assertThat(server.drainConsole()).isEmpty();
  }
}
