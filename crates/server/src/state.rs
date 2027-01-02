use crate::error::AppError;
use crate::features::money::prices::PriceBook;
use rusqlite::Connection;
use std::sync::{Arc, Mutex};

const DEFAULT_ORIGINS: &[&str] = &["tauri://localhost", "http://tauri.localhost"];

#[derive(Clone, Debug)]
pub struct AppState {
    writer: Arc<Mutex<Connection>>,
    reader: Arc<Mutex<Connection>>,
    pub allowed_origins: Vec<String>,
    pub para_drive_root_id: Option<String>,
    /// Offline until `with_price_book` installs a source, so tests never reach the network.
    pub prices: PriceBook,
}

impl AppState {
    /// Shares a single connection between reader and writer (used for in-memory test DBs).
    pub fn new(conn: Connection) -> Self {
        let shared = Arc::new(Mutex::new(conn));
        Self {
            writer: shared.clone(),
            reader: shared,
            allowed_origins: Self::default_allowed_origins(),
            para_drive_root_id: None,
            prices: PriceBook::offline(),
        }
    }

    pub fn with_pool(
        writer: Connection,
        reader: Connection,
        allowed_origins: Vec<String>,
        para_drive_root_id: Option<String>,
    ) -> Self {
        Self {
            writer: Arc::new(Mutex::new(writer)),
            reader: Arc::new(Mutex::new(reader)),
            allowed_origins,
            para_drive_root_id,
            prices: PriceBook::offline(),
        }
    }

    pub fn default_allowed_origins() -> Vec<String> {
        DEFAULT_ORIGINS.iter().map(|s| (*s).to_string()).collect()
    }

    pub fn parse_allowed_origins(raw: Option<&str>) -> Vec<String> {
        match raw {
            Some(value) => value
                .split(',')
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToOwned::to_owned)
                .collect(),
            None => Self::default_allowed_origins(),
        }
    }

    pub fn with_allowed_origins(mut self, origins: Vec<String>) -> Self {
        self.allowed_origins = origins;
        self
    }

    pub fn with_para_drive_root_id(mut self, root_id: Option<String>) -> Self {
        self.para_drive_root_id = root_id;
        self
    }

    pub fn with_price_book(mut self, prices: PriceBook) -> Self {
        self.prices = prices;
        self
    }

    pub async fn read<T, F>(&self, f: F) -> Result<T, AppError>
    where
        T: Send + 'static,
        F: FnOnce(&Connection) -> Result<T, AppError> + Send + 'static,
    {
        let reader = self.reader.clone();
        tokio::task::spawn_blocking(move || {
            let conn = reader
                .lock()
                .map_err(|_| AppError::Internal("reader db lock poisoned".to_string()))?;
            f(&conn)
        })
        .await
        .map_err(|err| AppError::Internal(format!("blocking read task failed: {err}")))?
    }

    pub async fn write<T, F>(&self, f: F) -> Result<T, AppError>
    where
        T: Send + 'static,
        F: FnOnce(&mut Connection) -> Result<T, AppError> + Send + 'static,
    {
        let writer = self.writer.clone();
        tokio::task::spawn_blocking(move || {
            let mut conn = writer
                .lock()
                .map_err(|_| AppError::Internal("writer db lock poisoned".to_string()))?;
            f(&mut conn)
        })
        .await
        .map_err(|err| AppError::Internal(format!("blocking write task failed: {err}")))?
    }

    pub fn checkpoint_wal(&self) -> Result<(), AppError> {
        let conn = self
            .writer
            .lock()
            .map_err(|_| AppError::Internal("writer db lock poisoned".to_string()))?;
        crate::db::checkpoint_wal(&conn)?;
        Ok(())
    }
}
