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
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.jspecify.annotations.Nullable;

/**
 * Checks for a newer release on SpigotMC using {@link Version Java module version ordering}. Either
 * version may have a leading {@code v} but must contain no whitespace or control characters.
 * Construct asynchronously as the request blocks, with connect and read timeouts of 10 seconds
 * each.
 */
public class UpdateChecker {

  private static final int TIMEOUT_MILLIS = 10_000;

  @Getter private final int resourceId;
  private final @Nullable String installedVersion;
  @Getter private final @Nullable String latestVersion;
  @Getter private final UpdateChecker.Result result;

  /** Checks against the version in the plugin description. */
  public UpdateChecker(final int resourceId) {
    this(resourceId, Common.getVersion());
  }

  /** Checks against a version captured on the server thread without accessing Bukkit. */
  public UpdateChecker(final int resourceId, @Nullable final String installedVersion) {
    this.resourceId = resourceId;
    this.installedVersion = installedVersion;
    this.latestVersion = retrieveVersionFromSpigot();
    this.result = compare(installedVersion, latestVersion);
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

      try (final InputStream inputStream = connection.getInputStream()) {
        final String version =
            new String(inputStream.readAllBytes(), StandardCharsets.UTF_8).strip();
        return version.isEmpty() ? null : version;
      }

    } catch (final IOException ex) {
      return null;
    }
  }

  static Result compare(@Nullable final String installed, @Nullable final String latest) {
    if (installed == null || latest == null) {
      return Result.ERROR;
    }
    try {
      return parseVersion(latest).compareTo(parseVersion(installed)) > 0
          ? Result.OUTDATED
          : Result.UP_TO_DATE;
    } catch (final IllegalArgumentException e) {
      return Result.ERROR;
    }
  }

  private static Version parseVersion(final String version) {
    // Version.parse also accepts response bodies such as "503 Service Unavailable".
    if (version.codePoints().anyMatch(c -> Character.isSpaceChar(c) || Character.isISOControl(c))) {
      throw new IllegalArgumentException("Version contains whitespace or control characters");
    }
    return Version.parse(version.startsWith("v") ? version.substring(1) : version);
  }

  /** The result of an update check. */
  public enum Result {
    /** The installed version is equal to or newer than the published version. */
    UP_TO_DATE,
    /** The published version is newer. */
    OUTDATED,
    /** A version is unavailable or invalid. */
    ERROR
  }
}
