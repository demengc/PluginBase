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

package dev.demeng.pluginbase;

import dev.demeng.pluginbase.text.Text;
import java.io.IOException;
import java.io.InputStream;
import java.lang.module.ModuleDescriptor.Version;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.jspecify.annotations.Nullable;

/** Simple utility for checking for resource updates on SpigotMC. */
public class UpdateChecker {

  private static final int TIMEOUT_MILLIS = 10_000;

  @Getter private final int resourceId;
  private final String installedVersion;
  @Getter private final @Nullable String latestVersion;
  @Getter private final UpdateChecker.Result result;

  /**
   * Creates a new update checker instance and caches the latest version from Spigot. Should be
   * called asynchronously, since it blocks while contacting Spigot. The result is {@link
   * Result#ERROR} if Spigot cannot be reached or does not connect or respond within 10 seconds.
   *
   * @param resourceId The resource ID on SpigotMC
   */
  public UpdateChecker(final int resourceId) {
    this(resourceId, Common.getVersion(), Comparison.DIFFERENT);
  }

  /**
   * Checks Spigot against a version captured on the server thread. This constructor blocks and
   * should be called asynchronously. It does not access Bukkit.
   */
  public UpdateChecker(
      final int resourceId, final String installedVersion, final Comparison comparison) {
    this.resourceId = resourceId;
    this.installedVersion = installedVersion;
    this.latestVersion = retrieveVersionFromSpigot();
    this.result = comparison.compare(installedVersion, latestVersion);
  }

  /**
   * Notifies the console or a player about a new update. Calling this method if {@code getResult()}
   * is anything other than {@link UpdateChecker.Result#OUTDATED} will do nothing.
   *
   * @param sender The console or player to notify, defaults to console if null
   */
  public void notifyResult(@Nullable final CommandSender sender) {

    if (getResult() != Result.OUTDATED) {
      return;
    }

    final CommandSender cs = Common.getOrDefault(sender, Bukkit.getConsoleSender());
    final String line = cs instanceof ConsoleCommandSender ? Text.CONSOLE_LINE : Text.CHAT_LINE;

    Text.tellRaw(cs, "&2" + line);
    Text.tellRaw(cs, "&aA new update for " + Common.getName() + " is available!");
    Text.tellRaw(cs, "&aYour version: &f" + installedVersion);
    Text.tellRaw(cs, "&aLatest version: &f" + latestVersion);
    Text.tellRaw(cs, "&aDownload: &fhttps://spigotmc.org/resources/" + resourceId);
    Text.tellRaw(cs, "&2" + line);
  }

  private @Nullable String retrieveVersionFromSpigot() {

    try {
      final URLConnection connection =
          URI.create("https://api.spigotmc.org/legacy/update.php?resource=" + resourceId)
              .toURL()
              .openConnection();
      connection.setConnectTimeout(TIMEOUT_MILLIS);
      connection.setReadTimeout(TIMEOUT_MILLIS);

      try (final InputStream inputStream = connection.getInputStream();
          final Scanner scanner = new Scanner(inputStream, StandardCharsets.UTF_8)) {
        return scanner.hasNext() ? scanner.next() : null;
      }

    } catch (final IOException ex) {
      return null;
    }
  }

  /** Determines which published versions count as updates. */
  public enum Comparison {
    /** Treat any difference in version strings as an update. */
    DIFFERENT,
    /**
     * Require a newer {@link Version Java module version}. Invalid versions yield {@link
     * Result#ERROR}.
     */
    NEWER;

    Result compare(final String installed, final @Nullable String latest) {
      if (latest == null) {
        return Result.ERROR;
      }
      if (this == DIFFERENT) {
        return installed.equals(latest) ? Result.UP_TO_DATE : Result.OUTDATED;
      }
      try {
        return Version.parse(latest).compareTo(Version.parse(installed)) > 0
            ? Result.OUTDATED
            : Result.UP_TO_DATE;
      } catch (final IllegalArgumentException e) {
        return Result.ERROR;
      }
    }
  }

  /** The result of an update check. */
  public enum Result {
    /** No update is available under the selected comparison. */
    UP_TO_DATE,
    /** An update is available under the selected comparison. */
    OUTDATED,
    /** There was an error whilst checking for updates. */
    ERROR
  }
}
