package dev.demeng.pluginbase.mongo;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.Test;

class MongoTest {

  @Test
  void invalidDatabase_closesClientAndPreservesBothFailures() {
    final var credentials = MongoCredentials.of("mongodb://localhost", "invalid/name");
    final var client = mock(MongoClient.class);
    final var invalidName = new IllegalArgumentException("invalid database");
    final var closeFailure = new IllegalStateException("close failed");
    when(client.getDatabase(credentials.getDatabase())).thenThrow(invalidName);
    doThrow(closeFailure).when(client).close();

    try (var clients = mockStatic(MongoClients.class)) {
      clients.when(() -> MongoClients.create(credentials.getUri())).thenReturn(client);

      assertThatThrownBy(() -> new Mongo(credentials))
          .isSameAs(invalidName)
          .hasSuppressedException(closeFailure);
    }
  }
}
