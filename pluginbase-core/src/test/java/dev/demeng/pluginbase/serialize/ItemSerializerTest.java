package dev.demeng.pluginbase.serialize;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;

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
import org.bukkit.inventory.ItemStack;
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
            .get();
    final YamlConfiguration section = new YamlConfiguration();

    ItemSerializer.serialize(original, section);
    final ItemStack copy = ItemSerializer.deserialize(section);

    assertThat(copy.getType()).isEqualTo(Material.DIAMOND_SWORD);
    assertThat(copy.getAmount()).isEqualTo(2);
    assertThat(copy.getItemMeta().getDisplayName()).isEqualTo("§bBlade");
    assertThat(copy.getItemMeta().getLore()).containsExactly("§7Sharp");
    assertThat(copy.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(3);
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
