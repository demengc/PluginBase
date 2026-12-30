package dev.demeng.pluginbase.serialize;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.data.DataKey;
import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ItemTemplateTest {

  private static String skin(final String url) {
    final String json =
        """
        {"textures":{"SKIN":{"url":"%s"}}}
        """
            .formatted(url);
    return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void parse_defersRegistriesAndStackCreationUntilBuild() {
    final var section =
        yaml(
            """
            material: unregistered
            enchants: {myserver:custom: 2}
            flags: [HIDE_ATTRIBUTES]
            custom-model-data: {colors: ["#123456"]}
            """);
    section.set("skull", skin("http://textures.minecraft.net/texture/" + "a".repeat(64)));
    final ItemTemplate template = ItemTemplate.parse(section);

    assertThatIllegalStateException()
        .isThrownBy(template::build)
        .withMessageContaining("server thread");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "amount: 2.25",
        "damage: -1",
        "lore: [ok, {}]",
        "glow: yesplease",
        "enchants: {sharpness: high}",
        "enchants: {'pack:': 1}",
        "item-model: 'pack:'",
        "tooltip-style: 'pack:'",
        "material: 'pack:'",
        "custom-model-data: {colors: ['#112233', red]}",
        "skull: 'bad name'",
        "skull: '1-2-3-4-5'",
        "skull: 'zzzzzzzz-0000-0000-0000-000000000000'",
        "skull: e30=",
        "skull: 'not-a-texture!!!!!'"
      })
  void parse_reportsMalformedFieldsWithSectionPath(final String field) {
    final var item = yaml("menu:\n  reward:\n    " + field).getConfigurationSection("menu.reward");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ItemTemplate.parse(item))
        .withMessageContaining("menu.reward." + field.substring(0, field.indexOf(':')));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", ":", "pack:"})
  void parse_checksFullKeyLengthIncludingInheritedNamespace(final String prefix) {
    final int length = 255 - (prefix.equals("pack:") ? prefix : "minecraft:").length();
    final var section = yaml("menu: {reward: {}}").getConfigurationSection("menu.reward");
    section.set("item-model", prefix + "a".repeat(length));
    assertThatNoException().isThrownBy(() -> ItemTemplate.parse(section));
    section.set("item-model", prefix + "a".repeat(length + 1));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ItemTemplate.parse(section))
        .withMessageStartingWith("menu.reward.item-model");
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 0, 256})
  void parse_rejectsLevelsThatServersWouldRemoveOrClamp(final int level) {
    final var section =
        yaml("reward: {enchants: {sharpness: " + level + "}}").getConfigurationSection("reward");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ItemTemplate.parse(section))
        .withMessageStartingWith("reward.enchants.sharpness");
  }

  @Test
  void parse_rejectsNonMinecraftSkins() {
    final var section = yaml("skull: " + skin("https://example.net/texture/" + "a".repeat(64)));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ItemTemplate.parse(section))
        .withMessageContaining("skull");
  }

  @Nested
  @PluginBaseTest
  class OnServer {
    @Test
    void build_detachesListsSectionsAndDefaultsEvenWhenParsedAsynchronously() {
      final var defaults = yaml("amount: 3");
      final var section = yaml("material: stick\nenchants: {sharpness: 4}");
      section.setDefaults(defaults);
      final List<String> lore = new ArrayList<>(List.of("Original"));
      final List<Integer> model = new ArrayList<>(List.of(7));
      section.set("lore", lore);
      section.set("custom-model-data", model);
      final ItemTemplate template =
          CompletableFuture.supplyAsync(() -> ItemTemplate.parse(section)).join();

      section.set("enchants.sharpness", 2);
      defaults.set("amount", 1);
      lore.clear();
      model.clear();
      final ItemStack first = template.build(overrides -> overrides.material(Material.PAPER));
      assertThat(first.getType()).isEqualTo(Material.PAPER);
      first.setAmount(2);
      first.setItemMeta(null);
      final ItemStack second = template.build();
      assertThat(second.getAmount()).isEqualTo(3);
      assertThat(second.getType()).isEqualTo(Material.STICK);
      assertThat(second.getItemMeta().getLore()).containsExactly("Original");
      assertThat(second.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(4);
      assertThat(second.getItemMeta().getCustomModelDataComponent().getFloats())
          .containsExactly(7f);
    }

    @Test
    void build_formatsTrustedTextThenInsertsValuesLiterallyInOnePass() {
      final ItemTemplate template =
          ItemTemplate.parse(
              yaml(
                  """
                  material: paper
                  name: '%title%'
                  item-name: '%player%'
                  lore: ['%details%', 'By %player%']
                  """));
      final String player = "R&D <#112233> %details% $1 \\ §a";
      final var meta =
          template
              .build(overrides ->
                  overrides
                      .transform(value -> value.replace("%title%", "&6%player%"))
                      .replace("%player%", player)
                      .replace("%details%", "a\r\nb\n"))
              .getItemMeta();

      final String literal = "R&D <#112233> %details% $1 \\ &a";
      assertThat(meta.getDisplayName()).isEqualTo("§6" + literal);
      assertThat(meta.getItemName()).isEqualTo(literal);
      assertThat(meta.getLore()).containsExactly("a", "b", "", "By " + literal);
      assertThat(template.build().getItemMeta().getDisplayName()).isEqualTo("%title%");
    }

    @Test
    void build_copiesSavedItemsAndRetainsSupportedDataWhenChangingMaterial() {
      final DataKey<Integer> level = DataKey.of("level", PersistentDataType.INTEGER);
      final ItemStack original = ItemBuilder.create(Material.STICK, 2).data(level, 5).get();
      final var section = yaml("name: '%owner%'");
      section.set("item", List.of(original));
      section.setDefaults(yaml("amount: 9\nmaterial: gold_ingot"));
      final ItemTemplate template = ItemTemplate.parse(section);

      original.setItemMeta(null);
      original.setAmount(7);
      final ItemStack first =
          template.build(overrides -> overrides.material(Material.PAPER).replace("%owner%", "A"));
      assertThat(first)
          .isEqualTo(ItemBuilder.create(Material.PAPER, 2).data(level, 5).name("A").get());
      first.setItemMeta(null);
      assertThat(template.build())
          .isEqualTo(ItemBuilder.create(Material.STICK, 2).data(level, 5).name("%owner%").get());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void build_blankSkullSelectsAHeadWithoutChangingASavedOwner(final String blank) {
      final var section = yaml("skull: '" + blank + "'");
      final ItemStack bare = ItemTemplate.parse(section).build();
      assertThat(bare.getType()).isEqualTo(Material.PLAYER_HEAD);
      assertThat(((SkullMeta) bare.getItemMeta()).hasOwner()).isFalse();

      final ItemStack saved = ItemBuilder.create(Material.PLAYER_HEAD).skullOwner("Alex").get();
      section.set("item", List.of(saved));
      assertThat(ItemSerializer.deserialize(section)).isEqualTo(saved);
    }

    @Test
    void build_usesConfiguredAndRuntimeHeadOwnersIndependently(final TestServerMock server) {
      final var player = server.addPlayer();
      final ItemTemplate template = ItemTemplate.parse(yaml("skull: Alex"));
      final ItemStack byId = template.build(overrides -> overrides.skull(player.getUniqueId()));
      assertThat(((SkullMeta) byId.getItemMeta()).getOwnerProfile().getUniqueId())
          .isEqualTo(player.getUniqueId());
      assertThat(ItemSerializer.deserialize(yaml("skull: " + player.getUniqueId())))
          .isEqualTo(byId);
      assertThat(((SkullMeta) template.build().getItemMeta()).getOwnerProfile().getName())
          .isEqualTo("Alex");
      final ItemStack other =
          ItemTemplate.parse(yaml("material: STICK")).build(overrides -> overrides.skull("Sam"));
      assertThat(((SkullMeta) other.getItemMeta()).getOwnerProfile().getName()).isEqualTo("Sam");
      assertThatIllegalArgumentException()
          .isThrownBy(() -> template.build(overrides -> overrides.skull("invalid!")))
          .withMessageContaining("skull");
    }

    @Test
    void build_acceptsConfiguredAndDynamicSkinTextures() {
      final String url = "https://textures.minecraft.net/texture/" + "e".repeat(64);
      final String texture = skin(url);
      final UUID expected = UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8));
      final ItemTemplate configured = ItemTemplate.parse(yaml("skull: " + texture));
      final ItemTemplate dynamic = ItemTemplate.parse(yaml("material: paper"));

      // MockBukkit drops the skin when copying a profile, but preserves its ID.
      for (final ItemStack head :
          List.of(configured.build(), dynamic.build(item -> item.skull(texture)))) {
        assertThat(((SkullMeta) head.getItemMeta()).getPlayerProfile().getId()).isEqualTo(expected);
      }
    }

    @Test
    void build_reportsOriginalPathForRegistryErrors() {
      final var config = yaml("menu: {reward: {enchants: {missing: 2}}}");
      final ItemTemplate template =
          ItemTemplate.parse(config.getConfigurationSection("menu.reward"));
      config.set("menu", null);
      assertThatIllegalArgumentException()
          .isThrownBy(template::build)
          .withMessageContaining("menu.reward.enchants.missing");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void build_appliesExplicitModelFieldsWithoutRevivingNestedDefaults(final boolean copyDefaults) {
      final ItemStack source =
          ItemBuilder.create(Material.PAPER)
              .modelData(data -> data.setStrings(List.of("saved")))
              .get();
      final var section = yaml("custom-model-data: {floats: [2]}");
      section.set("item", List.of(source));
      section.setDefaults(yaml("custom-model-data: {strings: [ignored]}"));
      section.options().copyDefaults(copyDefaults);

      final var model =
          ItemTemplate.parse(section).build().getItemMeta().getCustomModelDataComponent();

      assertThat(model.getFloats()).containsExactly(2f);
      assertThat(model.getStrings()).containsExactly("saved");
    }

    @Test
    void build_keepsNativeDataWhenOnlyTheAmountChanges() {
      final ItemStack source = mock(ItemStack.class);
      final ItemStack saved = mock(ItemStack.class);
      final ItemStack copy = mock(ItemStack.class);
      when(source.getType()).thenReturn(Material.IRON_SWORD);
      when(source.clone()).thenReturn(saved);
      when(saved.getType()).thenReturn(Material.IRON_SWORD);
      when(saved.clone()).thenReturn(copy);
      final var section = yaml("material: iron_sword\namount: 4");
      section.set("item", List.of(source));

      assertThat(ItemTemplate.parse(section).build()).isSameAs(copy);
      verify(copy).setAmount(4);
      verify(copy, never()).getItemMeta();
      verify(saved, never()).getItemMeta();
    }

    @Test
    void build_respectsRemovedNativeDurabilityUntilLimitsOrMaterialChange() {
      final ItemStack sword =
          ItemBuilder.create(Material.IRON_SWORD).meta(meta -> meta.setMaxStackSize(16)).get();
      final var section = yaml("material: iron_sword\namount: 3");
      section.set("item", List.of(sword));
      final ItemTemplate template = ItemTemplate.parse(section);
      final ItemStack stack = template.build();
      assertThat(stack.getAmount()).isEqualTo(3);
      assertThat(stack.getItemMeta().getMaxStackSize()).isEqualTo(16);
      section.set("name", "Renamed");
      assertThat(ItemTemplate.parse(section).build().getItemMeta().getDisplayName())
          .isEqualTo("Renamed");
      assertThatIllegalArgumentException()
          .isThrownBy(() -> template.build(item -> item.material(Material.DIAMOND_SWORD)))
          .withMessageContaining("max-stack-size");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void build_allowsEditingStackSizeWhenNativeDurabilityWasRemoved(final boolean keyObjects) {
      final var sword = new ItemStack(Material.DIAMOND_SWORD);
      final var meta = spy(sword.getItemMeta());
      meta.setMaxStackSize(16);
      final var removed =
          keyObjects
              ? List.of(NamespacedKey.minecraft("damage"), NamespacedKey.minecraft("max_damage"))
              : List.of("minecraft:damage", "minecraft:max_damage");
      doReturn(Map.of("removed", removed)).when(meta).serialize();
      final ItemStack saved = mock(ItemStack.class);
      when(saved.getType()).thenReturn(Material.DIAMOND_SWORD);
      when(saved.clone()).thenReturn(saved, sword);
      when(saved.getItemMeta()).thenReturn(meta);
      final var section = yaml("max-stack-size: 8");
      section.set("item", List.of(saved));

      final ItemStack result = ItemTemplate.parse(section).build();

      assertThat(result.getItemMeta().getMaxStackSize()).isEqualTo(8);
      assertThat(((Damageable) result.getItemMeta()).hasMaxDamage()).isFalse();
    }

    @Test
    void build_initializesImplicitDamageWhenMovingSavedDurabilityToAStick() {
      final ItemStack sword =
          ItemBuilder.create(Material.DIAMOND_SWORD)
              .meta(Damageable.class, meta -> meta.setMaxDamage(40))
              .get();
      final var section = yaml("material: stick\nmax-stack-size: 1");
      section.set("item", List.of(sword));

      final Damageable stick = (Damageable) ItemTemplate.parse(section).build().getItemMeta();

      assertThat(stick.getMaxDamage()).isEqualTo(40);
      assertThat(stick.hasDamageValue()).isTrue();
      assertThat(stick.getDamage()).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void build_inheritsOmittedEnchantsAndClearsExplicitlyEmptyOnes(final boolean copyDefaults) {
      final var section = yaml("material: iron_sword");
      section.setDefaults(yaml("enchants: {sharpness: 4}"));
      section.options().copyDefaults(copyDefaults);
      assertThat(ItemTemplate.parse(section).build().getEnchantmentLevel(Enchantment.SHARPNESS))
          .isEqualTo(4);

      section.createSection("enchants");
      assertThat(ItemTemplate.parse(section).build().getEnchantments()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void build_mergesPartialEnchantDefaultsOnlyForHandwrittenItems(final boolean copyDefaults) {
      final var section = yaml("material: iron_sword\nenchants: {sharpness: 2}");
      section.setDefaults(yaml("enchants: {sharpness: 4, unbreaking: 3}"));
      section.options().copyDefaults(copyDefaults);
      final ItemStack plain = ItemTemplate.parse(section).build();
      assertThat(plain.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(2);
      assertThat(plain.getEnchantmentLevel(Enchantment.UNBREAKING)).isEqualTo(3);

      section.set("item", List.of(new ItemStack(Material.IRON_SWORD)));
      final ItemStack saved = ItemTemplate.parse(section).build();
      assertThat(saved.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(2);
      assertThat(saved.getEnchantmentLevel(Enchantment.UNBREAKING)).isZero();
    }

    @Test
    void build_initializesCustomDamageAndPreservesSavedWear() {
      final var section = yaml("material: stick\nmax-damage: 30\nmax-stack-size: 1");
      final Damageable stick = (Damageable) ItemTemplate.parse(section).build().getItemMeta();
      assertThat(stick.hasDamageValue()).isTrue();
      assertThat(stick.getDamage()).isZero();
      section.set("material", "iron_sword");
      section.set("item", List.of(ItemBuilder.create(Material.IRON_SWORD).damage(12).get()));
      assertThat(((Damageable) ItemTemplate.parse(section).build().getItemMeta()).getDamage())
          .isEqualTo(12);
      section.set("max-damage", 10);
      assertThatIllegalArgumentException()
          .isThrownBy(() -> ItemTemplate.parse(section).build())
          .withMessageContaining("max-damage");
      section.set("damage", 11);
      assertThatIllegalArgumentException()
          .isThrownBy(() -> ItemTemplate.parse(section).build())
          .withMessageStartingWith("damage");
    }

    @Test
    void build_checksDamageAgainstTheEffectiveMaterial() {
      final var section = yaml("material: iron_sword");
      section.set("item", List.of(ItemBuilder.create(Material.IRON_SWORD).damage(100).get()));
      final ItemTemplate worn = ItemTemplate.parse(section);
      assertThatIllegalArgumentException()
          .isThrownBy(() -> worn.build(item -> item.material(Material.WOODEN_SWORD)))
          .withMessageStartingWith("material");

      section.set("damage", 100);
      final ItemTemplate explicit = ItemTemplate.parse(section);
      assertThatIllegalArgumentException()
          .isThrownBy(() -> explicit.build(item -> item.material(Material.WOODEN_SWORD)))
          .withMessageStartingWith("damage");
    }

    @Test
    void build_validatesMaterialDefaultsAndAppliesCustomDurabilityBeforeDamage() {
      final var config = yaml("reward: {material: STICK, max-damage: 40, damage: 3}");
      final var section = config.getConfigurationSection("reward");
      final ItemTemplate template = ItemTemplate.parse(section);
      assertThatIllegalArgumentException()
          .isThrownBy(template::build)
          .withMessageContaining("reward.max-stack-size")
          .withMessageContaining("max-damage");
      final Damageable sword =
          (Damageable) template.build(item -> item.material(Material.IRON_SWORD)).getItemMeta();
      assertThat(sword.getMaxDamage()).isEqualTo(40);
      assertThat(sword.getDamage()).isEqualTo(3);

      section.set("max-stack-size", 1);
      final Damageable meta = (Damageable) ItemTemplate.parse(section).build().getItemMeta();
      assertThat(meta.getMaxDamage()).isEqualTo(40);
      // MockBukkit clamps damage to the base material's durability when copying meta.
      assertThat(meta.getMaxStackSize()).isOne();

      section.set("amount", 2);
      assertThatIllegalArgumentException()
          .isThrownBy(() -> ItemTemplate.parse(section).build())
          .withMessageContaining("reward.amount")
          .withMessageContaining("max-stack-size");

      final ItemTemplate stackable = ItemTemplate.parse(yaml("material: STICK\nmax-stack-size: 2"));
      assertThatIllegalArgumentException()
          .isThrownBy(() -> stackable.build(item -> item.material(Material.IRON_SWORD)))
          .withMessageContaining("max-stack-size");
    }

    @Test
    void parsingNativeStacksAndBuildingRequireServerThread() {
      final var section = yaml("material: paper");
      final ItemTemplate template = ItemTemplate.parse(section);
      section.set("item", List.of(new ItemStack(Material.PAPER)));

      assertThatThrownBy(() -> CompletableFuture.runAsync(() -> ItemTemplate.parse(section)).join())
          .hasCauseInstanceOf(IllegalStateException.class);
      assertThatThrownBy(() -> CompletableFuture.runAsync(template::build).join())
          .hasCauseInstanceOf(IllegalStateException.class);
    }
  }
}
