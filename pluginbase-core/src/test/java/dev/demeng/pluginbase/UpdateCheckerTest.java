package dev.demeng.pluginbase;

import static dev.demeng.pluginbase.UpdateChecker.Result.ERROR;
import static dev.demeng.pluginbase.UpdateChecker.Result.OUTDATED;
import static dev.demeng.pluginbase.UpdateChecker.Result.UP_TO_DATE;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UpdateCheckerTest {

  @Test
  void compare_comparesNumericVersionsAndPrereleases() {
    assertThat(UpdateChecker.compare("3.9.9", "3.10.0")).isEqualTo(OUTDATED);
    assertThat(UpdateChecker.compare("3.0.0-SNAPSHOT", "3.0.0")).isEqualTo(OUTDATED);
    assertThat(UpdateChecker.compare("3.0.0", "2.7.1")).isEqualTo(UP_TO_DATE);
    assertThat(UpdateChecker.compare("3.0.0", "3.0.0")).isEqualTo(UP_TO_DATE);
  }

  @Test
  void compare_rejectsMissingAndUnparseableVersions() {
    assertThat(UpdateChecker.compare(null, "3.0.0")).isEqualTo(ERROR);
    assertThat(UpdateChecker.compare("3.0.0", "")).isEqualTo(ERROR);
    assertThat(UpdateChecker.compare("3.0.0", null)).isEqualTo(ERROR);
    assertThat(UpdateChecker.compare("3.0.0", "Invalid resource")).isEqualTo(ERROR);
    assertThat(UpdateChecker.compare("dev", "3.0.0")).isEqualTo(ERROR);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "503 Service Unavailable",
        "1.44.0\nplease wait",
        "1.\t2",
        "v1.2\u00a0rc1",
        "1.2\u0000rc1"
      })
  void compare_rejectsWhitespaceAndControlCharactersInEitherVersion(final String invalid) {
    assertThat(UpdateChecker.compare("1.43.0", invalid)).isEqualTo(ERROR);
    assertThat(UpdateChecker.compare(invalid, "1.44.0")).isEqualTo(ERROR);
  }

  @Test
  void compare_ignoresOneLeadingVOnEitherVersion() {
    assertThat(UpdateChecker.compare("v3.0.0", "3.0.0")).isEqualTo(UP_TO_DATE);
    assertThat(UpdateChecker.compare("3.0.0", "v3.1.0")).isEqualTo(OUTDATED);
    assertThat(UpdateChecker.compare("v3.0.0", "v2.0.0")).isEqualTo(UP_TO_DATE);
    assertThat(UpdateChecker.compare("v", "3.0.0")).isEqualTo(ERROR);
    assertThat(UpdateChecker.compare("3.0.0", "vv3.1.0")).isEqualTo(ERROR);
  }
}
