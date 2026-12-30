package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.configuration.InvalidConfigurationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class YamlValidationTest {

  @TempDir Path directory;

  @Test
  void checks_collectFailuresWithoutDisclosingValuesOrStoppingLaterReads() throws Exception {
    final Path file =
        Files.writeString(
            directory.resolve("settings.yml"),
            "limit: 0\nports: [80, private-token]\nenabled: true\n");
    final var checks = new YamlValidation(new YamlConfig(file).getConfig());
    final var failures = new ArrayList<YamlValidation.Failure>();
    for (final Runnable check :
        List.<Runnable>of(
            () -> checks.requireInt("limit", 1, 5),
            () -> checks.requireList("ports", Integer.class),
            () -> checks.require("enabled", Boolean.class))) {
      try {
        check.run();
      } catch (final YamlValidation.Failure failure) {
        failures.add(failure);
      }
    }

    assertThat(failures)
        .extracting(YamlValidation.Failure::path)
        .containsExactly("limit", "ports[1]");
    assertThat(failures)
        .allSatisfy(failure -> assertThat(failure).hasMessageNotContaining("private-token"));
  }

  @Test
  void load_hidesUnexpectedValidatorErrorsEvenIfTheMessageResemblesARequirement() throws Exception {
    final Path file = Files.writeString(directory.resolve("settings.yml"), "limit: 1\n");
    final var builder =
        YamlConfig.builder(file)
            .validate(yaml -> {
              throw new IllegalArgumentException("limit: private-token");
            });

    assertThatThrownBy(builder::load)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContaining("validation callback failed")
        .hasMessageNotContaining("private-token")
        .hasNoCause();
  }

  @Test
  void load_returnsTypedValuesIncludingRangeEndpoints() throws Exception {
    final Path file = directory.resolve("settings.yml");
    Files.writeString(file, "enabled: true\nlimit: 1\nrate: 2.5\nmode: fast\nports: [80, 443]\n");

    YamlConfig.builder(file)
        .validate(yaml -> {
          assertThat(yaml.require("enabled", Boolean.class)).isTrue();
          assertThat(yaml.requireInt("limit", 1, 5)).isEqualTo(1);
          assertThat(yaml.requireNumber("rate", 0, 2.5)).isEqualTo(2.5);
          assertThat(yaml.requireOneOf("mode", "fast", "slow")).isEqualTo("fast");
          assertThat(yaml.requireList("ports", Integer.class)).containsExactly(80, 443);
        })
        .load();
  }

  @ParameterizedTest
  @ValueSource(strings = {"null", "'3'", "3.0", "4294967299", "0", "6"})
  void load_requiresAnIntegerInRange(final String value) throws Exception {
    final Path file = directory.resolve("settings.yml");
    Files.writeString(file, "server:\n  limit: " + value + "\n");

    assertThatThrownBy(() ->
            YamlConfig.builder(file).validate(yaml -> yaml.requireInt("server.limit", 1, 5)).load())
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContainingAll("settings.yml", "server.limit")
        .message()
        .containsIgnoringCase("integer");
  }

  @ParameterizedTest
  @ValueSource(strings = {".NaN", ".inf", "-.inf", "'0.5'", "1.1"})
  void load_requiresAFiniteNumberInRange(final String value) throws Exception {
    final Path file = directory.resolve("settings.yml");
    Files.writeString(file, "rate: " + value + "\n");

    assertThatThrownBy(() ->
            YamlConfig.builder(file).validate(yaml -> yaml.requireNumber("rate", 0, 1)).load())
        .isInstanceOf(InvalidConfigurationException.class)
        .hasMessageContaining("rate");
  }

  @Test
  void reload_keepsLiveValuesAndOmitsInvalidChoiceFromDiagnostics() throws Exception {
    final Path file = directory.resolve("settings.yml");
    Files.writeString(file, "mode: fast\n");
    final YamlConfig config =
        YamlConfig.builder(file).validate(yaml -> yaml.requireOneOf("mode", "fast", "slow")).load();
    Files.writeString(file, "mode: private-token\n");

    assertThatThrownBy(config::reload)
        .isInstanceOf(InvalidConfigurationException.class)
        .hasCauseInstanceOf(YamlValidation.Failure.class)
        .hasMessageContainingAll("settings.yml", "mode", "one of")
        .hasMessageNotContaining("private-token");
    assertThat(config.getConfig().getString("mode")).isEqualTo("fast");
  }

  @Test
  void save_reportsInvalidListIndexAndPreservesFile() throws Exception {
    final Path file = directory.resolve("settings.yml");
    final String original = "ports: [80, 443]\n";
    Files.writeString(file, original);
    final YamlConfig config =
        YamlConfig.builder(file).validate(yaml -> yaml.requireList("ports", Integer.class)).load();
    config.getConfig().set("ports", List.of(80, "private-token"));

    assertThatThrownBy(config::save)
        .isInstanceOf(IOException.class)
        .hasCauseInstanceOf(YamlValidation.Failure.class)
        .hasMessageContainingAll("settings.yml", "ports[1]", "Integer")
        .hasMessageNotContaining("private-token");
    assertThat(Files.readString(file)).isEqualTo(original);
  }
}
