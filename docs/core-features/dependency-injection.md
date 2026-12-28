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
    Sql sql = new Sql(null, null, credentials);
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

The container closes registered and auto-created `AutoCloseable` instances on plugin disable. Don't also bind those instances to the plugin.

Shutdown does not wait for a component constructor running on another thread. If the constructor finishes after the container closes, the lookup closes the new component on the constructing thread and throws `IllegalStateException`. Create components that require Bukkit access on the server thread.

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

The storage methods below use synchronous, [best-effort SQL](../optional-modules/sql.md#best-effort-and-strict-modes). Run them [off the server thread](schedulers.md). For player data, prefer strict queries so a database error can't be mistaken for a missing player.

```java
// Interface
public interface DataStorage {
    void save(UUID uuid, PlayerData data);
    PlayerData load(UUID uuid);
}

// Implementation
public class MySQLStorage implements DataStorage {
    private final Sql sql;

    public MySQLStorage(Sql sql) {
        this.sql = sql;
    }

    @Override
    public void save(UUID uuid, PlayerData data) {
        sql.execute("INSERT INTO players VALUES (?, ?)", stmt -> {
            stmt.setString(1, uuid.toString());
            stmt.setString(2, data.serialize());
        });
    }

    @Override
    public PlayerData load(UUID uuid) {
        return sql.query("SELECT * FROM players WHERE uuid = ?",
            stmt -> stmt.setString(1, uuid.toString()),
            rs -> rs.next() ? PlayerData.deserialize(rs.getString("data")) : null
        ).orElse(null);
    }
}

// Component using the storage
@Component
public class PlayerManager {
    private final DataStorage storage;

    public PlayerManager(DataStorage storage) {
        this.storage = storage;
    }

    public void savePlayer(UUID uuid, PlayerData data) {
        storage.save(uuid, data);
    }
}

// Plugin setup
public class MyPlugin extends BasePlugin {
    @Override
    protected DependencyContainer configureDependencies() {
        Sql sql = new Sql(null, null, credentials);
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
