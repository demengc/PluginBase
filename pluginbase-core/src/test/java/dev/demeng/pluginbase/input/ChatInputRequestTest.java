package dev.demeng.pluginbase.input;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.bukkit.Server;
import org.bukkit.conversations.Conversation;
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
    text.verify(() ->
        Text.sendTitle(eq(player), any(), any(), eq(20), eq((int) FIVE_MINUTES_IN_TICKS), eq(20)));
    text.verify(() -> Text.tell(eq(player), anyString()), never());
    verify(onExit, never()).run();

    timeout.getValue().run();

    verify(player).abandonConversation(any());
    text.verify(() -> Text.tell(player, "&cToo slow"));
    text.verify(() -> Text.clearTitle(player));
    verify(onExit).run();
  }

  @Test
  void conversations_keepIndependentRetryStateAndResponses() {
    text.when(() -> Text.colorize(anyString())).thenAnswer(inv -> inv.getArgument(0));
    text.when(Text::getPrefix).thenReturn("");
    final Player other = mock(Player.class);
    final List<Integer> responses = new ArrayList<>();

    final ChatInputRequest<Integer> request =
        ChatInputRequest.create(ChatInputRequestTest::parseInt)
            .withInitialMessage("Enter a number")
            .withRetryMessage("Not a number")
            .onFinish(responses::add);

    final Conversation first = request.start(player);
    final Conversation second = request.start(other);

    first.acceptInput("abc");
    verify(player).sendRawMessage("&cNot a number");

    second.outputNextPrompt();
    verify(other).sendRawMessage("Enter a number");

    second.acceptInput("2");
    first.acceptInput("1");

    assertThat(responses).containsExactly(2, 1);
    assertThat(first.getState()).isEqualTo(Conversation.ConversationState.ABANDONED);
    assertThat(second.getState()).isEqualTo(Conversation.ConversationState.ABANDONED);
  }

  @Test
  void abandoningReturnedConversation_cancelsRequest() {
    final Runnable onExit = mock(Runnable.class);
    final Conversation conversation =
        ChatInputRequest.create(Function.identity()).onExit(onExit).start(player);

    conversation.abandon();

    text.verify(() -> Text.clearTitle(player));
    text.verify(() -> Text.tell(eq(player), anyString()), never());
    verify(onExit).run();
    assertThat(conversation.getState()).isEqualTo(Conversation.ConversationState.ABANDONED);
  }

  private static Integer parseInt(final String str) {
    try {
      return Integer.parseInt(str);
    } catch (final NumberFormatException ex) {
      return null;
    }
  }
}
