# NoteCard Home

**An offline, Pixel-style home screen for Android, made for people who use [NoteCard](https://github.com/cartoonie/notecard) every day.**

No internet permission, no accounts, no analytics. Your layout stays on your phone.

<p>
  <a href="../../releases/latest"><b>⬇ Download the latest APK</b></a>
  &nbsp;·&nbsp;
  <a href="CHANGELOG.md">Changelog</a>
  &nbsp;·&nbsp;
  <a href="docs/TESTING.md">Testing guide</a>
</p>

---

## Features

- **Home screen**: 4 columns with pages, a dock of four, the date at the top (plus your city if you want it; there's no weather because it never goes online), and your wallpaper behind everything. Live wallpapers scroll with the pages.
- **Folders** with round, Pixel-style previews. Tap to open, rename in place.
- **Long-press** an app for its shortcuts, App info, Rename, Add to dock, Remove and Uninstall. Long-press empty space for Wallpaper and style and Home settings.
- **Drag and drop**: move icons, drop one on another to make a folder, drag to the dock or another page, or drop on Remove / App info / Uninstall at the top.
- **App drawer**: swipe up anywhere. Every app A to Z with a letter scroller, a search box, and a row of suggestions from how often you open things (counted on the phone only). Swipe down or press back to close it.
- **Search** matches apps and settings shortcuts. Press Enter or tap "Search Brave" to open Brave Search in the Brave browser, or your default browser if Brave isn't installed.
- **"Add to home screen"** from other apps (pinned shortcuts) works.
- **Your layout is safe**: kept on the phone, backed up automatically whenever NoteCard Home updates, and Home settings can export it to a file, import one, restore a backup or start over.
- **It doesn't fall over**: every icon, panel and menu is built separately, so one broken piece leaves a gap instead of a blank screen. If the home screen can't start, you get a plain searchable list of every app.
- Light and dark with the phone, Material You colours on Android 12+, TalkBack labels and big touch targets.

## Roadmap

1. **The launcher itself** (done).
2. **Widgets and notification dots** (milestone 1.5).
3. **Cards on the home screen**: hold a NoteCard card to the phone on the home screen and it opens right there, plus a notes widget and auto-lock.
4. **NoteCard's themes everywhere** and **custom icons** (icon packs, theme logos, your own pictures, themed icons).

## Install

1. Download `NoteCardHome-<version>.apk` from the [latest release](../../releases/latest) and open it.
2. Open **NoteCard Home** from your current launcher and tap **Make it my home app**.

To go back, pick Pixel Launcher (or any other) in Settings → Apps → Default apps → Home app.

Every release is signed with the same key and has a higher version code, so a newer APK installs over an older one and keeps your layout.

## Updates

Every change merged into `main` is built, tested and published on the [Releases](../../releases) page automatically. To get updates without checking, add this repository to [Obtainium](https://obtainium.imranr.dev/) (the repository needs to be public for that).

## Building from source

Requirements: JDK 17, Gradle 8.9 and the Android SDK (API 34).

```bash
gradle testDebugUnitTest   # unit tests
gradle assembleDebug       # APK in app/build/outputs/apk/debug/
```

GitHub Actions runs the tests and builds the APK for every push and pull request; pushes to `main` are published as a release numbered `0.1.<build>`. Builds are signed with the key in the `NOTECARD_KEYSTORE` and `NOTECARD_KEY_PASSWORD` repository secrets when those are set, and with `app/notecard.keystore` (NoteCard's key) otherwise.

No dependencies beyond the Android SDK: every view is built in code, with no AndroidX or Compose.

## Project structure

```
app/src/main/java/dev/ethan/notecard/home/
  HomeActivity.kt   the home screen: pages, dock, glance, gestures, drag and drop, search
  Drawer.kt         the swipe-up app drawer and search results
  Menus.kt          long-press menus, folders and dialogs
  Views.kt          icons, the cell grid, the pager and page dots
  Catalog.kt        installed apps and shortcuts (LauncherApps)
  Icons.kt          off-thread icon loading and the icon cache
  Store.kt          layout file, backups, settings, usage counts
  Home.kt           the shared launcher state and the first-run layout
  Safety.kt         Guard (catch per icon and panel) and the fallback home screen
  Look.kt           colours (system light/dark and Material You for now)
  HomeSettingsActivity.kt   Home settings, set-as-default, export, import and restore
  Receivers.kt      backup on update, "Add to home screen" from other apps
  model/            layout, layout file, Brave search, matching, usage    (pure Kotlin)
app/src/test/java/dev/ethan/notecard/home/model/   JVM unit tests
docs/TESTING.md                                     unit tests and the manual checklist
```

## Privacy

The launcher has no internet permission. It stores the layout (app names and positions), a few settings and how often you open each app, all in its own storage on the phone. Search hands your query to Brave or your browser; the launcher itself never sends anything anywhere.

## License

No license has been chosen yet, so all rights are reserved by the author.
