# Melodia — High-Fidelity Music Streaming & Studio Platform

Melodia is a native Android music streaming client built with **Kotlin**, **Jetpack Compose**, and **Material Design 3**, paired with a standalone **Web Admin Panel** (`admin/`) and powered by **Firebase Spark** (Authentication, Cloud Firestore, Cloud Messaging, Crashlytics) plus **Cloudinary** media delivery.

---

## Core Features

### Mobile Application (`mobile/`)

#### 1. Onboarding, Authentication & Role System

- **Splash & 3-Slide Onboarding**: Session restoration screen (`SplashScreen`) and first-run `OnboardingScreen` with skip/next/get-started persistence.
- **Email/Password & Guest Mode**: Firebase Auth accounts plus Guest preview mode (30-second track preview limit).
- **Artist Verification Request**: Standard users can submit an Artist upgrade request (stage name) from Settings for Admin approval.
- **Encrypted Session Persistence**: `TokenStore` backed by `EncryptedSharedPreferences`.

#### 2. Discovery, Search & Library

- **Home Feed**: Dynamic genre chips, Quick Picks, Jump Back In, New Releases, Featured Artists, Curated Mixes, and **Sonic Chemistry** taste-match playlists (`RecommendationEngine`), with skeleton loading and retry states.
- **Debounced Real-Time Search**: 300ms debounced search across Songs, Artists, Albums, and Playlists with persistent recent searches and offline **Downloads Only** / **Show All Cached** filtering.
- **Library & Playlists**: Pinned Favorites, Day-grouped Listening History (`Today`, `Yesterday`, date), Followed Artists, and full Playlist CRUD (create with Public/Private toggle, rename/edit, reorder tracks, inline playlist creation in picker, Add Songs picker).

#### 3. Media3 Audio Engine, Lyrics & Queue

- **Persistent Mini Player & Now Playing**: Shuffle, Repeat (`OFF` / `ALL` / `ONE`), interactive seekbar, buffering indicator, auto-retry on transient stream failures, and real audio output device detection.
- **Foreground MediaSessionService**: Background playback, lock-screen controls, notification actions, audio focus handling, and headset-unplug pause (`ACTION_AUDIO_BECOMING_NOISY`).
- **Live Synced LRC Lyrics**: Millisecond LRC parser with active-line highlight, auto-scroll, and **tap-to-seek** to jump directly to any timestamped line.
- **Queue Management & Sleep Timer**: Non-destructive `Play Next`, drag-and-drop queue reordering (with accessible Up/Down controls), persisted queue restoration across restarts, and Sleep Timer presets (`5`–`60` min or End of Current Track) with 30s fade-out.

#### 4. Offline Downloads & MP3 Export

- **Per-User AES-256-GCM Encrypted Downloads**: Stores offline tracks inside app-private storage (`filesDir/melodia_downloads/users/<uid>/`) using hardware-backed `AndroidKeyStore` keys. Completed tracks remain isolated per account across Sign Out and restore automatically when that user signs back in.
- **WorkManager Background Downloads**: Progress notifications, Pause/Resume via HTTP `Range` (`206 Partial Content`), 200 MB low-storage guard, and cellular confirmation dialog when `Wi-Fi only` is enabled.
- **Save MP3 to Device**: Exports decrypted offline tracks (or streams when online) to public `Download/Melodia/<Title> - <Artist>.mp3` via `MediaStore.Downloads` (API 29+) or `WRITE_EXTERNAL_STORAGE` (API 26–28).
- **Offline Awareness**: Real-time `NetworkMonitor`, explicit offline banners, `OfflineDownloads` access from Auth screen, and localized offline error classification (`PlayerRepositoryImpl` + `ErrorMessageLocalizer`).

#### 5. Artist Studio & Accessibility

- **Artist Studio (`role == "artist"`)**: Self-scoped CRUD for the artist's own Songs, Albums, and Artist Profile (with ownership checks matching `firestore.rules` and a 1-tap shortcut banner on `HomeScreen`).
- **Bilingual EN/VI & Adaptive Layout**: Instant in-app `EN`/`VI` switcher pill across screens (`AppLocaleManager` + `values/strings.xml` + `values-vi/strings.xml`), font-scale readability toggle, and responsive layouts across portrait, landscape, and tablet screen widths.

### Web Admin Panel (`admin/`)

- Full catalog management (Songs, Artists, Genres, Albums, Curated Playlists) including JSON batch create/merge/export.
- **Users & Artist Approvals**: Filter `pending` requests, approve/reject artist applications (auto-linking or creating artist records), demote/suspend/reactivate accounts.
- **Sticky Audio Player & Live LRC Sync Check**: Play catalog songs or draft form URLs directly in the browser, verify synced lyrics in real time, click any lyric line to seek, and stamp `[mm:ss.xx]` timestamps at the cursor.

---

## System Architecture & Repository Structure

The repository separates listener/artist mobile functionality from global administrative CRUD:

```text
Melodia/
├── admin/                                  # Standalone Web Admin SPA (HTML/CSS/ES Modules + Firebase Web SDK)
│   ├── index.html
│   ├── styles.css
│   └── app.js
├── docs/
│   └── MANUAL_TEST_CASES_AND_RESULTS.md    # Acceptance criteria test matrix & verification report
├── firestore.rules                         # Role-based & ownership-enforced Firestore security rules
├── firestore.indexes.json                  # Firestore composite indexes
├── firebase.json                           # Firebase CLI & emulator configuration
└── mobile/
    ├── gradle/libs.versions.toml           # Centralized Gradle dependency versions
    └── app/src/main/kotlin/com/melodia/app/
        ├── MelodiaApp.kt                   # Application entrypoint & locale initialization
        ├── MainActivity.kt                 # Single-activity Compose host & live locale/density providers
        ├── di/AppContainer.kt              # Manual dependency container & auth-scoped download sync
        ├── domain/
        │   ├── model/                      # Immutable domain models (Song, Artist, Album, Playlist, User)
        │   └── repository/                 # Repository contracts & outcome enums
        ├── data/
        │   ├── local/
        │   │   ├── downloads/              # LocalDownloadStore (per-user), DownloadGuardPolicy, Mp3DeviceExporter
        │   │   ├── network/                # NetworkMonitor (ConnectivityManager callback)
        │   │   ├── preferences/            # SettingsDataStore, PlaybackQueueStore, AppLocaleManager
        │   │   └── security/               # AesCipherManager (AndroidKeyStore), TokenStore
        │   ├── remote/firebase/            # AuthGateway, CatalogDataSource, PlaylistDataSource, Mappers
        │   └── repository/                 # Auth, Catalog, Playlist, Player, Download repository impls
        ├── service/
        │   ├── download/                   # DownloadWorker (WorkManager + HTTP Range + progress notifications)
        │   ├── player/                     # PlayerService (Media3) & EncryptedFileDataSource
        │   └── push/                       # MelodiaMessagingService (FCM)
        └── presentation/
            ├── MelodiaAppRoot.kt           # Navigation back stack, mini/full player host, dialogs & sheets
            ├── admin/                      # ArtistStudioScreen & ArtistStudioValidator
            ├── artist/                     # ArtistDetailScreen & AlbumDetailScreen
            ├── auth/                       # SplashScreen, OnboardingScreen, AuthScreen
            ├── common/                     # MiniPlayer, SongItemRow, SongActionSheet, LanguageTogglePill, ErrorMessageLocalizer
            ├── downloads/                  # DownloadsScreen
            ├── home/                       # HomeScreen
            ├── library/                    # LibraryScreen, PlaylistDetailScreen, FavoritesScreen, HistoryScreen
            ├── player/                     # NowPlayingScreen, LyricsSheet, QueueSheet, SleepTimerSheet, SongCreditsSheet
            ├── search/                     # SearchScreen
            ├── settings/                   # SettingsScreen
            └── theme/                      # Material 3 Dark/Light color palette & typography
```

> [!NOTE]
> The mobile app uses Clean Architecture layering (`domain` / `data` / `service` / `presentation`) with manual DI (`AppContainer`) and reactive `StateFlow` state holders. Refactoring `MelodiaAppRoot.kt` into dedicated per-screen `ViewModel` classes is tracked as a future maintainability enhancement.

---

## Technology Stack

| Layer / Concern | Technology |
| --- | --- |
| **Language & UI** | Kotlin 2.3.20, Jetpack Compose (BOM `2026.03.01`), Material 3 |
| **Audio & Media** | AndroidX Media3 `1.5.1` (`ExoPlayer`, `MediaSessionService`) |
| **Concurrency & State** | Kotlin Coroutines, `StateFlow`, Unidirectional Data Flow |
| **Security** | `AndroidKeyStore` (`AES/GCM/NoPadding` 256-bit), `EncryptedSharedPreferences` |
| **Storage & Background** | Jetpack DataStore Preferences, App-Private JSON Store, WorkManager `2.10.0`, MediaStore |
| **Backend & Media** | Firebase Auth, Cloud Firestore (offline persistence), FCM, Crashlytics, Cloudinary |
| **Web Admin** | Vanilla ES Modules, Firebase JS SDK `11.4.0`, HTML5 Audio + LRC Sync |
| **Testing** | JUnit 4, `kotlinx-coroutines-test`, Compose UI Test (`androidTest`) |

---

## Prerequisites & Setup

### 1. Required Tools

- **JDK**: 17 (configured via `jvmToolchain(17)`)
- **Android SDK**: `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26` (Android 8.0+)
- **Android Studio** (or Gradle Wrapper included in `mobile/`)
- **Firebase CLI** (optional, for deploying `firestore.rules` or running local emulators)
- **Local HTTP server** (e.g., VS Code Live Server, `python -m http.server`, or `npx serve`) to open `admin/`

### 2. Configure Firebase for Mobile (`google-services.json`)

For security, `mobile/app/google-services.json` is excluded via [mobile/app/.gitignore](mobile/app/.gitignore) and is **not** committed to GitHub. Before building the Android app:

1. Create or open your Firebase project in the Firebase Console.
2. Register an Android app with package name **`com.melodia.app`**.
3. Enable **Authentication** (`Email/Password` and `Anonymous` for Guest preview) and **Cloud Firestore**.
4. Download `google-services.json` from Firebase Project Settings and place it at:

   ```text
   mobile/app/google-services.json
   ```

5. Deploy security rules and indexes from the repository root:

   ```powershell
   firebase deploy --only firestore:rules,firestore:indexes
   ```

---

## Build, Run & Test Instructions

All Gradle commands must be executed inside the `mobile/` directory:

```powershell
cd mobile
```

### Run Unit Tests

```powershell
.\gradlew.bat testDebugUnitTest --console=plain
```

Runs JVM unit test suites under `mobile/app/src/test/` covering playback policy, LRC parsing, download guards, per-user download isolation, MP3 filename/source policy, recommendation scoring, search/history logic, back stack navigation, Artist Studio validation, and error/locale mapping.

### Build Installable Debug APK

```powershell
.\gradlew.bat assembleDebug --console=plain
```

The debug APK is generated at:

```text
mobile/app/build/outputs/apk/debug/app-debug.apk
```

To install onto a connected Android device or emulator via ADB:

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> [!IMPORTANT]
> `buildTypes.release` in `mobile/app/build.gradle.kts` does not currently bundle a release signing keystore. Use `assembleDebug` (`app-debug.apk`) for QA and demo distribution unless you configure your own release `signingConfig`.

### Run the Web Admin Panel (`admin/`)

Because `admin/app.js` uses browser ES Modules, serve `admin/` over HTTP rather than opening `index.html` directly via `file://`:

```powershell
cd admin
python -m http.server 5500
```

Then open `http://localhost:5500` in your browser:

1. Paste your **Firebase Web App Config JSON** (`apiKey`, `authDomain`, `projectId`, etc.) into Section 1 and click **Initialize Firebase** (saved in browser `localStorage`).
2. Sign in with a Firebase user whose `users/{uid}.role` is `"admin"`.
3. Use the tabs to manage catalog entities, approve/reject pending Artist requests under **Users & Artist Approvals**, and test tracks + LRC timing directly via the bottom audio player.

---

## Testing & Verification Documentation

Detailed manual test cases mapped to A01 functional requirements, acceptance criteria, and automated unit test execution results are maintained in [docs/MANUAL_TEST_CASES_AND_RESULTS.md](docs/MANUAL_TEST_CASES_AND_RESULTS.md).
