package dev.demeng.pluginbase.testing;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Builds configurations for tests. */
public final class TestConfigs {

  private TestConfigs() {}

  /**
   * Parses a YAML document, such as a text block, into a configuration.
   *
   * @param yaml The YAML to parse
   * @return The parsed configuration
   * @throws IllegalArgumentException If the YAML is invalid
   */
  public static YamlConfiguration yaml(final String yaml) {
    final YamlConfiguration config = new YamlConfiguration();
    try {
      config.loadFromString(yaml);
    } catch (final InvalidConfigurationException ex) {
      throw new IllegalArgumentException("Invalid YAML", ex);
    }
    return config;
  }
}
