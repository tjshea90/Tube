# HANDOFF — read this first, update it at every milestone

## Status
- Phase: **M0 scaffold** (project skeleton, checkpoint system, CI) — in progress
- Repo remote: ATTACHED `https://github.com/tjshea90/Tube.git` (branch `main`); session checkout is /home/user/Tube. In a new session: `add_repo` tjshea90/Tube (push) then clone/`git remote` as needed.
- Last verified build: `./gradlew :app:assembleDebug` GREEN (M0 skeleton, minimal activity)

## What the product is
Ad-free third-party YouTube client ("premium-like" features without a Premium account): ad-free playback, background/audio-only
playback with lock-screen controls, downloads, local subscriptions + history, sleep timer, SponsorBlock. It CANNOT unlock
server-side Premium (YouTube Music Premium catalogue, Premium-bitrate streams). Uses public YouTube data via NewPipeExtractor,
which is against YouTube's ToS — user accepted this by requesting the app; mention once in README, don't nag.

## Milestone ladder
- [ ] **M0** scaffold: Gradle builds, hooks + checkpoint scripts, CI, docs  ← current
- [ ] **M1** extractor + data: Downloader, search (+suggestions), trending/home, StreamInfo; live JVM smoke test passes
- [ ] **M2** player: stream picker (≤720p H.264 + AAC), ExoPlayer, own Compose controls, chunked range data source, MediaSession service (background + notification)
- [ ] **M3** library: subscriptions (channel pages), watch history + resume position, playlists, import/export
- [ ] **M4** premium-like extras: downloads (DownloadService + MediaMuxer), audio-only mode, sleep timer, SponsorBlock, speed
- [ ] **M5** low-RAM hardening: baseline profile, R8 audit, memory/trim callbacks, size budget check, font-scale/orientation checks

## Done
(nothing yet)

## NEXT STEPS
1. Finish M0: confirm `./gradlew :app:assembleDebug` is green, commit, try `add_repo tjshea90/Tube` (push) and push `main`.
2. M1: write `net/OkDownloader.kt`, `data/Repo.kt`, `LiveExtractTest`, then Home/Search UI.

## Decisions (don't re-litigate)
- Compose + Material 3, single Activity, hand-rolled back stack (no Navigation lib) — lighter on 2 GB.
- NewPipeExtractor v0.27.1 via JitPack; progressive video-only + audio-only merged in ExoPlayer (MergingMediaSource).
- Release APK is armeabi-v7a only; debug keeps all ABIs (for CI emulators).
- Committed non-secret keystore `signing/tube-debug.keystore` (password `android`) so updates install over old versions.
- No account sign-in in v1 (Google sign-in needs Play Services). Subscriptions are local; import from NewPipe/Takeout.

## Gotchas / findings
- Toolchain that WORKS: AGP 9.5.3 + Gradle 9.9.3 (wrapper) + Kotlin 2.4.21 (AGP 9 built-in Kotlin: do NOT apply kotlin-android) + compileSdk 37.1 (`release(37){minorApiLevel=1}`) because Compose 1.13 requires it. Fresh container: run `bash tools/setup-env.sh` to install platform 37.1.
- Container has JDK 21, Gradle 8.14.3, SDK platforms 29/34/36, build-tools 34–36, NO emulator/system images, no NDK.
- github.com is blocked from the cloud container except session-attached repos; Maven Central, Google Maven, JitPack, Gradle plugins, YouTube are reachable.
- gh CLI token in container is invalid; use the git remote through add_repo.
