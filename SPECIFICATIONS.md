# StyleRunner feature specifications

## Product direction

- A standalone Android Home launcher, distributed as an APK or through F-Droid. Installing, selecting, and using it must never require root.
- Windows Phone-inspired tile layouts and Zune-inspired typography and motion. Animation should be responsive to touch and work with native Android app launches and returns on supported devices.
- The launcher can be selected as the default Home app. The alphabetical All apps list remains accessible and launches apps for the current Android profile.

## Home screens and navigation

- Start with one home screen. There is no fixed tab strip or fixed maximum number of screens. A fresh launch opens the original **Start** screen, even if screens have been added to its left.
- Swipe horizontally between neighboring home screens. Each screen header travels more slowly than its content, fading out or in with swipe progress. A canceled swipe restores the original header's position and opacity.
- Motion reference: RotatingTasks' `HorizontalPager` and `ScreenHeading` (commit [f68a35b](https://github.com/pslyman/RotatingTasks/commit/f68a35b)). Its three fixed menus are specific to RotatingTasks.
- Each screen scrolls vertically when its content exceeds the available height. Scrolling one screen does not move the others.
- In Edit home, users can rename any screen and remove any screen except the original Start screen, even if it has been renamed. Removing a screen removes its tiles and releases its widget instances.

## Editing and tiles

- Long-press empty home space to reveal an **Edit home** toggle. In edit mode, users can insert a screen immediately to the left or right of the current one.
- Each home screen has a configurable grid of two to five columns, with four by default. Empty cells show a **+** button only while editing; the grid offers another row as users fill it.
- In Edit home, press and hold an occupied tile to drag it to a new slot on the same screen. The grid previews the destination and distinguishes valid drops from overlaps. Dropping on an invalid slot leaves the tile in place.
- A screen's **Rows** controls can append a row or remove a selected row. Once manually adjusted, the row count is explicit. Removing a row shifts lower rows up. If any tile intersects the row, including a multi-row tile, show a warning and require confirmation before removing those tiles and associated widget or note data.
- Tapping **+** lets the user add an app shortcut or a native Android widget. A shortcut may show its icon, its label, or both. It always has an accessibility label.
- The app picker supports multi-selection in list or icon-grid view. The first selected app uses the original slot or selected region; the rest fill empty cells in row order. Automatic grids can grow. If a fixed grid cannot fit the batch, leave the page unchanged.
- In Edit home, hold an empty cell and drag to select a rectangle of cells without selecting entire rows. The rectangle is highlighted during the gesture. Release to open the same Add tile menu; the chosen widget or shortcut occupies the full region. A selection that intersects an existing tile is rejected.
- Widget tiles can span any number of available, contiguous columns from the selected cell. Choose the span when placing the widget; after placement, only All apps can change its column span. Widgets can be shortened to one row if there is space for their width. A column-count change must preserve existing tile spans and must not overlap or discard tiles.
- The widget host gives a widget the full selected span, minus Android's default widget padding if enabled. The zero-padding option removes that host inset. A widget provider still controls its internal content and styling. In Edit home, tapping anywhere on a widget tile edits it, without an app name or edit label over the widget.
- The widget picker shows a visual preview for each widget, along with the provider name and suggested size where available. Widgets that cannot be rendered fall back to provider identification.
- Users can set a base tile background and a base text color for the launcher, including its headings, app list, and shortcut labels. Individual tiles can override their backgrounds; shortcut tiles can also override their label color. Native widget contents keep their provider's colors.
- An individual tile background can be explicitly transparent to show the launcher background. This is distinct from inheriting the base tile color and does not change a native widget's own background.
- **Tile gradient** is a shared diagonal color layer across each page's occupied grid, visible only inside default and transparent tiles. Custom opaque tile colors take precedence; the wallpaper remains visible between tiles.
- Long-press an app in All apps or edit one of its shortcut tiles to rename it. The alias belongs to the app entry, is used by all its shortcuts and in the app list, and determines its alphabetical order. Clearing the alias restores the installed app name.
- Screen order and names, column counts, tile placement and options, base colors, and app aliases persist across app restarts.

## Built-in widgets

- **Sticky note** shows “Write a note” when empty. Tap it to write directly in place; tapping outside clears the inline editor's focus. When text first overflows while typing, the note immediately expands into a large, scrollable editor. Tapping an already overflowing preview also opens it. Dismissing the editor returns to a truncated preview. Notes save as they are edited.
- **All apps** is a folder tile that grows into the full-screen, alphabetical app drawer. Back or Home returns to the folder tile. The home toolbar has no standalone All apps button.
- The All apps tile supports a 1×1 footprint. Its width and height can be changed after placement if the new footprint fits.
- The drawer has search at the top and can display an alphabetical list or an icon grid. Display mode and the option to show the keyboard automatically are remembered. Pressing Enter opens the top search result when the query is nonblank and there is a match.
- Fresh layouts include one All apps folder on Start and still show the hold-to-edit hint. Existing saved layouts retain their tiles; users can add either built-in widget through the widget picker.
