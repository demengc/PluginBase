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

package dev.demeng.pluginbase.event.functional.merged;

import com.google.common.collect.ImmutableMap;
import com.google.common.reflect.TypeToken;
import dev.demeng.pluginbase.event.MergedSubscription;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

class BaseMergedEventListener<T> implements MergedSubscription<T>, EventExecutor, Listener {

  private final TypeToken<T> handledClass;
  private final Map<Class<? extends Event>, MergedHandlerMapping<T, ? extends Event>> mappings;

  private final BiConsumer<? super Event, Throwable> exceptionConsumer;

  private final Predicate<T>[] filters;
  private final BiPredicate<MergedSubscription<T>, T>[] preExpiryTests;
  private final BiPredicate<MergedSubscription<T>, T>[] midExpiryTests;
  private final BiPredicate<MergedSubscription<T>, T>[] postExpiryTests;
  private final BiConsumer<MergedSubscription<T>, ? super T>[] handlers;

  private final AtomicLong callCount = new AtomicLong(0);
  private final @Nullable AtomicLong remainingCalls;
  private final AtomicBoolean active = new AtomicBoolean(true);

  @SuppressWarnings("unchecked")
  BaseMergedEventListener(
      final MergedSubscriptionBuilderImpl<T> builder,
      final List<BiConsumer<MergedSubscription<T>, ? super T>> handlers) {
    this.handledClass = builder.handledClass;
    this.mappings = ImmutableMap.copyOf(builder.mappings);
    this.exceptionConsumer = builder.exceptionConsumer;
    this.remainingCalls = builder.maxCalls == 0 ? null : new AtomicLong(builder.maxCalls);

    this.filters = builder.filters.toArray(new Predicate[builder.filters.size()]);
    this.preExpiryTests =
        builder.preExpiryTests.toArray(new BiPredicate[builder.preExpiryTests.size()]);
    this.midExpiryTests =
        builder.midExpiryTests.toArray(new BiPredicate[builder.midExpiryTests.size()]);
    this.postExpiryTests =
        builder.postExpiryTests.toArray(new BiPredicate[builder.postExpiryTests.size()]);
    this.handlers = handlers.toArray(new BiConsumer[handlers.size()]);
  }

  @SuppressWarnings("ReferenceEquality") // Throwable rejects self-suppression by identity.
  void register(final Plugin plugin) {
    final Map<Class<? extends Event>, EventPriority> registrations = new LinkedHashMap<>();

    for (final Map.Entry<Class<? extends Event>, MergedHandlerMapping<T, ? extends Event>> ent :
        this.mappings.entrySet()) {
      final Class<? extends Event> type = ent.getKey();
      final Class<? extends Event> registrationType = getRegistrationClass(type);
      final EventPriority priority = ent.getValue().getPriority();

      final EventPriority existing = registrations.putIfAbsent(registrationType, priority);
      if (existing != null && existing != priority) {
        throw new RuntimeException(
            "Unable to register the same event with different priorities: "
                + type
                + " --> "
                + registrationType);
      }
    }

    try {
      registrations.forEach((registrationType, priority) ->
          Bukkit.getPluginManager()
              .registerEvent(registrationType, this, priority, this, plugin, false));
    } catch (final RuntimeException | Error failure) {
      try {
        unregister();
      } catch (final RuntimeException | Error cleanupFailure) {
        if (cleanupFailure != failure) {
          failure.addSuppressed(cleanupFailure);
        }
      }
      throw failure;
    }
  }

  @Override
  public void execute(final Listener listener, final Event event) {
    final MergedHandlerMapping<T, ? extends Event> mapping = this.mappings.get(event.getClass());
    if (mapping == null) {
      return;
    }

    final Function<Object, T> function = mapping.getFunction();

    // this handler is disabled, so unregister from the event.
    if (!this.active.get()) {
      event.getHandlers().unregister(listener);
      return;
    }

    // obtain the handled instance
    final T handledInstance = function.apply(event);

    // check pre-expiry tests
    for (final BiPredicate<MergedSubscription<T>, T> test : this.preExpiryTests) {
      if (test.test(this, handledInstance)) {
        unregister();
        return;
      }
    }

    AtomicLong reservation = null;
    try {
      // check the filters
      for (final Predicate<T> filter : this.filters) {
        if (!filter.test(handledInstance)) {
          return;
        }
      }

      // check mid-expiry tests
      for (final BiPredicate<MergedSubscription<T>, T> test : this.midExpiryTests) {
        if (test.test(this, handledInstance)) {
          unregister();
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

      for (final BiConsumer<MergedSubscription<T>, ? super T> handler : this.handlers) {
        handler.accept(this, handledInstance);
      }

      // increment call counter
      this.callCount.incrementAndGet();
    } catch (final Throwable t) {
      if (reservation != null) {
        reservation.incrementAndGet();
      }
      this.exceptionConsumer.accept(event, t);
    }

    // check post-expiry tests
    for (final BiPredicate<MergedSubscription<T>, T> test : this.postExpiryTests) {
      if (test.test(this, handledInstance)) {
        unregister();
        return;
      }
    }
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
    final boolean wasActive = this.active.getAndSet(false);

    HandlerList.unregisterAll(this);

    return wasActive;
  }

  @Override
  public Class<? super T> getHandledClass() {
    return this.handledClass.getRawType();
  }

  @Override
  public Set<Class<? extends Event>> getEventClasses() {
    return this.mappings.keySet();
  }

  @SuppressWarnings("ReturnValueIgnored")
  private static Class<? extends Event> getRegistrationClass(final Class<? extends Event> clazz) {
    try {
      clazz.getDeclaredMethod("getHandlerList");
      return clazz;
    } catch (final NoSuchMethodException var2) {
      if (clazz.getSuperclass() != null
          && !clazz.getSuperclass().equals(Event.class)
          && Event.class.isAssignableFrom(clazz.getSuperclass())) {
        return getRegistrationClass(clazz.getSuperclass().asSubclass(Event.class));
      } else {
        throw new IllegalPluginAccessException(
            "Unable to find handler list for event " + clazz.getName() + ".");
      }
    }
  }
}
