package dev.demeng.pluginbase;

import static dev.demeng.pluginbase.UpdateChecker.Comparison.DIFFERENT;
import static dev.demeng.pluginbase.UpdateChecker.Comparison.NEWER;
import static dev.demeng.pluginbase.UpdateChecker.Result.ERROR;
import static dev.demeng.pluginbase.UpdateChecker.Result.OUTDATED;
import static dev.demeng.pluginbase.UpdateChecker.Result.UP_TO_DATE;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UpdateCheckerTest {

  @Test
  void newer_comparesNumericVersionsAndPrereleases() {
    assertThat(NEWER.compare("3.9.9", "3.10.0")).isEqualTo(OUTDATED);
    assertThat(NEWER.compare("3.0.0-SNAPSHOT", "3.0.0")).isEqualTo(OUTDATED);
    assertThat(NEWER.compare("3.0.0", "2.7.1")).isEqualTo(UP_TO_DATE);
    assertThat(NEWER.compare("3.0.0", "3.0.0")).isEqualTo(UP_TO_DATE);
  }

  @Test
  void newer_rejectsMissingAndUnparseableVersions() {
    assertThat(NEWER.compare("3.0.0", null)).isEqualTo(ERROR);
    assertThat(NEWER.compare("3.0.0", "Invalid resource")).isEqualTo(ERROR);
    assertThat(NEWER.compare("dev", "3.0.0")).isEqualTo(ERROR);
  }

  @Test
  void different_preservesExactStringComparisonForArbitraryLabels() {
    assertThat(DIFFERENT.compare("3.0.0", "2.7.1")).isEqualTo(OUTDATED);
    assertThat(DIFFERENT.compare("dev", "stable")).isEqualTo(OUTDATED);
    assertThat(DIFFERENT.compare("dev", "dev")).isEqualTo(UP_TO_DATE);
    assertThat(DIFFERENT.compare("dev", null)).isEqualTo(ERROR);
  }
}
