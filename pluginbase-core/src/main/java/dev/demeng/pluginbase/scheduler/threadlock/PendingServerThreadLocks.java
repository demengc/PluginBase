/*
 * This file is part of helper, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) lucko/helper contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package dev.demeng.pluginbase.scheduler.threadlock;

import java.util.HashSet;
import java.util.Set;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.VisibleForTesting;

/**
 * Tracks {@link ServerThreadLock}s that are waiting for the main thread.
 *
 * <p>Once a plugin starts disabling, the main thread stays in its disable logic until the server
 * scheduler drops the plugin's queued tasks, so a lock that is still waiting can never be obtained.
 * {@link #failAll()} makes those waits fail instead of blocking their threads forever.
 */
@ApiStatus.Internal
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PendingServerThreadLocks {

  private static final Set<ServerThreadLockImpl> PENDING = new HashSet<>();

  static synchronized void add(final JavaPlugin plugin, final ServerThreadLockImpl lock) {
    // Bukkit clears the enabled flag before onDisable calls failAll. Sharing its monitor ensures
    // that a registration either joins that batch or sees the disabled plugin.
    if (!plugin.isEnabled()) {
      throw new IllegalStateException(
          "Cannot obtain the server thread while the plugin is disabled.");
    }
    PENDING.add(lock);
  }

  static synchronized void remove(final ServerThreadLockImpl lock) {
    PENDING.remove(lock);
  }

  @VisibleForTesting
  static synchronized int count() {
    return PENDING.size();
  }

  /**
   * Makes every waiting {@link ServerThreadLock#obtain()} call throw an {@link
   * IllegalStateException}. Locks that are already held are not affected.
   */
  public static synchronized void failAll() {
    PENDING.forEach(ServerThreadLockImpl::fail);
    PENDING.clear();
  }
}
