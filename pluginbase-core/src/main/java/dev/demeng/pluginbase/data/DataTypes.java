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

package dev.demeng.pluginbase.data;

import dev.demeng.pluginbase.gson.GsonProvider;
import java.util.UUID;
import java.util.function.Function;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.persistence.PersistentDataAdapterContext;
import org.bukkit.persistence.PersistentDataType;

/**
 * Data types for values that {@link PersistentDataType} has no constant for. To store a list, wrap
 * any data type with {@code PersistentDataType.LIST.listTypeFrom(type)}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DataTypes {

  /** Stores a {@link java.util.UUID} as its most and least significant bits. */
  public static final PersistentDataType<long[], UUID> UUID =
      new ConvertingType<>(
          long[].class,
          UUID.class,
          uuid -> new long[] {uuid.getMostSignificantBits(), uuid.getLeastSignificantBits()},
          bits -> {
            if (bits.length != 2) {
              throw new IllegalArgumentException("Stored value is not a UUID");
            }
            return new UUID(bits[0], bits[1]);
          });

  /**
   * Stores an enum constant as its name. Reading a name that is not a constant of the enum throws
   * an {@link IllegalArgumentException}.
   *
   * @param <E> The enum type
   * @param type The enum type
   * @return The data type
   */
  public static <E extends Enum<E>> PersistentDataType<String, E> enumOf(final Class<E> type) {
    return new ConvertingType<>(String.class, type, Enum::name, name -> Enum.valueOf(type, name));
  }

  /**
   * Stores an object as JSON, converted by {@link GsonProvider#standard()}. Reading JSON that Gson
   * cannot convert, or that the type itself rejects, throws an {@link IllegalArgumentException}.
   *
   * @param <T> The object type
   * @param type The object type, which cannot have type parameters
   * @return The data type
   */
  public static <T> PersistentDataType<String, T> json(final Class<T> type) {
    return new ConvertingType<>(
        String.class,
        type,
        value -> GsonProvider.standard().toJson(value, type),
        json -> {
          final T value;
          try {
            value = GsonProvider.standard().fromJson(json, type);
          } catch (final RuntimeException ex) {
            // Gson wraps an exception from a record's constructor in a plain RuntimeException.
            throw new IllegalArgumentException(
                "Stored JSON is not a valid " + type.getSimpleName(), ex);
          }
          if (value == null) {
            throw new IllegalArgumentException("Stored JSON is empty");
          }
          return value;
        });
  }

  private record ConvertingType<P, C>(
      Class<P> primitiveType,
      Class<C> complexType,
      Function<C, P> toPrimitive,
      Function<P, C> fromPrimitive)
      implements PersistentDataType<P, C> {

    @Override
    public Class<P> getPrimitiveType() {
      return primitiveType;
    }

    @Override
    public Class<C> getComplexType() {
      return complexType;
    }

    @Override
    public P toPrimitive(final C complex, final PersistentDataAdapterContext context) {
      return toPrimitive.apply(complex);
    }

    @Override
    public C fromPrimitive(final P primitive, final PersistentDataAdapterContext context) {
      return fromPrimitive.apply(primitive);
    }
  }
}
