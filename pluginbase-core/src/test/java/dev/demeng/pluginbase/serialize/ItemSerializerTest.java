package dev.demeng.pluginbase.serialize;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.locale.reader.ConfigLocaleReader;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.Locale;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class ItemSerializerTest {

  @Test
  void serializeThenDeserialize_roundTripsItem() {
    final ItemStack original =
        ItemBuilder.create(Material.DIAMOND_SWORD, 2)
            .name("&bBlade")
            .lore("&7Sharp")
            .enchant(Enchantment.SHARPNESS, 3)
            .unbreakable(true)
            .get();
    final YamlConfiguration section = new YamlConfiguration();

    ItemSerializer.serialize(original, section);
    final ItemStack copy = ItemSerializer.deserialize(yaml(section.saveToString()));

    assertThat(section.getString("material")).isEqualTo("DIAMOND_SWORD");
    assertThat(section.getString("name")).isEqualTo("§bBlade");
    assertThat(original.getItemMeta().getDisplayName()).isEqualTo("§bBlade");
    assertThat(copy.getType()).isEqualTo(Material.DIAMOND_SWORD);
    assertThat(copy.getAmount()).isEqualTo(2);
    assertThat(copy.getItemMeta().getDisplayName()).isEqualTo("§bBlade");
    assertThat(copy.getItemMeta().getLore()).containsExactly("§7Sharp");
    assertThat(copy.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(3);
    assertThat(copy.getItemMeta().isUnbreakable()).isTrue();
  }

  @Test
  void serialize_replacesItemFieldsButKeepsMenuSettings() {
    final YamlConfiguration section = yaml("slot: 2\nname: Blade\nglow: true\namount: 5");
    ItemSerializer.serialize(new ItemStack(Material.STONE), section);

    assertThat(section.getInt("slot")).isEqualTo(2);
    assertThat(ItemSerializer.deserialize(section)).isEqualTo(new ItemStack(Material.STONE));
  }

  @Test
  void deserialize_readsModernItemOptions() {
    final ItemStack item =
        ItemSerializer.deserialize(
            yaml(
                """
                material: minecraft:diamond_sword
                enchants:
                  minecraft:sharpness: 3
                  UNBREAKING: 2
                flags: [HIDE_ATTRIBUTES]
                glow: false
                unbreakable: true
                damage: 7
                custom-model-data: 12
                """));

    final ItemMeta meta = item.getItemMeta();
    assertThat(meta.getEnchantLevel(Enchantment.SHARPNESS)).isEqualTo(3);
    assertThat(meta.getEnchantLevel(Enchantment.UNBREAKING)).isEqualTo(2);
    assertThat(meta.getItemFlags()).containsExactly(ItemFlag.HIDE_ATTRIBUTES);
    assertThat(meta.getEnchantmentGlintOverride()).isFalse();
    assertThat(meta.isUnbreakable()).isTrue();
    assertThat(((Damageable) meta).getDamage()).isEqualTo(7);
    assertThat(meta.getCustomModelDataComponent().getFloats()).containsExactly(12f);
  }

  @Test
  void deserialize_rejectsLegacyMaterialData() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ItemSerializer.deserialize(yaml("material: WOOL:11")))
        .withMessageContaining("WOOL:11");
  }

  @Test
  void deserialize_appliesTransformerThenColorizes() {
    final ItemStack stack =
        ItemSerializer.deserialize(
            yaml(
                """
                material: PAPER
                name: "&a%player%'s note"
                lore:
                - "&7Owner: %player%"
                """),
            str -> str.replace("%player%", "Steve"));

    assertThat(stack.getItemMeta().getDisplayName()).isEqualTo("§aSteve's note");
    assertThat(stack.getItemMeta().getLore()).containsExactly("§7Owner: Steve");
  }

  @Test
  void deserializeLocalized_usesSenderLocaleForPlaceholders(final TestServerMock server) {
    BaseManager.getTranslator()
        .add(new ConfigLocaleReader(yaml("item-name: \"&eTreasure\""), Locale.ENGLISH));
    BaseManager.getTranslator()
        .add(new ConfigLocaleReader(yaml("item-name: \"&eTrésor\""), Locale.FRENCH));
    final TestPlayerMock player = server.addPlayer();
    player.setLocale(Locale.FRENCH);
    final YamlConfiguration section = yaml("material: PAPER\nname: \"#{item-name}\"");

    final ItemStack french = ItemSerializer.deserializeLocalized(section, player);
    final ItemStack byDefault = ItemSerializer.deserializeLocalizedDef(section);

    assertThat(french.getItemMeta().getDisplayName()).isEqualTo("§eTrésor");
    assertThat(byDefault.getItemMeta().getDisplayName()).isEqualTo("§eTreasure");
  }
}
