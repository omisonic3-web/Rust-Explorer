# FileExplorer — Kotlin · Compose · Material 3 · Clean Architecture + MVVM

**DI: Hilt** (KSP). **DB: Room** (favorites/pins, recents, trash metadata, per-folder sort/view). **Images: Coil** (+ coil-video). **Preview: Media3 ExoPlayer**.
**Background ops: `OperationManager` + foreground service** (interactive conflict dialog needs a live coroutine, so WorkManager was not used).
`minSdk 30`, `targetSdk 35`.

## Android CI

The Android Studio export includes the Gradle Wrapper (`gradlew` / `gradlew.bat`) and prebuilt Rust native libraries for `arm64-v8a`, `armeabi-v7a`, and `x86_64`.

For a normal Android Studio build, open this `rust-explorer-source` directory and run the Gradle tasks:

```bash
./gradlew --no-daemon testDebugUnitTest
./gradlew --no-daemon assembleDebug
```

The prebuilt `.so` files are packaged automatically. Rebuilding the Rust engine from source is optional and requires Rust 1.85+, the Android NDK, the three Rust Android targets, and `cargo-ndk`:

```bash
cd core
cargo test --release
./build-android.sh
cd ..
./gradlew --no-daemon testDebugUnitTest
./gradlew --no-daemon assembleDebug
```

The repository also contains a dedicated Android Studio source validation workflow at `.github/workflows/android-studio-source.yml`; it runs JVM tests, assembles the APK, and checks that all three native libraries are included.

The Android workflow publishes the `rust-explorer-debug-native` artifact. The APK includes the Rust engine for the three listed ABIs; on devices with one of those ABIs, Settings → Performance can load it and run the Kotlin/Rust comparison.

## Package layout
```
domain/   model/ (FileItem, SortOption, Conflict*, TransferRequest ...)   repository/ (StorageRepository, StorageSource, TrashRepository,
          LibraryRepository, ArchiveRepository, InsightsRepository)   usecase/ (ListDirectory, SearchFiles, MoveToTrash, BatchRename(+Planner), FindDuplicates)
data/     local/ (LocalStorageSource, RemoteStorageSource + WebDAV stub)   repo/ (StorageRepositoryImpl, Trash/Library/Insights impls)
          db/ (Room)   ops/ (FileTransferEngine, OperationManager, OperationService)   archive/ (zip/7z/tar/tar.gz/gz/rar)   prefs/ (DataStore)
ui/       theme/ nav/ (adaptive NavigationSuiteScaffold, PermissionGate)   dashboard/ browser/ (VM, screen, details sheet)   search/ insights/ settings/
          viewer/ (image, text editor, archive + media sheets)   ops/ (progress card, conflict sheet, Undo snackbar)   components/
```

## Behaviour worth knowing
- **Conflicts**: Skip / Replace / Keep both / Apply to all. Copying a file onto itself is forced to Keep-both (it can never delete its own source); folders merge and only conflicting files are asked about; a folder can't be copied into itself.
- **Trash**: files are renamed into `<volume>/.FileExplorerTrash/<uuid>` (atomic, same volume), metadata in Room, restore with name-collision handling, auto-purge after 30 days at app start. Undo snackbar for trash and move.
- **Archives**: zip-slip guard on extraction, half-written archives deleted on failure. **RAR is extract-only.**
- **Duplicates**: size → head/tail fingerprint → full SHA-256. "Keep one of each" never selects every copy.
- **Text editor**: strict UTF-8, falls back to ISO-8859-1, 5 MB cap, atomic save; editing limited to plain text/JSON/XML/log/markdown/csv/yaml/ini.
- **Permissions**: full access via `MANAGE_EXTERNAL_STORAGE`; declining falls back to a "limited mode" with `READ_MEDIA_*` (media files only).
- **Servers** (`data/remote/`) share one `RemoteSource` interface, so browse / open / download / upload / paste work the same for **WebDAV** and **SMB**.
- **WebDAV**: OkHttp client (PROPFIND/GET/PUT/MKCOL/MOVE/DELETE), Basic auth. Servers are added from Home → Servers; the connection is verified before anything is saved, and passwords are encrypted with an Android Keystore AES-GCM key. Browse, open (downloads to a cache that is cleared daily), download to `Download/`, upload from the system picker, new folder, rename, delete. Uploads and downloads never overwrite (collisions become `name (1).ext`); MOVE uses `Overwrite: F`.
  - `https://` only unless you tick "Allow insecure HTTP" for that server. Self-signed certificates are **not** accepted.
  - **Paste across phone and server**: Copy/Move works in both directions (files and folders). Same-server paste uses server-side COPY/MOVE (no data through the phone). Name clashes become `name (1).ext` instead of asking. Move = copy, then delete the source only if the copy succeeded. No Undo for cross-paste.
  - Not included: paste between two *different* servers, resume, FTP.
- **SMB** (smbj, SMB2/3): host or `host:port`, share name, optional domain; empty username = guest. Move inside a share is an instant rename; **copy inside a share streams through the phone** (SMB has no portable server-side copy). SMB1-only (very old) servers are not supported. SMB uses TCP 445, so the phone must be on the same network / VPN as the server. Passwords are encrypted exactly like WebDAV ones.

## Not verified / known gaps (be aware before shipping)
- Device-specific behaviour (storage permissions, media decoding, remote servers, and the six appearance modes) still requires verification on physical Android devices and different screen sizes. A successful CI build is not a substitute for that device check.
- Storage "Apps & system" is derived (used − readable files), not read from `StorageStatsManager`.
- Per-category breakdown walks the whole volume on a background thread; very large storage can take a while (shown as "Analyzing…").
- SMB code was written against the smbj API without being compiled here; expect a small API fix or two. WebDAV/SMB code is untested against real servers here (MockWebServer tests in `WebDavClientTest` cover the protocol handling). Try Nextcloud/ownCloud first; quirky NAS firmwares may need tweaks.
- Not implemented: shared-element transitions, SD-card write via SAF fallback (relies on all-files access), Compose UI tests, release signing.

## UI polish (final pass)
Pull-to-refresh on Home and every folder; friendly empty / error states with "Try again"; animated list and grid reordering; item count under the title;
tab cross-fade and slide transitions for viewers; predictive back enabled; adaptive + themed (monochrome) launcher icon; "storage almost full" hint;
search clear button; settings grouped into Appearance / Files / Storage / About, with a cache-clear control.

## Rust engine pilot (`core/`)
Optional native engine for **storage scan** and **duplicate search** (parallel walk, BLAKE3, cancellable), exposed to Kotlin through UniFFI.
* The app builds and runs **without** it; Settings → Performance shows the switch disabled until `libfileexplorer_core.so` is present.
* Build the library locally with `core/build-android.sh` (setup steps in the script header), then rebuild the app. CI performs this step automatically.
* Settings → "Compare engines" runs the same scan and duplicate search with Kotlin and Rust on your storage, shows both timings and checks the results are identical.
* If the Rust engine ever fails at runtime, the repositories fall back to the Kotlin implementation automatically.
* Rust tests: `cd core && cargo test --release` (needs Rust 1.85+). Desktop timing: `cargo run --release --example bench -- <folder>`.
