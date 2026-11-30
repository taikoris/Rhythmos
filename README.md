# Rhythmos

Rhythmos is a native Android music player with YouTube Music search, background playback, and offline listening. It runs on Android 8.0 and newer.

## Listen and save

- Discover loads current YouTube Music charts, playlists, and releases. **For you** mixes related songs based on recent plays and likes. Pull down on Discover to refresh and rotate the picks. Search by title or artist or paste a YouTube video link. Use the Songs, Videos, Albums, and Playlists filters to narrow the results.
- Open a video from search or choose **Video** in Now Playing. The **Audio** and **Video** controls share a continuous audio session, and the video follows the current playback position. The mini player opens the queue, seek controls, and repeat settings.
- **Settings → Audio quality** offers Standard, Adaptive, and Data Saver. Standard keeps the best available AAC stream. Adaptive can resume at the same position with a lighter stream during a stall. Rhythmos buffers audio ahead of playback and preloads the next song when the connection has enough bandwidth.
- Save songs from their options menu, or save a YouTube playlist to **Library → Playlists**. Search within a playlist, drag to reorder or use the move arrows, sort, duplicate, share, and add the whole list to the queue.
- **Download playlist** queues the full playlist, including additional pages from YouTube. The playlist shows how many songs are ready offline.
- The player loads additional YouTube playlist pages as it approaches the end of the queue. **Settings → Autoplay related songs** continues with recommendations after the final track. Repeat takes precedence over recommendations.
- Open **Play queue** from Now Playing to shuffle upcoming songs, remove entries, or clear played songs. Hold and drag a song to reorder it, or tap its handle for **Move up** and **Move down**. **Save as playlist** saves the queue in order, keeping the first occurrence of each track.
- Set **Speed** in Now Playing to choose between 0.5× and 2×. The audio session remembers the speed, and video follows it.
- Rhythmos restores the last song, playback position, repeat setting, and queue when you reopen the app. Tap Play to continue.
- Open **Lyrics** in Now Playing to follow synced song lyrics or the video's YouTube captions. Tap a timestamped line to seek. Scrolling manually pauses automatic scrolling until you tap **Follow playback**. The **Captions** tab opens the exact video's transcript when YouTube makes it available, and favors the device language. Loaded lyrics and captions are cached for offline use. [LRCLIB](https://lrclib.net)
- Set a sleep timer from the clock icon in Now Playing. Choose 1 to 180 minutes to pause playback automatically.
- Use **Download** in a song’s options or **Download playlist** on a saved playlist. **Library → Downloads** shows transfer speed, estimated time remaining, and pause or resume controls. For eligible large files on an unmetered connection, Rhythmos downloads two byte ranges in parallel.
- Completed songs are saved as `.m4a` files in **Downloads/Rhythmos** and play offline in the app. Use **Save to Downloads** on an older cached song to move it to that folder. Enable **Wi-Fi-only downloads** in playback settings to wait for an unmetered connection.
- Choose **Start song radio** from a streamed track’s options to queue related songs from YouTube Music.
- Use **Library → On this device → Import files** to play your phone’s audio files. Liked tracks and listening history are stored on the device.
- The Android media notification and lock screen control playback while you use another app or turn off the screen.
- Open **Settings → App updates** to check GitHub Releases. Enable auto-download to save updates on unmetered connections. Interrupted APK downloads can resume, and Rhythmos verifies the APK before opening Android's installer. **Settings → About** shows the installed version, team and third-party credits, and project links.

## Identify music

Open **Identify** and tap **Listen** to identify nearby music with Shazam. **Auto Identify** continues listening in the background until you tap **Stop** in the app or notification. **Identify device audio** works on Android 10 and newer with Android's permission and a source app that allows audio capture. The launcher shortcut, home-screen widget, and Quick Settings tile open Identify.

Shazam is the default provider and requires no user API key. Rhythmos generates an audio fingerprint on your device and sends that fingerprint through an unofficial Shazam interface. You can select AudD and add your own API token to send 10-second clips to AudD. If a connection fails, the latest clip can be retried or deleted from Identify. Matching history stays on the device. Star, share, or search for a match in Rhythmos. [Shazam](https://www.shazam.com/) · [AudD](https://audd.io/)

## Build

Use JDK 17, Android SDK Platform 36, and Android SDK Build-Tools 36.0.0. Set `ANDROID_HOME` to your SDK or open the project in Android Studio and select your SDK.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

For releases, export `RHYTHMOS_RELEASE_KEYSTORE`, `RHYTHMOS_RELEASE_KEY_ALIAS`, `RHYTHMOS_RELEASE_STORE_PASSWORD` and `RHYTHMOS_RELEASE_KEY_PASSWORD`, then run `bash scripts/package-release.sh`. This packages the non-debuggable release build, checks 16 KB ZIP alignment and verifies the APK signature before writing `Rhythmos.apk`. Set `RHYTHMOS_EXPECTED_SIGNER_SHA256` to the installed release certificate digest to check upgrade compatibility when packaging.

Increase `versionCode`, publish a matching stable `vX.Y.Z` GitHub release, and attach the signed `Rhythmos.apk`. Keep the existing package ID and signing certificate for in-place updates. The updater looks up releases using the repository's numeric GitHub ID and checks the SHA-256 digest GitHub publishes for the release asset.

## Audio source

Rhythmos draws on Brave Shields’ filtering approach and ytm-rs’s native player. Search uses public YouTube videos and the YouTube Music guest catalog. The app uses Jetpack Media3 for audio, compatible video streams, and offline audio storage. Catalog and stream availability depend on what YouTube serves to guest clients in your region. [Brave Shields](https://github.com/brave/adblock-rust) · [ytm-rs](https://github.com/grapedjuice/ytm-rs) · [Jetpack Media3](https://developer.android.com/media/media3)
