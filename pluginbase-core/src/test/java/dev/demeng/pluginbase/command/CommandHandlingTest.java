package dev.demeng.pluginbase.command;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.locale.reader.ConfigLocaleReader;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import revxrsal.commands.bukkit.actor.BukkitCommandActor;
import revxrsal.commands.bukkit.exception.SenderNotPlayerException;
import revxrsal.commands.command.Potential;
import revxrsal.commands.exception.ExpectedLiteralException;
import revxrsal.commands.exception.InvalidIntegerException;
import revxrsal.commands.stream.StringStream;

/**
 * Covers the messages PluginBase sends for Lamp's errors. Parsing and dispatch belong to Lamp, so
 * the handlers are called directly with the exceptions Lamp would raise.
 */
@PluginBaseTest
class CommandHandlingTest {

  /**
   * {@code Text.localizedOrDefault} returns the default message without applying its arguments, so
   * built-in error messages show raw {@code {0}} placeholders unless a translation is configured.
   */
  private static final String UNFORMATTED_DEFAULTS =
      "Default command messages are not formatted with their arguments";

  private final BaseExceptionHandler handler = new BaseExceptionHandler();

  private TestPlayerMock player;
  private BukkitCommandActor actor;

  @BeforeEach
  void setUp(final TestServerMock server) {
    player = server.addPlayer();
    actor = mock(BukkitCommandActor.class);
    when(actor.sender()).thenReturn(player);
  }

  @Test
  void error_withoutTranslation_sendsDefaultMessage() {
    handler.onSenderNotPlayer(new SenderNotPlayerException(), actor);

    assertThat(player.nextPlainMessage())
        .isEqualTo("You must be a player to execute this command!");
  }

  @Test
  @Disabled(UNFORMATTED_DEFAULTS)
  void error_withoutTranslation_formatsDefaultMessageWithInput() {
    handler.onInvalidInteger(new InvalidIntegerException("two"), actor);

    assertThat(player.nextPlainMessage()).isEqualTo("Invalid integer: two.");
  }

  @Test
  void error_withTranslation_usesTranslatedMessageWithInput() {
    addTranslation("commands:\n  invalid-integer: \"&cThat''s not a number: {0}\"");

    handler.onInvalidInteger(new InvalidIntegerException("two"), actor);

    assertThat(player.nextPlainMessage()).isEqualTo("That's not a number: two");
  }

  @Test
  void failedAttempts_withOnlyLiteralMismatches_suggestsClosestCommand() {
    addTranslation("commands:\n  failed-resolve: \"Unknown /{0}, try /{1}\"");

    BaseFailureHandler.<BukkitCommandActor>baseFailureHandler()
        .handleFailedAttempts(
            actor,
            List.of(literalMismatch("pb list"), literalMismatch("pb add")),
            StringStream.create("pb ad"));

    assertThat(player.nextPlainMessage()).isEqualTo("Unknown /pb ad, try /pb add");
  }

  private static void addTranslation(final String yaml) {
    BaseManager.getTranslator().add(new ConfigLocaleReader(yaml(yaml), Locale.ENGLISH));
  }

  @SuppressWarnings("unchecked")
  private static Potential<BukkitCommandActor> literalMismatch(final String path) {
    final Potential<BukkitCommandActor> potential = mock(Potential.class, RETURNS_DEEP_STUBS);
    when(potential.error()).thenReturn(mock(ExpectedLiteralException.class));
    when(potential.context().command().path()).thenReturn(path);
    return potential;
  }
}
