package dev.demeng.pluginbase.menu.layout;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MenuFillersTest {

  @Test
  void parse_resolvesDecorationsWithoutAServerAndLeavesBackgroundAvailable() {
    final MenuFillers fillers =
        MenuFillers.parse(
            yaml(
                """
                background: stone
                border: " minecraft:stone "
                column: {"2, 8": stone}
                row: {"1, 3 - 4": Stone}
                custom:
                  "12 - 13, 16": {material: " black wool "}
                """),
            36,
            Set.of("STONE", "BLACK_WOOL")::contains);

    assertThat(fillers.decorativeSlots()).hasSize(34).doesNotContain(13, 14).contains(0, 35);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 10, 63})
  void parse_rejectsInvalidMenuSizes(final int size) {
    assertThatThrownBy(() -> MenuFillers.parse(yaml(""), size, name -> true))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "row: {'1-2': STONE, '2': STONE}",
        "column: {'1, 1': STONE}",
        "custom: {'1-3': {material: STONE}, '3,5': {material: STONE}}",
        "row: {'4': STONE}",
        "column: {'10': STONE}",
        "custom: {'0': {material: STONE}}",
        "custom: {'28': {material: STONE}}",
        "column: {'1-2147483647': STONE}",
        "row: {'2-1': STONE}",
        "custom: {'1,,2': {material: STONE}}",
        "columns: {'1': STONE}",
        "column: STONE",
        "custom: {'1': STONE}",
        "custom: {'1': {name: Hello}}",
        "custom: {'1': {material: unknown}}",
        "border: [STONE]",
        "background: unknown",
        "row: {'2': unknown}",
        "column: {'2': unknown}"
      })
  void parse_rejectsConflictsInvalidPositionsAndInvalidItems(final String config) {
    final var section = yaml(config);
    assertThatThrownBy(() -> MenuFillers.parse(section, 27, "STONE"::equals))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
