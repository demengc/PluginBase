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

package dev.demeng.pluginbase.item;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;

/** A decoded Minecraft skin that can be reused for multiple player heads. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class SkullTexture {

  private final URI skin;

  /** Decodes and validates a Base64 texture without accessing the server. */
  public static SkullTexture parse(final String texture) {
    try {
      return new SkullTexture(decodeSkin(texture));
    } catch (final JsonParseException | IllegalArgumentException ex) {
      throw new IllegalArgumentException("Invalid skull texture", ex);
    }
  }

  /** Applies a fresh profile to the player head on the server thread. */
  public void apply(final SkullMeta meta) {
    try {
      final UUID id = UUID.nameUUIDFromBytes(skin.toString().getBytes(StandardCharsets.UTF_8));
      final PlayerProfile profile = Bukkit.createPlayerProfile(id);
      final PlayerTextures textures = profile.getTextures();
      textures.setSkin(skin.toURL());
      profile.setTextures(textures);
      meta.setOwnerProfile(profile);
    } catch (final IllegalArgumentException | MalformedURLException ex) {
      throw new IllegalArgumentException("Invalid skull texture", ex);
    }
  }

  private static URI decodeSkin(final String texture) {
    final String json = new String(Base64.getDecoder().decode(texture), StandardCharsets.UTF_8);
    if (!(JsonParser.parseString(json) instanceof JsonObject root)
        || !(root.get("textures") instanceof JsonObject textures)
        || !(textures.get("SKIN") instanceof JsonObject skin)
        || !(skin.get("url") instanceof JsonPrimitive url)
        || !url.isString()) {
      throw new IllegalArgumentException("Missing skin URL in skull texture");
    }
    final URI uri = URI.create(url.getAsString());
    if (!"textures.minecraft.net".equalsIgnoreCase(uri.getHost())
        || uri.getRawUserInfo() != null
        || uri.getPort() != -1
        || !uri.getRawPath().matches("/texture/[a-fA-F0-9]+")
        || !("https".equalsIgnoreCase(uri.getScheme())
            || "http".equalsIgnoreCase(uri.getScheme()))) {
      throw new IllegalArgumentException("Invalid Minecraft skin URL");
    }
    return uri;
  }
}
