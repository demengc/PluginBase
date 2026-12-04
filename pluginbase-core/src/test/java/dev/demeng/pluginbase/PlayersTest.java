package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PlayersTest {

  private final World world = mock(World.class);

  @BeforeAll
  static void installServer() {
    TestServer.install();
  }

  @Test
  void streamInRange_excludesPlayersOutsideTheSphere() {
    final Location center = new Location(world, 0, 64, 0);
    final Player corner = playerAt(9, 64, 9);
    final Player edge = playerAt(10, 64, 0);
    final Player inside = playerAt(3, 60, -4);
    final List<Entity> boxContents = List.of(corner, edge, inside);
    when(world.getNearbyEntities(center, 10, 10, 10)).thenReturn(boxContents);

    assertThat(Players.streamInRange(center, 10)).containsExactlyInAnyOrder(edge, inside);
  }

  private Player playerAt(final double x, final double y, final double z) {
    final Player player = mock(Player.class);
    when(player.getType()).thenReturn(EntityType.PLAYER);
    when(player.getLocation()).thenReturn(new Location(world, x, y, z));
    return player;
  }
}
