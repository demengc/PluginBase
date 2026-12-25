package dev.demeng.pluginbase.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestPlugin;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@PluginBaseTest
class DataKeyTest {

  // Static on purpose: the key is created before the plugin is set.
  private static final DataKey<Integer> LEVEL = DataKey.of("level", PersistentDataType.INTEGER);

  @Test
  void key_usesPluginNamespaceUnlessExplicit(final TestPlugin plugin) {
    final NamespacedKey explicit = NamespacedKey.fromString("other:level");

    assertThat(LEVEL.key()).isEqualTo(new NamespacedKey(plugin, "level"));
    assertThat(DataKey.of(explicit, PersistentDataType.INTEGER).key()).isEqualTo(explicit);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "Level", "my level", "other:level"})
  void of_rejectsInvalidNames(final String name) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> DataKey.of(name, PersistentDataType.INTEGER));
  }

  @Test
  void holder_storesAndRemovesValue(final TestServerMock server) {
    final TestPlayerMock player = server.addPlayer();
    assertThat(LEVEL.get(player)).isNull();
    assertThat(LEVEL.getOrDefault(player, 1)).isEqualTo(1);

    LEVEL.set(player, 5);
    assertThat(LEVEL.has(player)).isTrue();
    assertThat(LEVEL.getOrDefault(player, 1)).isEqualTo(5);

    LEVEL.remove(player);
    assertThat(LEVEL.has(player)).isFalse();
  }

  @Test
  void item_storesAndRemovesValue() {
    final ItemStack stack = new ItemStack(Material.STICK);

    LEVEL.set(stack, 5);
    assertThat(LEVEL.has(stack)).isTrue();
    assertThat(LEVEL.get(stack)).isEqualTo(5);
    assertThat(ItemBuilder.create(Material.STICK).data(LEVEL, 5).get()).isEqualTo(stack);

    LEVEL.remove(stack);
    assertThat(stack).isEqualTo(new ItemStack(Material.STICK));
  }

  @Test
  void item_withoutMetaIsEmptyAndRejectsWrites() {
    final ItemStack air = new ItemStack(Material.AIR);

    assertThat(LEVEL.get((ItemStack) null)).isNull();
    assertThat(LEVEL.getOrDefault((ItemStack) null, 1)).isEqualTo(1);
    assertThat(LEVEL.has(air)).isFalse();
    LEVEL.remove(air);
    assertThatIllegalArgumentException().isThrownBy(() -> LEVEL.set(air, 5));
  }

  @Test
  void dataTypes_roundTrip() {
    final ItemStack stack = new ItemStack(Material.STICK);
    final DataKey<UUID> owner = DataKey.of("owner", DataTypes.UUID);
    final DataKey<TimeUnit> unit = DataKey.of("unit", DataTypes.enumOf(TimeUnit.class));
    final DataKey<Home> home = DataKey.of("home", DataTypes.json(Home.class));
    final DataKey<List<UUID>> members =
        DataKey.of("members", PersistentDataType.LIST.listTypeFrom(DataTypes.UUID));
    final UUID uuid = UUID.randomUUID();

    owner.set(stack, uuid);
    unit.set(stack, TimeUnit.DAYS);
    home.set(stack, new Home("Base", 7));
    members.set(stack, List.of(uuid, new UUID(0, 1)));

    assertThat(owner.get(stack)).isEqualTo(uuid);
    assertThat(unit.get(stack)).isEqualTo(TimeUnit.DAYS);
    assertThat(home.get(stack)).isEqualTo(new Home("Base", 7));
    assertThat(members.get(stack)).containsExactly(uuid, new UUID(0, 1));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "null", "[1]", "{"})
  void json_rejectsUnreadableValues(final String json) {
    final ItemStack stack = new ItemStack(Material.STICK);
    DataKey.of("home", PersistentDataType.STRING).set(stack, json);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> DataKey.of("home", DataTypes.json(Home.class)).get(stack));
  }

  private record Home(String name, int x) {}

  @Test
  void json_rejectsValuesThatTheTypeRejects() {
    final ItemStack stack = new ItemStack(Material.STICK);
    DataKey.of("price", PersistentDataType.STRING).set(stack, "{\"amount\":-1}");

    assertThatIllegalArgumentException()
        .isThrownBy(() -> DataKey.of("price", DataTypes.json(Price.class)).get(stack));
  }

  private record Price(int amount) {

    private Price {
      if (amount < 0) {
        throw new IllegalArgumentException("Negative price");
      }
    }
  }
}
