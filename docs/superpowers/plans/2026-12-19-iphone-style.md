# iPhone Style Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Settings → Look "iPhone style" switch that turns Fluid's home into an iPhone Home Screen (colour squircle icons, 4×6 pages, Search pill, frosted dock, Calendar + Batteries widgets, jiggle editing), scaled up as-is on the inner screen.

**Architecture:** Pure board logic (`Springboard`, no Android types) holds pages/dock and every move rule, unit-tested on the JVM. `IPhone.kt` draws the home and replaces `HomePane` inside `Home()` when the switch is on; Fluid's own `homeGestures` drives page swipes via a new `ui.iosPage` Motion, so widgets page, drawer and blur keep working unchanged. Icons come from `IPhoneIcons.kt`, a separate cache from Halo/drawer icons.

**Tech Stack:** Kotlin, Jetpack Compose (BOM 2026.09), AGP 9.4, JUnit4 JVM tests. JDK `/opt/homebrew/opt/openjdk@21`; adb `/opt/homebrew/share/android-commandlinetools/platform-tools/adb`.

**Spec:** `docs/superpowers/specs/2026-12-19-iphone-style-design.md`

## Global Constraints

- Switch off ⇒ Fluid renders and behaves exactly as today (no change to `HomePane`, dock, gestures, Halo).
- No new permissions (no INTERNET). No new dependencies.
- Grid is 4 columns × 6 rows on both screens; page 1 holds 16 apps (widget row takes 2 rows), other pages 24; dock ≤ 4.
- Board keys: `a|…` apps and `s|…` pinned shortcuts only; `p|…` pairs never enter the board.
- iPhone mode always draws over the wallpaper (white labels + shadow, frosted dock) whatever `Store.theme` is.
- Copy: toggle "iPhone style", subtitle "Your apps as an iPhone Home Screen"; pill "Search"; jiggle exit pill "Done";
  menu items "Edit Home Screen", "Remove from Home Screen", "App info", "Delete App"; calendar empty "No events today".
- The repo has uncommitted earlier work (Orbits, Motion, Agenda, Calc, …) in the same files. **Do not commit during
  tasks.** One commit at the end, after the user says so.
- Build/test: `npm test` (= `./gradlew :app:testDebugUnitTest`), `npm run apk`, install with `adb -s <serial> install -r Fluid.apk`.

## Review Focus

1. An app on the dock or a page is uninstalled or hidden → its slot closes up, no blank tile, no crash (Task 1 `reconcileDropsGoneAndHidden`).
2. Turning the switch off and on again keeps the arrangement (board is only seeded when empty) (Task 1 `seedOnlyWhenEmpty`).
3. ~150 apps → correct page count, page 1 capped at 16, nothing duplicated (Task 1 `seedOverflowsPages`).
4. Fold/unfold or Home key during a jiggle drag → the dragged icon goes back to where it came from, never lost (Task 6 step "cancel").
5. A slow horizontal drag that ends mid-page, or a fast flick → settles to the right page; flick right on page 1 goes to widgets, not page −1 (Task 4 `settle*` tests).

---

### Task 1: Board logic (`Springboard`)

**Files:**
- Create: `app/src/main/java/app/fluid/launcher/Springboard.kt`
- Test: `app/src/test/java/app/fluid/launcher/SpringboardTest.kt`

**Interfaces:**
- Produces:
  - `data class Board(val pages: List<List<String>>, val dock: List<String>)` with `val isEmpty: Boolean` (no keys anywhere) and `fun all(): List<String>`.
  - `sealed interface Slot { data class Grid(val page: Int, val index: Int) : Slot; data class Dock(val index: Int) : Slot }`
  - `object Springboard`:
    - `const val COLS = 4; const val ROWS = 6; const val FIRST = 16; const val PER_PAGE = 24; const val DOCK = 4`
    - `fun cap(page: Int): Int` — `FIRST` for 0 else `PER_PAGE`
    - `fun seed(favorites: List<String>, apps: List<String>, launches: Map<String, Int>, fallbackDock: List<String>): Board` — dock = first 4 of `favorites` that aren't `p|` (topped up from `fallbackDock`), pages = remaining `apps` sorted by launches desc then original order, flowed by `cap`.
    - `fun reconcile(b: Board, apps: List<String>, alive: (String) -> Boolean, removed: Set<String>): Board` — drop keys where `!alive(key)` or in `removed`; append `apps` not already present and not in `removed` to the end (overflow into new pages); remove empty pages (keep ≥ 1).
    - `fun move(b: Board, key: String, to: Slot): Board` — rules below.
    - `fun remove(b: Board, key: String): Board`
    - `fun settle(pos: Float, velocity: Float, count: Int, flingPagesPerSec: Float = 1.2f): Int` — target page index.

Move rules (the algorithm the signature doesn't determine):
1. Note the origin slot of `key`; take it out (its page closes up).
2. `Grid(p, i)`: if `p == pages.size` append a new page. Insert at `min(i, page.size)`. While any page exceeds `cap`, push its last key to the front of the next page (create one at the end if needed).
3. `Dock(i)`: if dock has room, insert at `min(i, dock.size)`. If full (4) and the key came from the grid, the dock key at `i` goes back into the origin grid slot (swap); if it came from the dock, it's a plain reorder.
4. Finally drop empty pages (keep ≥ 1).

- [ ] **Step 1: Write the failing tests**

```kotlin
class SpringboardTest {
    private fun keys(n: Int, from: Int = 0) = (from until from + n).map { "a|0|app$it" }

    @Test fun seedOverflowsPages() {
        val b = Springboard.seed(emptyList(), keys(150), emptyMap(), keys(4))
        assertEquals(4, b.dock.size)
        assertEquals(16, b.pages[0].size)
        assertTrue(b.pages.drop(1).all { it.size <= 24 })
        assertEquals(b.all().size, b.all().toSet().size) // nothing twice
        assertEquals(150, b.all().size)
    }
    @Test fun seedDockFromFavoritesSkipsPairs() {
        val b = Springboard.seed(listOf("p|a||b", "a|0|app1", "s|0|chrome|x"), keys(10), emptyMap(), keys(4, 20))
        assertEquals(listOf("a|0|app1", "s|0|chrome|x", "a|0|app20", "a|0|app21"), b.dock)
        assertFalse(b.all().any { it.startsWith("p|") })
    }
    @Test fun seedOrdersByLaunches() {
        val b = Springboard.seed(emptyList(), keys(3), mapOf("a|0|app2" to 9), emptyList())
        assertEquals("a|0|app2", b.pages[0][0])
    }
    @Test fun seedOnlyWhenEmpty() { assertTrue(Board(listOf(emptyList()), emptyList()).isEmpty) }
    @Test fun reconcileDropsGoneAndHidden() {
        val b = Board(listOf(keys(3)), listOf("a|0|app9"))
        val r = Springboard.reconcile(b, keys(2), alive = { it != "a|0|app9" && it != "a|0|app2" }, removed = setOf("a|0|app1"))
        assertEquals(listOf(listOf("a|0|app0")), r.pages)
        assertEquals(emptyList<String>(), r.dock)
    }
    @Test fun reconcileAppendsNewInstallsAtEnd() {
        val b = Board(listOf(keys(16)), emptyList())
        val r = Springboard.reconcile(b, keys(17), alive = { true }, removed = emptySet())
        assertEquals(listOf("a|0|app16"), r.pages[1])
    }
    @Test fun moveWithinPageShifts() {
        val r = Springboard.move(Board(listOf(keys(3)), emptyList()), "a|0|app2", Slot.Grid(0, 0))
        assertEquals(listOf("a|0|app2", "a|0|app0", "a|0|app1"), r.pages[0])
    }
    @Test fun dropOnFullPageCascades() {
        val b = Board(listOf(keys(16), keys(24, 16)), emptyList())
        val r = Springboard.move(b, "a|0|app39", Slot.Grid(0, 0))
        assertEquals(16, r.pages[0].size)
        assertEquals("a|0|app15", r.pages[1][0]) // page 1's last pushed to the front of page 2
        assertEquals(40, r.all().size)
    }
    @Test fun fullDockSwapsIntoOriginSlot() {
        val b = Board(listOf(keys(3)), keys(4, 10))
        val r = Springboard.move(b, "a|0|app1", Slot.Dock(0))
        assertEquals("a|0|app1", r.dock[0])
        assertEquals(listOf("a|0|app0", "a|0|app10", "a|0|app2"), r.pages[0])
    }
    @Test fun dragPastLastPageMakesPageAndEmptyPagesGo() {
        val b = Board(listOf(keys(1), keys(1, 5)), emptyList())
        val r = Springboard.move(b, "a|0|app5", Slot.Grid(2, 0))
        assertEquals(listOf(listOf("a|0|app0"), listOf("a|0|app5")), r.pages) // old page 2 emptied and dropped
    }
    @Test fun settleSnapsAndFlings() {
        assertEquals(0, Springboard.settle(0.4f, 0f, 3))
        assertEquals(1, Springboard.settle(0.6f, 0f, 3))
        assertEquals(1, Springboard.settle(0.2f, 2f, 3))   // flick forward
        assertEquals(0, Springboard.settle(0.8f, -2f, 3))  // flick back
        assertEquals(2, Springboard.settle(2.3f, 5f, 3))   // never past the last page
        assertEquals(0, Springboard.settle(-0.3f, -5f, 3)) // never below page 0
    }
}
```

- [ ] **Step 2: Run to verify they fail**

Run: `npm test -- --tests app.fluid.launcher.SpringboardTest` → FAIL (unresolved `Springboard`).

- [ ] **Step 3: Implement `Springboard.kt`** per Interfaces and Move rules. Plain lists, no Android imports.
  `settle`: |velocity| ≥ `flingPagesPerSec` → `floor(pos)+1` if velocity > 0 else `ceil(pos)-1`; otherwise `round(pos)`; clamp to `0..count-1`.

- [ ] **Step 4: Run to verify they pass** — same command → PASS, and `npm test` all green.

---

### Task 2: Store, switch, sync and the other ways onto the board

**Files:**
- Modify: `Store.kt` (prefs), `SettingsActivity.kt:156` (toggle above "Halo icons"), `Drawer.kt:755-759` (add/remove), `PinActivity.kt:27-28` (pins)
- Create: `app/src/main/java/app/fluid/launcher/IPhoneBoard.kt`

**Interfaces:**
- Consumes: `Board`, `Slot`, `Springboard` (Task 1).
- Produces:
  - `Store.iphone: Pref<Boolean>` (key `"iphone"`, default false); `Store.iosPages: Pref<List<List<String>>>` (`"ios_pages"`, JSON array of arrays); `Store.iosDock: Pref<List<String>>` (`"ios_dock"`); `Store.iosRemoved: Pref<Set<String>>` (`"ios_removed"`).
  - `object IPhoneBoard { val board: Board /* from Store */; fun set(b: Board); fun sync(); fun onHome(key: String): Boolean; fun add(key: String); fun removeFromHome(key: String) }`
    - `sync()`: if board `isEmpty` → `Springboard.seed(Store.favorites keys, visible app keys, Store.launches, fallbackDock)`; then `Springboard.reconcile(board, visible app keys, alive, Store.iosRemoved)`; `set` only if changed. Visible = `Apps.all` minus `Store.hidden`. `alive(k)`: `a|` ⇒ in `Apps.all` keys and not hidden; `s|` ⇒ the shortcut resolves (reuse the `LauncherApps.ShortcutQuery` pinned/dynamic/manifest lookup from `Apps.bigIcon`, expose it as `Apps.shortcutExists(key): Boolean`). fallbackDock = default phone, SMS, browser, music app keys resolved like `Apps.seedFavorites`.
    - `add(key)`: remove from `iosRemoved`, then append via reconcile-style overflow. `removeFromHome(key)`: `Springboard.remove` + add to `iosRemoved`.

- [ ] **Step 1:** Add the four prefs to `Store` using the existing `Pref` JSON pattern (`iosRemoved` like `hidden`).
- [ ] **Step 2:** Implement `IPhoneBoard` and `Apps.shortcutExists`. Call `IPhoneBoard.sync()` when `Store.iphone` is on: in a `LaunchedEffect(Apps.all, Store.hidden.value, Store.iosRemoved.value, Store.iphone.value)` placed in `Home()` (Task 4 hosts it; add it here guarded by `Store.iphone.value && Apps.loaded`).
- [ ] **Step 3:** Settings → Look: `Toggle("iPhone style", Store.iphone, "Your apps as an iPhone Home Screen")` as the first Look item.
- [ ] **Step 4:** Drawer menu: when `Store.iphone.value`, the item reads "Remove from Home Screen"/"Add to Home Screen" from `IPhoneBoard.onHome(app.key)` and calls `removeFromHome`/`add`; otherwise unchanged.
- [ ] **Step 5:** PinActivity: after adding to `favorites`, if `Store.iphone.value` also `IPhoneBoard.add(key)`.
- [ ] **Step 6:** `npm test` green and `npm run apk` builds.

---

### Task 3: iOS icons

**Files:**
- Create: `app/src/main/java/app/fluid/launcher/IPhoneIcons.kt`

**Interfaces:**
- Produces: `object IPhoneIcons { val cache: SnapshotStateMap<String, ImageBitmap>; suspend fun load(ctx: Context, key: String, px: Int): ImageBitmap?; fun squircle(size: Float): android.graphics.Path }` — cache key `"$key@$px"`.

- [ ] **Step 1:** `squircle(size)`: superellipse |x|ⁿ+|y|ⁿ=1 with n = 5, sampled at 128 points, scaled to `size`.
- [ ] **Step 2:** `load`: resolve the drawable on `Dispatchers.Default`:
  - `a|`: `Apps.launcherApps.resolveActivity(...)`; **unthemed first**: `pm.getResourcesForApplication(info.applicationInfo).getDrawableForDensity(info.activityInfo.iconResource.takeIf { it != 0 } ?: info.applicationInfo.icon, dpi, null)`, falling back to `info.getIcon(dpi)` on any exception.
  - `s|`: `Apps.launcherApps.getShortcutIconDrawable(shortcut, dpi)`.
  - Render to a `px`×`px` bitmap clipped to `squircle(px)`: `AdaptiveIconDrawable` → background then foreground with bounds `(-px/4, -px/4, px*5/4, px*5/4)` (the 72-of-108 dp visible area); anything else → white fill, drawable centred at 80%.
- [ ] **Step 3:** `npm run apk` builds. (Visual check happens in Task 7 on the phone — the Theme Park pack is the known risk; record what the phone shows.)

---

### Task 4: The iPhone home (grid, pager, dots, Search pill, dock)

**Files:**
- Create: `app/src/main/java/app/fluid/launcher/IPhone.kt`
- Modify: `MainActivity.kt:198-262` (HomeState), `Home.kt:285-330` (`Home()`), `Home.kt:340-450` (`homeGestures`)

**Interfaces:**
- Consumes: `IPhoneBoard.board`, `Springboard.cap/COLS/ROWS/settle` (Tasks 1–2), `IPhoneIcons.load` (Task 3), `Apps.launch(view, key, bounds)`, `toRect()`.
- Produces:
  - `HomeState.iosPage: Motion` (0f.. pageCount−1, float while dragging); `HomeState.jiggling: Boolean` (Task 6 uses); `HomeState.iosPages: Int` (current page count, written by IPhoneHome).
  - `@Composable fun IPhoneHome(ui: HomeState, modifier: Modifier)`; `@Composable fun IosIcon(key: String, size: Dp, label: Boolean, modifier: Modifier)`.

- [ ] **Step 1: Write the failing test** — append to `SpringboardTest`:
  `settleFromPageOneRightGoesNowhere()` asserting `Springboard.settle(-0.2f, -3f, 3) == 0` (widgets are handled by `ui.page`, not the pager). Run → PASS already if Task 1 done; keep as a guard.
- [ ] **Step 2:** HomeState: add `iosPage = Motion(scope, 0f)`, `var jiggling by mutableStateOf(false)`, `var iosPages by mutableIntStateOf(1)`. `home()`: first `jiggling -> jiggling = false`, and as the last branch on the home page `iosPage.target != 0f -> iosPage.animateTo(0f)` (iOS: Home goes to page 1). `reset()`: `iosPage.snap(0f); jiggling = false`.
- [ ] **Step 3:** `Home()`: when `Store.iphone.value`, compose `IPhoneHome(ui, …)` in place of `HomePane` with the same `graphicsLayer` (alpha, drawer scale/translate, `translationX = widthPx * ui.page.value`), and the `IPhoneBoard.sync()` effect from Task 2. Force the wallpaper look for it: no `palette.bg` fill under IPhoneHome (wallpaper shows), white text.
- [ ] **Step 4:** `homeGestures` in iPhone mode (new `Mode.IosPage`, `Mode.Search`), leaving the non-iPhone branches byte-for-byte:
  - horizontal, on home, `total.x > 0` and `ui.iosPage.value < 0.01f` → `Mode.Page` (widgets, as today).
  - horizontal, on home, otherwise → `Mode.IosPage`: `iosPage.snap(value - delta.x / widthPx)` clamped to `[-0.15, pages-1+0.15]` with rubber-band beyond `[0, pages-1]`; on release `iosPage.animateTo(settle(value, -v.x / widthPx, pages).toFloat(), -v.x / widthPx, spring(0.82f, 380f))`.
  - vertical down on home → `Mode.Search`: past 48 dp, `ui.openDrawer(); ui.wantKeyboard = true` once.
  - `Mode.Pull` never chosen in iPhone mode. Bail out of the gesture when `ui.jiggling`.
- [ ] **Step 5:** `IPhoneHome` layout (BoxWithConstraints, status-bar + nav insets):
  - Row height = grid area height / `ROWS`; column width = width / `COLS`; icon = `min(colW * 0.62f, rowH * 0.66f)`, animated with `animateDpAsState(spring(0.8f, 300f))` so fold/unfold scales smoothly. Labels: 12.sp × (icon / 60.dp), white, `Shadow(Color(0x66000000), blurRadius = 4f)`, one line, ellipsis, system sans (not Montserrat).
  - Pages laid out side by side, each translated by `(index - ui.iosPage.value) * width`; only pages within ±1 of the current are composed.
  - Page 0 reserves the top 2 rows for `IPhoneWidgets(ui, cell)` (Task 5; leave a `Spacer` until then).
  - Below the grid: "Search" glass pill (⌕ + "Search", 13.sp, `Color.White.copy(alpha = 0.22f)` fill, pill shape); while `ui.iosPage.value` is moving (not an integer) show page dots instead (6.dp, current white, others 40% white). Tap pill → `openDrawer(); wantKeyboard = true`.
  - Dock: rounded 32.dp rect inset 10.dp from the sides and bottom, frosted (`Color.White.copy(alpha = 0.22f)`; Samsung blur via the existing `Blur.kt` path only if it's cheap to reuse, otherwise tint only), 4 `IosIcon(label = false)`.
  - `IosIcon`: `produceState` from `IPhoneIcons.cache` / `load` keyed on `key` and px; press dims to 0.55 alpha; tap → `Apps.launch(view, key, coords.toRect())`. Long-press → Task 6.
- [ ] **Step 6:** `npm test` green, `npm run apk` builds. On the fold emulator (see memory notes: `emulator -avd fold -no-window -no-audio -gpu host`): toggle on, screenshot cover; `adb emu unfold`, screenshot inner (bigger icons, same layout); swipe pages; swipe right from page 1 shows widgets; swipe down opens search with keyboard; turn the switch off → old Fluid home unchanged.

---

### Task 5: Calendar and Batteries widgets

**Files:**
- Modify: `IPhone.kt` (add `IPhoneWidgets`, `CalendarWidget`, `BatteryWidget`)

**Interfaces:**
- Consumes: `Agenda.allowed(ctx)`, `Agenda.next(ctx, now, max)`, `Event`, `start(view, intent)`; battery page intent as used by the glance in `Home.kt`.
- Produces: `@Composable fun IPhoneWidgets(ui: HomeState, cell: Dp)` — two square cards side by side, each `2 × colW` minus gutters, corner radius 22% of side.

- [ ] **Step 1:** `CalendarWidget`: white card; weekday caps in `Color(0xFFFF3B30)` bold; date number large (≈ 40% of card) black; below, the first event of today from `Agenda.next(ctx, now, 3)` whose `begin` is today ("Title · 9:30"), else "No events today" grey. Refresh with the minute tick and `repeatOnLifecycle(STARTED)` as `NextEvents` does. No permission: card shows the date and "Tap to show events"; tap requests `READ_CALENDAR`. Tap otherwise → calendar app (`Intent.ACTION_VIEW` on `CalendarContract.CONTENT_URI/time/<now>`).
- [ ] **Step 2:** `BatteryWidget`: dark glass card (`Color.Black.copy(alpha = 0.35f)`), ring (stroke 10% of card, track 20% white, progress green `0xFF34C759`, red `0xFFFF3B30` ≤ 20%), centre phone glyph or bolt when charging, "82%" under it. Data from a `registerReceiver(null, IntentFilter(ACTION_BATTERY_CHANGED))`-backed `produceState` plus a receiver while composed. Tap → the same battery page the glance opens.
- [ ] **Step 3:** `npm run apk`; emulator screenshot of page 1 on both screens.

---

### Task 6: Jiggle mode

**Files:**
- Modify: `IPhone.kt` (jiggle, drag, menu)

**Interfaces:**
- Consumes: `ui.jiggling`, `Springboard.move/remove`, `IPhoneBoard.set/removeFromHome`, `Apps.appInfo(key)`, `Apps.uninstall(ctx, app)`, `Apps.find(key)`.

- [ ] **Step 1: Enter.** Long-press an icon → haptic + small glass menu ("Edit Home Screen", "Remove from Home Screen", "App info", "Delete App" — last hidden for work apps and shortcuts). If the finger then moves > touch slop before lifting, dismiss the menu, set `ui.jiggling = true` and start dragging that icon. Long-press empty grid space → `ui.jiggling = true`.
- [ ] **Step 2: Wiggle.** While jiggling every icon rotates ±1.6° at ~7 Hz with a per-key phase (`key.hashCode()`), via one shared `rememberInfiniteTransition`; a 20.dp grey "−" badge at the icon's top-left. "Done" pill top-right. Badge → "Remove from Home Screen" (`IPhoneBoard.removeFromHome`) or "Delete App" (`Apps.uninstall`) in a small dialog.
- [ ] **Step 3: Drag.** The dragged icon follows the finger at 1.1× scale above everything. The slot under the finger maps to `Slot.Grid(page, row*COLS+col)` (page 0 rows 0–1 are the widgets: treat as index 0) or `Slot.Dock(i)` when over the dock. Preview: other icons animate (`animateIntOffsetAsState`) to where `Springboard.move(board, key, slot)` would put them; nothing is saved until drop. Holding within 24.dp of the left/right edge for 600 ms flips `ui.iosPage` by one (to `pages` = new page when on the last one).
- [ ] **Step 4: Drop / cancel.** Drop → `IPhoneBoard.set(Springboard.move(...))`. **Cancel** (pointer cancelled, fold/unfold via the `maxWidth` effect, Home key via `ui.home()`) → nothing saved, icon animates back. Exit (Done, Home, tap empty space) → `jiggling = false`; empty pages are already dropped by `move`.
- [ ] **Step 5:** `npm run apk`; on the emulator: long-press → menu; drag an app to page 2 via edge hold; drag one into a full dock (swap); fold mid-drag → icon back in place.

---

### Task 7: Install and verify on the Fold 7

- [ ] **Step 1:** `npm test` all green; `npm run apk`.
- [ ] **Step 2:** Phone connected (`adb devices` shows `RFCYA0TSAQH`; wrap in a wait loop — USB drops). Check `topResumedActivity` before any input. `adb -s RFCYA0TSAQH install -r Fluid.apk && adb -s RFCYA0TSAQH shell cmd package compile -m speed -f app.fluid.launcher`; press HOME once (reinstall lands on Recents).
- [ ] **Step 3:** The user flips Settings → Look → iPhone style (or ask before toggling it over adb). Screenshot cover and inner (`screencap -d <id>`). Record whether icons are colour or Theme Park line icons.
- [ ] **Step 4:** `adb shell dumpsys gfxinfo app.fluid.launcher reset`, swipe pages a few times, `dumpsys gfxinfo` → janky frames ≲ 5% (Fluid's existing bar).
- [ ] **Step 5:** Update `docs/DESIGN.md` with an "iPhone style" section and the memory file; ask the user before the single commit.
