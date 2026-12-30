package dev.demeng.pluginbase.serialize;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.common.collect.ImmutableMultimap;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import java.util.List;
import java.util.Map;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class ItemOptionsTest {

  @Test
  void parse_detachesNestedValuesWithoutResolvingRegistries() {
    final String source =
        """
        rarity: rare
        tooltip-style: pack:rare
        trim: {material: gold, pattern: pack:custom}
        attributes: [{type: movement_speed, key: pack:boots, amount: 0.1, slot: feet}]
        """;
    final YamlConfiguration config = yaml(source);
    final ItemOptions options = ItemOptions.parse(config);

    config.set("trim.pattern", "sentry");
    config.getMapList("attributes").getFirst().clear();
    config.set("rarity", "epic");

    assertThat(options).isEqualTo(ItemOptions.parse(yaml(source)));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          leather-color: red | leather-color
          trim: gold | trim
          trim: {pattern: sentry} | trim.material
          trim: {material: iron, pattern: 'a:b:c'} | trim.pattern
          rarity: 5 | rarity
          rarity: legendary | rarity
          tooltip-style: 'bad!' | tooltip-style
          max-stack-size: 100 | max-stack-size
          max-stack-size: 0 | max-stack-size
          max-stack-size: 2.5 | max-stack-size
          max-damage: -1 | max-damage
          max-damage: 4294967297 | max-damage
          potion: {color: '#ABC'} | potion.color
          potion: {colour: '#123456'} | potion.colour
          potion: {effects: speed} | potion.effects
          potion: {effects: [speed]} | potion.effects[0]
          potion: {effects: [{type: speed}]} | potion.effects[0].duration
          potion: {effects: [{type: speed, duration: 1, amplifier: 256}]} | potion.effects[0].amplifier
          potion: {effects: [{type: speed, duration: 1, particles: 0}]} | potion.effects[0].particles
          potion: {effects: [{type: speed, duration: 1}, {type: 'minecraft:speed', duration: 2}]} | potion.effects[1].type
          attributes: [{type: armor, amount: 1}] | attributes[0].key
          attributes: [{type: armor, key: a, amount: .inf}] | attributes[0].amount
          attributes: [{type: armor, key: a, amount: 1, slot: hat}] | attributes[0].slot
          attributes: [{type: armor, key: a, amount: 1, operation: add}] | attributes[0].operation
          attributes: [{type: armor, key: a, amount: 1}, {type: luck, key: A, amount: 1}] | attributes[1].key
          """)
  void parse_rejectsInvalidValuesWithRelativePaths(final String option, final String path) {
    final YamlConfiguration config = yaml(option);
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ItemOptions.parse(config))
        .withMessageContaining(path);
  }

  @Test
  void parse_rejectsConflictingLimits() {
    final YamlConfiguration config = yaml("max-stack-size: 2\nmax-damage: 10");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ItemOptions.parse(config))
        .withMessageContaining("max-stack-size")
        .withMessageContaining("max-damage");
  }

  @Nested
  @PluginBaseTest
  class Application {

    @Test
    void serialize_clearsOptionsForPreviousItemButKeepsMenuSlot() {
      final YamlConfiguration config =
          yaml(
              """
              slot: 7
              leather-color: "#FF8800"
              trim: {pattern: sentry, material: gold}
              potion: {base: water}
              rarity: rare
              tooltip-style: pack:rare
              max-stack-size: 1
              max-damage: 200
              attributes: [{type: armor, key: pack:bonus, amount: 2}]
              """);
      final ItemStack replacement = new ItemStack(Material.DIAMOND);

      ItemSerializer.serialize(replacement, config);

      assertThat(config.getKeys(false)).containsExactlyInAnyOrder("slot", "material", "amount");
      assertThat(config.getInt("slot")).isEqualTo(7);
      assertThat(ItemSerializer.deserialize(config)).isEqualTo(replacement);
    }

    @Test
    void deserialize_appliesExplicitPotionFieldsWithoutRevivingDefaults() {
      final ItemStack saved = new ItemStack(Material.POTION);
      final PotionMeta potion = (PotionMeta) saved.getItemMeta();
      potion.setColor(Color.RED);
      saved.setItemMeta(potion);
      final YamlConfiguration config = yaml("potion: {base: swiftness}");
      config.set("item", List.of(saved));
      config.setDefaults(yaml("potion: {color: '#112233'}"));

      final PotionMeta edited = (PotionMeta) ItemSerializer.deserialize(config).getItemMeta();

      assertThat(edited.getBasePotionType()).isEqualTo(PotionType.SWIFTNESS);
      assertThat(edited.getColor()).isEqualTo(Color.RED);
    }

    @Test
    void deserialize_includesItemPathOnUnknownEffect() {
      final YamlConfiguration config =
          yaml(
              """
              rewards:
                tonic:
                  material: POTION
                  potion:
                    effects: [{type: nonexistent, duration: 120}]
              """);

      assertThatIllegalArgumentException()
          .isThrownBy(
              () -> ItemSerializer.deserialize(config.getConfigurationSection("rewards.tonic")))
          .withMessageStartingWith("rewards.tonic.potion.effects[0].type");
    }

    @Test
    void apply_combinesLeatherColorWithTrimAndDurability() {
      final ItemMeta meta = new ItemStack(Material.LEATHER_HELMET).getItemMeta();
      meta.setDisplayName("Old name");
      ItemOptions.parse(
              yaml(
                  """
                  leather-color: "#Ff8000"
                  trim: {material: gold, pattern: minecraft:sentry}
                  rarity: Epic
                  tooltip-style: pack:rare
                  max-stack-size: 1
                  max-damage: 400
                  """))
          .apply(Material.LEATHER_HELMET, meta);

      assertThat(((LeatherArmorMeta) meta).getColor()).isEqualTo(Color.fromRGB(255, 128, 0));
      final ArmorMeta armor = (ArmorMeta) meta;
      assertThat(armor.getTrim().getMaterial())
          .isEqualTo(Registry.TRIM_MATERIAL.get(NamespacedKey.minecraft("gold")));
      assertThat(armor.getTrim().getPattern())
          .isEqualTo(Registry.TRIM_PATTERN.get(NamespacedKey.minecraft("sentry")));
      assertThat(meta.getRarity()).isEqualTo(ItemRarity.EPIC);
      assertThat(meta.getTooltipStyle()).isEqualTo(NamespacedKey.fromString("pack:rare"));
      assertThat(meta.getMaxStackSize()).isOne();
      assertThat(((Damageable) meta).getMaxDamage()).isEqualTo(400);
      assertThat(meta.getDisplayName()).isEqualTo("Old name");
    }

    @Test
    void apply_overridesOnlyConfiguredPotionPropertiesAndEffectTypes() {
      final PotionMeta meta = (PotionMeta) new ItemStack(Material.POTION).getItemMeta();
      final PotionEffect speed = new PotionEffect(PotionEffectType.SPEED, 60, 0);
      meta.addCustomEffect(speed, true);
      final YamlConfiguration config =
          yaml(
              """
              potion:
                base: long_swiftness
                effects:
                  - type: minecraft:regeneration
                    duration: 120
                    amplifier: 1
                    ambient: true
                    particles: false
                    icon: false
              """);
      config.setDefaults(yaml("potion: {color: '#123456'}"));
      final ItemOptions options = ItemOptions.parse(config);
      config.set("potion.effects", List.of(Map.of("type", "invisibility", "duration", 60)));
      options.apply(Material.POTION, meta);

      assertThat(meta.getBasePotionType()).isEqualTo(PotionType.LONG_SWIFTNESS);
      assertThat(meta.getColor()).isEqualTo(Color.fromRGB(0x123456));
      assertThat(meta.getCustomEffects())
          .containsExactlyInAnyOrder(
              speed, new PotionEffect(PotionEffectType.REGENERATION, 120, 1, true, false, false));

      ItemOptions.parse(yaml("potion: {effects: [{type: regeneration, duration: 120}]}"))
          .apply(Material.POTION, meta);
      assertThat(meta.getBasePotionType()).isEqualTo(PotionType.LONG_SWIFTNESS);
      assertThat(meta.getColor()).isEqualTo(Color.fromRGB(0x123456));
      assertThat(meta.getCustomEffects())
          .containsExactlyInAnyOrder(
              speed, new PotionEffect(PotionEffectType.REGENERATION, 120, 0, false, true, true));
    }

    private static Material diamondBoots() {
      // MockBukkit does not implement the per-slot defaults.
      final Material boots = mock(Material.class);
      final AttributeModifier armor = modifier("armor.boots", 3, EquipmentSlotGroup.FEET);
      final AttributeModifier toughness = modifier("armor.boots", 2, EquipmentSlotGroup.FEET);
      when(boots.getDefaultAttributeModifiers(any())).thenReturn(ImmutableMultimap.of());
      when(boots.getDefaultAttributeModifiers(EquipmentSlot.FEET))
          .thenReturn(
              ImmutableMultimap.of(Attribute.ARMOR, armor, Attribute.ARMOR_TOUGHNESS, toughness));

      return boots;
    }

    @Test
    void apply_preservesArmorAndToughnessWithSharedVanillaKey() {
      final ItemMeta meta = new ItemStack(Material.DIAMOND_BOOTS).getItemMeta();
      ItemOptions.parse(yaml("attributes: [{type: movement_speed, key: bonus, amount: 1}]"))
          .apply(diamondBoots(), meta);

      assertThat(meta.getAttributeModifiers(Attribute.ARMOR))
          .containsExactly(modifier("armor.boots", 3, EquipmentSlotGroup.FEET));
      assertThat(meta.getAttributeModifiers(Attribute.ARMOR_TOUGHNESS))
          .containsExactly(modifier("armor.boots", 2, EquipmentSlotGroup.FEET));
      assertThat(meta.getAttributeModifiers(Attribute.MOVEMENT_SPEED))
          .containsExactly(modifier("bonus", 1, EquipmentSlotGroup.ANY));
    }

    @Test
    void apply_replacesOnlyMatchingVanillaAttributeAndKey() {
      final ItemMeta meta = new ItemStack(Material.DIAMOND_BOOTS).getItemMeta();
      ItemOptions.parse(
              yaml(
                  "attributes: [{type: armor, key: minecraft:armor.boots, amount: 5, slot: feet}]"))
          .apply(diamondBoots(), meta);

      assertThat(meta.getAttributeModifiers(Attribute.ARMOR))
          .containsExactly(modifier("armor.boots", 5, EquipmentSlotGroup.FEET));
      assertThat(meta.getAttributeModifiers(Attribute.ARMOR_TOUGHNESS))
          .containsExactly(modifier("armor.boots", 2, EquipmentSlotGroup.FEET));
    }

    static List<EquipmentSlotGroup> multiSlotGroups() {
      return List.of(EquipmentSlotGroup.HAND, EquipmentSlotGroup.ARMOR, EquipmentSlotGroup.ANY);
    }

    @ParameterizedTest
    @MethodSource("multiSlotGroups")
    void apply_coalescesRepeatedGroupsAndExpandedSlotDefaults(final EquipmentSlotGroup group) {
      final Material material = mock(Material.class);
      final ItemMeta meta = new ItemStack(Material.DIAMOND_SWORD).getItemMeta();
      final AttributeModifier repeated = modifier("attack", 3, group);
      when(material.getDefaultAttributeModifiers(any()))
          .thenAnswer(invocation -> {
            final EquipmentSlot slot = invocation.getArgument(0);
            return group.test(slot)
                ? ImmutableMultimap.of(
                    Attribute.ATTACK_DAMAGE,
                    repeated,
                    Attribute.ATTACK_SPEED,
                    modifier("speed", -2, slot.getGroup()))
                : ImmutableMultimap.of();
          });

      ItemOptions.parse(yaml("attributes: [{type: luck, key: bonus, amount: 2}]"))
          .apply(material, meta);

      assertThat(meta.getAttributeModifiers(Attribute.ATTACK_DAMAGE)).containsExactly(repeated);
      assertThat(meta.getAttributeModifiers(Attribute.ATTACK_SPEED))
          .containsExactly(modifier("speed", -2, group));
    }

    static List<Map<String, ?>> suppressedAttributes() {
      return List.of(
          Map.of("attribute-modifiers", Map.of()),
          Map.of("removed", List.of("minecraft:attribute_modifiers")),
          Map.of("removed", List.of(NamespacedKey.minecraft("attribute_modifiers"))));
    }

    @ParameterizedTest
    @MethodSource("suppressedAttributes")
    void apply_preservesEmptyOrRemovedAttributes(final Map<String, ?> serialized) {
      final ItemMeta meta = spy(new ItemStack(Material.DIAMOND_BOOTS).getItemMeta());
      doReturn(serialized).when(meta).serialize();

      ItemOptions.parse(yaml("attributes: [{type: luck, key: bonus, amount: 2}]"))
          .apply(diamondBoots(), meta);

      assertThat(meta.getAttributeModifiers().keySet()).containsExactly(Attribute.LUCK);
      assertThat(meta.getAttributeModifiers(Attribute.LUCK))
          .containsExactly(modifier("bonus", 2, EquipmentSlotGroup.ANY));
    }

    private static AttributeModifier modifier(
        final String key, final double amount, final EquipmentSlotGroup slot) {
      return new AttributeModifier(
          NamespacedKey.minecraft(key), amount, AttributeModifier.Operation.ADD_NUMBER, slot);
    }

    @Test
    void apply_replacesMatchingModifierAndRetainsOtherKeys() {
      final Material boots = mock(Material.class);
      final ItemMeta meta = new ItemStack(Material.LEATHER_BOOTS).getItemMeta();
      final AttributeModifier old =
          new AttributeModifier(
              NamespacedKey.fromString("pack:old"),
              1,
              AttributeModifier.Operation.ADD_NUMBER,
              EquipmentSlotGroup.ANY);
      meta.addAttributeModifier(Attribute.MOVEMENT_SPEED, old);
      ItemOptions.parse(yaml("attributes: [{type: movement_speed, key: pack:boots, amount: 2}]"))
          .apply(boots, meta);
      ItemOptions.parse(
              yaml(
                  """
                  attributes:
                    - type: minecraft:movement_speed
                      key: pack:boots
                      amount: 0.1
                      operation: add_scalar
                      slot: feet
                  """))
          .apply(boots, meta);

      verifyNoInteractions(boots);
      assertThat(meta.getAttributeModifiers(Attribute.MOVEMENT_SPEED))
          .containsExactlyInAnyOrder(
              old,
              new AttributeModifier(
                  NamespacedKey.fromString("pack:boots"),
                  0.1,
                  AttributeModifier.Operation.ADD_SCALAR,
                  EquipmentSlotGroup.FEET));
    }

    @Test
    void apply_rejectsConflictsWithSavedOverridesUnlessExplicitlyReplaced() {
      final Damageable meta = (Damageable) new ItemStack(Material.STICK).getItemMeta();
      meta.setMaxStackSize(16);
      assertThatIllegalArgumentException()
          .isThrownBy(() -> ItemOptions.parse(yaml("max-damage: 10")).apply(Material.STICK, meta))
          .withMessageContaining("max-stack-size");

      ItemOptions.parse(yaml("max-stack-size: 1\nmax-damage: 10")).apply(Material.STICK, meta);
      assertThatIllegalArgumentException()
          .isThrownBy(
              () -> ItemOptions.parse(yaml("max-stack-size: 2")).apply(Material.STICK, meta))
          .withMessageContaining("max-damage");
      assertThat(meta.getMaxDamage()).isEqualTo(10);
      assertThat(meta.getMaxStackSize()).isOne();
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        textBlock =
            """
            STICK | leather-color: '#123456' | leather-color
            STICK | trim: {material: iron, pattern: sentry} | trim
            STICK | potion: {base: water} | potion
            DIAMOND_BOOTS | trim: {material: missing, pattern: sentry} | trim.material
            DIAMOND_BOOTS | trim: {material: gold, pattern: missing} | trim.pattern
            POTION | potion: {base: missing} | potion.base
            POTION | potion: {effects: [{type: missing, duration: 1}]} | potion.effects[0].type
            STICK | attributes: [{type: missing, key: a, amount: 1}] | attributes[0].type
            """)
    void apply_rejectsIncompatibleMetaAndUnknownKeys(
        final Material material, final String option, final String path) {
      final ItemOptions options = ItemOptions.parse(yaml(option));
      final ItemMeta meta = new ItemStack(material).getItemMeta();
      assertThatIllegalArgumentException()
          .isThrownBy(() -> options.apply(material, meta))
          .withMessageContaining(path);
    }
  }
}
