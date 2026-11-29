# Installing Rockbox

Rockbox isn't in an app store. You install it from this project's GitHub releases, and an app called Obtainium can keep it up to date for you.

## What to install

Each release has two files:

| File | What it is |
|---|---|
| `rockbox-<version>.apk` | Rockbox, the music player |
| `rockbox-quarry-<version>.apk` | The Quarry plugin: search, downloads and discovery from a Quarry server. Only needed if your server runs Quarry. |

Both are signed with the same key, so Rockbox trusts the Quarry plugin on its own.

## Easiest: Obtainium (gets updates too)

1. Install [Obtainium](https://github.com/ImranR98/Obtainium/releases) on your phone.
2. In Obtainium, tap **Add app** and paste `https://github.com/DippityDapper/rockbox-android`.
3. In **APK filter**, type `^rockbox-[0-9]` and tap **Add**. That's Rockbox.
4. Tap **Add app** again with the same link, this time with the APK filter `^rockbox-quarry`. That's the Quarry plugin.
5. Install both. Obtainium shows when there's an update and installs it over the old one, keeping your music and settings.

## By hand

1. On your phone, open the [latest release](https://github.com/DippityDapper/rockbox-android/releases/latest) and download both APK files.
2. Open `rockbox-….apk`. Android asks you to allow installing apps from your browser or Files app; allow it and tap **Install**. If Play Protect warns about an unknown app, tap **Install anyway**.
3. Do the same for `rockbox-quarry-….apk`.

To update by hand, install the newer files over the old ones.

## Signing in

Open Rockbox and add a connection:

- **With Quarry:** the Quarry server address and your Navidrome username and password. This sets up the Navidrome connection too.
- **Navidrome only:** the Navidrome server address and your username and password.

Rockbox never stores your password; it keeps the token your server gives it.

## Choosing features on each phone

With Quarry, **Settings → Quarry → On this phone** turns features off on that phone only: each source (a source that's off is used neither for search nor for recommendations), uploads, fixes, lyrics from LRCLIB, discovery and Listen together. Your other phones and other people on the server keep their own choices.

Under **For everyone on the server**, admins decide what the server allows. Something turned off there is off on every phone. To remove online search and the Downloads tab from a phone completely, turn off **Quarry downloads** under **Settings → Plugins**.
