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

import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.promise.PendingPromises;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jspecify.annotations.Nullable;

/**
 * A UTF-8 YAML file with a stable Bukkit configuration. Loading an existing file never writes to
 * disk unless an upgrade is requested via {@link Builder#version}. Duplicate keys and conflicting
 * paths in the same mapping are rejected.
 *
 * <p>Bukkit configurations are mutable and not thread-safe. Confine access to one thread, including
 * calls through {@link #getConfig()}. Use {@link #reloadAsync(Executor, Executor)} to read on a
 * worker and apply the result on the owning thread.
 */
public class YamlConfig {

  private static final String VERSION_KEY = "config-version";

  private final Path file;
  private final LiveYamlConfiguration config;
  private final char pathSeparator;
  private final @Nullable Defaults defaults;
  private final int target;
  private final Map<Integer, Consumer<YamlMigration>> steps;
  private final List<Consumer<YamlValidation>> validators;

  private String source = "";
  private long revision;

  /** Loads a plugin file, copying its bundled resource if absent. The .yml suffix is optional. */
  public YamlConfig(final String name) throws InvalidConfigurationException, IOException {
    this(builder(name));
    initialize();
  }

  /** Loads an existing file at its exact path without accessing a plugin. */
  public YamlConfig(final Path file) throws InvalidConfigurationException, IOException {
    this(builder(file));
    initialize();
  }

  private YamlConfig(final Builder builder) throws IOException {
    if (builder.target >= 0 && VERSION_KEY.indexOf(builder.pathSeparator) >= 0) {
      throw new IllegalArgumentException("Path separator must not occur in " + VERSION_KEY);
    }
    file = builder.file;
    config = new LiveYamlConfiguration(file, builder.target >= 0, builder.rejectSerializedObjects);
    pathSeparator = builder.pathSeparator;
    config.options().pathSeparator(pathSeparator);
    target = builder.target;
    steps = Map.copyOf(builder.steps);
    validators = List.copyOf(builder.validators);
    for (final int from : steps.keySet()) {
      if (from >= target) {
        throw new IllegalArgumentException("Migration requires a target version above " + from);
      }
    }
    defaults = builder.resolveDefaults();
  }

  /** Configures a plugin file. Resolve the plugin and its resources on the server thread. */
  public static Builder builder(final String name) {
    final String resource = name.endsWith(".yml") ? name : name + ".yml";
    final Path path = Path.of(resource);
    if (name.isBlank()
        || path.isAbsolute()
        || !path.equals(path.normalize())
        || path.startsWith("..")
        || name.contains("\\")) {
      throw new IllegalArgumentException("Expected a relative YAML resource name");
    }
    return new Builder(BaseManager.getPlugin().getDataFolder().toPath().resolve(path), resource);
  }

  /** Configures a standalone YAML file. */
  public static Builder builder(final Path file) {
    return new Builder(file, null);
  }

  /** Resolves the plugin resource on the caller and loads the file on the executor. */
  public static CompletableFuture<YamlConfig> loadAsync(
      final String name, final Executor executor) {
    return builder(name).loadAsync(executor);
  }

  /** Loads an existing standalone file on the executor. */
  public static CompletableFuture<YamlConfig> loadAsync(final Path file, final Executor executor) {
    return builder(file).loadAsync(executor);
  }

  public File getFile() {
    return file.toFile();
  }

  /** Returns the live root. Reacquire nested sections after a successful reload. */
  public FileConfiguration getConfig() {
    return config;
  }

  /** Returns whether the stored version is missing or below the supplied version. */
  public boolean isOutdated(final int currentVersion) {
    return config.getInt(VERSION_KEY, -1) < currentVersion;
  }

  private static <T> CompletableFuture<T> submit(final Executor executor, final Callable<T> task) {
    try {
      final CompletableFuture<T> future =
          CompletableFuture.supplyAsync(
              () -> {
                try {
                  return task.call();
                } catch (final Exception ex) {
                  throw new CompletionException(ex);
                }
              },
              executor);
      return Schedulers.sync().equals(executor) ? PendingPromises.track(future) : future;
    } catch (final RejectedExecutionException ex) {
      return CompletableFuture.failedFuture(ex);
    }
  }

  private YamlConfig initialize() throws IOException, InvalidConfigurationException {
    final boolean create = Files.notExists(file);
    apply(create ? readDefaults() : YamlFiles.read(file), create);
    return this;
  }

  /** Replaces the live contents in place. A failure leaves even unsaved edits intact. */
  public synchronized void reload() throws InvalidConfigurationException, IOException {
    revision++;
    apply(YamlFiles.read(file), false);
  }

  /**
   * Reads, parses and applies the file on the executor. Do not access the live configuration while
   * this runs. Use only with thread-safe callbacks and serialized types.
   */
  public CompletableFuture<Void> reloadAsync(final Executor executor) {
    return reloadAsync(executor, executor);
  }

  /**
   * Reads and decodes on {@code io}, then parses, migrates if necessary and publishes on {@code
   * owner}. A newer save or reload supersedes a pending read. Read failures can complete the future
   * on the I/O thread.
   */
  public synchronized CompletableFuture<Void> reloadAsync(final Executor io, final Executor owner) {
    final long request = ++revision;
    final CompletableFuture<Void> future =
        submit(io, () -> YamlFiles.read(file))
            .thenAcceptAsync(
                text -> {
                  synchronized (this) {
                    if (request != revision) {
                      throw new CompletionException(new IOException(file + ": reload superseded"));
                    }
                    try {
                      apply(text, false);
                    } catch (final IOException | InvalidConfigurationException ex) {
                      throw new CompletionException(ex);
                    }
                  }
                },
                owner);
    return Schedulers.sync().equals(owner) ? PendingPromises.track(future) : future;
  }

  /**
   * Validates and atomically replaces the file. Unsupported atomic moves fail without truncation.
   * If the file has changed on disk, reload it and reapply any edits before saving. External
   * writers can still change the file between the check and replacement.
   */
  public synchronized void save() throws IOException {
    revision++;
    try {
      checkPathSeparator();
      checkComments("header", config.options().getHeader());
      checkComments("footer", config.options().getFooter());
      for (final String key : config.getKeys(true)) {
        checkComments(key, config.getComments(key));
        checkComments(key, config.getInlineComments(key));
      }
      final YamlConfiguration original = config.parse(source);
      final String before = original.saveToString();
      final String after = config.saveToString();
      final String text;
      if (before.equals(after)) {
        validate(original);
        text = source;
      } else {
        text = render(source, before, after, Map.of()).text();
      }
      YamlFiles.save(file, text, source);
      source = text;
    } catch (final YamlValidation.Failure ex) {
      throw new IOException(file + ": " + ex.getMessage(), ex);
    } catch (final InvalidConfigurationException | Problem ex) {
      throw new IOException(
          ex instanceof Problem ? file + ": " + ex.getMessage() : ex.getMessage());
    } catch (final RuntimeException | StackOverflowError ex) {
      throw new IOException(file + ": could not serialize configuration");
    }
  }

  private void checkPathSeparator() {
    if (config.options().pathSeparator() != pathSeparator) {
      throw new Problem("Path separator changed after loading");
    }
  }

  // Bukkit emits raw comment text. An embedded line break can create another YAML setting.
  private static void checkComments(final String path, final List<String> lines) {
    for (final String line : lines) {
      if (line != null
          && line.chars()
              .anyMatch(c -> c == '\n' || c == '\r' || c == 0x85 || c == 0x2028 || c == 0x2029)) {
        throw new Problem(path + ": use a separate comment entry for each line");
      }
    }
  }

  private void apply(final String text, final boolean create)
      throws IOException, InvalidConfigurationException {
    try {
      checkPathSeparator();
      final YamlConfiguration parsed = config.parse(text);
      final int from = version(parsed);
      final Document document;
      if (from < target) {
        document = migrate(text, parsed, from, create);
      } else {
        validate(parsed);
        document = new Document(text, parsed);
      }
      if (create || from < target) {
        YamlFiles.save(file, document.text(), create ? null : text);
      }
      config.replace(document.yaml());
      source = document.text();
    } catch (final YamlValidation.Failure ex) {
      throw new InvalidConfigurationException(file + ": " + ex.getMessage(), ex);
    } catch (final Problem ex) {
      if (ex.getCause() instanceof IOException io) {
        throw io;
      }
      throw new InvalidConfigurationException(file + ": " + ex.getMessage());
    } catch (final RuntimeException | StackOverflowError ex) {
      throw new InvalidConfigurationException(file + ": could not load configuration");
    }
  }

  private Document migrate(
      final String text, final YamlConfiguration parsed, final int from, final boolean create)
      throws IOException, InvalidConfigurationException {
    for (int v = from; v < target; v++) {
      if (!steps.containsKey(v)) {
        throw new Problem(VERSION_KEY + ": missing migration from " + v + " to " + (v + 1));
      }
    }
    if (!create) {
      YamlFiles.backup(file, text);
    }
    final String before = parsed.saveToString();
    final YamlMigration migration =
        new YamlMigration(parsed, this::migrationDefaults, config.rejectSerializedObjects);
    for (int v = from; v < target; v++) {
      try {
        Objects.requireNonNull(steps.get(v)).accept(migration);
      } catch (final Problem ex) {
        throw ex;
      } catch (final RuntimeException ex) {
        throw new Problem(VERSION_KEY + ": migration from " + v + " failed");
      }
      parsed.set(VERSION_KEY, v + 1);
    }
    return render(text, before, parsed.saveToString(), migration.renames());
  }

  private int version(final YamlConfiguration yaml) {
    if (target < 0) {
      return target;
    }
    final Object raw = yaml.get(VERSION_KEY, 0);
    if (!(raw instanceof Integer value) || value < 0) {
      throw new Problem(VERSION_KEY + ": expected a non-negative integer");
    }
    if (value > target) {
      throw new Problem(VERSION_KEY + ": file is newer than supported version " + target);
    }
    return value;
  }

  private void validate(final YamlConfiguration yaml) {
    if (version(yaml) != target) {
      throw new Problem(VERSION_KEY + ": expected version " + target);
    }
    final YamlValidation validation = new YamlValidation(yaml);
    try {
      validators.forEach(validator -> validator.accept(validation));
    } catch (final YamlValidation.Failure ex) {
      throw ex;
    } catch (final RuntimeException ex) {
      throw new Problem("validation callback failed");
    }
  }

  private record Document(String text, YamlConfiguration yaml) {}

  private Document render(
      final String original,
      final String before,
      final String after,
      final Map<String, String> renames)
      throws InvalidConfigurationException {
    final String patched = YamlFormat.render(original, before, after, renames, pathSeparator);
    if (!patched.equals(after)) {
      try {
        final YamlConfiguration candidate = config.parse(patched);
        if (candidate.saveToString().equals(after)) {
          validate(candidate);
          return new Document(patched, candidate);
        }
      } catch (final InvalidConfigurationException ignored) {
        // Complex YAML can require emitting the whole document.
      }
    }
    final YamlConfiguration candidate = config.parse(after);
    validate(candidate);
    return new Document(after, candidate);
  }

  private String readDefaults() throws IOException {
    if (defaults == null) {
      throw new NoSuchFileException(file.toString(), null, "no defaults available");
    }
    return defaults.read();
  }

  private YamlConfiguration migrationDefaults() {
    try {
      return config.parse(readDefaults());
    } catch (final IOException ex) {
      throw new Problem(ex);
    } catch (final InvalidConfigurationException ex) {
      throw new Problem("could not load YAML defaults: " + ex.getMessage());
    }
  }

  @FunctionalInterface
  private interface Defaults {
    String read() throws IOException;
  }

  /** Carries a safe diagnostic or a defaults read failure through migration callbacks. */
  static final class Problem extends RuntimeException {
    Problem(final String message) {
      super(message);
    }

    private Problem(final IOException cause) {
      super(cause);
    }
  }

  /** Collects optional rules. Each load takes a snapshot of the registered callbacks. */
  public static final class Builder {
    private final Path file;
    private final @Nullable String resource;
    private @Nullable Path defaults;
    private int target = -1;
    private char pathSeparator = '.';
    private boolean rejectSerializedObjects;
    private final Map<Integer, Consumer<YamlMigration>> steps = new HashMap<>();
    private final List<Consumer<YamlValidation>> validators = new ArrayList<>();

    private Builder(final Path file, final @Nullable String resource) {
      this.file = file;
      this.resource = resource;
    }

    /**
     * Sets the Bukkit path separator for the file and its defaults before parsing. The default is
     * {@code .}. Choose a different character to keep dots in literal keys. With versioning
     * enabled, the separator must not occur in {@code config-version}. Save and reload reject
     * changes to the live configuration's separator.
     */
    public Builder pathSeparator(final char separator) {
      pathSeparator = separator;
      return this;
    }

    /**
     * Rejects YAML mappings containing Bukkit's {@code ==} key before object deserialization. Use
     * this for plain configurations parsed off the server thread.
     */
    public Builder rejectSerializedObjects() {
      rejectSerializedObjects = true;
      return this;
    }

    /** Supplies a standalone defaults file for first creation and explicit migration imports. */
    public Builder defaults(final Path defaults) {
      if (resource != null) {
        throw new IllegalStateException("Plugin files already use their bundled defaults");
      }
      this.defaults = defaults;
      return this;
    }

    /**
     * Enables upgrades from earlier versions, with a backup before the first step. Unversioned
     * files start at zero. Newer versions and gaps in the required steps fail the load.
     */
    public Builder version(final int target) {
      if (target < 0) {
        throw new IllegalArgumentException("Expected a non-negative target version");
      }
      this.target = target;
      return this;
    }

    /** Registers one step from the supplied version to the next. */
    public Builder migrate(final int from, final Consumer<YamlMigration> step) {
      if (from < 0 || steps.putIfAbsent(from, step) != null) {
        throw new IllegalArgumentException("Invalid or duplicate migration from " + from);
      }
      return this;
    }

    /** Checks the final configuration on load, reload and save. Multiple checks run in order. */
    public Builder validate(final Consumer<YamlValidation> validator) {
      validators.add(validator);
      return this;
    }

    public YamlConfig load() throws IOException, InvalidConfigurationException {
      return new YamlConfig(this).initialize();
    }

    /**
     * Resolves bundled resources on the caller. All file processing, including validators,
     * migrations and Bukkit object deserialization, runs on the executor.
     */
    public CompletableFuture<YamlConfig> loadAsync(final Executor executor) {
      final YamlConfig yaml;
      try {
        yaml = new YamlConfig(this);
      } catch (final IOException ex) {
        return CompletableFuture.failedFuture(ex);
      }
      return submit(executor, yaml::initialize);
    }

    private @Nullable Defaults resolveDefaults() throws IOException {
      final Path path = defaults;
      if (path != null) {
        return () -> YamlFiles.read(path);
      }
      if (resource == null || (steps.isEmpty() && Files.exists(file))) {
        return null;
      }
      try (InputStream stream = BaseManager.getPlugin().getResource(resource)) {
        if (stream == null) {
          return null;
        }
        final byte[] bytes = stream.readAllBytes();
        final Path destination = file;
        return () -> YamlFiles.decode(destination, bytes);
      }
    }
  }
}
