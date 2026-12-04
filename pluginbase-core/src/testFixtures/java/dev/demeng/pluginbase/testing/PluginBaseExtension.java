package dev.demeng.pluginbase.testing;

import dev.demeng.pluginbase.BaseSettings;
import dev.demeng.pluginbase.menu.MenuManager;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.plugin.BasePlugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.junit.platform.commons.support.AnnotationSupport;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

/** Backs {@link PluginBaseTest}. Use the annotation rather than registering this directly. */
public final class PluginBaseExtension
    implements BeforeEachCallback, AfterEachCallback, ParameterResolver {

  /** The name of the plugin {@link PluginBaseTest} loads, as returned by {@code Common.getName}. */
  public static final String PLUGIN_NAME = "TestPlugin";

  private static final Namespace NAMESPACE = Namespace.create(PluginBaseExtension.class);
  private static final String SERVER_KEY = "server";
  private static final String PLUGIN_KEY = "plugin";

  @Override
  public void beforeEach(final ExtensionContext context) {
    final Class<? extends BasePlugin> pluginClass =
        AnnotationSupport.findAnnotation(
                context.getRequiredTestClass(),
                PluginBaseTest.class,
                context.getEnclosingTestClasses())
            .map(PluginBaseTest::plugin)
            .orElse(TestPlugin.class);

    final TestServerMock server = MockBukkit.mock(new TestServerMock());
    final ExtensionContext.Store store = context.getStore(NAMESPACE);
    store.put(SERVER_KEY, server);
    store.put(
        PLUGIN_KEY,
        MockBukkit.loadWith(
            pluginClass, new PluginDescriptionFile(PLUGIN_NAME, "1.0.0", pluginClass.getName())));
  }

  @Override
  public void afterEach(final ExtensionContext context) {
    try {
      MockBukkit.unmock();
    } finally {
      resetGlobalState();
    }
  }

  /**
   * Supports {@link TestServerMock} and its {@link ServerMock} supertype, and {@link BasePlugin} or
   * any of its subtypes. Broader types such as {@code Object} or {@code Server} are left to other
   * resolvers, so they never compete with parameterized test arguments.
   */
  @Override
  public boolean supportsParameter(
      final ParameterContext parameterContext, final ExtensionContext extensionContext) {
    final Class<?> type = parameterContext.getParameter().getType();
    return isServerType(type) || BasePlugin.class.isAssignableFrom(type);
  }

  @Override
  public Object resolveParameter(
      final ParameterContext parameterContext, final ExtensionContext extensionContext) {
    final Class<?> type = parameterContext.getParameter().getType();
    final Object value =
        extensionContext.getStore(NAMESPACE).get(isServerType(type) ? SERVER_KEY : PLUGIN_KEY);

    if (value == null) {
      throw new ParameterResolutionException(
          "No server or plugin exists yet: only test methods and @BeforeEach/@AfterEach methods"
              + " can receive "
              + type.getSimpleName());
    }

    if (!type.isInstance(value)) {
      throw new ParameterResolutionException(
          "The loaded plugin is a " + value.getClass().getName() + ", not a " + type.getName());
    }

    return value;
  }

  private static boolean isServerType(final Class<?> type) {
    return ServerMock.class.isAssignableFrom(type) && type.isAssignableFrom(TestServerMock.class);
  }

  /**
   * Clears the static state PluginBase keeps outside the plugin instance. Disabling the plugin
   * clears menu sessions and unsets the plugin, but tests also replace the base settings, and a
   * disable that fails can skip the rest, so the next test must not rely on it.
   */
  private static void resetGlobalState() {
    MenuManager.getMenus().clear();
    MenuManager.getOpenedMenus().clear();
    MenuManager.getOpenedPages().clear();
    BaseManager.setBaseSettings(new BaseSettings() {});
    BaseManager.setPlugin(null);
  }
}
