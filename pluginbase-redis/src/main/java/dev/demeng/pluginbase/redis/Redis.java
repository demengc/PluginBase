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

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.Schedulers;
import dev.demeng.pluginbase.redis.event.AsyncRedisMessageReceiveEvent;
import dev.demeng.pluginbase.redis.event.RedisMessageReceiveEvent;
import dev.demeng.pluginbase.text.Text;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.logging.Level;
import javax.annotation.concurrent.GuardedBy;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.JedisPubSub;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.exceptions.JedisException;

/**
 * Redis manager with a single pub/sub worker. The worker holds one connection subscribed to every
 * channel in this instance's channel set, resubscribes from the current set after a reconnect, and
 * stops once the set becomes empty.
 */
public class Redis implements IRedis {

  private static final long RETRY_DELAY_MILLIS = 5000;
  private static final int MAX_LOGGED_PAYLOAD_LENGTH = 256;

  @NotNull @Getter private final String serverId;
  @Getter private final JedisPool jedisPool;

  @NotNull private final Executor executor;
  private final Object lock = new Object();

  @GuardedBy("lock")
  private final Set<String> channels = new LinkedHashSet<>();

  @GuardedBy("lock")
  private boolean workerRunning;

  @GuardedBy("lock")
  @Nullable
  private Subscription subscription;

  @GuardedBy("lock")
  private boolean subscriptionReleased;

  @GuardedBy("lock")
  private final Set<String> requested = new LinkedHashSet<>();

  private volatile boolean closing;

  /**
   * Creates a new Redis manager.
   *
   * @param serverId Server's unique identifier
   * @param credentials Redis server credentials
   * @param channels Channels to immediately subscribe to
   */
  public Redis(
      @NotNull final String serverId,
      @NotNull final RedisCredentials credentials,
      @NotNull final String... channels) {
    this(serverId, createPool(credentials), Schedulers.async(), channels);
  }

  Redis(
      @NotNull final String serverId,
      @NotNull final JedisPool jedisPool,
      @NotNull final Executor executor,
      @NotNull final String... channels) {
    this.serverId = serverId;
    this.jedisPool = jedisPool;
    this.executor = executor;
    this.addChannels(channels);
  }

  private static JedisPool createPool(@NotNull final RedisCredentials credentials) {

    if (credentials.getUser() == null) {
      return new JedisPool(
          new JedisPoolConfig(),
          credentials.getHost(),
          credentials.getPort(),
          Protocol.DEFAULT_TIMEOUT,
          credentials.getPassword(),
          credentials.isSsl());
    }

    return new JedisPool(
        new JedisPoolConfig(),
        credentials.getHost(),
        credentials.getPort(),
        Protocol.DEFAULT_TIMEOUT,
        credentials.getUser(),
        credentials.getPassword(),
        credentials.isSsl());
  }

  /**
   * Subscribes to the provided channels if they have not been subcribed to already.
   *
   * @param channels Names of the channels to subscribe
   * @return If at least 1 channel has been subcribed to
   */
  public boolean subscribe(@NotNull final String... channels) {
    return this.addChannels(channels);
  }

  private boolean addChannels(@NotNull final String... channels) {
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
  public void unsubscribe(@NotNull final String... channels) {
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
  public boolean publishObject(@NotNull final String channel, @NotNull final Object obj) {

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
  public boolean publishString(@NotNull final String channel, @NotNull final String str) {
    return this.executePublish(
        channel, MessageTransferObject.of(this.serverId, str, System.currentTimeMillis()));
  }

  private boolean executePublish(
      @NotNull final String channel, @NotNull final MessageTransferObject mto) {

    if (this.closing) {
      return false;
    }

    final String messageJson = mto.toJson();

    if (messageJson == null) {
      return false;
    }

    try {
      this.executor.execute(() -> {
        try (final Jedis jedis = this.jedisPool.getResource()) {
          jedis.publish(channel, messageJson);
        } catch (final Exception ex) {
          Common.error(ex, "Failed to publish Redis message.", false);
        }
      });
    } catch (final RejectedExecutionException ex) {
      return false;
    }

    return true;
  }

  /** Closes the Redis connection and unsubscribes to all channels. */
  @Override
  public void close() {

    synchronized (this.lock) {
      if (this.closing) {
        return;
      }

      this.closing = true;

      this.releaseSubscription();
    }

    if (this.jedisPool == null) {
      return;
    }

    this.jedisPool.destroy();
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
      Text.log(Level.WARNING, "Failed to update Redis channel subscriptions.");
    }
  }

  /**
   * Unsubscribes the current pub/sub connection from every channel so that the worker's subscribe
   * loop ends. Before the server has confirmed a subscription this does nothing, and the worker
   * calls it again on confirmation. Unsubscribes at most once per connection.
   */
  @GuardedBy("lock")
  private void releaseSubscription() {
    if (this.subscription == null
        || this.subscriptionReleased
        || !this.subscription.isSubscribed()) {
      return;
    }

    this.subscriptionReleased = true;

    try {
      this.subscription.unsubscribe();
    } catch (final JedisException ex) {
      Text.log(Level.WARNING, "Failed to unsubscribe from Redis channels: " + ex.getMessage());
    }
  }

  private void runWorker() {
    boolean firstTry = true;

    while (true) {
      final Subscription sub = new Subscription();
      final String[] initialChannels;

      synchronized (this.lock) {
        if (this.closing
            || Thread.interrupted()
            || this.jedisPool.isClosed()
            || this.channels.isEmpty()) {
          this.workerRunning = false;
          return;
        }

        initialChannels = this.channels.toArray(new String[0]);
        this.requested.clear();
        this.requested.addAll(this.channels);
        this.subscription = sub;
        this.subscriptionReleased = false;
      }

      try (final Jedis jedis = this.jedisPool.getResource()) {
        if (firstTry) {
          Text.log("Redis pub/sub connection established.");
          firstTry = false;
        } else {
          Text.log("Redis pub/sub connection re-established.");
        }

        try {
          jedis.subscribe(sub, initialChannels);
        } catch (final RuntimeException ex) {
          // Only a dropped connection marks itself broken. After any other failure the connection
          // may still be in subscribe mode, so it must be discarded instead of reused by publish.
          jedis.getConnection().setBroken();
          throw ex;
        } finally {
          // Detach before the connection returns to the pool so no other thread writes to it.
          synchronized (this.lock) {
            this.subscription = null;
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
            Thread.sleep(RETRY_DELAY_MILLIS);
          } catch (final InterruptedException ie) {
            Thread.currentThread().interrupt();
          }
        }
      }
    }
  }

  @NotNull
  private static String truncateForLog(@NotNull final String payload) {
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
        if (Redis.this.closing) {
          Redis.this.releaseSubscription();
        } else {
          Redis.this.syncSubscription();
        }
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
