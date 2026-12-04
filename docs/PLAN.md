# NoteCard Home: the plan

NoteCard Home is a personal launcher: half a Pixel-style home screen, half NoteCard, always
wearing NoteCard's theme. This is the plan agreed on 3 December 2026. It ships as **one big
release** when it's done; until then work happens on the `big-update` branch, and every push there
builds a test APK (Actions → the run → Artifacts) without publishing a release.

## The NoteCard page

Swipe right from the first home page.

- **The cat**, with a whole body, drawn per theme and dressed for it (Santa hat, mop-top, boa…).
  It idles and wanders (sits, stretches, washes, naps, walks across), purrs when petted, looks at
  you when tapped, perks up and watches when a card comes near, is happy on a save and squints at a
  wrong password.
- **No card open:** the cat, your stats (streak, saves, achievements) and the card cat if adopted.
- **The theme's own button** (altar, aquarium, snake…) for themes that have one.
- **Hold a card to the phone** while this page is showing and it opens **right on the page**:
  unlock (password or fingerprint), read, search, edit, pin, save, friends, plugins and games.
  **Backups** hand over to the NoteCard app.
- **Reader mode only while this page is showing**, so tap-to-pay works everywhere else.
- **Auto-lock** a few minutes after the screen turns off (time set in settings): the card closes
  and is cleared from memory.
- **Shared with the NoteCard app:** achievements, card names, stats and the card cat (through
  NoteCard's home bridge). Fingerprint unlock keeps its own Keystore-encrypted password copy,
  the same way NoteCard does (Android keystores can't be shared between apps).

## Themes

- **One theme setting**, shared with NoteCard: change it in either and both change.
- **The theme's drifting scene** over the wallpaper, switchable per theme.
- **The top of the home screen** is theme-specific.
- **Fully different layouts**, first for:
  - **Riced:** a waybar (time, battery, wifi, workspaces = pages) and app tiles with gradient
    borders.
  - **Old School:** apps as items in a stone inventory grid.
  - **Furtiger Aero:** a glass dock with bouncing orb icons, desktop gadgets (clock, the cat),
    the bubbly sky with bubbles that pop when tapped.
- **Every other theme:** the Pixel layout, themed (colours, fonts, panels, scene, cat), plus the
  theme's own button on the NoteCard page.

## The launcher

- **Drawer:** the Pixel A–Z grid.
- **Icons:** themed per NoteCard theme, icon packs, or normal (your choice).
- **Widgets:** any app's (pick, place, resize), plus NoteCard's own.
- **Notification dots**, in the theme's accent colour (opt-in notification access).
- **Gestures:** swipe down for notifications; swipe right for the NoteCard page.
- **Search:** apps and settings; note titles while a card is unlocked; the web with Brave (Enter);
  and commands:
  - phone controls: `wifi`, `bt`, `flashlight`, `dnd`, `brightness`
  - quick tools: `calc 2+2`, `timer 10m`, `convert 2 cups to ml`
  - NoteCard: `theme worship`, `note "text"`, `friends`, `pet the cat`
  - launcher: `reload`, `edit layout`, `export`, `settings`
- **Battery:** full animation normally; scenes and the cat hold still in battery saver.
- **Settings** look like NoteCard's (themed panels, the cat).

## Not wanted

- No popups or nags (NoteCard 4.2's calm tone: say things once, quietly).
- No Google-style search bar.
- No auto-adding new apps to the home screen.

## Needs a NoteCard update (separate pull request in the NoteCard repo)

A **home bridge** in NoteCard: a ContentProvider that only apps signed with NoteCard's key can
use. It shares the theme (read and write) and the phone-side data the two apps have in common:
achievements, card names, stats and the card cat. Never anything from a card's notes. NoteCard
keeps working exactly as before without the launcher.

Open question for friends: a friend's note is sealed with your identity key, which lives in
NoteCard's keystore and can't be read by another app. Leaving notes from the launcher will
either ask NoteCard to seal them through the bridge, or open NoteCard for that step.

## Order of work

1. **Done:** the Pixel-style basics (grid, dock, drawer, folders, menus, drag and drop, Brave
   search, layout backups), NoteCard's themes and art built straight from the NoteCard repo (git
   submodule), and widgets including NoteCard's.
2. **Done:** the NoteCard page with the full-body cat (drawn and dressed per theme), stats, the card
   cat and a friend's note waiting; reader mode only while it shows (a tapped card opens in the
   NoteCard app for now); swipe down for notifications; no nags, no auto-adding apps.
3. **Done:** NoteCard's home bridge (cartoonie/notecard #22): the shared theme and the stats.
4. **Done, waiting to merge (cartoonie/notecard #23):** cards open right on the NoteCard page with
   NoteCard's own screens, in the same theme; achievements, card names, stats, the card cat,
   settings and theme games are pulled from NoteCard before and sent back after; friends and
   backups hand over to the NoteCard app; auto-lock after the screen's been off (Home settings →
   Lock the card). Home settings rebuilt in NoteCard's own style.
5. **Done:** notification dots (opt-in, theme accent), app icons normal / themed / icon packs
   (ADW and Nova), search commands (calc, convert, timer, phone controls, theme, note, pet the
   cat, reload, settings…) and note titles from the open card.
6. The Riced, Old School and Aero layouts, theme-specific tops, themed settings.
7. Battery-saver stillness everywhere, the manual checklist on a real phone, then the one big
   release.
