# Harmony: guide for AI assistants

Harmony is a private Android music app for one person's own use. It turns YouTube songs and playlists into audio
files on the phone, looks up Spotify playlists on YouTube, streams albums from OneDrive and Google Drive, and plays, organises, trims and shares the results.
It was first called MyMusic. The package `app.mymusic` and saved ids such as `mymusic:home` must keep that name: changing them
would make a new version a separate app, or lose what the owner has saved.

## Rules the owner cares about

- **No data collection.** No accounts, ads, analytics, crash reporting or server of our own. Ask before adding any new
  website the app contacts, and list it in the README and in `privacy_note` in `strings.xml`.
- **Requests are called Harmony.** The app's own requests send `USER_AGENT`, never the phone's model. yt-dlp sends its own,
  because YouTube needs a browser's.
- **Few permissions.** No storage permission: use Android's own pickers and MediaStore.
- **Never change or delete the owner's music without being asked.** Deleting always asks first, says what else uses the songs,
  and never touches a cloud drive. Trimming saves a copy. Folder names, covers and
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
| `HarmonyApp.kt` | Holds what must outlive the screen: `converter`, `playlists`, `finder`, `clouds` |
| `MainActivity.kt`, `AppScreen.kt` | Receives shared links; the Library, Songs and Convert tabs, mini player, full player |
| `Appearance.kt`, `BottomBar.kt` | Light or dark; the see-through bar the lists scroll behind |
| `converter/Converter.kt` | Runs yt-dlp and ffmpeg: one song, a playlist's contents, or searches |
| `converter/EngineUpdater.kt` | Updates yt-dlp from its GitHub releases, checking the SHA-256 |
| `converter/YouTubeLink.kt` | Accepts only YouTube links and rebuilds them from their id |
| `converter/PlaylistDownloader.kt` | Queue of three songs at a time; `YouTubeSource` does the real work |
| `converter/DownloadService.kt` | Keeps downloads, searches and conversions going with the screen off |
| `converter/ProcessTree.kt` | Finds yt-dlp's helper programs, so Cancel stops those too |
| `cloud/` | OneDrive and Google Drive (see below) |
| `finder/` | Spotify playlists and song lists (see below) |
| `library/MusicLibrary.kt` | Lists folders and songs from three places (see below) |
| `library/SavedSongs.kt` | Saves to and lists `Music/Harmony/<playlist>/` through MediaStore (Android 10+) |
| `library/SongOrder.kt`, `ReorderScreen.kt` | The order the owner drags songs into, kept for each folder |
| `library/OwnLibraries.kt` | Libraries the owner puts together; they only point at songs |
| `library/FolderLook.kt`, `FolderCover.kt`, `LookEditor.kt` | Names, square covers and stickers |
| `library/SongInfo.kt` | Reads covers and artists from song files, with a cache |
| `library/SongDeletion.kt`, `DeleteDialog.kt` | Deleting folders and songs from the phone |
| `songs/` | Noticing songs you already have, and the Songs tab (see below) |
| `library/SendSongs.kt`, `SongFileProvider.kt` | Sharing songs |
| `trimmer/` | Changing a song's length: sound wave, handles, fades |
| `player/` | Media3 player in a background service, and its screens |

## How the main parts work

**Converting.** `Converter.fetch` runs yt-dlp in its own folder under `cache/converting`, hands the finished file to
the caller and deletes the folder. Songs run side by side under a read lock; replacing yt-dlp takes the write lock.
If something fails for an unknown reason, yt-dlp is updated once and the song is tried again.

**Folders.** A `Folder` has an id: `mymusic:home`, `mymusic:saved`, `mymusic:saved/<name>`, `mymusic:own/<uuid>`,
`mymusic:cloud/<service>/<item id>`, or
a document id inside the one folder the owner picked. If the picked folder already contains `Music/Harmony`, it isn't
listed twice. Access to the picked folder is read-only.

**Spotify.** Spotify's audio is locked and never touched. `SpotifyReader` reads titles, artists and lengths from the
public `open.spotify.com/embed/…` page, which needs no account but showed at most 100 songs when checked in
December 2026. Longer lists can be pasted as text or opened as CSV (`SongList`). `SongMatcher` makes two YouTube
searches for each song and scores the results: it wants the original recording, so live versions, covers, remixes and
wrong lengths lose points. Anything uncertain is marked, and nothing downloads until the owner has seen the list, unless they switched on "Download without asking";
then sure songs go to `PlaylistDownloader` before the search ends, so `DownloadService` never sees a gap and stops.
Songs are saved under the song's own title, with the artist in the tags.

**Cloud drives.** `CloudDrive` lists folders and gives addresses for songs; `Clouds` turns those into folders and songs
(`harmony-cloud://<service>/<id>`), and remembers each folder's list so it shows without internet. `CloudDataSource`
lets the player stream them. Microsoft's song addresses run out after an hour, so a refused one is asked for again.
`CloudSource` downloads folders through the same queue as playlists. Access is read-only.

- *Microsoft:* `MicrosoftAccount` signs in through the phone's browser (code flow with PKCE) and comes back to
  `msauth://app.mymusic/<signature hash>`. The owner registers the app and pastes its id into Harmony. `Range` works on
  `@microsoft.graph.downloadUrl`, not on `/content`.
- *Google:* `GoogleAccount` uses `AuthorizationClient`, because Android apps can't use custom-scheme redirects. Google
  recognises the app by package name and signing key, so there is no id to enter.
- `CLOUD-SETUP.md` has the owner's steps. The real services had not been tried from this code when it was written.

**Songs you already have.** `SameSong` compares name, artist and length, and says no when in doubt, because a missing song is
worse than a second copy. `SongIndex` knows every song: it reads the phone's files, and asks the drives for the rest (OneDrive's
`delta` only sends changes; Google's list is read again each time). The lists are in `files/song-index`. A download queue asks
`Source.owned` first. Songs it leaves out are added to `LinkedSongs`, so the playlist's folder still shows them. Only copies on the
phone count as owned.

**Artists.** `Artists` names a song's artist from its tags and title. `mymusic:artists` and the pages in it are worked out from
`SongIndex`, so they hold no files and can't be deleted.

**Look.** The owner asked for Spotify's layout on white, or dark (`Appearance`: the phone's setting unless the owner picks one), with the phone's accent colours and highlighter yellow for the queue.

**Favourites** are an own library with a fixed id, `mymusic:own/favourites`, that can't be deleted.

**Removing from a playlist.** `RemovedSongs` only hides a song in one folder. The file stays, so the Songs tab still lists it, and
deleting the folder deletes it too, which the question says.

**Deleting.** Harmony may delete files it saved. For others, Android 11+ shows its own question (`createDeleteRequest`), which
comes first, so that saying no deletes nothing. Songs a folder only points at are kept. The same file can have two addresses
(MediaStore and the picked folder), so `SongDeletion.placeOf` compares places instead.

**Queue and shuffle.** `Shuffler` rearranges the player's own list when shuffle is switched on and `QueueOrder` works out the order;
the player's built-in shuffle order is turned off, because it would put queued songs in random places. Songs the owner queued carry an
"added" mark and stay right behind the playing one. Tapping a song queues its whole playlist: on to
the end, then round from the top. `PlayerViewModel` sends albums unshuffled and then switches shuffle on.

**Sharing.** The owner wants Android's share sheet. `SongFileProvider` gives each song its own name and true type (`audio/mpeg`).
WhatsApp renames audio to `AUD-…`, shows `application/octet-stream` as "BIN", and sends `application/x-mp3` as a named file that
phones say they have no app for. So the sheet also has "WhatsApp (keep name)", whose intent says `application/x-mp3` while the
file itself says `audio/mpeg`; nobody had tried that on a phone when it was written. `MainActivity` opens `application/x-mp3`.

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

Sending finished playlists straight to OneDrive. It would need permission to write files, so ask first.

The signing key isn't in this repository, and must never be: it's public. The owner has a copy. Without it, a new version
can't install over the old one.
