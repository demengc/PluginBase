/*
 * MIT License
 *
 * Copyright (c) 2026 Demeng Chen
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package dev.demeng.pluginbase.input;

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.terminable.Terminable;
import dev.demeng.pluginbase.text.Text;
import java.util.function.Consumer;
import java.util.function.Function;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.conversations.Conversation;
import org.bukkit.conversations.ConversationAbandonedEvent;
import org.bukkit.conversations.ConversationCanceller;
import org.bukkit.conversations.ConversationContext;
import org.bukkit.conversations.ConversationFactory;
import org.bukkit.conversations.InactivityConversationCanceller;
import org.bukkit.conversations.Prompt;
import org.bukkit.conversations.StringPrompt;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;

/**
 * Requests a chat input from players, with the ability to map the string input into the object you
 * require and a retry system for invalid inputs.
 *
 * <p>While a request is active, the player's messages are taken as input and echoed back to them.
 * They never reach chat or the chat events, so other plugins cannot see or change them. If a player
 * already has a request in progress, the next one asks for input once that request has ended.
 *
 * @param <T> The expected return type for the input request
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class ChatInputRequest<T> {

  private static final String DEFAULT_EXIT_VALUE = "cancel";
  private static final String DEFAULT_TITLE = "&6Awaiting Input";
  private static final String DEFAULT_SUBTITLE = "&fSee chat for details.";
  private static final String DEFAULT_RETRY_MESSAGE = "Invalid input! Please try again.";
  private static final String DEFAULT_TIMEOUT_MESSAGE = "You did not respond in time!";
  private static final int TIMEOUT_SECONDS = 300;

  private final Function<String, @Nullable T> parser;

  @Nullable private String title;
  @Nullable private String subtitle;
  @Nullable private String initialMessage;
  @Nullable private String retryMessage;
  @Nullable private String timeoutMessage;
  @Nullable private String exitValue;
  @Nullable private Consumer<T> consumer;
  @Nullable private Consumer<@Nullable T> completion;
  @Nullable private Runnable exitRunnable;

  /**
   * Creates a new chat input request builder.
   *
   * @param parser The input parser that returns the expected object, or null if the string input is
   *     invalid
   * @param <T> The expected return type for the input request
   * @return A new chat input request builder
   */
  public static <T> ChatInputRequest<T> create(final Function<String, @Nullable T> parser) {
    return new ChatInputRequest<>(parser);
  }

  /**
   * Sets the title that is sent when input is requested. If not set, PluginBase uses its built-in
   * default.
   *
   * @param title The title sent on input request
   * @return this
   */
  public ChatInputRequest<T> withTitle(@Nullable final String title) {
    this.title = title;
    return this;
  }

  /**
   * Sets the subtitle that is sent when input is requested. If not set, PluginBase uses its
   * built-in default.
   *
   * @param subtitle The subtitle sent on input request
   * @return this
   */
  public ChatInputRequest<T> withSubtitle(@Nullable final String subtitle) {
    this.subtitle = subtitle;
    return this;
  }

  /**
   * The message that is sent the first time input is requested. If not set, an empty message will
   * be used.
   *
   * @param initialMessage The message sent on initial request
   * @return this
   */
  public ChatInputRequest<T> withInitialMessage(@Nullable final String initialMessage) {
    this.initialMessage = initialMessage;
    return this;
  }

  /**
   * The message that is sent after an invalid input. If not set, PluginBase uses its built-in
   * default.
   *
   * @param retryMessage The message sent on invalid input
   * @return this
   */
  public ChatInputRequest<T> withRetryMessage(@Nullable final String retryMessage) {
    this.retryMessage = retryMessage;
    return this;
  }

  /**
   * The message that is sent when the player has not typed anything for 5 minutes. If not set,
   * PluginBase uses its built-in default.
   *
   * @param timeoutMessage The message sent on timeout
   * @return this
   */
  public ChatInputRequest<T> withTimeoutMessage(@Nullable final String timeoutMessage) {
    this.timeoutMessage = timeoutMessage;
    return this;
  }

  /**
   * Sets the escape sequence that cancels the input request. If not set, PluginBase uses its
   * built-in default.
   *
   * @param exitValue The string a player can type to cancel the request, case-sensitive
   * @return this
   */
  public ChatInputRequest<T> withExitValue(@Nullable final String exitValue) {
    this.exitValue = exitValue;
    return this;
  }

  /**
   * The consumer that is accepted with the parsed input when a valid input has been provided. The
   * title and subtitle are cleared before it is called, and the request ends after it, even if it
   * throws. It can start another request for the player.
   *
   * @param consumer The consumer to be accepted with the input
   * @return this
   */
  public ChatInputRequest<T> onFinish(@Nullable final Consumer<T> consumer) {
    this.consumer = consumer;
    return this;
  }

  /**
   * Runs once per start when the conversation ends, after any {@link #onFinish(Consumer)} and
   * before {@link #onExit(Runnable)}.
   *
   * @param completion Receives the accepted value, or null if the request ended without one
   * @return this
   */
  public ChatInputRequest<T> onComplete(@Nullable final Consumer<@Nullable T> completion) {
    this.completion = completion;
    return this;
  }

  /**
   * The runnable ran on exit. This is called once each time the request is started: after an input
   * is accepted, when the request times out, when the player quits, or when it is cancelled, either
   * with the configured escape sequence or by closing the terminable returned from {@link
   * #start(Player)}.
   *
   * @param exitRunnable The runnable to run on exit
   * @return this
   */
  public ChatInputRequest<T> onExit(@Nullable final Runnable exitRunnable) {
    this.exitRunnable = exitRunnable;
    return this;
  }

  /**
   * Requests the specified player for input. The same request can be started for several players at
   * once, and each player's retries are tracked separately.
   *
   * <p>Closing the returned terminable cancels the request: the title is cleared and the {@link
   * #onExit(Runnable)} runnable runs, as it does when the player types the exit value. Closing it
   * after the request has ended does nothing. Bind it to the plugin to cancel the request when the
   * plugin is disabled.
   *
   * @param p The player to request input from
   * @return A terminable that cancels the request, and is closed once the request has ended
   */
  public Terminable start(final Player p) {
    final InputPrompt prompt = copy().new InputPrompt(p);
    final Conversation conversation =
        new ConversationFactory(BaseManager.getPlugin())
            .withModality(false)
            .withFirstPrompt(prompt)
            .withConversationCanceller(prompt.timeout)
            .addConversationAbandonedListener(e -> prompt.onEnd())
            .buildConversation(p);
    conversation.begin();
    return new Request(conversation, prompt);
  }

  /** Copies the settings, so that changing this builder does not affect requests in progress. */
  private ChatInputRequest<T> copy() {
    return new ChatInputRequest<>(parser)
        .withTitle(title)
        .withSubtitle(subtitle)
        .withInitialMessage(initialMessage)
        .withRetryMessage(retryMessage)
        .withTimeoutMessage(timeoutMessage)
        .withExitValue(exitValue)
        .onFinish(consumer)
        .onComplete(completion)
        .onExit(exitRunnable);
  }

  private String resolveTitle() {
    return title == null ? DEFAULT_TITLE : title;
  }

  private String resolveSubtitle() {
    return subtitle == null ? DEFAULT_SUBTITLE : subtitle;
  }

  private String resolveRetryMessage() {
    return retryMessage == null ? DEFAULT_RETRY_MESSAGE : retryMessage;
  }

  private String resolveTimeoutMessage() {
    return timeoutMessage == null ? DEFAULT_TIMEOUT_MESSAGE : timeoutMessage;
  }

  private String resolveExitValue() {
    return exitValue == null ? DEFAULT_EXIT_VALUE : exitValue;
  }

  private record Request(Conversation conversation, ChatInputRequest<?>.InputPrompt prompt)
      implements Terminable {

    @Override
    public void close() {
      prompt.hideTitle();
      conversation.abandon();
    }

    @Override
    public boolean isClosed() {
      return conversation.getState() == Conversation.ConversationState.ABANDONED;
    }
  }

  /**
   * Conversations are used, rather than a chat listener, because the server diverts their input
   * before it fires any chat event. Other plugins can therefore neither intercept nor leak it.
   *
   * <p>The server queues a conversation while the player is in another one, and asks the first
   * question of the next one before it notifies the listeners of the one that ended. The title and
   * the timeout therefore start with the question, and the title is hidden before the end.
   */
  @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
  private final class InputPrompt extends StringPrompt {

    private final Player player;
    private final InputTimeout timeout = new InputTimeout(this);

    private boolean asked;
    private boolean retrying;
    private boolean titleShown;
    private boolean handlingInput;
    private boolean ended;
    @Nullable private T accepted;

    @Override
    public String getPromptText(final ConversationContext context) {

      if (!asked) {
        asked = true;
        timeout.start();
        display(() -> {
          Text.sendTitle(player, resolveTitle(), resolveSubtitle(), 20, TIMEOUT_SECONDS * 20, 20);
          titleShown = true;
        });
      }

      if (retrying) {
        return Text.colorize(Text.getPrefix() + "&c" + resolveRetryMessage());
      }

      if (initialMessage != null) {
        return Text.colorize(Text.getPrefix() + initialMessage);
      }

      return "";
    }

    @Nullable
    @Override
    public Prompt acceptInput(final ConversationContext context, @Nullable final String input) {

      if (ended || accepted != null) {
        return Prompt.END_OF_CONVERSATION;
      }
      if (handlingInput) {
        return this;
      }
      if (input == null || input.equals(resolveExitValue())) {
        hideTitle();
        return Prompt.END_OF_CONVERSATION;
      }

      handlingInput = true;
      try {
        final T response = parser.apply(input);

        if (ended) {
          return Prompt.END_OF_CONVERSATION;
        }
        if (response == null) {
          retrying = true;
          return this;
        }

        accepted = response;
        hideTitle();
        if (consumer != null) {
          consumer.accept(response);
        }
      } catch (final Throwable t) {
        // Rethrowing would leave the conversation open, still taking the player's messages.
        hideTitle();
        Common.error(t, "Error whilst handling chat input.", false);
      } finally {
        handlingInput = false;
        if (ended) {
          notifyCompletion();
        }
      }

      return Prompt.END_OF_CONVERSATION;
    }

    private void hideTitle() {
      if (titleShown) {
        titleShown = false;
        Text.clearTitle(player);
      }
    }

    private void onTimeout() {
      hideTitle();
      display(() -> Text.tell(player, "&c" + resolveTimeoutMessage()));
    }

    private void onEnd() {
      if (ended) {
        return;
      }
      ended = true;
      timeout.stop();
      hideTitle();

      // Closing the handle inside the parser or onFinish abandons the conversation synchronously.
      if (!handlingInput) {
        notifyCompletion();
      }
    }

    private void notifyCompletion() {
      try {
        if (completion != null) {
          completion.accept(accepted);
        }
      } finally {
        if (exitRunnable != null) {
          exitRunnable.run();
        }
      }
    }

    /**
     * Shows text that may be impossible to parse. The conversation already takes the player's
     * messages at this point, so it must continue without the text.
     */
    private void display(final Runnable action) {
      try {
        action.run();
      } catch (final RuntimeException ex) {
        Common.error(ex, "Failed to display chat input text.", false);
      }
    }
  }

  /**
   * Starts timing once the player is asked. Bukkit's built-in timer is private and retains the
   * conversation until it fires, so we keep our own task to cancel when the request ends.
   */
  private static final class InputTimeout extends InactivityConversationCanceller {

    private final ChatInputRequest<?>.InputPrompt prompt;
    @Nullable private BukkitTask task;

    private InputTimeout(final ChatInputRequest<?>.InputPrompt prompt) {
      super(BaseManager.getPlugin(), TIMEOUT_SECONDS);
      this.prompt = prompt;
    }

    @Override
    public void setConversation(final Conversation conversation) {
      this.conversation = conversation;
    }

    @Override
    public boolean cancelBasedOnInput(final ConversationContext context, final String input) {
      stop();
      start();
      return false;
    }

    private void start() {
      task = Bukkit.getScheduler().runTaskLater(plugin, this::expire, timeoutSeconds * 20L);
    }

    private void stop() {
      if (task != null) {
        task.cancel();
        task = null;
      }
    }

    private void expire() {
      task = null;
      if (conversation.getState() == Conversation.ConversationState.STARTED) {
        prompt.onTimeout();
        conversation.abandon(new ConversationAbandonedEvent(conversation, this));
      }
    }

    // The factory clones its cancellers so that it can build several conversations.
    @Override
    @SuppressWarnings("MethodDoesntCallSuperMethod")
    public ConversationCanceller clone() {
      return this;
    }
  }
}
