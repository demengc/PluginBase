/*
 * MIT License
 *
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

package dev.demeng.pluginbase.plugin;

import dev.demeng.pluginbase.BaseSettings;
import dev.demeng.pluginbase.exceptions.BaseException;
import dev.demeng.pluginbase.locale.Translator;
import java.util.logging.Logger;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * A manager containing all other managers associated with the library, as well as the {@link
 * JavaPlugin} the library is working with.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class BaseManager {

  private static volatile @Nullable JavaPlugin plugin = null;
  private static volatile @Nullable Thread mainThread = null;

  /** The translator used for handling localized messages. */
  @Setter private static volatile @Nullable Translator translator;

  // @NonNull is redundant under @NullMarked but makes Lombok generate runtime null checks.
  /** The settings the library should use. */
  @NonNull @Getter @Setter
  private static volatile BaseSettings baseSettings = new BaseSettings() {};

  /**
   * Gets a never-null instance of the {@link JavaPlugin} the library is currently working with.
   *
   * @return The {@link JavaPlugin} the library is currently working with
   * @throws RuntimeException If the plugin is not set
   */
  public static JavaPlugin getPlugin() {
    final JavaPlugin current = plugin;

    if (current == null) {
      throw new BaseException("Main class is not set");
    }

    return current;
  }

  /**
   * Gets the logger of the plugin the library is currently working with. Unlike {@link
   * #getPlugin()}, this can be used before the plugin is set.
   *
   * @return The plugin's logger, or a generic logger if the plugin is not set
   */
  public static Logger getLogger() {
    final JavaPlugin current = plugin;
    return current != null ? current.getLogger() : Logger.getLogger("PluginBase");
  }

  /**
   * Gets the translator used for handling localized messages.
   *
   * @return The translator
   * @throws BaseException If the translator is not set yet
   */
  public static Translator getTranslator() {
    final Translator current = translator;

    if (current == null) {
      throw new BaseException("Translator is not set");
    }

    return current;
  }

  /**
   * Sets the {@link JavaPlugin} that the library is currently working with.
   *
   * @param newPlugin The new instance of {@link JavaPlugin}.
   */
  public static void setPlugin(@Nullable final JavaPlugin newPlugin) {
    plugin = newPlugin;
  }

  /**
   * Gets the main thread of the server that is using the plugin. The thread is recorded the first
   * time this method is called from it.
   *
   * @return The main thread, or null if this method has not yet been called from the main thread
   */
  public static synchronized @Nullable Thread getMainThread() {

    if (mainThread == null && Bukkit.getServer().isPrimaryThread()) {
      mainThread = Thread.currentThread();
    }

    return mainThread;
  }
}
