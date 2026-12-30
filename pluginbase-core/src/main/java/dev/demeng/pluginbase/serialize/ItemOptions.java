/*
 * MIT License
 *
 * Copyright (c) 2026 Demeng Chen
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package dev.demeng.pluginbase.serialize;

import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.bukkit.Color;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.attribute.AttributeModifier.Operation;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jspecify.annotations.Nullable;

/** Detached item options. Only applying them requires the server's registries. */
record ItemOptions(
    @Nullable Color leatherColor,
    @Nullable Trim trim,
    @Nullable Potion potion,
    @Nullable ItemRarity rarity,
    @Nullable NamespacedKey tooltipStyle,
    @Nullable Integer maxStackSize,
    @Nullable Integer maxDamage,
    List<Modifier> attributes) {

  static final Set<String> KEYS =
      Set.of(
          "leather-color",
          "trim",
          "potion",
          "rarity",
          "tooltip-style",
          "max-stack-size",
          "max-damage",
          "attributes");

  static ItemOptions parse(final ConfigurationSection section) {
    final Integer stackSize =
        section.contains("max-stack-size")
            ? integer("max-stack-size", section.get("max-stack-size"), 1, 99)
            : null;
    final Integer damage =
        section.contains("max-damage")
            ? integer("max-damage", section.get("max-damage"), 1, Integer.MAX_VALUE)
            : null;
    if (damage != null && stackSize != null && stackSize > 1) {
      throw incompatibleLimits();
    }
    return new ItemOptions(
        color("leather-color", section.get("leather-color")),
        section.contains("trim") ? Trim.parse(section) : null,
        section.contains("potion") ? Potion.parse(section) : null,
        section.contains("rarity")
            ? choice("rarity", section.get("rarity"), ItemRarity.class)
            : null,
        section.contains("tooltip-style")
            ? key("tooltip-style", section.get("tooltip-style"))
            : null,
        stackSize,
        damage,
        Modifier.parse(section.get("attributes")));
  }

  void apply(final Material material, final ItemMeta meta) {
    if (maxStackSize != null
        && maxStackSize > 1
        && meta instanceof Damageable damageable
        && damageable.hasMaxDamage()) {
      throw incompatibleLimits();
    }
    if (maxDamage != null) {
      if (!(meta instanceof Damageable damageable)) {
        throw new IllegalArgumentException("max-damage requires a damageable item");
      }
      if (maxStackSize == null && meta.hasMaxStackSize() && meta.getMaxStackSize() > 1) {
        throw incompatibleLimits();
      }
      damageable.setMaxDamage(maxDamage);
    }
    if (maxStackSize != null) {
      meta.setMaxStackSize(maxStackSize);
    }
    if (rarity != null) {
      meta.setRarity(rarity);
    }
    if (tooltipStyle != null) {
      meta.setTooltipStyle(tooltipStyle);
    }
    if (leatherColor != null) {
      if (!(meta instanceof LeatherArmorMeta leather)) {
        throw new IllegalArgumentException("leather-color requires leather armor");
      }
      leather.setColor(leatherColor);
    }
    if (trim != null) {
      if (!(meta instanceof ArmorMeta armor)) {
        throw new IllegalArgumentException("trim requires armor");
      }
      armor.setTrim(
          new ArmorTrim(
              resolve("trim.material", Registry.TRIM_MATERIAL, trim.material),
              resolve("trim.pattern", Registry.TRIM_PATTERN, trim.pattern)));
    }
    if (potion != null) {
      if (!(meta instanceof PotionMeta pot)) {
        throw new IllegalArgumentException("potion requires a potion or tipped arrow");
      }
      potion.apply(pot);
    }
    if (!attributes.isEmpty()) {
      applyAttributes(material, meta);
    }
  }

  private void applyAttributes(final Material material, final ItemMeta meta) {
    final Multimap<Attribute, AttributeModifier> edits = LinkedHashMultimap.create();
    for (final Modifier edit : attributes) {
      edits.put(resolve(edit.path + ".type", Registry.ATTRIBUTE, edit.type), edit.modifier);
    }

    final Multimap<Attribute, AttributeModifier> merged = LinkedHashMultimap.create();
    final var saved = meta.getAttributeModifiers();
    if (saved != null) {
      merged.putAll(saved);
    } else {
      final var data = meta.serialize();
      if (!data.containsKey("attribute-modifiers")
          && !removed(data, "minecraft:attribute_modifiers")) {
        addDefaults(material, merged);
      }
    }
    edits.forEach((attribute, modifier) -> {
      merged.get(attribute).removeIf(previous -> previous.getKey().equals(modifier.getKey()));
      merged.put(attribute, modifier);
    });
    // Vanilla armor and toughness share a key. Spigot rejects those via addAttributeModifier.
    meta.setAttributeModifiers(merged);
  }

  // Paper records removed defaults separately, as strings or namespaced identifiers.
  static boolean removed(final Map<String, ?> data, final String component) {
    if (data.get("removed") instanceof Iterable<?> removed) {
      for (final Object entry : removed) {
        if (component.equals(
            String.valueOf(entry instanceof Keyed keyed ? keyed.getKey() : entry))) {
          return true;
        }
      }
    }
    return false;
  }

  private static void addDefaults(
      final Material material, final Multimap<Attribute, AttributeModifier> merged) {
    record Default(Attribute attribute, NamespacedKey key, double amount, Operation operation) {}

    // Paper returns the original group for every matching slot. Spigot expands it to single slots.
    final var groups = LinkedHashMultimap.<Default, EquipmentSlotGroup>create();
    for (final EquipmentSlot slot : EquipmentSlot.values()) {
      material
          .getDefaultAttributeModifiers(slot)
          .forEach((attribute, modifier) -> {
            final var entry =
                new Default(
                    attribute, modifier.getKey(), modifier.getAmount(), modifier.getOperation());
            groups.put(entry, modifier.getSlotGroup());
          });
    }
    for (final Default entry : groups.keySet()) {
      final Set<EquipmentSlotGroup> slots = groups.get(entry);
      final EquipmentSlotGroup group;
      if (slots.size() == 1) {
        group = slots.iterator().next();
      } else if (slots.equals(Set.of(EquipmentSlotGroup.MAINHAND, EquipmentSlotGroup.OFFHAND))) {
        group = EquipmentSlotGroup.HAND;
      } else {
        group =
            slots.contains(EquipmentSlotGroup.MAINHAND)
                ? EquipmentSlotGroup.ANY
                : EquipmentSlotGroup.ARMOR;
      }
      merged.put(
          entry.attribute(),
          new AttributeModifier(entry.key(), entry.amount(), entry.operation(), group));
    }
  }

  private static IllegalArgumentException incompatibleLimits() {
    return new IllegalArgumentException("max-stack-size must be 1 with max-damage");
  }

  private record Trim(NamespacedKey material, NamespacedKey pattern) {
    static Trim parse(final ConfigurationSection section) {
      final var trim = nested(section, "trim", Set.of("material", "pattern"));
      return new Trim(
          key("trim.material", trim.get("material")), key("trim.pattern", trim.get("pattern")));
    }
  }

  private record Potion(@Nullable NamespacedKey base, @Nullable Color color, List<Effect> effects) {
    static Potion parse(final ConfigurationSection section) {
      final var potion = nested(section, "potion", Set.of("base", "color", "effects"));
      return new Potion(
          potion.containsKey("base") ? key("potion.base", potion.get("base")) : null,
          ItemOptions.color("potion.color", potion.get("color")),
          Effect.parse(potion.get("effects")));
    }

    void apply(final PotionMeta meta) {
      if (base != null) {
        meta.setBasePotionType(resolve("potion.base", Registry.POTION, base));
      }
      if (color != null) {
        meta.setColor(color);
      }
      for (final Effect effect : effects) {
        final PotionEffectType type = resolve(effect.path + ".type", Registry.EFFECT, effect.type);
        meta.removeCustomEffect(type);
        meta.addCustomEffect(
            new PotionEffect(
                type,
                effect.duration,
                effect.amplifier,
                effect.ambient,
                effect.particles,
                effect.icon),
            true);
      }
    }
  }

  private record Effect(
      String path,
      NamespacedKey type,
      int duration,
      int amplifier,
      boolean ambient,
      boolean particles,
      boolean icon) {
    static List<Effect> parse(@Nullable final Object value) {
      final List<?> entries = list("potion.effects", value);
      final List<Effect> effects = new ArrayList<>();
      final Set<NamespacedKey> types = new HashSet<>();
      for (int i = 0; i < entries.size(); i++) {
        final String path = "potion.effects[" + i + "]";
        final Map<?, ?> fields =
            fields(
                path,
                entries.get(i),
                Set.of("type", "duration", "amplifier", "ambient", "particles", "icon"));
        final NamespacedKey type = key(path + ".type", fields.get("type"));
        if (!types.add(type)) {
          throw new IllegalArgumentException(path + ".type duplicates " + type);
        }
        effects.add(
            new Effect(
                path,
                type,
                integer(path + ".duration", fields.get("duration"), 1, Integer.MAX_VALUE),
                fields.containsKey("amplifier")
                    ? integer(path + ".amplifier", fields.get("amplifier"), 0, 255)
                    : 0,
                flag(path, fields, "ambient", false),
                flag(path, fields, "particles", true),
                flag(path, fields, "icon", true)));
      }
      return List.copyOf(effects);
    }
  }

  private record Modifier(String path, NamespacedKey type, AttributeModifier modifier) {
    static List<Modifier> parse(@Nullable final Object value) {
      final List<?> entries = list("attributes", value);
      final List<Modifier> modifiers = new ArrayList<>();
      final Set<NamespacedKey> keys = new HashSet<>();
      for (int i = 0; i < entries.size(); i++) {
        final String path = "attributes[" + i + "]";
        final Map<?, ?> fields =
            fields(path, entries.get(i), Set.of("type", "key", "amount", "operation", "slot"));
        final NamespacedKey type = key(path + ".type", fields.get("type"));
        final NamespacedKey id = key(path + ".key", fields.get("key"));
        if (!keys.add(id)) {
          throw new IllegalArgumentException(path + ".key duplicates " + id);
        }
        if (!(fields.get("amount") instanceof Number amount)
            || !Double.isFinite(amount.doubleValue())) {
          throw new IllegalArgumentException(path + ".amount must be a finite number");
        }
        final Operation operation =
            fields.containsKey("operation")
                ? choice(path + ".operation", fields.get("operation"), Operation.class)
                : Operation.ADD_NUMBER;
        final EquipmentSlotGroup slot =
            fields.containsKey("slot")
                ? slot(path + ".slot", fields.get("slot"))
                : EquipmentSlotGroup.ANY;
        modifiers.add(
            new Modifier(
                path, type, new AttributeModifier(id, amount.doubleValue(), operation, slot)));
      }
      return List.copyOf(modifiers);
    }

    private static EquipmentSlotGroup slot(final String path, @Nullable final Object value) {
      return switch (text(path, value).toLowerCase(Locale.ROOT)) {
        case "any" -> EquipmentSlotGroup.ANY;
        case "mainhand" -> EquipmentSlotGroup.MAINHAND;
        case "offhand" -> EquipmentSlotGroup.OFFHAND;
        case "hand" -> EquipmentSlotGroup.HAND;
        case "head" -> EquipmentSlotGroup.HEAD;
        case "chest" -> EquipmentSlotGroup.CHEST;
        case "legs" -> EquipmentSlotGroup.LEGS;
        case "feet" -> EquipmentSlotGroup.FEET;
        case "armor" -> EquipmentSlotGroup.ARMOR;
        case "saddle" -> EquipmentSlotGroup.SADDLE;
        default ->
            throw new IllegalArgumentException(path + " is not an equipment slot group: " + value);
      };
    }
  }

  private static Map<String, Object> nested(
      final ConfigurationSection parent, final String path, final Set<String> keys) {
    if (!(parent.get(path) instanceof ConfigurationSection section)) {
      throw new IllegalArgumentException(path + " must be a section");
    }
    checkKeys(path, section.getKeys(false), keys);
    // Read through the item section. A child can still point at the original defaults after a copy.
    final var root = parent.getRoot();
    final char separator = root == null ? '.' : root.options().pathSeparator();
    final Map<String, Object> values = new HashMap<>();
    for (final String key : keys) {
      final Object value = parent.get(path + separator + key);
      if (value != null) {
        values.put(key, value);
      }
    }
    return values;
  }

  private static List<?> list(final String path, @Nullable final Object value) {
    if (value == null) {
      return List.of();
    }
    if (!(value instanceof List<?> list)) {
      throw new IllegalArgumentException(path + " must be a list");
    }
    return list;
  }

  private static Map<?, ?> fields(
      final String path, @Nullable final Object value, final Set<String> keys) {
    if (!(value instanceof Map<?, ?> fields)) {
      throw new IllegalArgumentException(path + " must be a mapping");
    }
    checkKeys(path, fields.keySet(), keys);
    return fields;
  }

  private static void checkKeys(final String path, final Set<?> fields, final Set<String> keys) {
    for (final Object field : fields) {
      if (!(field instanceof String name) || !keys.contains(name)) {
        throw new IllegalArgumentException(path + "." + field + ": Unknown option");
      }
    }
  }

  private static String text(final String path, @Nullable final Object value) {
    if (!(value instanceof String string) || string.isBlank()) {
      throw new IllegalArgumentException(path + " requires a nonempty string");
    }
    return string.strip();
  }

  static NamespacedKey key(final String path, @Nullable final Object value) {
    final String name = text(path, value).toLowerCase(Locale.ROOT).replaceAll("\\s+", "_");
    final NamespacedKey key;
    try {
      key = NamespacedKey.fromString(name);
    } catch (final IllegalArgumentException ex) {
      throw new IllegalArgumentException(path + " is not a valid key: " + value, ex);
    }
    // Paper accepts an empty path and longer keys. Spigot counts the namespace and colon too.
    if (key == null || key.getKey().isEmpty() || key.toString().length() >= 256) {
      throw new IllegalArgumentException(path + " is not a valid key: " + value);
    }
    return key;
  }

  private static <T extends Keyed> T resolve(
      final String path, final Registry<T> registry, final NamespacedKey key) {
    final T entry = registry.get(key);
    if (entry == null) {
      throw new IllegalArgumentException(path + ": Unknown key " + key);
    }
    return entry;
  }

  private static <T extends Enum<T>> T choice(
      final String path, @Nullable final Object value, final Class<T> type) {
    final String name = text(path, value);
    try {
      return Enum.valueOf(type, name.toUpperCase(Locale.ROOT));
    } catch (final IllegalArgumentException ex) {
      throw new IllegalArgumentException(path + ": Unknown value " + name, ex);
    }
  }

  private static @Nullable Color color(final String path, @Nullable final Object value) {
    if (value == null) {
      return null;
    }
    if (!(value instanceof String hex) || !hex.matches("#[a-fA-F0-9]{6}")) {
      throw new IllegalArgumentException(path + " must be a quoted #RRGGBB color");
    }
    return Color.fromRGB(Integer.parseInt(hex.substring(1), 16));
  }

  private static int integer(
      final String path, @Nullable final Object value, final int min, final int max) {
    if (!(value instanceof Number number)
        || number.intValue() != number.doubleValue()
        || number.intValue() < min
        || number.intValue() > max) {
      throw new IllegalArgumentException(
          path + " must be an integer between " + min + " and " + max);
    }
    return number.intValue();
  }

  private static boolean flag(
      final String path, final Map<?, ?> fields, final String name, final boolean fallback) {
    if (!fields.containsKey(name)) {
      return fallback;
    }
    if (!(fields.get(name) instanceof Boolean flag)) {
      throw new IllegalArgumentException(path + "." + name + " must be a boolean");
    }
    return flag;
  }
}
