# StyleRunner feature specifications

## Product direction

- A standalone Android Home launcher, distributed as an APK or through F-Droid. Installing, selecting, and using it must never require root.
- Home is portrait-only.
- Windows Phone-inspired tile layouts and Zune-inspired typography and motion. Animation should be responsive to touch and work with native Android app launches and returns on supported devices.
- The launcher can be selected as the default Home app. The alphabetical All apps list remains accessible and launches apps for the current Android profile.

## Home screens and navigation

- Start with one home screen. There is no fixed tab strip or fixed maximum number of screens. A fresh launch opens the original **Start** screen, even if screens have been added to its left.
- Swipe horizontally between neighboring home screens. Each screen header travels more slowly than its content, fading out or in with swipe progress. A canceled swipe restores the original header's position and opacity.
- Shorter horizontal drags can snap to the neighboring screen. A near-horizontal swipe can still page if the vertical list captured the initial diagonal motion; in that case the original page keeps its scroll position.
- **Show screen headers** applies to all home screens at once and persists. Hidden headers leave their space available to the grid without changing screen names.
- Motion reference: RotatingTasks' `HorizontalPager` and `ScreenHeading` (commit [f68a35b](https://github.com/pslyman/RotatingTasks/commit/f68a35b)). Its three fixed menus are specific to RotatingTasks.
- Each screen scrolls vertically when its content exceeds the available height. Scrolling one screen does not move the others.
- Back inside StyleRunner, or pressing Home while StyleRunner is already in the foreground, closes open UI, leaves editing, and returns to the original Start screen scrolled to the top. A return from a different app can still animate back to its tile.
- **Gestures** assigns separate actions to swiping up from the bottom of a page, down from the top, and double-tapping empty Home space. Defaults are All apps, notifications, and lock screen. Other choices include a specific app, Quick Settings, app overview, and no action. Vertical scrolling still takes priority away from the relevant edge. Gesture actions are inactive while editing or inside a panel. Lock and overview require the optional StyleRunner accessibility service, which does not read the screen.
- In Edit home, users can rename any screen and remove any screen except the original Start screen, even if it has been renamed. Removing a screen removes its tiles and releases its widget instances.

## Editing and tiles

- Long-press empty home space to reveal **Edit home** and **Settings** buttons. Edit mode overlays one floating menu with the screen controls, column count, screen insertion and Done; the grid stays in place.
- Each home screen has a configurable grid of two to five columns, with four by default. Empty cells show a **+** button only while editing; the grid offers another row as users fill it.
- Automatic row counts and measured tile sizes use the same pixel grid. Inter-row gaps end at the last row; a viewport filled with whole rows has no rounding-induced scroll.
- In Edit home, press and hold an occupied tile to drag it to a new slot on the same screen. The grid previews the destination and distinguishes valid drops from overlaps. Dropping on an invalid slot leaves the tile in place.
- A screen's **Rows** controls can append a row or remove a selected row. Once manually adjusted, the row count is explicit. Removing a row shifts lower rows up. If any tile intersects the row, including a multi-row tile, show a warning and require confirmation before removing those tiles and associated widget or note data.
- Tapping **+** opens full-width choices for an app shortcut or a widget. A shortcut may show its icon, its label, or both. It always has an accessibility label.
- The app picker supports multi-selection in list or icon-grid view. The first selected app uses the original slot or selected region; the rest fill empty cells in row order. Automatic grids can grow. If a fixed grid cannot fit the batch, leave the page unchanged.
- In Edit home, hold an empty cell and drag to select a rectangle of cells without selecting entire rows. The rectangle is highlighted during the gesture. Release to open the same Add tile menu; the chosen widget or shortcut occupies the full region. A selection that intersects an existing tile is rejected.
- Shortcuts, folders and widgets can span any available rectangle of contiguous cells, including 2×2. Width and height can be changed after placement as long as the new footprint fits. A column-count change must preserve existing tile spans and must not overlap or discard tiles.
- The widget host gives a widget the full selected span, minus Android's default widget padding if enabled. The zero-padding option removes that host inset. A widget provider still controls its internal content and styling. In Edit home, tapping anywhere on a widget tile edits it, without an app name or edit label over the widget.
- Native widgets with a launchable app can opt into **Tap to open app** when adding or editing the widget. In Expand from tile mode this uses the centered shortcut expansion and requests a handoff without a second window animation. By default, provider-controlled widget actions use Android's transition.
- The widget picker groups widgets by provider app with a search field for the app or widget name. Available previews and suggested sizes are shown; widgets that cannot be rendered fall back to provider identification.
- Users can set a base tile background and a base text color for the launcher, including its headings, app list, and shortcut labels. Individual tiles can override their backgrounds; shortcut tiles can also override their label color. Native widget contents keep their provider's colors.
- An individual tile background can be explicitly transparent to show the launcher background. This is distinct from inheriting the base tile color and does not change a native widget's own background.
- **Tile gradient** is a shared diagonal color layer across each page's occupied grid, visible only inside default and transparent tiles. Custom opaque tile colors take precedence; the wallpaper remains visible between tiles.
- **Home background** follows Android's Home wallpaper by default, including changes made by other apps. A StyleRunner image or solid color can be used locally until Android's Home wallpaper changes, or applied as system wallpaper. The last local image or color is saved and can be selected again.
- **Apply as system wallpaper** explicitly sends the current Home background to Android's system wallpaper. A solid color uses a small generated bitmap. Android controls the wallpaper's presentation in app overview.
- **Tile label alignment** sets the position of home shortcut labels and the All apps label. Choices are center, top left, top right, bottom right, and bottom left (default). Shortcut and All apps labels use the same inset. Sticky note text and placeholders always stay top left.
- **Tile corner radius** rounds occupied tile surfaces globally and persists.
- Long-press an app in All apps or edit one of its shortcut tiles to rename it. The alias belongs to the app entry, is used by all its shortcuts and in the app list, and determines its alphabetical order. Clearing the alias restores the installed app name.
- Hide an app from All apps in its customization or shortcut editor. **Settings → Hidden apps** can unhide it. Existing Home shortcuts are still available.
- Choose an individual icon from an installed icon pack in the app or shortcut editor, or restore the inherited icon. The selection follows that app component across its shortcuts, the drawer, the picker and the launch animation. Existing custom icons imported from images remain usable until replaced or restored.
- **Icon pack** applies a compatible installed Android pack globally using its `appfilter.xml` component mappings. An individual custom icon takes priority. Unmapped or unavailable pack artwork falls back to the installed app icon.
- **Font sizes** independently scales sticky note text and app labels. Note previews measure overflow with the same size as the compact editor; app labels scale across home and icon grids.
- Screen order and names, column counts, tile placement and options, base colors, and app aliases persist across app restarts.
- **Settings** is the shared menu for home appearance, motion, and the All apps drawer's display and keyboard preferences. Screen and tile controls are local to Edit home.
- **Settings → Configuration** exports a portable file and imports it after confirmation. Screens, tiles, folder membership, notes, settings, and local artwork are included. Installed apps and icon packs are referenced by identifier. Native widget positions and providers are included; Android issues new widget IDs and may require setup again. Android wallpaper, default launcher and accessibility permissions are managed by Android.

## Built-in widgets

- **Sticky note** shows “Write a note” when empty. Tap it to write directly in place; tapping outside clears the inline editor's focus. When text first overflows while typing, the note immediately expands into a large, scrollable editor. Tapping an already overflowing preview also opens it. Dismissing the editor returns to a truncated preview. Notes save as they are edited.
- Sticky notes can be resized to 1×1 without losing their text. The editor fits above the keyboard from its first appearance; the home grid stays in place beneath it.
- **All apps** is a folder tile that grows into the full-screen, alphabetical app drawer. Its Home button closes the drawer. The home toolbar has no standalone All apps button.
- The All apps tile supports a 1×1 footprint. Its width and height can be changed after placement if the new footprint fits.
- The drawer has search at the top and can display an alphabetical, text-only list at the original title size or an icon grid. The grid uses 48 dp icons and reserves two lines for every label so icons align across rows. Display mode and the option to show the keyboard automatically are remembered. Pressing Enter opens the top search result when the query is nonblank and there is a match.
- **Folder** is a resizable built-in widget with a user-defined name and app membership. It expands from its tile to a compact app grid sized to its contents; large folders scroll within the available space.
- Fresh layouts include one All apps folder on Start and still show the hold-to-edit hint. Existing saved layouts retain their tiles; users can add more built-in widgets through the widget picker.

## Tile motion and app transitions

- As a home screen scrolls vertically, tiles bend and drift with their position and scroll speed. While bending is enabled, the same effect handles pulling past the edge and starts settling on release or when a fling reaches the edge. These are draw transforms; grid positions and widget sizes stay fixed. Edit home keeps the grid flat.
- Launcher-controlled animations take about 25% longer than before. Android's own animations still follow the system settings.
- Shortcut tiles give immediate press feedback. **Settings → Motion → Expand from tile** grows the tapped tile across Home in about 300 ms after release, then asks Android to open the app without a second transition. It hands off immediately when animations are disabled or a shortcut tile is clipped. **System default** hands off immediately; Android versions before 16 also offer the legacy **Scale from tile** and **Clip reveal** requests. Android and the target app control their window and splash screen.
- On Android 11 or later, when the system sends the compatible swipe-to-Home request, StyleRunner can offer the bounds of the exact, fully visible shortcut that launched the matching app. Android animates the window. A missing or unsuitable target keeps Android's normal return transition.
- On a return to Home, visible tiles fade and move into place in a top-left to bottom-right cascade. Reduced motion skips the effect, and tiles remain tappable as they settle.
- Motion settings persist. Scroll effects honor the system animation setting, and both the grid effect and the return-to-tile integration can be switched off in **Motion**.
