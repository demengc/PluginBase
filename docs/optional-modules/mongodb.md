---
description: MongoDB database integration for document-based storage.
---

# MongoDB

`pluginbase-mongo` bundles the synchronous MongoDB Java driver. Run queries, writes, and cursor iteration [off the server thread](../core-features/schedulers.md#thread-safety).

## Dependency

Add `pluginbase-mongo` alongside [`pluginbase-core`](../overview/getting-started.md) at the same version.

```xml
<dependency>
  <groupId>dev.demeng.pluginbase</groupId>
  <artifactId>pluginbase-mongo</artifactId>
  <version>VERSION</version>
</dependency>
```

> **Imports use the relocated packages.** The driver is relocated from `com.mongodb` to
> `dev.demeng.pluginbase.mongo.lib.driver`, and BSON from `org.bson` to
> `dev.demeng.pluginbase.mongo.lib.bson`. Import driver and BSON classes from the relocated
> packages, for example `dev.demeng.pluginbase.mongo.lib.bson.Document`. Adjust imports the same
> way when copying examples from the MongoDB documentation.

## Credentials

`MongoCredentials` holds the connection URI and database name.

| Field      | Type     | Description                                 |
|------------|----------|---------------------------------------------|
| `uri`      | `String` | MongoDB connection URI (required, non-null)  |
| `database` | `String` | Name of the default database (required, non-null) |

There are two ways to create credentials:

```java
import dev.demeng.pluginbase.mongo.MongoCredentials;

// From explicit values
MongoCredentials credentials = MongoCredentials.of(
    "mongodb://username:password@localhost:27017",
    "minecraft"
);

// From a Bukkit ConfigurationSection (keys: "uri", "database")
MongoCredentials credentials = MongoCredentials.of(
    getConfig().getConfigurationSection("mongo")
);
```

The `ConfigurationSection` overload reads `uri` (default `mongodb://localhost:27017`) and `database` (default `minecraft`).

## Creating a Connection

The `Mongo` constructor creates a client and selects a database. It doesn't verify that the server is reachable. Reuse the client and bind it to the plugin for [cleanup](#cleanup).

```java
import dev.demeng.pluginbase.mongo.Mongo;

Mongo mongo = bind(new Mongo(credentials));
```

## API Reference

`Mongo` implements `IMongo`, which extends `Terminable`.

| Method                         | Return Type     | Description                                    |
|--------------------------------|-----------------|------------------------------------------------|
| `getClient()`                  | `MongoClient`   | The underlying MongoDB client instance         |
| `getDatabase()`                | `MongoDatabase` | The default database specified in credentials  |
| `getDatabase(String name)`     | `MongoDatabase` | A database by name from the same client        |
| `close()`                      | `void`          | Closes the client connection                   |

## Basic Operations

### Insert Document

```java
import dev.demeng.pluginbase.mongo.lib.bson.Document;
import dev.demeng.pluginbase.mongo.lib.driver.client.MongoCollection;

MongoCollection<Document> players = mongo.getDatabase().getCollection("players");

Document player = new Document()
    .append("uuid", uuid.toString())
    .append("name", playerName)
    .append("coins", 100)
    .append("level", 1);

players.insertOne(player);
```

### Find Document

```java
import dev.demeng.pluginbase.mongo.lib.driver.client.model.Filters;

// Find one
Document player = players.find(
    Filters.eq("uuid", uuid.toString())
).first();

if (player != null) {
    int coins = player.getInteger("coins");
    int level = player.getInteger("level");
}

// Find many
for (Document doc : players.find(Filters.gte("level", 10))) {
    String name = doc.getString("name");
    int level = doc.getInteger("level");
}
```

### Update Document

```java
import dev.demeng.pluginbase.mongo.lib.driver.client.model.Updates;

// Update single field
players.updateOne(
    Filters.eq("uuid", uuid.toString()),
    Updates.set("coins", 500)
);

// Update multiple fields
players.updateOne(
    Filters.eq("uuid", uuid.toString()),
    Updates.combine(
        Updates.set("coins", 500),
        Updates.set("level", 5)
    )
);

// Increment value
players.updateOne(
    Filters.eq("uuid", uuid.toString()),
    Updates.inc("coins", 100)
);
```

### Delete Document

```java
players.deleteOne(Filters.eq("uuid", uuid.toString()));
```

## Queries

```java
import dev.demeng.pluginbase.mongo.lib.driver.client.model.Sorts;

// Top players by coins
List<Document> top = players
    .find()
    .sort(Sorts.descending("coins"))
    .limit(10)
    .into(new ArrayList<>());

// Players with level >= 10
List<Document> highLevel = players
    .find(Filters.gte("level", 10))
    .into(new ArrayList<>());

// Compound filter
List<Document> results = players
    .find(Filters.and(
        Filters.gte("level", 5),
        Filters.lte("coins", 1000)
    ))
    .into(new ArrayList<>());
```

## Indexes

```java
import dev.demeng.pluginbase.mongo.lib.driver.client.model.Indexes;

players.createIndex(Indexes.ascending("uuid"));
players.createIndex(Indexes.descending("coins"));
```

## Loading and saving player data

This example assumes a plugin-defined `PlayerData` class and a `cache` keyed by UUID. Capture player and cache values on the main thread before scheduling database work.

```java
public class MyPlugin extends BasePlugin {

    private Mongo mongo;
    private MongoCollection<Document> players;

    @Override
    protected DependencyContainer configureDependencies() {
        MongoCredentials credentials = MongoCredentials.of(
            getConfig().getConfigurationSection("mongo")
        );

        this.mongo = new Mongo(credentials);
        this.players = mongo.getDatabase().getCollection("players");

        return DependencyInjection.builder()
            .register(this)
            .register(Mongo.class, mongo)
            .build();
    }

    @Override
    protected void enable() {
        Events.subscribe(PlayerJoinEvent.class)
            .handler(e -> loadPlayer(e.getPlayer()))
            .bindWith(this);

        Events.subscribe(PlayerQuitEvent.class)
            .handler(e -> savePlayer(e.getPlayer()))
            .bindWith(this);
    }

    private void loadPlayer(Player player) {
        UUID uuid = player.getUniqueId();

        Schedulers.async().supply(() -> {
            return players.find(Filters.eq("uuid", uuid.toString())).first();
        }).thenAcceptSync(doc -> {
            if (!player.isOnline()) return;
            if (doc != null) {
                PlayerData data = new PlayerData(
                    uuid,
                    doc.getString("name"),
                    doc.getInteger("coins"),
                    doc.getInteger("level")
                );
                cache.put(uuid, data);
                Text.tell(player, "&aData loaded!");
            } else {
                createPlayer(player);
            }
        });
    }

    private void savePlayer(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerData data = cache.get(uuid);

        if (data != null) {
            Document doc = new Document()
                .append("uuid", uuid.toString())
                .append("name", player.getName())
                .append("coins", data.getCoins())
                .append("level", data.getLevel())
                .append("lastLogin", System.currentTimeMillis());

            Schedulers.async().run(() -> {
                players.replaceOne(
                    Filters.eq("uuid", uuid.toString()),
                    doc,
                    new dev.demeng.pluginbase.mongo.lib.driver.client.model.ReplaceOptions().upsert(true)
                );
            });
        }
    }

    private void createPlayer(Player player) {
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        Document doc = new Document()
            .append("uuid", uuid.toString())
            .append("name", name)
            .append("coins", 0)
            .append("level", 1);

        Schedulers.async().run(() -> players.insertOne(doc))
            .thenRunSync(() -> {
                if (player.isOnline()) cache.put(uuid, new PlayerData(uuid, name, 0, 1));
            });
    }
}
```

## Cleanup

Finish pending writes before the client closes. `BasePlugin` closes a `Mongo` instance on disable if you bind it with `bind(...)` or register it in the dependency container, as above. Otherwise, call `close()` yourself.
