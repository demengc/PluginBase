package dev.demeng.pluginbase.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StringSimilarityTest {

  @ParameterizedTest
  @CsvSource({
    "hello, hello, 0",
    "'', abc, 3",
    "cat, car, 1",
    "cat, cats, 1",
    "cats, cat, 1",
    "abc, xyz, 3",
    "Hello, hello, 0",
    "kitten, sitting, 3",
  })
  void levenshteinDistance_countsCaseInsensitiveEdits(
      final String a, final String b, final int expected) {
    assertThat(StringSimilarity.levenshteinDistance(a, b)).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({"test, test, 1.0", "'', '', 1.0", "abc, xyz, 0.0", "abcd, abcf, 0.75"})
  void similarity_isOneMinusDistanceOverLongestLength(
      final String a, final String b, final double expected) {
    assertThat(StringSimilarity.similarity(a, b)).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({"0.75, true", "0.76, false"})
  void isSimilar_includesThreshold(final double threshold, final boolean expected) {
    assertThat(StringSimilarity.isSimilar("abcd", "abcf", threshold)).isEqualTo(expected);
  }
}
