package dev.demeng.pluginbase.locale;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.demeng.pluginbase.locale.reader.ConfigLocaleReader;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SimpleTranslatorTest {

  private final SimpleTranslator translator = new SimpleTranslator();

  @Test
  void get_missingKey_returnsKey() {
    assertThat(translator.get("missing.key")).isEqualTo("missing.key");
    assertThat(translator.getArray("missing.lore")).containsExactly("missing.lore");
  }

  @Test
  void get_prefersRequestedLocaleAndFallsBackToDefault() {
    translator.add(reader(Locale.ENGLISH, "greeting: Hello\nfarewell: Bye"));
    translator.add(reader(Locale.FRENCH, "greeting: Bonjour"));

    assertThat(translator.get("greeting", Locale.FRENCH)).isEqualTo("Bonjour");
    assertThat(translator.get("farewell", Locale.FRENCH)).isEqualTo("Bye");
    assertThat(translator.get("greeting", Locale.GERMAN)).isEqualTo("Hello");
  }

  @Test
  void get_laterAddedReaderTakesPriority() {
    translator.add(reader(Locale.ENGLISH, "greeting: Hello"));
    translator.add(reader(Locale.ENGLISH, "greeting: Hi"));

    assertThat(translator.get("greeting")).isEqualTo("Hi");
  }

  @Test
  void getArray_readsListsAndFallsBackToDefault() {
    translator.add(reader(Locale.ENGLISH, "lore:\n- Line 1\n- Line 2"));

    assertThat(translator.getArray("lore", Locale.FRENCH)).containsExactly("Line 1", "Line 2");
  }

  @Test
  void get_fallsBackToDefaultLocaleBeforeRoot() {
    translator.add(reader(Locale.ROOT, "greeting: Root\nfarewell: Bye"));
    translator.add(reader(Locale.ENGLISH, "greeting: Hello"));

    assertThat(translator.get("greeting", Locale.FRENCH)).isEqualTo("Hello");
    assertThat(translator.get("farewell", Locale.FRENCH)).isEqualTo("Bye");
  }

  @Test
  void addResourceBundle_fallsBackToRootBundle(@TempDir final Path dir) throws IOException {
    Files.writeString(dir.resolve("rootonly.properties"), "greeting=Hello");

    try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
      translator.addResourceBundle(loader, "rootonly");
    }

    assertThat(translator.get("greeting", Locale.GERMAN)).isEqualTo("Hello");
  }

  @Test
  void addResourceBundle_missingCountryFallsBackToLanguage(@TempDir final Path dir)
      throws IOException {
    Files.writeString(dir.resolve("langonly_en.properties"), "greeting=Hello \u00e9");

    try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
      translator.addResourceBundle(loader, "langonly", Locale.US);
    }

    assertThat(translator.get("greeting", Locale.US)).isEqualTo("Hello \u00e9");
  }

  @Test
  void get_missingCountryUsesLanguageBeforeDefault() {
    translator.add(reader(Locale.ENGLISH, "greeting: Hello\nfarewell: Bye"));
    translator.add(reader(Locale.FRENCH, "greeting: Bonjour"));
    translator.add(reader(Locale.CHINESE, "greeting: Ni hao"));

    assertThat(translator.get("greeting", Locale.CANADA_FRENCH)).isEqualTo("Bonjour");
    assertThat(translator.get("greeting", Locale.SIMPLIFIED_CHINESE)).isEqualTo("Ni hao");
    assertThat(translator.get("farewell", Locale.CANADA_FRENCH)).isEqualTo("Bye");
  }

  @Test
  void addResourceBundle_usesDefaultLocaleBeforeRootBundle(@TempDir final Path dir)
      throws IOException {
    Files.writeString(dir.resolve("order.properties"), "greeting=Root\nfarewell=Root");
    Files.writeString(dir.resolve("order_en.properties"), "greeting=Hello\nfarewell=Bye");
    Files.writeString(dir.resolve("order_fr.properties"), "greeting=Bonjour");

    try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
      translator.addResourceBundle(loader, "order");
    }

    assertThat(translator.get("greeting", Locale.CANADA_FRENCH)).isEqualTo("Bonjour");
    assertThat(translator.get("farewell", Locale.CANADA_FRENCH)).isEqualTo("Bye");
    assertThat(translator.get("farewell", Locale.ROOT)).isEqualTo("Root");
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void addResourceBundle_isIndependentOfTheJavaBundleCache(
      final boolean javaFirst, @TempDir final Path dir) throws IOException {
    Files.writeString(dir.resolve("cached.properties"), "greeting=Root\nfarewell=Root");
    Files.writeString(dir.resolve("cached_en.properties"), "farewell=Bye");
    Files.writeString(dir.resolve("cached_fr.properties"), "greeting=Bonjour");

    try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
      if (javaFirst) {
        ResourceBundle.getBundle("cached", Locale.FRENCH, loader);
      }
      translator.addResourceBundle(loader, "cached");

      assertThat(translator.get("farewell", Locale.FRENCH)).isEqualTo("Bye");
      assertThat(ResourceBundle.getBundle("cached", Locale.FRENCH, loader).getString("farewell"))
          .isEqualTo("Root");
    }
  }

  @Test
  void addResourceBundle_skipsMalformedFileWithWarning(@TempDir final Path dir) throws IOException {
    Files.writeString(dir.resolve("damaged_fr.properties"), "greeting=\\u12");

    assertSkippedWithWarning(dir);
  }

  @Test
  void addResourceBundle_skipsUnreadableFileWithWarning(@TempDir final Path dir)
      throws IOException {
    final Path file = Files.writeString(dir.resolve("damaged_fr.properties"), "greeting=Bonjour");
    assumeTrue(file.toFile().setReadable(false) && !Files.isReadable(file));

    assertSkippedWithWarning(dir);
  }

  private void assertSkippedWithWarning(final Path dir) throws IOException {
    Files.writeString(dir.resolve("damaged_en.properties"), "greeting=Hello");
    final List<LogRecord> records = new ArrayList<>();
    final Handler handler =
        new Handler() {
          @Override
          public void publish(final LogRecord record) {
            records.add(record);
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    final Logger logger = Logger.getLogger(SimpleTranslator.class.getName());
    logger.addHandler(handler);

    try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
      translator.addResourceBundle(loader, "damaged", Locale.FRENCH, Locale.ENGLISH);
    } finally {
      logger.removeHandler(handler);
    }

    assertThat(translator.get("greeting", Locale.FRENCH)).isEqualTo("Hello");
    assertThat(records)
        .singleElement()
        .satisfies(record -> {
          assertThat(record.getLevel()).isEqualTo(Level.WARNING);
          assertThat(record.getMessage()).contains("damaged_fr");
          assertThat(record.getThrown()).isNotNull();
        });
  }

  @Test
  void getArray_wrapsPlainStringOfPropertiesFile(@TempDir final Path dir) throws IOException {
    Files.writeString(dir.resolve("array_en.properties"), "lore=Line 1\\nLine 2");

    try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
      translator.addResourceBundle(loader, "array", Locale.ENGLISH);
    }

    assertThat(translator.getArray("lore")).containsExactly("Line 1\nLine 2");
  }

  @Test
  void getArray_readsStringArrayOfResourceBundle() {
    translator.add(
        new ListResourceBundle() {
          @Override
          protected Object[][] getContents() {
            return new Object[][] {{"lore", new String[] {"Line 1", "Line 2"}}};
          }

          @Override
          public Locale getLocale() {
            return Locale.ENGLISH;
          }
        });

    final String[] lines = translator.getArray("lore");
    assertThat(lines).containsExactly("Line 1", "Line 2");
    lines[0] = "Edited";
    assertThat(translator.getArray("lore")).containsExactly("Line 1", "Line 2");
  }

  @Test
  void add_bundleWithoutALocale_isUsedAsRootFallback() {
    translator.add(
        new ListResourceBundle() {
          @Override
          protected Object[][] getContents() {
            return new Object[][] {{"greeting", "Fallback"}, {"farewell", "Bye"}};
          }
        });
    translator.add(reader(Locale.ENGLISH, "greeting: Hello"));

    assertThat(translator.get("greeting", Locale.FRENCH)).isEqualTo("Hello");
    assertThat(translator.get("farewell", Locale.FRENCH)).isEqualTo("Bye");
  }

  @Test
  void addResourceBundle_missingLocaleDoesNotUseJvmLocale(@TempDir final Path dir)
      throws IOException {
    Files.writeString(dir.resolve("jvmlocale_de.properties"), "greeting=Hallo");
    final Locale original = Locale.getDefault();
    Locale.setDefault(Locale.GERMAN);

    try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
      translator.addResourceBundle(loader, "jvmlocale", Locale.FRENCH);
    } finally {
      Locale.setDefault(original);
    }

    assertThat(translator.containsKey("greeting", Locale.GERMAN)).isFalse();
  }

  @Test
  void containsKey_followsSameFallbackAsGet() {
    translator.add(reader(Locale.FRENCH, "bonjour: Bonjour"));
    translator.add(reader(Locale.ENGLISH, "greeting: Hello"));
    translator.add(reader(Locale.ROOT, "farewell: Bye"));

    assertThat(translator.containsKey("bonjour", Locale.FRENCH)).isTrue();
    assertThat(translator.containsKey("bonjour", Locale.GERMAN)).isFalse();
    assertThat(translator.containsKey("greeting", Locale.GERMAN)).isTrue();
    assertThat(translator.containsKey("farewell")).isTrue();
  }

  @Test
  void setLocale_changesDefaultLookupLocale() {
    translator.add(reader(Locale.FRENCH, "greeting: Bonjour"));
    assertThat(translator.get("greeting")).isEqualTo("greeting");

    translator.setLocale(Locale.FRENCH);

    assertThat(translator.get("greeting")).isEqualTo("Bonjour");
  }

  @Test
  void clear_removesAllReaders() {
    translator.add(reader(Locale.ENGLISH, "greeting: Hello"));

    translator.clear();

    assertThat(translator.get("greeting")).isEqualTo("greeting");
  }

  @Test
  void concurrentAddAndGet_doesNotThrow() throws Exception {
    final int threadCount = 20;
    final CyclicBarrier barrier = new CyclicBarrier(threadCount);
    final ExecutorService executor = Executors.newFixedThreadPool(threadCount);
    final List<Future<?>> futures = new ArrayList<>();

    for (int i = 0; i < threadCount; i++) {
      final int index = i;
      futures.add(
          executor.submit(() -> {
            barrier.await(5, TimeUnit.SECONDS);
            if (index % 2 == 0) {
              translator.add(reader(Locale.of("lang" + index), "key" + index + ": value" + index));
            } else {
              translator.get("key" + index);
              translator.get("key" + index, Locale.ENGLISH);
              translator.containsKey("key" + index);
            }
            return null;
          }));
    }

    for (final Future<?> future : futures) {
      future.get(10, TimeUnit.SECONDS);
    }

    executor.shutdown();
    assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
  }

  private static LocaleReader reader(final Locale locale, final String yaml) {
    return new ConfigLocaleReader(yaml(yaml), locale);
  }
}
