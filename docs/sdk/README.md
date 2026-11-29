# Rockbox plugin SDK

Package `app.dippd.rockbox.sdk`. Maven coordinates: `app.dippd.rockbox:sdk` and `app.dippd.rockbox:sdk-okhttp`.

| Page | Covers |
|---|---|
| [context.md](context.md) | `Plugin`, `PluginInfo`, `PluginContext` and everything it gives you |
| [slots.md](slots.md) | adding UI: tabs, screens, Home sections, actions, Search and Library tabs, settings pages |
| [sources.md](sources.md) | items and ids, music sources, connections and sign-in |
| [extensions.md](extensions.md) | lyrics, plays, mixes, radio, search providers, acquirers, sharing, sync, services |
| [ui-kit.md](ui-kit.md) | ready-made composables and helpers |

Start with [the plugin guide](../plugin-guide.md) if you haven't built a plugin yet.

## Versions

The SDK version has a major and a minor number. Rockbox 1.x ships SDK 1.0.

- **Minor bumps only add.** They add new interfaces, new slot types and new members that have defaults. A plugin built for 1.0 keeps working on every 1.x Rockbox.
- **A plugin declares the version it was built for** in its manifest (`rockbox.sdk.major`, `rockbox.sdk.minor`). Rockbox loads it if the major matches and the plugin's minor is not newer than its own.
- **A major bump may break things.** Plugins for the old major are listed as needing an update.
- `RockboxSdk.major` and `RockboxSdk.minor` tell your code which SDK the running Rockbox has. Use them before calling something added in a later minor.

Plugins should keep the Kotlin and Compose versions of the Rockbox release they target, because those classes come from Rockbox at runtime.

## What the SDK never exposes

Media3, Room, WorkManager, navigation and DataStore stay inside Rockbox. Plugins get what they need through SDK interfaces:

- `PlayerControl` instead of the player;
- `SyncTask` with a `Schedule` instead of WorkManager;
- `PluginSettings` instead of DataStore;
- slots and `HostUi.open` instead of navigation.
