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

import dev.demeng.pluginbase.BaseSettings.ColorScheme;
import dev.demeng.pluginbase.plugin.BaseManager;
import java.text.MessageFormat;
import java.util.ArrayList;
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
import net.kyori.adventure.title.Title;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.map.MapFont.CharacterSprite;
import org.bukkit.map.MinecraftFont;
import org.jspecify.annotations.Nullable;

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
 *       siblings), {@link #broadcast(String, String)}, {@link #broadcastRaw(String, String)},
 *       {@link #sendActionBar(Player, String)} and {@link #sendTitle(Player, String, String)},
 *       including the {@link TagResolver} overloads, <i>only</i> when the message starts with the
 *       {@code "mini:"} prefix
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

  /** Pattern to match our HEX color format. */
  public static final Pattern HEX_PATTERN = Pattern.compile("<(#[A-Fa-f0-9]{6})>");

  /** The widest line that the client shows in an item tooltip without breaking it. */
  private static final int TOOLTIP_WIDTH = 170;

  private static final Pattern LEGACY_CODE =
      Pattern.compile("(?i)§(?:x(?:§[0-9a-f]){6}|[0-9a-fr]|(?<style>[k-o]))");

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
   * Gets the locale for the specified console or player, including the region of the player's
   * client locale, such as {@code pt_BR}. If the player's locale cannot be resolved, the sender is
   * a console, or the sender is null, the default locale is returned.
   *
   * @param sender The sender to get the locale of
   * @return The sender's locale or the default locale if the sender's locale could not be resolved
   */
  public static Locale getLocale(@Nullable final CommandSender sender) {

    if (sender instanceof Player player) {
      final Locale locale = Locale.forLanguageTag(player.getLocale().trim().replace('_', '-'));
      if (!locale.equals(Locale.ROOT)) {
        return locale;
      }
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
  public static String localized(
      @Nullable final String key, @Nullable final CommandSender sender, final Object... args) {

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
  public static String localized(
      @Nullable final String key, @Nullable final Locale locale, final Object... args) {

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
  public static String localizedDef(@Nullable final String key, final Object... args) {
    return localized(key, (Locale) null, args);
  }

  /**
   * Gets a localized message with fallback to a default message. If the localization key cannot be
   * resolved (returns the key itself), the default message is used instead.
   *
   * <p>Whichever message is used is formatted with {@link MessageFormat} in the sender's locale, so
   * the default message takes the same {@code {n}} placeholders as the translation. Single quotes
   * in either must be doubled ({@code ''}) to appear literally, and literal curly braces must be
   * quoted: {@code '{literal}'}.
   *
   * @param sender The command sender to get the locale of
   * @param key The localization key
   * @param defaultMessage The default message if localization is not available
   * @param args Arguments for positioned placeholders ({n})
   * @return The localized or default message, formatted but not colorized
   */
  public static String localizedOrDefault(
      @Nullable final CommandSender sender,
      @Nullable final String key,
      final String defaultMessage,
      final Object... args) {

    final Locale locale = getLocale(sender);

    if (key != null) {
      final String localized = localized(key, locale, args);
      // the translator returns the key itself when no translation exists
      if (!localized.equals(key)) {
        return localized;
      }
    }

    return new MessageFormat(defaultMessage, locale).format(args);
  }

  /**
   * Shorthand for {@link #localized(String, CommandSender, Object...)}.
   *
   * @see #localized(String, CommandSender, Object...)
   */
  public static String tl(
      @Nullable final String key, @Nullable final CommandSender sender, final Object... args) {
    return localized(key, sender, args);
  }

  /**
   * Shorthand for {@link #localized(String, Locale, Object...)}.
   *
   * @see #localized(String, Locale, Object...)
   */
  public static String tl(
      @Nullable final String key, @Nullable final Locale locale, final Object... args) {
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
  public static String localizePlaceholders(
      @Nullable final String str, @Nullable final Locale locale, final Object... args) {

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

  public static String localizePlaceholders(
      @Nullable final String str, @Nullable final CommandSender sender, final Object... args) {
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
  public static String localizePlaceholdersDef(@Nullable final String str, final Object... args) {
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
  public static String line(final CommandSender sender) {
    return sender instanceof Player ? CHAT_LINE : CONSOLE_LINE;
  }

  /**
   * Converts plain string with color codes into a colorized message. Supports HEX colors in the
   * format of {@code <#RRGGBB>}.
   *
   * @param str The plain string
   * @return Colorized string, or empty if the provided string is null
   */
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

    message =
        HEX_PATTERN
            .matcher(message)
            .replaceAll(match -> net.md_5.bungee.api.ChatColor.of(match.group(1)).toString());

    return ChatColor.translateAlternateColorCodes('&', message);
  }

  /**
   * Colorizes a list of plain strings.
   *
   * @param strList The plain strings
   * @return Colorized strings, or an empty collection if the provided list is null
   * @see #colorize(String)
   */
  public static List<String> colorize(@Nullable final List<String> strList) {

    if (strList == null) {
      return Collections.emptyList();
    }

    return strList.stream().map(Text::colorize).collect(Collectors.toList());
  }

  /**
   * Wraps formatted legacy text at spaces or, for long words, between Unicode code points. Legacy
   * colors and styles carry across wraps. Explicit line breaks start fresh and preserve empty
   * lines.
   *
   * @param lines Already formatted lines
   * @param width Maximum visible code points per line
   * @return The wrapped lines
   * @throws IllegalArgumentException If the width is not positive
   */
  public static List<String> wrapLegacy(final List<String> lines, final int width) {
    if (width < 1) {
      throw new IllegalArgumentException("Line width must be positive");
    }
    final List<String> wrapped = new ArrayList<>();
    for (final String line : lines) {
      for (final String part : line.split("\\R", -1)) {
        wrapLine(part, width, wrapped);
      }
    }
    return wrapped;
  }

  /**
   * Wraps lore to the width of an item tooltip, which recent clients otherwise break on their own.
   * Uses as few lines as fit, with similar lengths. Colorize lines first, since unprocessed color
   * codes and tags count as text. Colors, styles and explicit line breaks behave as in {@link
   * #wrapLegacy(List, int)}.
   *
   * @param lines Already colorized lines
   * @return The wrapped lines
   */
  public static List<String> wrapTooltip(final List<String> lines) {
    final List<String> wrapped = new ArrayList<>();
    for (final String line : wrapLegacy(lines, Integer.MAX_VALUE)) {
      wrapped.addAll(wrapTooltipLine(line));
    }
    return wrapped;
  }

  private static List<String> wrapTooltipLine(final String line) {
    List<String> best = Collections.singletonList(line);
    if (pixelWidth(line) <= TOOLTIP_WIDTH) {
      return best;
    }
    boolean fits = false;
    // No character is narrower than two pixels.
    for (int width = TOOLTIP_WIDTH / 2; width > 0; width--) {
      final List<String> next = wrapLegacy(Collections.singletonList(line), width);
      if (fits && next.size() > best.size()) {
        break;
      }
      best = next;
      fits = fits || next.stream().allMatch(part -> pixelWidth(part) <= TOOLTIP_WIDTH);
    }
    return best;
  }

  /**
   * Measures text in the default Minecraft font, ignoring {@code §} formatting codes. Characters
   * that Bukkit cannot measure count as wide.
   */
  static int pixelWidth(final String line) {
    int width = 0;
    boolean bold = false;
    for (int index = 0; index < line.length(); index++) {
      final char letter = line.charAt(index);
      if (letter == '§' && index + 1 < line.length()) {
        final char code = Character.toLowerCase(line.charAt(++index));
        if (code == 'l') {
          bold = true;
        } else if ("kmno".indexOf(code) == -1) {
          bold = false;
        }
        continue;
      }
      width += glyphWidth(letter) + (bold ? 2 : 1);
    }
    return width;
  }

  private static int glyphWidth(final char letter) {
    // Bukkit's font doesn't match the client's for these common separators.
    if (letter == '·') {
      return 1;
    }
    if (letter == '›') {
      return 3;
    }
    final CharacterSprite sprite = MinecraftFont.Font.getChar(letter);
    return sprite == null ? 8 : sprite.getWidth();
  }

  private static void wrapLine(final String line, final int width, final List<String> wrapped) {
    final Matcher codes = LEGACY_CODE.matcher(line);
    int start = 0;
    int visible = 0;
    int space = -1;
    String colors = "";
    for (int index = 0; index < line.length(); ) {
      final int code = line.codePointAt(index);
      if (code == '§' && codes.region(index, line.length()).lookingAt()) {
        index = codes.end();
        continue;
      }
      if (code == ' ' && visible > 0) {
        space = index;
      }
      if (visible == width) {
        final int end = space < 0 ? index : space;
        final String previous = colors + line.substring(start, end);
        wrapped.add(previous);
        colors = activeLegacyCodes(previous);
        start = space < 0 ? end : end + 1;
        index = start;
        visible = 0;
        space = -1;
      } else {
        visible++;
        index += Character.charCount(code);
      }
    }
    // Preserve explicit blank lines, but never wrap trailing formatting onto its own line.
    if (visible > 0 || start == 0) {
      wrapped.add(colors + line.substring(start));
    }
  }

  private static String activeLegacyCodes(final String line) {
    final Matcher codes = LEGACY_CODE.matcher(line);
    final StringBuilder active = new StringBuilder();
    while (codes.find()) {
      if (codes.start("style") == -1) {
        // Both colors and resets clear all preceding styles.
        active.setLength(0);
        active.append(codes.group());
      } else {
        final String style = codes.group().toLowerCase(Locale.ROOT);
        if (active.indexOf(style) == -1) {
          active.append(style);
        }
      }
    }
    return active.toString();
  }

  /**
   * Appends the prefix, and then colorizes.
   *
   * @param str The plain, non-prefixed string
   * @return Formatted string, or empty if the provided string is null
   */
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
  public static String legacySerialize(final Component component) {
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
  public static String capitalizeFirst(final String str) {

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
  public static String titleCase(final String str, final String delimiter) {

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
  public static void log(final Level level, @Nullable final String str) {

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
   * <p>Messages starting with {@code "mini:"} are parsed with MiniMessage, for players and the
   * console alike. The prefix is still applied, parsed from its legacy color codes. Text
   * concatenated into a {@code "mini:"} message is parsed as MiniMessage too, so values from
   * untrusted sources (such as player names or chat) can inject tags. Pass those values through
   * {@link #tell(CommandSender, String, TagResolver...)} instead.
   *
   * @param sender The command sender that will receive the message
   * @param str The message to send
   */
  public static void tell(final CommandSender sender, @Nullable final String str) {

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
   * prefix are sent as in {@link #tell(CommandSender, String)} and the resolvers are not applied.
   *
   * @param sender The command sender that will receive the message
   * @param str The message to send
   * @param resolvers The tag resolvers to use when parsing a {@code "mini:"} message
   */
  public static void tell(
      final CommandSender sender, @Nullable final String str, final TagResolver... resolvers) {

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
      final CommandSender sender, @Nullable final String key, final Object... args) {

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
   * the {@code "mini:"} prefix.
   *
   * @param sender The command sender that will receive the message
   * @param key The key of the localized string
   * @param resolver The tag resolver to use when parsing a {@code "mini:"} translation
   * @param args Arguments to replace in the localized string
   * @see #tell(CommandSender, String, TagResolver...)
   */
  public static void tellLocalized(
      final CommandSender sender,
      @Nullable final String key,
      final TagResolver resolver,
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
  public static void tellRaw(final CommandSender sender, @Nullable final String str) {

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
      final CommandSender sender, @Nullable final String str, final TagResolver... resolvers) {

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
      final CommandSender sender, @Nullable final String key, final Object... args) {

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
      final CommandSender sender,
      @Nullable final String key,
      final TagResolver resolver,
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
  public static void tellComponent(final Player player, final Component component) {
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
   * Sends a colored and centered message. May not work if the player has changed their chat size or
   * uses a custom font (resource pack). Any message equaling null or {@link #IGNORE_MESSAGE_VALUE}
   * (ignore case) will be ignored.
   *
   * @param player The player that will receive the message
   * @param str The message to send
   */
  public static void tellCentered(final Player player, @Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (str.isEmpty()) {
      player.sendMessage("");
      return;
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
        isBold =
            switch (Character.toLowerCase(c)) {
              case 'l' -> true;
              case 'k', 'm', 'n', 'o' -> isBold;
              default -> false;
            };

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
   * <p>Messages starting with {@code "mini:"} are parsed with MiniMessage as in {@link
   * #tell(CommandSender, String)}, so they must not contain text from untrusted sources.
   *
   * @param permission The permission players must have in order to see this broadcast, or null if
   *     the broadcast should be seen by everyone
   * @param str The message to send
   */
  public static void broadcast(@Nullable final String permission, @Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (attemptBroadcastMini(permission, str, true)) {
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
   * #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored. Messages starting with {@code "mini:"}
   * are parsed with MiniMessage.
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

    if (attemptBroadcastMini(permission, str, false)) {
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
   * Sends the title to the player. A title or subtitle starting with {@code "mini:"} is parsed with
   * MiniMessage, and either can use it without the other. Text from untrusted sources must not be
   * part of a {@code "mini:"} title.
   *
   * @param player The player who should receive the title
   * @param title The title to send, or null for none
   * @param subtitle The subtitle to send, or null for none
   */
  public static void sendTitle(
      final Player player, @Nullable final String title, @Nullable final String subtitle) {
    sendTitle(player, title, subtitle, 10, 20, 10);
  }

  /**
   * Sends the title to the player. A title or subtitle starting with {@code "mini:"} is parsed with
   * MiniMessage, and either can use it without the other. Text from untrusted sources must not be
   * part of a {@code "mini:"} title.
   *
   * @param player The player who should receive the title
   * @param title The title to send, or null for none
   * @param subtitle The subtitle to send, or null for none
   * @param fadeIn The fade in duration, in ticks
   * @param stay The stay duration, in ticks
   * @param fadeOut The fade out duration, in ticks
   */
  public static void sendTitle(
      final Player player,
      @Nullable final String title,
      @Nullable final String subtitle,
      final int fadeIn,
      final int stay,
      final int fadeOut) {

    if (isMini(title) || isMini(subtitle)) {
      try {
        AdventureBridge.sendTitle(player, title, subtitle, fadeIn, stay, fadeOut);
      } catch (final LinkageError e) {
        throw miniUnsupported(e);
      }
      return;
    }

    player.sendTitle(colorize(title), colorize(subtitle), fadeIn, stay, fadeOut);
  }

  /**
   * Clears the current title and subtitle of the player.
   *
   * @param player The player who should have their title and subtitle cleared
   */
  public static void clearTitle(final Player player) {
    player.resetTitle();
  }

  // ---------------------------------------------------------------------------------
  // ACTION BAR
  // ---------------------------------------------------------------------------------

  /**
   * Shows a colorized message above the player's hotbar, without the prefix. An empty string clears
   * the action bar. Any message equaling null or {@link #IGNORE_MESSAGE_VALUE} (ignore case) will
   * be ignored.
   *
   * <p>Messages starting with {@code "mini:"} are parsed with MiniMessage. Pass values from
   * untrusted sources through {@link #sendActionBar(Player, String, TagResolver...)} instead of
   * concatenating them.
   *
   * @param player The player that will see the message
   * @param str The message to show
   */
  public static void sendActionBar(final Player player, @Nullable final String str) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!isMini(str)) {
      sendLegacyActionBar(player, colorize(str));
      return;
    }

    try {
      AdventureBridge.sendActionBar(player, stripMiniPrefix(str));
    } catch (final LinkageError e) {
      throw miniUnsupported(e);
    }
  }

  /**
   * Shows a colorized message above the player's hotbar, without the prefix, resolving MiniMessage
   * tags in {@code "mini:"} messages with the given resolvers. Any message equaling null or {@link
   * #IGNORE_MESSAGE_VALUE} (ignore case) will be ignored.
   *
   * @param player The player that will see the message
   * @param str The message to show
   * @param resolvers The tag resolvers to use when parsing a {@code "mini:"} message
   * @see #sendActionBar(Player, String)
   * @see #tell(CommandSender, String, TagResolver...)
   */
  public static void sendActionBar(
      final Player player, @Nullable final String str, final TagResolver... resolvers) {

    if (str == null || str.equalsIgnoreCase(IGNORE_MESSAGE_VALUE)) {
      return;
    }

    if (!isMini(str)) {
      sendLegacyActionBar(player, colorize(str));
      return;
    }

    try {
      AdventureBridge.sendActionBar(player, stripMiniPrefix(str), resolvers);
    } catch (final LinkageError e) {
      throw miniUnsupported(e);
    }
  }

  private static void sendLegacyActionBar(final Player player, final String legacy) {
    player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacy(legacy));
  }

  // ---------------------------------------------------------------------------------
  // INTERNAL
  // ---------------------------------------------------------------------------------

  private static boolean isMini(@Nullable final String str) {
    return str != null && str.startsWith(MINI_PREFIX);
  }

  private static String stripMiniPrefix(final String str) {
    return str.substring(MINI_PREFIX.length());
  }

  private static boolean attemptBroadcastMini(
      @Nullable final String permission, final String str, final boolean prefixed) {

    if (!isMini(str)) {
      return false;
    }

    try {
      AdventureBridge.broadcastMini(permission, stripMiniPrefix(str), prefixed);
    } catch (final LinkageError e) {
      throw miniUnsupported(e);
    }
    return true;
  }

  // Not merged with the varargs overload: creating its array loads TagResolver, which fails on
  // Spigot even for messages without MiniMessage.
  @SuppressWarnings("BooleanMethodIsAlwaysInverted")
  private static boolean attemptTellMini(
      final CommandSender sender, final String str, final boolean prefixed) {

    if (!isMini(str)) {
      return false;
    }

    try {
      AdventureBridge.sendMini(sender, stripMiniPrefix(str), prefixed);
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

    if (!isMini(str)) {
      return false;
    }

    try {
      AdventureBridge.sendMini(sender, stripMiniPrefix(str), prefixed, resolvers);
    } catch (final LinkageError e) {
      throw miniUnsupported(e);
    }
    return true;
  }

  private static UnsupportedOperationException miniUnsupported(final LinkageError e) {
    return new UnsupportedOperationException(
        "The 'mini:' prefix requires Paper (Adventure is not available on Spigot)", e);
  }

  private static final class AdventureBridge {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private AdventureBridge() {}

    static Component parseMini(@Nullable final String str) {
      if (str == null) {
        return Component.empty();
      }
      return MINI.deserialize(str);
    }

    static String legacySerialize(final Component component) {
      return LegacyComponentSerializer.legacySection().serialize(component);
    }

    static void tell(final CommandSender sender, final Component component) {
      // On Paper every CommandSender, the console included, is an Audience. On Spigot this whole
      // class fails to load (Audience missing) and the calling boundary catches the LinkageError.
      if (sender instanceof Audience audience) {
        audience.sendMessage(component);
      } else {
        sender.sendMessage(legacySerialize(component));
      }
    }

    static void sendMini(
        final CommandSender sender,
        final String mini,
        final boolean prefixed,
        final TagResolver... resolvers) {
      tell(sender, prefixed ? prefixMini(mini, resolvers) : MINI.deserialize(mini, resolvers));
    }

    static void broadcastMini(
        @Nullable final String permission, final String mini, final boolean prefixed) {
      final Component component = prefixed ? prefixMini(mini) : MINI.deserialize(mini);
      final String recipients = permission == null ? Server.BROADCAST_CHANNEL_USERS : permission;

      try {
        // Paper only, so missing from the API this is compiled against. Sending to each player
        // instead would skip BroadcastMessageEvent, which legacy broadcasts fire.
        Server.class
            .getMethod("broadcast", Component.class, String.class)
            .invoke(Bukkit.getServer(), component, recipients);
      } catch (final NoSuchMethodException e) {
        Bukkit.broadcast(legacySerialize(component), recipients);
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException("Could not broadcast message", e);
      }
    }

    static void sendActionBar(
        final Player player, final String mini, final TagResolver... resolvers) {
      final Component component = MINI.deserialize(mini, resolvers);
      if (player instanceof Audience audience) {
        audience.sendActionBar(component);
      } else {
        sendLegacyActionBar(player, legacySerialize(component));
      }
    }

    static void sendTitle(
        final Player player,
        @Nullable final String title,
        @Nullable final String subtitle,
        final int fadeIn,
        final int stay,
        final int fadeOut) {
      final Component titleComponent = parseTitle(title);
      final Component subtitleComponent = parseTitle(subtitle);
      if (player instanceof Audience audience) {
        audience.showTitle(Title.title(titleComponent, subtitleComponent, fadeIn, stay, fadeOut));
      } else {
        player.sendTitle(
            legacySerialize(titleComponent),
            legacySerialize(subtitleComponent),
            fadeIn,
            stay,
            fadeOut);
      }
    }

    private static Component parseTitle(@Nullable final String str) {
      return str != null && isMini(str)
          ? MINI.deserialize(stripMiniPrefix(str))
          : LegacyComponentSerializer.legacySection().deserialize(colorize(str));
    }

    /**
     * Parses the MiniMessage string and puts the legacy-formatted prefix in front of it. When the
     * prefix goes on each line, every line is parsed on its own, so tags do not carry over line
     * breaks and cannot restyle the prefix.
     */
    private static Component prefixMini(final String mini, final TagResolver... resolvers) {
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
