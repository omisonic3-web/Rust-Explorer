# fileexplorer_core (pilot)

Rust engine for the two heaviest read-only jobs: **storage scan** (category totals, large files, Downloads size) and **duplicate detection**
(size → head/tail fingerprint → full BLAKE3). Kotlin keeps the UI, permissions and every operation that *changes* files.

* Parallel directory walk on a pool of at most 4 threads (battery / thermals friendly).
* Cooperative cancellation (`CancelToken`) wired to Kotlin coroutine cancellation.
* Panics become Kotlin exceptions (no `panic = "abort"`); the app falls back to the Kotlin implementation on any engine error.
* Category rules mirror `FileCategory.fromExtension` in Kotlin; `categories_match_kotlin_rules` guards the edge cases.

## Build for Android
`./build-android.sh` (see the header of that file for the one-time setup). Without the `.so` the app still builds and runs; the Settings switch just stays disabled.

## Test on the desktop
```
cargo test --release
cargo run --release --example bench -- ~/SomeBigFolder
```
## Changing the API
Edit `src/lib.rs`, then `./regen-bindings.sh` to refresh `app/src/main/java/uniffi/fileexplorer_core/fileexplorer_core.kt`.
