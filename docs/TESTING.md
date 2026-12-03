# Testing

## Unit tests

JVM tests live in `app/src/test/java/dev/ethan/notecard/home/model/` and run on every build in GitHub Actions. They cover the launcher's pure Kotlin code (the `model` package has no Android imports), so they run without a phone or emulator.

| Test | What it checks |
|------|----------------|
| `HomeLayoutTest` | Adding fills the grid left to right and spills onto a new page; moves to free and taken cells; the dock; dropping an app on an app makes a folder in its place; dropping on a folder adds to it; folders never nest; taking the second-to-last app out of a folder turns it back into an app; uninstalling clears every page, the dock and folders (per profile); renames; repairing a broken layout; and a 2,000-step random fuzz that checks no icon is ever lost |
| `LayoutCodecTest` | The layout file round trip (folders, the dock, shortcuts, work-profile apps, quotes and emoji), rejecting files that aren't layouts, skipping item types from newer versions, repairing what it reads, dropping nested folders |
| `MiniJsonTest` | The small JSON reader and writer: every value type, escapes, round trips, broken input and absurd nesting |
| `BraveSearchTest` | The Brave Search address (spaces, `+`, `&`, `%`, accents, emoji), blank queries, plain web addresses opening as themselves, Brave installed or not, "always use my default browser", very long queries |
| `SearchMatchTest`, `UsageTest` | Ranking (exact, prefix, word, initials like "drg" for Deep Rock Galactic, substring), accents, settings keywords; usage counts fading over two weeks so new habits win |

Run them locally with:

```bash
gradle testDebugUnitTest
```

If a CI run fails at **Unit tests**, download the `test-report` artifact from that run and open `index.html`.

## Manual checklist

Run through this on a real phone (ideally a Pixel with gesture navigation) before a release.

**Setting it up**
1. Install NoteCard Home. Its icon opens Home settings. "Make it my home app" shows Android's home-app picker; pick it and press home: NoteCard Home appears. Turn it down twice and Android stops asking: the button then opens the Home app setting instead.
2. First run: the dock has your phone, messages, browser (Brave if installed) and camera apps; the bottom row of the first page has NoteCard and a few basics. A "Make NoteCard Home your home app" card shows until it's the home app or you dismiss it.
3. The wallpaper shows behind everything, including a live wallpaper, which follows the pages as you swipe. Status and navigation bar icons are readable on a light and a dark wallpaper.

**Home screen**
4. Swipe left and right between pages; the dots follow. Press home on a later page: back to page 1. Press home in an app: back to the page you were on.
5. Long-press an app: its shortcuts (Brave's "New tab", Phone's contacts…) appear above App info, Rename, Remove and Uninstall. Tap a shortcut: it opens. Long-press a shortcut row: it's added to the home screen.
6. Long-press an empty spot: Wallpaper and style, Home settings.
7. Drag an icon to an empty cell, to another page (hold it at the edge), to the dock, onto another icon (a folder appears in its place), onto a folder (it joins). Drop it on Remove, App info or Uninstall at the top. Drop it somewhere that isn't a cell: it goes back. No icon ever disappears.
8. Folders: the round preview shows up to four apps. Tap: the folder opens with its name; rename it there. Drag an app out: with one app left, the folder turns back into that app.
9. Rename an app; clear the name: the app's own name comes back.
10. Install an app: it appears on the first free spot (turn this off in Home settings). Uninstall one that's in a folder and the dock: every copy goes.
11. The date at the top is today's and changes at midnight; tap it for the calendar. Set a city in Home settings: it shows after the date. Clear it: hidden.
12. Another app's "Add to home screen" (for example a Brave bookmark): Android confirms, then the shortcut is on the home screen and opens the page.

**Drawer and search**
13. Swipe up anywhere on the home screen (on icons too): the drawer follows your finger and settles open or closed. Swipe down from the top of the list or press back: it closes. Gesture navigation's back and home both work.
14. A to Z with a letter bubble when you drag the scrollbar. Work-profile apps have their badge.
15. Open a few apps from the drawer, a few times each: they appear in Suggested, most-used first. Home settings → Clear the suggested apps empties the row.
16. Tap the search bar at the bottom of the home screen: the drawer opens with the keyboard up. Type "dr": apps, then "Search Brave for “dr”", then matching settings ("wifi" finds Wi-Fi, "brightness" finds Display). Tap an app, a setting, the Brave row. Enter searches Brave.
17. With Brave uninstalled: search offers your default browser; "Always" stops it asking (Home settings can turn that back off).

**Layout safety**
18. Home settings → Export layout: a `.json` file is saved. Change the layout, then Import that file: it's back. Import a random file: "That isn't a NoteCard Home layout file", nothing changes.
19. Update NoteCard Home (install a newer build): Home settings → Restore a backup lists a "before-<version>" backup.
20. Start over: confirm, and the home screen goes back to the first-run layout; the old one is in Restore a backup.

**Quality**
21. TalkBack: every icon reads its name (folders read their name and count), the dock and pages are announced, long-press is offered as "Options", and the drawer, menus and settings are all reachable. Touch targets are at least 48 dp.
22. Light and dark mode: the drawer, menus, folders and settings follow the phone. Text on the wallpaper turns dark on a light wallpaper.
23. Swiping pages and opening the drawer stay smooth with 200+ apps; icons never stutter in while you scroll after the first time.
24. Nothing goes online: Settings → Apps → NoteCard Home → Permissions shows no network access.
