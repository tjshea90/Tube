# HANDOFF — read this first, update it at every milestone

## Status
- Phase: **M2 — 0.2.0 rebuilt playback NewPipe-style; waiting for the user's on-tablet test.** 0.1.1 played then froze, laggy, seek bar broken.
- Repo remote: ATTACHED `https://github.com/tjshea90/Tube.git` (branch `main`); session checkout /home/user/Tube. New session: `add_repo` tjshea90/Tube (push) → clone → `bash tools/setup-env.sh`.
- Verified in container: unit tests GREEN; `assembleRelease` GREEN (5.9 MB, armeabi-v7a, minSdk 29); `tools/apicheck.py` 0 unreviewed; live wire test `dash_path_on_the_wire` GREEN (extractor DASH manifest -> init/index -> sidx 38 segs/213 s -> segment fetch with rn/range-query/POST/visionOS UA).
- NOT verified (no emulator): everything that runs on the device — ExoPlayer decode on MT8168, seeking, notification, the new Compose layout.

## What the product is
Ad-free third-party YouTube client ("premium-like" features without a Premium account): ad-free playback, background/audio-only
playback with lock-screen controls, downloads, local subscriptions + history, sleep timer, SponsorBlock. It CANNOT unlock
server-side Premium (YouTube Music Premium catalogue, Premium-bitrate streams). Uses public YouTube data via NewPipeExtractor,
which is against YouTube's ToS — user accepted this by requesting the app; mention once in README, don't nag.

## Milestone ladder
- [x] **M0** scaffold: Gradle builds, hooks + checkpoint scripts, CI, docs
- [x] **M1** extractor + data + Home/Search UI
- [x] **M2** player (code complete, device-unverified): StreamPicker, ChunkedDataSource, PlayerHub, Playback controller, PlaybackService, Watch screen + controls, MiniBar
- [ ] **M3** library ← next: subscriptions (channel pages), watch history + resume position, playlists, import/export
- [ ] **M4** premium-like extras: downloads (DownloadService + MediaMuxer), audio-only mode, sleep timer, SponsorBlock, speed
- [ ] **M5** low-RAM hardening: baseline profile, R8 audit, memory/trim callbacks, size budget check, font-scale/orientation checks

## Done
- **M0 scaffold** ✅ Gradle/AGP 9.5.3 build green, hooks + checkpoint ladder tested (push OK), CI workflow written (not yet seen running), docs.
- **M1a data layer** ✅ `net/OkDownloader`, `data/YtRepo` (search, suggestions, home kiosk, StreamInfo→PlayInfo), `LiveExtractTest` PASSES live from the container:
  search 20 items/0.7 s, suggestions OK, home kiosk 15 items, stream extraction 2.1 s (JVM), audio+video URLs fetch with HTTP 206.
  FINDING: YouTube returns NO muxed streams now — only video-only (avc1 up to 1080p, vp9, av01) + audio (mp4 48/128 kbps, webm opus) → player MUST merge video-only + audio (MergingMediaSource).

## NEXT STEPS
**0. DONE IN CODE (0.2.0), AWAITING DEVICE RESULT: rebuilt playback the NewPipe way.** User report on 0.1.1: "videos start then freeze, laggy, seek bar broken". Research (NewPipe master cloned read-only at /home/user/teamnewpipe/newpipe — re-clone with `GIT_LFS_SKIP_SMUDGE=1 git clone --depth 1 https://github.com/TeamNewPipe/newpipe` if gone; files: `app/src/main/java/org/schabi/newpipe/player/{datasource/YoutubeHttpDataSource,helper/PlayerDataSource,resolver/PlaybackResolver,Player,helper/CustomMediaCodecVideoRenderer}.java`):
   - NewPipe does NOT play YouTube video-only/audio streams as plain progressive files. It builds a DASH manifest per stream with the extractor's `YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(url, stream.itagItem, durationSec)`, parses it with media3 `DashManifestParser`, plays via `DashMediaSource` (bounded segment requests + sidx index => exact seeking, no CDN throttling), merging video+audio with `MergingMediaSource`. Progressive source is only the fallback.
   - YouTube data source (`YoutubeHttpDataSource`): for `/videoplayback` URLs adds `&rn=N` (per-instance counter from 0), uses `&range=a-b` QUERY param (DASH) instead of Range header, sends POST with body `{0x78,0x00}`, header `TE: trailers`, Accept-Encoding identity, Origin/Referer(+Sec-Fetch-*) for WEB urls, and **User-Agent = `YoutubeParsingHelper.getVisionOsUserAgent(null)` when `isVisionOsStreamingUrl(url)`** (extractor v0.27.1 returns `c=VISIONOS` stream URLs) else Firefox UA.
   - Player: DefaultTrackSelector (tunneling optional), `setSeekParameters`, renderers factory with optional `codecNeedsSetOutputSurfaceWorkaround=true` (known MediaTek freeze fix), decoder fallback optional, tunneling optional (NewPipe default ON except blacklist; MT8168 not blacklisted). Video SurfaceView lives in a stable view (not in a scrolling list).
   - My 0.1.1 bugs/suspects: progressive open-ended reads + my chunking; SurfaceView inside a LazyColumn item (surface destroyed on scroll => setOutputSurface freeze on MediaTek); EXACT seeking on a slow decoder; browser UA on visionOS URLs; unknown whether decoder is HW or SW.
   - Container limits: googlevideo URLs are IP-bound; from the sandbox extraction and download use different egress IPs, so some videos 403 here (e.g. 9bZkp7q19f0). Rick Astley (dQw4w9WgXcQ) downloads fine. Do not treat sandbox 403 as an app bug.
   IMPLEMENTED as planned: `YoutubeDataSource` wrapper (above rules); manifests built in `YtRepo`; DASH source in `PlayerHub` (progressive+ChunkedDataSource fallback); live toggles in Prefs (tunneling, surface workaround, HW-decoder-only; default quality 480p); SurfaceView in `movableContentOf` outside LazyColumn; `SeekParameters.CLOSEST_SYNC`; in-app Stats overlay + "Share debug info" (decoder name HW/SW, dropped frames, buffer, load errors, device codec list) so the next on-device test gives hard data.
1. **User test pass first**: install 0.1.1 (GitHub Release `m2-fix1`, or `app/build/outputs/apk/release/app-release.apk`) on the tablet and confirm a video plays (extraction → merge video+audio → decode); fix whatever the user reports (likely: first-video extraction latency, SurfaceView/controls glitches, notification).
2. M3 library: `data/JsonStore.kt` (atomic write, org.json) → subscriptions, watch history (cap 500) + resume position (save every ~10 s in `Playback`), Channel screen (`ChannelInfo`/`ChannelTabInfo`, Videos tab), playlists screen, bottom NavigationBar / NavigationRail (>=720dp), Library screen, import/export JSON + NewPipe-format subscription import.
3. Search results currently filtered to videos only (`HomeVm`): add channel/playlist cards once Channel screen exists (`Item.Channel`, `Item.Playlist` already mapped in `YtRepo`).
4. M4: DownloadService (video-only avc1 + m4a → MediaMuxer mp4), sleep timer, SponsorBlock (sponsor.ajay.app reachable), captions (SingleSampleMediaSource), POST_NOTIFICATIONS prompt for API 33+ devices.
5. M5: `src/main/baseline-prof.txt` for `com.tjshea.tube.**`, measure cold start/PSS on the tablet (`adb shell dumpsys meminfo com.tjshea.tube`), trim `-keep` rules, check first-extraction time.

   **When the user reports back, ask for**: (a) screenshot of the stats overlay (player ⚙ -> "Show stats overlay"): `dec` line says [hw] or [SOFTWARE]; DROPPED count; `src` should say DASH+DASH; (b) ⚙ -> "Share debug info" text (device, H.264 decoder list with hw flags, last 80 events). Then decide: SOFTWARE decoder => hwOnly + lower res / pick codec; hw but dropped frames => try tunneling toggle; stalls/loadErr => network/CDN path; seek issues => check `seek` lines in the log.
   Toggles (all live via `Playback.reload()`): surface workaround (default ON), tunneling (default OFF), hardware-decoder-only (default OFF). Default quality 480p (raise in player after decoder is confirmed hardware).

## Decisions (don't re-litigate)
- Compose + Material 3, single Activity, hand-rolled back stack (no Navigation lib) — lighter on 2 GB.
- NewPipeExtractor v0.27.1 via JitPack; per-stream DASH manifests (extractor `YoutubeProgressiveDashManifestCreator`) played with media3 DASH, video+audio merged with MergingMediaSource; progressive+`ChunkedDataSource` only as fallback. Requests go through `YoutubeDataSource` (NewPipe rules).
- Release APK is armeabi-v7a only; debug keeps all ABIs (for CI emulators).
- Committed non-secret keystore `signing/tube-debug.keystore` (password `android`) so updates install over old versions.
- No account sign-in in v1 (Google sign-in needs Play Services). Subscriptions are local; import from NewPipe/Takeout.

## Gotchas / findings
- **FIRST DEVICE BUG (fixed in 0.1.1)**: opening a video showed `NoSuchMethodError: URLDecoder.decode(String, Charset)`. NewPipeExtractor calls Java-10 JDK methods that Android 10 lacks (API 33); D8/R8 + core-library desugaring do NOT backport them. Fix = build-time ASM rewrite in `app/build.gradle.kts` (`ApiCompatFactory`, applied to ALL classes incl. dependencies) routing `URLDecoder.decode/URLEncoder.encode(String,Charset)` to `compat/Compat.kt`. (A `buildSrc` version failed: its classloader can't see AGP classes — keep the factory inside the build script.)
- **Static Android-10 API check** (no emulator, so this is our safety net): `python3 tools/apicheck.py` scans the DEBUG apk's dex for calls to java.*/android.* methods/fields/classes missing from the API-29 android.jar. androidx hits are version-gated and ignored; known-benign others are in `ALLOW`. Exit 1 = new unreviewed risk. Runs in CI. **Run it after every dependency bump**; if it reports a new JDK method, add a rewrite to `STATIC_REWRITES` + a function in `Compat.kt` (+ a test in `CompatTest`).
- R8 inlines `Compat` into callers (release dex shows `URLDecoder.decode(String,String)` directly) — that's fine/expected.
- **YouTube CDN throttling (measured live)**: open-ended (`bytes=0-`), whole-file and no-Range requests run at 0.24 MB/s; bounded ranges of ~6 MB run at 5-12 MB/s. `ChunkedDataSource` therefore requests 4 MB bounded chunks. Don't replace it with the default ExoPlayer HTTP source. `clen=` in the URL gives total size.
- YouTube returns NO muxed streams: only video-only (avc1 ≤1080p, vp9, av01) + audio (mp4 48/128 kbps, webm opus). Player merges video+audio with `MergingMediaSource`.
- Stream URLs expire (~6 h): `Playback.onPlayerError` re-extracts on 403/404/410 and resumes (max 2 retries).
- Media3 `@UnstableApi` is not a Kotlin RequiresOptIn → `@OptIn(UnstableApi::class)` just warns; harmless.
- Toolchain that WORKS: AGP 9.5.3 + Gradle 9.9.3 (wrapper) + Kotlin 2.4.21 (AGP 9 built-in Kotlin: do NOT apply kotlin-android) + compileSdk 37.1 (`release(37){minorApiLevel=1}`) because Compose 1.13 requires it. Fresh container: run `bash tools/setup-env.sh` to install platform 37.1.
- The user asked to modify the real YouTube APK: declined (proprietary, closed-source, obfuscated; redistribution not permitted). Reference clients: NewPipe (read & followed), SmartTube/LibreTube are open source too; YMusic/ReVanced-style patchers are not something we build on.
- Container has JDK 21, Gradle 8.14.3, SDK platforms 29/34/36, build-tools 34–36, NO emulator/system images, no NDK.
- github.com is blocked from the cloud container except session-attached repos; Maven Central, Google Maven, JitPack, Gradle plugins, YouTube are reachable.
- gh CLI token in container is invalid; use the git remote through add_repo.
