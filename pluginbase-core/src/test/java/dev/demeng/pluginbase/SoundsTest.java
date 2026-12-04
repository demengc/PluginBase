package dev.demeng.pluginbase;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Server;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SoundsTest {

  private static final Map<NamespacedKey, Keyed> REGISTRY_ENTRIES = new ConcurrentHashMap<>();

  @BeforeAll
  static void setUpServer() {
    // XSeries otherwise parses the version of the (mocked) server during class initialization.
    System.setProperty("xseries.xreflection.disable.minecraft", "true");

    if (Bukkit.getServer() != null) {
      return;
    }

    final Server server = mock(Server.class);
    when(server.getLogger()).thenReturn(Logger.getLogger(SoundsTest.class.getName()));
    when(server.getRegistry(any())).thenAnswer(inv -> registryOf(inv.getArgument(0)));
    Bukkit.setServer(server);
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

  private static Keyed entry(final Class<? extends Keyed> type, final NamespacedKey key) {
    final Keyed existing = REGISTRY_ENTRIES.get(key);

    if (existing != null) {
      return existing;
    }

    // Mocking a registry-backed type such as Sound initializes it, which re-enters this method.
    final Keyed keyed = mock(type);
    when(keyed.getKey()).thenReturn(key);
    final Keyed previous = REGISTRY_ENTRIES.putIfAbsent(key, keyed);
    return previous == null ? keyed : previous;
  }

  @ParameterizedTest
  @CsvSource({
    "NOTE_PLING, block.note_block.pling",
    "BLOCK_NOTE_BLOCK_PLING, block.note_block.pling",
    "LEVEL_UP, entity.player.levelup",
    "entity_player_levelup, entity.player.levelup",
  })
  void playToPlayer_resolvesLegacyAndModernNames(final String name, final String key) {
    final Player player = mock(Player.class);
    final Location loc = mock(Location.class);
    when(player.getLocation()).thenReturn(loc);

    Sounds.playToPlayer(player, name, 0.5f, 2f);

    verify(player).playSound(loc, sound(key), 0.5f, 2f);
  }

  @ParameterizedTest
  @CsvSource({
    "ORB_PICKUP, entity.experience_orb.pickup",
    "ENTITY_EXPERIENCE_ORB_PICKUP, entity.experience_orb.pickup",
  })
  void playToLocation_resolvesLegacyAndModernNames(final String name, final String key) {
    final World world = mock(World.class);
    final Location loc = mock(Location.class);
    when(loc.getWorld()).thenReturn(world);

    Sounds.playToLocation(loc, name, 1f, 1f);

    verify(world).playSound(loc, sound(key), 1f, 1f);
  }

  private static Sound sound(final String key) {
    return (Sound) entry(Sound.class, NamespacedKey.minecraft(key));
  }
}
