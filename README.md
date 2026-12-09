# Harmon for Android — 0.15.25 Ultra Smooth Performance Edition

Independent GPLv3 fork of hidara for Android (upstream snapshot 9afa9bfa85f7049a0e436f4d40f763b1ea6ada26). Harmon fork developer: Gaganatha. Original project by NiMAA for ZynTECH, Sri Lanka. See UPSTREAM-README.md and LICENSE. This project is modified; it is not an official hidara release.

## Build
JDK 21, Gradle wrapper 9.3.1, Android SDK platform 37 and the original dependencies are required.

```sh
./gradlew :app:assembleWebDebug
./gradlew :app:testWebDebugUnitTest
```

Windows: run BUILD_APK.bat. APK output: `app/build/outputs/apk/web/debug/app-web-debug.apk`. Original SDK and dependency versions were intentionally retained; a build service without API 37 will not build this source. The original code package/namespace remains `com.nimaa.hidara` for compatibility, but installed application ID is `com.gaganatha.harmon`.

## Refresh-rate policy
Harmon requests a 144 Hz display mode at the current resolution whenever available, otherwise the closest supported mode at or below 144 Hz (or closest mode if none). Android 15+ windows opt out of app-level balanced frame-rate power savings and keep touch boost enabled. The main activity, Compose dialogs and bottom sheets request the preferred mode; listeners are removed when the activity stops or the dialog leaves composition. No forced screen wake, global settings writes, root access or artificial continuous redraws. Android/OEM power, thermal and system policies can still override the request, and static screens may render fewer frames. To check actual reported rates use `adb logcat -s HarmonRefresh:I` or Android Developer Options > Show refresh rate.

## Fork differences
- Hidara Cloud, Social, chat, account, handoff and remote hold modules removed. Settings replaces Friends in the glass tab bar. YouTube Music, Spotify and Last.fm integrations remain separate; local music data is retained. Historical upstream changelog is archived outside app assets.
- Harmon display name, silver Harmon wordmark icon, developer profile, and separate Android application ID. Original player, lyrics, glass, motion, audio effects, streaming and local/offline code retained. Recommendations combine the upstream candidate/mix logic with Virel ranking.
- Upstream remote app shutdown and upstream update endpoints remain disconnected. Signed Harmon GitHub Releases now supply updates when a repository and permanent signing key are configured. See GITHUB-SETUP.md.
- Historical changelog and upstream license notices retained. Original branding images replaced; original authorship retained.

No Android build or runtime equivalence is claimed without successful compilation and testing.

## Hybrid recommendations (0.15.3)
- Hidara radio, tuner, daily/mood/custom mixes and familiar/new blend retained; Virel 2.1.27 ranking, candidate fusion, like-first, contextual learning, FTRL learner, discovery and exact-ID feedback integrated.
- Original provider radio plus liked-artist related and search/device-taste candidates feed the local ranker. Automatic batches of up to eight; manual queue/shuffle order is not rewritten. The existing Home card layout also hosts a generated Discover mix (new releases, related songs and provider charts when available).
- A future queue item explicitly removed is excluded from recommendations persistently, including liked tracks; clearing the queue holds its automatic entries for the current session only. Short explicit skips hold liked tracks for the session, and persistently exclude other skipped tracks from radio as in the donor policy. Manual selection remains possible.
- Training uses bounded local listening history and likes; metadata-based language/style inference is imperfect. No Harmon cloud service. Provider lookups still use YouTube Music; device artist names and recent search terms can be used in these lookups.
- Donor code: Virel Audio 2.1.27 source supplied with this project; upstream GPLv3 notices retained. Some donor-only features (e.g. Pure Music Mode / Saavn and its separate offline recommendation surfaces) are not exposed in Harmon.
- Verification: eight JVM suites, 207 reported checks passed; full Android compile and real provider/playback behavior remain unverified.

## Developer profile (0.15.4)
- The Welcome and About screens identify Gaganatha as Harmon maintainer. Original authorship is shown in Settings > About > Open-source licenses and retained in source notices.
- Removed upstream contact email, website privacy/terms links and unused legal-link component; no replacement privacy policy or hosted service is asserted. Third-party music service terms still apply.
- Removed disabled upstream production update URLs and rebranded the lyrics HTTP user agent. Internal namespace and application ID are unchanged for compatibility.

## Independent releases (0.15.5)
- Repository URL is compiled from `HARMON_UPDATE_REPO` or `-PharmonUpdateRepo=OWNER/REPO`; CI sets it from its own repository. No upstream fallback. Unconfigured/debug/store/staging builds cannot self-update.
- Publish using the manually triggered **Publish signed Harmon update** workflow. It builds and tests, validates the APK identity/signature, generates `android.json`, checks version and signing continuity, uploads a draft with both files, then makes it the latest release.
- Automatic update checks use the configured repository only. The update is downloaded on unmetered networks if enabled. Android may require permission/confirmation; do not promise silent installation.
- No new cloud/social server is needed. YouTube Music, Spotify and other independent music-service integrations still require their own services. Original namespace and local database names stay unchanged for compatibility.
- See GITHUB-SETUP.md for setup, permanent signing key and release checklist.

Spatial rendering uses the MIT KEMAR HRTF database (Bill Gardner and Keith Martin, 1994, MIT Media Laboratory); see licenses/MIT-KEMAR.txt.
