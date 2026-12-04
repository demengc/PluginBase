package dev.demeng.pluginbase.testing;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.opentest4j.AssertionFailedError;

/** A {@link ServerMock} whose players are {@link TestPlayerMock}s. */
public class TestServerMock extends ServerMock {

  private final AtomicInteger playerCount = new AtomicInteger();

  /**
   * Creates a player with a generated name, connects it and fires the usual join events.
   *
   * @return The added player
   */
  @Override
  public TestPlayerMock addPlayer() {
    return addPlayer("Player" + playerCount.incrementAndGet());
  }

  /**
   * Creates a player with the given name, connects it and fires the usual join events.
   *
   * @param name The player's name
   * @return The added player
   */
  @Override
  public TestPlayerMock addPlayer(final String name) {
    final TestPlayerMock player = new TestPlayerMock(this, name, UUID.randomUUID());
    addPlayer(player);
    return player;
  }

  /**
   * Removes and returns every message sent to the console so far, with formatting removed.
   *
   * @return The console messages, oldest first
   */
  public List<String> drainConsole() {
    final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) getConsoleSender();
    final List<String> messages = new ArrayList<>();
    Component message;
    while ((message = console.nextComponentMessage()) != null) {
      messages.add(PlainTextComponentSerializer.plainText().serialize(message));
    }
    return messages;
  }

  /**
   * Performs server ticks until the condition holds, for work that hops between async threads and
   * the main thread (such as a promise that continues with a sync stage).
   *
   * <p>Ticks are performed back to back while waiting on real threads, so server time can advance
   * by thousands of ticks within a few milliseconds. Any delayed or repeating sync task scheduled
   * alongside the condition may run far sooner, and far more often, than its delay suggests.
   *
   * @param condition The condition to wait for
   * @throws AssertionFailedError If the condition does not hold within five seconds
   */
  public void tickUntil(final BooleanSupplier condition) {
    final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionFailedError("Condition not met within 5 seconds");
      }
      getScheduler().performOneTick();
      Thread.onSpinWait();
    }
  }
}
