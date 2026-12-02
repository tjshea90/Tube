# Tube — ad-free YouTube client for a 2 GB Android 10 Go tablet (MT8168, armeabi-v7a, no Google Play Services)

## FIRST THING EVERY SESSION (cold resume)
1. `bash tools/resume.sh` (also runs automatically via SessionStart hook) — shows git/remote state + NEXT STEPS.
2. Read `HANDOFF.md` fully. It is the source of truth for what is done / in progress / next.
3. If the report says **NO GIT REMOTE** or **Unpushed commits > 0**: fix that before anything else
   (`add_repo` tjshea90/Tube with push access, `git remote add origin ...`, then `bash tools/checkpoint.sh "sync"`).
4. Continue from `## NEXT STEPS` in HANDOFF.md. Do not redo anything under `## Done`.

## Interruption protocol (the user's usage limit can cut a session at any moment)
Checkpoint ladder — all automatic via `.claude/settings.json` hooks + `tools/checkpoint.sh`:
- **L0** every Write/Edit → throttled (90 s) `wip:` commit + background push
- **L1** end of every turn (Stop hook) → forced `wip:` commit + push
- **L2** after each finished unit of work → `bash tools/checkpoint.sh "feat: ..."` (real message)
- **L3** each milestone → `bash tools/checkpoint.sh --tag mN-name "msg"` AND update HANDOFF.md
  (Done / NEXT STEPS must be accurate *before* tagging). A `milestone(NAME): ...` commit makes CI publish a GitHub Release with the APK (tag pushes are 403 from the cloud proxy).
Rule: before starting any task >10 minutes, write its plan + first step under `## NEXT STEPS` in HANDOFF.md.
Rule: never leave HANDOFF.md describing work that isn't in a commit.

## Target device & budgets (skill: low-ram-android)
Android 10 (minSdk 29), Go edition, 2 GB RAM, Cortex-A53 x4, 32-bit → release APK is `armeabi-v7a`.
Budgets: APK < 40 MB, PSS ≤ 90 MB idle, cold start < 5 s. Go disables PiP / overlays / split-screen → never depend on them.
No largeHeap, no polling, no off-screen services except active playback/download. Bound every list and cache.
Default playback ≤ 720p H.264 (+ AAC); the MT8168 hardware decodes H.264 reliably, VP9/AV1 are not assumed.

## Stack (keep it small)
Kotlin · Jetpack Compose Material 3 (static dark theme, no dynamic color on Android 10) · Media3 ExoPlayer + MediaSession ·
NewPipeExtractor (JitPack, no Google APIs, no sign-in; streams played as per-stream DASH like NewPipe — see HANDOFF) · OkHttp 5 · Coil 3 · own tiny JSON store (org.json) · no Room/Hilt/Navigation lib.
All local data (subscriptions, history, positions) lives in `filesDir/*.json`; import/export for backup.

## Build / verify
- `./gradlew :app:assembleDebug` · `./gradlew :app:assembleRelease` (R8+shrink) · `./gradlew :app:testDebugUnitTest`
- Live YouTube extraction smoke test (needs network): `./gradlew :app:testDebugUnitTest -Plive=true --tests '*LiveExtractTest*'`
- After ANY dependency change: `./gradlew :app:assembleDebug && python3 tools/apicheck.py` (finds calls to APIs missing on Android 10 — the NoSuchMethodError class of bug).
- No emulator in the cloud container; on-device behaviour is only verified by the user's tablet or CI. Say so honestly.
- Release APK path: `app/build/outputs/apk/release/app-release.apk` (signed with the committed non-secret debug-style key so updates install over each other).

## Rules
- Honest reporting: do not claim something works unless a command proved it. Say what was NOT verified.
- No Google Play Services / Firebase / GMS APIs, ever.
- Prefer deleting code to adding dependencies. Check APK size after adding any library.
- Commits made by Claude end with the attribution trailers given in the session's system reminder.
