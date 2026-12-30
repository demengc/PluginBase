package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestPlugin;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@PluginBaseTest
class CommonTest {

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "7|7",
        "1,3,5|1,3,5",
        "2-5|2,3,4,5",
        "1-2,8,10-11|1,2,8,10,11",
        " 1 - 2,  8 , 10-11 |1,2,8,10,11"
      })
  void forEachInt_expandsListsAndRanges(final String input, final String expected) {
    final List<String> values = new ArrayList<>();

    Common.forEachInt(input, value -> values.add(String.valueOf(value)));

    assertThat(String.join(",", values)).isEqualTo(expected);
  }

  @Test
  void forEachInt_stopsAtIntegerMaxValue() {
    final List<Integer> values = new ArrayList<>();

    Common.forEachInt((Integer.MAX_VALUE - 1) + "-" + Integer.MAX_VALUE, values::add);

    assertThat(values).containsExactly(Integer.MAX_VALUE - 1, Integer.MAX_VALUE);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"a", "1-b", "1-2-3", "1,2,", "1,,2", "1-5-", "5-1", "1, 4 - 2", "1 2", ""})
  void forEachInt_rejectsInvalidSequences(final String input) {
    assertThatThrownBy(() -> Common.forEachInt(input, value -> {}))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void hasPermission_treatsBlankAndNoneAsAllowed(final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer();

    assertThat(Common.hasPermission(player, null)).isTrue();
    assertThat(Common.hasPermission(player, "")).isTrue();
    assertThat(Common.hasPermission(player, "NONE")).isTrue();
    assertThat(Common.hasPermission(player, "pb.admin")).isFalse();
  }

  @Test
  void error_reportsToConsoleAndPlayersAndCanDisablePlugin(
      final TestServerMock server, final TestPlugin plugin) {
    final TestPlayerMock player = server.addPlayer();
    server.drainConsole();

    Common.error(null, "Database is down", true, player);

    assertThat(server.drainConsole())
        .contains("An internal error has occurred in TestPlugin.", "Description: Database is down");
    assertThat(player.nextPlainMessage())
        .isEqualTo(
            "An internal error has occurred in TestPlugin. Check the console for more information.");
    assertThat(plugin.isEnabled()).isFalse();
  }

  @Test
  void error_logsThrowableThroughPluginLogger(final TestPlugin plugin) {
    final List<LogRecord> records = captureLogs(plugin.getLogger());
    final Exception cause = new IllegalStateException("No connection");

    Common.error(cause, "Database is down", false);

    assertThat(records)
        .singleElement()
        .satisfies(record -> {
          assertThat(record.getMessage()).contains("Database is down");
          assertThat(record.getThrown()).isSameAs(cause);
        });
  }

  @Test
  void error_withoutPlugin_stillReports(final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer();
    final TestPlugin plugin = (TestPlugin) BaseManager.getPlugin();
    final Logger logger = Logger.getLogger("PluginBase");
    final List<LogRecord> records = captureLogs(logger);
    final Exception cause = new IllegalStateException("No connection");
    server.drainConsole();
    BaseManager.setPlugin(null);

    try {
      Common.error(cause, "Database is down", true, player);
    } finally {
      BaseManager.setPlugin(plugin);
    }

    assertThat(records).extracting(LogRecord::getThrown).containsExactly(cause);
    assertThat(server.drainConsole()).contains("Description: Database is down");
    assertThat(player.nextPlainMessage()).startsWith("An internal error has occurred");
  }

  private static List<LogRecord> captureLogs(final Logger logger) {
    final List<LogRecord> records = new ArrayList<>();
    logger.addHandler(
        new Handler() {
          @Override
          public void publish(final LogRecord record) {
            records.add(record);
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        });
    return records;
  }

  @Test
  void applyOperator_transformsNameAndLoreOfCopy() {
    final ItemStack original =
        ItemBuilder.create(Material.PAPER).name("&aHi %name%").lore("&7From %name%").get();

    final ItemStack replaced =
        Common.applyOperator(original, str -> str.replace("%name%", "Steve"));

    assertThat(replaced.getItemMeta().getDisplayName()).isEqualTo("§aHi Steve");
    assertThat(replaced.getItemMeta().getLore()).containsExactly("§7From Steve");
    assertThat(original.getItemMeta().getDisplayName()).isEqualTo("§aHi %name%");
  }

  @Test
  void applyOperator_leavesTextWithoutPlaceholdersUntouched() {
    final ItemStack original =
        ItemBuilder.create(Material.PAPER)
            .meta(meta -> {
              meta.setItemName("%name%'s note");
              meta.setLore(List.of("Salt &6 pepper", "By %name%"));
            })
            .get();

    final ItemMeta replaced =
        Common.applyOperator(original, str -> str.replace("%name%", "&aSteve")).getItemMeta();

    assertThat(replaced.hasDisplayName()).isFalse();
    assertThat(replaced.getItemName()).isEqualTo("§aSteve's note");
    assertThat(replaced.getLore()).containsExactly("Salt &6 pepper", "By §aSteve");
  }

  @Test
  void applyOperator_keepsComponentsThatLegacyTextCannotRepresent() {
    final Component name = Component.translatable("item.minecraft.paper");
    final ItemStack original =
        ItemBuilder.create(Material.PAPER).meta(meta -> meta.displayName(name)).get();

    final ItemStack replaced = Common.applyOperator(original, str -> str.replace("%a%", "b"));

    assertThat(replaced.getItemMeta().displayName()).isEqualTo(name);
  }

  @Test
  void applyOperator_changedLoreLineKeepsComponentsOfOtherLines() {
    final Component rich = Component.text("Rich").font(Key.key("demo", "font"));
    final ItemStack original =
        ItemBuilder.create(Material.PAPER)
            .meta(meta -> meta.lore(List.of(rich, Component.text("By %name%"))))
            .get();

    final ItemMeta replaced =
        Common.applyOperator(original, str -> str.replace("%name%", "&aSteve")).getItemMeta();

    assertThat(replaced.lore().getFirst()).isEqualTo(rich);
    assertThat(replaced.getLore()).last().isEqualTo("By §aSteve");
  }
}
