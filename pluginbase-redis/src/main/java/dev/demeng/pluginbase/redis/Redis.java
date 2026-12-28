/*
 * MIT License
 *
 * Copyright (c) 2022 Jiří Apjár
 * Copyright (c) 2022 Filip Zeman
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

package dev.demeng.pluginbase.redis;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.Schedulers;
import dev.demeng.pluginbase.redis.event.AsyncRedisMessageReceiveEvent;
import dev.demeng.pluginbase.redis.event.RedisMessageReceiveEvent;
import dev.demeng.pluginbase.text.Text;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.logging.Level;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.jspecify.annotations.Nullable;
import redis.clients.jedis.Connection;
import redis.clients.jedis.ConnectionPoolConfig;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.DefaultJedisSocketFactory;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisClientConfig;
import redis.clients.jedis.JedisPubSub;
import redis.clients.jedis.JedisSocketFactory;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.exceptions.JedisConnectionException;
import redis.clients.jedis.exceptions.JedisException;
import redis.clients.jedis.providers.PooledConnectionProvider;

/**
 * Redis manager with a single pub/sub worker. The worker holds one connection subscribed to every
 * channel in this instance's channel set, resubscribes from the current set after a reconnect, and
 * stops once the set becomes empty.
 */
public class Redis implements IRedis {

  private static final long RETRY_DELAY_MILLIS = 5000;
  private static final int MAX_LOGGED_PAYLOAD_LENGTH = 256;

  @Getter private final String serverId;
  @Getter private final RedisClient client;

  private final Supplier<Connection> subscriptionConnections;
  private final Executor executor;
  private final Object lock = new Object();

  @GuardedBy("lock")
  private final Set<String> channels = new LinkedHashSet<>();

  @GuardedBy("lock")
  private boolean workerRunning;

  @GuardedBy("lock")
  @Nullable
  private Subscription subscription;

  @GuardedBy("lock")
  @Nullable
  private Connection connection;

  @GuardedBy("lock")
  private final Set<String> requested = new LinkedHashSet<>();

  private volatile boolean closing;
  private final CountDownLatch closeSignal = new CountDownLatch(1);

  /**
   * Creates a new Redis manager.
   *
   * @param serverId Server's unique identifier
   * @param credentials Redis server credentials
   * @param channels Channels to immediately subscribe to
   */
  public Redis(
      final String serverId, final RedisCredentials credentials, final String... channels) {
    this(
        serverId,
        createClient(credentials),
        () -> openSubscriptionConnection(credentials),
        Schedulers.async(),
        channels);
  }

  Redis(
      final String serverId,
      final RedisClient client,
      final Supplier<Connection> subscriptionConnections,
      final Executor executor,
      final String... channels) {
    this.serverId = serverId;
    this.client = client;
    this.subscriptionConnections = subscriptionConnections;
    this.executor = executor;
    this.addChannels(channels);
  }

  // sslOptions(), which replaces ssl(), ignores the JVM's default SSL context, and with it a client
  // certificate set through the javax.net.ssl.keyStore property.
  @SuppressWarnings("deprecation")
  private static JedisClientConfig createConnectionConfig(final RedisCredentials credentials) {
    return DefaultJedisClientConfig.builder()
        .serverDefaultProtocol()
        .user(credentials.getUser())
        .password(credentials.getPassword())
        .ssl(credentials.isSsl())
        .build();
  }

  /**
   * Opens a connection that the pub/sub worker does not share with the pool, because it is left in
   * subscribe mode if the subscribe loop fails or is interrupted.
   */
  private static Connection openSubscriptionConnection(final RedisCredentials credentials) {
    final JedisClientConfig config = createConnectionConfig(credentials);
    final JedisSocketFactory sockets =
        new DefaultJedisSocketFactory(
            new HostAndPort(credentials.getHost(), credentials.getPort()), config);
    final AtomicBoolean opened = new AtomicBoolean();

    // Jedis opens a new socket if it finds the connection closed before it sends a command. That
    // would undo a close that comes just before the subscription is sent.
    return new Connection(
        () -> {
          if (opened.getAndSet(true)) {
            throw new JedisConnectionException("The pub/sub connection has been closed");
          }
          return sockets.createSocket();
        },
        config);
  }

  private static RedisClient createClient(final RedisCredentials credentials) {

    final HostAndPort address = new HostAndPort(credentials.getHost(), credentials.getPort());
    final JedisClientConfig connectionConfig = createConnectionConfig(credentials);

    // The client opens a connection in its constructor unless its own config names a protocol, but
    // a connection whose config names one sends HELLO, which requires Redis 6. Naming RESP2 only on
    // the client avoids both, and matches what connections use when no protocol is requested.
    return RedisClient.builder()
        .hostAndPort(address)
        .clientConfig(DefaultJedisClientConfig.builder().from(connectionConfig).resp2().build())
        .connectionProvider(
            new PooledConnectionProvider(address, connectionConfig, new ConnectionPoolConfig()))
        .build();
  }

  /**
   * Subscribes to the provided channels if they have not been subcribed to already.
   *
   * @param channels Names of the channels to subscribe
   * @return If at least 1 channel has been subcribed to
   */
  public boolean subscribe(final String... channels) {
    return this.addChannels(channels);
  }

  private boolean addChannels(final String... channels) {
    synchronized (this.lock) {
      if (this.closing || !this.channels.addAll(Arrays.asList(channels))) {
        return false;
      }

      if (!this.workerRunning) {
        this.executor.execute(this::runWorker);
        this.workerRunning = true;
      } else {
        this.syncSubscription();
      }

      return true;
    }
  }

  /**
   * Unsubscribes from the given channels. The pub/sub worker stops once no channels remain.
   *
   * @param channels Names of the channels to unsubscribe
   */
  public void unsubscribe(final String... channels) {
    synchronized (this.lock) {
      if (this.closing || !this.channels.removeAll(Arrays.asList(channels))) {
        return;
      }

      this.syncSubscription();
    }
  }

  /**
   * Serializes the object to JSON and publishes it to the provided channel asynchronously.
   * Receivers get the JSON as the message. For simple strings, use {@link #publishString(String,
   * String)} instead.
   *
   * @param channel Channel to be published into
   * @param obj Object to be published
   * @return True if the message was queued for publishing, false if this instance is closing, the
   *     object failed to serialize, or the async executor no longer accepts work because the plugin
   *     is disabling. Failures while sending are logged, not reported here.
   */
  public boolean publishObject(final String channel, final Object obj) {

    final MessageTransferObject mto;

    try {
      mto = MessageTransferObject.of(this.serverId, obj, System.currentTimeMillis());
    } catch (final RuntimeException ex) {
      return false;
    }

    return this.executePublish(channel, mto);
  }

  /**
   * Publishes the string to the provided channel asynchronously. Receivers get the string itself as
   * the message, without JSON encoding. To publish objects, use {@link #publishObject(String,
   * Object)} instead.
   *
   * @param channel Channel to be published into
   * @param str String to be published
   * @return True if the message was queued for publishing, false if this instance is closing or the
   *     async executor no longer accepts work because the plugin is disabling. Failures while
   *     sending are logged, not reported here.
   */
  public boolean publishString(final String channel, final String str) {
    return this.executePublish(
        channel, MessageTransferObject.of(this.serverId, str, System.currentTimeMillis()));
  }

  private boolean executePublish(final String channel, final MessageTransferObject mto) {

    if (this.closing) {
      return false;
    }

    final String messageJson = mto.toJson();

    if (messageJson == null) {
      return false;
    }

    try {
      this.executor.execute(() -> {
        try {
          this.client.publish(channel, messageJson);
        } catch (final Exception ex) {
          Common.error(ex, "Failed to publish Redis message.", false);
        }
      });
    } catch (final RejectedExecutionException ex) {
      return false;
    }

    return true;
  }

  /** Closes all Redis connections, which ends every channel subscription. */
  @Override
  public void close() {

    synchronized (this.lock) {
      if (this.closing) {
        return;
      }

      this.closing = true;
      this.closeSignal.countDown();
      this.disconnectSubscription();
    }

    this.client.close();
  }

  /**
   * Returns whether the channel is in this instance's channel set. The set changes as soon as
   * {@link #subscribe(String...)} or {@link #unsubscribe(String...)} returns, and the Redis server
   * applies the change asynchronously.
   *
   * @param channel The channel to check
   * @return If the channel is subscribed to or not
   */
  public boolean isSubscribed(final String channel) {
    synchronized (this.lock) {
      return this.channels.contains(channel);
    }
  }

  /**
   * Sends the SUBSCRIBE and UNSUBSCRIBE commands needed to make the current pub/sub connection
   * match the channel set. Does nothing until the server has confirmed the initial subscription,
   * because the worker calls this again on that confirmation. Once the requested set is empty, the
   * server is about to report zero subscriptions and end the subscribe loop, so this also does
   * nothing and the worker picks up any newer channels when it resubscribes.
   */
  @GuardedBy("lock")
  private void syncSubscription() {

    if (this.closing
        || this.subscription == null
        || this.requested.isEmpty()
        || !this.subscription.isSubscribed()) {
      return;
    }

    final Set<String> missing = new LinkedHashSet<>(this.channels);
    missing.removeAll(this.requested);

    final Set<String> extra = new LinkedHashSet<>(this.requested);
    extra.removeAll(this.channels);

    try {
      if (!missing.isEmpty()) {
        this.subscription.subscribe(missing.toArray(new String[0]));
        this.requested.addAll(missing);
      }

      if (!extra.isEmpty()) {
        this.subscription.unsubscribe(extra.toArray(new String[0]));
        this.requested.removeAll(extra);
      }
    } catch (final JedisException ex) {
      // A failed write does not wake a worker already blocked on a read. Drop the connection
      // so the worker can resubscribe from the current channel set.
      this.subscription = null;
      this.disconnectSubscription();
      Text.log(Level.WARNING, "Failed to update Redis channel subscriptions.");
    }
  }

  /**
   * Drops the pub/sub connection so that the worker's subscribe loop ends. The loop reads without a
   * timeout, so unsubscribing instead would keep the worker alive for as long as the server does
   * not reply.
   */
  @GuardedBy("lock")
  private void disconnectSubscription() {
    if (this.connection == null) {
      return;
    }

    try {
      this.connection.forceDisconnect();
    } catch (final IOException ex) {
      Text.log(Level.WARNING, "Failed to close the Redis pub/sub connection: " + ex.getMessage());
    }
  }

  private void runWorker() {
    boolean firstTry = true;

    while (true) {
      final Subscription sub = new Subscription();
      final String[] initialChannels;

      synchronized (this.lock) {
        if (this.closing || Thread.interrupted() || this.channels.isEmpty()) {
          this.workerRunning = false;
          return;
        }

        initialChannels = this.channels.toArray(new String[0]);
        this.requested.clear();
        this.requested.addAll(this.channels);
        this.subscription = sub;
      }

      try (final Connection opened = this.subscriptionConnections.get()) {
        synchronized (this.lock) {
          if (this.closing) {
            return;
          }

          this.connection = opened;
        }

        if (firstTry) {
          Text.log("Redis pub/sub connection established.");
          firstTry = false;
        } else {
          Text.log("Redis pub/sub connection re-established.");
        }

        try {
          sub.proceed(opened, initialChannels);
        } finally {
          // Detach before the connection closes so no other thread writes to it.
          synchronized (this.lock) {
            this.subscription = null;
            this.connection = null;
          }
        }

      } catch (final Exception ex) {
        if (this.closing) {
          return;
        }

        Text.log(
            Level.WARNING,
            "Redis pub/sub connection failed, attempting to re-open: " + ex.getMessage());

        // A connection that never got as far as a confirmed subscription is likely to fail the
        // same way again, so wait before retrying to avoid flooding the console.
        if (!sub.isConfirmed()) {
          try {
            if (this.closeSignal.await(RETRY_DELAY_MILLIS, TimeUnit.MILLISECONDS)) {
              return;
            }
          } catch (final InterruptedException ie) {
            Thread.currentThread().interrupt();
          }
        }
      }
    }
  }

  private static String truncateForLog(final String payload) {
    if (payload.length() <= MAX_LOGGED_PAYLOAD_LENGTH) {
      return payload;
    }

    return payload.substring(0, MAX_LOGGED_PAYLOAD_LENGTH)
        + "... ("
        + payload.length()
        + " characters)";
  }

  /** Pub/sub listener for a single connection of the worker. */
  private final class Subscription extends JedisPubSub {

    private volatile boolean confirmed;

    /** Returns whether the server has confirmed at least one subscription on this connection. */
    boolean isConfirmed() {
      return this.confirmed;
    }

    @Override
    public void onSubscribe(final String channel, final int subscribedChannels) {
      this.confirmed = true;
      Text.log("Subscribed to Redis channel: " + channel);

      synchronized (Redis.this.lock) {
        Redis.this.syncSubscription();
      }
    }

    @Override
    public void onMessage(final String channel, final String message) {
      if (channel == null || message == null) {
        return;
      }

      final Optional<MessageTransferObject> mto = MessageTransferObject.fromJson(message);

      if (mto.isEmpty()) {
        Text.log(
            Level.WARNING,
            "Failed to read Redis message from channel '"
                + channel
                + "': "
                + truncateForLog(message));
        return;
      }

      Bukkit.getPluginManager().callEvent(new AsyncRedisMessageReceiveEvent(channel, mto.get()));
      var _ =
          Schedulers.sync()
              .run(() ->
                  Bukkit.getPluginManager()
                      .callEvent(new RedisMessageReceiveEvent(channel, mto.get())));
    }
  }
}
