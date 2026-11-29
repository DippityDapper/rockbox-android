# Services Rockbox itself provides

Rockbox answers these service calls itself, so any plugin can use them with `ctx.services.call(...)`. `ctx.services.has(name)` is true for them on Rockbox 0.1.7 and newer.

## `rockbox.updates.check/1`

Asks Rockbox to look for updates now instead of waiting for its daily check. Call it when your server or service learns that a new Rockbox or plugin release is out. Quarry does this when its server sends a `client_update` event.

Request (all fields optional, for logs only):

```json
{"version": "0.1.7", "from": "quarry"}
```

Answer:

```json
{"available": ["Rockbox 0.1.7", "Quarry for Rockbox 0.1.7"]}
```

- Rockbox checks GitHub itself and installs only what passes its usual checks (same app, newer, same signing key), so the call can't make it install anything else.
- Updates set to install automatically are put in soon, the same way the daily check does it. The others show as "Update available".
- Calls less than a minute apart are answered without checking again.
