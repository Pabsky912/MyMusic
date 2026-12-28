# MyMusic

A private music app for Android, for personal use. No account, ads or tracking.

## What works now

**YouTube to MP3.** Paste a link, or tap Share > MyMusic in the YouTube app. The phone downloads the
sound and makes an MP3 (or keeps the original M4A, which is faster) with title and cover art.
**Save to MyMusic** puts it in the app's library (the `Music/MyMusic` folder, Android 10 or newer), and
**Save to…** lets you pick any other folder or cloud drive.

**Library and player.** Choose your music folder once, browse the folders inside it, and play a song, a folder
or everything shuffled. Music keeps playing with the screen off, with lock screen, notification and headphone
controls. Titles come from file names; artists and covers come from the files.

## Roadmap

1. **Converter**: done, version 0.1.
2. **Library and player**: done, version 0.2.
3. **Google Drive and OneDrive**: sign in, browse your sorted folders, and stream songs.
4. **Offline folders**: download a whole cloud folder into the app.
5. **Extras**: playlists, search, queue, shuffle, sleep timer.

## Privacy and safety

- The app asks for internet access and for playing music in the background. It can't see your contacts,
  location or accounts.
- It can only see the songs it saved and the music folder you choose, and can't change your own files.
- Songs in `Music/MyMusic` stay if you remove the app. Other apps you've allowed to see your music can see them.
- Other apps can't connect to the player directly; lock screen and Bluetooth controls go through Android.
- Songs are converted on the phone. There is no MyMusic server.
- Links are rebuilt from the video id, which removes tracking codes.
- The clipboard is read only when you tap Paste.
- YouTube and GitHub (for converter updates) can see your internet address, as with any website.
- Converter updates come from the official [yt-dlp](https://github.com/yt-dlp/yt-dlp) releases over HTTPS
  and are checked against the published checksum.

YouTube's terms don't allow downloading unless YouTube or the rights holder permits it, so use this for music
you have the right to save.

## Building

Needs JDK 17 or newer and the Android SDK.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

The app is written to `app/build/outputs/apk/debug/app-debug.apk`. Add `-Pemulator` for an x86_64 emulator.

## Built with

[youtubedl-android](https://github.com/yausername/youtubedl-android) (GPL-3.0), yt-dlp, FFmpeg, QuickJS and
Jetpack Compose. The share, convert and save workflow is inspired by [Seal](https://github.com/JunkFood02/Seal);
no Seal code is used. Playback uses Jetpack Media3.
