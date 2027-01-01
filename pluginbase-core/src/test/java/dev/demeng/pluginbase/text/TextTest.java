package dev.demeng.pluginbase.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.BaseSettings;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestPlugin;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@PluginBaseTest
class TextTest {

  @ParameterizedTest
  @CsvSource({
    "&cHi, §cHi",
    "<#123abc>A<#ABC321>B, §x§1§2§3§a§b§cA§x§A§B§C§3§2§1B",
    "<#ff0000>Red, §x§f§f§0§0§0§0Red",
    "&l<#00FF00>Bold &rplain, §l§x§0§0§F§F§0§0Bold §rplain",
  })
  void colorize_translatesLegacyAndHexCodes(final String input, final String expected) {
    assertThat(Text.colorize(input)).isEqualTo(expected);
  }

  @Test
  void wrapLegacy_preservesHexAndFormattingUntilReset() {
    final String style = "§x§3§b§8§2§f§6§l";
    assertThat(Text.wrapLegacy(List.of("Hi " + style + "word more §rplain text"), 5))
        .containsExactly("Hi", style + "word", style + "more", style + "§rplain", "§rtext");
  }

  @Test
  void wrapLegacy_carriesRepeatedStylesOnlyOnce() {
    final String line = "§l§o" + "§Lword ".repeat(1_000) + "end";
    assertThat(Text.wrapLegacy(List.of(line), 4)).hasSize(1_001).endsWith("§l§oend");
  }

  @Test
  void wrapLegacy_hexAndLegacyColorsClearEarlierStyles() {
    final String hex = "§x§F§0§a§1§B§2";
    assertThat(Text.wrapLegacy(List.of("§lA " + hex + "§oB C §dD E"), 1))
        .containsExactly("§lA", "§l" + hex + "§oB", hex + "§oC", hex + "§o§dD", "§dE");
  }

  @Test
  void wrapLegacy_skipsFormattingOnlyRemaindersAndPreservesExplicitBlankLines() {
    assertThat(Text.wrapLegacy(List.of("§6Hello §r\n\nWorld §a§l\n", ""), 5))
        .containsExactly("§6Hello", "", "World", "", "");
  }

  @Test
  void wrapLegacy_countsCodePointsAndKeepsExplicitLineBreaks() {
    assertThat(Text.wrapLegacy(List.of("§eA😀B😀\r\n\n猫\n", "xy "), 2))
        .containsExactly("§eA😀", "§eB😀", "", "猫", "", "xy");
    assertThatThrownBy(() -> Text.wrapLegacy(List.of("text"), 0))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void wrapTooltip_balancesLinesAndKeepsOnesThatFit() {
    final String narrow = "i".repeat(80);
    assertThat(
            Text.wrapTooltip(
                List.of(narrow, "", "§7Manage it in GrantX with the same access and expiry.")))
        .containsExactly(narrow, "", "§7Manage it in GrantX with", "§7the same access and expiry.");
  }

  @Test
  void wrapTooltip_neverExceedsTheClientWidth() {
    for (final String line :
        List.of("W".repeat(200), "§l" + "Wide words ".repeat(18), "漢字".repeat(60))) {
      assertThat(Text.wrapTooltip(List.of(line)))
          .hasSizeGreaterThan(1)
          .allSatisfy(part -> assertThat(Text.pixelWidth(part)).isLessThanOrEqualTo(170));
    }
  }

  @Test
  void pixelWidth_countsBoldButNotFormatting() {
    assertThat(Text.pixelWidth("§x§3§b§8§2§f§6il")).isEqualTo(5);
    assertThat(Text.pixelWidth("§lil§r il")).isEqualTo(16);
    assertThat(Text.pixelWidth("· ›")).isEqualTo(10);
  }

  @Test
  void sendTitle_colorizesTextAndUsesDefaultOrExplicitTimings() {
    final Player player = mock(Player.class);

    Text.sendTitle(player, "&6Hello", null);
    Text.sendTitle(player, null, "&aWelcome", 5, 30, 15);
    Text.clearTitle(player);

    verify(player).sendTitle("§6Hello", "", 10, 20, 10);
    verify(player).sendTitle("", "§aWelcome", 5, 30, 15);
    verify(player).resetTitle();
  }

  @Test
  void colorize_appliesColorScheme() {
    BaseManager.setBaseSettings(
        new BaseSettings() {
          @Override
          public ColorScheme colorScheme() {
            return new ColorScheme("&6", "&e", "&7");
          }
        });

    assertThat(Text.colorize("&pA &sB &tC")).isEqualTo("§6A §eB §7C");
  }

  @Test
  void format_prefixesEveryLineUnlessDisabled() {
    BaseManager.setBaseSettings(prefixSettings(true));
    assertThat(Text.strip(Text.format("one\ntwo"))).isEqualTo("[PB] one\n[PB] two");

    BaseManager.setBaseSettings(prefixSettings(false));
    assertThat(Text.strip(Text.format("one\ntwo"))).isEqualTo("[PB] one\ntwo");
  }

  @Test
  void tell_sendsPrefixedMessageAndSkipsIgnoreAndNull(final TestServerMock server) {
    BaseManager.setBaseSettings(prefixSettings(true));
    final TestPlayerMock player = server.addPlayer();

    Text.tell(player, "&aHello");
    Text.tell(player, "ignore");
    Text.tell(player, null);
    Text.tellRaw(player, "&aRaw");

    assertThat(player.nextPlainMessage()).isEqualTo("[PB] Hello");
    assertThat(player.nextPlainMessage()).isEqualTo("Raw");
    assertThat(player.nextPlainMessage()).isNull();
  }

  @Test
  void broadcast_withPermission_reachesOnlyPermittedPlayers(
      final TestServerMock server, final TestPlugin plugin) {
    final TestPlayerMock staff = server.addPlayer();
    staff.addAttachment(plugin, "pb.staff", true);
    final TestPlayerMock member = server.addPlayer();

    Text.broadcast("pb.staff", "Staff only");
    Text.broadcast(null, "Everyone");

    assertThat(staff.nextPlainMessage()).isEqualTo("Staff only");
    assertThat(staff.nextPlainMessage()).isEqualTo("Everyone");
    assertThat(member.nextPlainMessage()).isEqualTo("Everyone");
    assertThat(member.nextPlainMessage()).isNull();
  }

  @Test
  void console_sendsFormattedMessageToConsole(final TestServerMock server) {
    server.drainConsole();

    Text.console("&eStarted");
    Text.consoleRaw("ignore");

    assertThat(server.drainConsole()).containsExactly("Started");
  }

  @ParameterizedTest
  @CsvSource({
    "MMMMMMMMMM, 31",
    "&lMMMMMMMMMM, 30",
    "&l&nMMMMMMMMMM, 30",
    "&l&cMMMMMMMMMM, 31",
    "<#FF5733>MMMMMMMMMM, 31",
    "<#FF5733>&lMMMMMMMMMM, 30",
    "&l<#FF5733>MMMMMMMMMM, 31",
    "tttttttttt, 34",
    "~~~~~~~~~~, 30",
  })
  void tellCentered_padsByRenderedWidth(
      final String input, final int spaces, final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer();

    Text.tellCentered(player, input);

    assertThat(player.nextPlainMessage()).isEqualTo(" ".repeat(spaces) + Text.strip(input));
  }

  @Test
  void sendActionBar_colorizesWithoutPrefixAndSkipsIgnoreAndNull() {
    BaseManager.setBaseSettings(prefixSettings(true));
    final Player player = mock(Player.class);
    final Player.Spigot spigot = mock(Player.Spigot.class);
    when(player.spigot()).thenReturn(spigot);

    Text.sendActionBar(player, "&aLevel up");
    Text.sendActionBar(player, "ignore");
    Text.sendActionBar(player, null);
    Text.sendActionBar(player, "");

    verify(spigot).sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacy("§aLevel up"));
    verify(spigot).sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacy(""));
    verifyNoMoreInteractions(spigot);
  }

  @ParameterizedTest
  @CsvSource({"DIAMOND_SWORD, _, Diamond Sword", "hello world, ' ', Hello World"})
  void titleCase_capitalizesEachWord(
      final String input, final String delimiter, final String expected) {
    assertThat(Text.titleCase(input, delimiter)).isEqualTo(expected);
  }

  @Test
  void parseMini_handlesNullAndMarkup() {
    assertThat(Text.parseMini(null)).isEqualTo(Component.empty());
    assertThat(Text.legacyParseMini("<red>hello")).isEqualTo("§chello");
  }

  private static BaseSettings prefixSettings(final boolean eachLine) {
    return new BaseSettings() {
      @Override
      public String prefix() {
        return "&8[&bPB&8] ";
      }

      @Override
      public boolean includePrefixOnEachLine() {
        return eachLine;
      }
    };
  }
}
