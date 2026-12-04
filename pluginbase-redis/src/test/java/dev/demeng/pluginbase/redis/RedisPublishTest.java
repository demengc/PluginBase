package dev.demeng.pluginbase.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.google.gson.TypeAdapter;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.JedisPool;

class RedisPublishTest {

  @Test
  void publishObject_whenSerializationThrows_returnsFalse() {
    final JedisPool pool = mock(JedisPool.class);
    final Redis redis = new Redis("server", pool, Runnable::run);

    assertThat(redis.publishObject("channel", new Unserializable())).isFalse();

    verifyNoInteractions(pool);
  }

  @JsonAdapter(ThrowingAdapter.class)
  private static final class Unserializable {}

  private static final class ThrowingAdapter extends TypeAdapter<Unserializable> {

    @Override
    public void write(final JsonWriter out, final Unserializable value) {
      throw new IllegalStateException("cannot serialize");
    }

    @Override
    public Unserializable read(final JsonReader in) {
      throw new UnsupportedOperationException();
    }
  }
}
