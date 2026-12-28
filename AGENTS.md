# Harmony: guide for AI assistants

Harmony is a private Android music app for one person's own use. It turns YouTube songs and playlists into audio
files on the phone, looks up Spotify playlists on YouTube, and plays, organises, trims and shares the results.
It was first called MyMusic, so the repository, the package `app.mymusic` and some class names still say that.

## Rules the owner cares about

- **No data collection.** No accounts, ads, analytics, crash reporting or server of our own. Ask before adding any new
  website the app contacts, and list it in the README and in `privacy_note` in `strings.xml`.
- **Few permissions.** No storage permission: use Android's own pickers and MediaStore.
- **Never change or delete the owner's music without being asked.** Trimming saves a copy. Folder names, covers and
  stickers only change how things look in Harmony.
- **Keep `applicationId`, the signing key and saved data compatible**, so a new version installs over the old one.
  Raise `versionCode` for every version handed over.
- The owner isn't a programmer. Explain things in plain words, and say clearly what hasn't been tested.
- Text in the app is plain and short, and lives in `strings.xml`.
- Recommendations are deliberately left out.

## Where things are

Kotlin and Jetpack Compose, one module, no dependency injection. `app/src/main/java/app/mymusic/`:

| Place | What it does |
| --- | --- |
| `MyMusicApp.kt` | Holds what must outlive the screen: `converter`, `playlists`, `finder` |
| `MainActivity.kt`, `AppScreen.kt` | Receives shared links; the Library and Convert tabs, mini player, full player |
| `converter/Converter.kt` | Runs yt-dlp and ffmpeg: one song, a playlist's contents, or searches |
| `converter/EngineUpdater.kt` | Updates yt-dlp from its GitHub releases, checking the SHA-256 |
| `converter/YouTubeLink.kt` | Accepts only YouTube links and rebuilds them from their id |
| `converter/PlaylistDownloader.kt` | Queue of three songs at a time; `YouTubeSource` does the real work |
| `converter/DownloadService.kt` | Keeps a playlist downloading with the screen off |
| `converter/ProcessTree.kt` | Finds yt-dlp's helper programs, so Cancel stops those too |
| `finder/` | Spotify playlists and song lists (see below) |
| `library/MusicLibrary.kt` | Lists folders and songs from three places (see below) |
| `library/SavedSongs.kt` | Saves to and lists `Music/Harmony/<playlist>/` through MediaStore (Android 10+) |
| `library/OwnLibraries.kt` | Libraries the owner puts together; they only point at songs |
| `library/FolderLook.kt`, `FolderCover.kt`, `LookEditor.kt` | Names, square covers and stickers |
| `library/SongInfo.kt` | Reads covers and artists from song files, with a cache |
| `library/SendSongs.kt`, `SongFileProvider.kt` | Sharing songs |
| `trimmer/` | Changing a song's length: sound wave, handles, fades |
| `player/` | Media3 player in a background service, and its screens |

## How the main parts work

**Converting.** `Converter.fetch` runs yt-dlp in its own folder under `cache/converting`, hands the finished file to
the caller and deletes the folder. Songs run side by side under a read lock; replacing yt-dlp takes the write lock.
If something fails for an unknown reason, yt-dlp is updated once and the song is tried again.

**Folders.** A `Folder` has an id: `mymusic:home`, `mymusic:saved`, `mymusic:saved/<name>`, `mymusic:own/<uuid>`, or
a document id inside the one folder the owner picked. If the picked folder already contains `Music/Harmony`, it isn't
listed twice. Access to the picked folder is read-only.

**Spotify.** Spotify's audio is locked and never touched. `SpotifyReader` reads titles, artists and lengths from the
public `open.spotify.com/embed/…` page, which needs no account but showed at most 100 songs when checked in
December 2026. Longer lists can be pasted as text or opened as CSV (`SongList`). `SongMatcher` makes two YouTube
searches for each song and scores the results: it wants the original recording, so live versions, covers, remixes and
wrong lengths lose points. Anything uncertain is marked, and nothing downloads until the owner has seen the list.
Songs are saved under the song's own title, with the artist in the tags.

**Sharing.** WhatsApp renames anything it gets as audio to `AUD-…`. Songs for WhatsApp therefore go through
`SongFileProvider` as plain files. Other apps get the normal audio address.

**Trimming.** `Trimmer` copies the song to the cache and uses the converter's ffmpeg. Without fades the sound is copied
without encoding, so it loses nothing. The song is passed to ffmpeg twice, to keep its cover and tags.

## Building and testing

You need JDK 17 or newer and the Android SDK (see `compileSdk` in `app/build.gradle.kts`).

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

- The normal build is for ARM phones. Add `-Pemulator` for an x86_64 emulator.
- `app/src/test` runs on a computer and uses fakes, never the internet. `app/src/androidTest` needs a phone or
  emulator and runs the real yt-dlp and ffmpeg, also without internet.
- YouTube often refuses downloads from cloud computers with a "not a bot" message. Don't try to get round it: test
  real downloads on the phone.

## Things that have gone wrong before

- Stopping yt-dlp alone leaves ffmpeg or QuickJS running. Always use `Converter.cancel`.
- `youtubedl-android` silently drops options with an empty value.
- The packed Python has no shell, so yt-dlp's `--exec` doesn't work.
- `youtubedl-android` asks for old versions of jackson and commons; `app/build.gradle.kts` overrides them.
- `Trimmer` relies on where `youtubedl-android` unpacks ffmpeg. Check that when updating the library.
- Reading a song Android can't open throws a `RuntimeException`, not an `IOException`.

## Not built yet

1. Signing in to OneDrive and Google Drive, to browse folders, play songs from them without downloading, and download
   whole folders with their layout. The owner chose sign-in over picking single files. It needs an app registration
   with Microsoft and Google that only the owner can make.
2. Sending finished playlists straight to OneDrive.

What the official pages said in December 2026:

- **Google:** a project in "Personal" mode (`console.cloud.google.com/auth/overview/personal`) only works for the account
  that made it, and needs no app review, shows no warning and has no 7-day limit. The mode can't be changed later.
  Android apps can't use custom-scheme redirects; use `AuthorizationClient`, with an Android client for `app.mymusic` and
  the signing key's SHA-1. Reading existing folders needs the `drive.readonly` scope. Downloads accept `Range`.
- **Microsoft:** registering an app needs an Azure account with an active subscription (a free one will do). Choose
  "Personal accounts only". Reading needs `Files.Read`. `Range` works on `@microsoft.graph.downloadUrl`, not on `/content`.

The signing key isn't in this repository, and must never be: it's public. The owner has a copy. Without it, a new version
can't install over the old one.
