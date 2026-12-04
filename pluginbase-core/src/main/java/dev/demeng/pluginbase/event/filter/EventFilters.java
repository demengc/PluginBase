/*
 * MIT License
 *
 * Copyright (c) lucko (Luck) <luck@lucko.me>
 * Copyright (c) lucko/helper contributors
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

package dev.demeng.pluginbase.event.filter;

import java.util.Objects;
import java.util.function.Predicate;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.Location;
import org.bukkit.event.Cancellable;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerMoveEvent;

/** Defines standard event predicates for use in functional event handlers. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class EventFilters {

  /**
   * Returns a predicate which only returns true if the event isn't cancelled
   *
   * @param <T> the event type
   * @return a predicate which only returns true if the event isn't cancelled
   */
  public static <T extends Cancellable> Predicate<T> ignoreCancelled() {
    return e -> !e.isCancelled();
  }

  /**
   * Returns a predicate which only returns true if the event is cancelled
   *
   * @param <T> the event type
   * @return a predicate which only returns true if the event is cancelled
   */
  public static <T extends Cancellable> Predicate<T> ignoreNotCancelled() {
    return Cancellable::isCancelled;
  }

  /**
   * Returns a predicate which only returns true if the login is allowed
   *
   * @param <T> the event type
   * @return a predicate which only returns true if the login is allowed
   */
  public static <T extends PlayerLoginEvent> Predicate<T> ignoreDisallowedLogin() {
    return e -> e.getResult() == PlayerLoginEvent.Result.ALLOWED;
  }

  /**
   * Returns a predicate which only returns true if the login is allowed
   *
   * @param <T> the event type
   * @return a predicate which only returns true if the login is allowed
   */
  public static <T extends AsyncPlayerPreLoginEvent> Predicate<T> ignoreDisallowedPreLogin() {
    return e -> e.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED;
  }

  /**
   * Returns a predicate which only returns true if the player has moved over a block
   *
   * @param <T> the event type
   * @return a predicate which only returns true if the player has moved over a block
   */
  public static <T extends PlayerMoveEvent> Predicate<T> ignoreSameBlock() {
    return e -> {
      final Location from = e.getFrom();
      final Location to = e.getTo();
      return to != null
          && (from.getBlockX() != to.getBlockX()
              || from.getBlockZ() != to.getBlockZ()
              || from.getBlockY() != to.getBlockY()
              || !Objects.equals(from.getWorld(), to.getWorld()));
    };
  }

  /**
   * Returns a predicate which only returns true if the player has moved over a block, not including
   * movement directly up and down. (so jumping wouldn't return true)
   *
   * @param <T> the event type
   * @return a predicate which only returns true if the player has moved across a block border
   */
  public static <T extends PlayerMoveEvent> Predicate<T> ignoreSameBlockAndY() {
    return e -> {
      final Location from = e.getFrom();
      final Location to = e.getTo();
      return to != null
          && (from.getBlockX() != to.getBlockX()
              || from.getBlockZ() != to.getBlockZ()
              || !Objects.equals(from.getWorld(), to.getWorld()));
    };
  }

  /**
   * Returns a predicate which only returns true if the player has moved over a chunk border
   *
   * @param <T> the event type
   * @return a predicate which only returns true if the player has moved over a chunk border
   */
  public static <T extends PlayerMoveEvent> Predicate<T> ignoreSameChunk() {
    return e -> {
      final Location from = e.getFrom();
      final Location to = e.getTo();
      return to != null
          && ((from.getBlockX() >> 4) != (to.getBlockX() >> 4)
              || (from.getBlockZ() >> 4) != (to.getBlockZ() >> 4)
              || !Objects.equals(from.getWorld(), to.getWorld()));
    };
  }

  /**
   * Returns a predicate which only returns true if the player has the given permission
   *
   * @param permission the permission
   * @param <T> the event type
   * @return a predicate which only returns true if the player has the given permission
   */
  public static <T extends PlayerEvent> Predicate<T> playerHasPermission(final String permission) {
    return e -> e.getPlayer().hasPermission(permission);
  }
}
