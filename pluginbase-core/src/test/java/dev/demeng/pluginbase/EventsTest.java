package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import dev.demeng.pluginbase.event.MergedSubscription;
import dev.demeng.pluginbase.event.SingleSubscription;
import dev.demeng.pluginbase.event.filter.EventFilters;
import dev.demeng.pluginbase.plugin.BasePlugin;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Bukkit;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class EventsTest {

  @Test
  void subscribe_handlesOnlyEventsPassingFilters() {
    final List<String> handled = new ArrayList<>();
    Events.subscribe(TestEvent.class)
        .filter(event -> !event.value.startsWith("skip"))
        .handler(event -> handled.add(event.value));

    Events.call(new TestEvent("a"));
    Events.call(new TestEvent("skip-b"));
    Events.call(new TestEvent("c"));

    assertThat(handled).containsExactly("a", "c");
  }

  @Test
  void subscribe_ignoresSubclassesUnlessAsked() {
    final List<String> exact = new ArrayList<>();
    final List<String> withSubclasses = new ArrayList<>();
    Events.subscribe(TestEvent.class).handler(event -> exact.add(event.value));
    Events.subscribe(TestEvent.class)
        .handleSubclasses()
        .handler(event -> withSubclasses.add(event.value));

    Events.call(new TestEvent("parent"));
    Events.call(new ChildEvent("child"));

    assertThat(exact).containsExactly("parent");
    assertThat(withSubclasses).containsExactly("parent", "child");
  }

  @Test
  void expireAfter_unregistersOnceCallLimitIsReached() {
    final AtomicInteger calls = new AtomicInteger();
    final SingleSubscription<TestEvent> subscription =
        Events.subscribe(TestEvent.class).expireAfter(2).handler(event -> calls.incrementAndGet());

    Events.call(new TestEvent("1"));
    Events.call(new TestEvent("2"));
    Events.call(new TestEvent("3"));

    assertThat(calls).hasValue(2);
    assertThat(subscription.isActive()).isFalse();
    assertThat(subscription.getCallCounter()).isEqualTo(2);
  }

  @Test
  void expireAfter_reservesTheLastCallAndReleasesItOnFailure() {
    final List<String> handled = new ArrayList<>();
    final List<Long> counts = new ArrayList<>();
    final AtomicReference<Throwable> caught = new AtomicReference<>();
    final RuntimeException failure = new IllegalStateException("boom");
    final SingleSubscription<TestEvent> subscription =
        Events.subscribe(TestEvent.class)
            .expireAfter(1)
            .exceptionConsumer((event, ex) -> caught.set(ex))
            .biHandler((sub, event) -> {
              handled.add(event.value);
              counts.add(sub.getCallCounter());
              if (event.value.equals("outer")) {
                Events.call(new TestEvent("nested"));
                throw failure;
              }
            });

    Events.call(new TestEvent("outer"));

    assertThat(caught).hasValue(failure);
    assertThat(subscription.isActive()).isTrue();
    assertThat(subscription.getCallCounter()).isZero();

    Events.call(new TestEvent("retry"));

    assertThat(handled).containsExactly("outer", "retry");
    assertThat(counts).containsExactly(0L, 0L);
    assertThat(subscription.getCallCounter()).isOne();
    assertThat(subscription.isClosed()).isTrue();
  }

  @Test
  void expireIf_unregistersWhenPredicateMatches() {
    final List<String> handled = new ArrayList<>();
    final SingleSubscription<TestEvent> subscription =
        Events.subscribe(TestEvent.class)
            .expireIf(event -> event.value.equals("stop"))
            .handler(event -> handled.add(event.value));

    Events.call(new TestEvent("a"));
    Events.call(new TestEvent("stop"));
    Events.call(new TestEvent("b"));

    assertThat(handled).containsExactly("a");
    assertThat(subscription.isClosed()).isTrue();
  }

  @Test
  void unregister_stopsHandlingAndReportsWhetherItWasActive(final BasePlugin plugin) {
    final AtomicInteger calls = new AtomicInteger();
    final SingleSubscription<TestEvent> subscription =
        Events.subscribe(TestEvent.class).handler(event -> calls.incrementAndGet());

    assertThat(subscription.unregister()).isTrue();
    assertThat(subscription.unregister()).isFalse();
    assertThat(listenersOf(plugin, TestEvent.getHandlerList())).isEmpty();
    Events.call(new TestEvent("a"));

    assertThat(calls).hasValue(0);
  }

  @Test
  void handlerException_goesToExceptionConsumerAndOtherHandlersStillRun() {
    final RuntimeException failure = new IllegalStateException("boom");
    final AtomicReference<Throwable> caught = new AtomicReference<>();
    final AtomicInteger otherCalls = new AtomicInteger();
    Events.subscribe(TestEvent.class)
        .exceptionConsumer((event, ex) -> caught.set(ex))
        .handler(event -> {
          throw failure;
        });
    Events.subscribe(TestEvent.class).handler(event -> otherCalls.incrementAndGet());

    Events.call(new TestEvent("a"));

    assertThat(caught).hasValue(failure);
    assertThat(otherCalls).hasValue(1);
  }

  @Test
  void handlerException_isReportedToConsoleByDefault(final TestServerMock server) {
    Events.subscribe(TestEvent.class)
        .handler(event -> {
          throw new IllegalStateException("boom");
        });

    Events.call(new TestEvent("a"));

    assertThat(server.drainConsole())
        .anyMatch(line -> line.contains("Error whilst handling event."));
  }

  @Test
  void ignoreCancelledFilter_skipsCancelledEvents() {
    final List<String> handled = new ArrayList<>();
    Events.subscribe(TestEvent.class, EventPriority.HIGH)
        .filter(EventFilters.ignoreCancelled())
        .handler(event -> handled.add(event.value));
    Events.subscribe(TestEvent.class, EventPriority.LOW)
        .filter(event -> event.value.equals("cancel-me"))
        .handler(event -> event.setCancelled(true));

    Events.call(new TestEvent("a"));
    Events.call(new TestEvent("cancel-me"));

    assertThat(handled).containsExactly("a");
  }

  @Test
  void merge_handlesEachBoundEventThroughOneHandler() {
    final List<String> handled = new ArrayList<>();
    final MergedSubscription<TestEvent> subscription =
        Events.merge(TestEvent.class, ChildEvent.class, OtherChildEvent.class)
            .handler(event -> handled.add(event.value));

    Events.call(new ChildEvent("child"));
    Events.call(new OtherChildEvent("other"));
    Events.call(new TestEvent("unbound parent"));

    assertThat(handled).containsExactly("child", "other");
    assertThat(subscription.getEventClasses())
        .containsExactlyInAnyOrder(ChildEvent.class, OtherChildEvent.class);
  }

  @Test
  void merge_mapsDifferentEventsToCommonValue() {
    final List<String> handled = new ArrayList<>();
    Events.merge(String.class)
        .bindEvent(TestEvent.class, event -> "test:" + event.value)
        .bindEvent(UnrelatedEvent.class, event -> "unrelated:" + event.number)
        .handler(handled::add);

    Events.call(new TestEvent("a"));
    Events.call(new UnrelatedEvent(7));

    assertThat(handled).containsExactly("test:a", "unrelated:7");
  }

  @Test
  void merge_rejectsSameHandlerListAtDifferentPrioritiesAndRegistersNothing(
      final BasePlugin plugin) {
    assertThatThrownBy(() ->
            Events.merge(String.class)
                .bindEvent(ChildEvent.class, EventPriority.LOW, event -> event.value)
                .bindEvent(OtherChildEvent.class, EventPriority.HIGH, event -> event.value)
                .handler(value -> {}))
        .hasMessageContaining("different priorities");

    assertThat(listenersOf(plugin, TestEvent.getHandlerList())).isEmpty();
  }

  @Test
  void merge_rollsBackIfSecondRegistrationFails(
      final BasePlugin plugin, final TestServerMock server) {
    final PluginManager manager = mock(PluginManager.class);
    final var failure = new IllegalPluginAccessException("Plugin disabled");
    doAnswer(delegatesTo(server.getPluginManager()))
        .doThrow(failure)
        .when(manager)
        .registerEvent(any(), any(), any(), any(), any(), anyBoolean());

    try (var bukkit = mockStatic(Bukkit.class)) {
      bukkit.when(Bukkit::getPluginManager).thenReturn(manager);
      assertThatThrownBy(() ->
              Events.merge(Event.class, TestEvent.class, UnrelatedEvent.class).handler(event -> {}))
          .isSameAs(failure);
    }

    assertThat(listenersOf(plugin, TestEvent.getHandlerList())).isEmpty();
    assertThat(listenersOf(plugin, UnrelatedEvent.getHandlerList())).isEmpty();
  }

  @Test
  void merge_nestedEventsShareTheCallLimitAcrossBindings() {
    final List<Event> handled = new ArrayList<>();
    final TestEvent outer = new TestEvent("outer");
    final UnrelatedEvent nested = new UnrelatedEvent(1);
    final MergedSubscription<Event> subscription =
        Events.merge(Event.class, TestEvent.class, UnrelatedEvent.class)
            .expireAfter(2)
            .expireAfter(3)
            .handler(event -> {
              handled.add(event);
              if (event instanceof TestEvent) {
                Events.call(nested);
                Events.call(new UnrelatedEvent(2));
              }
            });

    Events.call(outer);

    assertThat(handled).containsExactly(outer, nested);
    assertThat(subscription.getCallCounter()).isEqualTo(2);
    assertThat(subscription.isClosed()).isTrue();
  }

  @Test
  void merge_expiry_unregistersFromEveryBoundEvent(final BasePlugin plugin) {
    final MergedSubscription<Object> subscription =
        Events.merge(Object.class)
            .bindEvent(TestEvent.class, event -> event)
            .bindEvent(UnrelatedEvent.class, event -> event)
            .expireAfter(1)
            .handler(value -> {});

    Events.call(new TestEvent("a"));

    assertThat(subscription.isActive()).isFalse();
    assertThat(listenersOf(plugin, TestEvent.getHandlerList())).isEmpty();
    assertThat(listenersOf(plugin, UnrelatedEvent.getHandlerList())).isEmpty();
  }

  @Test
  void callSyncAndJoin_returnsEventAfterHandlersRan() {
    Events.subscribe(TestEvent.class).handler(event -> event.setCancelled(true));

    assertThat(Events.callSyncAndJoin(new TestEvent("a")).isCancelled()).isTrue();
  }

  private static List<RegisteredListener> listenersOf(
      final BasePlugin plugin, final HandlerList handlers) {
    return Arrays.stream(handlers.getRegisteredListeners())
        .filter(listener -> listener.getPlugin() == plugin)
        .toList();
  }

  static class TestEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    final String value;
    private boolean cancelled;

    TestEvent(final String value) {
      this.value = value;
    }

    public static HandlerList getHandlerList() {
      return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
      return HANDLERS;
    }

    @Override
    public boolean isCancelled() {
      return cancelled;
    }

    @Override
    public void setCancelled(final boolean cancel) {
      this.cancelled = cancel;
    }
  }

  static class ChildEvent extends TestEvent {

    ChildEvent(final String value) {
      super(value);
    }
  }

  static class OtherChildEvent extends TestEvent {

    OtherChildEvent(final String value) {
      super(value);
    }
  }

  static class UnrelatedEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    final int number;

    UnrelatedEvent(final int number) {
      this.number = number;
    }

    public static HandlerList getHandlerList() {
      return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
      return HANDLERS;
    }
  }
}
