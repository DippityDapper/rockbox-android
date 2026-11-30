# Writing a Rockbox plugin

A plugin is an ordinary Android app. You build it, install it next to Rockbox, and tap **Trust** in Rockbox's Plugins screen. You don't need to send anything to the Rockbox project or wait for a release. Your plugin can:

- add a tab, a screen, a Home section, menu actions or a settings page;
- add a music source with its own sign-in;
- add a search provider or a way to get songs;
- provide lyrics, mixes or radio;
- record plays, handle shared links;
- offer a **Sync now** task.

Plugins can't change Rockbox's layout or theme. They draw only in the places (slots) every layout has, and they always use Rockbox's colors and type.

## Start from the template

`plugin-template/` is a complete standalone Gradle project. Copy it anywhere, outside this repository:

```sh
cp -r plugin-template ~/my-rockbox-plugin
```

Then change three things:

1. `namespace` and `applicationId` in `plugin/build.gradle.kts`;
2. the package of the Kotlin files;
3. `rockbox.entry` in `AndroidManifest.xml`, so it points at your plugin class.

The template depends on the SDK as a Maven artifact, `app.dippd.rockbox:sdk:1.0.0`. Until the SDK is published to a public repository, publish it from a Rockbox checkout to your machine's Maven cache:

```sh
./gradlew :sdk:publishToMavenLocal :sdk-okhttp:publishToMavenLocal
```

Build and install the plugin:

```sh
./gradlew :plugin:assembleRelease
adb install -r plugin/build/outputs/apk/release/plugin-release.apk
```

Rockbox notices the install while it runs. Open **Settings → Plugins**, check the fingerprint and tap **Trust**.

## What makes an app a plugin

**The manifest.** It has one exported activity with the intent action `app.dippd.rockbox.PLUGIN`. The template's `OpenInRockbox` activity simply opens Rockbox. The `<application>` element carries three pieces of metadata:

```xml
<meta-data android:name="rockbox.entry" android:value="com.example.rockboxplugin.ExamplePlugin" />
<meta-data android:name="rockbox.sdk.major" android:value="1" />
<meta-data android:name="rockbox.sdk.minor" android:value="0" />
```

`rockbox.entry` names a class with a public no-argument constructor. The class implements either:

- `Plugin`, for one plugin, or
- `PluginBundle`, whose `plugins()` returns several plugins from the same app. Quarry does this: each of its parts can be turned on and off on its own.

**Updates (optional).** Two more pieces of metadata let Rockbox update your plugin from your GitHub releases:

```xml
<meta-data android:name="rockbox.update.github" android:value="you/your-plugin" />
<meta-data android:name="rockbox.update.asset" android:value="^your-plugin-[0-9]" />
```

- `rockbox.update.github` is the repository, `owner/name`.
- `rockbox.update.asset` is a regular expression for the APK's file name in a release.
- Tag each release `v` plus your `versionName`, for example `v1.2.0`. Rockbox compares it with the installed version and ignores drafts and pre-releases.
- Rockbox installs the download only if it's the same app, has a higher `versionCode` and is signed with the same key as the copy on the phone.
- People choose under **Settings → Updates** whether your plugin updates on its own. Without this metadata the page says your plugin "Updates outside Rockbox", and people update it the way they installed it.

**The build:**

- Depend on the SDK with `compileOnly`, never `implementation`. Rockbox provides the SDK classes at runtime.
- Set `kotlin.stdlib.default.dependency=false` in `gradle.properties`, so Kotlin isn't packed into your APK.
- Use the same Kotlin and Compose versions as the Rockbox release you target. For SDK 1.0 that is Kotlin 2.3.21 and Compose BOM 2026.11.01.
- Don't use function references (`::signIn`, `vm::save`, `Double::plus`); write a lambda instead (`{ signIn() }`, `{ vm.save(it) }`, `{ a, b -> a + b }`). On Android 11 and older, a function reference in a plugin APK can call itself until Rockbox crashes. Rockbox's own build refuses them in its plugins.

**Shared libraries.** These come from Rockbox, so don't bundle them:

- Kotlin, kotlinx (coroutines, serialization)
- AndroidX, including Compose, Material 3, icons, activity-compose and lifecycle/viewmodel-compose
- Coil
- OkHttp and Okio

Anything else you need (Retrofit, a parser, an SDK for some service) goes in with `implementation` and is loaded from your APK.

**Classes that are off limits.** Rockbox's own classes (`app.dippd.music.*`) are refused at runtime. Use only what the SDK offers.

## The plugin class

```kotlin
class ExamplePlugin : Plugin {
    override val info = PluginInfo(
        id = "example",
        name = "Example",
        summary = "What it does, in one line.",
        version = "1.0",
        usesNetwork = false,
    )

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        registry.slot(Slot.HomeSection(id = "home", title = "Hello") { Text("Hi from a plugin") })
    }

    override fun onDestroy() {}
}
```

The `PluginInfo` fields:

- **`id`**: unique and stable. Settings, secrets and files are stored under it, so don't change it between versions.
- **`requires`**: other plugins this one needs. Quarry's parts require `quarry`, which requires `navidrome`. Your plugin loads only when they are on.
- **`usesNetwork`** and **`outsideServices`**: these show in the Trust dialog. Be honest; people decide to trust you based on them.

`onCreate` runs on the main thread. Register everything there and return quickly. Start slow work in `ctx.scope`, which is cancelled when the plugin is unloaded. It runs on the main thread, so switch to `Dispatchers.IO` for disk and network work, and use `suspend` functions. `onDestroy` runs when the plugin is turned off, updated or removed.

## What you can register

| Call | What it adds | Reference |
|---|---|---|
| `slot(Slot.NavEntry)` | a tab in the bottom bar that opens one of your screens | [slots](sdk/slots.md) |
| `slot(Slot.Screen)` | a full screen, opened from a tab, an action or `ui.open` | [slots](sdk/slots.md) |
| `slot(Slot.HomeSection)` | a section on Home | [slots](sdk/slots.md) |
| `slot(Slot.Action)` | an entry in song, album, artist or playlist menus, or on Now playing | [slots](sdk/slots.md) |
| `slot(Slot.Tab)` | a tab in Search or Library | [slots](sdk/slots.md) |
| `slot(Slot.SettingsPage)` | a page under Settings | [slots](sdk/slots.md) |
| `source` | a music library: browse, search, stream, download, likes, playlists | [sources](sdk/sources.md) |
| `connectionType` | a kind of server people can add under Settings › Servers, with your sign-in screen | [sources](sdk/sources.md) |
| `lyrics` | lyrics for songs | [extensions](sdk/extensions.md) |
| `playListener` | told when a song starts and when it counts as played (scrobbling) | [extensions](sdk/extensions.md) |
| `mixes`, `radio` | mixes for Home and song or artist radio | [extensions](sdk/extensions.md) |
| `search`, `acquirer` | outside search results and a way to get a song from them | [extensions](sdk/extensions.md) |
| `share` | handle text or links shared to Rockbox from other apps | [extensions](sdk/extensions.md) |
| `sync` | a task with a **Sync now** button, optionally on a schedule | [extensions](sdk/extensions.md) |
| `service` | a named call other plugins can make | [extensions](sdk/extensions.md) |
| `notices` | short cards at the top of Home for things the person needs to fix, like an expired sign-in | [extensions](sdk/extensions.md) |

What `PluginContext` gives you (settings, secrets, files, the player, the library, history, network state and the UI) is described in [the context reference](sdk/context.md). The ready-made composables (artwork, loading and error boxes, settings rows) are in [the UI kit](sdk/ui-kit.md).

## Talking to other plugins

Plugins never link to each other's code. One plugin registers a named service, and another calls it with JSON:

```kotlin
registry.service("example.greet/1") { request ->
    buildJsonObject { put("text", "Hello, ${request["name"]?.jsonPrimitive?.content}") }
}

val answer = ctx.services.call("example.greet/1", buildJsonObject { put("name", "Rockbox") })
```

Put the version in the name (`/1`). If you have to change the request or the answer, register `/2` next to `/1`. The services that ship with Rockbox are documented in [contracts](contracts/navidrome.md); Rockbox itself answers a few too ([contracts/rockbox.md](contracts/rockbox.md)), such as asking it to check for updates.

## Resources

Your own strings and drawables work as usual:

- Outside composables: `ctx.android.resources.getString(R.string.x)` and `ctx.android.resources.vector(R.drawable.y)`. `ctx.android` is a context for your APK.
- Inside composables: `pluginString(R.string.x)` and `pluginVector(R.drawable.y)`.

Don't use `stringResource` or `painterResource` in plugin composables. They read Rockbox's resources, not yours.

## Rules Rockbox enforces

- **Trust.** A plugin signed with a key other than Rockbox's stays off until the person trusts it. If you sign an update with a different key, it is untrusted again. Keep your signing key safe.
- **Versions.** A plugin built for a newer SDK minor than the installed Rockbox isn't loaded. The Plugins screen says it needs a newer Rockbox.
- **Time limits.** Calls into your plugin run with a time limit, 60 seconds for most calls. Don't block. Use `suspend` functions and `Dispatchers.IO`.
- **Crashes.**
  - An exception thrown from a source, provider, action, task or service is caught and shown as a message, and Rockbox keeps running. So is one from a coroutine in `ctx.scope`.
  - A crash in your composables or on a thread you started ends Rockbox. It is traced back to your plugin.
  - If your plugin crashes Rockbox twice within 24 hours, Rockbox turns it off and says why. The person can turn it back on.
- **Safe mode.** Rockbox can start with every outside plugin off. Make sure your plugin works after being off for a while.

## Being a good plugin

- Plugin code runs inside Rockbox's process. It can do anything Rockbox can, and the person trusted you with that. Ask before contacting an outside service, and say so in `outsideServices`.
- Keep secrets in `ctx.secrets` (encrypted) or in a connection's secrets, never in settings or files.
- Don't print tokens or passwords to logcat.
- Use `ctx.network` before doing network work, and work offline where you can.
- After you change something in a library, call `ctx.library.changed(id)`. That updates screens and keep-downloaded rules.
- Use the UI kit and Material 3 components, so your screens look like the rest of Rockbox in every theme.

## Testing

- Unit-test your logic on the JVM. The SDK types are plain Kotlin, and you can fake `PluginContext` and the other interfaces in tests. Add the SDK as `testImplementation` too.
- To try the plugin in Rockbox, install a debug build of Rockbox and your plugin on an emulator or phone. Rockbox logs plugin errors under the tag `PluginHost`:

  ```sh
  adb logcat -s PluginHost
  ```

## Examples in this repository

- `plugin-template/`: a tab, a Home section, a song action, a settings page and a Sync now task.
- `examples/hello/`: the loader's test plugin. It has its own strings, images and a ViewModel, a crash button, and flavors signed with another key or built for a newer SDK.
- `plugins/mixes/`: a mix provider and Home section built only from play history and library stats.
- `plugins/navidrome/`: a full music source with a connection type, lyrics, scrobbling, radio and services.
- `quarry/`: a plugin bundle with search providers, an acquirer, share handling, sync tasks, server events and many screens.
