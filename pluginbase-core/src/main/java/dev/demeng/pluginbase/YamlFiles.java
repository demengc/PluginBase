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

package dev.demeng.pluginbase;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import com.google.common.util.concurrent.Striped;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.concurrent.locks.Lock;
import org.jspecify.annotations.Nullable;

final class YamlFiles {

  // Bound lock storage independently of how many file paths plugins open over their lifetimes.
  private static final Striped<Lock> WRITERS = Striped.lock(32);

  private YamlFiles() {}

  static String read(final Path file) throws IOException {
    try {
      return Files.readString(file);
    } catch (final CharacterCodingException ex) {
      throw new IOException(file + ": invalid UTF-8");
    }
  }

  static String decode(final Path file, final byte[] bytes) throws IOException {
    try {
      return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    } catch (final CharacterCodingException ex) {
      throw new IOException(file + ": invalid UTF-8 in bundled defaults");
    }
  }

  static void backup(final Path file, final String original) throws IOException {
    final Path backup =
        Files.createTempFile(file.toAbsolutePath().getParent(), file.getFileName() + ".", ".bak");
    try {
      write(backup, original);
    } catch (final IOException ex) {
      Files.deleteIfExists(backup);
      throw ex;
    }
  }

  static void save(final Path file, final String text, final @Nullable String original)
      throws IOException {
    if (text.equals(original)) {
      checkUnchanged(file, text);
      return;
    }
    final Path parent = file.toAbsolutePath().getParent();
    if (parent == null || file.getFileName() == null) {
      throw new IOException(file + ": expected a file path");
    }
    Files.createDirectories(parent);
    final Path temp = Files.createTempFile(parent, ".yaml-", ".tmp");
    try {
      write(temp, text);
      // File names can differ only in case, and replacing a file changes its own identity.
      final Object directory = Files.readAttributes(parent, BasicFileAttributes.class).fileKey();
      final Lock lock = WRITERS.get(directory != null ? directory : parent.toRealPath());
      lock.lock();
      try {
        if (original == null) {
          // ATOMIC_MOVE can overwrite an existing target even without REPLACE_EXISTING.
          Files.move(temp, file);
        } else {
          if (Files.isSymbolicLink(file)) {
            throw new IOException(file + ": refusing to replace a symbolic link");
          }
          checkUnchanged(file, original);
          if (Files.getFileAttributeView(file, PosixFileAttributeView.class) != null) {
            Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(file));
          }
          Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING);
        }
      } finally {
        lock.unlock();
      }
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  private static void checkUnchanged(final Path file, final String original) throws IOException {
    if (!original.equals(read(file))) {
      throw new IOException(file + ": file changed on disk, reload before saving");
    }
  }

  private static void write(final Path target, final String text) throws IOException {
    final ByteBuffer bytes =
        StandardCharsets.UTF_8.newEncoder().encode(java.nio.CharBuffer.wrap(text));
    try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE)) {
      while (bytes.hasRemaining()) {
        channel.write(bytes);
      }
      channel.force(true);
    }
  }
}
