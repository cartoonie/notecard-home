# Changelog

All notable changes to NoteCard Home. Versions match `versionName` in `app/build.gradle.kts`; GitHub builds add their build number.

## [0.1] - 2026-12-03

### Added
- A 4-column home screen with pages, a dock of four, the date at the top (plus a city if you set one), folders with round Pixel-style previews, and the wallpaper behind everything (live wallpapers scroll with the pages).
- Long-press menus with the app's own shortcuts, App info, Rename, Remove, Add to dock and Uninstall; long-press empty space for Wallpaper and style and Home settings.
- Drag and drop: move icons, make folders by dropping one icon on another, add to the dock, drag to another page, or drop on Remove / App info / Uninstall.
- Swipe up anywhere for the app drawer: every app A to Z with a letter scroller, a search box, and suggestions from how often you open things (counted on the phone only).
- Search matches apps and settings shortcuts; Enter or "Search Brave" opens Brave Search in the Brave browser, or offers your default browser if Brave isn't installed.
- "Add to home screen" from other apps (pinned shortcuts).
- The layout is kept on the phone, backed up automatically whenever NoteCard Home updates, and can be exported, imported, restored or started over from Home settings.
- Every icon, panel and menu is guarded, and if the home screen can't start, a plain searchable list of your apps appears instead.
- Unit tests for the layout (including a random fuzz that checks no icon is ever lost), the layout file, JSON, Brave search, matching and usage.
- GitHub Actions: tests and an APK for every push, and a release with the APK for every push to `main`.
