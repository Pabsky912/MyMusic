# Harmony

A private music app for Android, for personal use. No Harmony account, ads or tracking.

## What works now

**YouTube to MP3.** Paste a link, or tap Share > Harmony in the YouTube app. The phone downloads the
sound and makes an MP3 (or keeps the original M4A, which is faster) with title and cover art.
**Save to Harmony** puts it in the app's library (the `Music/Harmony` folder, Android 10 or newer), and
**Save to…** lets you pick any other folder or cloud drive.

**Playlists.** Paste a YouTube playlist or album link to convert all of it, three songs at a time, with the screen
off if you like. Each playlist gets its own folder in `Music/Harmony`, and a song that's
already on your phone isn't downloaded again: the playlist shows the copy you have. Harmony lists what it left out, with
**Download these anyway** in case it's wrong. Live versions, covers and remixes count as different songs.

**Spotify playlists.** Paste a public Spotify playlist link, a list of songs, or open an exported CSV file. Harmony
reads the names, looks for each song on YouTube and shows you what it found before downloading. This takes longer, and
some results may not be the exact song. Spotify shows at most the first 100 songs of a playlist; use a list for more.

**Change length.** Press and hold a song in the library to cut its start or end, with optional fades. The shorter song
is saved as a copy.

**Folders and libraries.** Folders show as square covers made from the songs inside. Tap the pencil to change the name,
background and stickers, or make a new library from any songs. **Change order** lets you drag songs into the order you
want; the files stay as they are.

**OneDrive and Google Drive.** Sign in, pick a folder and it appears in the library as an album. Play it straight from
the cloud, or tap Download to keep it on the phone with the same folders inside. This needs a one-time setup:
see [CLOUD-SETUP.md](CLOUD-SETUP.md).

**All songs.** The Songs tab lists every song on the phone, in OneDrive and in Google Drive once, with where each copy is.
Search it, or show only one place or the songs that are on the phone twice. It checks for changes when you open the tab.

**Favourites and artists.** Tap the heart next to a song to add it to the Favourites album. The Artists album has a page for each
artist, worked out from song files and titles; no files are moved.

**With the screen off.** Converting, searching and downloading carry on with the screen off or in other apps, with a notification
that shows how far they are. With **Download without asking**, songs from a Spotify list download as soon as they're found if
Harmony is sure about them; the others wait for you. Android allows six hours of this a day.

**Light or dark.** Harmony follows the phone, unless you choose with the button at the top of the Library.

**Playing.** Tap a song to play it and queue the rest of its playlist: on to the end, then round from the top, or shuffled if
shuffle is on. **Filter** finds a song in a long playlist.

**Playlists you change.** Press and hold a song and choose **Remove from this playlist**. The file stays on the phone, and a
button at the end of the list brings removed songs back.

**Queue.** Slide a song to the right to add it to the queue. It plays after the current song and before the rest of the playlist.
The queue button in the full player shows what's next, and lets you drag songs, take them out or jump to one. Swipe the full
player down to go back to your playlist.

**Deleting.** **Delete from phone**, in an open album, behind the pencil or in a song's menu, deletes the files after asking. It
says if the songs are also used somewhere else. Android asks too if Harmony didn't save the song itself. Nothing is ever
deleted from a cloud drive.

**Share** opens Android's own share sheet and hands over songs as normal audio files, so other phones can open them. WhatsApp
plays them in the chat but changes their name; **WhatsApp (keep name)** in the same sheet sends a file instead. Harmony opens
those files when you tap them; a phone without Harmony may not.

**Library and player.** Choose your music folder once, browse the folders inside it, and play a song, a folder
or everything shuffled. Music keeps playing with the screen off, with lock screen, notification and headphone
controls. Saved songs are in the phone's Files app under Internal storage › Music › Harmony. Titles come from file names; artists and covers come from the files.

## Roadmap

1. **Converter**: done, version 0.1.
2. **Library and player**: done, version 0.2.
3. **YouTube playlists**: done, version 0.3.
4. **Covers, own libraries, Spotify playlists and trimming**: done, version 0.4.
5. **Google Drive and OneDrive**: albums that stream or download, version 0.5. Not yet tried with real accounts.
6. **Sending playlists straight to OneDrive.**
7. **No double downloads, all songs in one list, favourites, queue and deleting**: done, version 0.6.
8. **Extras**: sleep timer.

## Privacy and safety

- The app asks for internet access and for playing and downloading in the background. Notifications are
  optional. It can't see your contacts, location or accounts.
- It can only see the songs it saved and the music folder you choose, and can't change your own files. It
  deletes songs only when you ask and confirm.
- It checks whether WhatsApp and OneDrive are installed, only to offer them when you share
- Songs in `Music/Harmony` stay if you remove the app. Other apps you've allowed to see your music can see them.
- Other apps can't connect to the player directly; lock screen and Bluetooth controls go through Android.
- If you sign in to a cloud drive, Harmony may only read files. Microsoft's sign-in is kept encrypted on the phone;
  Google's stays with Android's own Google services. Harmony never sees your passwords.
- Harmony's own requests say "Harmony" and leave out your phone's model. The converter's requests to YouTube look like a
  browser's, because YouTube needs that.
- Songs are converted on the phone. There is no Harmony server.
- Links are rebuilt from the video id, which removes tracking codes.
- The clipboard is read only when you tap Paste.
- The list of all your songs, including the names of those in your cloud drives, stays on the phone. Signing out deletes
  that drive's list.
- YouTube, GitHub (for converter updates), Spotify (only if you use a Spotify link), and Microsoft and Google (only if
  you sign in to a cloud drive) can see your internet address, as with any website.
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
