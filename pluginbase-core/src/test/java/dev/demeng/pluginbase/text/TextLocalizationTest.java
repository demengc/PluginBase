package dev.demeng.pluginbase.text;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.BaseSettings;
import dev.demeng.pluginbase.locale.Locales;
import dev.demeng.pluginbase.locale.reader.ConfigLocaleReader;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.text.NumberFormat;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class TextLocalizationTest {

  @BeforeEach
  void setUp() {
    BaseManager.getTranslator()
        .add(
            new ConfigLocaleReader(
                yaml(
                    """
                    welcome: "Welcome, {0}!"
                    quoted: "It''s {0}''s turn, use '{name}'"
                    price: "Costs $5 \\\\o/"
                    balance: "Balance: {0,number}"
                    english-only: "Only English"
                    """),
                Locale.ENGLISH));
    BaseManager.getTranslator()
        .add(new ConfigLocaleReader(yaml("welcome: \"Bienvenue, {0} !\""), Locale.FRENCH));
  }

  @Test
  void localizedDef_substitutesArguments() {
    assertThat(Text.localizedDef("welcome", "Steve")).isEqualTo("Welcome, Steve!");
  }

  @Test
  void localized_usesPlayerLocaleAndFallsBackToDefault(final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer("Pierre");
    player.setLocale(Locale.FRENCH);

    assertThat(Text.localized("welcome", player, "Pierre")).isEqualTo("Bienvenue, Pierre !");
    assertThat(Text.localized("english-only", player)).isEqualTo("Only English");
  }

  @Test
  void localized_usesRegionOfPlayerLocaleBeforeItsParent(final TestServerMock server) {
    BaseManager.getTranslator()
        .add(
            new ConfigLocaleReader(
                yaml("welcome: \"Bienvenue chez nous, {0} !\""), Locale.CANADA_FRENCH));
    final TestPlayerMock player = server.addPlayer("Pierre");

    player.setLocale(Locale.CANADA_FRENCH);
    assertThat(Text.localized("welcome", player, "Pierre"))
        .isEqualTo("Bienvenue chez nous, Pierre !");
    player.setLocale(Locale.FRANCE);
    assertThat(Text.localized("welcome", player, "Pierre")).isEqualTo("Bienvenue, Pierre !");
  }

  @Test
  void localized_usesBokmaalForNorwegianClients(final TestServerMock server) {
    BaseManager.getTranslator()
        .add(
            new ConfigLocaleReader(
                yaml("welcome: \"Velkommen, {0}!\""), Locales.NORWEGIAN_BOKMAAL));
    final TestPlayerMock player = server.addPlayer("Kari");
    player.setLocale(Locale.of("no", "NO"));

    assertThat(Text.localized("welcome", player, "Kari")).isEqualTo("Velkommen, Kari!");
  }

  @Test
  void localized_formatsArgumentsForRequestedLocale() {
    assertThat(Text.localized("balance", Locale.ENGLISH, 1234.5)).isEqualTo("Balance: 1,234.5");
    assertThat(Text.localized("balance", Locale.FRENCH, 1234.5))
        .isEqualTo("Balance: " + NumberFormat.getInstance(Locale.FRENCH).format(1234.5))
        .doesNotContain("1,234.5");
  }

  @Test
  void localizedOrDefault_usesDefaultOnlyWhenKeyIsMissingAndFormatsEither() {
    assertThat(Text.localizedOrDefault(null, "welcome", "Fallback, {0}", "Steve"))
        .isEqualTo("Welcome, Steve!");
    assertThat(Text.localizedOrDefault(null, "missing", "Fallback, {0}", "Steve"))
        .isEqualTo("Fallback, Steve");
    assertThat(Text.localizedOrDefault(null, null, "It''s {0}", "Steve")).isEqualTo("It's Steve");
  }

  @Test
  void tellLocalized_formatsTranslationOnceAndOnlyTellLocalizedAddsPrefix(
      final TestServerMock server) {
    BaseManager.setBaseSettings(
        new BaseSettings() {
          @Override
          public String prefix() {
            return "[PB] ";
          }
        });
    final TestPlayerMock player = server.addPlayer();

    Text.tellLocalized(player, "quoted", "Steve");
    Text.tellLocalizedRaw(player, "quoted", "Steve");

    assertThat(player.nextPlainMessage()).isEqualTo("[PB] It's Steve's turn, use {name}");
    assertThat(player.nextPlainMessage()).isEqualTo("It's Steve's turn, use {name}");
  }

  @Test
  void localizePlaceholders_insertsTranslationLiterally() {
    assertThat(Text.localizePlaceholders("Shop: #{price}", Locale.ENGLISH))
        .isEqualTo("Shop: Costs $5 \\o/");
  }
}
