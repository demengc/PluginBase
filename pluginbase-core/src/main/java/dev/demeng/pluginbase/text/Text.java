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

package dev.demeng.pluginbase.text;

import com.cryptomorin.xseries.messages.Titles;
import dev.demeng.pluginbase.BaseSettings.ColorScheme;
import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.locale.Locales;
import dev.demeng.pluginbase.plugin.BaseManager;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Message-related utilities, including console and chat messages.
 *
 * <p><b>Paper-only methods:</b> the following methods touch Adventure and therefore require a
 * Paper-derived server at runtime. They throw {@link UnsupportedOperationException} on vanilla
 * Spigot or Bukkit, where Adventure is not provided:
 *
 * <ul>
 *   <li>{@link #miniMessage()}
 *   <li>{@link #parseMini(String)}
 *   <li>{@link #legacyParseMini(String)} (delegates to the above)
 *   <li>{@link #legacySerialize(Component)}
 *   <li>{@link #tellComponent(Player, Component)}
 *   <li>{@link #tell(CommandSender, String)} (and its {@code tellRaw}/{@code tellLocalized}
 *       siblings, including the {@link TagResolver} overloads) <i>only</i> when the message starts
 *       with the {@code "mini:"} prefix
 * </ul>
 *
 * <p>Plugins that target both Paper and Spigot should guard these calls with {@link
 * dev.demeng.pluginbase.plugin.BasePlugin#isPaper()} or catch {@link
 * UnsupportedOperationException}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Text {

  /** The message value that will cause the message to not be sent. Ignores case. */
  private static final String IGNORE_MESSAGE_VALUE = "ignore";

  /**
   * The prefix to look for in messages to determine if MiniMessage should be used. Any messages
   * that do not contain this prefix will be parsed normally.
   */
  private static final String MINI_PREFIX = "mini:";

  /** Pattern to match our HEX color format for MC 1.16+. */
  public static final Pattern HEX_PATTERN = Pattern.compile("<#([A-Fa-f0-9]){6}>");

  /** Pattern to match our localized placeholders. */
  public static final Pattern LOCALIZED_PLACEHOLDER_PATTERN = Pattern.compile("#\\{([^}]+)}");

  /** Separation line for players (in-game chat). */
  public static final String CHAT_LINE = "&m-----------------------------------------------------";

  /** Separation line for console. */
  public static final String CONSOLE_LINE =
      "*-----------------------------------------------------*";

  // ---------------------------------------------------------------------------------
  // LOCALE
  // ---------------------------------------------------------------------------------

  /**
   * Gets the locale for the specified console or player. If the player's locale cannot be resolved,
   * the sender is a console, or the sender is null, the default locale is returned.
   *
   * @param sender The sender to get the locale of
   * @return The sender's locale or the default locale if the sender's locale could not be resolved
   */
  @NotNull
  public static Locale getLocale(@Nullable final CommandSender sender) {

    if (sender instanceof Player player) {
      String playerLocale;

      try {
        playerLocale = player.getLocale();

      } catch (final NoSuchMethodError ex) {
        try {
          final Player.Spigot spigotPlayer = player.spigot();
          playerLocale =
              (String) spigotPlayer.getClass().getDeclaredMethod("getLocale").invoke(spigotPlayer);

        } catch (final Exception ex1) {
          return BaseManager.getTranslator().getLocale();
        }
      }

      final Locale locale = Locales.get(playerLocale.trim());
      return locale == null ? BaseManager.getTranslator().getLocale() : locale;
    }

    return BaseManager.getTranslator().getLocale();
  }

  /**
   * Gets the localized string with the given key using the provided sender's locale. Falls back to
   * the default locale and then to {@link Locale#ROOT} if the localized string could not be
   * resolved with the provided sender's locale.
   *
   * <p>Uses {@link MessageFormat} with the sender's locale for argument substitution, so numbers
   * and dates are formatted for that locale. Single quotes in translation values must be doubled
   * ({@code ''}) to appear literally, and curly braces used as literal text (not placeholders) must
   * be quoted: {@code '{literal}'}.
   *
   * @param key The key of the message
   * @param sender The sender to get the locale of
   * @param args Arguments for positioned placeholders ({n})
   * @return The localized message, or key if unable to resolve
   * @see #getLocale(CommandSender)
   */
  @NotNull
  public static String localized(
      @Nullable final String key,
      @Nullable final CommandSender sender,
      @NotNull final Object... args) {

    if (key == null) {
      return "";
    }

    return localized(key, getLocale(sender), args);
  }

  /**
   * Gets the localized string with the given key using the provided locale. Falls back to the
   * default locale and then to {@link Locale#ROOT} if the localized string could not be resolved
   * with the provided locale.
   *
   * <p>Uses {@link MessageFormat} with the provided locale for argument substitution, so numbers
   * and dates are formatted for that locale. Single quotes in translation values must be doubled
   * ({@code ''}) to appear literally, and curly braces used as literal text (not placeholders) must
   * be quoted: {@code '{literal}'}.
   *
   * @param key The key of the message
   * @param locale The locale, or null to use the default locale
   * @param args Arguments for positioned placeholders ({n})
   * @return The localized message, or key if unable to resolve
   */
  @NotNull
  public static String localized(
      @Nullable final String key, @Nullable final Locale locale, @NotNull final Object... args) {

    if (key == null) {
      return "";
    }

    if (locale == null) {
      return localized(key, BaseManager.getTranslator().getLocale(), args);
    }

    return new MessageFormat(BaseManager.getTranslator().get(key, locale), locale).format(args);
  }

  /**
   * Gets the localized string with the given key using the default locale, falling back to {@link
   * Locale#ROOT}.
   *
   * <p>Uses {@link MessageFormat} with the default locale for argument substitution. Single quotes
   * in translation values must be doubled ({@code ''}) to appear literally.
   *
   * @param key The key of the message
   * @param args Arguments for positioned placeholders ({n})
   * @return The localized message, or key if unable to resolve
   */
  @NotNull
  public static String localizedDef(@Nullable final String key, @NotNull final Object... args) {
    return localized(key, (Locale) null, args);
  }

  /**
   * Gets a localized error message with fallback to a default message. If the localization key
   * cannot be resolved (returns the key itself), the default message is used instead.
   *
   * @param sender The command sender to get the locale of
   * @param key The localization key
   * @param defaultMessage The default message if localization is not available
   * @param args Arguments for placeholders in the localized message
   * @return The localized or default message (not colorized)
   */
  @NotNull
  public static String localizedOrDefault(
      @Nullable final CommandSender sender,
      @Nullable final String key,
      @NotNull final String defaultMessage,
      @NotNull final Object... args) {

    if (key == null) {
      return defaultMessage;
    }

    final String localized = localized(key, sender, args);

    // If the key wasn't found, the translator returns the key itself
    // In that case, use the default message
    if (localized.equals(key)) {
      return defaultMessage;
    }

    return localized;
  }

  /**
   * Shorthand for {@link #localized(String, CommandSender, Object...)}.
   *
   * @see #localized(String, CommandSender, Object...)
   */
  @NotNull
  public static String tl(
      @Nullable final String key,
      @Nullable final CommandSender sender,
      @NotNull final Object... args) {
    return localized(key, sender, args);
  }

  /**
   * Shorthand for {@link #localized(String, Locale, Object...)}.
   *
   * @see #localized(String, Locale, Object...)
   */
  @NotNull
  public static String tl(
      @Nullable final String key, @Nullable final Locale locale, @NotNull final Object... args) {
    return localized(key, locale, args);
  }

  /**
   * Localizes the placeholders in the string using the sender's locale. Note that the same
   * arguments are used for EVERY placeholder.
   *
   * <p>Each resolved placeholder is processed through {@link MessageFormat}. Single quotes in
   * translation values must be doubled ({@code ''}) to appear literally.
   *
   * @param str The string to localize
   * @param locale The locale to use
   * @param args The arguments to replace in the localized string
   * @return The localized string
   */
  @NotNull
  public static String localizePlaceholders(
      @Nullable final String str, @Nullable final Locale locale, @NotNull final Object... args) {

    if (str == null) {
      return "";
    }

    if (locale == null) {
      return localizePlaceholders(str, BaseManager.getTranslator().getLocale(), args);
    }

    final Matcher matcher = LOCALIZED_PLACEHOLDER_PATTERN.matcher(str);
    final StringBuilder result = new StringBuilder();

    while (matcher.find()) {
      final String key = matcher.group(1);
      final String localizedKey = Text.localized(key, locale, args);
      matcher.appendReplacement(result, Matcher.quoteReplacement(localizedKey));
    }

    matcher.appendTail(result);

    return result.toString();
  }

  @NotNull
  public static String localizePlaceholders(
      @Nullable final String str,
      @Nullable final CommandSender sender,
      @NotNull final Object... args) {
    return localizePlaceholders(str, getLocale(sender), args);
  }

  /**
   * Localizes the placeholders in the string using the default locale. Note that the same arguments
   * are used for EVERY placeholder.
   *
   * @param str The string to localize
   * @param args The arguments to replace in the localized string
   * @return The localized string
   */
  @NotNull
  public static String localizePlaceholdersDef(
      @Nullable final String str, @NotNull final Object... args) {
    return localizePlaceholders(str, BaseManager.getTranslator().getLocale(), args);
  }

  // ---------------------------------------------------------------------------------
  // FORMATTING
  // ---------------------------------------------------------------------------------

  /**
   * Convenience method to get the current prefix of the plugin.
   *
   * @return The prefix
   */
  @NotNull
  public static String getPrefix() {
    return BaseManager.getBaseSettings().prefix();
  }

  /**
   * Gets either {@link #CHAT_LINE} or {@link #CONSOLE_LINE}, depending on if the {@link
   * CommandSender} is a player or console.
   *
   * @param sender The command sender
   * @return The separation line
   */
  @NotNull
  public static String line(@NotNull final CommandSender sender) {
    return sender instanceof Player ? CHAT_LINE : CONSOLE_LINE;
  }

  /**
   * Converts plain string with color codes into a colorized message. Supports HEX colors in the
   * format of {@code <#HEX>}. 1.16+ HEX support requires the server software to be Spigot, or a
   * fork of Spigot.
   *
   * @param str The plain string
   * @return Colorized string, or empty if the provided string is null
   */
  @NotNull
  public static String colorize(@Nullable final String str) {

    if (str == null) {
      return "";
    }

    String message = str;

    final ColorScheme scheme = BaseManager.getBaseSettings().colorScheme();
    if (scheme != null) {
      message =
          message
              .replace("&p", scheme.getPrimary())
              .replace("&s", scheme.getSecondary())
              .replace("&t", scheme.getTertiary());
    }

    if (Common.SPIGOT && Common.isServerVersionAtLeast(1, 16)) {

      Matcher matcher = HEX_PATTERN.matcher(message);

      while (matcher.find()) {
        final net.md_5.bungee.api.ChatColor hexColor =
            net.md_5.bungee.api.ChatColor.of(
                matcher.group().substring(1, matcher.group().length() - 1));
        final String before = message.substring(0, matcher.start());
        final String after = message.substring(matcher.end());

        message = before + hexColor + after;
        matcher = HEX_PATTERN.matcher(message);
      }
    }

    return ChatColor.translateAlternateColorCodes('&', message);
  }

  /**
   * Colorizes a list of plain strings.
   *
   * @param strList The plain strings
   * @return Colorized strings, or an empty collection if the provided list is null
   * @see #colorize(String)
   */
  @NotNull
  public static List<String> colorize(@Nullable final List<String> strList) {

    if (strList == null) {
      return Collections.emptyList();
    }

    return strList.stream().map(Text::colorize).collect(Collectors.toList());
  }

  /**
   * Appends the prefix, and then colorizes.
   *
   * @param str The plain, non-prefixed string
   * @return Formatted string, or empty if the provided string is null
   */
  @NotNull
  public static String format(@Nullable final String str) {

    if (str == null) {
      return "";
    }

    if (BaseManager.getBaseSettings().includePrefixOnEachLine()) {
      return colorize((getPrefix() + str).replace("\n", "\n" + getPrefix()));
    }

    return colorize(getPrefix() + str);
  }

  /**
   * Appends the prefix, a red chat color, and the message, and then colorizes.
   *
   * @param str The plain string
   * @return Formatted string with red message
   */
  @NotNull
  public static String error(@Nullable final String str) {

    if (str == null) {
      return "";
    }

    return colorize(getPrefix() + "&c" + str);
  }

  /**
   * Returns the {@link MiniMessage} instance used for parsing.
   *
   * <p>Throws {@link UnsupportedOperationException} on servers without Adventure (vanilla
   * Spigot/Bukkit).
   *
   * @return the MiniMessage instance
   */
  @NotNull
  public static MiniMessage miniMessage() {
    try {
      return AdventureBridge.MINI;
    } catch (final LinkageError e) {
      throw new UnsupportedOperationException(
          "Text.miniMessage() requires Paper (Adventure is not available on Spigot)", e);
    }
  }

  /**
   * Parses the string using the MiniMessage library. Format: <a
   * href="https://docs.advntr.dev/minimessage/format.html">...</a>
   *
   * <p>Throws {@link UnsupportedOperationException} on servers without Adventure (vanilla
   * Spigot/Bukkit).
   *
   * @param str The raw string
   * @return The result component for the string, or empty if the provided string is null
   */
  @NotNull
  public static Component parseMini(@Nullable final String str) {
    try {
      return AdventureBridge.parseMini(str);
    } catch (final LinkageError e) {
      throw new UnsupportedOperationException(
          "Text.parseMini(String) requires Paper (Adventure is not available on Spigot)", e);
    }
  }

  /**
   * Parses the string using the MiniMessage library, and then serializes the result to a legacy
   * section-prefix string. Format: <a
   * href="https://docs.advntr.dev/minimessage/format.html">...</a>
   *
   * <p>Throws {@link UnsupportedOperationException} on servers without Adventure (vanilla
   * Spigot/Bukkit), inherited from {@link #parseMini(String)} and {@link #legacySerialize}.
   *
   * @param str The raw string(s)
   * @return The serialized component for the string, or empty if the provided string is null
   */
  @NotNull
  public static String legacyParseMini(@Nullable final String str) {
    return legacySerialize(parseMini(str));
  }

  /**
   * Serializes an Adventure {@link Component} using the legacy section-prefix serializer, which can
   * be useful for displaying components in areas other than the chat (ex. item names).
   *
   * <p>Throws {@link UnsupportedOperationException} on servers without Adventure (vanilla
   * Spigot/Bukkit).
   *
   * @param component The component to serialize
   * @return The serialized component
   * @see #legacyParseMini(String)
   */
  @NotNull
  public static String legacySerialize(@NotNull final Component component) {
    try {
      return AdventureBridge.legacySerialize(component);
    } catch (final LinkageError e) {
      throw new UnsupportedOperationException(
          "Text.legacySerialize(Component) requires Paper (Adventure is not available on Spigot)",
          e);
    }
  }

  /**
   * Fully strip all color from the string.
   *
   * @param str The string to strip
   * @return The stripped string, or an empty string if the provided one is null
   */
  @NotNull
  public static String strip(@Nullable final String str) {

    if (str == null) {
      return "";
    }

    return ChatColor.stripColor(colorize(str));
  }

  /**
   * Fully strip all color from strings.
   *
   * @param strList The list of string to strip
   * @return The stripped string list, or an empty list if the provided one is null
   * @see #strip(String)
   */
  @NotNull
  public static List<String> strip(@Nullable final List<String> strList) {

    if (strList == null) {
      return Collections.emptyList();
    }

    return strList.stream().map(Text::strip).collect(Collectors.toList());
  }

  /**
   * Makes the first character uppercase and the rest lowercase.
   *
   * @param str The string
   * @return The string with the first letter in upper case and the rest in lower case
   */
  @NotNull
  public static String capitalizeFirst(@NotNull final String str) {

    if (str.isEmpty()) {
      return str;
    }

    return Character.toUpperCase(str.charAt(0)) + str.substring(1).toLowerCase(Locale.ROOT);
  }

  /**
   * Makes a string Title Case.
   *
   * @param str The string
   * @param delimiter The delimiter to use for splitting the string
   * @return The string in Title Case
   */
  @NotNull
  public static String titleCase(@NotNull final String str, @NotNull final String delimiter) {

    final StringBuilder builder = new StringBuilder();
    final Iterator<String> iterator = Arrays.stream(str.split(delimiter)).iterator();

    while (iterator.hasNext()) {
      builder.append(capitalizeFirst(iterator.next().toLowerCase(Locale.ROOT)));
      if (iterator.hasNext()) {
        builder.append(" ");
      }
    }

    return builder.toString();
  }

  /**
   * Creates a list of lines from a string line-broken with \n.
   *
   * @param str The string to split
   * @return The list of lines
   */
  @NotNull
  public static List<String> splitLines(@Nullable final String str) {

    if (str == null) {
      return Collections.emptyList();
    }

    return Arrays.asList(str.split("\n"));
  }

  // ---------------------------------------------------------------------------------
  // CONSOLE MESSAGES
  // ---------------------------------------------------------------------------------

  /**
   * Sends a formatted console message. Any message equaling null or {@link #IGNORE_MESSAGE_VALUE}
   * (ignore case) will be ignored.
   *
   * @param str The message to send
   */
  public static void console(@Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    Bukkit.getConsoleSender().sendMessage(format(str));
  }

  /**
   * Sends a colorized console message without the prefix. Any message equaling null or {@link
   * #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * @param str The message to send
   */
  public static void consoleRaw(@Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    Bukkit.getConsoleSender().sendMessage(colorize(str));
  }

  /**
   * Logs a plain message into the console.
   *
   * @param str The message to send
   */
  public static void log(@Nullable final String str) {

    if (str == null) {
      return;
    }

    BaseManager.getPlugin().getLogger().info(str);
  }

  /**
   * Logs a plain message into the console.
   *
   * @param str The message to send
   * @param level The logging level
   */
  public static void log(final Level level, final String str) {

    if (str == null) {
      return;
    }

    BaseManager.getPlugin().getLogger().log(level, str);
  }

  // ---------------------------------------------------------------------------------
  // PLAYER MESSAGES
  // ---------------------------------------------------------------------------------

  /**
   * Sends a colored and prefixed message to the command sender. Any message equaling null or {@link
   * #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * <p>Messages starting with {@code "mini:"} are parsed with MiniMessage when sent to a player.
   * The prefix is still applied, parsed from its legacy color codes. Text concatenated into a
   * {@code "mini:"} message is parsed as MiniMessage too, so values from untrusted sources (such as
   * player names or chat) can inject tags. Pass those values through {@link #tell(CommandSender,
   * String, TagResolver...)} instead.
   *
   * @param sender The command sender that will receive the message
   * @param str The message to send
   */
  public static void tell(@NotNull final CommandSender sender, @Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!attemptTellMini(sender, str, true)) {
      sender.sendMessage(format(str));
    }
  }

  /**
   * Sends a colored and prefixed message to the command sender, resolving MiniMessage tags in
   * {@code "mini:"} messages with the given resolvers. Any message equaling null or {@link
   * #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * <p>Use {@code Placeholder.unparsed(name, value)} for values from untrusted sources so that they
   * are inserted as plain text rather than parsed as tags. Messages without the {@code "mini:"}
   * prefix, and messages sent to non-player senders, are sent as in {@link #tell(CommandSender,
   * String)} and the resolvers are not applied.
   *
   * @param sender The command sender that will receive the message
   * @param str The message to send
   * @param resolvers The tag resolvers to use when parsing a {@code "mini:"} message
   */
  public static void tell(
      @NotNull final CommandSender sender,
      @Nullable final String str,
      @NotNull final TagResolver... resolvers) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!attemptTellMini(sender, str, true, resolvers)) {
      sender.sendMessage(format(str));
    }
  }

  /**
   * Sends a {@link #localized(String, CommandSender, Object...)}, colored, and prefixed message to
   * the command sender. Any key equaling null or any message equaling to {@link
   * #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * <p>Uses {@link MessageFormat} internally for argument substitution. Single quotes in
   * translation values must be doubled ({@code ''}) to appear literally. Arguments are substituted
   * before a {@code "mini:"} translation is parsed, so they must not contain untrusted text. Use
   * {@link #tellLocalized(CommandSender, String, TagResolver, Object...)} for those values.
   *
   * @param sender The command sender that will receive the message
   * @param key The key of the localized string
   * @param args Arguments to replace in the localized string
   * @see #tell(CommandSender, String)
   */
  public static void tellLocalized(
      @NotNull final CommandSender sender, @Nullable final String key, final Object... args) {

    if (key == null) {
      return;
    }

    final String message = localized(key, sender, args);

    if (message.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!attemptTellMini(sender, message, true)) {
      sender.sendMessage(format(message));
    }
  }

  /**
   * Sends a {@link #localized(String, CommandSender, Object...)}, colored, and prefixed message to
   * the command sender, resolving MiniMessage tags in {@code "mini:"} translations with the given
   * resolver. Any key equaling null or any message equaling to {@link #IGNORE_MESSAGE_VALUE}
   * (ignore case) will be ignored.
   *
   * <p>Combine several resolvers with {@code TagResolver.resolver(...)}. Use {@code
   * Placeholder.unparsed(name, value)} for values from untrusted sources so that they are inserted
   * as plain text rather than parsed as tags. The resolver is not applied to translations without
   * the {@code "mini:"} prefix or to non-player senders.
   *
   * @param sender The command sender that will receive the message
   * @param key The key of the localized string
   * @param resolver The tag resolver to use when parsing a {@code "mini:"} translation
   * @param args Arguments to replace in the localized string
   * @see #tell(CommandSender, String, TagResolver...)
   */
  public static void tellLocalized(
      @NotNull final CommandSender sender,
      @Nullable final String key,
      @NotNull final TagResolver resolver,
      final Object... args) {

    if (key == null) {
      return;
    }

    final String message = localized(key, sender, args);

    if (message.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!attemptTellMini(sender, message, true, resolver)) {
      sender.sendMessage(format(message));
    }
  }

  /**
   * Sends a colorized message without the prefix. Any message equaling null or {@link
   * #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * @param sender The command sender that will receive the message
   * @param str The message to send
   * @see #tell(CommandSender, String)
   */
  public static void tellRaw(@NotNull final CommandSender sender, @Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!attemptTellMini(sender, str, false)) {
      sender.sendMessage(colorize(str));
    }
  }

  /**
   * Sends a colorized message without the prefix, resolving MiniMessage tags in {@code "mini:"}
   * messages with the given resolvers. Any message equaling null or {@link #IGNORE_MESSAGE_VALUE}
   * (ignore case) will be ignored.
   *
   * @param sender The command sender that will receive the message
   * @param str The message to send
   * @param resolvers The tag resolvers to use when parsing a {@code "mini:"} message
   * @see #tell(CommandSender, String, TagResolver...)
   */
  public static void tellRaw(
      @NotNull final CommandSender sender,
      @Nullable final String str,
      @NotNull final TagResolver... resolvers) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!attemptTellMini(sender, str, false, resolvers)) {
      sender.sendMessage(colorize(str));
    }
  }

  /**
   * Sends a localized, colorized message without the prefix. Any key equaling null or any message
   * equaling to {@link #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * <p>Uses {@link MessageFormat} internally for argument substitution. Single quotes in
   * translation values must be doubled ({@code ''}) to appear literally. Arguments are substituted
   * before a {@code "mini:"} translation is parsed, so they must not contain untrusted text. Use
   * {@link #tellLocalizedRaw(CommandSender, String, TagResolver, Object...)} for those values.
   *
   * @param sender The command sender that will receive the message
   * @param key The key of the localized string
   * @param args Arguments to replace in the localized string
   * @see #tellLocalized(CommandSender, String, Object...)
   */
  public static void tellLocalizedRaw(
      @NotNull final CommandSender sender, @Nullable final String key, final Object... args) {

    if (key == null) {
      return;
    }

    final String message = localized(key, sender, args);

    if (message.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!attemptTellMini(sender, message, false)) {
      sender.sendMessage(colorize(message));
    }
  }

  /**
   * Sends a localized, colorized message without the prefix, resolving MiniMessage tags in {@code
   * "mini:"} translations with the given resolver. Any key equaling null or any message equaling to
   * {@link #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * @param sender The command sender that will receive the message
   * @param key The key of the localized string
   * @param resolver The tag resolver to use when parsing a {@code "mini:"} translation
   * @param args Arguments to replace in the localized string
   * @see #tellLocalized(CommandSender, String, TagResolver, Object...)
   */
  public static void tellLocalizedRaw(
      @NotNull final CommandSender sender,
      @Nullable final String key,
      @NotNull final TagResolver resolver,
      final Object... args) {

    if (key == null) {
      return;
    }

    final String message = localized(key, sender, args);

    if (message.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!attemptTellMini(sender, message, false, resolver)) {
      sender.sendMessage(colorize(message));
    }
  }

  /**
   * Sends the {@link Component} to the player as a chat message.
   *
   * <p>Throws {@link UnsupportedOperationException} on servers without Adventure (vanilla
   * Spigot/Bukkit).
   *
   * @param player The player who should receive the component
   * @param component The component to send
   * @see #parseMini(String)
   */
  public static void tellComponent(
      @NotNull final Player player, @NotNull final Component component) {
    try {
      AdventureBridge.tell(player, component);
    } catch (final LinkageError e) {
      throw new UnsupportedOperationException(
          "Text.tellComponent(Player, Component) requires Paper"
              + " (Adventure is not available on Spigot)",
          e);
    }
  }

  /**
   * Sends a colored and centered message. May not work if the player has changed their chat size,
   * used a custom font (resource pack), or if the message contains HEX colors. Any message equaling
   * null or IGNORE_MESSAGE_VALUE (ignore case) will be ignored.
   *
   * @param player The player that will receive the message
   * @param str The message to send
   */
  public static void tellCentered(@NotNull final Player player, @Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (str.isEmpty()) {
      player.sendMessage("");
    }

    final String colorized = colorize(str);

    int messagePxSize = 0;
    boolean previousCode = false;
    boolean isBold = false;

    for (int i = 0; i < colorized.length(); i++) {
      final char c = colorized.charAt(i);

      if (c == ChatColor.COLOR_CHAR) {
        previousCode = true;

      } else if (previousCode) {
        previousCode = false;
        isBold = c == 'l' || c == 'L';

      } else {
        final DefaultFontInfo dfi = DefaultFontInfo.getDefaultFontInfo(c);
        messagePxSize += isBold ? dfi.getBoldLength() : dfi.getLength();
        messagePxSize++;
      }
    }

    final int halvedMessageSize = messagePxSize / 2;
    final int toCompensate = 154 - halvedMessageSize;
    final int spaceLength = DefaultFontInfo.SPACE.getLength() + 1;
    int compensated = 0;

    final StringBuilder sb = new StringBuilder();

    while (compensated < toCompensate) {
      sb.append(" ");
      compensated += spaceLength;
    }

    player.sendMessage(sb + colorized);
  }

  /**
   * Broadcasts the message after coloring and formatting it. Any message equaling null or {@link
   * #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * @param permission The permission players must have in order to see this broadcast, or null if
   *     the broadcast should be seen by everyone
   * @param str The message to send
   */
  public static void broadcast(@Nullable final String permission, @Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (permission == null) {
      Bukkit.broadcastMessage(format(str));
      return;
    }

    Bukkit.broadcast(format(str), permission);
  }

  /**
   * Broadcasts a colorized message without the prefix. Any message equaling null or {@link
   * #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * @param permission The permission players must have in order to see this broadcast, or null if
   *     the broadcast should be seen by everyone
   * @param str The message to send
   * @see #broadcast(String, String)
   */
  public static void broadcastRaw(@Nullable final String permission, @Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (permission == null) {
      Bukkit.broadcastMessage(colorize(str));
      return;
    }

    Bukkit.broadcast(colorize(str), permission);
  }

  // ---------------------------------------------------------------------------------
  // TITLES
  // ---------------------------------------------------------------------------------

  /**
   * Sends the title to the player.
   *
   * @param player The player who should receive the title
   * @param title The title to send, or null for none
   * @param subtitle The subtitle to send, or null for none
   */
  public static void sendTitle(
      @NotNull final Player player, @Nullable final String title, @Nullable final String subtitle) {
    Titles.sendTitle(player, Text.colorize(title), Text.colorize(subtitle));
  }

  /**
   * Sends the title to the player.
   *
   * @param player The player who should receive the title
   * @param title The title to send, or null for none
   * @param subtitle The subtitle to send, or null for none
   * @param fadeIn The fade in duration, in ticks
   * @param stay The stay duration, in ticks
   * @param fadeOut The fade out duration, in ticks
   */
  public static void sendTitle(
      @NotNull final Player player,
      @Nullable final String title,
      @Nullable final String subtitle,
      final int fadeIn,
      final int stay,
      final int fadeOut) {
    Titles.sendTitle(player, fadeIn, stay, fadeOut, Text.colorize(title), Text.colorize(subtitle));
  }

  /**
   * Clears the current title and subtitle of the player.
   *
   * @param player The player who should have their title and subtitle cleared
   */
  public static void clearTitle(@NotNull final Player player) {
    Titles.clearTitle(player);
  }

  // ---------------------------------------------------------------------------------
  // INTERNAL
  // ---------------------------------------------------------------------------------

  @SuppressWarnings("BooleanMethodIsAlwaysInverted")
  private static boolean attemptTellMini(
      final CommandSender sender, final String str, final boolean prefixed) {

    if (!(sender instanceof Player player) || !str.startsWith(MINI_PREFIX)) {
      return false;
    }

    try {
      AdventureBridge.sendMini(player, str.substring(MINI_PREFIX.length()), prefixed);
    } catch (final LinkageError e) {
      throw miniUnsupported(e);
    }
    return true;
  }

  @SuppressWarnings("BooleanMethodIsAlwaysInverted")
  private static boolean attemptTellMini(
      final CommandSender sender,
      final String str,
      final boolean prefixed,
      final TagResolver... resolvers) {

    if (!(sender instanceof Player player) || !str.startsWith(MINI_PREFIX)) {
      return false;
    }

    try {
      AdventureBridge.sendMini(player, str.substring(MINI_PREFIX.length()), prefixed, resolvers);
    } catch (final LinkageError e) {
      throw miniUnsupported(e);
    }
    return true;
  }

  private static UnsupportedOperationException miniUnsupported(final LinkageError e) {
    return new UnsupportedOperationException(
        "Text.tell(...) with 'mini:' prefix requires Paper (Adventure is not available on Spigot)",
        e);
  }

  private static final class AdventureBridge {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private AdventureBridge() {}

    @NotNull
    static Component parseMini(@Nullable final String str) {
      if (str == null) {
        return Component.empty();
      }
      return MINI.deserialize(str);
    }

    @NotNull
    static String legacySerialize(@NotNull final Component component) {
      return LegacyComponentSerializer.legacySection().serialize(component);
    }

    static void tell(@NotNull final Player player, @NotNull final Component component) {
      // Paper's Player implements net.kyori.adventure.audience.Audience.
      // On Spigot, this whole class fails to load (Audience missing) and the
      // calling boundary catches the resulting LinkageError.
      ((Audience) player).sendMessage(component);
    }

    static void sendMini(
        @NotNull final Player player,
        @NotNull final String mini,
        final boolean prefixed,
        @NotNull final TagResolver... resolvers) {
      tell(player, prefixed ? prefixMini(mini, resolvers) : MINI.deserialize(mini, resolvers));
    }

    /**
     * Parses the MiniMessage string and puts the legacy-formatted prefix in front of it. When the
     * prefix goes on each line, every line is parsed on its own, so tags do not carry over line
     * breaks and cannot restyle the prefix.
     */
    @NotNull
    private static Component prefixMini(
        @NotNull final String mini, @NotNull final TagResolver... resolvers) {
      final Component prefix =
          LegacyComponentSerializer.legacySection().deserialize(colorize(getPrefix()));

      if (!BaseManager.getBaseSettings().includePrefixOnEachLine()) {
        return Component.textOfChildren(prefix, MINI.deserialize(mini, resolvers));
      }

      return Component.join(
          JoinConfiguration.newlines(),
          Arrays.stream(mini.split("\n", -1))
              .map(line -> Component.textOfChildren(prefix, MINI.deserialize(line, resolvers)))
              .toList());
    }
  }
}
