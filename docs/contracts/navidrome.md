# Services provided by built-in plugins

Other plugins can call these with `ctx.services.call(name, request)`. Requests and answers are JSON objects.

## Navidrome plugin (`navidrome`)

### `navidrome.connect/1`

Adds a Navidrome connection, or replaces one, from credentials another plugin already has. Quarry uses it so one sign-in sets up both connections. No password is passed. The caller supplies Subsonic token credentials (salt and token) that its server handed out.

Request:

| Field | Required | Meaning |
|---|---|---|
| `url` | yes | Navidrome base URL, for example `https://music.example.org` |
| `username` | yes | account name, shown in the connection summary |
| `salt` | yes | Subsonic auth salt |
| `token` | yes | Subsonic auth token, `md5(password + salt)`, computed by whoever had the password |
| `subsonicUsername` | no | the Subsonic user, if it differs from `username` |
| `name` | no | the connection's display name (default: the host name) |
| `id` | no | an existing connection id to replace |

Answer: `{"id": "<connection id>"}`

### `navidrome.updateCredentials/1`

Replaces the stored credentials of an existing connection, for example after a token refresh on the caller's side.

Request:

| Field | Required | Meaning |
|---|---|---|
| `id` | yes | connection id |
| `username` | no | new Subsonic user |
| `salt` | no | new salt |
| `token` | no | new token |

Fields left out keep their old value. Answer: `{}`, or no answer if `id` is missing.

## Writing your own

Document every service you register the same way: name with version, request fields, answer fields, and what happens on failure. Put this in your plugin's README, so other plugin authors can find it.
