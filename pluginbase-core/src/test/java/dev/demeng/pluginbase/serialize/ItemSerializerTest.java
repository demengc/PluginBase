package dev.demeng.pluginbase.serialize;

import static dev.demeng.pluginbase.testing.TestConfigs.yaml;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import dev.demeng.pluginbase.data.DataKey;
import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.locale.reader.ConfigLocaleReader;
import dev.demeng.pluginbase.plugin.BaseManager;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import dev.demeng.pluginbase.testing.TestPlayerMock;
import dev.demeng.pluginbase.testing.TestServerMock;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@PluginBaseTest
class ItemSerializerTest {

  @Test
  void serializeThenDeserialize_roundTripsItem() {
    final ItemStack original =
        ItemBuilder.create(Material.DIAMOND_SWORD, 2)
            .name("&bBlade")
            .lore("&7Sharp")
            .enchant(Enchantment.SHARPNESS, 3)
            .unbreakable(true)
            .get();
    final YamlConfiguration section = new YamlConfiguration();

    ItemSerializer.serialize(original, section);
    final ItemStack copy = ItemSerializer.deserialize(yaml(section.saveToString()));

    assertThat(section.getString("material")).isEqualTo("DIAMOND_SWORD");
    assertThat(section.getString("name")).isEqualTo("§bBlade");
    assertThat(original.getItemMeta().getDisplayName()).isEqualTo("§bBlade");
    assertThat(copy.getType()).isEqualTo(Material.DIAMOND_SWORD);
    assertThat(copy.getAmount()).isEqualTo(2);
    assertThat(copy.getItemMeta().getDisplayName()).isEqualTo("§bBlade");
    assertThat(copy.getItemMeta().getLore()).containsExactly("§7Sharp");
    assertThat(copy.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(3);
    assertThat(copy.getItemMeta().isUnbreakable()).isTrue();
  }

  @Test
  void serialize_replacesItemFieldsButKeepsMenuSettings() {
    final YamlConfiguration section = yaml("slot: 2\nname: Blade\nglow: true\namount: 5");
    ItemSerializer.serialize(new ItemStack(Material.STONE), section);

    assertThat(section.getInt("slot")).isEqualTo(2);
    assertThat(ItemSerializer.deserialize(section)).isEqualTo(new ItemStack(Material.STONE));
  }

  @Test
  void deserialize_readsModernItemOptions() {
    final ItemStack item =
        ItemSerializer.deserialize(
            yaml(
                """
                material: minecraft:diamond_sword
                enchants:
                  minecraft:sharpness: 3
                  UNBREAKING: 2
                flags: [HIDE_ATTRIBUTES]
                unbreakable: true
                damage: 7
                custom-model-data: 12
                """));

    final ItemMeta meta = item.getItemMeta();
    assertThat(meta.getEnchantLevel(Enchantment.SHARPNESS)).isEqualTo(3);
    assertThat(meta.getEnchantLevel(Enchantment.UNBREAKING)).isEqualTo(2);
    assertThat(meta.getItemFlags()).containsExactly(ItemFlag.HIDE_ATTRIBUTES);
    assertThat(meta.isUnbreakable()).isTrue();
    assertThat(((Damageable) meta).getDamage()).isEqualTo(7);
    assertThat(meta.getCustomModelDataComponent().getFloats()).containsExactly(12f);
  }

  @Test
  void deserialize_readsModelAndTooltipOptions() {
    final ItemMeta meta =
        ItemSerializer.deserialize(
                yaml(
                    """
                    material: STICK
                    item-model: myserver:wand
                    hide-tooltip: true
                    custom-model-data:
                      floats: [1, 2.5]
                      flags: [true, false]
                      strings: [ruby]
                      colors: ["#FF8000"]
                    """))
            .getItemMeta();

    assertThat(meta.getItemModel()).isEqualTo(NamespacedKey.fromString("myserver:wand"));
    assertThat(meta.isHideTooltip()).isTrue();
    final CustomModelDataComponent data = meta.getCustomModelDataComponent();
    assertThat(data.getFloats()).containsExactly(1f, 2.5f);
    assertThat(data.getFlags()).containsExactly(true, false);
    assertThat(data.getStrings()).containsExactly("ruby");
    assertThat(data.getColors()).containsExactly(Color.fromRGB(255, 128, 0));
  }

  @Test
  void deserialize_usesConfigurationDefaults() {
    final YamlConfiguration config = yaml("item: {name: Sword}");
    config.setDefaults(yaml("item: {material: DIAMOND, amount: 17}"));

    final ItemStack item = ItemSerializer.deserialize(config.getConfigurationSection("item"));

    assertThat(item.getType()).isEqualTo(Material.DIAMOND);
    assertThat(item.getAmount()).isEqualTo(17);
  }

  @Test
  void deserialize_usesEnchantsFromConfigurationDefaults() {
    final YamlConfiguration config = yaml("item: {material: DIAMOND_SWORD}");
    config.setDefaults(yaml("item: {enchants: {sharpness: 3}}"));

    final ItemStack item = ItemSerializer.deserialize(config.getConfigurationSection("item"));

    assertThat(item.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(3);
  }

  @Test
  void serialize_replacesConfigurationDefaults() {
    final YamlConfiguration config = yaml("key: {material: DIAMOND_SWORD}");
    config.setDefaults(yaml("key: {name: Old, lore: [Old], enchants: {sharpness: 3}}"));
    final ConfigurationSection section = config.getConfigurationSection("key");

    ItemSerializer.serialize(new ItemStack(Material.DIAMOND), section);

    assertThat(ItemSerializer.deserialize(section)).isEqualTo(new ItemStack(Material.DIAMOND));
  }

  @Test
  void deserialize_disabledOptionsKeepItemStackable() {
    final ItemStack item =
        ItemSerializer.deserialize(yaml("material: DIAMOND\nglow: false\ndamage: 0"));

    assertThat(item).isEqualTo(new ItemStack(Material.DIAMOND));
  }

  @Test
  void deserialize_splitsTransformedLore() {
    final ItemStack item =
        ItemSerializer.deserialize(
            yaml("material: DIAMOND\nlore: ['%lore%']"),
            str -> str.replace("%lore%", "First\nSecond"));

    assertThat(item.getItemMeta().getLore()).containsExactly("First", "Second");
  }

  @Test
  void deserialize_allowsLevelsAboveVanillaMaximum() {
    final ItemStack item =
        ItemSerializer.deserialize(yaml("material: STICK\nenchants: {sharpness: 1000}"));

    assertThat(item.getEnchantmentLevel(Enchantment.SHARPNESS)).isEqualTo(1000);
  }

  @Test
  void deserialize_readsListOfModelNumbers() {
    final ItemStack item =
        ItemSerializer.deserialize(yaml("material: STICK\ncustom-model-data: [3, 4]"));

    assertThat(item.getItemMeta().getCustomModelDataComponent().getFloats())
        .containsExactly(3f, 4f);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "enchants: {not_an_enchantment: 1}",
        "enchants: {'a:b:c': 1}",
        "enchants: {' ': 1}",
        "item-model: 'not a key!'",
        "custom-model-data: [1, two]",
        "custom-model-data: {colors: [red]}",
        "custom-model-data: {colors: '#FF8000'}",
        "custom-model-data: one",
        "flags: [NOT_A_FLAG]",
        "flags: [ALL, NOT_A_FLAG]",
        "custom-model-data: .nan",
        "custom-model-data: {strings: [{a: b}]}",
        "enchants: {sharpness: high}",
        "enchants: {sharpness: 1.75}",
        "enchants: {sharpness: 4294967297}",
        "enchants: [sharpness]",
      })
  void deserialize_rejectsInvalidOptions(final String option) {
    final YamlConfiguration section = yaml("material: STICK\n" + option);

    assertThatIllegalArgumentException().isThrownBy(() -> ItemSerializer.deserialize(section));
  }

  @Test
  void serialize_keepsPlainItemsReadable() {
    final YamlConfiguration section = new YamlConfiguration();
    final ItemStack item =
        ItemBuilder.create(Material.STICK, 3).name("Salt & pepper").lore("&7Tasty").get();

    ItemSerializer.serialize(item, section);

    assertThat(section.getKeys(false))
        .containsExactlyInAnyOrder("material", "amount", "name", "lore");
    assertThat(ItemSerializer.deserialize(yaml(section.saveToString()))).isEqualTo(item);
  }

  static Stream<Consumer<ItemMeta>> metaThatKeysCannotExpress() {
    return Stream.of(
        meta -> meta.setDisplayName("R&D"),
        meta -> meta.setItemName("R&D"),
        meta -> meta.setLore(List.of("Plain", "R&D")),
        meta -> meta.displayName(Component.translatable("item.minecraft.stick")),
        meta -> meta.displayName(Component.text("Icon").font(Key.key("myserver:icons"))),
        meta ->
            meta.displayName(
                Component.text("Upright")
                    .decoration(TextDecoration.ITALIC, TextDecoration.State.FALSE)),
        meta -> DataKey.of("level", PersistentDataType.INTEGER).set(meta, 5));
  }

  @ParameterizedTest
  @MethodSource("metaThatKeysCannotExpress")
  void serialize_keepsDataThatKeysCannotExpress(final Consumer<ItemMeta> editor) {
    final YamlConfiguration section = yaml("item-model: myserver:wand\nenchants: {sharpness: 1}");
    final ItemStack item = ItemBuilder.create(Material.STICK).meta(editor).get();

    ItemSerializer.serialize(item, section);

    assertThat(ItemSerializer.deserialize(yaml(section.saveToString()))).isEqualTo(item);
  }

  @Test
  void deserialize_appliesEditedKeysOnTopOfSavedItem() {
    final DataKey<Integer> level = DataKey.of("level", PersistentDataType.INTEGER);
    final YamlConfiguration saved = new YamlConfiguration();
    ItemSerializer.serialize(
        ItemBuilder.create(Material.IRON_SWORD, 2).name("Old").data(level, 5).get(), saved);
    final YamlConfiguration section = yaml(saved.saveToString());
    section.set("material", "DIAMOND_SWORD");
    section.set("amount", 4);
    section.set("name", "&bNew");
    section.set("unbreakable", true);

    assertThat(ItemSerializer.deserialize(section))
        .isEqualTo(
            ItemBuilder.create(Material.DIAMOND_SWORD, 4)
                .name("&bNew")
                .data(level, 5)
                .unbreakable(true)
                .get());
  }

  @Test
  void deserialize_keepsSupportedDataWhenMaterialChanges() {
    final DataKey<Integer> level = DataKey.of("level", PersistentDataType.INTEGER);
    final YamlConfiguration section = new YamlConfiguration();
    ItemSerializer.serialize(
        ItemBuilder.create(Material.LEATHER_HELMET).armorColor(Color.RED).data(level, 5).get(),
        section);
    section.set("material", "STICK");

    assertThat(ItemSerializer.deserialize(section))
        .isEqualTo(ItemBuilder.create(Material.STICK).data(level, 5).get());
  }

  @Test
  void serialize_replacesPreviouslySavedItem() {
    final YamlConfiguration section = new YamlConfiguration();
    ItemSerializer.serialize(ItemBuilder.create(Material.STICK).unbreakable(true).get(), section);

    ItemSerializer.serialize(new ItemStack(Material.STICK), section);

    assertThat(section.contains("item")).isFalse();
    assertThat(ItemSerializer.deserialize(section)).isEqualTo(new ItemStack(Material.STICK));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[{==: org.bukkit.inventory.ItemStack, v: 1, type: NOT_AN_ITEM}]",
        "[]",
        "stone",
        "{id: stone}",
      })
  void deserialize_rejectsUnreadableSavedItem(final String item) {
    final YamlConfiguration section = yaml("material: STICK\nitem: " + item);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> ItemSerializer.deserialize(section))
        .withMessageContaining("saved item data");
  }

  @Test
  void encodeThenDecode_keepsItemsEmptySlotsAndLength() {
    final ItemStack sword =
        ItemBuilder.create(Material.DIAMOND_SWORD)
            .name("&bÉpée ★")
            .enchant(Enchantment.SHARPNESS, 3)
            .get();

    final String encoded =
        ItemSerializer.encode(
            null, sword, new ItemStack(Material.AIR), new ItemStack(Material.STONE, 5), null);

    assertThat(ItemSerializer.decode(encoded))
        .containsExactly(null, sword, null, new ItemStack(Material.STONE, 5), null);
    assertThat(ItemSerializer.decode(ItemSerializer.encode())).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "items: 5",
        "just text",
        "items: [stone]",
        "items: [null]",
        "items: [{type: STONE}]",
        "items: [{==: not.a.Class}]",
        "items: [{==: org.bukkit.util.Vector, x: 1, y: 1, z: 1}]",
        "items: [",
      })
  void decode_rejectsMalformedItems(final String yaml) throws IOException {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (final GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
      gzip.write(yaml.getBytes(StandardCharsets.UTF_8));
    }
    final String encoded = Base64.getEncoder().encodeToString(bytes.toByteArray());

    assertThatIllegalArgumentException().isThrownBy(() -> ItemSerializer.decode(encoded));
  }

  @Test
  void decode_rejectsInvalidBase64() {
    assertThatIllegalArgumentException().isThrownBy(() -> ItemSerializer.decode("not base64!"));
  }

  @Test
  void decode_rejectsStringCutOffAtAnyPoint() {
    final String encoded =
        ItemSerializer.encode(
            null, new ItemStack(Material.DIAMOND), null, new ItemStack(Material.STONE, 5));

    // The last two characters can be padding, without which the data is still complete.
    assertThat(IntStream.range(0, encoded.length() - 2).mapToObj(end -> encoded.substring(0, end)))
        .allSatisfy(cutOff ->
            assertThatIllegalArgumentException().isThrownBy(() -> ItemSerializer.decode(cutOff)));
  }

  @Test
  void deserialize_rejectsLegacyMaterialData() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ItemSerializer.deserialize(yaml("material: WOOL:11")))
        .withMessageContaining("WOOL:11");
  }

  @Test
  void deserialize_appliesTransformerThenColorizes() {
    final ItemStack stack =
        ItemSerializer.deserialize(
            yaml(
                """
                material: PAPER
                name: "&a%player%'s note"
                lore:
                - "&7Owner: %player%"
                """),
            str -> str.replace("%player%", "Steve"));

    assertThat(stack.getItemMeta().getDisplayName()).isEqualTo("§aSteve's note");
    assertThat(stack.getItemMeta().getLore()).containsExactly("§7Owner: Steve");
  }

  @Test
  void deserializeLocalized_usesSenderLocaleForPlaceholders(final TestServerMock server) {
    BaseManager.getTranslator()
        .add(new ConfigLocaleReader(yaml("item-name: \"&eTreasure\""), Locale.ENGLISH));
    BaseManager.getTranslator()
        .add(new ConfigLocaleReader(yaml("item-name: \"&eTrésor\""), Locale.FRENCH));
    final TestPlayerMock player = server.addPlayer();
    player.setLocale(Locale.FRENCH);
    final YamlConfiguration section = yaml("material: PAPER\nname: \"#{item-name}\"");

    final ItemStack french = ItemSerializer.deserializeLocalized(section, player);
    final ItemStack byDefault = ItemSerializer.deserializeLocalizedDef(section);

    assertThat(french.getItemMeta().getDisplayName()).isEqualTo("§eTrésor");
    assertThat(byDefault.getItemMeta().getDisplayName()).isEqualTo("§eTreasure");
  }
}
