package dev.demeng.pluginbase.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.text.TextMode;
import java.util.HashMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class PlaceholdersTest {

  @Test
  void of_appliesTheSelectedModeOnlyToItems() {
    final UnaryOperator<String> operator = text -> text.replace("%name%", "&aAlex");
    final Placeholders colored = Placeholders.of(operator);
    final Placeholders literal = Placeholders.of(operator, TextMode.LITERAL);
    final ItemStack item = ItemBuilder.create(Material.PAPER).name("%name%").get();

    assertThat(colored.replace("%name%")).isEqualTo("&aAlex");
    assertThat(colored.replace(item).getItemMeta().getDisplayName()).isEqualTo("§aAlex");
    assertThat(literal.replace(item).getItemMeta().getDisplayName()).isEqualTo("&aAlex");
  }

  @Test
  void literal_snapshotsTokensAndReplacesLongestMatchOnce() {
    final Map<String, String> values = new HashMap<>(Map.of(".*", "$1\\", ".*+", ".*"));
    final Placeholders placeholders = Placeholders.literal(values);
    values.clear();

    assertThat(placeholders.replace(".*+ .* other")).isEqualTo(".* $1\\ other");
    assertThatThrownBy(() -> Placeholders.literal(Map.of("", "oops")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void literal_preservesValuesInBothItemNamesAndLore() {
    final ItemStack original =
        ItemBuilder.create(Material.PAPER)
            .name("&6%name%")
            .itemName("%name%")
            .lore("&7By %name%")
            .get();
    final String value = "&aSteve <#123456> %name%";
    final var replaced =
        Placeholders.literal(Map.of("%name%", value)).replace(original).getItemMeta();

    assertThat(replaced.getDisplayName()).isEqualTo("§6" + value);
    assertThat(replaced.getItemName()).isEqualTo(value);
    assertThat(replaced.getLore()).containsExactly("§7By " + value);
    assertThat(original.getItemMeta().getDisplayName()).isEqualTo("§6%name%");
  }

  @Test
  void replace_keepsFormattingAndUnknownKeysWithoutReinterpretingValues() {
    final Pattern tokens = Pattern.compile("\\{([a-z]+)}");
    assertThat(
            Placeholders.replace(
                "§6{name} {other}", tokens, Map.of("name", "R&D {price} $5\\", "price", "25")))
        .isEqualTo("§6R&D {price} $5\\ {other}");
  }
}
