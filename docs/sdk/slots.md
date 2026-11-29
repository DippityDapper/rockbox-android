# Slots: adding UI

Rockbox has one layout. Plugins add UI only in the places below, and Rockbox decides where they appear. Plugin composables run inside Rockbox's `MaterialTheme`. Use `MaterialTheme.colorScheme` and the Material 3 components, and your UI follows the person's theme, dynamic color and pure-black setting.

Register slots in `onCreate`:

```kotlin
registry.slot(Slot.HomeSection(id = "news", title = "News") { scope -> NewsRow(scope) })
```

Every slot has an `id` that is unique within your plugin.

## NavEntry: a bottom-bar tab

```kotlin
data class NavEntry(val id: String, val label: String, val icon: ImageVector, val screen: String, val order: Int = 100)
```

Opens your `Slot.Screen` with the id `screen`.

- Home, Search and Library always come first. Plugin tabs follow by `order`.
- The bar holds five tabs. When there are more, the fifth becomes **More** and lists the rest.

Use a tab only for something people open often. For anything else, prefer a settings page, a Home section or an action that opens a screen.

## Screen

```kotlin
data class Screen(val id: String, val title: String, val content: @Composable (ScreenScope, JsonObject) -> Unit)
```

A full screen above the bottom bar and mini player. You can open it in three ways:

- from a `NavEntry`;
- with `ctx.ui.open("id", args)` or `scope.ui.open(...)`;
- from another plugin, with `ui.openPlugin(pluginId, "id", args)`.

Some rules:

- **Top bar.** Rockbox doesn't add a top bar. Draw your own with `Scaffold` and `TopAppBar`, and use the padding it gives you, so content doesn't run under the status bar.
- **Back.** A screen opened from a tab needs no back button. A screen opened any other way should show one that calls `scope.back()`, or `BackButton(scope::back)` from the UI kit. The system back gesture works either way.
- **Arguments.** `args` is the JSON object you passed to `open`, or empty.
- **State.** `viewModel()` and `rememberSaveable` work and survive rotation. ViewModels are scoped to the screen's place in Rockbox's back stack.

## HomeSection

```kotlin
data class HomeSection(val id: String, val title: String, val order: Int = 100, val content: @Composable (SlotScope) -> Unit)
```

A block on Home. Sections are placed after "On this phone" and "Jump back in", and before the active source's shelves, sorted by `order`. The built-ins use 10 (Navidrome's Listening now) and 20 (Mixes' Made for you).

- Draw your own heading. `SectionTitle(title)` from the UI kit matches Rockbox's.
- Draw nothing (emit no UI) when you have nothing to show.
- Use horizontal padding of 16 dp, like the other sections.

Home sections are hidden while Rockbox is offline.

## Action

```kotlin
data class Action(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val placements: Set<Placement>,
    val appliesTo: (Item) -> Boolean = { true },
    val run: suspend (ActionScope, List<Item>) -> Unit,
)

enum class Placement { SONG_MENU, ALBUM_MENU, ARTIST_MENU, PLAYLIST_MENU, NOW_PLAYING }
```

An entry in a menu, listed after Rockbox's own entries.

- `appliesTo` is called for each item before the menu shows, so keep it fast and free of I/O.
- `run` gets the chosen items and runs with a 60-second time limit. Use `scope.ui` to show a message or open one of your screens.

For example, to act only on songs from your own source:

```kotlin
appliesTo = { it is Track && it.id.source == "mysource" }
```

## Tab: Search and Library tabs

```kotlin
data class Tab(val id: String, val area: TabArea, val label: String, val order: Int = 100, val content: @Composable (SlotScope) -> Unit)

enum class TabArea { SEARCH, LIBRARY }
```

**Search tabs** sit next to "Library" on the Search screen. `scope.searchQuery` holds what the person typed. Collect it, and wait a moment (around 300 ms) before searching, so you don't search on every key press. Search tabs are hidden while Rockbox is offline. If all you return is a list of results, register a [`SearchProvider`](extensions.md#search-providers-and-acquirers) instead, and Rockbox draws the tab for you.

**Library tabs** sit after the active source's tabs and before "Downloaded" and "On this device".

## SettingsPage

```kotlin
data class SettingsPage(val id: String, val title: String, val summary: String = "", val content: @Composable (ScreenScope) -> Unit)
```

Listed on Rockbox's Settings screen, and opens as a full screen. Draw your own top bar with a back button that calls `scope.back()`. The UI kit has rows that match Rockbox's own settings: `SettingsHeader`, `SwitchRow`, `LinkRow`, `ChoiceRow` and `SliderRow`.

## Scopes

| Scope | Members |
|---|---|
| `ScreenScope` | `ui`, `back()` |
| `SlotScope` | `ui`, `searchQuery` |
| `ActionScope` | `ui`, `player` |

## Your own resources in composables

Use `pluginString(R.string.x)` and `pluginVector(R.drawable.y)`. Rockbox sets `LocalPluginResources` around every slot it draws for you.
