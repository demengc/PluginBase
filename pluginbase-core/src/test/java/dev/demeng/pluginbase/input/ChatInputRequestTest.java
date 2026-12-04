package dev.demeng.pluginbase.input;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.text.Text;
import java.util.function.Function;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

class ChatInputRequestTest {

  private static final long FIVE_MINUTES_IN_TICKS = 5 * 60 * 20;

  private final BukkitScheduler scheduler = mock(BukkitScheduler.class);
  private final Player player = mock(Player.class);

  private MockedStatic<Text> text;

  @BeforeEach
  void setUp() {
    final JavaPlugin plugin = mock(JavaPlugin.class);
    final Server server = mock(Server.class);
    when(plugin.getServer()).thenReturn(server);
    when(server.getScheduler()).thenReturn(scheduler);
    BaseManager.setPlugin(plugin);
    text = mockStatic(Text.class);
  }

  @AfterEach
  void tearDown() {
    text.close();
    BaseManager.setPlugin(null);
  }

  @Test
  void inactivity_abandonsRequestAfterFiveMinutes() {
    final Runnable onExit = mock(Runnable.class);

    ChatInputRequest.create(Function.identity())
        .withTimeoutMessage("Too slow")
        .onExit(onExit)
        .start(player);

    final ArgumentCaptor<Runnable> timeout = ArgumentCaptor.forClass(Runnable.class);
    verify(scheduler)
        .scheduleSyncDelayedTask(any(Plugin.class), timeout.capture(), eq(FIVE_MINUTES_IN_TICKS));
    text.verify(
        () ->
            Text.sendTitle(
                eq(player), any(), any(), eq(20), eq((int) FIVE_MINUTES_IN_TICKS), eq(20)));
    text.verify(() -> Text.tell(eq(player), anyString()), never());
    verify(onExit, never()).run();

    timeout.getValue().run();

    verify(player).abandonConversation(any());
    text.verify(() -> Text.tell(player, "&cToo slow"));
    text.verify(() -> Text.clearTitle(player));
    verify(onExit).run();
  }
}
