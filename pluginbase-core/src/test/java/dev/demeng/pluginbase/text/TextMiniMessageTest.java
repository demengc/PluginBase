package dev.demeng.pluginbase.text;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.BaseSettings;
import dev.demeng.pluginbase.locale.reader.ConfigLocaleReader;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;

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

  private String nextMini() {
    return serialize(player.nextComponentMessage());
  }

  private static String serialize(final Component component) {
    assertThat(component).as("message sent").isNotNull();
    return Text.miniMessage().serialize(component);
  }
}
