---
description: HikariCP-based SQL database module with connection pooling and async operations.
---

# SQL

The `pluginbase-sql` module wraps [HikariCP 7.x](https://github.com/brettwooldridge/HikariCP) with preconfigured connection pooling, prepared statement helpers, batch operations, transactions, and built-in async variants for every operation.

Every helper comes in two modes: **best-effort**, which logs failures and carries on, and **strict**, which reports failures to you. Read [Best-effort and strict modes](#best-effort-and-strict-modes) before choosing one for player data.

## Setup

### Credentials

`SqlCredentials` holds the connection details. Create one directly or load from a config section:

```java
SqlCredentials credentials = SqlCredentials.of(
    "localhost",  // host
    3306,         // port
    "minecraft",  // database
    "root",       // user
    "password"    // password
);
```

You can also load credentials from a Bukkit `ConfigurationSection` (expects keys `host`, `port`, `database`, `user`, `password` and `ssl` with sensible defaults):

```java
SqlCredentials credentials = SqlCredentials.of(getConfig().getConfigurationSection("database"));
```

### Encryption

By default, the connection is encrypted only if the server offers TLS, and it **doesn't verify the server**, so an attacker who can intercept it can still read or change your data. That's fine for a database on the same machine or a trusted private network. To connect to a remote database, enable verified TLS by passing `true` as the last argument (or setting `ssl: true` in the config section):

```java
SqlCredentials credentials = SqlCredentials.of(
    "db.example.com", 3306, "minecraft", "user", "password",
    true  // ssl
);
```

With `ssl` enabled, the driver is given `sslMode=VERIFY_IDENTITY`: the connection fails unless the server presents a certificate trusted by the JVM whose host name matches `host`. This applies to custom JDBC URLs as well, and requires MySQL Connector/J 8.0.13 or newer (the default `Sql.MYSQL_DRIVER`). Other drivers, such as PostgreSQL or MariaDB, don't understand this property, so configure TLS in their JDBC URL instead.

### Creating a connection

The `Sql` constructor accepts a driver class, JDBC URL, and credentials. Both driver and URL can be `null` to use the built-in defaults (`Sql.MYSQL_DRIVER` and `Sql.DEFAULT_JDBC_URL`).

```java
// Minimal setup (uses default MySQL driver and JDBC URL):
Sql sql = new Sql(null, null, credentials);

// Equivalent explicit setup:
Sql sql = new Sql(Sql.MYSQL_DRIVER, Sql.DEFAULT_JDBC_URL, credentials);
```

`DEFAULT_JDBC_URL` is `jdbc:mysql://{host}:{port}/{database}`. The `{host}`, `{port}`, and `{database}` placeholders are replaced automatically from the credentials. You can provide a custom JDBC URL with the same placeholders, or a fully hardcoded URL.

### Customizing the pool

For H2, MariaDB or another JDBC driver, start with `Sql.createConfig()`. It sets the same pool sizes, 10-second connection timeout and 30-minute maximum lifetime as the constructor. You supply the driver settings and credentials.

The published `pluginbase-sql` JAR shades HikariCP. Import its bundled `HikariConfig` as shown below, or use `var` with `Sql.createConfig()`.

```java
import dev.demeng.pluginbase.sql.Sql;
import dev.demeng.pluginbase.sql.lib.hikari.HikariConfig;

// In your setup method
HikariConfig config = Sql.createConfig();
config.setJdbcUrl("jdbc:h2:mem:players");
config.setPoolName("players");
config.setMaximumPoolSize(4);
config.setMinimumIdle(1);
Sql sql = Sql.open(config);
```

For MySQL, start with `Sql.createConfig(null, null, credentials)` to include the constructor's URL, credentials and MySQL properties. This overload adds MySQL properties even with a custom driver or URL. For HikariCP's own defaults, start with `new HikariConfig()`.

`Sql.open(config)` creates a new pool without accessing Bukkit or adding any settings. HikariCP still validates the configuration and supplies defaults for unset values, including the pool name. The returned `Sql` owns the pool. Call `sql.close()` when finished or [bind it to your plugin](#cleanup).

### Constants

| Constant | Value |
|---|---|
| `Sql.MYSQL_DRIVER` | `com.mysql.cj.jdbc.Driver` |
| `Sql.DEFAULT_JDBC_URL` | `jdbc:mysql://{host}:{port}/{database}` |

### JDBC driver

`pluginbase-sql` does not ship a JDBC driver. The default requires MySQL Connector/J (`com.mysql.cj.jdbc.Driver`). If your server doesn't supply the driver you need, shade it into your plugin or declare it under `libraries` in `plugin.yml` where supported.

## Best-effort and strict modes

| | Best-effort | Strict |
|---|---|---|
| Methods | `execute`, `query`, `executeBatch` and their `*Async` variants | `executeStrict`, `queryStrict`, `executeBatchStrict`, `transaction` and their `*Async` variants |
| On `SQLException` | Logged to the console, then swallowed | Thrown (sync), or the promise completes exceptionally (async). Not logged. |
| Failed write | Looks exactly like a successful one | Fails |
| Failed query | Returns `Optional.empty()`, the same as "no row found" | Fails. `Optional.empty()` only means your handler returned `null`. |
| Batches | Not atomic, update counts discarded | One transaction, rollback attempted on failure, returns update counts |

Strict mode reports every failure along the way: acquiring a connection (for example, a pool timeout), preparing the statement, binding parameters, executing it, and an `SQLException` thrown by your result handler. In both modes, unchecked exceptions thrown by your preparer or handler are never swallowed.

Best-effort mode suits fire-and-forget writes where losing an update is acceptable, such as statistics. Use strict mode for anything that loads or saves data you can't afford to lose. In particular, never treat an empty best-effort `query` result as "this player is new": if the database was briefly unreachable, that path creates default data, which then overwrites the real row on the next save.

Strict async failures are not logged for you. Always attach a handler such as `exceptionallySync`, or the failure goes unnoticed.

## Executing statements

`execute` runs any non-query SQL statement (INSERT, UPDATE, DELETE, CREATE TABLE, etc.). The second argument is a `SqlConsumer<PreparedStatement>` that binds parameters.

```java
sql.execute("INSERT INTO players (uuid, name, coins) VALUES (?, ?, ?)",
    ps -> {
        ps.setString(1, uuid.toString());
        ps.setString(2, player.getName());
        ps.setInt(3, 100);
    });

sql.execute("UPDATE players SET coins = ? WHERE uuid = ?",
    ps -> {
        ps.setInt(1, 500);
        ps.setString(2, uuid.toString());
    });

sql.execute("DELETE FROM players WHERE uuid = ?",
    ps -> ps.setString(1, uuid.toString()));
```

Use `executeStrict` (same arguments) when you need to know whether the statement ran:

```java
try {
    sql.executeStrict("UPDATE players SET coins = ? WHERE uuid = ?",
        ps -> {
            ps.setInt(1, 500);
            ps.setString(2, uuid.toString());
        });
} catch (SQLException ex) {
    getLogger().log(Level.SEVERE, "Failed to save coins for " + uuid, ex);
}
```

For statements with no parameters, you can omit the preparer:

```java
sql.execute("CREATE TABLE IF NOT EXISTS players ("
    + "uuid VARCHAR(36) PRIMARY KEY, "
    + "name VARCHAR(16) NOT NULL, "
    + "coins INT DEFAULT 0, "
    + "level INT DEFAULT 1, "
    + "last_login BIGINT"
    + ")");
```

To store items or a whole inventory in a text column, use [`ItemSerializer.encode` and `decode`](../core-features/item-builder.md#storing-items-in-a-database).

## Querying data

`query` returns an `Optional<R>`. It takes the SQL string, a preparer for binding parameters, and a `SqlFunction<ResultSet, R>` handler that maps the result set to your return type. It is best-effort: if the handler returns `null` **or** an `SQLException` occurs, `Optional.empty()` is returned, and the two cases can't be told apart.

`queryStrict` takes the same arguments but throws `SQLException` instead, so an empty result only ever means your handler returned `null`:

```java
try {
    Optional<Integer> coins = sql.queryStrict(
        "SELECT coins FROM players WHERE uuid = ?",
        ps -> ps.setString(1, uuid.toString()),
        rs -> rs.next() ? rs.getInt("coins") : null);
    // coins.isEmpty() really means "no such player"
} catch (SQLException ex) {
    // the database could not be read; don't fall back to defaults
}
```

The best-effort form:

```java
Optional<Integer> coins = sql.query(
    "SELECT coins FROM players WHERE uuid = ?",
    ps -> ps.setString(1, uuid.toString()),
    rs -> {
        if (rs.next()) {
            return rs.getInt("coins");
        }
        return null;
    });

List<PlayerData> topPlayers = sql.query(
    "SELECT * FROM players ORDER BY coins DESC LIMIT 10",
    ps -> {},
    rs -> {
        List<PlayerData> list = new ArrayList<>();
        while (rs.next()) {
            list.add(new PlayerData(
                UUID.fromString(rs.getString("uuid")),
                rs.getString("name"),
                rs.getInt("coins")
            ));
        }
        return list;
    }).orElse(new ArrayList<>());
```

For queries with no parameters, the preparer can be omitted:

```java
Optional<Integer> count = sql.query(
    "SELECT COUNT(*) FROM players",
    rs -> {
        rs.next();
        return rs.getInt(1);
    });
```

## Async operations

Every synchronous method has an async counterpart that returns a `Promise`:

| Synchronous | Asynchronous | Return type |
|---|---|---|
| `execute(String, SqlConsumer)` | `executeAsync(String, SqlConsumer)` | `Promise<Void>` |
| `execute(String)` | `executeAsync(String)` | `Promise<Void>` |
| `query(String, SqlConsumer, SqlFunction)` | `queryAsync(String, SqlConsumer, SqlFunction)` | `Promise<Optional<R>>` |
| `query(String, SqlFunction)` | `queryAsync(String, SqlFunction)` | `Promise<Optional<R>>` |
| `executeBatch(BatchBuilder)` | `executeBatchAsync(BatchBuilder)` | `Promise<Void>` |
| `executeStrict(String, SqlConsumer)` | `executeStrictAsync(String, SqlConsumer)` | `Promise<Void>` |
| `executeStrict(String)` | `executeStrictAsync(String)` | `Promise<Void>` |
| `queryStrict(String, SqlConsumer, SqlFunction)` | `queryStrictAsync(String, SqlConsumer, SqlFunction)` | `Promise<Optional<R>>` |
| `queryStrict(String, SqlFunction)` | `queryStrictAsync(String, SqlFunction)` | `Promise<Optional<R>>` |
| `executeBatchStrict(BatchBuilder)` | `executeBatchStrictAsync(BatchBuilder)` | `Promise<int[]>` |
| `transaction(SqlFunction)` | `transactionAsync(SqlFunction)` | `Promise<R>` |

Best-effort promises never fail because of an `SQLException`, though an unchecked exception from your preparer or handler still fails them. Strict promises complete exceptionally with the underlying exception when anything fails.

Loading player data is a typical case for strict mode, since a failed load must not be mistaken for a new player:

```java
Events.subscribe(PlayerJoinEvent.class)
    .handler(e -> {
        Player player = e.getPlayer();
        UUID uuid = player.getUniqueId();

        sql.queryStrictAsync(
            "SELECT * FROM players WHERE uuid = ?",
            ps -> ps.setString(1, uuid.toString()),
            rs -> {
                if (rs.next()) {
                    return new PlayerData(
                        uuid,
                        rs.getString("name"),
                        rs.getInt("coins"),
                        rs.getInt("level")
                    );
                }
                return null;
            }).thenAcceptSync(data -> {
                if (data.isPresent()) {
                    applyPlayerData(player, data.get());
                } else {
                    createNewPlayer(uuid, player.getName());
                }
            }).exceptionallySync(ex -> {
                getLogger().log(Level.SEVERE, "Failed to load data for " + uuid, ex);
                player.kickPlayer("Your data could not be loaded. Please rejoin.");
                return null;
            });
    })
    .bindWith(this);
```

## Batch operations

Use `BatchBuilder` when you need to execute the same statement many times with different parameters. This uses a single connection and JDBC's `addBatch`/`executeBatch` under the hood.

```java
BatchBuilder batch = sql.batch("INSERT INTO players (uuid, name) VALUES (?, ?)");

for (Player player : Bukkit.getOnlinePlayers()) {
    String uuid = player.getUniqueId().toString();
    String name = player.getName();
    batch.batch(ps -> {
        ps.setString(1, uuid);
        ps.setString(2, name);
    });
}

sql.executeBatchAsync(batch);
```

`executeBatch` is best-effort. It runs with auto-commit on, so it is not atomic: if one entry fails, the failure is logged and entries the driver already applied stay applied. Update counts are discarded. If the batch contains only one handler, `executeBatch` optimizes by calling `execute` instead.

`executeBatchStrict` runs the batch in one [transaction](#transactions) and returns the driver's update counts in entry order.

```java
try {
    int[] counts = sql.executeBatchStrict(batch);
} catch (SQLException ex) {
    throw new IllegalStateException("Could not confirm batch", ex);
}
```

`BatchBuilder` also exposes:
- `execute()` to execute the batch directly with the best-effort `sql.executeBatch(this)`. It declares `throws SQLException` but never throws; failures are logged instead. Call `sql.executeBatchStrict(batch)` when you need to observe them.
- `reset()` to clear all handlers so the builder can be reused

## Transactions

`transaction` supplies one connection with auto-commit disabled. Use it for every statement and leave it open. `sql.execute` and `sql.query` borrow separate connections.

PluginBase commits when the callback returns. If the callback or commit throws, PluginBase attempts a rollback and rethrows the original exception. If the connection drops during commit, verify the outcome before retrying.

```java
try {
    sql.transaction(connection -> {
        try (PreparedStatement withdraw = connection.prepareStatement(
                "UPDATE players SET coins = coins - ? WHERE uuid = ?")) {
            withdraw.setInt(1, amount);
            withdraw.setString(2, from.toString());
            withdraw.executeUpdate();
        }
        try (PreparedStatement deposit = connection.prepareStatement(
                "UPDATE players SET coins = coins + ? WHERE uuid = ?")) {
            deposit.setInt(1, amount);
            deposit.setString(2, to.toString());
            deposit.executeUpdate();
        }
        return null;
    });
} catch (SQLException ex) {
    throw new IllegalStateException("Could not confirm transfer", ex);
}
```

The callback can return a value, which `transaction` passes back. Return `null` when there is nothing to return. `transactionAsync` does the same on an async thread and returns a `Promise<R>`.

## Low-level access

For cases not covered by the helper methods:

```java
SqlStream stream = sql.stream();

Connection connection = sql.getConnection();

HikariDataSource hikari = sql.getHikari();
```

`getConnection()` returns a pooled connection that should be closed after use (returned to the pool). Prefer the helpers whenever possible, and `transaction` for multi-statement work.

## Cleanup

`Sql` implements `ISql`, which extends `Terminable` (which extends `AutoCloseable`). Calling `close()` shuts down the HikariCP connection pool. If the `Sql` instance is bound to a `TerminableConsumer` (such as the plugin itself), it will be closed automatically when the plugin disables.

## Player data example

`PlayerData` and `playerDataCache` belong to your plugin. Capture values on the main thread before passing them to async statement handlers. Finish any required saves before [shutdown](../core-features/schedulers.md#promises) closes the pool.

```java
public class MyPlugin extends BasePlugin {

    private Sql sql;

    @Override
    protected DependencyContainer configureDependencies() {
        SqlCredentials credentials = SqlCredentials.of(
            getConfig().getString("database.host", "localhost"),
            getConfig().getInt("database.port", 3306),
            getConfig().getString("database.database", "minecraft"),
            getConfig().getString("database.user", "root"),
            getConfig().getString("database.password", "password")
        );

        this.sql = new Sql(null, null, credentials);

        return DependencyInjection.builder()
            .register(this)
            .register(Sql.class, sql)
            .build();
    }

    @Override
    protected void enable() {
        createTables();

        Events.subscribe(PlayerJoinEvent.class)
            .handler(this::loadPlayerData)
            .bindWith(this);

        Events.subscribe(PlayerQuitEvent.class)
            .handler(this::savePlayerData)
            .bindWith(this);
    }

    private void createTables() {
        sql.execute(
            "CREATE TABLE IF NOT EXISTS players ("
            + "uuid VARCHAR(36) PRIMARY KEY, "
            + "name VARCHAR(16) NOT NULL, "
            + "coins INT DEFAULT 0, "
            + "level INT DEFAULT 1"
            + ")");
    }

    private void loadPlayerData(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        sql.queryStrictAsync(
            "SELECT * FROM players WHERE uuid = ?",
            ps -> ps.setString(1, uuid.toString()),
            rs -> {
                if (rs.next()) {
                    return new PlayerData(
                        uuid,
                        rs.getString("name"),
                        rs.getInt("coins"),
                        rs.getInt("level")
                    );
                }
                return null;
            }).thenAcceptSync(data -> {
                if (data.isPresent()) {
                    playerDataCache.put(uuid, data.get());
                    Text.tell(player, "&aData loaded! Coins: " + data.get().getCoins());
                } else {
                    createNewPlayer(uuid, player.getName());
                }
            }).exceptionallySync(ex -> {
                getLogger().log(Level.SEVERE, "Failed to load data for " + uuid, ex);
                player.kickPlayer("Your data could not be loaded. Please rejoin.");
                return null;
            });
    }

    private void savePlayerData(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        PlayerData data = playerDataCache.get(uuid);

        if (data != null) {
            String name = player.getName();
            int coins = data.getCoins();
            int level = data.getLevel();
            sql.executeStrictAsync(
                "INSERT INTO players (uuid, name, coins, level) "
                + "VALUES (?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE name=?, coins=?, level=?",
                ps -> {
                    ps.setString(1, uuid.toString());
                    ps.setString(2, name);
                    ps.setInt(3, coins);
                    ps.setInt(4, level);
                    ps.setString(5, name);
                    ps.setInt(6, coins);
                    ps.setInt(7, level);
                }).exceptionallyAsync(ex -> {
                    getLogger().log(Level.SEVERE, "Failed to save data for " + uuid, ex);
                    return null;
                });
        }
    }

    private void createNewPlayer(UUID uuid, String name) {
        sql.executeAsync("INSERT INTO players (uuid, name) VALUES (?, ?)",
            ps -> {
                ps.setString(1, uuid.toString());
                ps.setString(2, name);
            });
        playerDataCache.put(uuid, new PlayerData(uuid, name, 0, 1));
    }
}
```
