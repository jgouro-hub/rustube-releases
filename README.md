<p align="center"><img src="rustube.png" width="160" alt="Rustube: a skull with headphones in a coffin"></p>

# Rustube

**Another Youtube in Rust.**

A desktop music app: paste a YouTube Music link, get tagged files, then listen, sort and dig for more.

## Download

Get the latest version from the [releases page](../../releases/latest).

| System | File |
| --- | --- |
| Windows | `Rustube-windows.exe`: one file, nothing to install, no admin rights |
| macOS (Intel and Apple Silicon) | `Rustube-macos.zip` |
| Linux (x86_64) | `Rustube-linux-x86_64.tar.gz` |
| Android 8 and later | `Rustube-android.apk`: early version, streaming only. Queue a track on the phone and your computer downloads it |

The app is not signed. On first launch, Windows asks you to click "More info", then "Run anyway"; macOS asks you to allow it in Settings, Privacy & Security; Android asks you to allow installs from your browser.

The interface is in French.

## What it does

- **Download** tracks, albums, playlists or whole artists, with tags and cover art. Pause, close the app, resume later.
- **Library**: browse by folder, artist, album, track or playlist. Your folders stay the way you made them.
- **Genres**: your top-level folders. Every artist sticks to one, and new downloads go there on their own.
- **Player**: three-colour waveform, sections (intro, break, drop, verse, chorus), turntable-style pitch, and a queue that never runs dry.
- **Bangers**: mark a track you love as a banger. The file gets 5 stars, so your DJ software sees it too.
- **Map**: your artists as a constellation, placed by genre and by how close they are.
- **Discovery**: similar artists, labels and playlists, starting from an artist or from your own folder.
- **Sync** (optional): connect your Google account and your bangers, playlists and maps follow you. They live in a hidden folder of your own Drive that only Rustube can read. Your music files are never uploaded.

No account needed, no ads, no tracking.

## Good to know

Rustube downloads [yt-dlp](https://github.com/yt-dlp/yt-dlp), [FFmpeg](https://ffmpeg.org) and [Deno](https://deno.com) the first time it needs them. It is not affiliated with YouTube or Google. Only download music you have the right to download.

The desktop app is closed source: this repository only holds its releases. The Android app is free software under the GPL version 3, and its source is in [`android`](android). Found a bug? Open an [issue](../../issues).
