# hidara for Android

The music player that gives every song its own world, on your phone. Early access (beta).

**Download:** [hidara.pages.dev/android](https://hidara.pages.dev/android.html), with a step-by-step install guide.
Once it's installed, hidara updates itself.

- YouTube Music: search, artists, albums, playlists, radio and your account (optional)
- The music files already on your phone, in the same queue
- Daily mixes, plus mood and era mixes made from your taste, and mixes you describe in a few words
- Synced lyrics (LRCLIB and YouTube Music)
- Sound effects: equalizer, bass, slowed and sped up, reverb, nightcore
- Downloads that play offline and stay inside the app
- Wrapped: your listening, with plays from hidara on PC counted through your YouTube Music account
- Free, with no ads and no tracking

## Building

Needs JDK 21 and the Android SDK (Android Studio sets both up).

```
./gradlew :app:assembleWebDebug        # the website build, which updates itself
./gradlew :app:assemblePlayDebug       # the store build, which doesn't
./gradlew :app:testWebDebugUnitTest    # tests; add -Plive to also run the ones that talk to YouTube Music
```

Release builds are signed with the key named in `keystore.properties`, which is never in the repo.

## License

hidara for Android is free software under the GNU General Public License v3.0 (see [LICENSE](LICENSE)).
It uses [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0) and other open-source
libraries, listed in the app under Settings › About › Open-source licenses.

The name hidara, its logo and its icon belong to NiMAA. A fork needs its own name and icon.

Made by [NiMAA](https://github.com/FlinnZee) for ZynTECH, in Sri Lanka.
