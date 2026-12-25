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

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/**
 * Various utilities for playing sound effects.
 *
 * <p>Vanilla sounds accept case-insensitive {@link Sound} constant names and registry keys, such as
 * {@code BLOCK_NOTE_BLOCK_PLING} and {@code minecraft:block.note_block.pling}. Unknown names are
 * logged and play nothing.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Sounds {

  /**
   * The prefix that the util will search for, used to determine if the plugin should play a vanilla
   * sound or a custom sound (such as one in a resource pack).
   */
  public static final String CUSTOM_PREFIX = "custom:";

  // Derive constant names from keys because underscores in keys like "note_block" are significant.
  private static final Map<String, NamespacedKey> SOUND_KEYS_BY_NAME =
      Registry.SOUNDS.stream()
          .map(Keyed::getKey)
          .filter(key -> NamespacedKey.MINECRAFT.equals(key.getNamespace()))
          .collect(
              Collectors.toUnmodifiableMap(
                  key -> key.getKey().replace('.', '_'), Function.identity()));

  /**
   * Play a sound to a player.
   *
   * @param player The player that should hear the sound
   * @param soundName The name of the sound, either a vanilla sound name, or a custom sound name
   *     prefixed with {@link #CUSTOM_PREFIX}
   * @param volume The volume of the sound
   * @param pitch The pitch of the sound
   */
  public static void playToPlayer(
      final Player player,
      @Nullable final String soundName,
      final float volume,
      final float pitch) {

    if (soundName == null || soundName.equalsIgnoreCase("none")) {
      return;
    }

    final String lowerName = soundName.toLowerCase(Locale.ROOT);

    if (lowerName.startsWith(CUSTOM_PREFIX)) {
      playCustomToPlayer(player, lowerName.substring(CUSTOM_PREFIX.length()), volume, pitch);
      return;
    }

    final Sound sound = resolveVanilla(soundName, lowerName);
    if (sound != null) {
      playVanillaToPlayer(player, sound, volume, pitch);
    }
  }

  /**
   * Plays the sound in the configuration section to the player.
   *
   * @param player The player that will hear the sound
   * @param section The configuration section containing the {@code sound}, and optionally its
   *     {@code volume} and {@code pitch}, which are 1 if missing
   * @throws NullPointerException If the section has no {@code sound} key; use {@code "none"} to
   *     play nothing
   */
  public static void playToPlayer(final Player player, final ConfigurationSection section) {
    playToPlayer(
        player,
        Objects.requireNonNull(section.getString("sound"), "Sound to play is null"),
        getOrOne(section, "volume"),
        getOrOne(section, "pitch"));
  }

  /**
   * Play a sound to a location.
   *
   * @param loc The location the sound will be played
   * @param soundName The name of the sound, either a vanilla sound name, or a custom sound name
   *     prefixed with {@link #CUSTOM_PREFIX}
   * @param volume The volume of the sound
   * @param pitch The pitch of the sound
   */
  public static void playToLocation(
      final Location loc, @Nullable final String soundName, final float volume, final float pitch) {

    if (soundName == null || soundName.equalsIgnoreCase("none")) {
      return;
    }

    final String lowerName = soundName.toLowerCase(Locale.ROOT);

    if (lowerName.startsWith(CUSTOM_PREFIX)) {
      playCustomToLocation(loc, lowerName.substring(CUSTOM_PREFIX.length()), volume, pitch);
      return;
    }

    final Sound sound = resolveVanilla(soundName, lowerName);
    if (sound != null) {
      playVanillaToLocation(loc, sound, volume, pitch);
    }
  }

  /**
   * Plays the sound in the configuration section to the location.
   *
   * @param loc The location to play the sound
   * @param section The configuration section containing the {@code sound}, and optionally its
   *     {@code volume} and {@code pitch}, which are 1 if missing
   * @throws NullPointerException If the section has no {@code sound} key; use {@code "none"} to
   *     play nothing
   */
  public static void playToLocation(final Location loc, final ConfigurationSection section) {
    playToLocation(
        loc,
        Objects.requireNonNull(section.getString("sound"), "Sound to play is null"),
        getOrOne(section, "volume"),
        getOrOne(section, "pitch"));
  }

  /**
   * Plays a vanilla sound to a player.
   *
   * @param player The player that will hear the sound
   * @param sound The vanilla sound to play
   * @param volume The volume of the sound
   * @param pitch The pitch of the sound
   */
  public static void playVanillaToPlayer(
      final Player player, final Sound sound, final float volume, final float pitch) {
    player.playSound(Objects.requireNonNull(player.getLocation()), sound, volume, pitch);
  }

  /**
   * Plays a custom sound to a player.
   *
   * @param player The player that will hear the sound
   * @param sound The custom sound to play
   * @param volume The volume of the sound
   * @param pitch The pitch of the sound
   */
  public static void playCustomToPlayer(
      final Player player, final String sound, final float volume, final float pitch) {
    player.playSound(Objects.requireNonNull(player.getLocation()), sound, volume, pitch);
  }

  /**
   * Plays a vanilla sound to a location.
   *
   * @param loc The location where the sound will be played
   * @param sound The vanilla sound to play
   * @param volume The volume of the sound
   * @param pitch The pitch of the sound
   */
  public static void playVanillaToLocation(
      final Location loc, final Sound sound, final float volume, final float pitch) {
    Objects.requireNonNull(loc.getWorld(), "World is null").playSound(loc, sound, volume, pitch);
  }

  /**
   * Plays a custom sound to a location.
   *
   * @param loc The location where the sound will be played
   * @param sound The custom sound to play
   * @param volume The volume of the sound
   * @param pitch The pitch of the sound
   */
  public static void playCustomToLocation(
      final Location loc, final String sound, final float volume, final float pitch) {
    Objects.requireNonNull(loc.getWorld(), "World is null").playSound(loc, sound, volume, pitch);
  }

  private static float getOrOne(final ConfigurationSection section, final String key) {
    // getDouble(key, 1) would skip the value from the configuration's defaults.
    return section.contains(key) ? (float) section.getDouble(key) : 1f;
  }

  private static @Nullable Sound resolveVanilla(final String soundName, final String lowerName) {
    NamespacedKey key = SOUND_KEYS_BY_NAME.get(lowerName);
    if (key == null && !lowerName.isEmpty()) {
      key = NamespacedKey.fromString(lowerName);
    }

    final Sound sound = key == null ? null : Registry.SOUNDS.get(key);
    if (sound == null) {
      Common.error(null, "Invalid sound: " + soundName, false);
    }
    return sound;
  }
}
