---
description: Interactive inventory GUIs with clickable items.
---

# Menus

Use `Menu` for a single page and `PagedMenu` for multiple pages. Both implement `IMenu`. Create, update, and open menus on the server thread.

`BasePlugin` registers `MenuManager` automatically and closes open menus on disable without calling `onClose`.

Buttons display item names and lore while hiding attributes and enchantments.

## Single-page menu

Extend `Menu`, pass the inventory size and title to `super`, and add buttons by zero-based slot. Button actions run inside `InventoryClickEvent`. Filter clicks first, then use `MenuManager.deferOnce` to open or close inventories on the next tick.

```java
import dev.demeng.pluginbase.item.ItemBuilder;
import dev.demeng.pluginbase.menu.MenuManager;
import dev.demeng.pluginbase.menu.layout.Menu;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

public class ShopMenu extends Menu {
    public ShopMenu() {
        super(27, "&6Shop");
        addButton(11, ItemBuilder.create(Material.DIAMOND)
            .name("&bDiamonds")
            .lore("&7Price: $100")
            .get(), null);
        addButton(15, ItemBuilder.create(Material.BARRIER)
            .name("&cClose")
            .get(), click -> MenuManager.deferOnce(click, click.getWhoClicked()::closeInventory));
        setBackground(new ItemStack(Material.GRAY_STAINED_GLASS_PANE));
    }
}
```

Open the menu with `new ShopMenu().open(player)` or pass multiple players to `open`. For each viewer, `deferOnce` runs only the first queued action, and only if the same view is still open next tick.

Menu titles are colorized by default. For a preformatted title containing [literal values](text-and-localization.md#literal-values), pass `TextMode.LITERAL` as the last constructor argument to `Menu` or `PagedMenu`.

## Paginated menu

Extend `PagedMenu` and call `fill(buttons)` once. `%current-page%` in the title displays the page number starting at 1. Use `open(player)` for the first page or `open(index, player)` with a zero-based index.

| Button | Placement |
|---|---|
| Slot `-1` | Next available slot in ascending order, continuing onto new pages |
| Fixed slot | First page only, reserved before automatic placement |
| Previous and next | Distinct slots reserved on every page |
| Static | Same slot on every page, added after `fill()` with `addStaticButton` or `addButton` |

### Loading settings from config

`Settings.fromConfig(section)` reads one-based YAML positions. This layout leaves the bottom row for navigation. Each `no-more-pages` item replaces its arrow when that direction is unavailable.

```yaml
available-slots: "1-45"
previous-page:
  slot: 46
  material: ARROW
  name: "&aPrevious page"
  no-more-pages: {material: GRAY_STAINED_GLASS_PANE}
next-page:
  slot: 54
  material: ARROW
  name: "&aNext page"
  no-more-pages: {material: GRAY_STAINED_GLASS_PANE}
```

```java
public class PlayerListMenu extends PagedMenu {
    public PlayerListMenu(ConfigurationSection section, List<Player> players) {
        super(54, "&bPlayers - Page %current-page%", Settings.fromConfig(section));

        List<MenuButton> buttons = new ArrayList<>();
        for (Player target : players) {
            ItemStack head = ItemBuilder.create(Material.PLAYER_HEAD)
                .skullOwner(target.getUniqueId())
                .name("&e" + target.getName())
                .get();
            buttons.add(MenuButton.create(-1, head, click -> {
                Player viewer = (Player) click.getWhoClicked();
                MenuManager.deferOnce(click, () -> {
                    if (target.isOnline()) {
                        viewer.closeInventory();
                        viewer.teleport(target.getLocation());
                    }
                });
            }));
        }
        fill(buttons);
    }
}
```

To define the layout in Java, implement `PagedMenu.Settings` with zero-based slots. Each inactive button must use the same slot as its active counterpart. The menu handles navigation and ignores handlers on all four buttons.

List each available slot once and leave at least one slot outside navigation. `fill()` rejects out-of-range slots and fixed buttons that overlap each other or a navigation button.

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

## Opening a menu from a command

Register this class with your [command handler](commands.md#creating-the-command-handler) to open the single-page menu above.

```java
public class ShopCommands {
    @Command("shop")
    public void shop(Player sender) {
        new ShopMenu().open(sender);
    }
}
```
