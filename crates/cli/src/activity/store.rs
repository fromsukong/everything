//! Private on-disk state: one lock, one cursor and one upload queue.
//!
//! Directories are 0700 and files 0600 because the queue holds browsing history.

use crate::activity::state::LaptopCursor;
use everything_client::ActivityEvent;
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, HashSet};
use std::fs::{self, File, OpenOptions};
use std::io::{self, Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};

const CURSOR: &str = "cursor.json";
const QUEUE: &str = "queue.jsonl";
const REJECTED: &str = "rejected.jsonl";

#[derive(Debug, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub(crate) struct Cursor {
    pub(crate) device_id: String,
    pub(crate) laptop: Option<LaptopCursor>,
    /// Keyed by browser and database path.
    pub(crate) profiles: BTreeMap<String, ProfileCursor>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub(crate) struct ProfileCursor {
    /// Oldest visit ever wanted from this profile.
    pub(crate) floor_us: i64,
    pub(crate) last_id: i64,
    pub(crate) last_us: i64,
    pub(crate) stamp: String,
}

fn private_options() -> OpenOptions {
    let mut options = OpenOptions::new();
    options.write(true).create(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        options.mode(0o600);
    }
    options
}

fn create_private_dir(path: &Path) -> io::Result<()> {
    let mut builder = fs::DirBuilder::new();
    builder.recursive(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::DirBuilderExt;
        builder.mode(0o700);
    }
    builder.create(path)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        fs::set_permissions(path, fs::Permissions::from_mode(0o700))?;
    }
    Ok(())
}

fn lines(events: &[ActivityEvent]) -> io::Result<Vec<u8>> {
    let mut out = Vec::new();
    for event in events {
        serde_json::to_writer(&mut out, event)?;
        out.push(b'\n');
    }
    Ok(out)
}

/// Appends durably, first closing a line an earlier crash may have left open.
fn append(path: &Path, events: &[ActivityEvent]) -> io::Result<()> {
    if events.is_empty() {
        return Ok(());
    }
    let mut file = private_options().read(true).truncate(false).open(path)?;
    let mut bytes = lines(events)?;
    if file.seek(SeekFrom::End(0))? > 0 {
        file.seek(SeekFrom::End(-1))?;
        let mut last = [0_u8];
        file.read_exact(&mut last)?;
        if last != *b"\n" {
            bytes.insert(0, b'\n');
        }
    }
    file.write_all(&bytes)?;
    file.sync_all()
}

fn replace(path: &Path, bytes: &[u8]) -> io::Result<()> {
    let tmp = path.with_extension("tmp");
    let mut file = private_options().truncate(true).open(&tmp)?;
    file.write_all(bytes)?;
    file.sync_all()?;
    fs::rename(&tmp, path)
}

/// Holds the state directory lock for as long as it lives.
#[derive(Debug)]
pub(crate) struct Store {
    dir: PathBuf,
    _lock: File,
}

impl Store {
    /// Waits for any other collector, then takes over the state directory.
    pub(crate) fn open(dir: &Path) -> io::Result<Self> {
        create_private_dir(dir)?;
        let lock = private_options().truncate(false).open(dir.join("lock"))?;
        lock.lock()?;
        Ok(Self {
            dir: dir.to_path_buf(),
            _lock: lock,
        })
    }

    pub(crate) fn load_cursor(&self) -> io::Result<Cursor> {
        match fs::read(self.dir.join(CURSOR)) {
            Ok(bytes) => Ok(serde_json::from_slice(&bytes)?),
            Err(err) if err.kind() == io::ErrorKind::NotFound => Ok(Cursor::default()),
            Err(err) => Err(err),
        }
    }

    pub(crate) fn save_cursor(&self, cursor: &Cursor) -> io::Result<()> {
        replace(&self.dir.join(CURSOR), &serde_json::to_vec(cursor)?)
    }

    pub(crate) fn enqueue(&self, events: &[ActivityEvent]) -> io::Result<()> {
        append(&self.dir.join(QUEUE), events)
    }

    /// Queued events oldest first, without repeats or lines torn by a crash.
    pub(crate) fn queued(&self) -> io::Result<Vec<ActivityEvent>> {
        let text = match fs::read(self.dir.join(QUEUE)) {
            Ok(bytes) => String::from_utf8_lossy(&bytes).into_owned(),
            Err(err) if err.kind() == io::ErrorKind::NotFound => return Ok(Vec::new()),
            Err(err) => return Err(err),
        };
        let mut seen = HashSet::new();
        Ok(text
            .lines()
            .filter_map(|line| serde_json::from_str::<ActivityEvent>(line).ok())
            .filter(|event| seen.insert(event.id.clone()))
            .collect())
    }

    pub(crate) fn replace_queue(&self, events: &[ActivityEvent]) -> io::Result<()> {
        replace(&self.dir.join(QUEUE), &lines(events)?)
    }

    /// Keeps events the server refused, so nothing is lost.
    pub(crate) fn keep_rejected(&self, events: &[ActivityEvent]) -> io::Result<()> {
        append(&self.dir.join(REJECTED), events)
    }

    /// An empty private directory for database copies, removed when dropped.
    pub(crate) fn scratch(&self) -> io::Result<Scratch> {
        let path = self.dir.join("scratch");
        match fs::remove_dir_all(&path) {
            Err(err) if err.kind() != io::ErrorKind::NotFound => return Err(err),
            _ => {}
        }
        create_private_dir(&path)?;
        Ok(Scratch(path))
    }
}

#[derive(Debug)]
pub(crate) struct Scratch(PathBuf);

impl Scratch {
    pub(crate) fn path(&self) -> &Path {
        &self.0
    }
}

impl Drop for Scratch {
    fn drop(&mut self) {
        // A leftover is cleared by the next pass, so a failure here is not fatal.
        let _ = fs::remove_dir_all(&self.0);
    }
}
