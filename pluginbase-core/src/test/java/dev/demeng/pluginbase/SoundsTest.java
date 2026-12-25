package dev.demeng.pluginbase;

import static org.assertj.core.api.Assertions.assertThat;

import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestServerMock;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.sound.AudioExperience;
import org.mockbukkit.mockbukkit.world.WorldMock;

@PluginBaseTest
class SoundsTest {

  @ParameterizedTest
  @CsvSource({
    "BLOCK_NOTE_BLOCK_PLING, block.note_block.pling",
    "block.note_block.pling, block.note_block.pling",
    "minecraft:block.note_block.pling, block.note_block.pling",
    "entity_player_levelup, entity.player.levelup",
  })
  void playToPlayer_resolvesConstantNamesAndRegistryKeys(
      final String name, final String key, final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer();

    Sounds.playToPlayer(player, name, 0.5f, 2f);

    assertThat(player.getHeardSounds())
        .singleElement()
        .satisfies(sound -> {
          assertThat(sound.getSound()).isEqualTo(key);
          assertThat(sound.getVolume()).isEqualTo(0.5f);
          assertThat(sound.getPitch()).isEqualTo(2f);
          assertThat(sound.getLocation()).isEqualTo(player.getLocation());
        });
  }

  @Test
  void playToPlayer_customPrefix_playsRawSoundKey(final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer();

    Sounds.playToPlayer(player, "custom:MyPack.Boom", 1f, 1f);

    assertThat(player.getHeardSounds())
        .extracting(AudioExperience::getSound)
        .containsExactly("mypack.boom");
  }

  @Test
  void playToPlayer_noneOrInvalid_playsNothing(final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer();

    Sounds.playToPlayer(player, "none", 1f, 1f);
    Sounds.playToPlayer(player, "", 1f, 1f);
    Sounds.playToPlayer(player, "NOTE_PLING", 1f, 1f);
    Sounds.playToPlayer(player, "NOT_A_SOUND", 1f, 1f);

    assertThat(player.getHeardSounds()).isEmpty();
    assertThat(server.drainConsole()).anyMatch(line -> line.contains("Invalid sound: NOT_A_SOUND"));
  }

  @Test
  void playToPlayer_readsSoundFromConfigSection(final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer();
    final YamlConfiguration config = new YamlConfiguration();
    config.set("sound", "ENTITY_EXPERIENCE_ORB_PICKUP");
    config.set("volume", 0.25);
    config.set("pitch", 1.5);

    Sounds.playToPlayer(player, config);

    assertThat(player.getHeardSounds())
        .singleElement()
        .satisfies(sound -> {
          assertThat(sound.getSound()).isEqualTo("entity.experience_orb.pickup");
          assertThat(sound.getVolume()).isEqualTo(0.25f);
          assertThat(sound.getPitch()).isEqualTo(1.5f);
        });
  }

  @Test
  void configSection_missingVolumeAndPitch_useConfigDefaultsThenOne(final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer();
    final YamlConfiguration config = new YamlConfiguration();
    config.set("sound", "ENTITY_EXPERIENCE_ORB_PICKUP");
    config.addDefault("volume", 0.5);

    Sounds.playToPlayer(player, config);
    Sounds.playToLocation(player.getLocation(), config);

    assertThat(player.getHeardSounds())
        .hasSize(2)
        .allSatisfy(sound -> {
          assertThat(sound.getVolume()).isEqualTo(0.5f);
          assertThat(sound.getPitch()).isEqualTo(1f);
        });
  }

  @Test
  void playToLocation_isHeardByPlayersInThatWorld(final TestServerMock server) {
    final WorldMock world = server.addSimpleWorld("arena");
    final TestPlayerMock inWorld = server.addPlayer();
    inWorld.setLocation(new Location(world, 0, 64, 0));
    final TestPlayerMock elsewhere = server.addPlayer();
    elsewhere.setLocation(new Location(server.addSimpleWorld("lobby"), 0, 64, 0));

    Sounds.playToLocation(new Location(world, 10, 64, 10), "ENTITY_EXPERIENCE_ORB_PICKUP", 1f, 1f);

    assertThat(inWorld.getHeardSounds())
        .extracting(AudioExperience::getSound)
        .containsExactly("entity.experience_orb.pickup");
    assertThat(elsewhere.getHeardSounds()).isEmpty();
  }
}
