<p align="center">
  <img src="docs/assets/banner.svg" alt="Onyx TV: Live TV, Jellyfin and Seerr, built for the remote" width="100%">
</p>

<p align="center">
  <a href="https://github.com/OfekDr1/Onyx-TV/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/OfekDr1/Onyx-TV?style=for-the-badge&color=FFB84A&labelColor=05070C"></a>
  <a href="https://github.com/OfekDr1/Onyx-TV/actions/workflows/release.yml"><img alt="Release workflow" src="https://img.shields.io/github/actions/workflow/status/OfekDr1/Onyx-TV/release.yml?event=push&style=for-the-badge&label=release%20build&labelColor=05070C"></a>
  <img alt="Android TV, API 24 and up" src="https://img.shields.io/badge/Android%20TV-API%2024%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=05070C">
  <img alt="Kotlin 2.4" src="https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=05070C">
  <img alt="English and Hebrew" src="https://img.shields.io/badge/Languages-EN%20%C2%B7%20HE-FFB84A?style=for-the-badge&labelColor=05070C">
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#install">Install</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="#releasing">Releasing</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#עברית">עברית</a>
</p>

---

**Onyx TV** is an Android TV app for live IPTV, a Jellyfin library and Seerr discovery. It is designed around the TV
remote: one press tunes a channel, one press records a show, and a PIN-locked mode leaves only live TV on screen for
the people who need nothing more.

> The app is also known internally as **MeridianTV**. Its package id is `com.meridian.tv`, so existing installs and
> their data carry over.

## At a glance

| | Area | What it does |
| :---: | --- | --- |
| 📺 | **Live TV** | M3U and Xtream Codes playlists, a programme guide, catch-up, and digit-key channel jump |
| 📼 | **Smart DVR** | Record one programme, or a whole series, with a single press |
| 🎬 | **Jellyfin** | Movies and series with resume, Next Up, trailers, cast and similar titles |
| 🔎 | **Seerr** | Browse, request and track downloads through Radarr and Sonarr |
| 💾 | **NAS export** | Copy finished recordings to an SMB share and refresh Jellyfin |
| 🧓 | **Simple mode** | Live TV only, with larger type and a PIN to leave |
| ⬆️ | **Updates** | Checks GitHub Releases and installs new versions from inside the app |

## Screenshots

<p align="center">
  <img src="docs/screenshots/live-tv.svg" alt="Live TV screen" width="49%">
  <img src="docs/screenshots/guide.svg" alt="Programme guide" width="49%">
</p>
<p align="center">
  <img src="docs/screenshots/simple-mode.svg" alt="Simple Viewing Mode" width="62%">
</p>

<p align="center"><sub>Illustrations drawn to match the app's layout and colours. They are not device captures.</sub></p>

<details>
<summary>Replace the illustrations with real screenshots</summary>

With the TV connected over ADB, run this from the project root.

macOS and Linux:

```bash
adb exec-out screencap -p > docs/screenshots/live-tv.png
```

Windows (cmd):

```bat
adb exec-out screencap -p > docs\screenshots\live-tv.png
```

Then point the image links above at the new `.png` files.

</details>

## Features

### 📺 Live TV and guide
- Playlists from **M3U** or **Xtream Codes**, with channel logos, numbers, groups and favourites.
- **Numeric channel jump:** type a channel number on the remote's digit keys to tune straight to it.
- **Programme guide** from XMLTV or the Xtream guide, with a time offset, catch-up for past programmes and an
  in-player channel guide.
- **Instant and scheduled recording** from the programme sheet, or of the current channel from the player.

### 📼 Smart Series DVR
- **Record Series:** on any upcoming or airing programme, one press sets a rule for the whole show.
- Each guide sync schedules the new airings of every rule. An airing is skipped when it is already recorded or
  scheduled: same channel and start time, same season and episode, same episode name, or, when neither exists, the
  same description (15 characters or more).
- **Cancel Series** removes the rule and cancels its pending airings. Finished recordings are kept.
- Recordings are grouped into **Show Folders**, sorted by season, episode and broadcast time.
- Titles are read from endings such as `- פרק 12`, `עונה 2 פרק 5`, `S02E05`, `E12` and `Ep. 12`, and from a season number
  at the end of the name (`הפיג'מות 4`). Each show is saved under one canonical title, such as `הפיג'מות עונה 4 פרק 83`.

### 🎬 Jellyfin library
- Movies and series with artwork, progress, watched marks, trailers, cast and similar titles.
- **Continue Watching** on the Movies screen lists movies part way through.
- **Resume** from the last position, and **Next Up** for the next unwatched episode of each series.
- Similar titles come from Seerr recommendations when the item has a TMDB id. Jellyfin's own list is the fallback.

### 🔎 Seerr discovery
- Trending, popular, top-rated, upcoming, genre, network and studio rows, plus search.
- Request movies and seasons. Pick the **Radarr or Sonarr server and quality profile** for each request, with the
  recommended profile focused.
- Track download progress, and open the title in Jellyfin once it is available.
- **Actor filmography:** a cast card opens the actor's biography and their movies and shows. This works from both
  Seerr and Jellyfin cast lists.

### 💾 NAS / SMB export
- Finished recordings are copied to an **SMB share** automatically, creating folders as needed.
- Files land in a layout a media server can read:

  ```text
  TV Shows/News Show/Season 01/News Show - S01E02.ts
  TV Shows/The Matrix/The Matrix (2026-12-09_20-05).ts
  ```

- Optionally delete the device copy after a successful upload. The recording stays in your list.
- **Test Connection** checks the login and that files can be written, before you rely on it.
- After each upload, Jellyfin is asked to scan its library. Failed uploads retry with backoff, up to six attempts.

### 🧓 Simple Viewing Mode
- Built for viewers who only want television. The app opens straight to **Live TV**, on the last channel watched or
  the first channel.
- Only **Live TV** and the **guide** are offered, with larger text and more generous spacing.
- Turning it on sets a **four-digit PIN**. Leaving needs the same PIN, entered on a keypad that works with the D-pad.

```mermaid
stateDiagram-v2
    [*] --> FullApp
    FullApp --> PINSetup: Enable
    PINSetup --> SimpleMode: Two matching PINs
    SimpleMode --> PINPrompt: Exit
    PINPrompt --> FullApp: Correct PIN
    PINPrompt --> SimpleMode: Wrong PIN
```

### ⬆️ In-app updates
- **Settings → About → Check for Updates** compares the installed version with the latest GitHub release.
- **Install Update** downloads the APK with a progress bar and hands it to Android's installer.
- An update has to be signed with the same key as the installed app. Android may ask you to allow installs from
  Onyx TV the first time.

### 🌍 Languages and background sync
- English and Hebrew, with a right-to-left layout for Hebrew.
- On launch, the channel list refreshes in the background while the last channel starts without waiting for it. The
  guide and the library follow their own age rules, and a periodic refresh runs every six hours. Auto-sync can be
  turned off in Settings.

## Install

### Option 1: copy the APK to the TV
Download `app-release.apk` from the [latest release](https://github.com/OfekDr1/Onyx-TV/releases/latest). Copy it to
the TV with ADB (below) or a file manager, then open it. If Android asks, allow installs from that source.

### Option 2: install with ADB
Enable developer options and network debugging on the TV, then run:

```bash
adb connect <tv-ip>:5555
adb install -r app-release.apk
```

`-r` replaces the app in place. The package id is unchanged, so sources, playlists, Seerr and Jellyfin settings,
recordings and the database all carry over. A debug build installs beside the release one as `com.meridian.tv.debug`.

## Build from source

| Requirement | Version |
| --- | --- |
| JDK | 21 or newer. CI uses 21, and Android Studio's bundled `jbr` also works. |
| Android SDK | platform `android-37.0` and build-tools `36.0.0` |
| Gradle | the included wrapper (`gradlew`) |

Create a `local.properties` file in the project root that points at your SDK:

```properties
sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk
```

**Windows (PowerShell)**

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :domain:test :data:test :app:testDebugUnitTest
.\gradlew.bat :app:assembleRelease
```

**macOS and Linux**

```bash
export JAVA_HOME=/path/to/jdk-21
./gradlew :domain:test :data:test :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

The release APK is written to `app/build/outputs/apk/release/app-release.apk`.

### Test suites

| Module | Unit tests (last full run) |
| --- | ---: |
| `:domain` | 240 |
| `:data` | 112 |
| `:app` | 62 |

### Local release signing

Release builds read a keystore from `keystore.properties` in the project root, or from environment variables. The
`KEYSTORE_*` and `KEY_*` names are read first, and the older `MERIDIAN_*` names still work.

| Variable | Purpose |
| --- | --- |
| `KEYSTORE_FILE` | Path to the keystore file |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias |
| `KEY_PASSWORD` | Key password |

Without any of them, release builds are signed with the debug key, so local builds still install.

## Releasing

Releases are built and published by [`.github/workflows/release.yml`](.github/workflows/release.yml) whenever a
version tag is pushed.

```mermaid
flowchart LR
    A["Push tag vX.Y.Z"] --> B{"Tag matches<br/>versionName?"}
    B -- No --> X["Fail: nothing is published"]
    B -- Yes --> C{"All four signing<br/>secrets set?"}
    C -- No --> X
    C -- Yes --> D["Decode keystore<br/>and build the APK"]
    D --> E["GitHub Release<br/>with app-release.apk"]
```

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Commit, then tag the same version: `git tag v1.1.1` and `git push origin v1.1.1`.
3. The workflow builds the signed APK and publishes it with generated release notes.

Repository secrets the workflow needs:

| Secret | Contains |
| --- | --- |
| `KEYSTORE_BASE64` | The release keystore, base64-encoded |
| `KEYSTORE_PASSWORD` | The keystore password |
| `KEY_ALIAS` | The key alias |
| `KEY_PASSWORD` | The key password |

To produce the base64 value on Windows:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.keystore"))
```

> **Sign every release with the same keystore.** An installed copy only accepts updates signed with the same key, and
> the in-app updater depends on that.

## Architecture

Onyx TV uses clean layers. Business rules are pure Kotlin in `:domain`, so they are tested without a device.

```mermaid
flowchart LR
    subgraph APP[":app · Compose TV UI"]
        UI["Screens and ViewModels"]
        PLAYER["Player · recording service"]
    end
    subgraph DOMAIN[":domain · pure Kotlin"]
        UC["Use cases"]
        RULES["Rules · title parser · DVR planner"]
        IFACE["Repository interfaces"]
    end
    subgraph DATA[":data · implementations"]
        REPO["Repository implementations"]
        DB[("Room · schema v4")]
        NET["Retrofit · OkHttp"]
        SMB["smbj · NAS export"]
        WORK["WorkManager · AlarmManager"]
    end
    subgraph EXT["External services"]
        IPTV["M3U · Xtream"]
        JF["Jellyfin"]
        SEERR["Seerr"]
        ARR["Radarr · Sonarr"]
        NAS["SMB share"]
        GH["GitHub Releases"]
    end
    UI --> UC
    PLAYER --> UC
    UC --> RULES
    UC --> IFACE
    REPO -.->|implements| IFACE
    REPO --> DB
    REPO --> NET
    REPO --> SMB
    REPO --> WORK
    NET --> IPTV
    NET --> JF
    NET --> SEERR
    NET --> ARR
    NET --> GH
    SMB --> NAS
```

| Module | Contents |
| --- | --- |
| `:domain` | Models, repository interfaces, use cases and pure rules: title parsing, the DVR planner, SMB path formatting, PIN hashing and version comparison |
| `:data` | Room (schema v4, with migrations from v1), DataStore, Retrofit clients for Jellyfin, Seerr, Radarr, Sonarr, Xtream and M3U, the smbj exporter, WorkManager jobs and the GitHub update client |
| `:app` | Compose TV screens, navigation, ViewModels, the Media3 player, the recording service and the updater UI |

## Tech stack

| Area | Technology |
| --- | --- |
| UI | Jetpack Compose, `androidx.tv.material3`, Coil 3, Media3 (ExoPlayer and HLS) |
| Dependency injection | Hilt |
| Storage | Room (schema v4), DataStore Preferences, Android Keystore for encrypted credentials |
| Networking | Retrofit with kotlinx.serialization, OkHttp |
| NAS export | smbj 0.13 (SMB 2 and 3) |
| Background work | WorkManager, AlarmManager for exact recording starts, a foreground service for captures |
| Build | Android Gradle Plugin 9.5, Kotlin 2.4, Gradle 9.9 |
| Tests | JUnit, kotlin-test, kotlinx-coroutines-test |

Minimum Android version is 7.0 (API 24). Target is API 36.

## Project layout

```text
.github/workflows/release.yml   Tag-driven release build
domain/   Models, use cases and rules: title parsing, DVR planner, SMB paths, PIN, versions
data/     Room, DataStore, Retrofit clients, smbj export, WorkManager jobs, GitHub updater
app/      Compose TV screens, navigation, ViewModels, player, recording service
docs/     Images used by this README
```

## Privacy and security

- **No analytics or crash reporting.** The project includes no analytics, tracking or crash-reporting SDKs.
- **Encrypted credentials.** IPTV passwords, the Seerr key, the Jellyfin token and the NAS password are encrypted with
  a key held in the Android Keystore.
- **Only the services you configure.** The app talks to the IPTV, Jellyfin, Seerr, Radarr and Sonarr servers and NAS
  shares you add. It also loads public artwork and trailers (TMDB images and YouTube), and checks GitHub for updates.
- **Plain HTTP is allowed.** Home servers often run without TLS, so the app permits cleartext traffic.

## Notes

- Recordings are written to `MeridianTV/Recordings` on the device's shared storage. Existing recordings keep their paths.
- The Jellyfin client identifies itself as "Onyx TV" on the server's dashboard.

## Contributing

Bug reports and feature requests are welcome in the issue tracker. Before opening a pull request, run the test
commands in [Build from source](#build-from-source).

## License

No license has been chosen yet. Until one is added, the source code is not licensed for reuse.

## Acknowledgements

Onyx TV builds on [Jellyfin](https://jellyfin.org), [Radarr](https://radarr.video), [Sonarr](https://sonarr.tv),
[smbj](https://github.com/hierynomus/smbj), Seerr, Jetpack Compose and the wider Android open-source ecosystem.

---

## עברית

<div dir="rtl">

**Onyx TV** היא אפליקציה ל-Android TV לטלוויזיה חיה (IPTV), לספריית Jellyfin ולגילוי תכנים דרך Seerr. היא נבנתה
לשלט של הטלוויזיה.

- **טלוויזיה חיה ומדריך שידורים:** רשימות M3U או Xtream Codes, מדריך תוכניות, צפייה מאוחרת ומעבר מהיר לערוץ לפי מספר.
- **הקלטה חכמה לסדרות:** לחיצה אחת קובעת הקלטה של כל העונות.
- **Jellyfin ו-Seerr:** סרטים וסדרות, ובקשות הורדה דרך Radarr ו-Sonarr.
- **ייצוא ל-NAS:** העתקה אוטומטית של הקלטות לתיקיית SMB משותפת.
- **מצב צפייה פשוט:** טלוויזיה חיה בלבד, עם קוד PIN בן ארבע ספרות ליציאה.
- **עדכונים מתוך האפליקציה:** בדיקה והתקנה של גרסאות חדשות מ-GitHub Releases.
- אנגלית ועברית, עם תצוגה מימין לשמאל.

להתקנה, ראו את [סעיף ההתקנה](#install). לבנייה מהקוד, ראו [בנייה מהקוד](#build-from-source).

</div>
