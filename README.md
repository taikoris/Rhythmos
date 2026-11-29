# Rhythmos

Rhythmos is a native Android music player with YouTube Music search, background playback, and offline listening. It runs on Android 8.0 and newer.

## Listen and save

- Discover loads YouTube Music recommendations, playlists, and new music videos. Search by title or artist or paste a YouTube video link. Use the Songs, Videos, Albums, and Playlists filters to narrow the results.
- Open a video from search or choose **Watch video** in Now Playing. Choose **Audio only** to switch back. The mini player opens the queue, seek controls, and repeat settings.
- Save songs to a playlist from their options menu. Open **Library → Playlists** to play, shuffle, rename, or delete a playlist.
- Open **Play queue** from Now Playing to shuffle upcoming songs or remove an upcoming track.
- Set a sleep timer from the clock icon in Now Playing. Choose 1 to 180 minutes to pause playback automatically.
- Use **Download** in a song’s options. Find saved tracks under **Library → Downloads**. Rhythmos stores the audio in its own app storage.
- Use **Library → On this device → Import files** to play your phone’s audio files. Liked tracks and listening history are stored on the device.
- The Android media notification and lock screen control playback while you use another app or turn off the screen.

## Build

Use JDK 17, Android SDK Platform 36, and Android SDK Build-Tools 36.0.0. Set `ANDROID_HOME` to your SDK or open the project in Android Studio and select your SDK.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Audio source

Rhythmos draws on Brave Shields’ filtering approach and ytm-rs’s native player. Search uses public YouTube videos and the YouTube Music guest catalog. The app uses Jetpack Media3 for audio, compatible video streams, and offline audio storage. Catalog and stream availability depend on what YouTube serves to guest clients in your region. [Brave Shields](https://github.com/brave/adblock-rust) · [ytm-rs](https://github.com/grapedjuice/ytm-rs) · [Jetpack Media3](https://developer.android.com/media/media3)
