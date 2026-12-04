package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class PlayersTest {

  @Test
  void streamInRange_returnsOnlyPlayersInsideTheSphere(final TestServerMock server) {
    final World world = server.addSimpleWorld("arena");
    playerAt(server, "Corner", new Location(world, 9, 64, 9));
    playerAt(server, "Edge", new Location(world, 6, 64, 8));
    playerAt(server, "Inside", new Location(world, 3, 60, -4));
    playerAt(server, "Far", new Location(world, 50, 64, 0));
    world.spawnEntity(new Location(world, 1, 64, 0), EntityType.ZOMBIE);

    assertThat(Players.streamInRange(new Location(world, 0, 64, 0), 10).map(Player::getName))
        .containsExactlyInAnyOrder("Edge", "Inside");
  }

  private static void playerAt(
      final TestServerMock server, final String name, final Location location) {
    server.addPlayer(name).setLocation(location);
  }
}
