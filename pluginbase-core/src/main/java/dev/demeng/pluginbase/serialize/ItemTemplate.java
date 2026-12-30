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

import dev.demeng.pluginbase.Common;
import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.item.SkullTexture;
import dev.demeng.pluginbase.text.Text;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.jspecify.annotations.Nullable;

/**
 * An immutable snapshot of an {@link ItemSerializer} item. Parse once when loading configuration
 * and build a new stack for each use.
 */
public final class ItemTemplate {

  private final String path;
  private final @Nullable ItemStack saved;
  private final @Nullable String materialName;
  private final @Nullable NamespacedKey material;
  private final boolean editsMeta;
  private final @Nullable Integer amount;
  private final ItemText itemText;
  private final @Nullable Consumer<ItemBuilder> skull;
  private final @Nullable Boolean unbreakable;
  private final @Nullable Boolean glow;
  private final @Nullable Boolean hideTooltip;
  private final @Nullable Integer damage;
  private final @Nullable NamespacedKey itemModel;
  private final List<Enchant> enchants;
  private final List<String> flags;
  private final @Nullable ModelData modelData;
  private final ItemOptions options;

  /**
   * Reads a section without retaining it. Handwritten items can be parsed off the server thread
   * with a private configuration. Loading YAML containing Bukkit objects and parsing a saved {@code
   * item} require the server thread. Registry lookups take place in {@link #build()}.
   *
   * @throws IllegalArgumentException For malformed configuration
   * @throws IllegalStateException If a saved stack must be copied off the server thread
   */
  public static ItemTemplate parse(final ConfigurationSection section) {
    final String path = Objects.toString(section.getCurrentPath(), "");
    try {
      return new ItemTemplate(
          path, section.contains("item", true) ? withoutDefaults(section) : section);
    } catch (final IllegalArgumentException ex) {
      throw at(path, ex);
    }
  }

  private ItemTemplate(final String path, final ConfigurationSection section) {
    this.path = path;
    saved = readSavedItem(section);
    final String owner = text(section, "skull");
    skull = owner == null || owner.isBlank() ? null : parseSkull(owner);
    final String configured = string(section, "material");
    materialName =
        configured == null && saved == null
            ? (owner == null ? "BARRIER" : "PLAYER_HEAD")
            : configured;
    material = materialName == null ? null : ItemOptions.key("material", materialName);
    editsMeta = ItemSerializer.META_KEYS.stream().anyMatch(section::contains);
    amount = integer(section, "amount", 1);
    itemText = ItemText.parse(section);
    unbreakable = bool(section, "unbreakable");
    glow = bool(section, "glow");
    hideTooltip = bool(section, "hide-tooltip");
    damage = integer(section, "damage", 0);
    itemModel =
        section.contains("item-model")
            ? ItemOptions.key("item-model", section.get("item-model"))
            : null;
    enchants = readEnchants(section.get("enchants"));
    flags =
        list(
            section,
            "flags",
            value -> value instanceof String str ? str.toUpperCase(Locale.ROOT) : null);
    modelData = ModelData.parse(section.get("custom-model-data"));
    options = ItemOptions.parse(section);
  }

  /** Builds a fresh stack on the server thread. */
  public ItemStack build() {
    return build(null);
  }

  /**
   * Builds a fresh stack with overrides that apply only to this call.
   *
   * @throws IllegalArgumentException For an invalid item, including unknown registry values
   * @throws IllegalStateException If called outside the server thread
   */
  public ItemStack build(@Nullable final Consumer<Overrides> configure) {
    checkServerThread();
    final Overrides overrides = new Overrides();
    try {
      if (configure != null) {
        configure.accept(overrides);
      }
      final Material type = resolveMaterial(overrides.material);
      final boolean changedType = saved != null && type != saved.getType();
      final ItemStack stack = saved == null || changedType ? new ItemStack(type) : saved.clone();
      if (amount != null) {
        stack.setAmount(amount);
      } else if (saved != null && changedType) {
        stack.setAmount(saved.getAmount());
      }
      // Reapplying Bukkit meta can lose native components that ItemMeta cannot represent.
      if (editsMeta || changedType) {
        ItemMeta meta = (saved == null ? stack : saved).getItemMeta();
        if (changedType && meta != null) {
          meta = Bukkit.getItemFactory().asMetaFor(meta, stack);
        }
        if (meta != null) {
          itemText.apply(meta, overrides.formatter());
          applyOptions(type, meta);
          applyDurability(stack, meta, changedType);
          stack.setItemMeta(meta);
        }
      }
      final Consumer<ItemBuilder> owner = overrides.skull == null ? skull : overrides.skull;
      if (owner == null || type != Material.PLAYER_HEAD) {
        return stack;
      }
      final ItemBuilder builder = ItemBuilder.create(stack);
      owner.accept(builder);
      return builder.get();
    } catch (final IllegalArgumentException ex) {
      throw at(path, ex);
    }
  }

  private void applyDurability(
      final ItemStack stack, final ItemMeta meta, final boolean changedType) {
    // Native items can explicitly remove the material's default durability.
    if (!changedType
        && damage == null
        && options.maxStackSize() == null
        && options.maxDamage() == null) {
      return;
    }
    final Material type = stack.getType();
    final int limit = meta.hasMaxStackSize() ? meta.getMaxStackSize() : type.getMaxStackSize();
    // Existing items, including saved stacks, can be overstacked. Enforce an explicit new limit.
    if (options.maxStackSize() != null && stack.getAmount() > limit) {
      throw new IllegalArgumentException("amount exceeds max-stack-size " + limit);
    }
    if (!(meta instanceof Damageable durable)) {
      return;
    }
    final int maximum = maximumDamage(type, durable);
    if (maximum > 0 && limit > 1) {
      throw new IllegalArgumentException(
          "max-stack-size must be 1 with max-damage or a damageable material");
    }
    if (damage != null) {
      if (damage > maximum) {
        throw new IllegalArgumentException("damage exceeds maximum durability " + maximum);
      }
      if (maximum > 0) {
        durable.setDamage(damage);
      }
      return;
    }
    if (maximum > 0 && durable.getDamage() > maximum) {
      final String field = options.maxDamage() != null ? "max-damage" : "material";
      throw new IllegalArgumentException(
          field + ": Saved damage exceeds maximum durability " + maximum);
    }
    // A custom maximum needs a damage component even on items without native durability.
    if (!durable.hasDamage()
        && (options.maxDamage() != null
            || (changedType && durable.hasMaxDamage() && type.getMaxDurability() == 0))) {
      durable.setDamage(0);
    }
  }

  private int maximumDamage(final Material type, final Damageable meta) {
    if (meta.hasMaxDamage()) {
      return meta.getMaxDamage();
    }
    final int fallback = type.getMaxDurability();
    if (fallback > 0
        && saved != null
        && ItemOptions.removed(meta.serialize(), "minecraft:max_damage")) {
      return 0;
    }
    return fallback;
  }

  /** Per-build replacements for configured values. */
  @NoArgsConstructor(access = AccessLevel.PRIVATE)
  public static final class Overrides {
    private final Map<String, String> replacements = new HashMap<>();
    private @Nullable UnaryOperator<String> transformer;
    private @Nullable Material material;
    private @Nullable Consumer<ItemBuilder> skull;

    /** Transforms trusted names and lore before colorization, for example to localize them. */
    public Overrides transform(@Nullable final UnaryOperator<String> transformer) {
      this.transformer = transformer;
      return this;
    }

    /**
     * Replaces a literal token in names and lore after formatting. Replacements are simultaneous,
     * longest token first. Newlines split lore and section signs become literal ampersands.
     */
    public Overrides replace(final String token, final String value) {
      if (token.isEmpty()) {
        throw new IllegalArgumentException("Replacement token cannot be empty");
      }
      replacements.put(token, value.replace('§', '&'));
      return this;
    }

    /** Overrides the material, keeping compatible saved metadata. */
    public Overrides material(final Material material) {
      this.material = material;
      return this;
    }

    /** Uses a player head with this owner. A later material override takes precedence. */
    public Overrides skull(final UUID owner) {
      skull = builder -> builder.skullOwner(owner);
      return material(Material.PLAYER_HEAD);
    }

    /** Uses a player head with a username, UUID or Base64 skin texture. */
    public Overrides skull(final String owner) {
      skull = parseSkull(owner);
      return material(Material.PLAYER_HEAD);
    }

    private UnaryOperator<String> formatter() {
      final UnaryOperator<String> format =
          text -> Text.colorize(Common.applyOperator(text, transformer));
      if (replacements.isEmpty()) {
        return format;
      }
      final Pattern tokens =
          Pattern.compile(
              replacements.keySet().stream()
                  .sorted(Comparator.comparingInt(String::length).reversed())
                  .map(Pattern::quote)
                  .collect(Collectors.joining("|")));
      return text ->
          tokens
              .matcher(format.apply(text))
              .replaceAll(match -> Matcher.quoteReplacement(replacements.get(match.group())));
    }
  }

  private static void checkServerThread() {
    if (Bukkit.getServer() == null || !Bukkit.isPrimaryThread()) {
      throw new IllegalStateException("Item stacks require the server thread");
    }
  }

  private static IllegalArgumentException at(final String path, final IllegalArgumentException ex) {
    return path.isEmpty() ? ex : new IllegalArgumentException(path + "." + ex.getMessage(), ex);
  }

  private static ConfigurationSection withoutDefaults(final ConfigurationSection section) {
    final MemoryConfiguration copy = new MemoryConfiguration();
    final var root = section.getRoot();
    if (root != null) {
      copy.options().pathSeparator(root.options().pathSeparator());
    }
    copyExplicitValues(section, copy);
    return copy;
  }

  // Even getValues(false) includes defaults under copyDefaults. Reparent nested options too.
  private static void copyExplicitValues(
      final ConfigurationSection source, final ConfigurationSection copy) {
    for (final String key : source.getKeys(false)) {
      final Object value = source.get(key, null);
      if (value instanceof ConfigurationSection nested) {
        copyExplicitValues(nested, copy.createSection(key));
      } else if (value != null) {
        copy.set(key, value);
      }
    }
  }

  private static @Nullable ItemStack readSavedItem(final ConfigurationSection section) {
    if (!section.contains("item")) {
      return null;
    }
    if (section.get("item") instanceof List<?> list
        && list.size() == 1
        && list.getFirst() instanceof ItemStack item) {
      checkServerThread();
      if (item.getType() != Material.AIR) {
        return item.clone();
      }
    }
    throw new IllegalArgumentException(
        "item: The saved item data cannot be read. It may be damaged, or written by another server platform or version");
  }

  private Material resolveMaterial(@Nullable final Material override) {
    if (override == null && material == null && saved != null) {
      return saved.getType();
    }
    final Material type =
        override == null ? Registry.MATERIAL.get(Objects.requireNonNull(material)) : override;
    if (type == null || !type.isItem()) {
      throw new IllegalArgumentException(
          "material: Invalid item material: " + (override == null ? materialName : override));
    }
    return type;
  }

  record ItemText(@Nullable String name, @Nullable String itemName, @Nullable List<String> lore) {
    static ItemText parse(final ConfigurationSection section) {
      return new ItemText(
          text(section, "name"),
          text(section, "item-name"),
          section.contains("lore") ? list(section, "lore", ItemTemplate::scalar) : null);
    }

    void apply(final ItemMeta meta, final UnaryOperator<String> format) {
      if (name != null) {
        meta.setDisplayName(name.isEmpty() ? " " : format.apply(name));
      }
      if (itemName != null) {
        meta.setItemName(itemName.isEmpty() ? " " : format.apply(itemName));
      }
      if (lore != null) {
        meta.setLore(
            lore.stream()
                .map(format)
                .flatMap(line -> Arrays.stream(line.split("\\R", -1)))
                .toList());
      }
    }
  }

  private static Consumer<ItemBuilder> parseSkull(final String value) {
    if (value.matches("[a-zA-Z0-9_]{1,16}")) {
      return builder -> builder.skullOwner(value);
    }
    if (value.length() == 36) {
      try {
        final UUID id = UUID.fromString(value);
        if (id.toString().equalsIgnoreCase(value)) {
          return builder -> builder.skullOwner(id);
        }
      } catch (final IllegalArgumentException ex) {
        throw new IllegalArgumentException("skull: Invalid player UUID", ex);
      }
    }
    try {
      final SkullTexture texture = SkullTexture.parse(value);
      return builder -> builder.meta(SkullMeta.class, texture::apply);
    } catch (final IllegalArgumentException ex) {
      throw new IllegalArgumentException(
          "skull: Expected username, UUID or valid skull texture", ex);
    }
  }

  private void applyOptions(final Material material, final ItemMeta meta) {
    if (unbreakable != null) {
      meta.setUnbreakable(unbreakable);
    }
    if (glow != null) {
      // Explicit false would prevent stacking with items that have no override.
      meta.setEnchantmentGlintOverride(glow ? true : null);
    }
    if (hideTooltip != null) {
      meta.setHideTooltip(hideTooltip);
    }
    if (itemModel != null) {
      meta.setItemModel(itemModel);
    }
    if (modelData != null) {
      modelData.apply(meta);
    }
    for (final Enchant enchant : enchants) {
      final Enchantment type = Registry.ENCHANTMENT.get(enchant.key());
      if (type == null) {
        throw new IllegalArgumentException("enchants." + enchant.name() + ": Unknown enchantment");
      }
      meta.addEnchant(type, enchant.level(), true);
    }
    for (int index = 0; index < flags.size(); index++) {
      final String flag = flags.get(index);
      try {
        meta.addItemFlags(
            flag.equals("ALL")
                ? ItemBuilder.getHideableFlags()
                : new ItemFlag[] {ItemFlag.valueOf(flag)});
      } catch (final IllegalArgumentException ex) {
        throw new IllegalArgumentException("flags[" + index + "]: Invalid flag: " + flag, ex);
      }
    }
    options.apply(material, meta);
  }

  private record Enchant(String name, NamespacedKey key, int level) {}

  private static List<Enchant> readEnchants(@Nullable final Object value) {
    if (value == null) {
      return List.of();
    }
    if (!(value instanceof ConfigurationSection entries)) {
      throw new IllegalArgumentException("enchants must be a section of names and levels");
    }
    final var names = new LinkedHashSet<String>();
    final ConfigurationSection defaults = entries.getDefaultSection();
    // With copyDefaults, getKeys also lists inherited entries even for an explicit {}.
    final var configured =
        entries.getKeys(false).stream().filter(name -> entries.contains(name, true)).toList();
    if (defaults != null && !configured.isEmpty()) {
      names.addAll(defaults.getKeys(false));
    }
    names.addAll(configured);
    final List<Enchant> enchants = new ArrayList<>();
    for (final String name : names) {
      final NamespacedKey key = ItemOptions.key("enchants." + name, name);
      if (!(entries.get(name) instanceof Number level)
          || level.doubleValue() != level.intValue()
          || level.intValue() < 1
          || level.intValue() > 255) {
        throw new IllegalArgumentException(
            "enchants." + name + ": Expected an integer level from 1 to 255");
      }
      enchants.add(new Enchant(name, key, level.intValue()));
    }
    return List.copyOf(enchants);
  }

  private static @Nullable Boolean bool(final ConfigurationSection section, final String path) {
    if (!section.contains(path)) {
      return null;
    }
    if (!(section.get(path) instanceof Boolean flag)) {
      throw new IllegalArgumentException(path + " must be a boolean");
    }
    return flag;
  }

  private static @Nullable Integer integer(
      final ConfigurationSection section, final String path, final int min) {
    if (!section.contains(path)) {
      return null;
    }
    if (!(section.get(path) instanceof Number number)
        || number.doubleValue() != number.intValue()
        || number.intValue() < min) {
      throw new IllegalArgumentException(path + " must be an integer of at least " + min);
    }
    return number.intValue();
  }

  private static @Nullable String string(final ConfigurationSection section, final String path) {
    if (!section.contains(path)) {
      return null;
    }
    if (!(section.get(path) instanceof String value) || value.isBlank()) {
      throw new IllegalArgumentException(path + " must be a nonempty string");
    }
    return value;
  }

  private static @Nullable String text(final ConfigurationSection section, final String path) {
    final Object value = section.get(path);
    if (value == null) {
      return null;
    }
    final String text = scalar(value);
    if (text == null) {
      throw new IllegalArgumentException(path + " must be text");
    }
    return text;
  }

  // YAML reads unquoted text such as 1 or true as another type.
  private static @Nullable String scalar(final Object value) {
    return value instanceof String || value instanceof Number || value instanceof Boolean
        ? value.toString()
        : null;
  }

  private static <T> List<T> list(
      final ConfigurationSection section,
      final String path,
      final Function<Object, @Nullable T> parser) {
    final Object value = section.get(path);
    if (value == null) {
      return List.of();
    }
    return values(path, value instanceof List<?> ? value : List.of(value), parser);
  }

  private static <T> List<T> values(
      final String path, @Nullable final Object value, final Function<Object, @Nullable T> parser) {
    if (!(value instanceof List<?> list)) {
      throw new IllegalArgumentException(path + " must be a list");
    }
    final List<T> result = new ArrayList<>();
    for (final Object entry : list) {
      final T parsed = entry == null ? null : parser.apply(entry);
      if (parsed == null) {
        throw new IllegalArgumentException(
            path + "[" + result.size() + "]: Invalid value: " + entry);
      }
      result.add(parsed);
    }
    return List.copyOf(result);
  }

  private record ModelData(
      @Nullable List<Float> floats,
      @Nullable List<Boolean> flags,
      @Nullable List<String> strings,
      @Nullable List<Color> colors) {

    private static @Nullable ModelData parse(@Nullable final Object value) {
      if (value == null) {
        return null;
      }
      if (value instanceof ConfigurationSection section) {
        for (final String key : section.getKeys(false)) {
          if (!List.of("floats", "flags", "strings", "colors").contains(key)) {
            throw new IllegalArgumentException("custom-model-data." + key + ": Unknown option");
          }
        }
        return new ModelData(
            field(section, "floats", ModelData::number),
            field(section, "flags", flag -> flag instanceof Boolean bool ? bool : null),
            field(section, "strings", ItemTemplate::scalar),
            field(
                section,
                "colors",
                color ->
                    color instanceof String hex && hex.matches("#[a-fA-F0-9]{6}")
                        ? Color.fromRGB(Integer.parseInt(hex.substring(1), 16))
                        : null));
      }
      return new ModelData(
          values(
              "custom-model-data",
              value instanceof Number ? List.of(value) : value,
              ModelData::number),
          null,
          null,
          null);
    }

    private static <T> @Nullable List<T> field(
        final ConfigurationSection section,
        final String name,
        final Function<Object, @Nullable T> parser) {
      return section.contains(name)
          ? values("custom-model-data." + name, section.get(name), parser)
          : null;
    }

    private static @Nullable Float number(final Object value) {
      return value instanceof Number number && Float.isFinite(number.floatValue())
          ? number.floatValue()
          : null;
    }

    private void apply(final ItemMeta meta) {
      final CustomModelDataComponent data = meta.getCustomModelDataComponent();
      if (floats != null) {
        data.setFloats(floats);
      }
      if (flags != null) {
        data.setFlags(flags);
      }
      if (strings != null) {
        data.setStrings(strings);
      }
      if (colors != null) {
        data.setColors(colors);
      }
      meta.setCustomModelDataComponent(data);
    }
  }
}
