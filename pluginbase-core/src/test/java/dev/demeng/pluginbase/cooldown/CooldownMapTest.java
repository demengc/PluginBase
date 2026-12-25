package dev.demeng.pluginbase.cooldown;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.base.Ticker;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class CooldownMapTest {

  private final CooldownMap<String> map = CooldownMap.create(Cooldown.of(1, TimeUnit.HOURS));

  @Test
  void test_tracksEachKeyIndependently() {
    assertThat(map.test("a")).isTrue();
    assertThat(map.test("b")).isTrue();
    assertThat(map.test("a")).isFalse();
    assertThat(map.getAll()).containsOnlyKeys("a", "b");
  }

  @Test
  void get_createsCooldownFromBaseOnFirstAccess() {
    final Cooldown cooldown = map.get("a");

    assertThat(cooldown).isNotSameAs(map.getBase()).isSameAs(map.get("a"));
    assertThat(cooldown.getDuration()).isEqualTo(map.getBase().getDuration());
    assertThat(cooldown.getLastTested()).isEmpty();
  }

  @Test
  void entry_isDroppedOnlyAfterDurationAndMarginWithoutAccess() {
    final AtomicLong nanos = new AtomicLong();
    final CooldownMap<String> timed =
        new CooldownMap<>(
            Cooldown.of(1, TimeUnit.HOURS),
            new Ticker() {
              @Override
              public long read() {
                return nanos.get();
              }
            });
    final long expiry = TimeUnit.HOURS.toNanos(1) + TimeUnit.SECONDS.toNanos(10);
    final Cooldown cooldown = timed.get("a");

    nanos.addAndGet(expiry - 1);
    assertThat(timed.get("a")).isSameAs(cooldown);
    nanos.addAndGet(expiry - 1);
    assertThat(timed.get("a")).isSameAs(cooldown);
    nanos.addAndGet(expiry);
    assertThat(timed.getAll()).doesNotContainKey("a");
    assertThat(timed.get("a")).isNotSameAs(cooldown);
  }

  @Test
  void put_acceptsCooldownWithSameDuration() {
    final Cooldown running = Cooldown.of(60, TimeUnit.MINUTES);
    running.reset();

    map.put("a", running);

    assertThat(map.testSilently("a")).isFalse();
  }

  @Test
  void put_rejectsCooldownWithDifferentDuration() {
    assertThatThrownBy(() -> map.put("a", Cooldown.of(5, TimeUnit.SECONDS)))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
