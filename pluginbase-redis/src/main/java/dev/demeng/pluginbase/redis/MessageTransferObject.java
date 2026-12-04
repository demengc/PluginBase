/*
 * MIT License
 *
 * Copyright (c) 2022 Jiří Apjár
 * Copyright (c) 2022 Filip Zeman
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

package dev.demeng.pluginbase.redis;

import com.google.gson.Gson;
import dev.demeng.pluginbase.gson.GsonProvider;
import java.util.Optional;
import lombok.Data;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * The object that wraps an object to be sent across the network, serializable using {@link Gson}.
 */
@Data(staticConstructor = "of")
public class MessageTransferObject {

  // @NonNull is redundant under @NullMarked but makes Lombok generate runtime null checks.
  @NonNull private final String serverId;
  @NonNull private final String message;
  private final long timestamp;

  /**
   * Serializes the given object to JSON and wraps it in a {@link MessageTransferObject}. Exceptions
   * thrown while serializing propagate to the caller.
   *
   * @param serverId Identifier of the sending server
   * @param obj Object that should be wrapped
   * @param timestamp Timestamp of the message
   * @return The serialized object wrapped into a {@link MessageTransferObject}
   */
  public static MessageTransferObject of(
      final String serverId, final Object obj, final long timestamp) {
    return new MessageTransferObject(serverId, GsonProvider.standard().toJson(obj), timestamp);
  }

  /**
   * Converts current data to JSON.
   *
   * @return Object serialized to JSON String
   */
  @Nullable
  public String toJson() {
    try {
      return GsonProvider.standard().toJson(this);
    } catch (final Exception ex) {
      return null;
    }
  }

  /**
   * Obtains {@link MessageTransferObject} from the provided JSON String.
   *
   * @param json Serialized {@link MessageTransferObject} in JSON String
   * @return Deserialized {@link MessageTransferObject}, or empty if the JSON is invalid or is
   *     missing the server ID or message
   */
  public static Optional<MessageTransferObject> fromJson(final String json) {
    try {
      return Optional.ofNullable(
              GsonProvider.standard().fromJson(json, MessageTransferObject.class))
          .filter(mto -> mto.serverId != null && mto.message != null);
    } catch (final Exception ex) {
      return Optional.empty();
    }
  }

  /**
   * Parses the message string to provided object type.
   *
   * @param objectType Class of the object
   * @param <T> Type of the object
   * @return Parsed object or null if object cannot be parsed
   */
  public <T> Optional<T> parseMessageObject(final Class<T> objectType) {
    try {
      return Optional.ofNullable(GsonProvider.standard().fromJson(this.message, objectType));
    } catch (final Exception ex) {
      return Optional.empty();
    }
  }
}
