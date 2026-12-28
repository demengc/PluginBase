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

package dev.demeng.pluginbase.event.functional.single;

import dev.demeng.pluginbase.event.SingleSubscription;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

class BaseEventListener<T extends Event> implements SingleSubscription<T>, EventExecutor, Listener {

  private final Class<T> eventClass;
  private final EventPriority priority;

  private final BiConsumer<? super T, Throwable> exceptionConsumer;
  private final boolean handleSubclasses;

  private final Predicate<T>[] filters;
  private final BiPredicate<SingleSubscription<T>, T>[] preExpiryTests;
  private final BiPredicate<SingleSubscription<T>, T>[] midExpiryTests;
  private final BiPredicate<SingleSubscription<T>, T>[] postExpiryTests;
  private final BiConsumer<SingleSubscription<T>, ? super T>[] handlers;

  private final AtomicLong callCount = new AtomicLong(0);
  private final @Nullable AtomicLong remainingCalls;
  private final AtomicBoolean active = new AtomicBoolean(true);

  @SuppressWarnings("unchecked")
  BaseEventListener(
      final SingleSubscriptionBuilderImpl<T> builder,
      final List<BiConsumer<SingleSubscription<T>, ? super T>> handlers) {
    this.eventClass = builder.eventClass;
    this.priority = builder.priority;
    this.exceptionConsumer = builder.exceptionConsumer;
    this.remainingCalls = builder.maxCalls == 0 ? null : new AtomicLong(builder.maxCalls);
    this.handleSubclasses = builder.handleSubclasses;

    this.filters = builder.filters.toArray(new Predicate[builder.filters.size()]);
    this.preExpiryTests =
        builder.preExpiryTests.toArray(new BiPredicate[builder.preExpiryTests.size()]);
    this.midExpiryTests =
        builder.midExpiryTests.toArray(new BiPredicate[builder.midExpiryTests.size()]);
    this.postExpiryTests =
        builder.postExpiryTests.toArray(new BiPredicate[builder.postExpiryTests.size()]);
    this.handlers = handlers.toArray(new BiConsumer[handlers.size()]);
  }

  void register(final Plugin plugin) {
    Bukkit.getPluginManager()
        .registerEvent(this.eventClass, this, this.priority, this, plugin, false);
  }

  @Override
  public void execute(final Listener listener, final Event event) {
    // check we actually want this event
    if (this.handleSubclasses) {
      if (!this.eventClass.isInstance(event)) {
        return;
      }
    } else {
      if (event.getClass() != this.eventClass) {
        return;
      }
    }

    // this handler is disabled, so unregister from the event.
    if (!this.active.get()) {
      event.getHandlers().unregister(listener);
      return;
    }

    // obtain the event instance
    final T eventInstance = this.eventClass.cast(event);

    // check pre-expiry tests
    for (final BiPredicate<SingleSubscription<T>, T> test : this.preExpiryTests) {
      if (test.test(this, eventInstance)) {
        event.getHandlers().unregister(listener);
        this.active.set(false);
        return;
      }
    }

    AtomicLong reservation = null;
    try {
      // check the filters
      for (final Predicate<T> filter : this.filters) {
        if (!filter.test(eventInstance)) {
          return;
        }
      }

      // check mid-expiry tests
      for (final BiPredicate<SingleSubscription<T>, T> test : this.midExpiryTests) {
        if (test.test(this, eventInstance)) {
          event.getHandlers().unregister(listener);
          this.active.set(false);
          return;
        }
      }

      // Reserve before invoking user code without counting an unfinished call.
      if (this.remainingCalls != null) {
        if (this.remainingCalls.getAndUpdate(n -> n == 0 ? 0 : n - 1) == 0) {
          return;
        }
        reservation = this.remainingCalls;
      }

      for (final BiConsumer<SingleSubscription<T>, ? super T> handler : this.handlers) {
        handler.accept(this, eventInstance);
      }

      // increment call counter
      this.callCount.incrementAndGet();
    } catch (final Throwable t) {
      if (reservation != null) {
        reservation.incrementAndGet();
      }
      this.exceptionConsumer.accept(eventInstance, t);
    }

    // check post-expiry tests
    for (final BiPredicate<SingleSubscription<T>, T> test : this.postExpiryTests) {
      if (test.test(this, eventInstance)) {
        event.getHandlers().unregister(listener);
        this.active.set(false);
        return;
      }
    }
  }

  @Override
  public Class<T> getEventClass() {
    return this.eventClass;
  }

  @Override
  public boolean isActive() {
    return this.active.get();
  }

  @Override
  public boolean isClosed() {
    return !this.active.get();
  }

  @Override
  public long getCallCounter() {
    return this.callCount.get();
  }

  @Override
  public boolean unregister() {
    // already unregistered
    if (!this.active.getAndSet(false)) {
      return false;
    }

    // also remove the handler directly, just in case the event has a really low throughput.
    // (the event would also be unregistered next time it's called - but this obviously assumes
    // the event will be called again soon)
    HandlerList.unregisterAll(this);

    return true;
  }
}
