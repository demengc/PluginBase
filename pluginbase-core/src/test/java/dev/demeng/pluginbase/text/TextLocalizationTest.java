package dev.demeng.pluginbase.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.locale.LocaleReader;
import dev.demeng.pluginbase.locale.Translator;
import dev.demeng.pluginbase.plugin.BaseManager;
import java.text.NumberFormat;
import java.util.Locale;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

class TextLocalizationTest {

  private MockedStatic<Common> common;

  @BeforeEach
  void setUp() {
    Translator translator = Translator.create();
    translator.clear();
    translator.add(
        reader(
            "welcome", "Welcome, {0}!",
            "quoted", "It''s {0}''s turn, use '{name}'",
            "price", "Costs $5 \\o/",
            "balance", "Balance: {0,number}"));
    BaseManager.setTranslator(translator);

    JavaPlugin plugin = mock(JavaPlugin.class);
    when(plugin.getDescription())
        .thenReturn(new PluginDescriptionFile("TestPlugin", "1.0", "test.Main"));
    BaseManager.setPlugin(plugin);

    // Server version detection reflects into NMS, which is unavailable outside a real server.
    common = mockStatic(Common.class, CALLS_REAL_METHODS);
    common.when(() -> Common.isServerVersionAtLeast(anyInt(), anyInt())).thenReturn(false);
  }

  @AfterEach
  void tearDown() {
    common.close();
    BaseManager.setPlugin(null);
  }

  private static LocaleReader reader(String... entries) {
    LocaleReader reader = mock(LocaleReader.class);
    when(reader.getLocale()).thenReturn(Locale.ENGLISH);
    for (int i = 0; i < entries.length; i += 2) {
      when(reader.containsKey(entries[i])).thenReturn(true);
      when(reader.get(entries[i])).thenReturn(entries[i + 1]);
    }
    return reader;
  }

  private static String sentMessage(CommandSender sender) {
    ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
    verify(sender).sendMessage(captor.capture());
    return captor.getValue();
  }

  @Test
  void localizedDef_substitutesArguments() {
    assertThat(Text.localizedDef("welcome", "Steve")).isEqualTo("Welcome, Steve!");
  }

  @Test
  void tellLocalized_formatsTranslationExactlyOnce() {
    String expected = "It's Steve's turn, use {name}";
    assertThat(Text.localized("quoted", (CommandSender) null, "Steve")).isEqualTo(expected);

    CommandSender sender = mock(CommandSender.class);
    Text.tellLocalized(sender, "quoted", "Steve");
    assertThat(sentMessage(sender)).isEqualTo(Text.format(expected));

    CommandSender rawSender = mock(CommandSender.class);
    Text.tellLocalizedRaw(rawSender, "quoted", "Steve");
    assertThat(sentMessage(rawSender)).isEqualTo(Text.colorize(expected));
  }

  @Test
  void localized_formatsArgumentsForRequestedLocale() {
    assertThat(Text.localized("balance", Locale.ENGLISH, 1234.5)).isEqualTo("Balance: 1,234.5");
    assertThat(Text.localized("balance", Locale.FRENCH, 1234.5))
        .isEqualTo("Balance: " + NumberFormat.getInstance(Locale.FRENCH).format(1234.5))
        .doesNotContain("1,234.5");
  }

  @Test
  void localizePlaceholders_insertsTranslationLiterally() {
    assertThat(Text.localizePlaceholders("Shop: #{price}", Locale.ENGLISH))
        .isEqualTo("Shop: Costs $5 \\o/");
  }
}
