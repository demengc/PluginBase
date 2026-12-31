---
description: Interactive inventory GUIs with clickable items.
---

# Menus

Use `Menu` for a single page and `PagedMenu` for multiple pages. Both implement `IMenu`. Create, update, and open menus on the server thread.

`BasePlugin` registers `MenuManager` automatically and closes open menus on disable without calling `onClose`.

Buttons show the item's names and lore, but hide details such as attributes and enchantments.

## Single-page menu

Extend `Menu`, call `super(size, title)`, and add buttons in the constructor. Titles use `TextMode.COLORIZE` by default. If you have already formatted a title and inserted [literal values](text-and-localization.md#literal-values), use `super(size, title, TextMode.LITERAL)` to preserve them.

Button actions run inside `InventoryClickEvent`. Filter clicks first, then use `MenuManager.deferOnce(click, action)` to change inventories on the next tick. While the first action is pending, further calls for that viewer and view are ignored, even for different buttons. Page navigation uses the same rule. Other viewers can queue their own actions.

Closing the view, replacing it, reopening the same menu, or disconnecting cancels the pending action. A new view can accept a click immediately.

```java
import dev.demeng.pluginbase.menu.MenuManager;
import dev.demeng.pluginbase.menu.layout.Menu;
import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.text.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class ShopMenu extends Menu {

    public ShopMenu() {
        super(27, "&6Shop");
        populate();
    }

    private void populate() {
        addButton(10, ItemBuilder.create(Material.DIAMOND)
            .name("&bDiamonds")
            .lore("&7Price: $100")
            .get(), click -> {
                Player player = (Player) click.getWhoClicked();
                MenuManager.deferOnce(click, () -> {
                    Text.tell(player, "&aPurchased diamonds!");
                    player.closeInventory();
                });
            });

        addButton(12, ItemBuilder.create(Material.GOLD_INGOT)
            .name("&6Gold")
            .lore("&7Price: $50")
            .get(), click -> {
                Player player = (Player) click.getWhoClicked();
                MenuManager.deferOnce(click, () -> {
                    Text.tell(player, "&aPurchased gold!");
                    player.closeInventory();
                });
            });

        setBackground(new ItemStack(Material.GRAY_STAINED_GLASS_PANE));
    }
}
```

Open the menu:

```java
new ShopMenu().open(player);
```

`open(Player... players)` accepts varargs, so you can open for multiple players at once:

```java
menu.open(player1, player2, player3);
```

## Paginated menu

Extend `PagedMenu` and implement a `Settings` object that controls navigation buttons and available slots.

Use `super(pageSize, title, settings)` to colorize titles or `super(pageSize, title, settings, TextMode.LITERAL)` for preformatted titles. Both modes replace `%current-page%` with the page number starting at 1.

Assign distinct slots to the previous and next buttons. Each dummy must use its corresponding button's slot or `fill()` throws `IllegalArgumentException`. The menu handles navigation itself and ignores click handlers on all four settings buttons. The previous dummy on the first page and the next dummy on the last page are inactive.

Buttons with slot `-1` are auto-assigned across pages. Buttons with a slot `>= 0` are placed on the first page at that fixed position.

Auto-assigned buttons skip navigation slots on every page and fixed slots on the first page. `fill()` throws an `IllegalArgumentException` if a slot is outside the page, a fixed button overlaps another fixed button or navigation slot, an available slot is listed twice, or every available slot is taken by navigation buttons. It places copies of the buttons, so the same list can be reused for another menu. Each menu can only be filled once.

```java
import dev.demeng.pluginbase.menu.layout.PagedMenu;
import dev.demeng.pluginbase.menu.MenuManager;
import dev.demeng.pluginbase.menu.model.MenuButton;
import dev.demeng.pluginbase.item.ItemBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryCloseEvent;

public class PlayerListMenu extends PagedMenu {

    public PlayerListMenu(List<Player> players) {
        super(54, "&bPlayers - Page %current-page%", createSettings());

        List<MenuButton> buttons = new ArrayList<>();
        for (Player player : players) {
            buttons.add(MenuButton.create(
                -1,
                ItemBuilder.create(Material.PLAYER_HEAD)
                    .skullOwner(player.getName())
                    .name("&e" + player.getName())
                    .lore("&7Click to teleport")
                    .get(),
                click -> {
                    Player viewer = (Player) click.getWhoClicked();
                    MenuManager.deferOnce(click, () -> {
                        viewer.closeInventory();
                        viewer.teleport(player.getLocation());
                    });
                }
            ));
        }

        fill(buttons);
    }

    private static Settings createSettings() {
        return new Settings() {
            @Override
            public MenuButton getPreviousButton() {
                return MenuButton.create(45,
                    ItemBuilder.create(Material.ARROW).name("&aPrevious Page").get(), null);
            }

            @Override
            public MenuButton getDummyPreviousButton() {
                return MenuButton.create(45,
                    ItemBuilder.create(Material.GRAY_STAINED_GLASS_PANE)
                        .name("&cNo previous page").get(), null);
            }

            @Override
            public MenuButton getNextButton() {
                return MenuButton.create(53,
                    ItemBuilder.create(Material.ARROW).name("&aNext Page").get(), null);
            }

            @Override
            public MenuButton getDummyNextButton() {
                return MenuButton.create(53,
                    ItemBuilder.create(Material.GRAY_STAINED_GLASS_PANE)
                        .name("&cNo next page").get(), null);
            }

            @Override
            public List<Integer> getAvailableSlots() {
                return IntStream.range(0, 45).boxed().collect(Collectors.toList());
            }
        };
    }

    @Override
    public boolean onClose(InventoryCloseEvent event) {
        return false;
    }
}
```

### Loading settings from config

`Settings.fromConfig(ConfigurationSection)` reads navigation buttons and available slots from YAML each time the corresponding getter runs. Config slots are 1-indexed and converted automatically. Invalid `available-slots` sequences and positions outside 1 to 54 throw `IllegalArgumentException` when read. `fill()` checks positions against the actual page size.

```java
public class SimplePagedMenu extends PagedMenu {

    public SimplePagedMenu(ConfigurationSection config, List<ItemStack> items) {
        super(54, "&6Items - Page %current-page%", Settings.fromConfig(config));

        List<MenuButton> buttons = items.stream()
            .map(item -> MenuButton.create(-1, item, null))
            .collect(Collectors.toList());

        fill(buttons);
    }

    @Override
    public boolean onClose(InventoryCloseEvent event) {
        return false;
    }
}
```

### Static buttons on all pages

Use `addStaticButton(MenuButton)` or `addButton(int slot, ItemStack, Consumer)` after calling `fill()` to place a button on every page.

## MenuButton factory methods

Use `MenuButton.create(slot, stack, action)` for a zero-based slot, or `MenuButton.create(section, action)` for a configured [item](item-builder.md#items-in-yaml). The YAML `slot` must be an integer and defaults to zero. Positive slots are one-based. Zero and negative slots pass through unchanged. An explicit slot overrides the configured slot.

For repeated use, `MenuButton.parse(section)` snapshots the slot and [item template](item-builder.md#reusing-items). Build each button on the server thread with its own replacements and click handler.

```java
MenuButton.Template profile = MenuButton.parse(section);
MenuButton button = profile.build(item -> item.replace("%player%", player.getName()), action);
```

## Layout fill methods

All fill methods only affect empty slots. They hide the item's tooltip, except for `custom` fillers from a config.

| Method | Parameters | Indexing |
|---|---|---|
| `setBackground(ItemStack)` | Fill material | Fills all empty slots |
| `setBorder(ItemStack)` | Fill material | Fills the outer edge (top row, bottom row, left column, right column) |
| `setRow(int row, ItemStack)` | Row number (1-based, top to bottom), fill material | Row 1 = top, row 6 = bottom of a 54-slot inventory |
| `setColumn(int col, ItemStack)` | Column number (1-based, left to right), fill material | Column 1 = leftmost, column 9 = rightmost |
| `applyFillersFromConfig(ConfigurationSection)` | Config section | Reads `background`, `border`, `row`, `column`, `custom` keys |
| `applyFillers(MenuFillers, UnaryOperator<String>)` | Parsed fillers and an optional text translator | Applies the same layout to any menu of the configured size |

### Configured fillers

Pass the `fillers` section to `applyFillersFromConfig`. Each vacant slot takes the first matching type in this order, regardless of the order of the YAML keys.

1. `custom` uses the [item format](item-builder.md#items-in-yaml) with a required `material`.
2. `row` fills horizontal rows.
3. `column` fills vertical columns.
4. `border` fills the outer edge.
5. `background` fills the remaining slots.

```yaml
fillers:
  background: BLACK_STAINED_GLASS_PANE
  border: GRAY_STAINED_GLASS_PANE
  column:
    "1, 9": BLUE_STAINED_GLASS_PANE
  row:
    "1, 5 - 6": WHITE_STAINED_GLASS_PANE
  custom:
    "5": {material: NETHER_STAR, name: "&bWelcome, %player%"}
```

Use one-based positions, including comma-separated lists and inclusive ascending ranges. Overlapping positions within a type, invalid positions or materials, and unknown filler types throw `IllegalArgumentException`.

To reuse a layout, parse it once with `MenuFillers.parse(section, 54, itemNames::contains)`. For async parsing, capture uppercase item names on the server thread and load a private configuration with [`rejectSerializedObjects()`](configuration.md#asynchronous-loading). Native saved item stacks must be loaded and copied on the server thread. For fillers with a saved `item`, specify `material` directly in the item section.

Before activating a layout, call `fillers.validateItems()` on the server thread. This deserializes custom items without a viewer and reports the one-based slot and reason for invalid items. Amounts must be positive integers within the item's maximum stack size. Rendering prepares all items before changing the menu, so an invalid item or translation leaves the menu untouched.

For a `PagedMenu`, implement `Settings.getAvailableSlots()` to return slots excluding `fillers.decorativeSlots()`. This zero-based set leaves background slots available for buttons. With `Settings.fromConfig`, omit decorations from the one-based `available-slots` setting instead. After `fill()`, apply the fillers to each page on the server thread. The translator runs before colorization, so only insert trusted text. Pass `null` to skip translation.

```java
for (Menu page : getPages()) {
    page.applyFillers(fillers, text -> text.replace("%player%", player.getName()));
}
```

## Inventory layout and slot indexing

A 54-slot (6-row) inventory uses 0-based slot indices in code:

```
Row 1:  [ 0][ 1][ 2][ 3][ 4][ 5][ 6][ 7][ 8]
Row 2:  [ 9][10][11][12][13][14][15][16][17]
Row 3:  [18][19][20][21][22][23][24][25][26]
Row 4:  [27][28][29][30][31][32][33][34][35]
Row 5:  [36][37][38][39][40][41][42][43][44]
Row 6:  [45][46][47][48][49][50][51][52][53]
```

| Context | Slots | Rows / Columns |
|---|---|---|
| Java code (`addButton`, constructor) | 0-indexed (0-53) | `setRow` and `setColumn` are 1-indexed |
| Config files (`slot` key, `custom` filler slots, `available-slots`) | 1-indexed (1-54), auto-converted | `row` and `column` filler keys are 1-indexed |

## `onClose` callback

Return `true` from `onClose(InventoryCloseEvent)` to reopen the menu next tick, or `false` to leave it closed. Opening another inventory, disconnecting, or disabling the plugin cancels the reopen.

`PagedMenu` calls `onClose` only when the player leaves the menu.

## Full example with command registration

```java
public class MyPlugin extends BasePlugin {

    @Override
    protected void enable() {
        Lamp<BukkitCommandActor> handler = createCommandHandler().build();
        handler.register(new ShopCommands());
    }
}

public class ShopCommands {

    @Command("shop")
    public void shop(Player sender) {
        new ShopMenu().open(sender);
    }
}

public class ShopMenu extends Menu {

    public ShopMenu() {
        super(36, "&6&lShop");
        populate();
    }

    private void populate() {
        addButton(10, ItemBuilder.create(Material.DIAMOND_SWORD)
            .name("&bDiamond Sword")
            .lore("&7Price: $500", "", "&eClick to purchase")
            .get(), this::purchaseWeapon);

        addButton(12, ItemBuilder.create(Material.DIAMOND_CHESTPLATE)
            .name("&bDiamond Armor")
            .lore("&7Price: $1000", "", "&eClick to purchase")
            .get(), this::purchaseArmor);

        addButton(14, ItemBuilder.create(Material.COOKED_BEEF)
            .name("&6Food Pack")
            .lore("&7Price: $50", "", "&eClick to purchase")
            .get(), this::purchaseFood);

        addButton(31, ItemBuilder.create(Material.BARRIER)
            .name("&cClose")
            .get(), click -> MenuManager.deferOnce(click, click.getWhoClicked()::closeInventory));

        setBorder(new ItemStack(Material.BLACK_STAINED_GLASS_PANE));
    }

    private void purchaseWeapon(InventoryClickEvent click) {
        Player player = (Player) click.getWhoClicked();
        MenuManager.deferOnce(click, () -> {
            player.getInventory().addItem(new ItemStack(Material.DIAMOND_SWORD));
            Text.tell(player, "&aPurchased Diamond Sword!");
            player.closeInventory();
        });
    }

    private void purchaseArmor(InventoryClickEvent click) {
        // Purchase logic
    }

    private void purchaseFood(InventoryClickEvent click) {
        // Purchase logic
    }
}
```
