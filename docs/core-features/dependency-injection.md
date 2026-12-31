---
description: Simple DI system for managing class dependencies with constructor injection.
---

# Dependency Injection

## Basic Usage

### Registration

`BasePlugin` calls `configureDependencies()` before `load()`. Registration uses the exact type: `register(this)` makes the concrete plugin class available, not `BasePlugin`. For an interface, register the instance under that interface as shown below.

```java
@Override
protected DependencyContainer configureDependencies() {
    // Create instances
    Sql sql = Sql.open(SqlDriver.MYSQL, credentials);
    DataStorage storage = new MySQLStorage(sql);

    // Register dependencies
    return DependencyInjection.builder()
        .register(this)  // Register plugin instance
        .register(Sql.class, sql)
        .register(DataStorage.class, storage)
        .build();
}
```

### Using @Component

```java
@Component
public class PlayerManager {
    private final DataStorage storage;

    // Constructor injection
    public PlayerManager(DataStorage storage) {
        this.storage = storage;
    }
}
```

The first lookup constructs the component and caches it for this container. If there are several constructors, the container chooses the one with the most parameters. It doesn't try shorter ones if a dependency is missing.

Request components that use Bukkit on the server thread. The container closes registered and auto-created `AutoCloseable` instances on disable, so don't bind them to the plugin separately.

### Getting Dependencies Manually

```java
// In BasePlugin
PlayerManager manager = getDependency(PlayerManager.class);

// Anywhere else (requires access to plugin instance)
PlayerManager manager = plugin.getDependency(PlayerManager.class);
// Or via the container directly
PlayerManager manager = plugin.getDependencyContainer().getInstance(PlayerManager.class);
```

## Example with SQL storage

Run these [synchronous SQL operations](../optional-modules/sql.md#executing-statements) [off the server thread](schedulers.md). A missing player yields an empty `Optional`. A database failure throws `SQLException`, which the caller can handle separately.

```java
// Interface
public interface DataStorage {
    void save(UUID uuid, PlayerData data) throws SQLException;
    Optional<PlayerData> load(UUID uuid) throws SQLException;
}

// Implementation
public class MySQLStorage implements DataStorage {
    private final Sql sql;

    public MySQLStorage(Sql sql) {
        this.sql = sql;
    }

    @Override
    public void save(UUID uuid, PlayerData data) throws SQLException {
        String serialized = data.serialize();
        sql.execute("INSERT INTO players (uuid, data) VALUES (?, ?) "
            + "ON DUPLICATE KEY UPDATE data = ?", stmt -> {
                stmt.setString(1, uuid.toString());
                stmt.setString(2, serialized);
                stmt.setString(3, serialized);
            });
    }

    @Override
    public Optional<PlayerData> load(UUID uuid) throws SQLException {
        return sql.query("SELECT data FROM players WHERE uuid = ?",
            stmt -> stmt.setString(1, uuid.toString()),
            rs -> rs.next() ? PlayerData.deserialize(rs.getString("data")) : null
        );
    }
}

// Component using the storage
@Component
public class PlayerManager {
    private final DataStorage storage;

    public PlayerManager(DataStorage storage) {
        this.storage = storage;
    }

    public void savePlayer(UUID uuid, PlayerData data) throws SQLException {
        storage.save(uuid, data);
    }
}

// Plugin setup
public class MyPlugin extends BasePlugin {
    @Override
    protected DependencyContainer configureDependencies() {
        Sql sql = Sql.open(SqlDriver.MYSQL, credentials);
        DataStorage storage = new MySQLStorage(sql);

        return DependencyInjection.builder()
            .register(this)
            .register(Sql.class, sql)
            .register(DataStorage.class, storage)  // Register by interface
            .build();
    }

    @Override
    protected void enable() {
        PlayerManager manager = getDependency(PlayerManager.class);
        // Use manager...
    }
}
```
