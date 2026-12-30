package dev.demeng.pluginbase.menu.model;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import dev.demeng.pluginbase.locale.reader.ConfigLocaleReader;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.text.Text;
import java.util.Locale;
import java.util.function.Consumer;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@PluginBaseTest
class MenuButtonTest {

  @Test
  void parse_defaultsMissingSlotToZero() {
    final var config = yaml("material: paper");
    assertThat(MenuButton.parse(config).slot()).isZero();
    assertThat(MenuButton.create(config, null).getSlot()).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"3.9", "'5'", "2147483648", "false"})
  void configuredSlot_rejectsInvalidValuesUnlessOverridden(final String slot) {
    final var button =
        yaml("menu: {button: {slot: " + slot + ", material: paper}}")
            .getConfigurationSection("menu.button");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> MenuButton.parse(button))
        .withMessageStartingWith("menu.button.slot");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> MenuButton.create(button, null))
        .withMessageStartingWith("menu.button.slot");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> MenuButton.createLocalized(button, Locale.ENGLISH, null))
        .withMessageStartingWith("menu.button.slot");
    assertThat(MenuButton.create(4, button, null).getSlot()).isEqualTo(4);
    assertThat(MenuButton.createLocalized(4, button, Locale.ENGLISH, null).getSlot()).isEqualTo(4);
  }

  @ParameterizedTest
  @CsvSource({"-1,-1", "0,0", "5,4"})
  void parse_snapshotsSlotAndItemForIndependentButtons(final int configured, final int slot) {
    final var section = yaml("slot: " + configured + "\nmaterial: paper\nname: '&a%player%'");
    final MenuButton.Template template = MenuButton.parse(section);
    assertThat(MenuButton.create(section, null).getSlot()).isEqualTo(slot);
    assertThat(MenuButton.create(2, section, null).getSlot()).isEqualTo(2);
    section.set("slot", 9);
    section.set("name", "changed");

    final Consumer<InventoryClickEvent> handler = event -> {};
    final MenuButton first = template.build(item -> item.replace("%player%", "R&D"), handler);
    final MenuButton second = template.build(item -> item.replace("%player%", "Bob"), null);
    assertThat(first.getSlot()).isEqualTo(slot);
    assertThat(first.getConsumer()).isSameAs(handler);
    assertThat(second.getConsumer()).isNull();
    assertThat(first.getStack().getItemMeta().getDisplayName()).isEqualTo("§aR&D");
    assertThat(second.getStack().getItemMeta().getDisplayName()).isEqualTo("§aBob");
  }

  @Test
  void build_localizesBeforeLiteralReplacements() {
    BaseManager.getTranslator()
        .add(new ConfigLocaleReader(yaml("title: '&bSalut %player%'"), Locale.FRENCH));
    final var section = yaml("slot: 6\nmaterial: paper\nname: '#{title}'");
    final MenuButton configured =
        MenuButton.createLocalized(
            section, Locale.FRENCH, text -> text.replace("%player%", "Alex"), null);
    final MenuButton rendered =
        MenuButton.parse(section)
            .build(
                item ->
                    item.transform(text -> Text.localizePlaceholders(text, Locale.FRENCH))
                        .replace("%player%", "Alex"),
                null);

    assertThat(configured.getStack().getItemMeta().getDisplayName()).isEqualTo("§bSalut Alex");
    assertThat(rendered.getStack()).isEqualTo(configured.getStack());
    assertThat(rendered.getSlot()).isEqualTo(5);
  }
}
