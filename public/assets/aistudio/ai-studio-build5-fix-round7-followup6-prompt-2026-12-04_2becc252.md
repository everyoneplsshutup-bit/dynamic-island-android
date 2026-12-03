# Follow-up #6 — narrow fix on faa78c9 (Round 7, Dynamic Island)

Base: commit faa78c9 (faa78c91274b054e0ba54e1062f46fc1b3ed2074). Do NOT revert anything else. An independent code audit of faa78c9 confirms the following are DONE and must NOT regress:
- REAL BEND: MediaProjection frames feed the AGSL `backgroundTex` refraction; self-refraction removed; FLAG_SECURE / SurfaceView / lock / stale >1200 ms fall back to blur-only.
- All 7 features CONFIRMED: F1 2x2 grid + 1.2 s confirm + snooze; F3 OTP expires out of state + pill collapses; F6 spam ladder 60 s -> extend once 5 m -> 3rd burst 15 m + per-app list; F8 watts 1 decimal + "(estimate)" + Fast/Slow labels; F12 description-first URL + provider-only regex + Instances observer + dismissal expiry + greyed Join; F15 no island quick-add + done-check shows + 24 h cleanup + one ordering; 16th Tier A toggles ACCELEROMETER_ROTATION to 1, Tier B calls MainActivity.setRequestedLandscape.
- MIGRATION_1_2 FIXED (correct TEXT-UUID schema, mutedAt, app_icon_accents).
- Step 5 must-not-regress: all 14 items + F2/F5/F10/F14 + 3 earlier fixes + Apple hold/drag intact. Step 6 keep-outs clean (zero Mochi/QR/Glyf/"Go Premium"/Reply/RemoteInput; package unchanged; INTERNET lrclib-only; zero READ_SMS). 49 tests.
- CI run #18 for faa78c9: SUCCESS (clean debug build).

## What still fails — fix ONLY this (Step 4: Search / Music / Vault NOT rebuilt NEW)

The audit measured line-survival vs ff55569 (non-trivial lines). These three panels are still mostly old code:

1. **MusicExpandedView — 58% survival (62% set).** The named new structure is ENTIRELY ABSENT: zero `sharedElement` / `SharedTransition` matches anywhere in the source. Rebuild Music NEW, and this time include the hero shared-element transition (the pill-to-panel hero morph).
2. **SearchIslandPanel — 62% survival (71% set).** The pinned+recent chip strip is new, but the body is still old. Rebuild the body NEW.
3. **VaultIslandPanel — 64% survival (70% set).** Rebuild NEW.

Do NOT touch ExpandedIslandCard (28% survival — already rebuilt NEW) or MediumPillView (96% vs dc00384 — already correct, do not rewrite it again). Do NOT touch the bend / MediaProjection capture path while rebuilding these panels.

After rebuilding, state the new line-survival % vs ff55569 for each of the three panels (they must be clearly NEW, not a tweak).

## Two cleanups

4. **Revert `.env.example`.** It now ships an uncommented dummy `GEMINI_API_KEY=<redacted>` line, and the Secrets Gradle Plugin reads it as the default properties file, so it is packaged as a BuildConfig constant. Comment it out / remove the line. No key placeholder may ship in the app.
5. **Remove the committed prompt .md from `public/assets/aistudio/`.** The follow-up #5 prompt file does not belong in the app assets. Delete it from the repo.

## One small fix

6. **Medium charging chip** (`IslandOverlayRoot.kt:2935`): shows "≈42m" without "(estimate)". Change it to "≈42m (estimate)".

## Gates (same as before)

- Re-verify the 14 must-not-regress items + F2/F5/F10/F14 + 3 earlier fixes + Apple hold/drag + keep-outs. State the exact test count with test-class names and counts.
- Push via GitHub sync to the same repo (everyoneplsshutup-bit/dynamic-island-android, main). No commit SHA = not done.
- Report: new commit SHA, test count, per-panel survival % for Search / Music / Vault, and confirmation the .env.example and prompt-md cleanups are in the diff.
