package dev.demeng.pluginbase.input;

import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.terminable.Terminable;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class ChatInputRequestTest {

  private static final long FIVE_MINUTES_IN_TICKS = 5 * 60 * 20;

  private final List<Integer> accepted = new ArrayList<>();
  private final List<Optional<Integer>> results = new ArrayList<>();

  private TestServerMock server;
  private TestPlayerMock player;

  @BeforeEach
  void setUp(final TestServerMock server) {
    this.server = server;
    this.player = server.addPlayer();
  }

  private ChatInputRequest<Integer> request() {
    return ChatInputRequest.create(Common::checkInt)
        .withInitialMessage("Enter a number")
        .withRetryMessage("Not a number")
        .withTimeoutMessage("Too slow")
        .onSuccess(accepted::add)
        .onComplete(results::add);
  }

  @Test
  void completion_reportsOneResultPerStartAfterRetriesOrCancellation() throws Exception {
    final ChatInputRequest<Integer> request = request();
    final Terminable first = request.start(player);
    final Terminable queued = request.start(player);
    request.start(player);
    request.start(player);
    request.start(player);
    request.onComplete(null);

    player.acceptConversationInput("invalid");
    assertThat(results).isEmpty();
    player.acceptConversationInput("42");
    first.close();
    queued.close();
    queued.close();
    player.acceptConversationInput("cancel");
    server.getScheduler().performTicks(FIVE_MINUTES_IN_TICKS);
    player.disconnect();

    assertThat(results)
        .containsExactly(
            Optional.of(42),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
    assertThat(accepted).containsExactly(42);
  }

  @Test
  void parserClosingRequest_discardsItsResultAndCompletesAsCancelled() {
    final AtomicReference<Terminable> handle = new AtomicReference<>();
    handle.set(
        ChatInputRequest.create(
                input -> {
                  handle.get().closeAndReportException();
                  return Integer.valueOf(input);
                })
            .onSuccess(accepted::add)
            .onComplete(results::add)
            .start(player));

    player.acceptConversationInput("42");

    assertThat(accepted).isEmpty();
    assertThat(results).containsExactly(Optional.empty());
  }

  @Test
  void successClosingRequest_defersCompletionUntilItReturns() {
    final AtomicReference<Terminable> handle = new AtomicReference<>();
    final List<String> events = new ArrayList<>();
    handle.set(
        request()
            .onSuccess(value -> {
              events.add("start");
              handle.get().closeAndReportException();
              events.add("end");
            })
            .onComplete(value -> events.add("complete " + value.orElseThrow()))
            .start(player));

    player.acceptConversationInput("42");

    assertThat(events).containsExactly("start", "end", "complete 42");
  }

  @Test
  void nestedInput_doesNotReplaceAnAcceptedValueOrRepeatCallbacks() {
    request()
        .onSuccess(value -> {
          accepted.add(value);
          if (value == 1) {
            player.acceptConversationInput("2");
          }
        })
        .start(player);

    player.acceptConversationInput("1");

    assertThat(accepted).containsExactly(1);
    assertThat(results).containsExactly(Optional.of(1));
  }

  @Test
  void start_showsTitleAndInitialMessage() {
    request().withTitle("&6Number?").withSubtitle("&fType it in chat").start(player);

    assertThat(player.nextTitle()).isEqualTo("§6Number?");
    assertThat(player.nextSubTitle()).isEqualTo("§fType it in chat");
    assertThat(player.nextPlainMessage()).isEqualTo("Enter a number");
  }

  @Test
  void validInput_passesParsedValueToConsumerAndExits() {
    final Terminable handle = request().start(player);

    player.acceptConversationInput("42");

    assertThat(accepted).containsExactly(42);
    assertThat(results).containsExactly(Optional.of(42));
    assertThat(handle.isClosed()).isTrue();
    assertThat(player.getShownTitle()).isNull();
    assertThat(server.getScheduler().getPendingTasks()).isEmpty();
  }

  @Test
  void invalidInput_promptsRetryUntilValid() {
    request().start(player);
    player.nextPlainMessage();

    player.acceptConversationInput("abc");
    assertThat(player.nextPlainMessage()).as("echoed input").isEqualTo("abc");
    assertThat(player.nextPlainMessage()).isEqualTo("Not a number");
    assertThat(accepted).isEmpty();
    assertThat(results).isEmpty();

    player.acceptConversationInput("7");
    assertThat(accepted).containsExactly(7);
  }

  @Test
  void exitValue_cancelsWithoutAcceptingInput() {
    request().withExitValue("stop").start(player);

    player.acceptConversationInput("stop");
    player.acceptConversationInput("5");

    assertThat(accepted).isEmpty();
    assertThat(results).containsExactly(Optional.empty());
    assertThat(player.getShownTitle()).isNull();
  }

  @Test
  void inactivity_abandonsRequestAfterFiveMinutes() {
    request().start(player);
    player.nextPlainMessage();

    server.getScheduler().performTicks(FIVE_MINUTES_IN_TICKS - 1);
    assertThat(results).isEmpty();

    server.getScheduler().performTicks(1);
    assertThat(results).containsExactly(Optional.empty());
    assertThat(player.nextPlainMessage()).isEqualTo("Too slow");

    player.acceptConversationInput("5");
    assertThat(accepted).isEmpty();
  }

  @Test
  void invalidInput_restartsTheFiveMinuteTimeout() {
    final Terminable handle = request().start(player);
    server.getScheduler().performTicks(FIVE_MINUTES_IN_TICKS - 1);
    player.acceptConversationInput("abc");

    server.getScheduler().performTicks(FIVE_MINUTES_IN_TICKS - 1);
    assertThat(handle.isClosed()).isFalse();

    server.getScheduler().performOneTick();
    assertThat(handle.isClosed()).isTrue();
    assertThat(results).containsExactly(Optional.empty());
  }

  @Test
  void disconnect_endsActiveAndQueuedRequestsAndCancelsTimeout() {
    final Terminable active = request().start(player);
    final Terminable queued = request().start(player);
    assertThat(server.getScheduler().getPendingTasks()).hasSize(1);

    player.disconnect();
    server.getScheduler().performOneTick(); // Allow the menu listener's quit cleanup to run.

    assertThat(active.isClosed()).isTrue();
    assertThat(queued.isClosed()).isTrue();
    assertThat(results).containsExactly(Optional.empty(), Optional.empty());
    assertThat(server.getScheduler().getPendingTasks()).isEmpty();
  }

  @Test
  void conversations_keepIndependentRetryStateAndResponses() {
    final TestPlayerMock other = server.addPlayer();
    final ChatInputRequest<Integer> request = request();
    request.start(player);
    player.nextPlainMessage();
    player.acceptConversationInput("abc");

    request.start(other);
    assertThat(other.nextPlainMessage()).isEqualTo("Enter a number");

    other.acceptConversationInput("2");
    player.acceptConversationInput("1");

    assertThat(accepted).containsExactly(2, 1);
    assertThat(results).containsExactly(Optional.of(2), Optional.of(1));
  }

  @Test
  void close_cancelsRequestOnce() throws Exception {
    final Terminable handle = request().start(player);
    player.nextPlainMessage();
    assertThat(handle.isClosed()).isFalse();

    handle.close();
    handle.close();
    player.acceptConversationInput("5");

    assertThat(handle.isClosed()).isTrue();
    assertThat(results).containsExactly(Optional.empty());
    assertThat(accepted).isEmpty();
    assertThat(player.nextPlainMessage()).as("no timeout message").isNull();
    assertThat(player.getShownTitle()).isNull();
  }

  @Test
  void close_afterCompletion_doesNothing() throws Exception {
    final Terminable handle = request().start(player);
    player.acceptConversationInput("1");
    player.sendTitle("Unrelated", "", 0, 20, 0);

    handle.close();

    assertThat(results).containsExactly(Optional.of(1));
    assertThat(player.getShownTitle()).isEqualTo("Unrelated");
  }

  @Test
  void consumerStartingAnotherRequest_keepsItsTitleAndTakesNextInput() {
    final List<Integer> second = new ArrayList<>();
    request()
        .onSuccess(value -> {
          accepted.add(value);
          request().withTitle("&6Second").onSuccess(second::add).start(player);
        })
        .start(player);

    player.acceptConversationInput("1");
    assertThat(accepted).containsExactly(1);
    assertThat(results).containsExactly(Optional.of(1));
    assertThat(player.getShownTitle()).isEqualTo("§6Second");

    player.acceptConversationInput("2");
    assertThat(accepted).containsExactly(1);
    assertThat(second).containsExactly(2);
    assertThat(results).containsExactly(Optional.of(1), Optional.of(2));
    assertThat(player.getShownTitle()).isNull();
  }

  @Test
  void throwingConsumer_isReportedAndStillEndsRequest() {
    final Terminable handle =
        request()
            .onSuccess(value -> {
              throw new IllegalStateException("Consumer failed");
            })
            .start(player);

    player.acceptConversationInput("1");

    assertThat(handle.isClosed()).isTrue();
    assertThat(results).containsExactly(Optional.of(1));
    assertThat(server.drainConsole()).contains("Description: Error whilst handling chat input.");
  }

  @Test
  void throwingCompletion_isReportedAndDoesNotInterruptTheNextRequest() {
    final Terminable first =
        request()
            .onComplete(result -> {
              throw new IllegalStateException("Completion failed");
            })
            .start(player);
    request().start(player);

    player.acceptConversationInput("cancel");
    player.acceptConversationInput("42");

    assertThat(first.isClosed()).isTrue();
    assertThat(server.drainConsole()).contains("Description: Error whilst completing chat input.");
    assertThat(results).containsExactly(Optional.of(42));
    assertThat(server.getScheduler().getPendingTasks()).isEmpty();
  }

  @Test
  void throwingParser_isReportedAndEndsRequest() {
    final Terminable handle =
        ChatInputRequest.create(Integer::valueOf).onComplete(results::add).start(player);

    player.acceptConversationInput("abc");

    assertThat(handle.isClosed()).isTrue();
    assertThat(player.isConversing()).isFalse();
    assertThat(results).containsExactly(Optional.empty());
    assertThat(player.getShownTitle()).isNull();
    assertThat(server.drainConsole()).contains("Description: Error whilst handling chat input.");
  }

  @Test
  void queuedRequest_showsTitleAndStartsTimeoutOnceAsked() {
    request().withTitle("First").start(player);
    final Terminable queued = request().withTitle("Second").start(player);
    assertThat(player.getShownTitle()).isEqualTo("First");

    server.getScheduler().performTicks(FIVE_MINUTES_IN_TICKS - 1);
    player.acceptConversationInput("1");
    assertThat(player.getShownTitle()).isEqualTo("Second");

    server.getScheduler().performTicks(FIVE_MINUTES_IN_TICKS - 1);
    assertThat(queued.isClosed()).isFalse();

    server.getScheduler().performTicks(1);
    assertThat(queued.isClosed()).isTrue();
    assertThat(player.getShownTitle()).isNull();
  }

  @Test
  void endingWithoutInput_keepsTitleOfQueuedRequest() throws Exception {
    final Terminable closed = request().withTitle("Closed").start(player);
    request().withTitle("Cancelled").start(player);
    request().withTitle("Timed out").start(player);
    request().withTitle("Last").start(player);

    closed.close();
    assertThat(player.getShownTitle()).isEqualTo("Cancelled");

    player.acceptConversationInput("cancel");
    assertThat(player.getShownTitle()).isEqualTo("Timed out");

    server.getScheduler().performTicks(FIVE_MINUTES_IN_TICKS);
    assertThat(player.getShownTitle()).isEqualTo("Last");
  }

  @Test
  void close_whileQueued_keepsTitleOfActiveRequest() throws Exception {
    request().withTitle("Active").start(player);
    final Terminable queued = request().withTitle("Queued").start(player);

    queued.close();

    assertThat(queued.isClosed()).isTrue();
    assertThat(player.getShownTitle()).isEqualTo("Active");

    player.acceptConversationInput("1");
    assertThat(accepted).containsExactly(1);
    assertThat(player.isConversing()).isFalse();
  }

  @Test
  void unparsableTitle_isReportedAndRequestContinues() {
    final Terminable handle = request().withTitle("mini:\u00a74Title").start(player);
    assertThat(server.drainConsole()).contains("Description: Failed to display chat input text.");
    assertThat(player.nextPlainMessage()).isEqualTo("Enter a number");

    server.getScheduler().performTicks(FIVE_MINUTES_IN_TICKS);
    assertThat(handle.isClosed()).isTrue();
    assertThat(results).containsExactly(Optional.empty());
  }

  @Test
  void unparsableTitleOfQueuedRequest_doesNotAffectPreviousRequest() {
    request().start(player);
    request().withTitle("mini:\u00a74Title").start(player);

    player.acceptConversationInput("1");
    assertThat(results).containsExactly(Optional.of(1));

    player.acceptConversationInput("2");
    assertThat(accepted).containsExactly(1, 2);
    assertThat(results).containsExactly(Optional.of(1), Optional.of(2));
  }

  @Test
  void changingBuilder_doesNotAffectStartedRequest() {
    final TestPlayerMock other = server.addPlayer();
    final ChatInputRequest<Integer> request = request().withExitValue("stop");
    final Terminable first = request.start(player);
    final Terminable second = request.withExitValue("quit").start(other);

    player.acceptConversationInput("stop");
    other.acceptConversationInput("quit");

    assertThat(first.isClosed()).isTrue();
    assertThat(second.isClosed()).isTrue();
    assertThat(accepted).isEmpty();
  }
}
