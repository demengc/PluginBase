package dev.demeng.pluginbase.locale;

import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.plugin.BasePlugin;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class FolderResourceBundleTest {

  @Test
  void addResourceBundleFromFolder_readsLocalesFolder(final BasePlugin plugin) throws IOException {
    final Path locales = plugin.getDataFolder().toPath().resolve("locales");
    Files.createDirectories(locales);
    Files.writeString(locales.resolve("fromfolder.properties"), "farewell=Bye");
    Files.writeString(locales.resolve("fromfolder_fr.properties"), "greeting=Bonjour");

    final SimpleTranslator translator = new SimpleTranslator();
    translator.addResourceBundleFromFolder("fromfolder");

    assertThat(translator.get("greeting", Locale.FRENCH)).isEqualTo("Bonjour");
    assertThat(translator.get("farewell", Locale.FRENCH)).isEqualTo("Bye");
  }
}
