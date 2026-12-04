package dev.demeng.pluginbase.testing;

import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.jspecify.annotations.Nullable;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/**
 * A {@link PlayerMock} that supports the parts of the player API PluginBase relies on and
 * MockBukkit leaves unimplemented.
 */
public class TestPlayerMock extends PlayerMock {

  private int titleResets;

  public TestPlayerMock(final ServerMock server, final String name, final UUID uuid) {
    super(server, name, uuid);
  }

  /** Records the reset. MockBukkit throws here, but PluginBase clears titles on every join. */
  @Override
  public void resetTitle() {
    titleResets++;
  }

  /**
   * Gets how many times the player's title was reset.
   *
   * @return The number of {@link #resetTitle()} calls
   */
  public int getTitleResets() {
    return titleResets;
  }

  /**
   * Gets the next message sent to the player with all formatting removed.
   *
   * @return The plain text of the next message, or {@code null} if there are none left
   */
  public @Nullable String nextPlainMessage() {
    final Component message = nextComponentMessage();
    return message == null ? null : PlainTextComponentSerializer.plainText().serialize(message);
  }
}
