# Melodia — Test Cases, Acceptance Criteria Mapping & Verification Report

This document maps **Melodia** automated unit tests and manual acceptance test cases to the **A01** functional (`FR-01`–`FR-18`) and non-functional (`NFR`) requirements, covering both the Android application (`mobile/`) and the Web Admin Panel (`admin/`).

---

## 1. Environment & Verification Scope

| Item | Details |
| --- | --- |
| **Android Build Target** | `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26` (Android 8.0+) |
| **Kotlin / Compose** | Kotlin `2.3.20`, Jetpack Compose BOM `2026.03.01`, Media3 `1.5.1` |
| **Artifact Tested** | `mobile/app/build/outputs/apk/debug/app-debug.apk` |
| **Backend & Media** | Firebase Auth, Cloud Firestore (offline persistence), Cloudinary, `firestore.rules` |
| **Web Admin** | `admin/index.html`, `admin/app.js`, `admin/styles.css` (ES Modules + Firebase Web SDK `11.4.0`) |

> [!NOTE]
> **Verification Honesty:** All JVM unit tests (`testDebugUnitTest`), Kotlin compilation (`compileDebugKotlin`, `compileDebugAndroidTestKotlin`), APK packaging (`assembleDebug`), and Web Admin JS syntax validation (`node --check`) were executed directly in this workspace. Device-dependent steps (`Manual Status = Pending Device Check` below) are ready for interactive execution on an Android device/emulator and live browser session.

---

## 2. Automated Test Suite Results (Verified)

Command executed from `mobile/`:

```powershell
.\gradlew.bat testDebugUnitTest compileDebugAndroidTestKotlin assembleDebug --console=plain
```

| Test Suite | Tests | Failures | Errors | Skipped | Covered Area |
| --- | --- | --- | --- | --- | --- |
| `NetworkMonitorTest` | 1 | 0 | 0 | 0 | Connectivity capability validation (`isOnline` logic) |
| `PlaybackQueueStoreTest` | 2 | 0 | 0 | 0 | Persisted queue serialization & reload (`PlaybackQueueStore`) |
| `FirestoreMappersTest` | 10 | 0 | 0 | 0 | Song, Artist, Album, Playlist, Genre, Credit & `ownerUid` mapping |
| `MonthlyListenersFormatterTest` | 3 | 0 | 0 | 0 | `K`/`M`/`B` listener count formatting |
| `AuthRepositoryTest` | 13 | 0 | 0 | 0 | Login/Register validation, guest fallback, artist request state, logout cleanup |
| `CatalogRepositoryTest` | 16 | 0 | 0 | 0 | Catalog sync, history entries, artist self-CRUD ownership & cascade logic |
| `DownloadPolicyTest` | 20 | 0 | 0 | 0 | Storage/Wi-Fi/Guest guards, HTTP Range resume, per-user logout retention, legacy migration, `Mp3ExportPolicy` |
| `PlayerLogicTest` | 22 | 0 | 0 | 0 | 30s guest limit, `QualifiedPlayTracker`, shuffle/repeat/queue bounds, `classifyPlaybackError` |
| `PlaylistRepositoryTest` | 13 | 0 | 0 | 0 | Playlist create/rename/update, duplicate detection, reorder & song count sync |
| `RecommendationEngineTest` | 4 | 0 | 0 | 0 | `Sonic Chemistry` & `Quick Picks` affinity scoring |
| `AdminValidatorTest` | 9 | 0 | 0 | 0 | Artist Studio input bounds matching `firestore.rules` |
| `ErrorMessageLocalizerAndLocaleTest` | 5 | 0 | 0 | 0 | Firebase/Media3/Studio error classification & `AppLocaleManager` normalization |
| `ResponsiveLayoutPolicyTest` | 3 | 0 | 0 | 0 | Two-pane player, adaptive Quick Picks columns, safe artwork bounds |
| `HistoryGrouperTest` | 3 | 0 | 0 | 0 | Grouping history by `Today` / `Yesterday` / date & per-day deduplication |
| `NavigationBackStackTest` | 4 | 0 | 0 | 0 | Back stack push/pop/root-tab switching |
| `LyricsParserTest` | 4 | 0 | 0 | 0 | LRC timestamp parsing, sorting & active-line lookup |
| `SearchFilterTest` | 3 | 0 | 0 | 0 | Genre filter, recent query normalization & offline downloads filter |
| **TOTAL (17 Suites)** | **135** | **0** | **0** | **0** | **All JVM unit tests passed** |

---

## 3. Manual Test Cases Mapped to Acceptance Criteria (`A01`)

### Auth, Onboarding & Artist Verification (`FR-01`, `FR-02`, `FR-18`)

| TC ID | Requirement | Scenario & Test Steps | Expected Acceptance Result | Automated Backing | Device Check |
| --- | --- | --- | --- | --- | --- |
| `TC-01` | `FR-01` | Fresh install launch: observe Splash screen -> swipe through 3 Onboarding slides -> tap `Get Started` (or `Skip`). | Splash appears briefly without UI flicker; Onboarding completes once and persists `onboardingCompleted = true`; subsequent launches go directly to Auth or Home. | `SettingsDataStore` + `MainScreenTest` | Pending Device Check |
| `TC-02` | `FR-01` | On Auth (`Sign Up`), toggle password visibility with the eye icon, enter valid username/email/8+ char password, select 3+ genres, submit. | Eye icon toggles masked/plain text; user account created in Firebase Auth & `users/{uid}` (`role = "user"`) and navigates to Home. | `AuthRepositoryTest`, `MainScreenTest` | Pending Device Check |
| `TC-03` | `FR-02` | On Auth (`Sign In`), toggle eye icon, test wrong password, then sign in with valid credentials; verify offline Auth banner -> tap `Open Downloads`. | Invalid credentials display localized EN/VI error; valid sign-in persists session across app restarts; offline Auth opens standalone Downloads without crashing. | `AuthRepositoryTest`, `ErrorMessageLocalizerAndLocaleTest` | Pending Device Check |
| `TC-04` | `FR-02` | Turn off Wi-Fi/Data while already signed in, kill app, reopen app. | Cached signed-in user restores directly to Home with offline banner; downloaded `.enc` tracks remain playable in full. | `AuthRepositoryImpl` cached profile | Pending Device Check |
| `TC-05` | `FR-01` / Artist | As `user`, open Settings -> `Request Artist Account` -> submit Stage Name -> sign in to Web Admin -> `Users & Artist Approvals` -> click `Approve Artist`. | Mobile shows `pending` state; Web Admin creates/links `artists/{id}` and updates `role = "artist"`; mobile unlocks `Artist Studio` shortcut on Home & Settings. | `AuthRepositoryTest`, `firestore.rules` | Pending Device Check |

### Discovery, Search & Navigation (`FR-03`, `FR-04`, `FR-14`)

| TC ID | Requirement | Scenario & Test Steps | Expected Acceptance Result | Automated Backing | Device Check |
| --- | --- | --- | --- | --- | --- |
| `TC-06` | `FR-03` | Open Home online: inspect Quick Picks, Sonic Chemistry, New Releases, Featured Artists, Curated Mixes, category chips; then disable network and tap Retry. | Sections populate dynamically from Firestore; category chips filter tracks; offline without cache shows localized sync error + working `Retry`. | `RecommendationEngineTest`, `ErrorMessageLocalizerAndLocaleTest` | Pending Device Check |
| `TC-07` | `FR-04` | Type query in Search (debounce 300ms), verify recent searches persist after restart, clear recent searches; turn off network and search again. | Search filters Songs/Artists/Albums/Playlists; recent searches persist via `SettingsDataStore`; offline mode defaults to `Downloads Only` with `Show All Cached` toggle. | `SearchFilterTest` | Pending Device Check |
| `TC-08` | `FR-14` | Navigate `Home -> ArtistDetail -> AlbumDetail -> ArtistDetail`, then press system Back / top Back repeatedly. | Each detail screen pushes onto back stack; Back pops in exact reverse order; Artist shows Bio/Follow/Top Tracks/Discography; missing ID renders Not-Found state. | `NavigationBackStackTest` | Pending Device Check |

### Playback, Background Media3, Queue & Lyrics (`FR-05`, `FR-06`, `FR-07`, `FR-13`, `FR-15`)

| TC ID | Requirement | Scenario & Test Steps | Expected Acceptance Result | Automated Backing | Device Check |
| --- | --- | --- | --- | --- | --- |
| `TC-09` | `FR-05` | Test Play, Pause, Seek, Previous/Next, Shuffle ON/OFF, Repeat (`OFF -> ALL -> ONE`), and Guest 30s preview cap. | Controls sync between `MiniPlayer` and `NowPlayingScreen`; Shuffle ON/OFF restores original order; Repeat cycles all 3 modes; Guest stops at 30s with sign-in prompt. | `PlayerLogicTest` | Pending Device Check |
| `TC-10` | `FR-05` (Offline) | Disable internet, attempt to play a non-downloaded song from Home/MiniPlayer/NowPlaying; also play a downloaded `.enc` song. | Non-downloaded song stops immediately with localized `"No internet connection..."` message (not `"Source error"`); downloaded song plays seamlessly offline. | `PlayerLogicTest.classifyPlaybackError*` | Pending Device Check |
| `TC-11` | `FR-06` | Lock screen or minimize app during playback; test notification Play/Pause/Next/Previous; unplug headset or disable BT. | Media notification displays metadata & working Next/Prev queue controls; audio pauses cleanly on noisy disconnect. | `PlayerService` (`MediaSessionService`) | Pending Device Check |
| `TC-12` | `FR-07` | Tap `Play Next` in `SongActionSheet`, drag-reorder items in `QueueSheet` (and test Up/Down), force-close and reopen app. | `Play Next` inserts after current track without wiping queue; reorder updates playback order & MediaController; queue restores paused on next launch. | `PlayerLogicTest`, `PlaybackQueueStoreTest` | Pending Device Check |
| `TC-13` | `FR-13` | Open `LyricsSheet` on a song with LRC timestamps, watch active-line auto-scroll, tap a future/past lyric line. | Active line highlights as `"NOW SINGING"`; tapping any timestamped line seeks ExoPlayer to that exact millisecond. | `LyricsParserTest` | Pending Device Check |
| `TC-14` | `FR-15` | Open `SleepTimerSheet`, test preset countdown & `End of current track`. | Timer displays remaining countdown, applies 30s fade-out near expiry, or stops cleanly at track completion. | Manual playback check | Pending Device Check |

### Library, Playlists, Favorites & History (`FR-08`, `FR-09`, `FR-10`, `FR-12`)

| TC ID | Requirement | Scenario & Test Steps | Expected Acceptance Result | Automated Backing | Device Check |
| --- | --- | --- | --- | --- | --- |
| `TC-15` | `FR-08` | Create playlist with `Public/Private` toggle, rename/edit description & visibility, delete with confirmation dialog. | Firestore `users/{uid}/playlists` reflects updates; delete removes playlist after confirmation. | `PlaylistRepositoryTest` | Pending Device Check |
| `TC-16` | `FR-09` | From a track with 0 playlists, tap `Add to Playlist` -> create playlist inline; inside `PlaylistDetail`, tap `Add Songs`, reorder songs, and remove song. | Inline creation creates playlist and adds song atomically; `PlaylistDetail` supports adding, drag/button reordering, and deleting songs with duplicate check. | `PlaylistRepositoryTest` | Pending Device Check |
| `TC-17` | `FR-10` & `FR-12` | Like/unlike a song, play >= 30s (or >= 80% short track), open `Favorites` and `History`, tap `Clear History`. | `Favorites` syncs immediately; `History` records play timestamps, groups by `Today` / `Yesterday` / date, and clears when requested. | `CatalogRepositoryTest`, `HistoryGrouperTest` | Pending Device Check |

### Encrypted Downloads, Per-User Sign Out & MP3 Export (`FR-11`)

| TC ID | Requirement | Scenario & Test Steps | Expected Acceptance Result | Automated Backing | Device Check |
| --- | --- | --- | --- | --- | --- |
| `TC-18` | `FR-11` | Enable `Wi-Fi only` while on mobile data -> tap Download -> choose `Download via Mobile Data`; pause mid-download -> resume -> complete. | Dialog prompts Cellular vs Wait for Wi-Fi; system notification tracks `%`; Pause retains `.raw.part` and Resume uses HTTP `Range`; completion encrypts `<songId>.enc`. | `DownloadPolicyTest` | Pending Device Check |
| `TC-19` | `FR-11` (Per-User Sign Out) | Download Track A as Account 1 -> Sign Out -> sign in as Account 2 -> Sign Out -> sign back in as Account 1. | On Sign Out, `.raw.part`, paused tasks, and playback queue clear; Account 2 sees empty Downloads; Account 1 sees Track A restored and playable offline. | `DownloadPolicyTest.userScoped*`, `DownloadPolicyTest.clearTransientForUser*` | Pending Device Check |
| `TC-20` | `FR-11` (MP3 Export) | Tap `Save MP3 to Device` from `SongActionSheet` or `DownloadsScreen` (both on a downloaded track offline and an uncached track online). | Valid `<Title> - <Artist>.mp3` is saved into `Download/Melodia/` and visible in the device Files/Downloads app and external players. | `DownloadPolicyTest.mp3ExportPolicy*` | Pending Device Check |

### Artist Studio, Localization, Accessibility, Responsive UI & Web Admin (`FR-17`, `NFR-12`)

| TC ID | Requirement | Scenario & Test Steps | Expected Acceptance Result | Automated Backing | Device Check |
| --- | --- | --- | --- | --- | --- |
| `TC-21` | `FR-17` (Mobile) | Sign in as `artist` -> tap Home `Artist Studio` shortcut -> publish, edit, delete own song; create/rename/delete album; update artist bio/name. | Own entities succeed and cascade artist/album renames; Admin-managed tracks show read-only badge; non-empty album deletion is blocked with clear message. | `AdminValidatorTest`, `CatalogRepositoryTest`, `firestore.rules` | Pending Device Check |
| `TC-22` | `FR-17` (Web Admin) | Serve `admin/`, initialize Firebase config, sign in as `admin`, click `▶ Play` in Songs table and `Nghe thử URL trong Form`, verify LRC sync & seek. | Audio plays in sticky bottom bar; active LRC lyric highlights in sync; clicking any line seeks audio; `[mm:ss.xx]` stamp and detected duration helper insert cleanly into form. | `node --check admin/app.js` | Pending Device Check |
| `TC-23` | `i18n` & `NFR-12` | Toggle `EN`/`VI` pill on Auth, Home, Search, Downloads, Settings, Now Playing, Artist Studio; enable `Text Size & Readability` in Settings. | Entire UI, dialogs, snackbars, errors, and download notifications switch language immediately without restarting; larger font scale preserves readability. | `ErrorMessageLocalizerAndLocaleTest` | Pending Device Check |
| `TC-24` | Responsive UI | Rotate phone to landscape and resize to tablet width (`>= 600dp`) on Onboarding, Auth, Home, Search, Library, Downloads, Now Playing, Artist Studio. | `NowPlayingScreen` switches to side-by-side cover + controls in landscape/tablet; Auth/Onboarding/Studio center readable form widths; Home Quick Picks expands columns cleanly. | `ResponsiveLayoutPolicyTest` + `assembleDebug` | Pending Device Check |
