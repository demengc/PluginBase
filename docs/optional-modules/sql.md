---
description: Pooled JDBC statements, transactions and async operations with HikariCP.
---

# SQL

Add `pluginbase-sql` alongside [`pluginbase-core`](../overview/getting-started.md#add-the-dependency) at the same version. The module bundles [HikariCP](https://github.com/brettwooldridge/HikariCP). Supply the JDBC driver through your server, your shaded JAR or `libraries` in `plugin.yml`.

## Setup

Open one pool per database and reuse it across your plugin. For a remote database, set `ssl: true` to verify the server's certificate and hostname. The default (`false`) allows plaintext connections.

```yaml
database:
  host: db.example.com
  port: 3306
  database: minecraft
  user: myplugin
  password: "replace-me"
  ssl: true
```

```java
SqlCredentials credentials = SqlCredentials.of(getConfig().getConfigurationSection("database"));
Sql sql = Sql.open(SqlDriver.MYSQL, credentials);
```

Choose `SqlDriver.MYSQL`, `SqlDriver.MARIADB` or `SqlDriver.POSTGRESQL` and set the corresponding port. The default port is 3306. You can also pass the six values directly to `SqlCredentials.of(host, port, database, user, password, ssl)`.

## Executing statements

Run database work [off the server thread](../core-features/schedulers.md#sync-and-async-task-execution). Each method below has an `Async` variant on the pool that returns a [promise](../core-features/schedulers.md#promises). For example, `updateAsync` returns a `Promise<Integer>`.

| Method | Use it to | Result |
|---|---|---|
| `execute` | Run a statement and discard the result | `void` |
| `update` | Count affected rows | `int` |
| `query` | Read a result set | `Optional<R>` |
| `insertReturningKey` | Get a generated ID | `long` |
| `executeBatch` | Get update counts in submission order | `int[]` |
| `transaction` | Commit several statements together | Callback result |

Database errors throw `SQLException` on synchronous calls and fail the promise on async calls. Handle failures separately from missing data. A query returns an empty `Optional` only when its handler returns `null`.

## Async operations

Capture Bukkit values before submitting work. Use `thenAcceptSync` and `exceptionallySync` to handle success and failure back on the server thread.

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

## Writing data

Bind each `?` with a prepared statement. Omit the binding callback for statements without parameters.

```java
sql.execute("CREATE TABLE IF NOT EXISTS players ("
    + "uuid VARCHAR(36) PRIMARY KEY, name VARCHAR(16) NOT NULL, coins INT NOT NULL DEFAULT 0)");

int changed = sql.update("UPDATE players SET coins = ? WHERE uuid = ?", ps -> {
    ps.setInt(1, newBalance);
    ps.setString(2, uuid.toString());
});
```

To store items or inventories in a text column, see [ItemSerializer](../core-features/item-builder.md#storing-items-in-a-database).

### Generated keys

For a single-row insert, specify the generated column by name. The driver must return one numeric key that fits in a `long`.

```java
long id = sql.insertReturningKey("INSERT INTO items (name) VALUES (?)", "id",
    ps -> ps.setString(1, name));
```

MySQL and MariaDB drivers may return the auto-increment ID regardless of the column name. The pool attempts to roll back the insert if reading the key fails.

## Querying data

Advance the result set with `rs.next()` and read the values inside the handler. PluginBase closes the result set and statement when the handler returns.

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

Use the supplied `SqlSession` for every statement in a transaction. Calls on `sql` borrow a separate connection, so a rollback leaves those writes intact. For async work, use `sql.transactionAsync` and keep the session calls synchronous.

```java
if (amount <= 0) {
    throw new IllegalArgumentException("Transfer amount must be positive");
}
sql.transaction(tx -> {
    int withdrawn = tx.update(
        "UPDATE players SET coins = coins - ? WHERE uuid = ? AND coins >= ?", ps -> {
            ps.setInt(1, amount);
            ps.setString(2, from.toString());
            ps.setInt(3, amount);
        });
    if (withdrawn != 1) {
        throw new SQLException("Missing sender or insufficient funds");
    }
    int deposited = tx.update("UPDATE players SET coins = coins + ? WHERE uuid = ?", ps -> {
        ps.setInt(1, amount);
        ps.setString(2, to.toString());
    });
    if (deposited != 1) {
        throw new SQLException("Missing recipient");
    }
    return null;
});
```

Returning normally commits the transaction. Let exceptions escape the callback to trigger rollback. If the connection drops during commit or cleanup fails after commit, check whether the writes succeeded before retrying.

For shared helpers, accept `SqlExecutor` so callers can pass either the pool or the session. Keep the session and its JDBC connection inside the callback.

## Batch operations

Bind every parameter for each entry. A pool batch runs in one transaction. A session batch joins the current transaction.

```java
BatchBuilder batch = sql.batch("UPDATE players SET coins = ? WHERE uuid = ?");
balances.forEach((playerId, balance) -> batch.batch(ps -> {
    ps.setInt(1, balance);
    ps.setString(2, playerId.toString());
}));
int[] counts = sql.executeBatch(batch);
```

`executeBatchAsync` copies the entries on submission, so you can call `batch.reset()` immediately. Capture stable values in the callbacks.

## Driver and pool settings

Use one host name or IP address and an unencoded database name. To validate settings before opening the pool, call `driver.isValidHost(host)` and `driver.isValidDatabase(database)`.

| Driver | With `ssl` enabled | With `ssl` disabled |
|---|---|---|
| `SqlDriver.MYSQL` | `sslMode=VERIFY_IDENTITY` (Connector/J 8.0.13 or newer) | Driver default |
| `SqlDriver.MARIADB` | `sslMode=verify-full` | `sslMode=allow` (requires Connector/J 4 or newer) |
| `SqlDriver.POSTGRESQL` | `sslmode=verify-full` with the JVM trust store | Driver default |

The driver defaults to 10 seconds to connect and 30 seconds per socket read. Hikari allows 10 seconds to borrow a pooled connection. Pass the driver timeouts to `createConfig` and the pool timeout in milliseconds to `setConnectionTimeout`.

```java
var config = SqlDriver.MYSQL.createConfig(
    credentials, Duration.ofSeconds(5), Duration.ofSeconds(20));
config.setMaximumPoolSize(8);
config.setConnectionTimeout(5_000);
Sql sql = Sql.open(config);
```

For a custom JDBC URL, start with `Sql.createConfig()`, set the URL and credentials, and call `Sql.open(config)`. Leave auto-commit enabled.

## Low-level access

| Method | Ownership |
|---|---|
| `sql.getConnection()` | Close the borrowed connection with try-with-resources. |
| `tx.getConnection()` | Leave the session's connection open with auto-commit disabled. |
| `sql.getHikari()`, `sql.stream()` | Use the pool's Hikari data source or SQL Streams instance. |

The published JAR relocates HikariCP to `dev.demeng.pluginbase.sql.lib.hikari` and SQL Streams to `dev.demeng.pluginbase.sql.lib.sqlstreams`.

## Cleanup

Finish required saves before [shutdown](../core-features/schedulers.md#promises). Close the pool with `sql.close()`, bind it with `sql.bindWith(this)` in a `BasePlugin`, or let the [dependency container](../core-features/dependency-injection.md#register-dependencies) close it.
