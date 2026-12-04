package dev.demeng.pluginbase.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.gson.TypeAdapter;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

class RedisPublishTest {

  @Test
  void publishObject_whenSerializationThrows_returnsFalse() {
    final JedisPool pool = mock(JedisPool.class);
    final Redis redis = new Redis("server", pool, Runnable::run);

    assertThat(redis.publishObject("channel", new Unserializable())).isFalse();

    verifyNoInteractions(pool);
  }

  @Test
  void publishString_whenExecutorRejects_returnsFalse() {
    final JedisPool pool = mock(JedisPool.class);
    final Redis redis =
        new Redis(
            "server",
            pool,
            task -> {
              throw new RejectedExecutionException("shut down");
            });

    assertThat(redis.publishString("channel", "message")).isFalse();

    verifyNoInteractions(pool);
  }

  @Test
  void publishString_publishesThroughGivenExecutor() {
    final JedisPool pool = mock(JedisPool.class);
    final Jedis jedis = mock(Jedis.class);
    when(pool.getResource()).thenReturn(jedis);
    final List<Runnable> queued = new ArrayList<>();
    final Redis redis = new Redis("server", pool, queued::add);

    assertThat(redis.publishString("channel", "message")).isTrue();
    verifyNoInteractions(pool);

    queued.forEach(Runnable::run);
    verify(jedis).publish(eq("channel"), anyString());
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
