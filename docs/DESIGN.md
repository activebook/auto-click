# AutoClick — Design & UX

**Version 1.7.2** · `com.activebook.autoclick.app` · Android 8.0+ · English only

This document is the product and interaction design of AutoClick: what the app is, how each surface
behaves, what every pixel and every word is for. It is written to be sufficient on its own — an
engineer who has never seen the code should be able to rebuild the same experience from it.

Implementation, architecture and platform constraints live in [`TECH.md`](TECH.md). The chronological
record of how this design was arrived at (including every rejected attempt) is in
[`PLAN.md`](PLAN.md).

---

## 1. What AutoClick is

AutoClick repeats **one action on the screen, over and over, on a timer you set** — either **taps one
fixed point** or **scrolls the page** in a chosen direction. For tapping you can divide the screen
into **nine cells** and let AutoClick press the centre of a chosen cell, or point directly at an
**exact spot**; for scrolling you pick one of **four directions** (left, right, up, down). Runs can
continue until you stop them or finish automatically after a chosen budget of actions (taps or
scrolls). A small **floating hand** sits above every other app so the loop can be started,
retargeted, retimed and stopped without leaving whatever app you are tapping in.

The user it is written for:

> Someone who has to tap the same spot — or keep a page scrolling — in an app they do not control:
> a counter, a "keep-alive" button, a claim button, a feed, a game's repeat action — and who does not
> want to root the phone, keep it plugged into a PC, or hand the job to a sketchy ad-supported
> clicker.

### 1.1 Design pillars

| # | Pillar | What it means in practice |
|---|--------|---------------------------|
| P1 | **Two taps to run** | Open the app, press Start. Never a wizard, never a tour. |
| P2 | **The hand is the app** | Mid-session you should not need the app at all: the hand carries start/stop, retarget and interval. |
| P3 | **Never lie** | Every switch, badge and counter reflects what the system and the engine actually say, even when that is "off" or "error". |
| P4 | **Never swallow its own tap** | A tap that lands on AutoClick's own overlay would be silently wasted; the design refuses or skips instead. |
| P5 | **Quiet chrome** | Translucent glass, one accent colour, no shadows, no gradients, no decoration that competes with the app underneath. |
| P6 | **One idea per control** | One switch per outcome, one button per missing permission, one line per section. |

### 1.2 Non-goals (deliberate, not backlog)

- Multi-cell rotation, sequences, macros, recorded gesture playback.
- Sub-second intervals (floor is **1 s**).
- Conditional automation (screen reading, OCR, "tap when X appears"). AutoClick never reads the screen.
- Cloud, accounts, sync, ads, analytics.
- iOS, desktop, Play Store distribution.
- Any flow that requires the user to run `adb`, grant `WRITE_SECURE_SETTINGS`, or root the phone.

---

## 2. Where it acts: the grid, the spot, the direction

### 2.1 Why a grid and not a free coordinate

A free "tap here" pin invites two failure modes: the pin is saved as absolute pixels (wrong after
rotation, split-screen or a resolution change), and the user cannot tell a friend "the third cell of
the second row". A nine-cell index is a *logical* position: it is recomputed into pixels from the
current display at every tick, and it is describable in words.

### 2.2 Geometry

The grid is applied to the **usable area**: the full display minus the status bar and the navigation
bar. Each cell is exactly one third of that area; the tap point is the exact centre of the chosen
third.

| Row-major index | Name shown to the user |
|---|---|
| 0 / 1 / 2 | Row 1, column 1 / 2 / 3 |
| 3 / 4 / 5 | Row 2, column 1 / **2 (center)** / 3 |
| 6 / 7 / 8 | Row 3, column 1 / 2 / 3 |

Cell `4` is the default, and the only cell whose name adds `(center)`.

On the reference device (1080 × 2408, usable `(0,108)–(1080,2408)`) the nine centres are
`x ∈ {180, 540, 900}`, `y ∈ {491, 1258, 2025}` — i.e. 1/6, 3/6, 5/6 of the width and the height.

### 2.3 Picking a cell, two ways

**A. The in-app grid (everyday).** A **132 dp** square at the start of a row, nine tappable thirds,
the selected cell outlined with the accent colour and its number kept visible. Beside it: the cell's
name and one line saying what will happen (`Its centre is pressed.`). Compact on purpose — this is an
*indicator of where the tap lands*, not a control surface the size of the screen.

Under the row sit **two entries**, `Pick a cell` and `Pick exact spot`. The mode is decided *before*
the screen is covered; whichever mode is live is the filled one. One generic `Pick on screen` button
plus a switch inside the picker was rejected: a control that changes the meaning of aiming does not
belong on the screen you are aiming at.

**A2. Exact spot (precision).** The card can also hold a *point* instead of a cell: the grid then
shows a **pin** at that spot and no cell is highlighted, and the card reads `Exact spot` with
`65% · 34% from the top-left of the screen`. Both entries stay visible, so switching back is just
pressing `Pick a cell`; tapping any cell in the grid does the same thing. A pin is deliberately
*not* snapped to the nearest cell: that would show a cell while the engine pressed a pixel.

**Precise points are fractions of the usable area** (`0..1` in both axes), not screen pixels, and
they are re-resolved on every tick. Rotation, a resolution change or a taller status bar therefore
moves the target with the screen instead of leaving it stranded outside. They are also *fixed screen
coordinates*: the point does not follow a page's scroll, which is why the picker says so in words.

**B. The picker (precision).** Either entry opens the same full-screen activity, already in its
mode, where the nine zones (or the exact-point layer) cover the **real** display edge to edge:

| Element | Spec |
|---|---|
| Zones | The real usable area, `2 dp` inset, nine thirds, light scrim `#99101618` over the app beneath so the target app stays readable |
| Labels | `titleLarge` numbers in each zone's **top-left corner**, leaving the middle of the screen empty for the tip and for the thumb. A corner number is an index; the crosshair (centre only) is the aim |
| Chrome | **One large line, dead centre, and nothing else**: `Tap a cell` (cell) or `Tap the exact spot` (exact) — `headlineSmall`, white, drop shadow, no panel, no button, no pointer handler of its own, so the tap it explains still reaches the layer underneath. Big *because* it steals nothing. Any bar was rejected: it sits on the screen the user is trying to see |
| Selection (Cell) | Tapping a zone writes the cell index and closes the activity immediately |
| Exact mode | The third lines stay as faint guides, the stored spot is ringed faintly, a bright crosshair follows the finger, and releasing commits the touch point as a fraction of the same usable area |
| Mode switch | **Absent inside the picker** — it was chosen by the button that opened it. No snapping either: "near a centre means the cell" would silently rewrite a deliberate pixel the user could neither see nor undo |
| Leaving | System Back — and that is all. No `Cancel` text and no button: the tap *is* the answer, so anything else on screen is a control that covers a place someone might want to press |

Cell mode stores only the **cell index**; exact mode stores a **fraction**, never a raw pixel — so
both survive rotation. The committed touch is mapped with the window's own location on screen, so a
ROM that insets the window instead of drawing behind its bars cannot shift the target by the height
of the status bar.

### 2.4 The scroll directions (1.7.0, slimmed 1.7.1, tightened 1.7.2)

A scroll is not aimed at a point: it is a **swipe** across the screen. The user picks one of four
directions — **left, right, up, down** — in the **Where to scroll** card: **one slim row** of four
equal-width icon-only buttons ordered spatially **`← ↑ ↓ →`**, each 32 dp tall, 8 dp radius, 6 dp
apart, only an arrow glyph (16 dp). Selected = filled `primary` with an `onPrimary` arrow;
unselected = `surfaceVariant` with an `onSurfaceVariant` arrow. Content descriptions `Scroll left`
/ `Scroll right` / `Scroll up` / `Scroll down`. Default: **Down**.

**The arrow is the way the page moves, not the way the finger moves.** `Down` means "see content
further down" — the finger swipes **up**, exactly like scrolling a feed with your thumb. The card's
subtitle says it in two short sentences: `Direction the page moves. Every swipe runs through the
centre of the screen.`

| Direction (page moves) | Finger swipe | From → to (usable area; cx = centre x, cy = centre y) |
|---|---|---|
| Down | bottom → top | (cx, cy + 0.25 H) → (cx, cy − 0.25 H) |
| Up | top → bottom | (cx, cy − 0.25 H) → (cx, cy + 0.25 H) |
| Right | right → left | (cx + 0.25 W, cy) → (cx − 0.25 W, cy) |
| Left | left → right | (cx − 0.25 W, cy) → (cx + 0.25 W, cy) |

The swipe runs through the **centre of the usable area** and spans the **central 50 %** of the
usable dimension (75 % → 25 %), one stroke of **350 ms**. It stays ≥ 25 % away from every screen
edge, so it can never pull the status-bar shade or trip the gesture-navigation home/back edge
gestures, and it is long enough to read as a decisive scroll rather than a drag. Geometry is
re-resolved from live metrics at every tick, like a cell or a point.

### 2.5 The action: tap or scroll (1.7.0, hidden-card rule 1.7.1)

AutoClick does one of two **actions** — **Tap** or **Scroll** — chosen by a two-segment switch
`Tap | Scroll` in the **Control** card, directly above the Start button:

| Rule | Behaviour |
|---|---|
| Look | Two equal 34 dp halves, 10 dp radius, `labelMedium`; selected = `primary` / `onPrimary`, unselected = `surfaceVariant` / `onSurfaceVariant` — the same filled/unfilled language as `Pick a cell ｜ Pick exact spot` |
| What the button says | Idle: `Start tapping` / `Start scrolling`; running: `Stop tapping` / `Stop scrolling`. The headline reads `Tapping` / `Scrolling` |
| While running | **Locked** (dimmed, inert): the action is chosen while idle, never switched under a live run. The active config card still edits live (cell / direction / interval) |
| The other card | **Hidden**, not dimmed (1.7.1): only the card for the current action is rendered — **Where to tap** for Tap, **Where to scroll** for Scroll. Switching the action is the switch's job alone |
| Pickers | `Pick a cell` / `Pick exact spot` set Tap before opening the picker (the picker has no mode switch, by design) |

Why a switch in the Control card and not two Start buttons: the app keeps **one** primary button, and
the choice sits right next to the button it changes; the same persisted `action` then drives the
hand's play button and the panel's settings page for free. Two Start buttons were rejected (two
competing primary CTAs; the hand's single play button still needs a stored action); showing both
config cards with the inactive one at 50 % alpha was rejected in 1.7.1 (it reads as clutter and
invites tapping a dead control — the inactive card is hidden instead); tabs inside one card remain
rejected (the switch already is the tab bar).

---

## 3. The time model: seconds

| Property | Value |
|---|---|
| Unit | Whole **seconds**. No milliseconds, no minutes, no unit selector |
| Range | **1 s … 3600 s** (one hour) |
| Default | **1 s** |
| Presets | `1s 5s 10s 15s 30s 60s` chips (1.7.2; was `1 2 5 10 30 60`), horizontally scrollable; compact `PresetChip`: 30 dp tall, `labelMedium`, 8 dp radius, 1 dp border (`outlineVariant`) on `surface`, padding leaves room for the 1 dp stroke; active = filled `primary` / `onPrimary` (1.7.1) |
| Free entry | One line: `Seconds` label + an 84 × 36 dp `BasicTextField` (10 dp radius, 1 dp border, numeric keyboard, digits only, max 4 characters). Error border (`error`) while non-empty and out of range. **The keyboard's Done key commits** (1.7.2): if the value parses, is in range and differs from the current value it is applied, then focus clears. No `Apply` button — one fewer control to read (was an inline `Apply` button in 1.7.1 and a 150 dp `OutlinedTextField` in 1.7.0) |
| Hint | `1–3600 s` under the field — the whole validation story in five characters |
| Mid-session edits | In the panel's settings page, `−` / `+` step the interval by 1 s. A running session picks up the new value on its next tick; the tap loop keeps running while you edit |

Rationale: the owner's brief was "period magnitude should be second, default 1s", and seconds are
the only unit where an auto-tapper's behaviour is predictable to a human without arithmetic.

### 3.1 Stop after — the action budget (1.5.0, widened 1.7.0)

`Stop after` sits under the interval and counts **delivered actions** — one tap or one scroll
(1.7.0): chips `Never / 1 / 3 / 5 / 10 / 100`, a numeric field (`Taps` / `Scrolls` by action,
`0–100000`, `0 = never`), and one sentence in the mode's own noun — `Stops by itself after 1 tap.`
or `Stops by itself after 3 scrolls.` A skipped or cancelled tick never consumes the budget
(ADR-019, ADR-027).

---

## 4. The floating hand

The hand is the app's presence. Its visibility follows **both** required permissions (*Display
over other apps* **and** *Accessibility: AutoClick*) together with the user's `Show floating hand`
preference (ADR-021): hiding the hand also stops any active run so a tap loop is never left running
unseen without a way to stop it. Whenever both permissions become granted — whether toggled from
Android's **Accessibility Shortcut Button**, Settings, or the app — the hand appears immediately
without needing to reopen AutoClick (including right on top of Settings via `TYPE_ACCESSIBILITY_OVERLAY`);
whenever either permission is revoked, the hand hides and stops tapping immediately.

### 4.1 Form

| Property | Spec | Reason |
|---|---|---|
| Size | **40 dp** circle (1.6.5; was 56 → 44 → 36 → 40) | Big enough to keep the glyph and the state word clearly separated, small enough to stay a compact controller |
| Fill, idle | app `surface` at **α 0.95** | Same white/green language as the rest of the app (1.6.5); theme-aware, so dark mode follows the app's dark surface |
| Fill, running | app `primary` (teal-green) at **α 0.95** | The whole disc becomes the state signal |
| Border | 1 dp `primary` at α 0.35 | A green-tinted hairline ties the hand to the app accent without a shadow |
| Shadow | **none** | Compose paints a shaped shadow as an elevation halo around the *view*; around a circle that reads as a pale rectangular plate. Removed on purpose |
| Glyph | Hand, 28 dp, above centre, in `onPrimary` (running) / `primary` (idle) | Sits flush above the state word; the glyph's bottom padding + the text's line leading leave a hairline of daylight so they never mix |
| Label | Directly under the glyph, nudged up 2 dp (placement-only offset) so the gap is a ~2 dp hairline, **6 sp** bold, letter spacing 0.3: `ON` / `OFF` / `PAUSED` / `DONE` | The offset tightens the gap without moving the glyph. `OFF` `onSurfaceVariant`, `ON` `onPrimary`, `PAUSED` `#B45309`, `DONE` `#1B7F3B` |
| Semantics | `AutoClick is paused. Tap to open controls.` / `AutoClick is tapping. Tap to open controls.` (`AutoClick is scrolling.` in scroll mode) / `AutoClick finished its budget. Tap to open controls.` / `AutoClick is idle. Tap to open controls.` | Screen readers get the state *and* the affordance |

### 4.2 Behaviour

| Gesture | Result |
|---|---|
| Tap | Opens the panel (controls page) |
| Long-press (hold ~400 ms, no movement) | Raises the hide popover (1.6.3): a one-button eye-off card over a full-screen scrim. Eye = hide hand + stop; any other tap dismisses. Moving past slop first cancels the hold (it's a drag); releasing early is a tap |
| Drag | Moves the hand 1:1 with the finger. Drag begins only after the system touch slop, so a drag is never mistaken for a tap and vice versa |
| Release | Snaps to the nearer screen edge, **4 dp** margin (1.6.5; was 12), **140 ms** animation; vertical position is kept exactly. Horizontal placement uses the full display width (`overlayArea`), so curved-edge / side-bar insets don't add dead space |
| Outside the screen | Clamped to `overlayArea` (full display width, vertical system-bar insets kept); the hand can never be parked half off-screen |
| Restart | Position is remembered (DataStore) and restored on the next launch / service restart |
| First appearance | Default is the right edge less 4 dp, at 35 % of the screen height; after that the saved `bubble_x` / `bubble_y` is restored |

### 4.3 What the hand is allowed to do to the action

| Situation | Behaviour |
|---|---|
| Hand is **not** over the target | Normal ticking |
| Hand **is** over the target when Start is pressed | Start is **refused**, state `Error`, message `The floating hand is in the way. Drag it away, then start again.` plus a tip `Tip: drag the hand to the opposite edge, then press start again.` |
| Hand is dragged onto the target **while running** | That tick is **skipped and counted** (`n skipped`), never dispatched. The gesture is never sent into our own window |
| **Scroll mode** (1.7.1) | The guard is **never** applied. A scroll is a swipe through the centre of the screen, so where the hand sits does not matter — a scroll run can start and keeps ticking even with the hand anywhere |

The guard exists for one reason: injecting a tap into our own touchable overlay would swallow it
silently. A swipe through the screen centre does not aim at the hand, so scroll mode is not checked
at all (1.7.1; 1.7.0 had wrongly extended the guard to the swipe path).

### 4.4 The countdown ring

A circular progress ring around the hand turns the abstract interval into something the user can
*watch*. It is a live-run cue, not a dial.

| Property | Spec | Reason |
|---|---|---|
| Geometry | 2 dp stroke at the disc perimeter, round caps, clockwise from the top (−90°) | Sits on the edge so it never overlaps the centred hand + label; no window resize needed |
| Track | Full circle in `onPrimary` at α 0.22 | Shows the whole path even at progress 0 |
| Arc | `onPrimary`, sweep `360° × progress` | Contrasts the `primary` fill in both light and dark themes |
| Timing | Fills 0 → 1 linearly over **one interval**, snaps to 0 on each delivered action | The engine acts exactly one interval after the previous action, so the ring completes right as the action lands, then restarts — a countdown per cycle |
| Signal | Driven by the engine's `tapEvents` (a counter), **not** a separate timer | A second timer would drift out of step with the real deliveries; sharing the delivered signal keeps them locked |
| Idle / paused / finished | **hidden** | Outside a live run the hand looks exactly as it did before; `PAUSED`/`OFF`/`DONE` carry the state |
| Interval change mid-run | Re-times immediately | The ring period and the ticker re-anchor together |
| Relation to `Flash marker` | Independent | The ring shows *time to next action*; the flash shows *where the last tap landed* (in scroll mode: where the swipe started). Different jobs, different toggles |

---

## 5. The panel

Tapping the hand expands a panel **next to** it (never on top of the target if avoidable). It has two
pages and no other chrome.

### 5.1 Controls page

| Element | Spec |
|---|---|
| Window | Wraps content both ways (controls page ≈ 136 × 40 dp), separate overlay window created only while expanded |
| Card | **No background tray** on the controls page: the three buttons float directly over the app. Each keeps a 1 dp `primary` at α 0.25 hairline ring so the mint buttons stay distinct on white. The settings page keeps its `RoundedCornerShape(18.dp)` `surface` α 0.95 card at 200 dp wide |
| Row | Three 40 dp circular buttons, 8 dp apart (136 dp total) |
| Expand / collapse | Buttons pop in staggered left→right (scale 0.35→1 + fade, enter 170 ms, 35 ms stagger); on dismiss they fold back right→left (95 ms, 15 ms stagger) while the window is kept alive 140 ms, then removed. Settings page fades + scales 0.94→1 on dismiss instead |
| Placement | Hand on right half → panel to its left (`hand.left − 8 dp − panelWidth`); hand on left half → to its right (`hand.right + 8 dp`), vertically centred on the hand and clamped to `overlayArea`. Controls and settings have different widths (136 dp vs 200 dp), so a page swap replaces the `WRAP_CONTENT` window using mode-estimated initial coordinates and a pre-draw reposition gate (`OnLayoutChangeListener` + `OnPreDrawListener`), so its first drawn frame lands at the exact measured `(x, y)` and subsequent size changes re-anchor cleanly |
| Button 1 | Play / Stop. `primary` / `onPrimary` when idle, `error` / `onError` when running. Semantics follow the action: `Start tapping` / `Stop tapping` or `Start scrolling` / `Stop scrolling` (1.7.0) |
| Button 2 | Sliders glyph, `primaryContainer` / `onPrimaryContainer` (mint tint). Opens the settings page. Semantics: `Settings` |
| Button 3 | **Close glyph (X)**, same mint tint. Closes the panel back to the hand. An X, not a chevron: a chevron promises "more below", which the panel does not have. Semantics: `Close panel` |
| Error line | **Nothing by default.** The three buttons already say what the panel can do, so a permanent status line was pure repetition and height. A line appears *only* when a failure needs words (`labelSmall`, `error` colour, max 2 lines, ellipsised) |

Auto-minimise: **160 ms after a *successful* Start** the panel collapses itself. A *refused* start
leaves the panel open with the reason on the error line — folding it away would hide the only
explanation. **Stop also collapses the panel** (immediately, since stop always succeeds): pressing
Stop means "I'm done", so the window retracts to the hand exactly like Start instead of lingering
over the app (1.6.2).

### 5.2 Settings page (inside the panel)

Settings live in the panel because a background service cannot reliably bring an activity to the
front on several OEM builds, and because retargeting mid-run should not throw the user out of the app
they are tapping.

| Element | Spec |
|---|---|
| Header | `Settings` (titleSmall, semibold) on the left; `Open` pill on the right |
| `Open` | Outlined pill (`1 dp outlineVariant`, `onSurface` label): collapses the panel, then launches the full app |
| Footer | Full-width 40 dp Start/Stop button: `primary` / `onPrimary` when idle, `error` / `onError` while running. Label follows state and action (`Start tapping` / `Start scrolling` / `Stop tapping` / `Stop scrolling`). Uses the same `onStartStop` path as the controls page — a successful start folds the panel after 160 ms, Stop folds it immediately. A refused start leaves the panel open and shows the reason under the button |
| Leaving without starting | `Done` removed: settings persist live, so it only swapped pages for a Done → Play round trip. Tap the hand (collapses the panel) or `Open` |
| **Action** *(1.7.0)* | A compact `Tap ｜ Scroll` two-segment switch under the header (34 dp, `labelMedium`; selected = `primary` / `onPrimary`, unselected = `surfaceVariant` / `onSurfaceVariant`). It sets the same persisted action as the app's Control switch, and is **locked** (dimmed, inert) while running |
| Target *(Tap)* | A nine-grid, **132 dp** square, centred. In exact mode it carries the same pin at the same fraction and no cell is highlighted; tapping any cell switches back to coarse aiming |
| Direction *(Scroll)* | `Direction` label + the same single-row `DirectionRow` as the app's **Where to scroll** card (four 32 dp arrow buttons, `← ↑ ↓ →`); selected = filled `primary` with `onPrimary` arrow; tapping a direction applies on the next tick |
| Interval | `Every` label, `−` / `+` 34 dp step buttons around a 40 dp read-out (`3s`), clamped at 1 s and 3600 s (disabled, not hidden) |
| Summary | **none** — the grid shows the cell, the arrows show the direction, the stepper shows the seconds; an echo of the same facts was the third copy |

### 5.3 Hiding the hand (1.6.2, reworked 1.6.3)

The hand can be put away completely, and brought back from the settings page. Hiding is **not** a
silent headless mode: it stops the run, because a tap loop the user cannot see or stop would be a
trap (ADR-021).

| Surface | Action |
|---|---|
| Long-press the hand | Hide popover (eye-off card + scrim). Eye → stop + remove hand + wind the service down. Any other tap dismisses the popover (1.6.3; replaces the old panel-settings row). The popover is the one deliberately **dark** control (1.6.5), distinct from the white/green hand and panel |
| Notification | `Hide hand` action while the service is alive (same effect) |
| App settings page | `Show floating hand` switch — the way back. Always visible (not folded), disabled until both required permissions are held |
| Permission grant | Enabling `Display over other apps` or `Accessibility: AutoClick` (via Settings or Android's Accessibility Button) shows the hand immediately once both are on, and revoking either hides it immediately |
| Start (app / notification / panel) | Re-shows the hand automatically: a run always has a visible hand to stop it |

While the popover is open its scrim owns the screen, so the tap guard skips every tick (an open
menu never dispatches into itself); dismissing resumes normal ticking.

Visibility is a persisted preference (`hand_visible`, default on) **on top of** the overlay
permission: hand on screen = permission AND preference. The "Before you start" overlay switch still
owns the *permission*; this switch owns *visibility*, so the two are not redundant.

### 5.4 Anchoring rules (the panel must stay beside the hand)

| Rule | Value |
|---|---|
| Horizontal gap | **8 dp** from the hand's disc edge, flipped to the left side when there is no room on the right. Positioning uses the measured width (controls 136 dp, settings 200 dp), re-anchored on any width or height change |
| Vertical | Panel is vertically **centred on the hand** (`y = handCentre − panelHeight/2`) |
| Clamp | Panel is kept inside `overlayArea` (full display width, vertical system-bar insets kept); at the very bottom edge the page is clamped to the screen bottom, which is correct and not a bug |
| Re-anchor triggers | Mode swap (controls ⇄ settings), any measured height change, drag in flight (throttled to **48 ms**), drag release, edge-snap animation end |
| Why a layout listener | A `post {}` fires before the next frame's measure and would read the *old* height; only `OnLayoutChangeListener` is ordered after layout |

Measured on the reference device: 24 px (= 8 dp at density 3.0) horizontal gap and **0 px** vertical
centre delta across controls, settings, drag-with-settings-open, and 10 alternating `Done ⇄ settings`
cycles.

---

## 6. The app screen

One scrolling page, top to bottom, 20 dp horizontal padding, 14 dp between cards. Card style is
uniform: `RoundedCornerShape(20.dp)`, `surface`, 1 dp `outlineVariant`, **0 elevation**, 16 dp
horizontal / 14 dp vertical inner padding, 10 dp between children, title `titleMedium`, subtitle
`bodySmall` in `onSurfaceVariant`.

| # | Section | Content |
|---|---|---|
| 1 | Header | 48 dp `primary` disc with the hand glyph + `AutoClick` (`headlineSmall`) + `Auto tap & scroll` (1.7.0; was `Nine-grid auto tap`) |
| 2 | **Control** *(renamed 1.7.1; was Status)* | State dot + one of `Tapping` / `Scrolling` / `Paused` / `Finished` / `Needs attention` / `Idle`; right side `Every 3s`; **no detail paragraph** — the word and the button already say everything, and a failure sentence appears only on error; the `Tap \| Scroll` two-segment switch (34 dp, §2.5; locked while running); the primary **Start tapping / Stop tapping** (or **Start scrolling / Stop scrolling**) button (46 dp, full width) |
| 3 | Permission CTA (only while something required is missing) | `AutoClick needs both of these:` then one orange button per missing requirement, in fixed order: `Enable Accessibility`, `Enable Display over other apps` |
| 4 | **Before you start** *(while incomplete)* | The four permission switches, expanded, directly under Control |
| 5 | **Floating hand** *(1.6.2)* | Always visible; `Show floating hand` switch. On: `The hand floats over other apps.` Off: `Hidden. Turn on to bring it back.` Disabled when required permissions are missing: `Needs Accessibility and "Display over other apps" first.`, `Needs "Display over other apps" first.`, or `Needs Accessibility first.` |
| 6 | **Where to tap** *(Tap only)* | Shown only while Tap is the action. 120 dp nine-grid + `Row 2, column 2 (center)` + `Its centre is pressed.`, then 36 dp `Pick a cell` / `Pick exact spot`; in exact mode a pin instead of a highlight and `Exact spot` + `65% · 34% from the top-left of the screen`. Hidden while Scroll is the action (1.7.1; was dimmed to 50 %) |
| 7 | **Where to scroll** *(1.7.0; Scroll only, 1.7.1)* | Shown only while Scroll is the action (was dimmed to 50 % while Tap). Subtitle `Direction the page moves. Every swipe runs through the centre of the screen.`; one slim row of four 32 dp icon-only buttons (`← ↑ ↓ →`), selected = filled `primary`, default `Down` |
| 8 | **Interval** | 30 dp preset chips (`1s 5s 10s 15s 30s 60s`), a 36 dp seconds field on the `Seconds` row whose keyboard Done key commits, `1–3600 s`, a divider, then **Stop after** 30 dp chips `Never / 1 / 3 / 5 / 10 / 100`, a `Taps` / `Scrolls` field (Done commits; `0–100000 taps · 0 = never`), and one explanatory line in the action's noun |
| 9 | **Advanced** | Folded by default; `Vibrate` + `Flash marker` |
| 10 | **Before you start** *(when complete)* | The same card, now collapsed to `All set`, at the bottom of the page |
| 11 | Footer | `Taps and scrolls are sent through the accessibility service. Nothing is read from the screen and nothing leaves the phone.` |

### 6.1 The moving permission card

The permission block is **one** composable rendered in **one of two places**:

| State | Placement | Presentation |
|---|---|---|
| Any of the four off | Directly under Control | Expanded, badge `n of 4` |
| All four on | Last section, above the footer | Collapsed, badge `All set` |

It re-folds/unfolds automatically the moment the count changes (`remember(allPermissions)`), so the
page always opens with the thing worth acting on at the top, and never nags once there is nothing to
do.

### 6.2 State dot semantics

| State | Dot | Headline |
|---|---|---|
| Running, not paused | `#15803D` green | `Tapping` (tap) / `Scrolling` (scroll) |
| Running, paused (screen off) | `#B45309` amber | `Paused` |
| Error | `error` | `Needs attention` |
| Finished | `#15803D` green | `Finished` |
| Idle | `onSurfaceVariant` | `Idle` |

---

## 7. Permissions & first run

Two permissions are **required**; two are **comfort**. Android will not let an app grant or revoke
any of them, so every control is a *remote control for the system screen that owns the switch*, and
the row keeps reporting the system's answer (polled every second).

| # | Row label | Hint (one line) | Class |
|---|---|---|---|
| 1 | `Display over other apps` | `Shows the floating hand.` | **required** |
| 2 | `Accessibility: AutoClick` | `Sends the taps and scrolls.` | **required** |
| 3 | `Notifications` | `Status line with a Stop button.` | optional |
| 4 | `Battery: unrestricted` | `Keeps the service alive.` | optional |

Card header: `Before you start`; subtitle `Two are required. Tap a switch to open its system screen.`;
badge `n of 4` or `All set`; an `Optional` caption separates rows 3–4 from rows 1–2.

### 7.1 Switch behaviour

| Row | Switch on → | Switch off → |
|---|---|---|
| Display over other apps | `ACTION_MANAGE_OVERLAY_PERMISSION` with `package:` (vivo: "Floating window" list) | Same screen — the only one that can turn it off |
| Accessibility | Accessibility list, scrolled to the `AutoClick` row and highlighted | Same highlighted list |
| Notifications | `POST_NOTIFICATIONS` runtime dialog | `ACTION_APP_NOTIFICATION_SETTINGS` for this package |
| Battery | `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` dialog | The exemption list — the only place an exemption can be removed |

Both the row *and* the switch are tappable. The switch never optimistically flips: it shows the
system's answer, so a tap leaves the app and returns to the truth.

### 7.2 The orange buttons

Only required permissions produce a button, and the label names the destination:

| Missing | Button | Opens |
|---|---|---|
| Accessibility | `Enable Accessibility` | Accessibility list with the row pre-scrolled and pulsing |
| Display over other apps | `Enable Display over other apps` | Overlay permission screen for this package |
| Both (fresh install) | Both, stacked, under `AutoClick needs both of these:` | — |

Colour `#C2410C` (a warning amber read as brown at 15 sp on white), label `labelLarge` white, 12 dp
vertical padding.

### 7.3 The accessibility hand-off (why a Toast)

The accessibility screen is long and the app's own row is far down, so the deep link asks Settings
itself to scroll to and highlight it. Settings deliberately waits ~1.5 s before it does, and during
that gap a user reasonably concludes the tap did nothing. The design answers with **two short
messages**, drawn by the system, at the top of the screen:

| Moment | Text |
|---|---|
| The page opens (our activity goes to the background) | `Finding "AutoClick" — please wait` |
| +2.4 s | `Click the highlighted row` |

Why not a nice floating pill: the accessibility screen sets
`PRIVATE_FLAG_FORCE_HIDE_NON_SYSTEM_OVERLAY_WINDOWS`, so every app overlay — pill, and the floating
hand alike — is force-hidden on that screen. A Toast is rendered by the system UI process, so it
survives; and the background-Toast throttle does not apply because this app holds
`SYSTEM_ALERT_WINDOW`.

The second line is skipped if the user already came back. If a ROM ignores the scroll request, the
app falls back to the plain list and says so: `Scroll to "Downloaded services" — first row`.

Two details worth keeping in the UI:

- **Restricted settings.** When Accessibility is off, the card shows one line:
  `Greyed out? App info › Allow restricted settings.` — Android 13+ blocks the accessibility toggle
  for sideloaded apps until that is allowed.
- **The OEM consent sheet.** After flipping the switch, vivo (and others) show their own
  *"is requesting to monitor and control device"* sheet; `Allow` is required before the service binds.
  Nothing the app can pre-empt, so it is documented rather than fought.

### 7.4 First-run sequence, as designed

1. Install → open → `0 of 4`, Start disabled, two orange buttons.
2. `Enable Accessibility` → list scrolls to the row, two Toasts explain the wait → tap the row →
   OEM sheet → `Allow` → back in the app: `1 of 4`, Start still disabled.
3. `Enable Display over other apps` → vivo's Floating window list → flip AutoClick's switch → back:
   `2 of 4`, **Start enabled**, no orange buttons, hand appears showing `OFF`.
4. Start → hand turns accent with `ON`, panel folds away 160 ms later, counters tick.
5. Optionally walk rows 3 and 4; the card drops to the bottom and collapses to `All set`.

---

## 8. Feedback language

### 8.1 What the user sees while it runs

| Surface | Text |
|---|---|
| Hand label | `ON` / `OFF` / `PAUSED` / `DONE` |
| Hand countdown ring | A circular arc fills over one interval and resets on each delivered action (§4.4); hidden when idle, paused or finished |
| Panel status | **none** while idle, running or finished — the play/stop glyph carries the state; the failure sentence appears only on error |
| App status | State dot + headline (`Tapping` / `Scrolling` / `Paused` / `Finished` / `Needs attention` / `Idle`) and `Every Ns`; no extra status paragraph — a failure sentence appears only on error |
| Notification title | `AutoClick — tapping` / `AutoClick — scrolling` / `AutoClick — idle` / `AutoClick — finished` / `AutoClick — stopped` |
| Notification text | `Floating hand ready · every 3s` (or `Ready · every 3s`) / `5 taps · every 3s` (or `5 scrolls · every 3s`) / `Paused while the screen is off · 5 taps so far` / `Finished its budget · 5 taps delivered · tap Start to run again` / error sentence |
| Notification actions | Primary contextual action (`Stop` while running, `Start` otherwise) + `Hide hand` |

Pluralisation is explicit: `1 tap` / `n taps`, `1 scroll` / `n scrolls` (including `Stops by itself after 1 tap.` vs `Stops by itself after n taps.`). No `1 taps`, anywhere.

### 8.2 Failure copy (one source, used by hand, panel, app and notification)

| Reason | Sentence |
|---|---|
| `NO_ACCESSIBILITY` | `Accessibility is off. Enable Settings › Accessibility › AutoClick.` |
| `NO_OVERLAY_PERMISSION` | `Floating window permission is off. Allow "Display over other apps".` |
| `SERVICE_DISCONNECTED` | `The accessibility service disconnected. Re-enable it to keep running.` |
| `DISPLAY_UNAVAILABLE` | `Screen size could not be read. Turn the screen on and try again.` |
| `TARGET_COVERED_BY_BUBBLE` | `The floating hand is in the way. Drag it away, then start again.` |

### 8.3 Touch feedback (optional, both on by default)

| Toggle | Effect | Spec |
|---|---|---|
| `Vibrate` — "A short buzz on every tap or scroll." | 30 ms one-shot at default amplitude | Only if the device has a vibrator |
| `Flash marker` — "A ring where the action starts." | A 30 dp crosshair ring appears at the exact tap point (tap) or where the swipe starts (scroll) and fades out | Teal ring `#2DD4BF`, white dot, four teal ticks; fades α 1 → 0 over **260 ms**; never touchable, never focusable |

The marker exists because a tap somewhere else on the screen is otherwise invisible: it is the user's
proof the loop is landing where they think. That proof is only worth something if it is drawn from
**the same resolution the engine taps from** — `target.resolveIn(usableArea())`, never from the cell
index. A marker placed at a cell centre while an exact point is being tapped is worse than no marker
at all: it is a confident, wrong answer. In scroll mode the same ring marks where the swipe starts
(1.7.0); the persistent running crosshair (tap mode) is not drawn for a swipe.

---

## 9. Visual system

### 9.1 Colour

Light theme (dark theme mirrors the same roles):

| Token | Value | Use |
|---|---|---|
| `primary` | `#0F766E` | Accent, running states, selected chips |
| `onPrimary` | `#FFFFFF` | Glyphs on accent |
| `primaryContainer` | `#CCFBF1` | Start button, `Done` pill, active preset chip |
| `onPrimaryContainer` | `#042F2E` | Text on that container |
| `secondary` / `secondaryContainer` | `#475569` / `#E2E8F0` | Neutral supporting roles |
| `background` | `#F4F7F6` | App page |
| `surface` | `#FFFFFF` | Cards, panel, hand (idle) |
| `surfaceVariant` | `#E6EFEC` | Unselected grid cells, inactive pick button, panel step buttons |
| `onSurface` / `onSurfaceVariant` | `#111817` / `#445250` | Text / secondary text |
| `outline` / `outlineVariant` | `#9AA9A5` / `#CBD9D5` | Hairlines and card borders |
| `error` / `errorContainer` | `#B3261E` / `#F9DEDC` | Errors, Stop button |

Fixed accents outside the scheme: `#C2410C` (enable-permission button), `#B45309` (paused),
`#15803D` (running dot), `#D9D9D9` (system switch track), `#2DD4BF` (crosshair ring),
`#18717A` (app icon plate).

### 9.2 Type

Material 3 defaults, no custom font. Roles actually used: `headlineSmall` (app title), `titleMedium`
(card titles, status headline), `titleSmall` (panel settings header, cell name), `bodyMedium`
(counters, row labels), `bodySmall` (subtitles, hints, footer), `labelMedium` (badges, pills),
`labelSmall` (panel status, section labels), plus the hand's `6 sp` state word.

### 9.3 Shape, elevation, glass

| Surface | Shape | Elevation | Fill |
|---|---|---|---|
| App cards | 20 dp | **0** | `surface`, 1 dp `outlineVariant` border |
| Panel / settings sheet | 18 dp | **0** | app `surface` α 0.95 + 1 dp `primary` α 0.25 |
| Hide popover | 14 dp | **0** | dark glass `#101D19` α 0.93 + 1 dp white α 0.14 (the one dark control) |
| Hand | circle | **0** | see §4.1 |
| Pills (`Open`, `Done`) | 12 dp | 0 | outlined / `primaryContainer` |
| Picker chrome | floating text | 0 | White `TipLine` with drop shadow directly on `#99101618` scrim |

Rejected looks are recorded so they are not reintroduced: α 0.78 let the host app's text ghost
through the card ("looks like a rendering fault"), and a fixed dark "pod" glass (1.6.4) broke
consistency with the app's white/green theme (reverted in 1.6.5). The floating surfaces now use the
app `surface` at **α 0.95** — crisp enough to read over busy hosts while still translucent. Real
backdrop blur is unavailable on the reference ROM (`mBlurEnabled=false`), and a `FLAG_DIM_BEHIND`
scrim was removed because the user read it as "a shadow on the background".

### 9.4 The app icon

| Layer | Spec |
|---|---|
| Plate | Squircle, `#18717A` |
| Glyph | White tap-hand, index finger extended, a ripple ring + dot on the fingertip |
| Rotation | Glyph rotated **22° clockwise** — a vertical hand read as a "stop" gesture, the tilt reads as a tap |
| Scale | Glyph ≈ **50 %** of the legacy plate; adaptive foreground **44 %** of the 108 dp canvas, inside the 72 dp safe circle |
| Density assets | `mipmap-{mdpi..xxxhdpi}/ic_launcher.png` (48–192 px) for launchers that ignore adaptive icons |
| Adaptive | `mipmap-anydpi/ic_launcher.xml` → `background` = `@color/ic_launcher_background`, `foreground`/`monochrome` = the same hand bitmap |
| Legacy plate colour | `#18717A`, defined in `values/colors.xml` |

---

## 10. Copy inventory

All user-facing strings, in one place, so new copy does not drift in tone.

**App**

- `AutoClick` · `Auto tap & scroll`
- `Control` · `Tapping` · `Scrolling` · `Paused` · `Finished` · `Needs attention` · `Idle` · `Every 3s`
- `Tap` · `Scroll` (the two-segment action switch)
- `Start tapping` · `Stop tapping` · `Start scrolling` · `Stop scrolling`
- `AutoClick needs both of these:` · `Enable Accessibility` · `Enable Display over other apps`
- `Before you start` · `Two are required. Tap a switch to open its system screen.` · `n of 4` · `All set`
- `Optional` · `Display over other apps` · `Accessibility: AutoClick` · `Notifications` · `Battery: unrestricted`
- `Shows the floating hand.` · `Sends the taps and scrolls.` · `Status line with a Stop button.` · `Keeps the service alive.`
- `Greyed out? App info › Allow restricted settings.`
- `Where to tap` · `A cell centre, or any spot you point at.` · `Pick a cell` · `Pick exact spot` · `Exact spot` · `65% · 34% from the top-left of the screen` · `Row 2, column 2 (center)` · `Its centre is pressed.`
- `Where to scroll` · `Direction the page moves. Every swipe runs through the centre of the screen.` · content descriptions `Scroll left` / `Scroll right` / `Scroll up` / `Scroll down`
- `Interval` · `Seconds to wait between two taps or scrolls.` · `Seconds` · `1–3600 s` · `1s 5s 10s 15s 30s 60s`
- `Stop after` · `Never` · `1` · `3` · `5` · `10` · `100` · `Taps` / `Scrolls` · `0–100000 taps · 0 = never` · `0–100000 scrolls · 0 = never` · `Runs until you stop it.` · `Stops by itself after 1 tap.` · `Stops by itself after 100 taps.` · `Stops by itself after 3 scrolls.`
- `Advanced` · `Feedback while it runs. Both on by default.` · `All on` / `Some off`
- `Floating hand` · `Show floating hand` · `The hand floats over other apps.` · `Hidden. Turn on to bring it back.` · `Needs "Display over other apps" first.`
- `Hide hand` (notification action) · long-press popover eye-off button (`Hide the floating hand and stop`)
- `Vibrate` · `A short buzz on every tap or scroll.` · `Flash marker` · `A ring where the action starts.`
- `Taps and scrolls are sent through the accessibility service. Nothing is read from the screen and nothing leaves the phone.`
- `Tip: drag the hand to the opposite edge, then press start again.`

**Panel**

- `Settings` · `Open` · `Done` · `Tap` · `Scroll` · `Target cell` · `Direction` · `Every`
- Status detail: **absent** by design; only a failure sentence is rendered (`Needs attention` state)
- Content descriptions: `Start tapping` / `Stop tapping` / `Start scrolling` / `Stop scrolling`,
  `Settings`, `Close panel`, `Open the app`, `Close settings`, `Decrease interval`, `Increase
  interval`, `Scroll left` / `Scroll right` / `Scroll up` / `Scroll down`

**Picker**

- `Tap a cell` · `Tap the exact spot`
- nothing else — no chips, no bar, no background, no Cancel: one line of text over the screen

**System surfaces**

- Accessibility service label `AutoClick`; description: `AutoClick uses this service to send a tap
  at the screen position you chose — or a swipe scroll in the direction you chose — repeating on
  the interval you set. It never reads what is shown on your screen and never sends your data
  anywhere.`
- Notification channel `AutoClick status` — `Shows whether AutoClick is running, with stop controls.`
- Notification titles `AutoClick — tapping` / `AutoClick — scrolling` / `AutoClick — idle` / `AutoClick — finished` / `AutoClick — stopped`; actions `Stop` / `Start` + `Hide hand`
- Counters: `1 tap` / `n taps`, `1 scroll` / `n scrolls`
- Hand-off Toasts `Finding "AutoClick" — please wait` · `Click the highlighted row`
- Fallback Toast `Scroll to "Downloaded services" — first row`

**Rules the copy follows**

1. One line per section, one line per permission. Nothing repeats the README.
2. A sentence either says what a thing *is* or what to *do*, never both.
3. No exclamation marks, no "simply", no "just".
4. Failures name the fix, not the mechanism.
5. Numbers are concrete (`1–3600 s`, `n of 4`), never "a few".
6. One noun per action: the screen, the panel and the notification say `tap` in Tap mode and
   `scroll` in Scroll mode — never "action" in user-facing copy.

---

## 11. States and transitions (as the user experiences them)

| From | Event | To | What the user sees |
|---|---|---|---|
| Idle | Start (gates pass) | Running | Hand → accent + `ON`, panel folds after 160 ms, counters start |
| Idle | Start (gate missing) | Error | Hand stays `OFF`, message names the missing permission, orange button visible |
| Idle | Start (hand in the way) | Error | Message + tip, hand unchanged, no gesture sent |
| Idle | Tap / Scroll switch | Idle | The switch flips, the config card swaps (`Where to tap` ↔ `Where to scroll`), the Start button renames (`Start tapping` / `Start scrolling`) |
| Running | Tap / Scroll switch touched | Running (unchanged) | Switch locked (dimmed, inert); only the active card is shown and it still edits live |
| Running | Stop (panel, app or notification) | Idle | Hand → `OFF`, crosshair removed, counters frozen for good |
| Running | Screen off | Running/paused | Hand shows `PAUSED`, app shows `Paused`, notification says `Paused while the screen is off` |
| Paused | Unlock (or screen on without lock screen) | Running | Resumes on the same interval; no burst of catch-up taps |
| Running | Hand dragged onto target | Running (skipping) | `n skipped` climbs in engine/notification, actions keep going elsewhere |
| Running | Accessibility revoked / service killed | Error | `Needs attention`, scheduler stopped, sentence names the fix |
| Running | Delivered action reaches the budget | Finished | Hand → `DONE` (green), scheduler stopped, counters frozen, app shows `Finished`, notification says `Finished its budget` |
| Finished | Start | Running | Fresh counters, budget re-armed |
| Error | User fixes it and presses Start | Running | Normal run |

Every surface renders from one state object, so the hand, the panel, the notification and the app can
never disagree.

---

## 12. Edge behaviour that is designed, not accidental

| Situation | Designed behaviour |
|---|---|
| Screen off / locked | Pause. AutoClick does not act on a black screen |
| Unlock (or screen on with no lock screen) | Resume on the original interval, no catch-up burst |
| Rotation while running | The same *logical* cell (or swipe direction) is re-solved from the new metrics on the next tick |
| Split-screen / resized window | The grid follows the display, because the grid is a screen grid, not an app layout |
| Switching action while running | Locked: the `Tap \| Scroll` switch is dimmed until the run is stopped; the active card stays visible and live. Direction / cell / interval edits still apply on the next tick (1.7.0/1.7.1) |
| Stop | Immediate and final: schedule cancelled, in-flight gesture result ignored by generation, crosshair dismissed |
| Process frozen longer than one interval | The schedule re-bases; missed ticks are dropped and counted, never replayed |
| Reinstall / update | Accessibility unbinds (system behaviour) and, on some ROMs, the overlay permission resets; the app reports `n of 4`, never a mystery |
| Overlay permission missing | The Start button stays disabled until both Accessibility and Display over other apps are on; if overlay permission is revoked mid-run, the bubble is detached and the run stops so the action never runs invisibly |
| Language | English only, by decision. No `values-zh`, no locale switcher |

---

## 13. Accessibility of AutoClick's own UI

| Element | Provision |
|---|---|
| Hand | `contentDescription` carries the run state (`tapping` / `scrolling`) + the tap affordance |
| Panel buttons | Every icon button has a `contentDescription` (`Start tapping` / `Start scrolling`, `Settings`, `Close panel`) |
| Pills / step buttons | `Open the app`, `Close settings`, `Decrease interval`, `Increase interval` |
| Action switch | `Tap` / `Scroll` segments with their selected state exposed (app Control card and panel settings) |
| Direction buttons | `Scroll left` / `Scroll right` / `Scroll up` / `Scroll down`, selected direction exposed (1.7.0) |
| Cells | Every cell carries a `Target cell n` `contentDescription`; the compact grid renders a crosshair on the selected cell, while the full-screen picker displays corner numbers across all cells |
| Contrast | Accent `#0F766E` on white and white on accent both clear 4.5:1; the floating hand/panel use the app theme (white surface + green accent in light mode, dark surface + teal in dark mode), so they match the app and stay legible; the dark hide popover uses light icons `#E8F3F0` on `#101D19` (>12:1) |
| Font scale | Cards and panel wrap; the panel re-anchors on any height change, which also covers a larger font |

---

## 14. Design decisions worth knowing before changing anything

1. **Hand visibility = permission AND user choice.** Visibility follows both the overlay permission
   and the `Show floating hand` preference (ADR-021): hiding the hand also stops the run so there is
   no invisible tap loop, and Start brings the hand back automatically.
2. **Settings are in the panel.** Not because a modal is nicer, but because a background service
   cannot reliably raise an activity, and because retargeting should not interrupt the tapped app.
   The `Open` pill is the escape hatch to the full app.
3. **No shadow, ever.** Compose's `shadowElevation` inside a WindowManager window paints a plate, not
   a shadow. It was read as "a non-transparent background" twice.
4. **No dim-behind scrim.** It was read as "a shadow on the background".
5. **The panel re-anchors on layout, not on intent.** Anything that repositions from a `post {}` will
   read stale height and drift by half the delta.
6. **Start refuses; it never "tries anyway".** A refused start is a sentence the user can act on; a
   start that silently swallows its taps is a bug report.
7. **Two Toasts, not one.** One Toast ends at ~3.8 s; the accessibility scroll lands at ~2.5 s. A
   single line would end before the thing it announced.
8. **The nine-grid in the app is small.** It is an indicator. The full-screen picker is where aiming
   happens.
9. **One action at a time, chosen in the Control card (1.7.0; hidden cards 1.7.1).** Tap or Scroll
   is a persisted `action`, switched by a `Tap | Scroll` two-segment control directly above the
   Start button; the button names the action and the headline matches. Only the current action's
   config card is rendered — the other is **hidden**, not dimmed to 50 % (1.7.1) — so the page
   never shows a dead control. Locked while running.
10. **The scroll arrow is the page's direction, not the finger's.** `Down` = see content further
    down = finger swipes up. The subtitle `Direction the page moves. Every swipe runs through the
    centre of the screen.` carries the definition; the semantic lives in `ScrollGeometry` only.
11. **A scroll is a plain straight swipe through the centre.** 350 ms, central 50 % of the usable
    area (≥ 25 % clear of every edge), resolved at fire time like a cell or a point. No curve, no
    per-app tuning, no screen reading. **Never guarded by the floating hand** (1.7.1): the hand's
    position is irrelevant to a centre swipe, so it can neither refuse a scroll run nor skip a tick.
12. **The budget counts actions.** One delivered tap or one delivered scroll is one unit; the
    persisted key stays `stop_after_taps` so existing installs need no migration.
13. **Compact controls, slim direction row (1.7.1, tightened 1.7.2).** Form controls were oversized:
    the action switch is 34 dp, preset chips 30 dp, numeric fields 36 dp committed by the keyboard's
    Done key (**no `Apply` button**, 1.7.2 — fewer controls, one gesture), the Start button 46 dp
    and the pick buttons 36 dp; the four scroll directions sit in one 32 dp row (`← ↑ ↓ →`) instead
    of a two-row d-pad. The interval presets are `1 5 10 15 30 60` seconds (1.7.2).
