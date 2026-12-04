package dev.demeng.pluginbase;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SoundsTest {

  @BeforeAll
  static void setUpServer() {
    TestServer.install();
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
    return (Sound) TestServer.entry(Sound.class, NamespacedKey.minecraft(key));
  }
}
