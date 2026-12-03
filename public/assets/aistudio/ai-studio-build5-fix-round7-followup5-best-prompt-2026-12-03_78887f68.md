# Round 7 follow-up #5 — BEST prompt (2026-12-03)

**Base: commit dc00384 — DO NOT REVERT.** The current main HEAD is
dc00384 ("feat: add calendar integration and landscape handling", pushed
3 Dec 2026 16:41 IST, parent 8b132ea). Build ON it. Do NOT revert to any
earlier commit. MochiMascot.kt, QrCodeGenerator.kt and
GlyfStrokeRecognizer.kt are all absent and must stay absent.

**Why this round:** follow-up #4 pushed dc00384, and a read-only
line-by-line audit of it (report:
`hidden_files/round7-followup4-audit-2026-12-03.md`) gave the verdict
**DO NOT SEND THE APK YET**. The APK pipeline audit already PASSED (CI
run #17 SUCCESS, artifact SHA matches, APK 73,391,267 bytes SHA
`2f17e44e…`, 20 WAVs, no banned terms) — the hold is on the **code**, not
the build. The audit found:

1. **The headline — the "real bend liquid glass" does not refract the
   live background at all.** The Kyant backdrop source in the overlay is
   an empty transparent Box, and the AGSL shader only displaces the
   pill's OWN pixels (self-refraction). The previous prompt told you the
   audit had confirmed the bend refracts the Kyant-captured live
   background. **That was wrong** — the earlier audit misread the
   backdrop wiring, and the code was re-checked line by line. See
   Step 1. This is the single biggest item in this round.
2. **7 of the 11 features are PARTIAL** with exact spec deviations
   (F1, F3, F6, F8, F12, F15, 16th — see Step 2). The other 4 (F2, F5,
   F10, F14) are CONFIRMED and must not regress (see Step 5).
3. **Step 3 (panel rebuilds) was NOT met** — Search/Music/Vault bodies
   were not rebuilt new, and the ExpandedIslandCard is still 50% old
   (see Step 4). MediumPillView was rewritten 659 → 1,150 lines with
   only 26% survival — do NOT rewrite it again.
4. **`MIGRATION_1_2` creates `local_tasks` with the wrong schema**
   (see Step 3).
5. **User-reported symptom (Alex, 3 Dec 17:20 IST):** in Liquid Glass
   mode a weird bad colour appears on top. It is NOT a Settings glitch.
   Diagnosis from the audit: the AGSL shader warps the pill's own
   gradient/border at the rim (self-refraction) — that is what produces
   the weird colour. Fixing the background source fixes the colour (see
   Step 1).

Every item below names the exact behaviour — do not guess, do not
redesign, do not invent. Implement exactly what is named.

**Phone:** Redmi Note 10 Pro, Android 13 / MIUI 14, 1080x2400, centered
punch-hole camera, cutout 74x93px ≈ 26x33dp, top 0dp, 120Hz, no SIM.

---

## Step 0 — Verify the base (FIRST — do not skip)

1. **SAVE the workspace** so nothing is lost.
2. Verify the base is exactly dc00384: `git log -1` must show
   `dc0038410f38f5cc1a710ae345e651b403bb4bb3` ("feat: add calendar
   integration and landscape handling", parent 8b132ea). If HEAD is
   anything else, STOP and report it — do not build on the wrong base,
   and do NOT revert to any earlier commit.
3. Verify the 7 foundation files from follow-up #4 are present as they
   are in dc00384 (all 7 changed in that commit — none carried over
   byte-identical from 8b132ea, so "present" means the dc00384 content
   is there):
   - `app/src/main/AndroidManifest.xml` — `READ_CALENDAR` (`:22`) and
     `WRITE_SETTINGS` (`:15`) added.
   - `app/src/main/java/com/example/ui/theme/Color.kt` — app-icon
     dominant vibrant accent extractor with LRU cache (F5).
   - `app/src/main/java/com/example/notifications/NotificationEntities.kt`
     — `ChannelRuleEntity`/`Dao` (F10), `LocalTaskEntity`/`Dao` (F15),
     `AppIconAccentEntity`.
   - `app/src/main/java/com/example/system/AppDatabase.kt` — database
     v3, `exportSchema = true`, `MIGRATION_1_2` + `MIGRATION_2_3`,
     no `fallbackToDestructiveMigration`.
   - `app/src/main/java/com/example/system/SettingsRepository.kt` —
     Round 4 settings toggles (adaptive app accent, anti-spam cooldown,
     calendar events, hide in landscape, auto-rotate tilt button).
   - `app/src/main/java/com/example/island/IslandState.kt` — F5 icon
     accent, F8 charge ETA, F10 channel metadata, F12 `CalendarEvent`,
     F14 `isLandscapeHidden`, 16th `pendingRotateRotation` state fields.
   - `app/src/main/java/com/example/island/IslandController.kt` —
     landscape queue, calendar sync, tilt state, OTP lock-redaction,
     charge ETA in Charging `isVisuallySame`.
4. Read the audit report
   (`hidden_files/round7-followup4-audit-2026-12-03.md`) in full before
   writing anything — its §1, §2, §3, §7 and §10 name every deviation
   this round must fix, with file:line anchors. Do not re-derive the
   deviations from memory; the audit is the authority.

---

## Step 1 — THE BEND (the core of this round — read all of it first)

### 1a. What is actually wrong (verified in code, not guessed)

- The overlay window's Kyant backdrop source is an **empty transparent
  Box** (`app/src/main/java/com/example/island/OverlayWindowHost.kt:261-268`):
  ```kotlin
  val overlayBackdrop = rememberLayerBackdrop()
  Box(modifier = Modifier.fillMaxSize()) {
      Box(modifier = Modifier.fillMaxSize()
          .layerBackdrop(overlayBackdrop)
          .background(ComposeColor.Transparent))   // no children, nothing drawn
      CompositionLocalProvider(LocalAppBackdrop provides overlayBackdrop) {
          IslandOverlayRoot(...)
      }
  }
  ```
  `IslandOverlayRoot` is a *sibling* of the `layerBackdrop` Box, not a
  child of it. Per the Kyant Backdrop library's own documentation,
  `layerBackdrop` records "the content of a Composable as a sampling
  source" — the source here has no content, so the backdrop layer is
  transparent. The library also requires source and destination to be in
  the same window — the foreground app behind the overlay window can
  never be a Kyant source.
- **No MediaProjection, no PixelCopy, no screenshot bitmap feeds the
  backdrop anywhere in the overlay path.** The only screenshot use is
  the Shelf 3-finger capture; the only bitmaps in the overlay are album
  art, app icons and video thumbnails. `LayerBackdrop` sources
  tree-wide: only `OverlayWindowHost.kt:266` (empty),
  `SettingsDetailScreen.kt:228` (in-app preview strip) and
  `ObsidianUiComponents.kt:99` (the app's own Activity background art —
  correct usage, but it is the app window, not the overlay).
- What the "bend" actually is today:
  1. Kyant `drawBackdrop` blur + lens over a **transparent** layer →
     contributes nothing visible.
  2. The AGSL shader `LIQUID_EDGE_AGSL`
     (`app/src/main/java/com/example/ui/theme/GlassSurface.kt:48-82`)
     applied as a `RenderEffect` on the pill's **own** content:
     `uniform shader content; … content.eval(fragCoord - disp +
     bendOffset)` (`GlassSurface.kt:70-72`) with `iRefractStrength`
     10.5 and `iBendScale` −112 (`GlassSurface.kt:191`). It displaces
     the pill's own pixels near the edges (`edgeMask` within 22 px of
     the superellipse edge) with RGB dispersion — i.e.
     **self-refraction**. In practice the warp mostly hits the pill's
     own background gradient/border at the rim (centre content has
     `edgeMask` 0), so it reads as an edge-rim effect, not background
     refraction.
  3. `FLAG_BLUR_BEHIND` system cross-window blur
     (`OverlayWindowHost.kt:688`, `blurBehindRadius` at `:703`) — the
     **only** real live-background effect in the overlay: blur-only, no
     bend, OEM-dependent (MIUI support unverified).
- The visible pill is therefore: obsidian underlay 0.34 + glass
  gradient + border + an edge-warp of its own content + (if MIUI
  supports it) system blur behind. It is **not** Apple liquid glass
  refracting the live background.
- **User-reported symptom this explains:** in Liquid Glass mode a weird
  bad colour appears on top. That is the self-warp (item 2 above)
  bending the pill's own gradient/border at the rim. It is NOT a
  Settings glitch. The fix is the real background source below — and
  until the real source exists, the self-warp must not produce phantom
  colours (see §1c).

### 1b. What the bend is (deepika reference — do not re-invent the optics)

The app's Liquid Glass look is based on deepika-builds/liquid-glass
(https://github.com/deepika-builds/liquid-glass, MIT, web/DOM only —
no Android code; the Android port re-implements the same
displacement-map idea in AGSL). Its exact mechanism, which the port
must keep:

- **Displacement map** (canvas → data URI): a red left→right ramp
  encodes X displacement and a blue top→bottom ramp encodes Y,
  combined with `globalCompositeOperation: "difference"`. A blurred,
  inset, 50%-gray rounded rect neutralizes the interior, confining
  refraction to an edge band. RGB(128, 128, ·) = neutral; deviation
  from 128 = push.
- **SVG filter:** `feImage` loads the map; **three
  `feDisplacementMap` passes at staggered scales** (scale,
  scale+chroma, scale+2*chroma), each isolated to one channel with
  `feColorMatrix`, recombined with `feBlend mode="screen"` → chromatic
  aberration (faint prism fringe) at the rim only.
- **`color-interpolation-filters="sRGB"` is mandatory.** SVG filters
  default to linearRGB, which re-maps the map's neutral gray and
  injects a constant phantom displacement over the whole element.
- **Defaults (do not change): scale −112** (−60 subtle, −180
  dramatic), chroma 6, border 0.07, mapBlur 12, blur 3, saturate 1.5,
  fallbackBlur 16. Displacement map generated ONCE on size change then
  reused; position-only moves need no new map; avoid elements larger
  than ~800px per side.
- **What the bend looks like:** strongest at the edges, centre stays
  clear — a ray hitting dead-on passes through unchanged, a ray at a
  steep angle bends the most. Only the edges distort the background;
  the flat centre stays transparent. Specular highlights are bright
  glints along the rims. Chromatic dispersion is a faint fringe exactly
  where the bending is strongest, nowhere else — a strong rainbow
  everywhere is an artefact, not Apple glass. Two variants: Regular
  glass (refraction + light blur, keeps text legible) and Clear glass
  (refraction only, for chips / toolbars). Glass is for
  controls/navigation only, never the content layer; never stack glass
  on glass.
- **Refraction ≠ blur.** Classic blur scatters the background into a
  soft haze. Liquid Glass bends it, so content under a button stays
  recognisable but looks warped, like through a lens. A heavy blur
  destroys the very structure the lens needs to bend — the blur in a
  real lens pipeline is deliberately light. A uniformly milky panel is
  blur, not a lens; a real lens is sharp/clear in the centre and warped
  only in a rim band.
- **The missing piece is the SOURCE IMAGE, not the shader.** On the
  web, `backdrop-filter` samples the real DOM content behind the
  element. On Android, `RenderEffect` only sees a node's OWN content —
  that is why the current port self-refracts. The shader
  (`LIQUID_EDGE_AGSL`, `iBendScale` −112) is fine and stays; it needs a
  real captured background bitmap as its input instead of the pill's own
  content. Do not change the bend value, do not re-implement the
  shader, do not fold the bend into Apple Liquid.

### 1c. Build the real live-background capture (the actual work)

- **The hard Android constraint (state it in your report):** on API 33
  there is no public API that hands an overlay the live pixels behind
  it for a custom refraction shader — `RenderEffect` only sees a node's
  OWN content, window blur is blur-only and gated
  (`isCrossWindowBlurEnabled()`), and `setBackdropRenderEffect` is SDK
  37.2 (~0% install base). So the background MUST be captured. The
  correct pattern: capture into a downscaled bitmap (2× downscale),
  guard self-capture, hash a sparse pixel grid and repaint only on hash
  change (never `invalidate()` on every capture — that is a
  perpetual-motion machine burning battery on a static screen), compile
  the shader ONCE at construction and reuse it every frame.
- **Capture path — use MediaProjection.** `PixelCopy` is for your own
  Window only and cannot see the foreground app behind the overlay
  window. `MediaProjection` is the only cross-window path: user consent
  per session (`MediaProjectionManager.createScreenCaptureIntent()`),
  foreground service (`FOREGROUND_SERVICE_MEDIA_PROJECTION`), started
  before `getMediaProjection()`. It stops when the device locks — the
  glass must fall back to blur-only while locked, never crash, never
  show a stale frame as if it were live.
- **Self-capture guard (mandatory):** an `isCapturing` flag that hides
  the glass (the island pill itself) from its own capture pass. Without
  it the glass recurses into itself — that is exactly the self-warp
  producing today's weird colour. The capture must contain the
  background ONLY, never the pill.
- **Throttling and staleness:** capture only while the island is
  visible in Liquid Glass mode; refresh on a throttle (only when the
  background changed — hash a sparse pixel grid, repaint only on hash
  change). A stale capture is worse than blur: if the captured frame is
  older than the motion behind the island, the bent image must be
  marked stale and the glass must fall back to blur-only until a fresh
  frame arrives. Never present a frozen bent image as live.
- **FLAG_SECURE and SurfaceView:** `FLAG_SECURE` windows come out
  black in a capture, and `SurfaceView` content (video, camera, maps)
  cannot be captured this way. That is expected and acceptable — over
  those, the glass shows blur-only (dark, legible), never a black hole
  and never a fake bent image. Document both as known limits in your
  report.
- **Consent flow:** ask for the capture permission ONCE, the first time
  the user switches to Liquid Glass mode, with a one-line explanation
  ("Liquid Glass bends the live background — allow screen capture so
  the glass can see it"). Never demand it at setup. If the user
  declines, Liquid Glass falls back to blur-only and the app says so
  plainly in Settings — never a crash, never a silent fake bend.
- **Feed the shader:** the captured background bitmap becomes the
  shader's backdrop input (replacing the `content` self-sampling for
  the refraction pass). Keep the deepika displacement (edge band only,
  centre clear, faint chroma fringe at the rim only, `iBendScale`
  −112). The bent image must be the wallpaper/app BEHIND the island
  and must change when the app behind changes.
- **Fix the weird colour on top (user-reported):** with the real
  background feeding the shader, the self-warp of the pill's own
  gradient/border disappears — that is the fix. If any self-warp
  remains anywhere in the Liquid Glass path, remove it or clamp it so
  no phantom colour can appear at the rim. Verify with the checklist
  below: no warped own-content at the rim, no bad colour on top, in
  any state (idle pill, line, medium, expanded).
- **Apple Liquid stays EXACTLY as it is — blur only, no bend shader,
  untouched.** Liquid Glass is the separate look with the real bend.
  Settings Look = Dark / Apple Liquid / Liquid Glass, default Liquid
  Glass.
- **If a real capture is genuinely impossible on API 33 in an overlay
  window, say so honestly** in your report with the exact platform
  reason (which API, which error, which doc) — and re-scope the Liquid
  Glass look to blur-only with the bend claim dropped everywhere (UI
  copy, Settings description, code comments). What you must NOT do is
  claim bend while still self-refracting. A build that claims bend
  without a live-background source fails this round.

### 1d. Verification checklist (do this on the phone, not in a folder)

Put a striped/grid/text wallpaper (or a scrolling list with sharp text)
behind the pill/card and drag or scroll it — the pattern must visibly
warp/magnify at the rim and slide continuously, not just get softer.
Centre stays clear/legible while the rim band bends. The rim is
readable from the bend + a crisp rim light/hairline, not from an opaque
border. Chromatic fringe is faint and only at the rim. The bent image
must update live in the same frame as the content behind moves — a
frozen bent image = stale capture. The bent content must be the
wallpaper/app BEHIND the island and must change when the app behind
changes — **if the "bend" shows the pill's own icons/text warped, that
is the shader sampling its own node (the self-capture bug) and the fix
is NOT done.** On a short pill, look down the middle for a hard seam
where top/bottom lens rings meet — a correct implementation fades the
lens there. No weird colour on top in Liquid Glass mode, in any state.
If the background does not show through, bent, the fix is not done.

---
## Step 2 — The 7 PARTIAL features (fix exactly these deviations)

Each feature below is already present in dc00384 — do not rebuild it
from scratch. Fix ONLY the named deviations, and keep everything the
audit marked as present. The other 4 features (F2, F5, F10, F14) are
CONFIRMED — verify them as intact in Step 5, do not touch them except
to fix a regression you introduce.

### F1 — Notification actions (2×2 grid + inline confirm + snooze text)

**Present — keep:** `notifications/NotificationChannelHelper.kt` (180
lines): `isApproveAction` / `isDenyAction` match
Approve|Allow|Accept|Confirm / Deny|Reject|Decline|Block by title
substring (`:58-75`); `requiresDoubleConfirm` for pay/transfer/UPI/login
(`:77-86`); `executeAction` fires `PendingIntent.send()`, catches
`CanceledException` (`:88-100`); `cancelAndVerify` cancels + checks
still-present after 600 ms (`:102-118`); `snoozeNotification(key,
durationMs)` (`:120-128`); `getSnoozedKeys()` (`:130-137`). Expanded
card (`island/IslandOverlayRoot.kt:3559-3670, 3690-3700`): Approve/Deny
capsules from the source notification's own actions only, green/red
tint, double-tap confirm for money/login, Snooze orb with 15 m / 30 m /
1 h choices, Clear via `cancelAndVerify`, Open via contentIntent.
RemoteInput actions stay excluded.

**Fix exactly these 3 deviations:**
1. **2×2 action grid with disabled/greyed Approve/Deny when the
   source notification lacks them.** Today only actions actually present
   are rendered. The expanded card must always show the grid —
   `[✓ Approve] [✕ Deny] / [⏰ Snooze 15m] [🗑 Dismiss]` — with
   Approve/Deny disabled and greyed where the source notification
   carries no matching action, never hidden mid-layout (layout shift is
   un-Apple-like). A greyed button is an affordance the user can see;
   a missing button is a feature that looks broken.
2. **1.2 s inline confirm in the pill after Approve/Deny.** Today the
   card collapses immediately — zero matches for `Approved` / `Denied`
   in `IslandOverlayRoot.kt`. After firing the `PendingIntent` and
   cancelling, show `✓ Approved` / `✕ Denied` inline in the pill for
   1.2 s, then collapse to idle. If `PendingIntent.send()` throws
   `CanceledException`, show `Couldn't act — open the app` and do NOT
   dismiss.
3. **Snooze feedback text:** after snoozing show `Snoozed until HH:MM`
   for 2 s, then collapse. Today it says "Snoozed for 15m".
- **Do not change:** Approve/Deny only exist if the source notification
  itself carries them — never invent them. No Reply, ever — never show
  a text field or Reply button, even if the notification has a
  `RemoteInput` action.

### F3 — OTP must expire OUT of state (not just off the display)

**Present — keep:** `OtpExtractor.kt:31-40` (widened keywords, prefers
6-digit codes; notification-path only, no READ_SMS); listener
(`notifications/IslandNotificationListener.kt:378-420`) extracts the OTP,
sets `otpExpiresAtMs = now + 60_000`, lock-redacted title/text
"Verification code received / Unlock device to view"; compact pill
(`IslandOverlayRoot.kt:2014-2072`) monospaced spaced digits + "Copy"
button; medium Copy capsule (`:2925-2940`); expanded Copy + "Code
expires in m:ss" (`:3362-3364, :3444-3476, :3636-3638`);
`ClipboardMonitor.copySensitiveOtp` (`notes/ClipboardMonitor.kt:84-125`,
`EXTRA_IS_SENSITIVE = true`, never writes to Room, 60 s clipboard wipe);
`FLAG_SECURE` on the whole overlay window when an OTP is visible
(`island/OverlayWindowHost.kt:691-693`).

**Fix exactly this gap — OTP never expires out of state.** The
expanded-card countdown (`IslandOverlayRoot.kt:3375-3385`) only counts
down the *display*: the `LaunchedEffect` loops to 0 and `break`s. It
never clears `otpCode` in state and never collapses the pill. After 60 s
the code stays visible and copyable in the expanded card. **At 60 s
expiry: clear `otpCode` in state AND collapse the pill if it is showing
the OTP.** After expiry the code must be gone from state — not visible,
not copyable, not in any card. A newer OTP replaces the older one and
restarts the timer. The lock path stays as it is
(`IslandController.setDeviceLocked` clears it on lock at
`IslandController.kt:766, 776`) — add the expiry path alongside it, do
not replace the lock path.
- **Do not change:** detection stays notification-path only, no
  sender-plausibility check is required, no READ_SMS / RECEIVE_SMS.
  Copy stays one-tap with `EXTRA_IS_SENSITIVE`. Lock screen stays
  redacted (never render the code while locked).

### F6 — Spam ladder exactly as specified + per-app suppressed list

**Present — keep:** `notifications/SpamSuppressionEngine.kt` (202
lines): triggers ≥3 same package in 60 s, ≥6 in 5 m, duplicate
(package, title, text) in 30 s; exemptions OTP, CATEGORY_CALL/ALARM/
REMINDER/EVENT, silent, own app, `neverSuppressPackages`,
interacted-within-5-min; dedupe on normalised (package, title, text);
listener integration; History rows with `Suppressed ×N` badge and
`suppressedCount`; first burst shows as a summary line; suppressed count
in Home diagnostics (`suppressedLastHourCount/1h`).

**Fix exactly these 2 deviations:**
1. **Ladder exactly as specified:** first burst → show the first,
   suppress the rest for **60 s**; if the app posts again during
   cooldown, extend **once to 5 min**; a third burst in 10 min → **15
   min** for that package. Today the ladder advances on trigger AND
   every 3rd suppression during cooldown, and resets after 15 m quiet —
   that is not the spec. After cooldown, the next notification shows
   normally and the counter resets.
2. **Per-app "Suppressed N in last hour" Settings list.** Today there
   is only the single Home diagnostic count
   (`setup/SettingsDetailScreen.kt:1083`: "Suppressed
   ${islandState.suppressedLastHourCount} noisy bursts in the last
   hour. OTPs & calls stay exempt."). Add a per-app list in Settings
   showing, for each app with suppressions in the last hour, the app
   name and its suppressed count — so the user can see WHICH app was
   suppressed, not just a total.
- **Also fix:** the spam engine currently suppresses bare group
  summaries when children exist — that behaviour was not in the spec.
  Remove it, or keep it only if you can state in your report why it is
  correct and harmless. Do not silently keep unprompted behaviour.
- **Do not change:** exemptions, dedupe key, History badge, quiet
  summary line after a burst.

### F8 — Watts with one decimal, "(estimate)" label, Fast/Slow labels

**Present — keep:** `system/BatteryMonitor.kt` rewritten: `computeWatts`
= |µA|/1e6 × mV/1000, null on 0 / `MIN_VALUE` / ≤0 V, caps ≤150 W; EMA
α = 0.3, sample every 3.5 s while charging visible, stale >10 s → null;
trickle <0.5 W; `computeChargeTimeRemaining()` first, then 30 s
"Calculating…" window, then local %/min rate, then an 18 Wh
nominal-battery fallback; 2 s plug/unplug debounce.
`IslandState.Charging` gains `isTrickleCharging`,
`estimatedMinutesToFull`, `isEstimatingChargeTime`; `isVisuallySame`
includes them. UI: compact `67% · 18W`
(`IslandOverlayRoot.kt:1985-1996`), expanded big % + watts chip +
"≈ 42 min to full" / "Calculating time to full…" / "Trickle charging"
(`:2799-2800, :2943-2945, :3824-3856`).

**Fix exactly these 3 deviations:**
1. **Watts with ONE decimal** — `18.4 W`, not a rounded integer
   (`roundToInt() W`). Everywhere watts are shown (compact, line,
   expanded).
2. **ETA carries the "(estimate)" label** — `≈ 42 min to full
   (estimate)` / `Full in ~1 h 05 min (estimate)`. Never a bare
   `42 min`. Today the text is "≈ 42 min to full" with no label.
3. **Fast/Slow labels + non-static charger label** — show `Fast
   charging` if watts ≥15 W, `Slow charging` if <7.5 W. Today
   `pluggedLabel` is still static "Fast AC"
   (`BatteryMonitor.kt:309-310`) and no Fast/Slow labels exist
   anywhere.
- **Do not change:** the watts formula, the EMA, the stale/trickle
  handling, the "Calculating…" window, the debounce. If current is
  unavailable for >10 s, show `%` + `Charging` with no watts, never
  `0.0 W`.

### F12 — Calendar: description first, strict URL regex, Instances observer, dismissed IDs expire, greyed Join

**Present — keep:** `system/CalendarMonitor.kt` (247 lines): queries
`CalendarContract.Instances` [now−60 s, now+60 m], ALL_DAY=0, VISIBLE=1,
SYNC_EVENTS=1, END>now, BEGIN≤now+60 m, ORDER BY BEGIN ASC, polls every
60 s + ContentObserver, dismiss-in-memory, `extractMeetingUrl`,
`openEventOrJoin`. `AndroidManifest.xml:22` READ_CALENDAR present.
`IslandController.syncCalendarEvent` upserts `IslandActivity.CalendarEvent`
(priority 82); UI in all stages — compact "📅 14:30"-style title +
"in 12m" / "Now", expanded title/time/location + Join/Open + Dismiss
(`IslandOverlayRoot.kt:1906-1907, :2118-2140, :2954-2974, :3868-3935`).
`DynamicIslandApp.kt` wires monitor start + collectors + settings gate;
`MainActivity` onResume calls `calendarMonitor.refreshNow()`.

**Fix exactly these 5 deviations:**
1. **`extractMeetingUrl` checks DESCRIPTION first, then location.**
   Today it checks location first
   (`listOfNotNull(location, description)`). Swap the order.
2. **URL regex only for real meeting providers** — Meet
   (`meet.google.com`), Teams (`teams.microsoft.com`), Zoom
   (`zoom.us`, `*.zoom.us`), Webex (`webex.com`, `*.webex.com`),
   Jitsi (`meet.jit.si`). **Delete the catch-all `|[^\s<>()]+`
   alternative** — today it matches ANY URL, so any link in an event
   becomes a "meeting".
3. **ContentObserver on `CalendarContract.Instances.CONTENT_URI`, not
   `CalendarContract.Events.CONTENT_URI`.** Instances is the right table
   for recurring events; the observer must watch the table the query
   reads.
4. **Dismissed IDs are cleared when the event ends.** Today dismissed
   IDs are never cleared, so a dismissed recurring event stays
   dismissed for the app's lifetime, not just until its end. Dismiss
   hides that `EVENT_ID` until its end time (store dismissed IDs in
   memory only), then the ID is dropped.
5. **Join greyed state shows greyed "Join" with "Starts in 23 min",
   not an "Open" label.** Today the Join-greyed state shows "Open"
   instead. Join is enabled from 5 min before start until end; before
   that it shows `Join` greyed with `Starts in 23 min`.
- **Do not change:** the 60-minute window, the Instances query, the
  60 s poll, the READ_CALENDAR gate, the compact/line/expanded UI
  layout, the privacy rule (current event in memory only, no sync,
  no upload).

### F15 — Tasks: no island quick-add, done-check must show, 24 h cleanup, one ordering

**Present — keep:** `notes/TasksIslandPanel.kt` (489 lines):
`TasksIslandCompactSection` (max 4 incomplete rows, `+N more — open app`
footer, tap toggles, long-press deletes, empty "No tasks yet", all-done
"✓ All done") + `TasksFullManagerCard` (add, toggle, delete + Undo
snackbar, cap 50). Room: `LocalTaskEntity` (UUID id, title, isDone,
createdAt, sortOrder) + `TaskDao` (`observeIncomplete` ordered
sortOrder/createdAt, `observeAll`, `setDone`, `deleteById`, `upsert`,
counts). Wired into the island compact section and into
`setup/ContentTabScreens.kt` as a Tasks tab (filterMode 2).

**Fix exactly these 4 deviations:**
1. **REMOVE the island quick-add input row.** The spec said island-add
   is NOT required — add from the app only; the island is glance +
   check-off only. The island row must not contain an add input.
2. **The done-check icon must be able to show.** Today the island
   row's done-check can never show, because `visibleTasks` comes from
   `observeIncomplete()` only. Fix the data flow so a task the user
   just completed shows its check (strikethrough + fade + light
   haptic) before it leaves the list — the completed row must be
   visible with its check for that beat, not silently absent.
3. **Add the `deleteCompletedOlderThan(24h)` DAO method** (and call it
   on the existing cleanup path). Today no such method exists.
4. **One consistent ordering.** Today `observeAll` orders `isDone ASC,
   sortOrder ASC, createdAt DESC` while `observeIncomplete` orders
   `sortOrder ASC, createdAt DESC`. Pick one order and use it in both
   queries.
- **Do not change:** max 4 rows in the island, `+N more — open app`
   footer, cap 50 stored tasks, optimistic toggle, long-press Delete,
   undo snackbar in the app only, local-only (no cloud, no sync).

### 16th — Auto-rotate: Tier A must TOGGLE auto-rotate; Tier B must be a real feature

**Present — keep:** `system/TiltRotateMonitor.kt` (309 lines):
`OrientationEventListener`, tilt zones 60–120° → ROTATION_270 /
240–300° → ROTATION_90, 700 ms hold, 4 s auto-hide, guards (portrait
screen, auto-rotate OFF, not landscape-hidden, no OTP),
`WRITE_SETTINGS` check → opens `ACTION_MANAGE_WRITE_SETTINGS` with
MIUI Display-settings fallback. `IslandOverlayRoot.kt:1274-1320`
renders the floating "⟳ Rotate / Locked" chip clear of the cutout.
`WRITE_SETTINGS` declared in the manifest (`AndroidManifest.xml:15`,
with `tools:ignore="ProtectedPermissions"`).

**Fix Tier A exactly — it must TOGGLE auto-rotate, not lock rotation.**
Today `writeUserRotation` sets `ACCELEROMETER_ROTATION = 0` and writes
`USER_ROTATION` directly to the target rotation — a rotation **lock**,
not a system-rotate toggle — then verifies after 2 s and reverts with
"This app doesn't rotate" if still portrait. Change it: on tap, toggle
system auto-rotate ON via `Settings.System.putInt(
ACCELEROMETER_ROTATION, 1)` — which requires the `WRITE_SETTINGS`
permission (the user grants it once in system Settings). The foreground
app then rotates by the system, if that app supports rotation. This is
"rotate", not "lock" — to "lock", the button's second state toggles
auto-rotate back OFF once the desired orientation is reached, freezing
the current orientation. Label the button honestly: `Rotate` → after
tap, `Lock rotation` (toggles auto-rotate off). Keep the tap flow:
haptic tick → perform the Tier A toggle → show `Rotating…` for 800 ms
→ if the screen rotates, show `Locked in landscape — tap to unlock`
in the pill for 3 s; if it does not rotate within 2 s, show `This app
doesn't rotate` and revert the auto-rotate toggle.

**Fix Tier B exactly — make it a real feature, not a test hook.**
`MainActivity.setRequestedLandscape(landscape: Boolean)`
(`MainActivity.kt:79-86`, sets `requestedOrientation =
SCREEN_ORIENTATION_LANDSCAPE` / `UNSPECIFIED`) exists, but its **only
caller** is the Settings "Test Landscape Mode" button
(`SettingsDetailScreen.kt:1112`). The tilt flow never calls it. Wire
the tilt flow to call it, and add the user-facing **"Locked in
landscape — tap to unlock" pill state** from the tilt chip (tap to
unlock → `setRequestedLandscape(false)` → pill back to idle). Do not
claim Tier B rotates other apps — it rotates the island app's own
Activity only, and the code comment must say so.

**Do not change:** the trigger gates (700 ms stability hold, 60–120° /
240–300° zones with hysteresis, 4 s auto-hide, portrait screen,
auto-rotate OFF, not F14, no OTP), the `WRITE_SETTINGS` flow (requested
only when the user taps the rotate button without it, never demanded at
setup; if not granted, open the system "Modify system settings" screen
once with an explanation), the chip placement (never covering the camera
cutout). **Honesty rule (do not break it):** `setRequestedOrientation()`
only affects the caller's own Activity. An overlay Service cannot force
the foreground app (YouTube, Chrome, a game) to rotate. There is no
public API for a normal app to rotate + lock another app. Do NOT claim
otherwise anywhere in code or UI.

---
## Step 3 — Fix MIGRATION_1_2 (the local_tasks schema)

**The bug (audit §2):** `MIGRATION_1_2` creates `local_tasks` with
`id INTEGER PRIMARY KEY AUTOINCREMENT` and `isCompleted`, while the
entity uses `id TEXT` (UUID) and `isDone` — only repaired by
`MIGRATION_2_3` recreating the table. `MIGRATION_1_2` also has no
`mutedAt` column (added in 2_3) and no `app_icon_accents` table. A
v1→v3 upgrade therefore depends on both migrations running in order.

**Fix it in MIGRATION_1_2 itself:**
- `local_tasks` in `MIGRATION_1_2` must be created with the entity's
  schema: `id TEXT PRIMARY KEY` (UUID), `title TEXT`, `isDone INTEGER`
  (0/1, not `isCompleted`), `createdAt INTEGER`, `sortOrder INTEGER`.
- Add the `mutedAt` column to the channel-rules table in `MIGRATION_1_2`
  (it belongs there, not only in 2_3).
- Create the `app_icon_accents` table in `MIGRATION_1_2` (it belongs
  there, not only in 2_3).
- `MIGRATION_2_3` stays as-is — do NOT change it in a way that breaks
  v2→v3 upgrades. After the fix, a v1→v3 upgrade must NOT depend on
  2_3 repairing 1_2's table; 2_3 must be a no-op for a database that
  1_2 already built correctly.
- Keep/extend the Room migration test (1→2→3 preserves rows) and add a
  test that a v1 database migrated straight to v3 has the correct
  `local_tasks` schema (TEXT id, `isDone` column present, `isCompleted`
  absent).
- **Small cleanups (same files, do them now):** remove the dead
  `antiSpamCooldownMs` default 4000L leftover in
  `SettingsRepository.kt` (it is not the F6 ladder — dead config);
  remove the never-used private `toArgbCompat()` extension in
  `IslandNotificationListener.kt`.

---

## Step 4 — Panels: Search / Music / Vault rebuilt NEW (finish the rebuild)

The audit measured, vs ff55569 (same difflib method as the prior
audits): ExpandedIslandCard 50% non-trivial survival (unchanged from
the 8b132ea audit), Music 64%, Search 65%, Vault 60%. **Music is
near-untouched vs 8b132ea — only 8 lines changed** (adds
`.heightIn(max = 216.dp)`, padding/spacing 12/8 → 6 dp, lyrics card
58 → 54 dp). That is NOT a rebuild. Search/Vault gains are modest
padding/spacing edits plus the new video rows (F2), not rebuilds.

**Rebuild THOSE THREE panels' bodies new** in the liquid-glass
language, following the MediumPillView rebuild pattern that already
passed audit (Hero Stage, orb buttons, gauge rings, action capsules,
frosted stage, gradients, chooser dock). Also rebuild the
**ExpandedIslandCard body genuinely new** (it is still 50% old lines).

- **Search:** pill widens into the bar first (width-leads-height), the
  field fades in at handover; pinned apps + recent apps as glass chips;
  results as clean rows with app icon + name; one consistent bottom bar.
- **Music:** hero album-art shared transition (the 24–28 dp art in the
  compact pill IS the same view that grows into the large art); progress
  bar + back / pause / forward controls; visualiser bars staggered
  80–120 ms after handover; Lyrics only on the Lyrics-button tap
  (LRCLIB, already wired — do not change the lyrics source).
- **Vault (Shelf):** photo tiles fade + rise 8 dp, 15 ms stagger, like
  photos being laid down; recordings from F2 as video rows with
  thumbnail + Play / Share / Delete / Rename (see F2); the add-to-Shelf
  action plays the shelf-add sound with a single tile pop.
- **Rules for all three:** one shared 216dp content box for ALL tabs,
  card max width 388dp; content stays mounted across the morph;
  `AnimatedContent` for swaps; the per-feature signature animation from
  the interaction section (never a different morph); nothing cut off,
  nothing scrolling where it should fit.
- **MediumPillView: do NOT rewrite it again.** It grew 659 → 1,150
  lines with only 26% non-trivial survival vs ff55569, and the stage
  Alex sees most is largely new code with zero phone verification.
  Verify it as-is (Step 5, item 11) and fix ONLY what is broken in it —
  no new hero glow, no new badge labels, no tab-row rework in this
  round. If the features in Step 2 land cleanly, ~50% overall EIC
  survival is acceptable — do not gold-plate the rebuild past these
  three panels + the ExpandedIslandCard body.

---

## Step 5 — Must NOT regress (verify each in code, report each)

These were all CONFIRMED by the audit of dc00384 (audit §4). Verify
each is still intact and report each one — do not assume, do not change
them. Anchors are the dc00384 line numbers from that audit:

1. Morph underlay **0.34f** (`IslandOverlayRoot.kt:269`:
   `obsidianUnderlayAlpha = if (isLiquid) (0.34f * (1f - g) +
   targetBaseAlpha * g)`).
2. Arriving pill shows app icon + title + body snippet
   (`IslandOverlayRoot.kt:2082-2106`, `titleText` / `bodySnippet`).
3. `pillRatioX` has **zero matches** in the whole tree.
4. Apple hold/drag wired: `appleInteractiveGestureModifier` defined
   `IslandOverlayRoot.kt:762`, applied at `:911`; `APPLE_TOUCH_CUSHION_SCALE
   = 0.945f`, `HOLD_BLOOM_DELAY_MS = 85L`, `HOLD_BLOOM_THRESHOLD_MS =
   310L` (`MotionTokens.kt:336-338`); hold-bloom, rubber-band drag,
   detent pop.
5. LINE mode: 204×42dp, 208dp hard cap
   (`DeadZoneGeometry.kt:92-94`), two-stage open/close.
6. Idle thin ring + slider 18–44dp (default 26dp)
   (`island/CalibrationScreen.kt:433`,
   `testTag("calibration_ring_diameter_slider")`;
   `DeadZoneGeometry.kt:119` `coerceIn(18f, 44f)`, default 26f); ring is
   a 1dp stroke, transparent centre — never a solid disc.
7. Sounds: `USAGE_MEDIA` / `CONTENT_TYPE_MUSIC`
   (`system/IslandSoundManager.kt:88-96`), retry queue, "Play test
   sound" button (`setup/SettingsDetailScreen.kt:848`,
   `testTag("motion_test_sound_btn")`).
8. Drag-to-volume: horizontal-drag volume bar
   (`island/IslandToolsAndModules.kt:1100-1119`,
   `detectHorizontalDragGestures`, `testTag("tools_volume_slider")`,
   `setStreamVolume(STREAM_MUSIC)`).
9. Home rebuilt — `HomeHubScreen.kt` must NOT be byte-identical to
   `50dd8fc`.
10. Spec springs (open 0.74/247, close 0.80/341, handover 438,
    threshold 0.85, close fade 32 ms — `MotionTokens.kt:74-81`). These
    are Droppy-measured values from Apple's real island on a MacBook
    Pro (120 Hz), labelled as measured/derived — do not present them as
    Apple-published.
11. **MediumPillView verified-not-rewritten.** Verify it as-is and fix
    only what is broken (Step 4). Do NOT rewrite it again.
12. Floating windows wired (`launchAppInFloatingWindow` call sites
    `IslandToolsAndModules.kt:522, 530, 665, 710`).
13. Audio features in all four UI stages: volume HUD rendered at
    `IslandOverlayRoot.kt:1899, 2189, 2347, 2830, 2982, 4044`;
    ringer-mode + earbuds-battery `AlertKind` handling (`:1490-1491,
    :2367-2368, :2377-2378`); `AudioSystemMonitor.kt` untouched; 20
    WAVs in the APK.
14. Gestures: touch window = drawn width + 12dp; fling thresholds
    190/210 px/s (`OverlayWindowHost.kt:365-366, 796`).

**Also verify the 4 CONFIRMED features from follow-up #4 are still
intact** (do not touch them except to fix a regression you introduce):
F2 (recording filename `Screen_YYYY-MM-DD_HHMM.mp4` + Shelf video rows
Play / Share / Rename / Delete), F5 (Palette accent extractor, icon
downscaled to 64×64, Vibrant → Dominant → Dark Vibrant → Muted,
accent only on ring/glow/button tint — never flood the pill), F10
(per-channel mute: Room `ChannelRuleEntity`, channel-list UI with mute
Switches, system-settings deep-link, zero `updateNotificationChannel`
calls), F14 (landscape-hide: `DisplayManager.DisplayListener` + 300 ms
debounce, queue cap 12, drain max age 60 s OTP / 120 s normal, "Missed
while rotated" History rows).

**Interaction — what Apple actually does (researched fact, not
invention; keep the existing behaviour, do not re-invent it):**
touch-and-hold = expand (Apple HIG — the expanded presentation stays
open after the finger lifts, collapses via swipe up); tap = open the
app / switch activity (Apple's rule) — THIS APP keeps tap-to-expand,
which is Alex's choice, not Apple's, and must not change;
**hold-and-drag / stretch / rubber-band is NOT Apple behaviour**
(Apple documents NO drag gesture on the island at all — the stretchy
hold-and-drag already in this app is the app's own enhancement: keep
it, verify it is intact, do not claim it is Apple's, do not remove
it); the island is one continuous shape that grows/shrinks around the
camera, never jumps or crossfades; alerts show the expanded
presentation for essential updates only (Apple publishes NO
auto-dismiss duration — the app's 2 s dwell is a design choice, keep
it); when locked, the island is NOT used (Live Activities show as a
banner at the bottom of the Lock Screen); **OTP in the island is NOT an
Apple feature** (keep it, label it as clone-only in the code comment,
never claim Apple does it); max animation duration for Live Activities
is 2 seconds (Apple HIG); no Apple-published island spring numbers
exist — the springs in this app are Droppy-measured, labelled as such;
no Apple documentation mentions haptics for the island (the app's
subtle haptic is an approximation, keep it, do not claim it is
documented Apple behaviour); 120Hz is system-wide ProMotion, no
island-specific handling — render at the display's max refresh with
frame pacing, drop to low refresh when idle.

**The one morph (mandatory architecture — already in the app, verify
it):** ONE `updateTransition`, ONE progress scalar `p ∈ [0,1]`, ONE
owner. Width, height, radius, offset, alpha, scale are pure functions
of `p`. No per-property `animate*AsState` on the shell. Open spring
`spring(0.74f, 247f)`; close `spring(0.80f, 341f)`; reduced motion
`spring(1.0f, 438f)`. Width leads height (height ~60 ms behind width);
radius is derived from the animated size, never animated independently.
Handover: content alpha/scale start at `p ≥ 0.85`, fade 50 ms, scale
0.95 → 1.0. Close: content gone in the first 35 ms, shell closes
alone. State targets: idle circle ≈26×33 dp; music capsule ≤210×37 dp;
full card ≤369 dp wide. Glitch gates: no composition-phase read of
morph progress; overlay window sized once, no `updateViewLayout`
during the morph; one parent RenderEffect, created once, blur radius
static during the morph; content stays mounted across the morph; album
art uses `SharedTransitionLayout`; content swaps use `AnimatedContent`
with `SizeTransform(clip = true)`. Per-feature signatures (content
only — the shell spring never changes): Music — hero album-art shared
transition, visualiser bars stagger 80–120 ms after handover; Timer —
odometer digit slide, ring sweep linear, finish pop once; Alerts —
drop, dwell exactly 2000 ms, exit on close spring; Tools — 6 toggles
cascade, 20 ms stagger; Notes — content cross-dissolve 360 ms; Search
— pill widens into the bar first, field fades in at handover; Shelf —
tiles fade + rise 8 dp, 15 ms stagger. Bottom bar: one component for
all cards, sliding pill indicator, asymmetric two-edge spring; active
icon scale → 1.12; the same card must never show two different bottom
bars. Performance: redraw ONLY when a visible value changes; at rest
the island draws nothing; no `drawShadow`/elevation shadow on the
animating shell; no per-frame RenderEffect allocation; no animated
blur radius; no animated padding. Sounds: already wired (`USAGE_MEDIA`,
20 WAVs, retry queue, "Play test sound" button) — new features use the
existing sounds with their haptic partners; do not re-render the sound
set in this round.

---
## Step 6 — Keep-outs (unchanged)

Mochi stays deleted. NO QR Gen, NO Glyf Pad, NO reply-from-island (F4
was dropped by Alex — the listener must keep excluding `RemoteInput`
actions), NO "Go Premium" anywhere — the app is FREE. Apple Liquid
stays blur-only, untouched. INTERNET is lrclib-only (lyrics) — only
`https://lrclib.net` in `LrclibClient.kt` with `ALLOWED_HOST =
"lrclib.net"`, plus the approved `https://www.google.com/search` in
`SearchEngine.kt`. Do NOT build: calls, rides/deliveries/navigation,
weather/live scores, idle widgets, dual-island, face-scan unlock. Do NOT
change the package identity (`com.aistudio.dynamicisland.k7m2px`) or the
app name. Do NOT add any new permission beyond what is already added
(`READ_CALENDAR`, `WRITE_SETTINGS`); `WRITE_SETTINGS` (16th) is
requested only when the user taps the rotate button without it, never
demanded at setup. No feature may need Android 16 or HyperOS — the
phone is Android 13 / MIUI 14. Do NOT change the 3 fixes (morph
underlay 0.34f, zero `pillRatioX`, arriving pill icon + title + body
snippet) or the Apple hold/drag work. Do NOT re-add the island
quick-add row (F15, Step 2) or any dropped item. Do NOT claim the bend
while self-refracting (Step 1).

---

## Step 7 — Tests, build, push, honest report

1. Run the unit/Robolectric tests and `assembleDebug` until both are
   green. Report the exact test count (do not round, do not claim a
   number you did not see). Add tests for the new/changed behaviour
   where it is testable: the bend capture path (self-capture guard hides
   the pill from its own capture pass; stale frame falls back to
   blur-only; FLAG_SECURE / SurfaceView frames fall back to blur-only);
   OTP expiry clears state + collapses the pill at 60 s; F6 ladder
   (60 s → extend once to 5 min → third burst in 10 min to 15 min);
   per-app suppressed list; F12 meeting-URL regex (description first,
   providers only, no catch-all) + dismissed IDs cleared at event end;
   F15 ordering consistency + `deleteCompletedOlderThan(24h)`; Tier A
   toggles `ACCELEROMETER_ROTATION` to 1; Tier B tilt flow calls
   `setRequestedLandscape`; Room migration 1→2→3 preserves rows and a
   v1→v3 migration has the correct `local_tasks` schema.
2. Verify these gates in code BEFORE pushing, and report each one:
   - The base is dc00384 (Step 0) and the 7 foundation files are
     present.
   - The bend refracts the REAL live background (Step 1 checklist) —
     or, if genuinely impossible, the honest re-scope with the exact
     platform reason and the bend claim dropped everywhere. A build
     that claims bend while self-refracting fails this round.
   - The Liquid Glass weird-colour-on-top glitch is gone in every
     state (idle pill, line, medium, expanded).
   - Each of the 7 partial features in Step 2 is fixed end to end —
     report them one by one. For any deviation you could NOT fix, say
     exactly which one and why (not a vague "not possible").
   - `MIGRATION_1_2` builds the correct schema (Step 3).
   - The 3 panels in Step 4 are rebuilt — report the new line-survival
     % vs ff55569 for Search, Music and Vault, and for the
     ExpandedIslandCard body. MediumPillView was NOT rewritten again.
   - The 14 must-not-regress items in Step 5 are all still intact, and
     the 4 CONFIRMED features (F2, F5, F10, F14) are still intact.
   - Grep: zero references to Mochi, QR Gen, Glyf Pad, "Go Premium",
     "Shels", "Tnols".
   - Apple Liquid is still blur-only.
3. Push via the GitHub sync panel to
   `everyoneplsshutup-bit/dynamic-island-android`, branch `main`. If the
   sync panel asks to connect GitHub, connect the
   `everyoneplsshutup-bit` repository. If the push fails, STOP and report
   exactly why — do NOT fork, do NOT push to another repo or branch.
4. Report: the commit SHA, every feature applied (per-feature list —
   the 7 fixed partials + the 4 still-confirmed), the test count, the
   panel line-survival % vs ff55569, and an HONEST list of what you
   could NOT verify (phone-only checks: real Redmi Note 10 Pro / MIUI 14
   rendering of the bend over live apps, the MediaProjection consent
   flow on MIUI 14, FLAG_SECURE / SurfaceView black frames in the
   capture, physical punch-hole alignment, 120Hz morph smoothness,
   `FLAG_SECURE` on the OTP overlay window on MIUI 14,
   `BATTERY_PROPERTY_CURRENT_NOW` returning a usable value while
   fast-charging on this phone, `ACCELEROMETER_ROTATION` toggle
   honoured by MIUI 14, `getNotificationChannels()` completeness on
   MIUI 14, Accessibility / NotificationListener / ScreenRecorder
   toggles, live lrclib.net lyrics fetch). No SHA = not done. If you hit the daily model
   limit mid-run, STOP and say exactly how far you got.

**Process:** work one section at a time, in order Step 0 → Step 7. Do
not skip a section. Do not redesign anything not named here. Do not add
features not named here. If the run stops with "Failed to read file",
retry once from where it stopped — do not restart from scratch. If the
daily limit hits mid-run, STOP and report exactly how far you got.
