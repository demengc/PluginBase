package dev.demeng.pluginbase.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.Events;
import dev.demeng.pluginbase.plugin.BasePlugin;
import dev.demeng.pluginbase.redis.event.AsyncRedisMessageReceiveEvent;
import dev.demeng.pluginbase.redis.event.RedisMessageReceiveEvent;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.CommandArguments;
import redis.clients.jedis.Connection;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.exceptions.JedisConnectionException;

@PluginBaseTest
class RedisSubscriptionTest {

  private static final long TIMEOUT_MILLIS = 10_000;

  private final List<Thread> workers = new CopyOnWriteArrayList<>();
  private final Executor executor =
      runnable -> {
        final Thread thread = new Thread(runnable, "redis-subscription-test");
        thread.setDaemon(true);
        this.workers.add(thread);
        thread.start();
      };

  private RedisClient client;
  private Supplier<Connection> connections;
  private Redis redis;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    this.connections = mock(Supplier.class);
    this.client = mock(RedisClient.class);
  }

  @AfterEach
  void tearDown() throws InterruptedException {
    if (this.redis != null) {
      this.redis.close();
    }

    for (final Thread worker : this.workers) {
      worker.join(TIMEOUT_MILLIS);
    }
  }

  @Test
  void message_firesAsyncEventThenSyncEventOnMainThread(final TestServerMock server) {
    final FakeServerConnection connection = new FakeServerConnection();
    when(this.connections.get()).thenReturn(connection.mock);
    final List<String> received = new CopyOnWriteArrayList<>();
    Events.subscribe(AsyncRedisMessageReceiveEvent.class)
        .handler(event -> received.add("async " + event.getSenderId() + " " + event.getMessage()));
    Events.subscribe(RedisMessageReceiveEvent.class)
        .handler(
            event -> received.add("sync " + event.getMessage() + " " + Bukkit.isPrimaryThread()));

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a");
    awaitUntil(() -> connection.subscribed().equals(Set.of("a")));
    connection.deliver("a", MessageTransferObject.of("other", "hello", 42L).toJson());
    connection.deliver("a", "not json");
    connection.deliver("a", MessageTransferObject.of("other", "last", 43L).toJson());
    server.tickUntil(() -> received.contains("sync last true"));

    assertThat(received)
        .containsExactlyInAnyOrder(
            "async other hello", "sync hello true", "async other last", "sync last true");
    assertThat(received.indexOf("async other hello"))
        .isLessThan(received.indexOf("sync hello true"));
  }

  @Test
  void unsubscribe_allChannels_stopsWorkerWithoutResubscribing() throws InterruptedException {
    final FakeServerConnection connection = new FakeServerConnection();
    when(this.connections.get()).thenReturn(connection.mock);

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a", "b");
    awaitUntil(() -> connection.subscribed().equals(Set.of("a", "b")));

    this.redis.unsubscribe("a", "b");

    assertThat(this.workers).hasSize(1);
    this.workers.get(0).join(TIMEOUT_MILLIS);
    assertThat(this.workers.get(0).isAlive()).isFalse();
    assertThat(connection.subscribed()).isEmpty();
    assertThat(connection.commands()).containsExactly("SUBSCRIBE [a, b]", "UNSUBSCRIBE [a, b]");
    verify(this.connections, times(1)).get();
    assertThat(this.redis.isSubscribed("a")).isFalse();
    assertThat(this.redis.isSubscribed("b")).isFalse();
  }

  @Test
  void subscribe_afterWorkerStopped_startsNewWorker() throws InterruptedException {
    final FakeServerConnection first = new FakeServerConnection();
    final FakeServerConnection second = new FakeServerConnection();
    when(this.connections.get()).thenReturn(first.mock, second.mock);

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a");
    awaitUntil(() -> first.subscribed().equals(Set.of("a")));
    this.redis.unsubscribe("a");
    this.workers.get(0).join(TIMEOUT_MILLIS);

    assertThat(this.redis.subscribe("c")).isTrue();

    awaitUntil(() -> second.subscribed().equals(Set.of("c")));
    assertThat(this.workers).hasSize(2);
    assertThat(this.redis.isSubscribed("a")).isFalse();
    assertThat(this.redis.isSubscribed("c")).isTrue();
  }

  @Test
  void reconnect_afterPartialChanges_resubscribesOnlyCurrentChannels() {
    final FakeServerConnection first = new FakeServerConnection();
    final FakeServerConnection second = new FakeServerConnection();
    when(this.connections.get()).thenReturn(first.mock, second.mock);

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a", "b");
    awaitUntil(() -> first.subscribed().equals(Set.of("a", "b")));

    this.redis.subscribe("c");
    this.redis.unsubscribe("a");
    awaitUntil(() -> first.subscribed().equals(Set.of("b", "c")));

    first.drop();

    awaitUntil(() -> second.subscribed().equals(Set.of("b", "c")));
    assertThat(second.commands()).containsExactly("SUBSCRIBE [b, c]");
    assertThat(this.workers).hasSize(1);
    assertThat(this.redis.isSubscribed("a")).isFalse();
    assertThat(this.redis.isSubscribed("b")).isTrue();
    assertThat(this.redis.isSubscribed("c")).isTrue();
  }

  @Test
  void unsubscribe_whenWriteFailsWhileReading_reconnectsWithRemainingChannels() {
    final FakeServerConnection first = new FakeServerConnection();
    final FakeServerConnection second = new FakeServerConnection();
    when(this.connections.get()).thenReturn(first.mock, second.mock);

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a", "b");
    // Both confirmations have been processed and the worker is waiting for another reply.
    verify(first.mock, timeout(TIMEOUT_MILLIS).times(3)).getUnflushedObject();
    doThrow(new JedisConnectionException("Write failed"))
        .when(first.mock)
        .sendCommand(any(CommandArguments.class));

    this.redis.unsubscribe("a");

    awaitUntil(() -> second.subscribed().equals(Set.of("b")));
    verify(first.mock).close();
    assertThat(this.workers).hasSize(1);
  }

  @Test
  void subscribeError_otherThanDrop_discardsConnectionAndResubscribes() {
    final FakeServerConnection first = new FakeServerConnection();
    final FakeServerConnection second = new FakeServerConnection();
    when(this.connections.get()).thenReturn(first.mock, second.mock);

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a");
    awaitUntil(() -> first.subscribed().equals(Set.of("a")));

    first.sendUnknownReply();

    awaitUntil(() -> second.subscribed().equals(Set.of("a")));
    verify(first.mock).close();
    verify(second.mock, never()).close();
  }

  @Test
  void close_whenServerNeverReplies_dropsConnectionAndStopsWorker() throws InterruptedException {
    final FakeServerConnection connection = new FakeServerConnection();
    connection.holdReplies();
    when(this.connections.get()).thenReturn(connection.mock);

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a");
    awaitUntil(() -> connection.commands().equals(List.of("SUBSCRIBE [a]")));

    this.redis.close();

    this.workers.get(0).join(TIMEOUT_MILLIS);
    assertThat(this.workers.get(0).isAlive()).isFalse();
  }

  @Test
  void close_whileConnecting_closesConnectionWithoutSubscribing() throws InterruptedException {
    final FakeServerConnection connection = new FakeServerConnection();
    final CountDownLatch connecting = new CountDownLatch(1);
    final CountDownLatch closed = new CountDownLatch(1);
    when(this.connections.get())
        .thenAnswer(invocation -> {
          connecting.countDown();
          closed.await();
          return connection.mock;
        });

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a");
    connecting.await();
    this.redis.close();
    closed.countDown();

    this.workers.get(0).join(TIMEOUT_MILLIS);
    assertThat(this.workers.get(0).isAlive()).isFalse();
    assertThat(connection.commands()).isEmpty();
    verify(connection.mock).close();
  }

  @Test
  void close_whileWaitingToReconnect_stopsWorkerImmediately() throws InterruptedException {
    when(this.connections.get()).thenThrow(new JedisConnectionException("Server unavailable"));

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a");
    awaitUntil(() -> this.workers.get(0).getState() == Thread.State.TIMED_WAITING);
    this.redis.close();

    this.workers.get(0).join(1000);
    assertThat(this.workers.get(0).isAlive()).isFalse();
  }

  @Test
  void interruptedWorker_closesConnectionThatIsStillSubscribed() throws InterruptedException {
    final FakeServerConnection connection = new FakeServerConnection();
    when(this.connections.get()).thenReturn(connection.mock);
    // Jedis checks for an interrupt between replies, and then ends the loop without an error.
    Events.subscribe(AsyncRedisMessageReceiveEvent.class)
        .handler(event -> Thread.currentThread().interrupt());

    this.redis = new Redis("server", this.client, this.connections, this.executor, "a");
    awaitUntil(() -> connection.subscribed().equals(Set.of("a")));
    connection.deliver("a", MessageTransferObject.of("other", "hello", 42L).toJson());

    this.workers.get(0).join(TIMEOUT_MILLIS);
    assertThat(this.workers.get(0).isAlive()).isFalse();
    assertThat(connection.subscribed()).containsExactly("a");
    verify(connection.mock).close();
  }

  @Test
  void onMessage_withIncompleteEnvelope_logsTruncatedPayloadWithoutDispatching(
      final BasePlugin plugin) {
    final List<String> warnings = new CopyOnWriteArrayList<>();
    final Handler handler =
        new Handler() {
          @Override
          public void publish(final LogRecord logRecord) {
            warnings.add(logRecord.getMessage());
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    final Logger logger = plugin.getLogger();
    logger.addHandler(handler);

    try {
      final FakeServerConnection connection = new FakeServerConnection();
      when(this.connections.get()).thenReturn(connection.mock);
      this.redis = new Redis("server", this.client, this.connections, this.executor, "a");
      awaitUntil(() -> connection.subscribed().equals(Set.of("a")));

      final String payload = "{\"serverId\":\"s\",\"padding\":\"" + "x".repeat(1000) + "\"}";
      connection.deliver("a", payload);

      awaitUntil(() -> warnings.stream().anyMatch(w -> w.startsWith("Failed to read")));
      assertThat(warnings)
          .filteredOn(w -> w.startsWith("Failed to read"))
          .singleElement()
          .satisfies(w -> assertThat(w).hasSizeLessThan(400).endsWith("... (1029 characters)"));
    } finally {
      logger.removeHandler(handler);
    }
  }

  private static void awaitUntil(final BooleanSupplier condition) {
    final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MILLIS);

    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        fail("Condition not met within " + TIMEOUT_MILLIS + " ms");
      }

      try {
        Thread.sleep(10);
      } catch (final InterruptedException ex) {
        Thread.currentThread().interrupt();
        fail("Interrupted while waiting");
      }
    }
  }

  /**
   * Mocked Jedis connection that answers SUBSCRIBE and UNSUBSCRIBE the way a Redis server does and
   * records the commands it receives.
   */
  private static final class FakeServerConnection {

    private static final Object DROP = new Object();

    private final Connection mock = mock(Connection.class);
    private final BlockingQueue<Object> replies = new LinkedBlockingQueue<>();
    private final Set<String> subscribed = new LinkedHashSet<>();
    private final List<String> commands = new ArrayList<>();
    private List<Object> held;

    private FakeServerConnection() {
      doAnswer(
              invocation -> {
                this.handle(invocation.getArgument(0));
                return null;
              })
          .when(this.mock)
          .sendCommand(any(CommandArguments.class));

      try {
        doAnswer(
                invocation -> {
                  this.drop();
                  return null;
                })
            .when(this.mock)
            .forceDisconnect();
      } catch (final IOException ex) {
        throw new UncheckedIOException(ex);
      }

      when(this.mock.getUnflushedObject())
          .thenAnswer(invocation -> {
            final Object reply = this.replies.take();
            if (reply == DROP) {
              throw new JedisConnectionException("Connection dropped");
            }
            return reply;
          });
    }

    private synchronized void handle(final CommandArguments args) {
      final String command = decode(args.get(0).getRaw());
      final List<String> channels = new ArrayList<>();

      for (int i = 1; i < args.size(); i++) {
        channels.add(decode(args.get(i).getRaw()));
      }

      this.commands.add(command + " " + channels);

      if ("SUBSCRIBE".equals(command)) {
        for (final String channel : channels) {
          this.subscribed.add(channel);
          this.reply("subscribe", channel);
        }
      } else if ("UNSUBSCRIBE".equals(command)) {
        final List<String> targets =
            channels.isEmpty() ? new ArrayList<>(this.subscribed) : channels;

        if (targets.isEmpty()) {
          this.reply("unsubscribe", null);
        }

        for (final String channel : targets) {
          this.subscribed.remove(channel);
          this.reply("unsubscribe", channel);
        }
      }
    }

    private void reply(final String kind, final String channel) {
      final Object reply =
          Arrays.asList(
              encode(kind),
              channel == null ? null : encode(channel),
              (long) this.subscribed.size());

      if (this.held == null) {
        this.replies.add(reply);
      } else {
        this.held.add(reply);
      }
    }

    private void deliver(final String channel, final String payload) {
      this.replies.add(Arrays.asList(encode("message"), encode(channel), encode(payload)));
    }

    private void drop() {
      this.replies.add(DROP);
    }

    /** Sends a reply that Jedis rejects without treating the connection as dropped. */
    private void sendUnknownReply() {
      this.replies.add(Arrays.asList(encode("bogus"), null, 0L));
    }

    /** Withholds the replies to all further commands. */
    private synchronized void holdReplies() {
      this.held = new ArrayList<>();
    }

    private synchronized Set<String> subscribed() {
      return new LinkedHashSet<>(this.subscribed);
    }

    private synchronized List<String> commands() {
      return new ArrayList<>(this.commands);
    }

    private static byte[] encode(final String value) {
      return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String decode(final byte[] value) {
      return new String(value, StandardCharsets.UTF_8);
    }
  }
}
