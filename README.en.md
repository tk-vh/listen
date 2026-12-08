# Listen

[简体中文](README.md) | English | [日本語](README.ja.md)

Listen is a local music player for Android. It plays audio files stored on the device, and playback does not need a network connection. Listen fetches lyrics from LRCLIB when needed. The interface is built with Jetpack Compose.

## Features

- Scans audio files on every mounted storage volume and lists them by track. You can blacklist individual tracks and folders. The blacklist applies to the song list, playlists, search, and the play queue.
- Playlists include All Songs and Favorites. You can create, rename, and reorder a custom playlist, and add or remove songs in bulk. Deleting a playlist does not delete audio files. You can also create a playlist from an artist in one tap.
- The app does not group by album. `Track`, sort orders, routes, and database tables have no album field. The tag editor can still change the Album tag in a file.
- The tag editor reads and writes the title, artist, genre, year, track number, disc number, composer, comment, lyrics, cover art, and Album tag in the audio file. Before writing, it checks whether the file is read-only, how much space is free, and whether another process changed the file. On Android 11 and later, it uses Scoped Storage to request write access. The app can recover an interrupted write. The tag screen shows the file path and name and can rename the file while keeping its extension.
- Playback supports list repeat, one-track repeat, and shuffle. Shuffle keeps a real shuffled order, and Previous follows the actual play history. You can play a track next, reorder the queue, remove queue items, and resume playback after a cold start.
- The sleep timer can run for a preset or custom number of minutes, or stop after the current track. It fades out over the last few seconds, and you can extend or cancel it.
- The playback visualizer takes band energy from the PCM stream that Media3 decodes, so it needs no microphone permission. On Android 13 and later it uses AGSL shaders; on Android 8 through 12 it falls back to Canvas. Colors come from the current cover. The detail screen can pause the effect or hide the cover to show the full animation.
- The detail screen shows lyrics full screen, with LRC timestamps, the current line highlighted, and automatic scrolling. The app converts Traditional Chinese lyrics to Simplified Chinese. If a file has no embedded lyrics, the lyrics screen can search LRCLIB and write a match back into the audio file. The app keeps no separate lyrics cache.
- The interface comes in Simplified Chinese, English, and Japanese. Settings lets you choose a language independently of the system language. The default follows the system.
- Themes are Classic, Wallpaper (dynamic color on Android 12 and later), Midnight, Paper, Sunset, Forest, and Deepbook. Brightness can follow the system, or you can set it to light, dark, or AMOLED black.
- The floating mini player expands into the full player when you drag it up. On the detail screen, swipe up to hide the cover and down to bring it back. Swipe the cover left or right to change tracks. Drag the progress bar to preview a position. Long-press a song to start selecting multiple songs.
- The app builds the library snapshot on a background thread. Sorting and search use precomputed keys. The app interpolates playback progress only while drawing, and spectrum analysis reuses preallocated buffers.

## Tech stack

| Area | Choice |
| --- | --- |
| Language | Kotlin 2.3.21 |
| UI | Jetpack Compose, Material 3 |
| Playback | Media3 ExoPlayer, MediaSession |
| Storage | Room, KSP, DataStore Preferences |
| Async | Kotlin Coroutines, Flow |
| Audio tags and lyrics | JAudioTagger, LRCLIB online search |
| Visuals | AGSL RuntimeShader, Compose Canvas, AndroidX Palette |
| Build | Gradle 9.2.1, Android Gradle Plugin 8.13.2 |
| Android | minSdk 26, targetSdk 35, compileSdk 35 |
| Modules | `:domain`, `:data`, `:playback`, `:app` |

## License

Copyright (C) 2026 tk-vh

Listen is released under the GNU General Public License v3.0 or later. See [LICENSE](LICENSE) for the full text.
