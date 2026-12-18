#!/usr/bin/env bash
# Only needed after you CHANGE the Rust API (src/lib.rs). The generated Kotlin is already committed.
# Uses a debug build because release builds strip the metadata UniFFI reads.
set -euo pipefail
cd "$(dirname "$0")"
cargo build
cargo run --bin uniffi-bindgen -- generate --library target/debug/libfileexplorer_core.so --language kotlin --out-dir ../app/src/main/java
