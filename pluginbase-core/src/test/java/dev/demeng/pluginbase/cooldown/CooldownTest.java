package dev.demeng.pluginbase.cooldown;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class CooldownTest {

  @Test
  void ofTicks_convertsTicksToMillis() {
    assertThat(Cooldown.ofTicks(20).getDuration()).isEqualTo(1000);
  }

  @Test
  void test_passesOnceThenBlocksUntilDurationElapses() {
    final Cooldown cooldown = Cooldown.of(1, TimeUnit.HOURS);

    assertThat(cooldown.test()).isTrue();
    assertThat(cooldown.test()).isFalse();
    assertThat(cooldown.testSilently()).isFalse();
  }

  @Test
  void test_passesAgainOnceDurationHasElapsed() {
    final Cooldown cooldown = Cooldown.of(10, TimeUnit.SECONDS);
    cooldown.setLastTested(System.currentTimeMillis() - 11_000);

    assertThat(cooldown.test()).isTrue();
    assertThat(cooldown.remainingMillis()).isPositive();
  }

  @Test
  void testSilently_doesNotStartCooldown() {
    final Cooldown cooldown = Cooldown.of(1, TimeUnit.HOURS);

    assertThat(cooldown.testSilently()).isTrue();
    assertThat(cooldown.testSilently()).isTrue();
    assertThat(cooldown.getLastTested()).isEmpty();
  }

  @Test
  void remainingTime_reflectsTimeSinceLastTest() {
    final Cooldown cooldown = Cooldown.of(10, TimeUnit.SECONDS);
    assertThat(cooldown.remainingMillis()).isZero();

    cooldown.setLastTested(System.currentTimeMillis() - 4_000);

    assertThat(cooldown.remainingTime(TimeUnit.SECONDS)).isBetween(5L, 6L);
  }

  @Test
  void setLastTested_nonPositive_clearsLastTested() {
    final Cooldown cooldown = Cooldown.of(1, TimeUnit.SECONDS);
    cooldown.reset();

    cooldown.setLastTested(-1);

    assertThat(cooldown.getLastTested()).isEmpty();
    assertThat(cooldown.testSilently()).isTrue();
  }

  @Test
  void copy_keepsDurationButNotLastTested() {
    final Cooldown original = Cooldown.of(5, TimeUnit.SECONDS);
    original.test();

    final Cooldown copy = original.copy();

    assertThat(copy.getDuration()).isEqualTo(5000);
    assertThat(copy.getLastTested()).isEmpty();
  }
}
