//! Pilot "engine" for the Android File Explorer: the two heaviest background jobs
//! (storage scan and duplicate detection) written for multi-core, low-allocation I/O.
//! Kotlin stays in charge of UI, permissions and all file *changes*; this crate only reads.

use rayon::prelude::*;
use std::collections::HashMap;
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, OnceLock};

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
#[uniffi(flat_error)]
pub enum CoreError {
    #[error("cancelled")]
    Cancelled,
    #[error("io error: {0}")]
    Io(String),
}

/// Lets Kotlin stop a running scan when its coroutine is cancelled.
#[derive(uniffi::Object)]
pub struct CancelToken {
    flag: AtomicBool,
}

#[uniffi::export]
impl CancelToken {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self { flag: AtomicBool::new(false) })
    }
    pub fn cancel(&self) {
        self.flag.store(true, Ordering::Relaxed);
    }
}

impl CancelToken {
    fn is_cancelled(&self) -> bool {
        self.flag.load(Ordering::Relaxed)
    }
}

/// At most 4 workers: plenty for flash storage and kinder to battery / thermals than "all cores".
fn pool() -> &'static rayon::ThreadPool {
    static POOL: OnceLock<rayon::ThreadPool> = OnceLock::new();
    POOL.get_or_init(|| {
        let n = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(2).clamp(1, 4);
        rayon::ThreadPoolBuilder::new().num_threads(n).thread_name(|i| format!("fx-core-{i}")).build().expect("thread pool")
    })
}

const TRASH_DIR: &str = ".FileExplorerTrash";

// Category indexes must stay in the same order as the Kotlin `FileCategory` enum.
const IMAGES: usize = 0;
const VIDEOS: usize = 1;
const AUDIO: usize = 2;
const DOCUMENTS: usize = 3;
const APKS: usize = 4;
const ARCHIVES: usize = 5;
const OTHER: usize = 6;

/// Mirrors `FileCategory.fromExtension` in Kotlin (same extension sets, same "extension = text after the last dot").
fn category_of(file_name: &str) -> usize {
    let ext = match file_name.rsplit_once('.') {
        Some((_, e)) => e.to_ascii_lowercase(),
        None => String::new(),
    };
    match ext.as_str() {
        "jpg" | "jpeg" | "png" | "gif" | "webp" | "heic" | "heif" | "bmp" | "svg" => IMAGES,
        "mp4" | "mkv" | "webm" | "avi" | "mov" | "3gp" | "m4v" => VIDEOS,
        "mp3" | "m4a" | "aac" | "wav" | "flac" | "ogg" | "opus" => AUDIO,
        "pdf" | "doc" | "docx" | "xls" | "xlsx" | "ppt" | "pptx" | "txt" | "md" | "rtf" | "odt" | "csv" | "json" | "xml" | "log" => DOCUMENTS,
        "apk" | "apks" | "xapk" => APKS,
        "zip" | "rar" | "7z" | "tar" | "gz" | "tgz" | "bz2" | "xz" => ARCHIVES,
        _ => OTHER,
    }
}

// ----------------------------------------------------------------------------------------------
// Storage scan
// ----------------------------------------------------------------------------------------------

#[derive(Debug, Clone, uniffi::Record)]
pub struct ScanTotals {
    pub images: u64,
    pub videos: u64,
    pub audio: u64,
    pub documents: u64,
    pub apks: u64,
    pub archives: u64,
    pub other: u64,
    /// Bytes in files >= `large_threshold` (overlaps the categories above, like the Kotlin breakdown).
    pub large_files: u64,
    /// Bytes below `track_prefix` (used for the Downloads figure), 0 when no prefix was given.
    pub tracked_bytes: u64,
    pub file_count: u64,
}

struct ScanCtx<'a> {
    cats: [AtomicU64; 7],
    large: AtomicU64,
    tracked: AtomicU64,
    files: AtomicU64,
    large_threshold: u64,
    track_prefix: Option<PathBuf>,
    token: &'a CancelToken,
}

fn scan_dir(dir: &Path, ctx: &ScanCtx) {
    if ctx.token.is_cancelled() {
        return;
    }
    let Ok(rd) = fs::read_dir(dir) else { return }; // unreadable folders are skipped, like Kotlin's `canRead()` filter
    let mut subdirs: Vec<PathBuf> = Vec::new();
    for entry in rd.flatten() {
        // Check inside wide directories too; a single folder may contain hundreds of
        // thousands of entries, so checking only at recursion boundaries delays cancel.
        if ctx.token.is_cancelled() {
            return;
        }
        let Ok(ft) = entry.file_type() else { continue };
        if ft.is_dir() {
            subdirs.push(entry.path());
        } else if ft.is_file() {
            let Ok(md) = entry.metadata() else { continue };
            let len = md.len();
            let name = entry.file_name();
            let cat = category_of(&name.to_string_lossy());
            ctx.cats[cat].fetch_add(len, Ordering::Relaxed);
            ctx.files.fetch_add(1, Ordering::Relaxed);
            if len >= ctx.large_threshold {
                ctx.large.fetch_add(len, Ordering::Relaxed);
            }
            if let Some(prefix) = &ctx.track_prefix {
                if entry.path().starts_with(prefix) {
                    ctx.tracked.fetch_add(len, Ordering::Relaxed);
                }
            }
        }
        // symlinks and special files are ignored on purpose (no loops, no double counting)
    }
    subdirs.par_iter().for_each(|d| scan_dir(d, ctx));
}

#[uniffi::export]
pub fn scan_totals(root: String, large_threshold: u64, track_prefix: String, token: Arc<CancelToken>) -> Result<ScanTotals, CoreError> {
    let root_path = PathBuf::from(&root);
    if !root_path.is_dir() {
        return Err(CoreError::Io(format!("{root} is not a folder")));
    }
    let ctx = ScanCtx {
        cats: Default::default(),
        large: AtomicU64::new(0),
        tracked: AtomicU64::new(0),
        files: AtomicU64::new(0),
        large_threshold,
        track_prefix: if track_prefix.is_empty() { None } else { Some(PathBuf::from(track_prefix)) },
        token: &token,
    };
    pool().install(|| scan_dir(&root_path, &ctx));
    if token.is_cancelled() {
        return Err(CoreError::Cancelled);
    }
    let c = |i: usize| ctx.cats[i].load(Ordering::Relaxed);
    Ok(ScanTotals {
        images: c(IMAGES),
        videos: c(VIDEOS),
        audio: c(AUDIO),
        documents: c(DOCUMENTS),
        apks: c(APKS),
        archives: c(ARCHIVES),
        other: c(OTHER),
        large_files: ctx.large.load(Ordering::Relaxed),
        tracked_bytes: ctx.tracked.load(Ordering::Relaxed),
        file_count: ctx.files.load(Ordering::Relaxed),
    })
}

// ----------------------------------------------------------------------------------------------
// Duplicates: size -> head/tail fingerprint -> full BLAKE3
// ----------------------------------------------------------------------------------------------

#[derive(Debug, Clone, uniffi::Record)]
pub struct DuplicateGroup {
    pub size_bytes: u64,
    pub paths: Vec<String>,
}

fn collect_files(root: &Path, token: &CancelToken) -> Vec<(PathBuf, u64)> {
    // Use one iterative traversal instead of recursively returning Vec<Vec<_>>.
    // The old approach temporarily duplicated path/size vectors at every directory
    // level, which could create a large peak-RAM spike on deeply nested storage.
    let mut files = Vec::new();
    let mut pending = vec![root.to_path_buf()];

    while let Some(dir) = pending.pop() {
        if token.is_cancelled() {
            break;
        }
        let Ok(rd) = fs::read_dir(&dir) else { continue };
        for entry in rd.flatten() {
            if token.is_cancelled() {
                break;
            }
            let Ok(ft) = entry.file_type() else { continue };
            if ft.is_dir() {
                if entry.file_name() != TRASH_DIR {
                    pending.push(entry.path());
                }
            } else if ft.is_file() {
                if let Ok(md) = entry.metadata() {
                    files.push((entry.path(), md.len()));
                }
            }
        }
    }
    files
}

fn fingerprint(path: &Path, size: u64) -> std::io::Result<blake3::Hash> {
    use std::io::{Seek, SeekFrom};
    let mut f = fs::File::open(path)?;
    let mut h = blake3::Hasher::new();
    let mut buf = [0u8; 4096];
    let n = f.read(&mut buf)?;
    h.update(&buf[..n]);
    if size > 8192 {
        f.seek(SeekFrom::Start(size - 4096))?;
        let n = f.read(&mut buf)?;
        h.update(&buf[..n]);
    }
    Ok(h.finalize())
}

fn full_hash(path: &Path, token: &CancelToken) -> Result<blake3::Hash, CoreError> {
    let mut f = fs::File::open(path).map_err(|e| CoreError::Io(e.to_string()))?;
    let mut h = blake3::Hasher::new();
    let mut buf = vec![0u8; 1 << 20];
    loop {
        if token.is_cancelled() {
            return Err(CoreError::Cancelled);
        }
        let n = f.read(&mut buf).map_err(|e| CoreError::Io(e.to_string()))?;
        if n == 0 {
            break;
        }
        h.update(&buf[..n]);
    }
    Ok(h.finalize())
}

#[uniffi::export]
pub fn find_duplicates(root: String, token: Arc<CancelToken>) -> Result<Vec<DuplicateGroup>, CoreError> {
    let root_path = PathBuf::from(&root);
    if !root_path.is_dir() {
        return Err(CoreError::Io(format!("{root} is not a folder")));
    }
    let groups: Result<Vec<Vec<DuplicateGroup>>, CoreError> = pool().install(|| {
        let files = collect_files(&root_path, &token);
        if token.is_cancelled() {
            return Err(CoreError::Cancelled);
        }
        let mut by_size: HashMap<u64, Vec<PathBuf>> = HashMap::new();
        for (p, s) in files {
            if s > 0 {
                by_size.entry(s).or_default().push(p);
            }
        }
        let candidates: Vec<(u64, Vec<PathBuf>)> = by_size.into_iter().filter(|(_, v)| v.len() > 1).collect();

        candidates
            .into_par_iter()
            .map(|(size, paths)| -> Result<Vec<DuplicateGroup>, CoreError> {
                if token.is_cancelled() {
                    return Err(CoreError::Cancelled);
                }
                // Cheap head + tail fingerprints are I/O-bound; parallelize them on the
                // same capped Rayon pool, while keeping cancellation responsive.
                let fingerprinted: Vec<(blake3::Hash, PathBuf)> = paths
                    .into_par_iter()
                    .map(|p| -> Result<Option<(blake3::Hash, PathBuf)>, CoreError> {
                        if token.is_cancelled() {
                            return Err(CoreError::Cancelled);
                        }
                        match fingerprint(&p, size) {
                            Ok(fp) => Ok(Some((fp, p))),
                            Err(_) => Ok(None), // unreadable file: skip this candidate
                        }
                    })
                    .collect::<Result<Vec<_>, _>>()?
                    .into_iter()
                    .flatten()
                    .collect();
                let mut by_fp: HashMap<blake3::Hash, Vec<PathBuf>> = HashMap::new();
                for (fp, path) in fingerprinted {
                    by_fp.entry(fp).or_default().push(path);
                }
                let mut out = Vec::new();
                for (_, same_fp) in by_fp.into_iter().filter(|(_, v)| v.len() > 1) {
                    let hashed: Vec<(blake3::Hash, PathBuf)> = same_fp
                        .into_par_iter()
                        .filter_map(|p| match full_hash(&p, &token) {
                            Ok(h) => Some(Ok((h, p))),
                            Err(CoreError::Cancelled) => Some(Err(CoreError::Cancelled)),
                            Err(_) => None, // unreadable file: just not a candidate
                        })
                        .collect::<Result<Vec<_>, _>>()?;
                    let mut by_hash: HashMap<blake3::Hash, Vec<PathBuf>> = HashMap::new();
                    for (h, p) in hashed {
                        by_hash.entry(h).or_default().push(p);
                    }
                    for (_, g) in by_hash.into_iter().filter(|(_, v)| v.len() > 1) {
                        let mut paths: Vec<String> = g.iter().map(|p| p.to_string_lossy().into_owned()).collect();
                        paths.sort();
                        out.push(DuplicateGroup { size_bytes: size, paths });
                    }
                }
                Ok(out)
            })
            .collect()
    });
    let mut all: Vec<DuplicateGroup> = groups?.into_iter().flatten().collect();
    // most reclaimable space first
    all.sort_by(|a, b| {
        let ra = a.size_bytes.saturating_mul(a.paths.len() as u64 - 1);
        let rb = b.size_bytes.saturating_mul(b.paths.len() as u64 - 1);
        rb.cmp(&ra).then_with(|| a.paths[0].cmp(&b.paths[0]))
    });
    Ok(all)
}

/// Lets the app show which engine produced a result and detect a mismatched native library.
#[uniffi::export]
pub fn engine_version() -> String {
    format!("fileexplorer_core {}", env!("CARGO_PKG_VERSION"))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn write(dir: &Path, name: &str, bytes: &[u8]) -> PathBuf {
        let p = dir.join(name);
        fs::create_dir_all(p.parent().unwrap()).unwrap();
        fs::File::create(&p).unwrap().write_all(bytes).unwrap();
        p
    }

    #[test]
    fn categories_match_kotlin_rules() {
        assert_eq!(category_of("a.JPG"), IMAGES);
        assert_eq!(category_of("clip.mkv"), VIDEOS);
        assert_eq!(category_of("song.flac"), AUDIO);
        assert_eq!(category_of("report.docx"), DOCUMENTS);
        assert_eq!(category_of("app.apk"), APKS);
        assert_eq!(category_of("backup.tar.gz"), ARCHIVES);   // last extension wins
        assert_eq!(category_of("noext"), OTHER);
        assert_eq!(category_of(".hidden"), OTHER);            // Kotlin: extension "hidden" -> OTHER
        assert_eq!(category_of(".png"), IMAGES);              // Kotlin: extension "png" -> IMAGES
    }

    #[test]
    fn totals_add_up() {
        let d = tempfile::tempdir().unwrap();
        write(d.path(), "a.jpg", &[0; 100]);
        write(d.path(), "sub/b.mp3", &[0; 50]);
        write(d.path(), "sub/deep/c.txt", &[0; 25]);
        write(d.path(), "Download/big.bin", &[0; 1000]);
        let t = scan_totals(d.path().to_string_lossy().into(), 500, d.path().join("Download").to_string_lossy().into(), CancelToken::new()).unwrap();
        assert_eq!((t.images, t.audio, t.documents, t.other), (100, 50, 25, 1000));
        assert_eq!(t.large_files, 1000);
        assert_eq!(t.tracked_bytes, 1000);
        assert_eq!(t.file_count, 4);
    }

    #[test]
    fn finds_real_duplicates_only() {
        let d = tempfile::tempdir().unwrap();
        let big: Vec<u8> = (0..20_000u32).map(|i| (i % 251) as u8).collect();
        let mut almost = big.clone();
        almost[10_000] ^= 0xFF; // same size, same head and tail, different middle
        write(d.path(), "one.bin", &big);
        write(d.path(), "x/two.bin", &big);
        write(d.path(), "almost.bin", &almost);
        write(d.path(), "tiny1.txt", b"same");
        write(d.path(), "tiny2.txt", b"same");
        write(d.path(), "empty1", b"");
        write(d.path(), "empty2", b"");
        write(d.path(), ".FileExplorerTrash/ghost.bin", &big); // trash is never reported
        let g = find_duplicates(d.path().to_string_lossy().into(), CancelToken::new()).unwrap();
        assert_eq!(g.len(), 2, "{g:?}");
        assert_eq!(g[0].size_bytes, 20_000);
        assert_eq!(g[0].paths.len(), 2);
        assert!(g[0].paths.iter().all(|p| !p.contains("almost") && !p.contains("ghost")));
        assert_eq!(g[1].size_bytes, 4);
    }

    #[test]
    fn cancellation_is_reported() {
        let d = tempfile::tempdir().unwrap();
        write(d.path(), "a.bin", &[1; 10]);
        write(d.path(), "b.bin", &[1; 10]);
        let t = CancelToken::new();
        t.cancel();
        assert!(matches!(scan_totals(d.path().to_string_lossy().into(), 1, String::new(), t.clone()), Err(CoreError::Cancelled)));
        assert!(matches!(find_duplicates(d.path().to_string_lossy().into(), t), Err(CoreError::Cancelled)));
    }

    #[test]
    fn missing_folder_is_an_error_not_a_panic() {
        assert!(matches!(scan_totals("/definitely/not/here".into(), 1, String::new(), CancelToken::new()), Err(CoreError::Io(_))));
    }
}
