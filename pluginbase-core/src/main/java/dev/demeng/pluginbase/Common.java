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

import com.google.common.primitives.Doubles;
import com.google.common.primitives.Floats;
import com.google.common.primitives.Ints;
import com.google.common.primitives.Longs;
import dev.demeng.pluginbase.exceptions.BaseException;
import dev.demeng.pluginbase.exceptions.PluginErrorException;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.text.Text;
import dev.demeng.pluginbase.text.TextMode;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.IntStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;

/** Commonly used methods and utilities. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Common {

  // ---------------------------------------------------------------------------------
  // PLUGIN INFORMATION
  // ---------------------------------------------------------------------------------

  /**
   * Gets the name of the plugin, as defined in plugin.yml.
   *
   * @return The name of the plugin
   */
  public static String getName() {
    return BaseManager.getPlugin().getName();
  }

  /**
   * Gets the version string, as defined in plugin.yml.
   *
   * @return The version of the plugin
   */
  public static String getVersion() {
    return BaseManager.getPlugin().getDescription().getVersion();
  }

  /**
   * Gets the error message sent to players when an internal error occurs.
   *
   * @return The error message, naming the plugin
   */
  public static String getPlayersErrorMessage() {
    return getPlayersErrorMessage(getName());
  }

  private static String getPlayersErrorMessage(final String name) {
    return "&6An internal error has occurred in "
        + name
        + ". Check the console for more information.";
  }

  // ---------------------------------------------------------------------------------
  // NUMBER PARSING
  // ---------------------------------------------------------------------------------

  /**
   * Attempts to parse a string into an integer.
   *
   * @param str The string to parse
   * @return The parsed integer, or null if the string is not a valid integer
   */
  @Nullable
  public static Integer checkInt(final String str) {
    return Ints.tryParse(str);
  }

  /**
   * Attempts to parse a string into a float.
   *
   * @param str The string to parse
   * @return The parsed float, or null if the string is not a valid float
   */
  @Nullable
  public static Float checkFloat(final String str) {
    return Floats.tryParse(str);
  }

  /**
   * Attempts to parse a string into a long.
   *
   * @param str The string to parse
   * @return The parsed long, or null if the string is not a valid long
   */
  @Nullable
  public static Long checkLong(final String str) {
    return Longs.tryParse(str);
  }

  /**
   * Attempts to parse a string into a double.
   *
   * @param str The string to parse
   * @return The parsed double, or null if the string is not a valid double
   */
  @Nullable
  public static Double checkDouble(final String str) {
    return Doubles.tryParse(str);
  }

  // ---------------------------------------------------------------------------------
  // MISC
  // ---------------------------------------------------------------------------------

  public static String applyOperator(
      @Nullable final String str, @Nullable final UnaryOperator<String> operator) {

    if (str == null || operator == null) {
      return Common.getOrDefault(str, "");
    }

    return operator.apply(str);
  }

  public static List<String> applyOperator(
      @Nullable final List<String> list, @Nullable final UnaryOperator<String> operator) {

    if (list == null || operator == null) {
      return Common.getOrDefault(list, Collections.emptyList());
    }

    final List<String> applied = new ArrayList<>();

    for (final String str : list) {
      applied.add(operator.apply(str));
    }

    return applied;
  }

  /**
   * Applies the operator to the display name, item name and lore of a copy of the item stack. Text
   * that the operator changes is colorized, and any other text is left untouched. On Spigot, which
   * can only replace the lore as a whole, a change to one line removes details that color codes
   * cannot represent, such as custom fonts, from the other lines.
   *
   * @param stack The item stack
   * @param operator The operator, or null to return the stack as is
   * @return The replaced item stack, or air if the provided stack is null
   */
  public static ItemStack applyOperator(
      @Nullable final ItemStack stack, @Nullable final UnaryOperator<String> operator) {
    return applyOperator(stack, operator, TextMode.COLORIZE);
  }

  /**
   * Applies the operator as in {@link #applyOperator(ItemStack, UnaryOperator)}, using the given
   * mode for changed text. Use {@link TextMode#LITERAL} to insert values into formatted text
   * without interpreting color codes again.
   */
  public static ItemStack applyOperator(
      @Nullable final ItemStack stack,
      @Nullable final UnaryOperator<String> operator,
      final TextMode textMode) {

    if (stack == null || stack.getType() == Material.AIR) {
      return new ItemStack(Material.AIR);
    }

    if (operator == null) {
      return stack;
    }

    final ItemStack replaced = new ItemStack(stack);
    final ItemMeta meta = replaced.getItemMeta();
    Objects.requireNonNull(meta, "Item meta is null");

    // Setting text discards components that legacy strings cannot represent, such as fonts and
    // translations, so only write the fields that changed.
    final UnaryOperator<String> replacer =
        str -> {
          final String result = operator.apply(str);
          return result.equals(str) ? str : textMode.apply(result);
        };

    if (meta.hasDisplayName()) {
      final String name = meta.getDisplayName();
      final String newName = replacer.apply(name);
      if (!newName.equals(name)) {
        meta.setDisplayName(newName);
      }
    }

    if (meta.hasItemName()) {
      final String name = meta.getItemName();
      final String newName = replacer.apply(name);
      if (!newName.equals(name)) {
        meta.setItemName(newName);
      }
    }

    final List<String> lore = meta.getLore();
    if (lore != null) {
      final List<String> newLore = applyOperator(lore, replacer);
      if (!newLore.equals(lore)) {
        final ItemMeta original = meta.clone();
        meta.setLore(newLore);
        restoreUnchangedLore(original, meta, lore, newLore);
      }
    }

    replaced.setItemMeta(meta);

    return replaced;
  }

  /** Copies the components of the lore lines whose text did not change. */
  @SuppressWarnings("unchecked")
  private static void restoreUnchangedLore(
      final ItemMeta from,
      final ItemMeta to,
      final List<String> oldLore,
      final List<String> newLore) {
    try {
      // Paper only, so missing from the API this is compiled against.
      final Method getter = ItemMeta.class.getMethod("lore");
      final Method setter = ItemMeta.class.getMethod("lore", List.class);
      final List<Object> oldLines = (List<Object>) getter.invoke(from);
      final List<Object> lines = new ArrayList<>((List<Object>) getter.invoke(to));
      for (int i = 0; i < lines.size(); i++) {
        if (oldLore.get(i).equals(newLore.get(i))) {
          lines.set(i, oldLines.get(i));
        }
      }
      setter.invoke(to, lines);
    } catch (final NoSuchMethodException ignored) {
      // Spigot has no way to set a single line without converting the others.
    } catch (final ReflectiveOperationException ex) {
      throw new IllegalStateException("Could not restore lore", ex);
    }
  }

  /**
   * Simple method to check if a class exists.
   *
   * @param className The class's package and name (Example: dev.demeng.pluginbase.Validate)
   * @return The actual class if the class exists, null otherwise
   */
  @Nullable
  public static Class<?> checkClass(final String className) {
    try {
      return Class.forName(className, false, Common.class.getClassLoader());
    } catch (final ClassNotFoundException ex) {
      return null;
    }
  }

  /**
   * Formats a decimal into a human-friendly string that rounds the double to 2 decimal places.
   *
   * @param d THe double to format
   * @return The formatted double
   */
  public static String formatDecimal(final double d) {
    return String.format("%.2f", d);
  }

  /**
   * Returns the nullable value if not null, or the default value if it is null.
   *
   * @param <T> The object type being checked and returned
   * @param nullable The nullable value
   * @param def The default value
   * @return The nullable if not null, default otherwise
   */
  public static <T> T getOrDefault(@Nullable final T nullable, final T def) {
    return nullable != null ? nullable : def;
  }

  /**
   * Returns the nullable value if not null, or throws a runtime exception with error if it is null.
   *
   * @param <T> The object type being checked and returned
   * @param nullable The nullable value
   * @param description The error description if the value is null
   * @param disable If the plugin should disable if the value is null
   * @return The nullable if not null
   */
  public static <T> T getOrError(
      @Nullable final T nullable, final String description, final boolean disable) {

    if (nullable == null) {
      throw new PluginErrorException(description, disable);
    }

    return nullable;
  }

  /**
   * Checks if the specified command sender has the permission node. If the permission node is null,
   * empty, or equal to "none", the method will return true.
   *
   * @param sender The command sender to check
   * @param permission The permission to check
   * @return True if the command sender has the permission, false otherwise
   */
  @SuppressWarnings("BooleanMethodIsAlwaysInverted")
  public static boolean hasPermission(
      final CommandSender sender, @Nullable final String permission) {
    return permission == null
        || permission.isEmpty()
        || permission.equalsIgnoreCase("none")
        || sender.hasPermission(permission);
  }

  /**
   * Reports an error in the plugin. The throwable is logged with its stack trace through the
   * plugin's logger, followed by a summary in the console. If the plugin is not set (such as after
   * it has been disabled), the error is reported under the name PluginBase and {@code disable} has
   * no effect.
   *
   * @param throwable The throwable to log, or null if there is none
   * @param description A brief description of the error
   * @param disable If the plugin should be disabled
   * @param players Any players associated with this error, a message will be sent to them
   */
  public static void error(
      @Nullable final Throwable throwable,
      final String description,
      final boolean disable,
      final CommandSender... players) {

    final JavaPlugin plugin = getPluginIfSet();
    final String name = plugin == null ? "PluginBase" : plugin.getName();

    if (throwable != null) {
      final Logger logger = plugin == null ? Logger.getLogger(name) : plugin.getLogger();
      logger.log(Level.SEVERE, description, throwable);
    }

    Text.consoleRaw("&4" + Text.CONSOLE_LINE);
    Text.consoleRaw("&cAn internal error has occurred in " + name + ".");
    Text.consoleRaw("&cDescription: &6" + description);
    Text.consoleRaw("&cContact the plugin author if you cannot fix this issue.");
    Text.consoleRaw("&4" + Text.CONSOLE_LINE);

    Arrays.stream(players)
        .filter(Player.class::isInstance)
        .forEach(p -> Text.tellRaw(p, getPlayersErrorMessage(name)));

    if (disable && plugin != null && Bukkit.getPluginManager().isPluginEnabled(plugin)) {
      Bukkit.getPluginManager().disablePlugin(plugin);
    }
  }

  private static @Nullable JavaPlugin getPluginIfSet() {
    try {
      return BaseManager.getPlugin();
    } catch (final BaseException ex) {
      return null;
    }
  }

  /**
   * Visits integers and inclusive ascending ranges in the given order. Commas separate entries and
   * whitespace around numbers is ignored, as in {@code 1, 3 - 5, 7}.
   *
   * @param str The integer sequence to parse
   * @param consumer The consumer to accept each value as it is parsed
   * @throws IllegalArgumentException If a sequence entry is invalid or a range is reversed
   */
  public static void forEachInt(final String str, final IntConsumer consumer) {
    for (final String entry : str.split(",", -1)) {
      final Integer number = Ints.tryParse(entry.strip());
      if (number != null) {
        consumer.accept(number);
        continue;
      }

      final String[] range = entry.split("-", -1);
      if (range.length == 2) {
        final Integer start = Ints.tryParse(range[0].strip());
        final Integer end = Ints.tryParse(range[1].strip());
        if (start != null && end != null && start <= end) {
          IntStream.rangeClosed(start, end).forEach(consumer);
          continue;
        }
      }
      throw new IllegalArgumentException("Invalid integer sequence: " + str);
    }
  }
}
