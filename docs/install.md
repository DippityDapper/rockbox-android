# Installing Rockbox

Rockbox isn't in an app store. You install it once from this project's GitHub releases; after that it keeps itself and its plugins up to date (version 0.1.4 and newer).

## What to install

Each release has two files:

| File | What it is |
|---|---|
| `rockbox-<version>.apk` | Rockbox, the music player |
| `rockbox-quarry-<version>.apk` | The Quarry plugin: search, downloads and discovery from a Quarry server. Only needed if your server runs Quarry. |

Both are signed with the same key, so Rockbox trusts the Quarry plugin on its own.

## Installing

1. On your phone, open the [latest release](https://github.com/DippityDapper/rockbox-android/releases/latest) and download both APK files.
2. Open `rockbox-….apk`. Android asks you to allow installing apps from your browser or Files app; allow it and tap **Install**. If Play Protect warns about an unknown app, tap **Install anyway**.
3. Do the same for `rockbox-quarry-….apk`.

## Updates

Rockbox checks GitHub for a new release once a day. **Settings → Updates** lists Rockbox and each plugin:

- **Update automatically** is on for each of them unless you turn it off. New versions then install on their own as soon as Rockbox finds them: Rockbox first, then its plugins. When Rockbox updates itself it restarts, music that was playing carries on, and the plugins update right after. A plugin that needs a newer Rockbox waits until Rockbox has updated.
- With it off, Home says **Update available** and Settings → Updates shows the new version, each with an **Update** button. A plugin's page under Settings → Plugins has the same button and switch.
- **Check now** looks for a new release right away.
- With Quarry, your server also watches for new releases and tells Rockbox within about 15 minutes of one coming out.

What Android asks of you:

- **Once:** the first time Rockbox installs an update, Android asks you to let Rockbox install apps ("Allow from this source"). Until then updates are found but not installed.
- **Once per plugin installed some other way:** Android only installs updates without asking when the app doing it installed the app in the first place. A plugin you installed from your browser asks once; after Rockbox has updated it, later updates are quiet.
- **Every update on Android 11 and older:** these versions of Android always ask. Rockbox shows a notification; tap it to finish.

When Rockbox updates itself while you're using it, it closes for a moment and opens again by itself. On Android 11 and older Android doesn't allow that, so a notification pops up instead: tap it to open the new version. After an update in the background you just get a quiet notification. Google Play Protect may also offer to scan each new version before it installs; that's Android's own prompt.

Versions before 0.1.4 can't update themselves: install 0.1.4 or newer by hand once.

## Obtainium (optional)

[Obtainium](https://github.com/ImranR98/Obtainium) can also install and update Rockbox: **Add app** with `https://github.com/DippityDapper/rockbox-android` and the APK filter `^rockbox-[0-9]`, then again with `^rockbox-quarry`. You don't need it any more; if you keep it, turn off **Update automatically** in Rockbox or remove the apps from Obtainium, so that only one of them updates Rockbox.

## Signing in

Open Rockbox and add a connection:

- **With Quarry:** the Quarry server address and your Navidrome username and password. This sets up the Navidrome connection too.
- **Navidrome only:** the Navidrome server address and your username and password.

Navidrome 0.64 and newer share a dated record of every play from every player. If Rockbox was signed in before version 0.1.14, Home asks you to sign in to Navidrome once more so Listening stats can count your other players by date. Rockbox renews that sign-in whenever it's used; if the app isn't opened for two days, it asks again.

Rockbox never stores your password; it keeps the token your server gives it.

Upgrading Navidrome to 0.64 or newer changes most song and playlist ids. Rockbox 0.1.15 and newer notice the change and move downloads, keep-downloaded rules, plays, likes and the saved queue to the new ids by themselves, so nothing is downloaded again. Update Rockbox on every phone before you upgrade Navidrome.

## Choosing features on each phone

With Quarry, **Settings → Quarry → On this phone** turns features off on that phone only: each source (a source that's off is used neither for search nor for recommendations), uploads, fixes, lyrics from LRCLIB, discovery and Listen together. Your other phones and other people on the server keep their own choices.

A source that's off there also disappears from the source chips at the top of the **Discover** tab. The chips only narrow what Discover shows among the sources that are on.

Under **For everyone on the server**, admins decide what the server allows. Something turned off there is off on every phone. To remove online search and the Downloads tab from a phone completely, turn off **Quarry downloads** under **Settings → Plugins**.
