# Onyx TV

Onyx TV is an Android TV app for live IPTV, a Jellyfin library, and Seerr discovery, built for the TV remote. The app is
also known internally as MeridianTV. Its package is `com.meridian.tv`, which keeps existing installs and their data.

## Features

### Live TV and guide
- Playlists from M3U or Xtream Codes, with channel logos, numbers, groups and favourites.
- **Numeric channel jump:** type a channel number on the remote's digit keys to tune straight to it.
- Electronic programme guide (XMLTV, or the Xtream guide) with a time offset setting, catch-up for past programmes,
  and an in-player channel guide.
- Live recording from the programme sheet, or of the current channel from the player.

### Smart Series DVR
- **Record Series:** on any upcoming or airing programme, one press sets a rule for the whole show.
- Every guide sync schedules the new airings of each rule. An airing is skipped when it is already recorded or scheduled:
  on the same channel and start time, with the same season and episode number, with the same episode name, or, for airings
  with neither, with the same description (15 characters or more).
- **Cancel Series** on the Recordings screen removes the rule and cancels its pending airings. Finished recordings are kept.
- Recordings of one show are grouped into **Show Folders**, with an episode count and the latest recording date.
  Episodes inside a folder are sorted by season, episode and broadcast time.
- Show titles are read from endings such as `- פרק 12`, `עונה 2 פרק 5`, `S02E05`, `E12` and `Ep. 12`, from a season
  number at the end of the name (`הפיג'מות 4`), and from the episode number and name at the start of the guide description.
  Recordings are saved under one canonical title, such as `הפיג'מות עונה 4 פרק 83`.

### Jellyfin VOD
- Movies and series with artwork, progress, watched marks, trailers, cast and similar titles.
- **Continue Watching** on the Movies screen lists movies part way through.
- **Resume** from the last position, and **Next Up** for the next unwatched episode of each series.
- Similar titles come from Seerr recommendations when the item has a TMDB id. Jellyfin's own list is the fallback.

### Seerr discovery
- Browse trending, popular, top-rated, upcoming, genre, network and studio rows, with search.
- Request movies and seasons. Pick the **Radarr or Sonarr server and quality profile** for each request, with the
  recommended profile focused.
- Watch download progress, and open the title in Jellyfin once it is available.
- **Actor filmography:** a cast card opens the actor's biography and their movies and TV shows. This works from both
  Seerr and Jellyfin cast.

### Background sync
- On each launch, the channel list refreshes in the background, while playback of the last channel starts without
  waiting for it. The guide and the Jellyfin library follow their age rules.
- A periodic refresh runs every six hours. Auto-sync can be turned off in Settings.

### Languages
- English and Hebrew, with right-to-left layout for Hebrew.

## Tech stack

| Layer | Technology |
| --- | --- |
| UI | Jetpack Compose, `androidx.tv.material3`, Coil |
| Architecture | Clean layers: `:domain` (pure Kotlin logic, use cases), `:data` (Room, Retrofit, OkHttp, WorkManager), `:app` (Compose screens, ViewModels) |
| Dependency injection | Hilt |
| Storage | Room (schema v2, with a migration from v1), DataStore Preferences, Android Keystore for stored credentials |
| Networking | Retrofit with kotlinx.serialization, OkHttp |
| Background work | WorkManager, AlarmManager for exact recording starts, a foreground service for captures |
| Tests | JUnit, kotlin-test, kotlinx-coroutines-test |

Minimum Android version is API 24.

## Project layout

```
domain/   Models, repository interfaces, use cases and pure rules (title parsing, recording planner, DVR rules)
data/     Repository implementations, Room database, Retrofit clients for Jellyfin, Seerr, Radarr and Sonarr, sync
app/      Compose UI, navigation, ViewModels, Android services, icon and banner resources
```

## Build

### Requirements
- Android Studio (for its bundled JDK 17, `jbr`), or any JDK 17
- Android SDK with `compileSdk` 37
- A `local.properties` file in the project root that points to your SDK:

  ```properties
  sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk
  ```

### Gradle commands

Windows (PowerShell):

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :domain:test :data:test :app:testDebugUnitTest
.\gradlew.bat :app:assembleRelease
```

macOS and Linux:

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :domain:test :data:test :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

### Release signing
Release builds read the keystore from either `keystore.properties` in the project root, or these environment variables:
`MERIDIAN_KEYSTORE_FILE`, `MERIDIAN_KEYSTORE_PASSWORD`, `MERIDIAN_KEY_ALIAS` and `MERIDIAN_KEY_PASSWORD`. Without them,
the release build is signed with the debug key.

The APK is written to `app/build/outputs/apk/release/app-release.apk`.

## Install with ADB

Enable developer options and network debugging on the TV, then connect and install:

```bash
adb connect <tv-ip>:5555
adb install -r app/build/outputs/apk/release/app-release.apk
```

`-r` replaces the app in place. The package id is unchanged, so sources, playlists, Seerr and Jellyfin settings,
recordings and the database all carry over. A debug build installs beside the release one under the id
`com.meridian.tv.debug`.

## Notes
- Recordings are written to `MeridianTV/Recordings` on the device's shared storage. Existing recordings keep their paths.
- The Jellyfin client identifies itself as "Onyx TV" on the server's dashboard.
