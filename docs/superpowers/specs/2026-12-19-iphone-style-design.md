# iPhone style for Fluid — design

2026-12-19 · approved by the user in chat

## Why

The user tried iDroid (real iOS 27 in an app) on their Galaxy Z Fold 7. It ran hot and slow and did
not react to folding. What they want is the **real iPhone look**, smooth, on this phone. Fluid is
their own Compose launcher for the Fold, so the look gets built natively there: full speed, their
Android apps, and a layout that knows about the two screens.

## Goals

- A switch, **Settings → Look → "iPhone style"** (off by default). On: the home becomes an iPhone
  Home Screen. Off: Fluid exactly as today (text clock, right dock, Orbits, Halo).
- Looks like a real iPhone at a glance: colourful app icons in the iOS rounded-square shape with labels,
  a 4-wide grid in swipeable pages, page dots, a "Search" pill, a frosted 4-app dock, two small widgets.
- Same layout on both screens. On the inner screen it is the same page **scaled up** (bigger icons and
  widgets, nothing rearranged) — the user picked "C · Bigger iPhone" over an iPad layout and a two-page book.
  Folding/unfolding animates the size change rather than jumping.
- iOS gestures: tap zooms the app open from its icon; long-press → jiggle mode to drag icons between
  slots, pages and the dock; swipe down → Spotlight-style search; swipe right from page 1 → widgets.

## Non-goals (v1)

- Control Center (a launcher can't toggle Wi-Fi/Bluetooth itself), folders, App Library.
- Weather widget: Fluid has no INTERNET permission and keeps it that way.
- Restyling the drawer/search results in iPhone style. Spotlight reuses Fluid's existing drawer search.
- Apple's own icons, fonts or wallpapers. Icons are the apps' own; text is the system sans.

## Anti-goals

- Anything that changes Fluid's normal mode when the switch is off.
- Jank. Page swipes, jiggle and unfold must stay within frame budget on the phone (120 Hz inner).
- Accidental launches while swiping pages or dragging in jiggle mode.

## Approaches considered

1. **A mode inside Fluid (picked).** Reuses Apps (list, launching, clip-reveal), Store, the drawer's
   search, Agenda, the widgets page, blur. Normal mode stays untouched behind the switch.
2. A new launcher app: would rebuild all of the above for no gain.
3. Restyle Fluid's existing home (Halo → colour, dock moved): loses the home the user likes, no way back.

Inner-screen layout options shown as mockups (docs: `.superpowers/brainstorm/.../inner-layout-v2.html`):
A iPad, B two pages like a book, **C bigger iPhone (picked)**.

## Design

### Switch and state
- `Store.iphone` bool, default false. Settings → Look toggle "iPhone style" ("Your apps as an iPhone Home
  Screen"). Halo and Orbits toggles keep their values; iPhone mode ignores Halo for its own icons.
- `Store.iosPages: List<List<String>>` (app keys per page, ≤ slots per page, row-major) and
  `Store.iosDock: List<String>` (≤ 4 keys). Same JSON `Pref` pattern as `favorites`.
- First switch-on seeds: dock = first 4 of `Store.favorites` (else phone/messages/browser/music if they
  resolve); pages = every other visible app, most-launched first (`Store.launches`), page 1 after its widgets.
- Reconcile on every `Apps.all` change: drop keys no longer installed or now hidden; append newly
  installed apps to the first page with room from the end (iOS behaviour).
- `Store.iosRemoved: Set<String>`: apps removed from the Home Screen (still in search/drawer).
  *(Builder's call)* In iPhone mode the drawer's long-press "Add to home / Remove from home" edits
  `iosPages`/`iosRemoved` instead of `favorites`: add = drop from `iosRemoved`, append like a new install.
- *(Builder's call)* Keys allowed on the iPhone home and dock: apps (`a|`) and pinned shortcuts (`s|`).
  Split pairs (`p|`) are skipped in v1 (they stay in Fluid mode's dock). Reconcile drops `a|` keys not in
  `Apps.all`; `s|` keys are dropped only when their shortcut no longer resolves. Pins made while the mode
  is on (PinActivity) land on the iPhone home as well as `favorites`.
- *(Builder's call)* iPhone mode always draws over the wallpaper (white labels, frosted dock), whatever
  `Store.theme` says; the theme setting still applies to Fluid mode, the drawer and the widgets page.

### Home layout (`IPhone.kt`, new)
- Replaces `HomePane` when `Store.iphone` is on; `WidgetsPane`, `Drawer`, `FrostedGlass`, picker, dialogs
  stay as they are. Same single composition for both screens.
- Status bar shown. Grid: **4 columns × 6 rows** per page on both screens. Page 1 starts with a widget row
  that takes 2 rows (two square small widgets side by side), so it holds 16 apps; other pages 24.
- Sizes come from the screen: column width = usable width / 4; icon = min(colW × 0.62, rowH × 0.66);
  label 12 sp-ish scaled with the icon, white with a soft shadow, one line, ellipsized. The inner screen
  therefore gets bigger icons automatically. Size changes on fold/unfold animate (spring) instead of snapping.
- Below the grid: page dots when > 1 page, or the "⌕ Search" glass pill on page 1 like iOS 26 (pill
  shows on every page; dots replace it while swiping). Then the dock: frosted rounded rect inset 8–12 dp,
  4 icons no labels, same icon size as the grid.
- Pages are a horizontal pager with iOS-like spring settle and rubber-band at the last page.
  Swipe right on page 1 goes to the existing widgets page (`ui.page`), so the widgets page becomes
  iOS's "Today" view. Fluid's swipe-left pull (camera/phone) is off in iPhone mode.

### Icons
- Colour icons cut to the iOS squircle (continuous-corner superellipse, not a plain rounded rect).
  Adaptive icons: background + foreground layers filling the squircle. Legacy icons: centred at ~80% on
  white. Cached per key/size like `Apps.icons`; a separate cache so Halo/drawer icons aren't disturbed.
- **Risk:** the phone has a Theme Park icon pack applied (white line icons, "BlackLine"). `getIcon()` on
  Samsung returns the themed icon. Try loading the app's own icon resource from its package resources;
  verify on the phone. If the theme still wins, ship anyway and tell the user (they can switch the theme).

### Widgets (page 1, drawn by Fluid)
- **Calendar** (iOS small calendar style): white card, weekday in red caps, big date, next event today or
  "No events today", from `Agenda.next`. Without calendar permission: tap asks for it. Tap → calendar app.
- **Batteries**: dark glass card, ring showing battery %, bolt when charging (BatteryManager / the
  battery sticky broadcast already used for the glance). Tap → Samsung battery page (as the glance does).

### Gestures
- Tap icon → `Apps.launch(view, key, bounds)` (existing clip-reveal zoom from the icon's bounds).
  Press-down dims the icon (iOS).
- Swipe up anywhere: system home gesture area aside, opens Fluid's drawer as today.
- Swipe down on the grid → Spotlight: open the drawer with the keyboard up (`openDrawer` +
  `wantKeyboard = true`). Tap Search pill does the same. (Fluid's swipe-down-for-shade stays a setting;
  in iPhone mode swipe down = search, like iOS.)
- Double-tap lock keeps working.
- Long-press an icon → short menu (Edit Home Screen, Remove from Home Screen, App info / uninstall via
  existing helpers) and, if the finger moves, straight into jiggle mode carrying that icon (iOS behaviour).
  Long-press empty space → jiggle mode.
- **Jiggle mode:** every icon wiggles (small rotation, random phase); a "−" badge removes from the Home
  Screen (or uninstall, with confirm); drag an icon to reorder (others shift to make room), drop into
  the dock (max 4; a full dock swaps: the replaced dock icon goes to the dragged icon's old slot), drag out of the dock, hold at the left/right edge ~0.6 s to flip
  pages, dragging past the last page makes a new page; dropping on a full page pushes its last icon onto the
  next page, cascading, creating a page at the end if needed (iOS); empty pages are deleted on exit. "Done" pill top
  right, Home key, or tap empty space exits. Widgets row stays fixed in v1.

### Testing
- Pure layout logic in a small object (seeding, reconcile, move/reorder, dock swap, page overflow,
  empty-page cleanup) with one `IPhoneTest.kt` in the existing JVM unit-test style.
- Verify on the "fold" emulator (cover + `adb emu unfold`), then on the phone over adb: screenshots of
  both screens, an unfold, jiggle drag, gfxinfo janky-frames on page swipes.

## Left to the builder
Exact spring constants, wiggle amplitude, label font size, squircle exponent, dock blur radius, how the
pager is implemented (HorizontalPager vs Fluid's own Motion), file split beyond `IPhone.kt`.
