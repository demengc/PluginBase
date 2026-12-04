package dev.demeng.pluginbase.testing;

import dev.demeng.pluginbase.plugin.BasePlugin;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Runs each test against a fresh MockBukkit server with a PluginBase plugin loaded and enabled.
 *
 * <p>Before each test a {@link TestServerMock} is installed as the Bukkit server and {@link
 * #plugin()} is loaded through MockBukkit, so {@code BaseManager.getPlugin()}, schedulers, events
 * and menus work as they do on a real server. Lamp commands cannot be registered, because Lamp
 * needs Minecraft's own command argument types, which MockBukkit does not provide. After each test
 * the plugin is disabled, the server is torn down and PluginBase's global state is reset.
 *
 * <p>Test methods and {@code @BeforeEach} and {@code @AfterEach} methods can declare parameters of
 * type {@link TestServerMock} (or {@code ServerMock}) and of the plugin's type (or a supertype up
 * to {@link BasePlugin}) to receive them. Nested test classes use the plugin of the closest
 * enclosing class that declares one.
 *
 * <p>The server only exists from {@code @BeforeEach} onwards, so create Bukkit objects (items,
 * inventories, menus) there or in the test, never in field initializers.
 *
 * <pre>{@code
 * @PluginBaseTest
 * class GreetingTest {
 *
 *   @Test
 *   void greetsPlayer(TestServerMock server) {
 *     TestPlayerMock player = server.addPlayer();
 *     Text.tell(player, "&aHi");
 *     assertThat(player.nextPlainMessage()).isEqualTo("Hi");
 *   }
 * }
 * }</pre>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ExtendWith(PluginBaseExtension.class)
public @interface PluginBaseTest {

  /**
   * The plugin to load before each test. It needs a public no-argument constructor. Override it
   * when a test needs custom {@code load}, {@code enable} or {@code disable} behavior.
   *
   * @return The plugin class
   */
  Class<? extends BasePlugin> plugin() default TestPlugin.class;
}
