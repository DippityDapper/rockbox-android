# UI kit

Package `app.dippd.rockbox.sdk.ui`. These composables match Rockbox's own screens. Using them keeps your plugin consistent with the rest of the app in every theme.

## Images

| Composable | Use |
|---|---|
| `ArtworkImage(artwork, size = 48.dp, pixels, shape)` | Artwork from any source, through Rockbox's cache and saved covers. `pixels` defaults to the size on screen (at least 300). Shows a music-note placeholder. |
| `UrlImage(url, size = 48.dp, shape)` | A plain image URL, for example a search result's thumbnail. |

## Rows

| Composable | Use |
|---|---|
| `TrackRow(track, onClick, onLongClick, trailing)` | A song with artwork, title, artists and length. |
| `CollectionRow(collection, onClick, trailing)` | An album, artist, playlist or folder. |

To play songs from a row, call `ctx.player.play(tracks, index)`.

## States

| Composable | Use |
|---|---|
| `LoadingBox()` | a centered spinner |
| `ErrorBox(message, onRetry)` | an error with an optional "Try again" button |
| `EmptyBox(message)` | a centered message for empty lists |
| `Tag(text)` | a small label, like "HQ" or "Live" |
| `SectionTitle(text)` | a section heading with Rockbox's padding |
| `BackButton(onBack)` | the back arrow for a top bar |

## Loading data

```kotlin
val loader = rememberLoader("myplugin.albums") { api.albums() }
Loaded(loader) { albums ->
    LazyColumn { items(albums) { CollectionRow(it, onClick = { }) } }
}
```

- `rememberLoader(key) { … }` runs the block in a ViewModel, so the result survives rotation. Call `loader.reload()` to run it again. It cancels a load still running and uses the latest block.
- `Loaded` shows `LoadingBox` while loading, `ErrorBox` with retry on failure, and your content when ready.
- `loader.state` is a `StateFlow<LoadState<T>>` (`Loading`, `Ready`, `Error(message, cause)`). `cause` is the exception, for example a `SignInRequiredException` if you want to draw the states yourself.
- `Throwable.friendlyMessage()` turns exceptions into short plain sentences (network, timeout, unexpected answer, `Server error (502)`). It never shows parser text or class names.

Use a key that includes your plugin id and whatever the data depends on, for example `"myplugin.album.$id"`.

## Settings rows

For `Slot.SettingsPage` content:

| Composable | Use |
|---|---|
| `SettingsHeader(text)` | a group heading |
| `SwitchRow(title, checked, onChange, summary, enabled)` | an on/off setting |
| `LinkRow(title, summary, icon, onClick)` | opens something |
| `ChoiceRow(title, options, selected, onSelect)` | one choice from a list, shown as a scrolling dialog. A value not in the list shows as "Custom" |
| `SliderRow(title, value, range, label, onChange)` | a number in a range |

`BITRATES` is the list of quality choices Rockbox uses itself.

## Animations

People can turn animations off under **Settings → Appearance → Animations**, and Android's own "Remove animations" turns them off too. When they're off:

- Compose animations finish instantly, including `animate*AsState`, `AnimatedVisibility`, sheets and scrolling. You don't need to do anything for these.
- `LocalAnimationsEnabled.current` is `false`. Check it before running anything that isn't a Compose animation, such as a timer-driven effect, and skip it.

## Formatting

- `formatDuration(seconds)`, `formatDurationMs(ms)`: `3:25`, `1:02:03`
- `formatBytes(bytes)`: `4.2 MB`
- `formatTime(unixSeconds)`: a short local date and time
- `songCount(n)`: `1 song`, `12 songs`
- `fieldLabel(key)`: readable tag field names, `albumartist` → `Album artist`
- `JsonElement.display()`: a value as text, `Empty` when blank
