package dev.demeng.pluginbase;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Server;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.MenuType;

/**
 * A mocked Bukkit {@link Server} shared by every test in the JVM.
 *
 * <p>{@link Bukkit#setServer(Server)} accepts a server only once, and registry-backed classes such
 * as {@link Registry}, {@code Sound} and {@link InventoryType} capture registry entries in their
 * static initializers. Tests that need either must go through {@link #install()} so that those
 * classes are initialized once, against registries that satisfy all of them.
 */
public final class TestServer {

  private static final Map<NamespacedKey, Keyed> REGISTRY_ENTRIES = new ConcurrentHashMap<>();

  private TestServer() {}

  /**
   * Installs the shared server if no server is set yet, then initializes the registry-backed
   * classes the tests rely on. Safe to call from every test class.
   */
  public static synchronized void install() {
    // XSeries otherwise parses the version of the (mocked) server during class initialization.
    System.setProperty("xseries.xreflection.disable.minecraft", "true");

    if (Bukkit.getServer() == null) {
      final Server server = mock(Server.class);
      when(server.getLogger()).thenReturn(Logger.getLogger(TestServer.class.getName()));
      when(server.getRegistry(any())).thenAnswer(inv -> registryOf(inv.getArgument(0)));
      Bukkit.setServer(server);
    }

    // Initialize while the real server is visible, before any test installs a static Bukkit mock.
    InventoryType.values();
  }

  /**
   * Returns the registry entry for the key, creating a keyed mock on first lookup.
   *
   * @param type the registry's element type
   * @param key the entry's key
   * @return the same instance on every call with the same key
   */
  public static Keyed entry(final Class<? extends Keyed> type, final NamespacedKey key) {
    final Keyed existing = REGISTRY_ENTRIES.get(key);

    if (existing != null) {
      return existing;
    }

    // Mocking a registry-backed type such as Sound initializes it, which re-enters this method.
    // MenuType constants are cast to MenuType.Typed when MenuType is initialized.
    final Class<? extends Keyed> mockType = type == MenuType.class ? MenuType.Typed.class : type;
    final Keyed keyed = mock(mockType);
    when(keyed.getKey()).thenReturn(key);
    final Keyed previous = REGISTRY_ENTRIES.putIfAbsent(key, keyed);
    return previous == null ? keyed : previous;
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static Registry<?> registryOf(final Class<? extends Keyed> type) {
    final Registry registry = mock(Registry.class);
    when(registry.get(any())).thenAnswer(inv -> entry(type, inv.getArgument(0)));
    when(registry.getOrThrow(any())).thenAnswer(inv -> entry(type, inv.getArgument(0)));
    when(registry.iterator())
        .thenAnswer(inv -> REGISTRY_ENTRIES.values().stream().filter(type::isInstance).iterator());
    return registry;
  }
}
