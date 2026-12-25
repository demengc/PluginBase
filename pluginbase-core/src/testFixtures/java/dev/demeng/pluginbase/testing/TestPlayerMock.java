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

  private @Nullable String shownTitle;

  public TestPlayerMock(final ServerMock server, final String name, final UUID uuid) {
    super(server, name, uuid);
  }

  @Override
  public void sendTitle(
      final @Nullable String title,
      final @Nullable String subtitle,
      final int fadeIn,
      final int stay,
      final int fadeOut) {
    super.sendTitle(title, subtitle, fadeIn, stay, fadeOut);
    shownTitle = title;
  }

  /** Clears the title returned by {@link #getShownTitle()}. MockBukkit throws here. */
  @Override
  public void resetTitle() {
    shownTitle = null;
  }

  /**
   * Gets the last title sent to the player that has not been reset since. Titles do not expire, and
   * ones sent as Adventure components are not recorded.
   *
   * @return The title with section color codes, or {@code null} if there is none
   */
  public @Nullable String getShownTitle() {
    return shownTitle;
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
