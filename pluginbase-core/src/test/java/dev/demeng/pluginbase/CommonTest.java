package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CommonTest {

  @Test
  void forEachInt_expandsListsOfNumbersAndRanges() {
    final List<Integer> result = new ArrayList<>();

    Common.forEachInt("1,3-5,9", result::add);

    assertThat(result).containsExactly(1, 3, 4, 5, 9);
  }

  @Test
  void forEachInt_stopsAtIntegerMaxValue() {
    final List<Integer> result = new ArrayList<>();

    Common.forEachInt((Integer.MAX_VALUE - 1) + "-" + Integer.MAX_VALUE, result::add);

    assertThat(result).containsExactly(Integer.MAX_VALUE - 1, Integer.MAX_VALUE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1,2,", "1,,2", "1-5-", "1-2-3", ""})
  void forEachInt_rejectsEmptyOrExtraParts(final String str) {
    assertThatThrownBy(() -> Common.forEachInt(str, i -> {}))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
