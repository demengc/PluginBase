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

import com.google.common.util.concurrent.Uninterruptibles;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.promise.ThreadContext;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

final class ServerThreadLockImpl implements ServerThreadLock {

  // used to mark when the main thread has been obtained and blocked, or the wait has failed
  private final CountDownLatch obtainedSignal = new CountDownLatch(1);

  // used to mark when the lock is closed
  private final CountDownLatch doneSignal = new CountDownLatch(1);

  // set by whichever of signal() and fail() runs first, so a failed wait never blocks the main
  // thread
  private final AtomicBoolean settled = new AtomicBoolean();

  private volatile boolean failed;

  ServerThreadLockImpl() {
    // already sync - just countdown on obtained & return
    if (ThreadContext.forCurrentThread() == ThreadContext.SYNC) {
      this.obtainedSignal.countDown();
      return;
    }

    final JavaPlugin plugin = BaseManager.getPlugin();
    PendingServerThreadLocks.add(plugin, this);
    try {
      if (Bukkit.getScheduler().scheduleSyncDelayedTask(plugin, this::signal) == -1) {
        throw new IllegalStateException("Failed to schedule the server thread lock.");
      }

      // returning early would let the caller run without holding the server thread
      Uninterruptibles.awaitUninterruptibly(this.obtainedSignal);
    } finally {
      PendingServerThreadLocks.remove(this);
    }

    if (this.failed) {
      throw new IllegalStateException(
          "The plugin was disabled before the server thread lock was obtained.");
    }
  }

  @Override
  public void close() {
    // mark that the work has been completed, and unblock the main thread
    this.doneSignal.countDown();
  }

  void fail() {
    if (this.settled.compareAndSet(false, true)) {
      this.failed = true;
      this.obtainedSignal.countDown();
    }
  }

  private void signal() {
    if (!this.settled.compareAndSet(false, true)) {
      return;
    }

    // we're on the main thread now
    // firstly, countdown the obtained latched so the blocked code can start to execute
    this.obtainedSignal.countDown();

    // then block the main thread & wait for the executed code to run
    try {
      this.doneSignal.await();
    } catch (final InterruptedException e) {
      BaseManager.getLogger()
          .log(Level.WARNING, "Interrupted while the server thread was locked", e);
      Thread.currentThread().interrupt();
    }
  }
}
