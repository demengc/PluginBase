package dev.demeng.pluginbase.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.profile.PlayerProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

@PluginBaseTest
class ItemBuilderTest {

  @Test
  void nameAndLore_areColorized() {
    final ItemStack stack =
        ItemBuilder.create(Material.DIAMOND)
            .name("&bGem")
            .lore("&7First", "&7Second")
            .addLore("&eThird")
            .get();

    assertThat(stack.getItemMeta().getDisplayName()).isEqualTo("§bGem");
    assertThat(stack.getItemMeta().getLore()).containsExactly("§7First", "§7Second", "§eThird");
  }

  @Test
  void clearLore_removesAllLines() {
    final ItemStack stack = ItemBuilder.create(Material.DIAMOND).lore("a", "b").clearLore().get();

    assertThat(stack.getItemMeta().hasLore()).isFalse();
  }

  @Test
  void enchant_safeRespectsMaxLevelAndUnsafeDoesNot() {
    final ItemStack safe =
        ItemBuilder.create(Material.DIAMOND_SWORD).enchant(Enchantment.SHARPNESS, 10).get();
    final ItemStack unsafe =
        ItemBuilder.create(Material.DIAMOND_SWORD).enchant(Enchantment.SHARPNESS, 10, false).get();

    assertThat(safe.getEnchantments()).isEmpty();
    assertThat(unsafe.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(10);
  }

  @Test
  void unenchantAndClearEnchants_removeEnchantments() {
    final ItemBuilder builder =
        ItemBuilder.create(Material.DIAMOND_SWORD)
            .enchant(Enchantment.SHARPNESS, 1)
            .enchant(Enchantment.LOOTING, 1);

    builder.unenchant(Enchantment.SHARPNESS);
    assertThat(builder.get().getEnchantments()).containsOnlyKeys(Enchantment.LOOTING);

    builder.clearEnchants();
    assertThat(builder.get().getEnchantments()).isEmpty();
  }

  @Test
  void glow_overridesGlintWithoutChangingEnchantsOrFlags() {
    final ItemBuilder builder =
        ItemBuilder.create(Material.DIAMOND_SWORD)
            .enchant(Enchantment.UNBREAKING, 3)
            .flags(ItemFlag.HIDE_ATTRIBUTES)
            .glow(true);

    assertThat(builder.get().getItemMeta().getEnchantmentGlintOverride()).isTrue();
    assertThat(builder.get().getItemMeta().getItemFlags())
        .containsExactly(ItemFlag.HIDE_ATTRIBUTES);

    builder.glow(false);

    assertThat(builder.get().getItemMeta().getEnchantmentGlintOverride()).isFalse();
    assertThat(builder.get().getEnchantmentLevel(Enchantment.UNBREAKING)).isEqualTo(3);

    builder.glow(null);

    assertThat(builder.get().getItemMeta().hasEnchantmentGlintOverride()).isFalse();
  }

  @Test
  void damage_setsItemDamage() {
    final ItemBuilder builder = ItemBuilder.create(Material.DIAMOND_SWORD).damage(12);
    assertThat(((Damageable) builder.get().getItemMeta()).getDamage()).isEqualTo(12);

    builder.damage(0);
    assertThat(((Damageable) builder.get().getItemMeta()).getDamage()).isZero();
  }

  @Test
  void enchantMap_skipsUnsafeLevelsUnlessAllowed() {
    final Map<Enchantment, Integer> enchants =
        Map.of(Enchantment.SHARPNESS, 10, Enchantment.LOOTING, 1);

    final ItemStack safe = ItemBuilder.create(Material.DIAMOND_SWORD).enchant(enchants).get();
    final ItemStack unsafe =
        ItemBuilder.create(Material.DIAMOND_SWORD).enchant(enchants, false).get();

    assertThat(safe.getEnchantments()).containsOnlyKeys(Enchantment.LOOTING);
    assertThat(unsafe.getEnchantments()).isEqualTo(enchants);
  }

  @Test
  void meta_editsMatchingTypeAndIgnoresOthers() {
    final ItemStack leather =
        ItemBuilder.create(Material.LEATHER_CHESTPLATE)
            .meta(meta -> meta.setMaxStackSize(16))
            .meta(LeatherArmorMeta.class, meta -> meta.setColor(Color.RED))
            .meta(SkullMeta.class, meta -> meta.setMaxStackSize(1))
            .get();

    assertThat(leather.getItemMeta().getMaxStackSize()).isEqualTo(16);
    assertThat(((LeatherArmorMeta) leather.getItemMeta()).getColor()).isEqualTo(Color.RED);
    assertThatNoException()
        .isThrownBy(() -> ItemBuilder.create(Material.AIR).meta(meta -> meta.setMaxStackSize(1)));
  }

  @ParameterizedTest
  @CsvSource({
    "HIDE_LORE, true",
    "HIDE_CUSTOM_NAME, true",
    "HIDE_ITEM_NAME, true",
    "HIDE_ATTRIBUTES, false",
    "HIDE_ITEM_MODEL, false",
  })
  void hidesText_isTrueOnlyForNameAndLoreFlags(final String flag, final boolean expected) {
    assertThat(ItemBuilder.hidesText(flag)).isEqualTo(expected);
  }

  @Test
  void modelData_setsAndClearsTheComponent() {
    final ItemBuilder builder =
        ItemBuilder.create(Material.STICK)
            .modelData(data -> data.setStrings(List.of("ruby")))
            .modelData(17, 0.5f);
    final CustomModelDataComponent data = builder.get().getItemMeta().getCustomModelDataComponent();
    assertThat(data.getFloats()).containsExactly(17f, 0.5f);
    assertThat(data.getStrings()).containsExactly("ruby");

    builder.clearModelData();
    assertThat(builder.get().getItemMeta().hasCustomModelDataComponent()).isFalse();
  }

  @Test
  void skullOwner_acceptsNameAndUuid(final TestServerMock server) {
    final ItemBuilder builder = ItemBuilder.create(Material.PLAYER_HEAD).skullOwner("Alex");
    assertThat(((SkullMeta) builder.get().getItemMeta()).getOwnerProfile().getName())
        .isEqualTo("Alex");

    final TestPlayerMock player = server.addPlayer();
    builder.skullOwner(player.getUniqueId());
    assertThat(((SkullMeta) builder.get().getItemMeta()).getOwnerProfile().getUniqueId())
        .isEqualTo(player.getUniqueId());
  }

  @Test
  void skullOwner_leavesOfflineProfileUnresolved() {
    // MockBukkit hides profiles without a name, so inspect it at assignment.
    final ItemStack stack = mock(ItemStack.class);
    final SkullMeta meta = mock(SkullMeta.class);
    when(stack.clone()).thenReturn(stack);
    when(stack.getItemMeta()).thenReturn(meta);
    final UUID offline = UUID.randomUUID();

    ItemBuilder.create(stack).skullOwner(offline);

    final ArgumentCaptor<PlayerProfile> profile = ArgumentCaptor.forClass(PlayerProfile.class);
    verify(meta).setOwnerProfile(profile.capture());
    assertThat(profile.getValue().getUniqueId()).isEqualTo(offline);
    assertThat(profile.getValue().getName()).isNull();
  }

  @Test
  void skullTexture_decodesTheSkinIntoTheOwnerProfile() {
    // MockBukkit drops textures when copying a skull profile, so inspect it at assignment.
    final ItemStack stack = mock(ItemStack.class);
    final SkullMeta meta = mock(SkullMeta.class);
    when(stack.clone()).thenReturn(stack);
    when(stack.getItemMeta()).thenReturn(meta);
    final String url = "https://textures.minecraft.net/texture/" + "a".repeat(64);
    final String json =
        """
        {"textures":{"SKIN":{"url":"%s"}}}
        """
            .formatted(url);

    ItemBuilder.create(stack)
        .skullTexture(Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8)));

    final ArgumentCaptor<PlayerProfile> profile = ArgumentCaptor.forClass(PlayerProfile.class);
    verify(meta).setOwnerProfile(profile.capture());
    verify(stack).setItemMeta(meta);
    assertThat(profile.getValue().getTextures().getSkin().toString()).isEqualTo(url);
  }

  @ParameterizedTest
  @ValueSource(strings = {"not-base64!", "e30="})
  void skullTexture_invalidTextureKeepsOwner(final String texture, final TestServerMock server) {
    final ItemStack stack =
        ItemBuilder.create(Material.PLAYER_HEAD).skullOwner("Alex").skullTexture(texture).get();
    assertThat(((SkullMeta) stack.getItemMeta()).getOwnerProfile().getName()).isEqualTo("Alex");
    assertThat(server.drainConsole())
        .anyMatch(line -> line.contains("Failed to apply skull texture"));
  }

  @Test
  void flagsAndUnbreakable_areApplied() {
    final ItemBuilder builder =
        ItemBuilder.create(Material.DIAMOND_SWORD)
            .flags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE)
            .unbreakable(true);

    assertThat(builder.get().getItemMeta().isUnbreakable()).isTrue();
    assertThat(builder.get().getItemMeta().getItemFlags())
        .containsExactlyInAnyOrder(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);

    builder.clearFlags();
    assertThat(builder.get().getItemMeta().getItemFlags()).isEmpty();
  }

  @Test
  void armorColor_appliesToLeatherAndIsIgnoredOtherwise() {
    final ItemStack leather =
        ItemBuilder.create(Material.LEATHER_CHESTPLATE).armorColor(Color.RED).get();
    final ItemStack iron = ItemBuilder.create(Material.IRON_CHESTPLATE).armorColor(Color.RED).get();

    assertThat(((LeatherArmorMeta) leather.getItemMeta()).getColor()).isEqualTo(Color.RED);
    assertThat(iron).isEqualTo(new ItemStack(Material.IRON_CHESTPLATE));
  }

  @Test
  void createFromStack_andCopy_doNotShareTheUnderlyingStack() {
    final ItemStack original = new ItemStack(Material.STONE, 3);

    final ItemBuilder builder = ItemBuilder.create(original).amount(5);
    final ItemBuilder copy = builder.copy().amount(7);

    assertThat(original.getAmount()).isEqualTo(3);
    assertThat(builder.get().getAmount()).isEqualTo(5);
    assertThat(copy.get().getAmount()).isEqualTo(7);
  }

  @Test
  void create_withNullMaterial_fallsBackToStone() {
    assertThat(ItemBuilder.create((Material) null).get().getType()).isEqualTo(Material.STONE);
  }

  @ParameterizedTest
  @CsvSource({
    "DIAMOND, DIAMOND",
    "red_stained_glass_pane, RED_STAINED_GLASS_PANE",
    "minecraft:blue_wool, BLUE_WOOL",
    "MINECRAFT:BLUE_WOOL, BLUE_WOOL",
    "Player Head, PLAYER_HEAD",
  })
  void getMaterial_resolvesItemNamesAndKeys(final String input, final Material expected) {
    assertThat(ItemBuilder.getMaterial(input).getType()).isEqualTo(expected);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "  ", "WOOL:11", "SKULL_ITEM:3", "LEGACY_STONE", "WATER", "red:stone"})
  void getMaterialSafe_rejectsBlankLegacyAndNonItemNames(final String input) {
    assertThat(ItemBuilder.getMaterialSafe(input)).isEmpty();
  }

  @Test
  void getMaterial_invalidName_fallsBackToStoneAndReportsError(final TestServerMock server) {
    assertThat(ItemBuilder.getMaterial("NOT_A_MATERIAL").getType()).isEqualTo(Material.STONE);
    assertThat(server.drainConsole())
        .anyMatch(line -> line.contains("Invalid material: NOT_A_MATERIAL"));
  }

  @Test
  void getMaterialOrDef_andSafe_doNotReportErrors(final TestServerMock server) {
    final ItemStack def = new ItemStack(Material.BEDROCK);

    assertThat(ItemBuilder.getMaterialOrDef("NOT_A_MATERIAL", def)).isSameAs(def);
    assertThat(ItemBuilder.getMaterialOrDef(null, def)).isSameAs(def);
    assertThat(ItemBuilder.getMaterialSafe("NOT_A_MATERIAL")).isEmpty();
    assertThat(server.drainConsole()).isEmpty();
  }
}
