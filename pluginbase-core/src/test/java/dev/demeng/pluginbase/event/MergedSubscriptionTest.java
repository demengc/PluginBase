package dev.demeng.pluginbase.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import dev.demeng.pluginbase.Events;
import dev.demeng.pluginbase.TestServer;
import dev.demeng.pluginbase.plugin.BaseManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class MergedSubscriptionTest {

  private final JavaPlugin plugin = mock(JavaPlugin.class);
  private final PluginManager pluginManager = mock(PluginManager.class);

  private MockedStatic<Bukkit> bukkit;

  @BeforeAll
  static void setUpServer() {
    TestServer.install();
  }

  @BeforeEach
  void setUp() {
    BaseManager.setPlugin(plugin);
    bukkit = mockStatic(Bukkit.class);
    bukkit.when(Bukkit::getPluginManager).thenReturn(pluginManager);

    doAnswer(
            inv -> {
              final Class<?> type = inv.getArgument(0);
              final HandlerList handlers =
                  (HandlerList) type.getMethod("getHandlerList").invoke(null);
              handlers.register(
                  new RegisteredListener(
                      inv.getArgument(1),
                      inv.getArgument(3),
                      inv.getArgument(2),
                      inv.getArgument(4),
                      inv.getArgument(5)));
              return null;
            })
        .when(pluginManager)
        .registerEvent(any(), any(), any(), any(), any(), anyBoolean());
  }

  @AfterEach
  void tearDown() {
    HandlerList.unregisterAll(plugin);
    bukkit.close();
    BaseManager.setPlugin(null);
  }

  @Test
  void expiry_unregistersFromEveryMergedEvent() throws Exception {
    final MergedSubscription<PlayerEvent> subscription =
        Events.merge(PlayerEvent.class, PlayerJoinEvent.class, PlayerQuitEvent.class)
            .expireAfter(1)
            .handler(e -> {});

    final PlayerJoinEvent join = new PlayerJoinEvent(mock(Player.class), "joined");
    for (final RegisteredListener listener :
        PlayerJoinEvent.getHandlerList().getRegisteredListeners()) {
      listener.callEvent(join);
    }

    assertThat(subscription.isActive()).isFalse();
    assertThat(PlayerJoinEvent.getHandlerList().getRegisteredListeners()).isEmpty();
    assertThat(PlayerQuitEvent.getHandlerList().getRegisteredListeners()).isEmpty();
  }

  @Test
  void register_conflictingPriorities_registersNothing() {
    assertThatThrownBy(() ->
            Events.merge(Event.class)
                .bindEvent(EntityDamageEvent.class, EventPriority.LOW, e -> e)
                .bindEvent(EntityDamageByEntityEvent.class, EventPriority.HIGH, e -> e)
                .handler(e -> {}))
        .hasMessageContaining("different priorities");

    verify(pluginManager, never()).registerEvent(any(), any(), any(), any(), any(), anyBoolean());
  }
}
