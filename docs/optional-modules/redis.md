---
description: Redis pub/sub for cross-server messaging.
---

# Redis

The `pluginbase-redis` module wraps Jedis (v7.0.0, shaded and relocated) to provide pub/sub messaging between Spigot servers. Messages are wrapped in a `MessageTransferObject` that carries a server ID, a JSON payload, and a timestamp.

## Dependency

Add `pluginbase-redis` as a dependency. Jedis and the libraries it needs (commons-pool2, org.json and redis-authx-core) are shaded into the module jar. Gson and SLF4J are provided by the server.

```xml
<dependency>
  <groupId>dev.demeng.pluginbase</groupId>
  <artifactId>pluginbase-redis</artifactId>
  <version>VERSION</version>
</dependency>
```

## Credentials

`RedisCredentials` holds connection details for a Redis instance.

| Field      | Type      | Nullable | Description                              |
|------------|-----------|----------|------------------------------------------|
| `host`     | `String`  | No       | Hostname or IP address                   |
| `port`     | `int`     | --       | Port number (typically 6379)             |
| `user`     | `String`  | Yes      | Username for ACL auth (null to skip)     |
| `password` | `String`  | Yes      | Password (null to skip)                  |
| `ssl`      | `boolean` | --       | Whether to use SSL                       |

Empty or blank strings for `user` and `password` are normalized to `null`.

There are two ways to create credentials:

```java
import dev.demeng.pluginbase.redis.RedisCredentials;

// From explicit values
RedisCredentials credentials = RedisCredentials.of(
    "localhost",
    6379,
    null,       // user
    "password", // password
    false       // ssl
);

// From a Bukkit ConfigurationSection (keys: host, port, user, password, ssl)
RedisCredentials credentials = RedisCredentials.of(
    getConfig().getConfigurationSection("redis")
);
```

The `ConfigurationSection` overload defaults to `localhost:6379`, no auth, SSL off.

## Creating a Connection

The `Redis` constructor takes a server ID (used as the sender ID in messages), credentials, and an optional varargs list of channels to subscribe to immediately. Bind it to your plugin so it closes when the plugin disables (see [Cleanup](#cleanup)).

```java
import dev.demeng.pluginbase.redis.Redis;

// Subscribe to channels at construction time
Redis redis = bind(new Redis("server-1", credentials, "chat", "alerts"));

// Or create without initial subscriptions, then subscribe later
Redis redis = bind(new Redis("server-1", credentials));
redis.subscribe("chat", "alerts");
```

## API Reference

`Redis` implements `IRedis`, which extends `Terminable`.

| Method                                          | Return Type | Description                                                        |
|-------------------------------------------------|-------------|--------------------------------------------------------------------|
| `getServerId()`                                 | `String`    | The server ID passed to the constructor                            |
| `getJedisPool()`                                | `JedisPool` | The underlying Jedis connection pool                               |
| `subscribe(String... channels)`                 | `boolean`   | Subscribes to channels not already subscribed. Returns true if at least one new channel was added. |
| `unsubscribe(String... channels)`               | `void`      | Unsubscribes from the given channels                               |
| `isSubscribed(String channel)`                  | `boolean`   | Whether the given channel is currently subscribed                  |
| `publishObject(String channel, Object obj)`     | `boolean`   | Publishes an object (serialized to JSON). Returns true once queued, false if closing, serialization fails, or the plugin is shutting down. |
| `publishString(String channel, String str)`     | `boolean`   | Publishes a plain string as is. Returns true once queued, false if closing or the plugin is shutting down. |
| `close()`                                       | `void`      | Unsubscribes from all channels and destroys the connection pool    |

Publishing happens asynchronously on the PluginBase async scheduler. A `true` return only means the message was queued: connection or network failures happen later and are logged, not returned. Once the plugin starts tearing down after `disable()`, the scheduler stops accepting work and both methods return false, so publish any final messages from `disable()` itself.

## Receiving Messages

When a message arrives on a subscribed channel, two Bukkit events are fired:

1. **`AsyncRedisMessageReceiveEvent`** -- fired on the async thread where the message was received.
2. **`RedisMessageReceiveEvent`** -- fired on the main server thread (scheduled via `Schedulers.sync()`).

Both events implement `IRedisMessageReceiveEvent` and expose the same properties.

Messages that are not valid PluginBase envelopes (bad JSON, or a missing sender ID or payload) fire no events. They are logged as a warning, with the payload cut to its first 256 characters.

### Event Properties

| Method                                    | Return Type  | Description                                              |
|-------------------------------------------|--------------|----------------------------------------------------------|
| `getChannel()`                            | `String`     | The channel the message arrived on                       |
| `getSenderId()`                           | `String`     | The server ID of the sender                              |
| `getMessage()`                            | `String`     | The payload: the string itself from `publishString`, or the JSON from `publishObject` |
| `getMessageObject(Class<T> objectClass)`  | `Optional<T>`| The JSON payload deserialized to the given type, or empty if parsing fails |
| `getTimestamp()`                          | `long`       | Epoch millis when the message was published              |

Use the async event when you do not need to interact with the Bukkit API (file I/O, logging, forwarding). Use the sync event when you need to modify world state, send packets, or call Bukkit methods that require the main thread.

```java
import dev.demeng.pluginbase.redis.event.AsyncRedisMessageReceiveEvent;
import dev.demeng.pluginbase.redis.event.RedisMessageReceiveEvent;

// Async: good for logging or forwarding
Events.subscribe(AsyncRedisMessageReceiveEvent.class)
    .filter(e -> e.getChannel().equals("chat"))
    .handler(e -> {
        getLogger().info("[Network] " + e.getMessage());
    })
    .bindWith(this);

// Sync: safe to call Bukkit API
Events.subscribe(RedisMessageReceiveEvent.class)
    .filter(e -> e.getChannel().equals("chat"))
    .handler(e -> {
        Bukkit.broadcastMessage("§7[Network] " + e.getMessage());
    })
    .bindWith(this);
```

## Publishing Messages

```java
// Publish a plain string
redis.publishString("chat", "Hello from server 1!");

// Publish an object (serialized to JSON via Gson)
PlayerData data = new PlayerData(uuid, name, coins);
redis.publishObject("player-data", data);
```

Both methods return `boolean`: `true` if the message was queued for publishing, `false` if the connection is closing or (for `publishObject`) serialization failed. The message is sent later on an async thread, so `true` does not mean it reached Redis. Send failures are logged to the console.

On the receiving side, `getMessage()` returns a `publishString` payload unchanged. Use `getMessageObject(Class)` only for payloads sent with `publishObject`:

```java
Events.subscribe(RedisMessageReceiveEvent.class)
    .filter(e -> e.getChannel().equals("player-data"))
    .handler(e -> e.getMessageObject(PlayerData.class).ifPresent(this::apply))
    .bindWith(this);
```

## Complete Example

```java
public class CrossServerPlugin extends BasePlugin {

    private Redis redis;

    @Override
    protected DependencyContainer configureDependencies() {
        RedisCredentials credentials = RedisCredentials.of(
            getConfig().getConfigurationSection("redis")
        );

        this.redis = new Redis(
            getConfig().getString("server-id", "server-1"),
            credentials,
            "global-chat", "player-join"
        );

        return DependencyInjection.builder()
            .register(this)
            .register(Redis.class, redis)
            .build();
    }

    @Override
    protected void enable() {
        // Sync event: broadcasts to online players (requires main thread)
        Events.subscribe(RedisMessageReceiveEvent.class)
            .filter(e -> e.getChannel().equals("global-chat"))
            .handler(e -> {
                Bukkit.broadcastMessage("§7[Global] " + e.getMessage());
            })
            .bindWith(this);

        Events.subscribe(RedisMessageReceiveEvent.class)
            .filter(e -> e.getChannel().equals("player-join"))
            .handler(e -> {
                Bukkit.broadcastMessage("§e" + e.getMessage() + " joined the network!");
            })
            .bindWith(this);

        // Publish local events to the network
        Events.subscribe(AsyncPlayerChatEvent.class)
            .handler(e -> {
                String msg = e.getPlayer().getName() + ": " + e.getMessage();
                redis.publishString("global-chat", msg);
            })
            .bindWith(this);

        Events.subscribe(PlayerJoinEvent.class)
            .handler(e -> {
                redis.publishString("player-join", e.getPlayer().getName());
            })
            .bindWith(this);
    }
}
```

## Cleanup

`Redis` implements `Terminable`. Calling `close()` cancels all subscriptions and destroys the Jedis pool. This happens automatically on plugin disable only if the instance is bound to the plugin with `bind(...)` or registered in its `DependencyContainer`, as in the complete example above. An unbound instance stays open until you call `close()` yourself.
