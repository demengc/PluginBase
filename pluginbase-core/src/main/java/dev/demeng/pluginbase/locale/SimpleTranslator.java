/*
 * MIT License
 *
 * Copyright (c) 2021 Revxrsal
 * Copyright (c) 2026 Demeng Chen
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package dev.demeng.pluginbase.locale;

import dev.demeng.pluginbase.exceptions.BaseException;
import dev.demeng.pluginbase.plugin.BaseManager;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jspecify.annotations.Nullable;

final class SimpleTranslator implements Translator {

  private static final String DEFAULT_RESOURCE_BUNDLE = "pluginbase";
  private static final List<LocaleReader> EMPTY_LIST = Collections.emptyList();
  private static final Logger LOGGER = Logger.getLogger(SimpleTranslator.class.getName());

  private static final ResourceBundle.Control PROPERTIES =
      ResourceBundle.Control.getControl(ResourceBundle.Control.FORMAT_PROPERTIES);

  private final ConcurrentHashMap<Locale, List<LocaleReader>> registeredBundles =
      new ConcurrentHashMap<>();
  private volatile Locale locale = Locale.ENGLISH;

  SimpleTranslator() {
    loadDefault();
  }

  public void loadDefault() {
    loadBundles(getClass().getClassLoader(), DEFAULT_RESOURCE_BUNDLE, Locales.getLocales());
  }

  @Override
  public void addResourceBundleFromFolder(final String resourceBundle) {

    final File folder =
        BaseManager.getPlugin().getDataFolder().toPath().resolve("locales").toFile();

    if (!folder.exists()) {
      return;
    }

    try (final URLClassLoader loader = new URLClassLoader(new URL[] {folder.toURI().toURL()})) {
      addResourceBundle(loader, resourceBundle);
    } catch (final IOException ex) {
      throw new BaseException(
          "Could not load resource bundle from filesystem: " + resourceBundle, ex);
    }
  }

  @Override
  public boolean containsKey(final String key) {
    return containsKey(key, locale);
  }

  @Override
  public boolean containsKey(final String key, final Locale locale) {
    return findReader(key, locale) != null;
  }

  @Override
  public String get(final String key) {
    return get(key, locale);
  }

  @Override
  public String get(final String key, final Locale locale) {
    final LocaleReader reader = findReader(key, locale);
    if (reader != null) {
      return reader.get(key);
    }
    LOGGER.fine(() ->
        "Translation key not found: \""
            + key
            + "\" (requested: "
            + locale
            + ", default: "
            + this.locale
            + ")");
    return key;
  }

  @Override
  public String[] getArray(final String key) {
    return getArray(key, locale);
  }

  @Override
  public String[] getArray(final String key, final Locale locale) {
    final LocaleReader reader = findReader(key, locale);
    if (reader != null) {
      return reader.getArray(key);
    }
    LOGGER.fine(() ->
        "Translation array key not found: \""
            + key
            + "\" (requested: "
            + locale
            + ", default: "
            + this.locale
            + ")");
    return new String[] {key};
  }

  private @Nullable LocaleReader findReader(final String key, final Locale requested) {
    final Locale fallback = this.locale;
    final LocaleReader exact = findExactReader(key, requested);
    if (exact != null) {
      return exact;
    }

    final var candidates = new LinkedHashSet<>(withParents(requested));
    if (!requested.equals(fallback)) {
      candidates.add(fallback);
      candidates.addAll(withParents(fallback));
    }
    // Both parent lists include root. Try it last unless it was already requested explicitly.
    candidates.addLast(Locale.ROOT);
    candidates.remove(requested);
    for (final Locale candidate : candidates) {
      final LocaleReader reader = findExactReader(key, candidate);
      if (reader != null) {
        return reader;
      }
    }
    return null;
  }

  private @Nullable LocaleReader findExactReader(final String key, final Locale locale) {
    for (final LocaleReader reader : registeredBundles.getOrDefault(locale, EMPTY_LIST)) {
      if (reader.containsKey(key)) {
        return reader;
      }
    }
    return null;
  }

  @Override
  public void add(final LocaleReader reader) {
    registeredBundles
        .computeIfAbsent(reader.getLocale(), v -> new CopyOnWriteArrayList<>())
        .add(0, reader);
  }

  @Override
  public Locale getLocale() {
    return locale;
  }

  @Override
  public void setLocale(final Locale locale) {
    this.locale = locale;
  }

  @Override
  public void addResourceBundle(
      final ClassLoader loader, final String resourceBundle, final Locale... locales) {
    if (!loadBundles(loader, resourceBundle, List.of(locales)) && locales.length > 0) {
      LOGGER.warning(() ->
          "No resource bundles found for \""
              + resourceBundle
              + "\" across "
              + locales.length
              + " locale(s)");
    }
  }

  @Override
  public void addResourceBundle(final ClassLoader loader, final String resourceBundle) {
    if (!loadBundles(loader, resourceBundle, Locales.getLocales())) {
      LOGGER.warning(() -> "No resource bundles found for \"" + resourceBundle + "\"");
    }
  }

  @Override
  public void clear() {
    registeredBundles.clear();
  }

  @Override
  public void add(final ResourceBundle resourceBundle) {
    add(LocaleReader.wrap(resourceBundle));
  }

  /**
   * Adds the bundles of each locale and its parents, once per bundle. A bundle that cannot be read
   * is logged and skipped.
   *
   * @return Whether at least one bundle was found
   */
  private boolean loadBundles(
      final ClassLoader loader, final String resourceBundle, final Iterable<Locale> locales) {
    final Set<Locale> candidates = new LinkedHashSet<>();
    for (final Locale l : locales) {
      candidates.addAll(withParents(l));
    }

    boolean found = false;
    for (final Locale candidate : candidates) {
      try {
        // ResourceBundle.getBundle shares its cache with the plugin's own calls, and adds the keys
        // of the parents, which would hide the default locale behind the root bundle. Without the
        // reload flag, a file that cannot be opened looks like a missing one.
        final ResourceBundle bundle =
            PROPERTIES.newBundle(
                resourceBundle,
                candidate,
                ResourceBundle.Control.FORMAT_PROPERTIES.getFirst(),
                loader,
                true);
        if (bundle != null) {
          add(new ResourceBundleLocaleReader(bundle, candidate));
          found = true;
        }
      } catch (final IOException | ReflectiveOperationException | IllegalArgumentException ex) {
        LOGGER.log(
            Level.WARNING,
            ex,
            () ->
                "Could not read resource bundle \""
                    + PROPERTIES.toBundleName(resourceBundle, candidate)
                    + "\"");
      }
    }
    return found;
  }

  /** Lists the locale followed by its parents, such as fr_CA, fr and the root. */
  private static List<Locale> withParents(final Locale locale) {
    return PROPERTIES.getCandidateLocales("", locale);
  }
}
