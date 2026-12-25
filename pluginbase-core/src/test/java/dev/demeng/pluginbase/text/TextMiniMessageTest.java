package dev.demeng.pluginbase.text;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import dev.demeng.pluginbase.BaseSettings;
import dev.demeng.pluginbase.locale.reader.ConfigLocaleReader;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestPlugin;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockito.ArgumentCaptor;

@PluginBaseTest
class TextMiniMessageTest {

  private static final String PREFIX =
      "<dark_gray>[</dark_gray><#FF5733>Plugin</#FF5733><dark_gray>]</dark_gray> ";

  private boolean prefixOnEachLine = true;
  private TestServerMock server;
  private TestPlayerMock player;

  @BeforeEach
  void setUp(final TestServerMock server) {
    BaseManager.setBaseSettings(
        new BaseSettings() {
          @Override
          public String prefix() {
            return "&8[<#FF5733>Plugin&8]&r ";
          }

          @Override
          public boolean includePrefixOnEachLine() {
            return prefixOnEachLine;
          }
        });
    BaseManager.getTranslator()
        .add(
            new ConfigLocaleReader(
                yaml("greet: \"mini:<green>Hi <name>, you have {0} coins\""), Locale.ENGLISH));
    this.server = server;
    this.player = server.addPlayer();
    player.setLocale(Locale.ENGLISH);
  }

  @Test
  void tell_prefixesMiniMessageWithLegacyPrefix() {
    Text.tell(player, "mini:<red>Hello");

    assertThat(nextMini()).isEqualTo(PREFIX + "<red>Hello");
  }

  @Test
  void tell_parsesMiniMessageForConsole() {
    final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) server.getConsoleSender();
    server.drainConsole();

    Text.tell(console, "mini:<red>Hello");

    assertThat(serialize(console.nextComponentMessage())).isEqualTo(PREFIX + "<red>Hello");
  }

  @Test
  void tell_prefixesEachLineOfMiniMessage() {
    Text.tell(player, "mini:<red>one\n<blue>two");

    assertThat(nextMini()).isEqualTo(PREFIX + "<red>one</red><br>" + PREFIX + "<blue>two");
  }

  @Test
  void tell_prefixesOnlyFirstLineWhenConfigured() {
    prefixOnEachLine = false;

    Text.tell(player, "mini:<red>one\ntwo");

    assertThat(nextMini()).isEqualTo(PREFIX + "<red>one\ntwo");
  }

  @Test
  void tellRaw_sendsMiniMessageWithoutPrefix() {
    Text.tellRaw(player, "mini:<red>Hello");

    assertThat(nextMini()).isEqualTo("<red>Hello");
  }

  @Test
  void tellRaw_insertsUnparsedPlaceholderAsText() {
    Text.tellRaw(player, "mini:Hi <name>", Placeholder.unparsed("name", "<red>Steve"));

    assertThat(nextMini()).isEqualTo("Hi \\<red>Steve");
  }

  @Test
  void tellLocalized_appliesResolverAndArguments() {
    Text.tellLocalized(player, "greet", Placeholder.unparsed("name", "<bold>Steve"), 5);

    assertThat(nextMini()).isEqualTo(PREFIX + "<green>Hi \\<bold>Steve, you have 5 coins");
  }

  @Test
  void broadcast_parsesMiniMessageForPermittedPlayers(final TestPlugin plugin) {
    final TestPlayerMock staff = server.addPlayer();
    staff.addAttachment(plugin, "pb.staff", true);
    // Servers grant this to everyone by default, but MockBukkit does not.
    staff.addAttachment(plugin, Server.BROADCAST_CHANNEL_USERS, true);
    player.addAttachment(plugin, Server.BROADCAST_CHANNEL_USERS, true);

    Text.broadcast("pb.staff", "mini:<red>Staff");
    Text.broadcastRaw(null, "mini:<red>Everyone");

    assertThat(serialize(staff.nextComponentMessage())).isEqualTo(PREFIX + "<red>Staff");
    assertThat(serialize(staff.nextComponentMessage())).isEqualTo("<red>Everyone");
    assertThat(nextMini()).isEqualTo("<red>Everyone");
    assertThat(player.nextComponentMessage()).isNull();
  }

  @Test
  void sendTitle_parsesMiniMessageForEitherLine() {
    final Player viewer = mock(Player.class);

    Text.sendTitle(viewer, "&6Level up", "mini:<bold>5</bold>", 5, 30, 15);
    Text.sendTitle(viewer, "mini:<red>Ouch", null, 5, 30, 15);

    final ArgumentCaptor<Title> titles = ArgumentCaptor.forClass(Title.class);
    verify(viewer, times(2)).showTitle(titles.capture());
    assertThat(titles.getAllValues())
        .containsExactly(
            Title.title(
                Component.text("Level up", NamedTextColor.GOLD),
                Component.text("5", Style.style(TextDecoration.BOLD)),
                5,
                30,
                15),
            Title.title(Component.text("Ouch", NamedTextColor.RED), Component.empty(), 5, 30, 15));
  }

  @Test
  void sendActionBar_appliesResolversToMiniMessage() {
    Text.sendActionBar(player, "mini:<green>Hi");
    Text.sendActionBar(player, "mini:Hi <name>", Placeholder.unparsed("name", "<red>Steve"));

    assertThat(serialize(player.nextActionBar())).isEqualTo("<green>Hi");
    assertThat(serialize(player.nextActionBar())).isEqualTo("Hi \\<red>Steve");
  }

  private String nextMini() {
    return serialize(player.nextComponentMessage());
  }

  private static String serialize(final Component component) {
    assertThat(component).as("message sent").isNotNull();
    return Text.miniMessage().serialize(component);
  }
}
