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

package dev.demeng.pluginbase.plugin;

import dev.demeng.pluginbase.BaseSettings;
import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.Schedulers;
import dev.demeng.pluginbase.ServerProperties;
import dev.demeng.pluginbase.Services;
import dev.demeng.pluginbase.command.BaseExceptionHandler;
import dev.demeng.pluginbase.command.BaseFailureHandler;
import dev.demeng.pluginbase.di.DependencyInjection;
import dev.demeng.pluginbase.di.container.DependencyContainer;
import dev.demeng.pluginbase.locale.Translator;
import dev.demeng.pluginbase.menu.MenuManager;
import dev.demeng.pluginbase.promise.PendingPromises;
import dev.demeng.pluginbase.scheduler.BaseExecutors;
import dev.demeng.pluginbase.scheduler.threadlock.PendingServerThreadLocks;
import dev.demeng.pluginbase.terminable.TerminableConsumer;
import dev.demeng.pluginbase.terminable.composite.CompositeTerminable;
import dev.demeng.pluginbase.terminable.module.TerminableModule;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.bukkit.event.Listener;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;
import revxrsal.commands.Lamp;
import revxrsal.commands.bukkit.BukkitLamp;
import revxrsal.commands.bukkit.BukkitLampConfig;
import revxrsal.commands.bukkit.actor.BukkitCommandActor;

/**
 * An extended version of JavaPlugin. It is recommended that you extend this in your main class, but
 * you can also manually set the values in {@link BaseManager} should you wish to use your own
 * loading system.
 */
public abstract class BasePlugin extends JavaPlugin implements TerminableConsumer {

  /** The backing terminable registry for this plugin. */
  private CompositeTerminable terminableRegistry;

  private volatile @Nullable Set<CompletableFuture<?>> pendingFutures =
      ConcurrentHashMap.newKeySet();

  /** The dependency injection container for this plugin. */
  private DependencyContainer dependencyContainer;

  private boolean loadFailed;

  /**
   * Cached result of Paper-server detection; {@code null} until {@link #isPaper()} is first called.
   */
  private static volatile @Nullable Boolean paperCache;

  /**
   * Configures dependencies and calls {@link #load()}. On failure, unregisters this plugin's Bukkit
   * services and closes bound resources without calling {@link #disable()}.
   */
  @Override
  public final void onLoad() {
    this.terminableRegistry = CompositeTerminable.create();
    if (this.pendingFutures == null) {
      this.pendingFutures = ConcurrentHashMap.newKeySet();
    }
    BaseManager.setPlugin(this);
    try {
      BaseExecutors.start();
      this.dependencyContainer = configureDependencies();
      bind(this.dependencyContainer);

      load();
      this.loadFailed = false;
    } catch (final Throwable failure) {
      this.loadFailed = true;
      runShutdownStage(failure, PendingServerThreadLocks::failAll);
      runShutdownStage(failure, () -> getServer().getServicesManager().unregisterAll(this));
      shutdownFramework(failure);
      throw failure;
    }
  }

  @Override
  public final void onEnable() {
    try {
      if (this.loadFailed) {
        throw new IllegalStateException("Cannot enable a plugin that failed to load");
      }

      Schedulers.builder()
          .async()
          .after(10, TimeUnit.SECONDS)
          .every(30, TimeUnit.SECONDS)
          .run(this.terminableRegistry::cleanup)
          .bindWith(this.terminableRegistry);

      BaseManager.setTranslator(Translator.create());

      bindModule(new MenuManager());

      enable();
    } catch (final Throwable failure) {
      // Spigot sets the enabled flag before this callback and leaves it set if we throw.
      if (isEnabled()) {
        runShutdownStage(failure, () -> getServer().getPluginManager().disablePlugin(this));
      }
      throw failure;
    }
  }

  /**
   * Fails any {@link dev.demeng.pluginbase.scheduler.threadlock.ServerThreadLock} that is still
   * waiting for the main thread, runs {@link #disable()}, then tears down the framework. Every
   * teardown stage runs even if {@link #disable()} or an earlier stage throws. The first failure is
   * rethrown once teardown completes, with any later failures attached as suppressed exceptions.
   *
   * <p>If {@link #onLoad()} failed, teardown has already run and this method does nothing.
   */
  @Override
  public final void onDisable() {
    if (this.loadFailed) {
      return;
    }
    PendingServerThreadLocks.failAll();

    Throwable failure = null;
    try {
      disable();
    } catch (final Throwable t) {
      failure = t;
      throw t;
    } finally {
      shutdownFramework(failure);
    }
  }

  private void shutdownFramework(@Nullable final Throwable originalFailure) {
    Throwable failure = originalFailure;
    final var futures = this.pendingFutures;
    this.pendingFutures = null;
    if (futures != null) {
      for (final var future : List.copyOf(futures)) {
        failure = runShutdownStage(failure, () -> future.cancel(false));
      }
    }
    failure = runShutdownStage(failure, () -> this.terminableRegistry.closeAndReportException());
    failure = runShutdownStage(failure, BaseExecutors::shutdown);
    failure = runShutdownStage(failure, BaseExecutors::awaitTermination);
    failure = runShutdownStage(failure, PendingPromises::cancelAll);
    failure = runShutdownStage(failure, ServerProperties::clearCache);
    failure = runShutdownStage(failure, () -> BaseManager.setPlugin(null));

    if (originalFailure != null) {
      return;
    }
    if (failure instanceof RuntimeException e) {
      throw e;
    }
    if (failure instanceof Error e) {
      throw e;
    }
  }

  @SuppressWarnings("ReferenceEquality") // Throwable rejects self-suppression by identity.
  @Nullable
  private static Throwable runShutdownStage(
      @Nullable final Throwable failure, final Runnable stage) {
    try {
      stage.run();
    } catch (final RuntimeException | Error e) {
      if (failure == null) {
        return e;
      }
      if (failure != e) {
        failure.addSuppressed(e);
      }
    }
    return failure;
  }

  /** Executes at early plugin startup. */
  protected void load() {
    // Override if needed, otherwise nothing will be executed.
  }

  /** Executes on plugin enable. */
  protected void enable() {
    // Override if needed, otherwise nothing will be executed.
  }

  /** Executes on plugin disable, even if startup failed partway through {@link #onEnable()}. */
  protected void disable() {
    // Override if needed, otherwise nothing will be executed.
  }

  /**
   * Configures dependencies for this plugin.
   *
   * <p>Override this method to register your dependencies with the DI container. The default
   * implementation registers the plugin instance.
   *
   * <p>You can manually register core services using either concrete types or interfaces. Classes
   * marked with {@code @Component} will be auto-created with dependencies injected.
   *
   * <p>Example with interface-based registration (recommended):
   *
   * <pre>{@code
   * @Override
   * protected DependencyContainer configureDependencies() {
   *   // Create concrete implementations
   *   DatabaseConnection db = new MySQLConnection(this);
   *   CacheService cache = new RedisCacheService();
   *
   *   return DependencyInjection.builder()
   *       .register(this)  // Register plugin by concrete type
   *       .register(DatabaseConnection.class, db)  // Register by interface
   *       .register(CacheService.class, cache)     // Register by interface
   *       .build();
   * }
   *
   * // Then in enable() - classes with @Component are auto-created:
   * @Override
   * protected void enable() {
   *   // Auto-creates PlayerDataManager with interfaces injected
   *   PlayerDataManager manager = getDependency(PlayerDataManager.class);
   * }
   *
   * // Your @Component class can depend on interfaces:
   * @Component
   * public class PlayerDataManager {
   *   private final DatabaseConnection db;  // Interface, not concrete class!
   *   private final CacheService cache;     // Interface, not concrete class!
   *
   *   public PlayerDataManager(DatabaseConnection db, CacheService cache) {
   *     this.db = db;
   *     this.cache = cache;
   *   }
   * }
   * }</pre>
   *
   * @return The configured dependency container
   */
  protected DependencyContainer configureDependencies() {
    return DependencyInjection.builder().register(this).build();
  }

  /**
   * Gets the dependency injection container.
   *
   * @return The dependency container
   */
  public DependencyContainer getDependencyContainer() {
    return this.dependencyContainer;
  }

  /**
   * Gets an instance from the DI container.
   *
   * <p>This is a convenience method that delegates to {@link
   * DependencyContainer#getInstance(Class)}.
   *
   * @param type The class type
   * @param <T> The type parameter
   * @return The instance
   */
  public <T> T getDependency(final Class<T> type) {
    return this.dependencyContainer.getInstance(type);
  }

  @Override
  public <T extends AutoCloseable> T bind(final T terminable) {
    return this.terminableRegistry.bind(terminable);
  }

  /**
   * Cancels a pending future after {@link #disable()} and before bound resources close. Register
   * the stage that queues work on the server thread so cancellation skips that work if it has not
   * started. Running work is not interrupted. Completed futures are removed automatically.
   *
   * @param future the stage to cancel if still pending, immediately if teardown has begun
   * @return the same future
   */
  @SuppressWarnings("ReferenceEquality") // A new set identifies a new plugin lifecycle.
  public <T extends @Nullable Object> CompletableFuture<T> cancelOnDisable(
      final CompletableFuture<T> future) {
    final var futures = this.pendingFutures;
    if (futures != null) {
      var _ = PendingPromises.track(future, futures);
    }
    // Shutdown can take its snapshot concurrently with registration.
    if (futures == null || futures != this.pendingFutures) {
      future.cancel(false);
    }
    return future;
  }

  @Override
  public <T extends TerminableModule> T bindModule(final T module) {
    return this.terminableRegistry.bindModule(module);
  }

  /**
   * Register a listener with the server.
   *
   * <p>{@link dev.demeng.pluginbase.Events} should be used instead of this method in most cases.
   *
   * @param listener the listener to register
   * @param <T> the listener class type
   * @return the listener
   */
  public <T extends Listener> T registerListener(final T listener) {
    Objects.requireNonNull(listener, "listener");
    getServer().getPluginManager().registerEvents(listener, this);
    return listener;
  }

  /**
   * Gets a service provided by the ServiceManager.
   *
   * @param service The service class
   * @param <T> The class type
   * @return The service
   */
  public <T> T getService(final Class<T> service) {
    return Services.load(service);
  }

  /**
   * Provides a service to the ServiceManager, bound to this plugin.
   *
   * @param clazz The service class
   * @param instance The instance
   * @param priority The priority to register the service at
   * @param <T> The service class type
   * @return The instance
   */
  public <T> T provideService(
      final Class<T> clazz, final T instance, final ServicePriority priority) {
    return Services.provide(clazz, instance, this, priority);
  }

  /**
   * Provides a service to the ServiceManager, bound to this plugin at {@link
   * ServicePriority#Normal}.
   *
   * @param clazz The service class
   * @param instance The instance
   * @param <T> The service class type
   * @return The instance
   */
  public <T> T provideService(final Class<T> clazz, final T instance) {
    return provideService(clazz, instance, ServicePriority.Normal);
  }

  /**
   * Checks whether Bukkit has registered a plugin with this name. Check {@code Plugin.isEnabled()}
   * before using it, even in {@code PluginEnableEvent}. Spigot can fire that event after startup
   * fails.
   *
   * @param name The name of the plugin
   * @return True if registered, even if disabled
   */
  public boolean isPluginPresent(final String name) {
    return getServer().getPluginManager().getPlugin(name) != null;
  }

  /**
   * Gets the translator.
   *
   * @return The translator
   */
  public Translator getTranslator() {
    return BaseManager.getTranslator();
  }

  /**
   * Whether the server is running Paper (or a Paper fork like Pufferfish, Purpur, Folia). Returns
   * {@code false} on vanilla Spigot or Bukkit. Cached after the first call. Detection looks for
   * {@code io.papermc.paper.ServerBuildInfo}, a class provided by Paper.
   *
   * <p>This is exposed for downstream plugins that need to gate Adventure-using code (e.g. {@link
   * dev.demeng.pluginbase.text.Text#parseMini(String)}, {@link
   * dev.demeng.pluginbase.text.Text#tellComponent}). PluginBase itself does not consult this flag
   * internally; {@code Text} relies on a {@link LinkageError} boundary instead so that detection
   * cannot drift out of sync with actual class availability.
   *
   * @return true on Paper-derived servers, false otherwise
   */
  public boolean isPaper() {
    Boolean cached = paperCache;
    if (cached == null) {
      cached = detectPaper(Common::checkClass);
      paperCache = cached;
    }
    return cached;
  }

  static boolean detectPaper(final Function<String, @Nullable Class<?>> classLookup) {
    return classLookup.apply("io.papermc.paper.ServerBuildInfo") != null;
  }

  /**
   * Gets the settings the library should use.
   *
   * @return The settings the library should use
   */
  public BaseSettings getBaseSettings() {
    return BaseManager.getBaseSettings();
  }

  /**
   * Sets the settings the library should use. Default will be used if not set.
   *
   * @param baseSettings The new base settings
   */
  public void setBaseSettings(@Nullable final BaseSettings baseSettings) {

    if (baseSettings == null) {
      BaseManager.setBaseSettings(new BaseSettings() {});
      return;
    }

    BaseManager.setBaseSettings(baseSettings);
  }

  /**
   * Creates a new Lamp command handler builder with PluginBase's settings pre-configured.
   *
   * @return A Lamp builder instance
   */
  public Lamp.Builder<BukkitCommandActor> createCommandHandler() {
    return createCommandHandler(BukkitLampConfig.createDefault(this));
  }

  /** Creates a command builder with custom Bukkit settings and PluginBase's error handlers. */
  public Lamp.Builder<BukkitCommandActor> createCommandHandler(
      final BukkitLampConfig<BukkitCommandActor> config) {
    return BukkitLamp.builder(config)
        .exceptionHandler(new BaseExceptionHandler())
        .dispatcherSettings(
            settings -> settings.failureHandler(BaseFailureHandler.baseFailureHandler()));
  }
}
