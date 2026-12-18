//! Desktop sanity check:  cargo run --release --example bench -- /some/folder
use fileexplorer_core::{find_duplicates, scan_totals, CancelToken};
use std::time::Instant;

fn main() {
    let root = std::env::args().nth(1).expect("usage: bench <folder>");
    let t = Instant::now();
    let r = scan_totals(root.clone(), 100 * 1024 * 1024, String::new(), CancelToken::new()).expect("scan");
    println!("scan:       {} files, {:.2} GB, {} ms", r.file_count, (r.images + r.videos + r.audio + r.documents + r.apks + r.archives + r.other) as f64 / 1e9, t.elapsed().as_millis());
    let t = Instant::now();
    let d = find_duplicates(root, CancelToken::new()).expect("duplicates");
    println!("duplicates: {} groups, {} ms", d.len(), t.elapsed().as_millis());
}
