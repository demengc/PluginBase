package dev.demeng.pluginbase.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import dev.demeng.pluginbase.BaseSettings;
import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.TestServer;
import dev.demeng.pluginbase.locale.LocaleReader;
import dev.demeng.pluginbase.locale.Translator;
import dev.demeng.pluginbase.plugin.BaseManager;
import java.util.Locale;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

class TextMiniMessageTest {

  private static final String PREFIX =
      "<dark_gray>[</dark_gray><#FF5733>Plugin</#FF5733><dark_gray>]</dark_gray> ";

  private MockedStatic<Common> common;
  private BaseSettings previousSettings;
  private boolean prefixOnEachLine;

  @BeforeAll
  static void installServer() {
    TestServer.install();
  }

  @BeforeEach
  void setUp() {
    prefixOnEachLine = true;
    previousSettings = BaseManager.getBaseSettings();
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

    final Translator translator = Translator.create();
    translator.clear();
    final LocaleReader reader = mock(LocaleReader.class);
    when(reader.getLocale()).thenReturn(Locale.ENGLISH);
    when(reader.containsKey("greet")).thenReturn(true);
    when(reader.get("greet")).thenReturn("mini:<green>Hi <name>, you have {0} coins");
    translator.add(reader);
    BaseManager.setTranslator(translator);

    common = mockStatic(Common.class, CALLS_REAL_METHODS);
    common.when(() -> Common.isServerVersionAtLeast(anyInt(), anyInt())).thenReturn(true);
  }

  @AfterEach
  void tearDown() {
    common.close();
    BaseManager.setBaseSettings(previousSettings);
  }

  private static Player player() {
    final Player player = mock(Player.class, withSettings().extraInterfaces(Audience.class));
    when(player.getLocale()).thenReturn("en_us");
    return player;
  }

  private static String sentMini(final Player player) {
    final ArgumentCaptor<Component> captor = ArgumentCaptor.forClass(Component.class);
    verify((Audience) player).sendMessage(captor.capture());
    return Text.miniMessage().serialize(captor.getValue());
  }

  @Test
  void tell_prefixesMiniMessageWithLegacyPrefix() {
    final Player player = player();
    Text.tell(player, "mini:<red>Hello");
    assertThat(sentMini(player)).isEqualTo(PREFIX + "<red>Hello");
  }

  @Test
  void tell_parsesMiniMessageForConsole() {
    final ConsoleCommandSender console =
        mock(ConsoleCommandSender.class, withSettings().extraInterfaces(Audience.class));
    Text.tell(console, "mini:<red>Hello");

    final ArgumentCaptor<Component> captor = ArgumentCaptor.forClass(Component.class);
    verify((Audience) console).sendMessage(captor.capture());
    assertThat(Text.miniMessage().serialize(captor.getValue())).isEqualTo(PREFIX + "<red>Hello");
  }

  @Test
  void tell_prefixesEachLineOfMiniMessage() {
    final Player player = player();
    Text.tell(player, "mini:<red>one\n<blue>two");
    assertThat(sentMini(player)).isEqualTo(PREFIX + "<red>one</red><br>" + PREFIX + "<blue>two");
  }

  @Test
  void tell_prefixesOnlyFirstLineWhenConfigured() {
    prefixOnEachLine = false;
    final Player player = player();
    Text.tell(player, "mini:<red>one\ntwo");
    assertThat(sentMini(player)).isEqualTo(PREFIX + "<red>one\ntwo");
  }

  @Test
  void tellRaw_sendsMiniMessageWithoutPrefix() {
    final Player player = player();
    Text.tellRaw(player, "mini:<red>Hello");
    assertThat(sentMini(player)).isEqualTo("<red>Hello");
  }

  @Test
  void tellRaw_insertsUnparsedPlaceholderAsText() {
    final Player player = player();
    Text.tellRaw(player, "mini:Hi <name>", Placeholder.unparsed("name", "<red>Steve"));
    assertThat(sentMini(player)).isEqualTo("Hi \\<red>Steve");
  }

  @Test
  void tellLocalized_appliesResolverAndArguments() {
    final Player player = player();
    Text.tellLocalized(player, "greet", Placeholder.unparsed("name", "<bold>Steve"), 5);
    assertThat(sentMini(player)).isEqualTo(PREFIX + "<green>Hi \\<bold>Steve, you have 5 coins");
  }
}
