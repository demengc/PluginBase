package dev.demeng.pluginbase.terminable.composite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.terminable.Terminable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class CompositeTerminableTest {

  static Stream<Arguments> factories() {
    return Stream.of(
        Arguments.of("strong", (Supplier<CompositeTerminable>) CompositeTerminable::create),
        Arguments.of("weak", (Supplier<CompositeTerminable>) CompositeTerminable::createWeak));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("factories")
  void bindAfterClose_survivesParentCleanupAndClosesWithParent(
      String name, Supplier<CompositeTerminable> factory) throws Exception {
    CompositeTerminable parent = CompositeTerminable.create();
    CompositeTerminable child = parent.bind(factory.get());
    child.close();

    AtomicBoolean closed = new AtomicBoolean();
    Terminable resource = () -> closed.set(true);
    child.bind(resource);
    assertThat(child.isClosed()).isFalse();

    parent.cleanup();
    parent.close();

    assertThat(closed).isTrue();
    assertThat(child.isClosed()).isTrue();
  }

  @Test
  void close_stackTraceShowsEveryFailure() {
    CompositeTerminable composite = CompositeTerminable.create();
    composite.bind(() -> {
      throw new IllegalStateException("first");
    });
    composite.bind(() -> {
      throw new IllegalArgumentException("second");
    });

    assertThatThrownBy(composite::close)
        .isInstanceOf(CompositeClosingException.class)
        .hasStackTraceContaining("Suppressed: java.lang.IllegalStateException: first")
        .hasStackTraceContaining("Suppressed: java.lang.IllegalArgumentException: second");
  }
}
