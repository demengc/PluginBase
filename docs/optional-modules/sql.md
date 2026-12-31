---
description: Pooled JDBC statements, transactions and async operations with HikariCP.
---

# SQL

`pluginbase-sql` wraps [HikariCP](https://github.com/brettwooldridge/HikariCP). Each `Sql` owns a connection pool. Reuse one pool across your plugin and run database work [off the server thread](../core-features/schedulers.md).

Synchronous calls propagate `SQLException`. Async calls return a `Promise` that fails with the original exception. This includes errors while borrowing a connection, binding parameters, executing a statement or reading results. PluginBase leaves failure handling and logging to you.

## Setup

Supply the JDBC driver for your database. If the server doesn't provide it, shade the driver into your plugin or use `libraries` in `plugin.yml` where supported.

```java
SqlCredentials credentials = SqlCredentials.of(
    "db.example.com", 3306, "minecraft", "user", "password", true);
Sql sql = Sql.open(SqlDriver.MYSQL, credentials);
```

The last argument enables verified TLS. You can also load credentials from a Bukkit configuration section with keys `host`, `port`, `database`, `user`, `password` and `ssl`.

```java
SqlCredentials credentials = SqlCredentials.of(getConfig().getConfigurationSection("database"));
Sql sql = Sql.open(SqlDriver.POSTGRESQL, credentials);
```

Set the port for the selected driver. The configuration section defaults to port 3306. Use a single host name or IP address and an unencoded database name. Check them with `driver.isValidHost(host)` and `driver.isValidDatabase(database)`. MySQL and MariaDB reject `#`, `?` and `/` in database names. MySQL also rejects surrounding whitespace. MariaDB rejects trailing ASCII whitespace because Hikari trims the raw JDBC URL. Pass literal spaces, plus signs and percent signs directly.

### Encryption

Enable `ssl` for remote connections. When omitted, it defaults to `false`, which allows plaintext connections. MySQL's default can encrypt traffic without verifying the server's identity.

| Driver | With `ssl` enabled | With `ssl` disabled |
|---|---|---|
| `SqlDriver.MYSQL` | `sslMode=VERIFY_IDENTITY` (Connector/J 8.0.13 or newer) | Driver default |
| `SqlDriver.MARIADB` | `sslMode=verify-full` | `sslMode=allow` (requires Connector/J 4 or newer) |
| `SqlDriver.POSTGRESQL` | `sslmode=verify-full` with the JVM trust store | Driver default |

### Customizing the pool

`Sql.open(driver, credentials)` uses `driver.createConfig(credentials)`. The driver defaults to a 10-second connect timeout and a 30-second socket read timeout. Hikari's separate timeout for borrowing a pooled connection defaults to 10 seconds.

```java
var config = SqlDriver.POSTGRESQL.createConfig(
    credentials, Duration.ofSeconds(5), Duration.ofSeconds(20));
config.setMaximumPoolSize(8);
config.setConnectionTimeout(5_000);
Sql sql = Sql.open(config);
```

Positive driver timeouts round up to milliseconds for MySQL and MariaDB, or seconds for PostgreSQL. Zero disables that timeout.

For another driver or a custom URL, `Sql.createConfig()` supplies just the pool settings. You can also pass your own Hikari configuration to `Sql.open(config)`. Leave auto-commit enabled.

```java
var config = Sql.createConfig();
config.setJdbcUrl("jdbc:h2:mem:players");
Sql sql = Sql.open(config);
```

The published JAR relocates HikariCP to `dev.demeng.pluginbase.sql.lib.hikari` and SQL Streams to `dev.demeng.pluginbase.sql.lib.sqlstreams`. Use those packages for explicit imports of `HikariConfig`, `util.SqlConsumer` or `util.SqlFunction`. The examples use type inference.

## Executing statements

Both `Sql` and `SqlSession` implement `SqlExecutor`. A helper that accepts `SqlExecutor` can run on either the pool or a transaction's connection. Omit the preparer when a statement has no parameters.

```java
static int setCoins(SqlExecutor db, UUID uuid, int coins) throws SQLException {
    return db.update("UPDATE players SET coins = ? WHERE uuid = ?", ps -> {
        ps.setInt(1, coins);
        ps.setString(2, uuid.toString());
    });
}
```

`update` returns the driver's affected row count. Use `execute` when you can discard results.

```java
sql.execute("CREATE TABLE IF NOT EXISTS players ("
    + "uuid VARCHAR(36) PRIMARY KEY, name VARCHAR(16) NOT NULL, coins INT DEFAULT 0)");
sql.execute("INSERT INTO players (uuid, name) VALUES (?, ?)", ps -> {
    ps.setString(1, uuid.toString());
    ps.setString(2, name);
});
```

To store items or inventories in a text column, see [ItemSerializer](../core-features/item-builder.md#storing-items-in-a-database).

### Generated keys

Pass the generated column name as stored in the database. MySQL Connector/J and MariaDB Connector/J may ignore the requested name and return the auto-increment ID. Use this helper with those drivers only when that ID is the key you need.

The insert must affect one row and the driver must return one non-null numeric key in a single row and column. Fractional values and values outside the `long` range fail. The pool wraps the insert and key read in a transaction, so a failure reading the key triggers rollback.

```java
long id = sql.insertReturningKey("INSERT INTO items (name) VALUES (?)", "id",
    ps -> ps.setString(1, name));
```

## Querying data

The query handler advances the result set and maps it before the statement and result set close. `Optional.empty()` means only that the handler returned `null`. In this example it means there is no matching player.

```java
Optional<Integer> coins = sql.query(
    "SELECT coins FROM players WHERE uuid = ?",
    ps -> ps.setString(1, uuid.toString()),
    rs -> rs.next() ? rs.getInt("coins") : null);

List<String> leaders = sql.query("SELECT name FROM players ORDER BY coins DESC LIMIT 10",
    rs -> {
        List<String> names = new ArrayList<>();
        while (rs.next()) {
            names.add(rs.getString("name"));
        }
        return names;
    }).orElseThrow();
```

## Transactions

`transaction` supplies a `SqlSession` bound to one connection. Use the session for every statement in the callback. Pool calls borrow separate connections. A session offers only synchronous operations and cannot start nested transactions.

```java
sql.transaction(session -> {
    int withdrawn = session.update(
        "UPDATE players SET coins = coins - ? WHERE uuid = ? AND coins >= ?", ps -> {
            ps.setInt(1, amount);
            ps.setString(2, from.toString());
            ps.setInt(3, amount);
        });
    if (withdrawn != 1) {
        throw new SQLException("Missing sender or insufficient funds");
    }
    int deposited = session.update("UPDATE players SET coins = coins + ? WHERE uuid = ?", ps -> {
        ps.setInt(1, amount);
        ps.setString(2, to.toString());
    });
    if (deposited != 1) {
        throw new SQLException("Missing recipient");
    }
    return null;
});
```

The pool commits when the callback returns and passes its result back to the caller. Return `null` for no result. Let failures escape the callback to trigger rollback. If work or commit throws, the pool attempts rollback and propagates the original failure with cleanup failures suppressed. If rollback or restoring auto-commit fails, the pool requests eviction of the connection.

An error restoring auto-commit after a successful commit still reaches the caller. The writes have already committed in that case. If the connection drops during commit, verify the outcome before retrying.

For direct JDBC work, `session.getConnection()` returns the transaction's connection. Leave it open with auto-commit disabled. Keep both the session and connection inside the callback.

## Batch operations

Use `batch` to prepare multiple entries for the same statement. Bind every parameter for each entry, or call `batch.batch()` to add one execution without parameters. The pool executes a batch in one transaction. A session batch joins its existing transaction.

```java
BatchBuilder batch = sql.batch("UPDATE players SET coins = ? WHERE uuid = ?");
balances.forEach((uuid, coins) -> batch.batch(ps -> {
    ps.setInt(1, coins);
    ps.setString(2, uuid.toString());
}));
int[] counts = sql.executeBatch(batch);
```

The driver returns update counts in entry order. An empty batch returns an empty array. `batch.execute()` runs on the pool or session that created the builder. `batch.reset()` clears its entries for reuse.

## Async operations

Only the pool offers asynchronous calls. Use `transactionAsync` to run a whole transaction on a worker thread. The statement overloads without preparers are also available asynchronously.

| Pool method | Result |
|---|---|
| `executeAsync` | `Promise<Void>` |
| `updateAsync` | `Promise<Integer>` |
| `queryAsync` | `Promise<Optional<R>>` |
| `insertReturningKeyAsync` | `Promise<Long>` |
| `executeBatchAsync` | `Promise<int[]>` |
| `transactionAsync` | `Promise<R>` |

`executeBatchAsync` copies the entries when submitted, so you can reset the builder immediately. Capture stable values in the handlers. The snapshot copies the handlers, leaving any mutable objects they reference shared.

### Player data example

Read Bukkit state on the server thread before submitting work. Handle failures separately from missing players. The success and failure callbacks here both run on the server thread.

```java
UUID uuid = player.getUniqueId();
sql.queryAsync("SELECT coins FROM players WHERE uuid = ?",
    ps -> ps.setString(1, uuid.toString()),
    rs -> rs.next() ? rs.getInt("coins") : null)
    .thenAcceptSync(coins -> {
        if (player.isOnline()) {
            coins.ifPresentOrElse(
                value -> player.sendMessage("Coins: " + value),
                () -> player.sendMessage("Welcome, new player!"));
        }
    })
    .exceptionallySync(ex -> {
        getLogger().log(Level.SEVERE, "Failed to load coins for " + uuid, ex);
        return null;
    });
```

## Low-level access

`sql.getHikari()` exposes the underlying pool and `sql.stream()` exposes SQL Streams. Close connections borrowed directly from the pool after use.

```java
try (Connection connection = sql.getConnection()) {
    // Direct JDBC work
}
```

## Cleanup

Finish required saves before [shutdown](../core-features/schedulers.md#promises). Close the pool with `sql.close()`, bind it to a `BasePlugin` with `sql.bindWith(this)`, or register it with the [dependency container](../core-features/dependency-injection.md#example-with-sql-storage) for automatic cleanup.
