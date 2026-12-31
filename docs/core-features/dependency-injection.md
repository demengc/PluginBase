---
description: Register services and inject them into components by constructor.
---

# Dependency Injection

## Register dependencies

`BasePlugin` calls `configureDependencies()` before `load()`. Register each instance under the type its consumers request. For example, `register(this)` uses the concrete plugin class, while `register(DataStorage.class, storage)` exposes an implementation through its interface.

```java
@Override
protected DependencyContainer configureDependencies() {
    Sql sql = Sql.open(SqlDriver.MYSQL, credentials);
    return DependencyInjection.builder()
        .register(this)
        .register(Sql.class, sql)
        .register(DataStorage.class, new MySqlStorage(sql))
        .build();
}
```

On disable, the container closes registered and automatically created `AutoCloseable` instances. That includes the [SQL pool](../optional-modules/sql.md#setup), so you can skip `bindWith(this)`.

## Inject dependencies with @Component

Annotate a class with `@Component` to let the container construct it on first use and reuse it for later lookups.

```java
@Component
public class PlayerManager {
    private final DataStorage storage;

    public PlayerManager(DataStorage storage) {
        this.storage = storage;
    }

    public Optional<Integer> getBalance(UUID uuid) throws SQLException {
        return storage.loadCoins(uuid);
    }
}
```

The container selects the constructor with the most parameters. If any dependency is missing, lookup fails. Request components that access Bukkit on the server thread.

In your plugin, call `getDependency(PlayerManager.class)`. Elsewhere, use `plugin.getDependency(PlayerManager.class)` or `container.getInstance(PlayerManager.class)`.

## Example with SQL storage

`PlayerManager` depends only on `DataStorage`, so you can swap implementations at registration. This example uses the [SQL guide's player table](../optional-modules/sql.md#writing-data). Run `getBalance` off the server thread because the query is synchronous.

```java
public interface DataStorage {
    Optional<Integer> loadCoins(UUID uuid) throws SQLException;
}

public record MySqlStorage(Sql sql) implements DataStorage {
    @Override
    public Optional<Integer> loadCoins(UUID uuid) throws SQLException {
        return sql.query("SELECT coins FROM players WHERE uuid = ?",
            ps -> ps.setString(1, uuid.toString()),
            rs -> rs.next() ? rs.getInt("coins") : null);
    }
}
```
