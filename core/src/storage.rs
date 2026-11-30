//! SQLite 持久化层
//!
//! 播放记录、收藏、源配置、设置、下载任务统一存一个库。
//! 将来做云同步只需在这里加同步模块，UI 完全不用改。

use std::path::Path;
use std::sync::Mutex;

use anyhow::Result;
use rusqlite::{params, Connection, OptionalExtension};

use crate::model::{ApiSite, DownloadStatus, DownloadTaskInfo, Favorite, PlayRecord};

pub struct Storage {
    conn: Mutex<Connection>,
}

impl Storage {
    /// 打开（或创建）数据库并完成建表
    pub fn open(path: &Path) -> Result<Self> {
        let conn = Connection::open(path)?;
        conn.execute_batch("PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON;")?;
        let storage = Self {
            conn: Mutex::new(conn),
        };
        storage.create_tables()?;
        Ok(storage)
    }

    /// 内存数据库，用于测试
    #[cfg(test)]
    pub fn in_memory() -> Result<Self> {
        let conn = Connection::open_in_memory()?;
        let storage = Self {
            conn: Mutex::new(conn),
        };
        storage.create_tables()?;
        Ok(storage)
    }

    fn create_tables(&self) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute_batch(
            r#"
            CREATE TABLE IF NOT EXISTS play_records (
                media_id      TEXT NOT NULL,
                source_key    TEXT NOT NULL,
                title         TEXT NOT NULL,
                poster        TEXT,
                episode_label TEXT NOT NULL DEFAULT '',
                position_ms   INTEGER NOT NULL DEFAULT 0,
                duration_ms   INTEGER NOT NULL DEFAULT 0,
                updated_at    INTEGER NOT NULL,
                PRIMARY KEY (media_id, source_key)
            );
            CREATE INDEX IF NOT EXISTS idx_play_records_updated
                ON play_records(updated_at DESC);

            CREATE TABLE IF NOT EXISTS favorites (
                media_id   TEXT NOT NULL,
                source_key TEXT NOT NULL,
                title      TEXT NOT NULL,
                poster     TEXT,
                created_at INTEGER NOT NULL,
                PRIMARY KEY (media_id, source_key)
            );

            CREATE TABLE IF NOT EXISTS sources (
                source_key TEXT PRIMARY KEY,
                name       TEXT NOT NULL,
                api        TEXT NOT NULL,
                detail     TEXT,
                enabled    INTEGER NOT NULL DEFAULT 1,
                priority   INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS settings (
                setting_key TEXT PRIMARY KEY,
                value       TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS download_tasks (
                id              TEXT PRIMARY KEY,
                title           TEXT NOT NULL,
                episode_label   TEXT NOT NULL,
                url             TEXT NOT NULL,
                status          TEXT NOT NULL,
                progress        REAL NOT NULL DEFAULT 0,
                downloaded_bytes INTEGER NOT NULL DEFAULT 0,
                total_bytes     INTEGER NOT NULL DEFAULT 0,
                local_path      TEXT,
                error           TEXT,
                created_at      INTEGER NOT NULL
            );

            -- 通用响应缓存：分类列表、发现页、豆瓣榜单都走这张表。
            -- 目的很直接：同一份数据不重复打源站和豆瓣，避免被限流。
            CREATE TABLE IF NOT EXISTS response_cache (
                cache_key  TEXT PRIMARY KEY,
                payload    TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            );
            "#,
        )?;
        Ok(())
    }

    // ---------- 播放记录 ----------

    pub fn save_play_record(&self, r: &PlayRecord) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            r#"INSERT INTO play_records
               (media_id, source_key, title, poster, episode_label, position_ms, duration_ms, updated_at)
               VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
               ON CONFLICT(media_id, source_key) DO UPDATE SET
                 title=excluded.title, poster=excluded.poster,
                 episode_label=excluded.episode_label,
                 position_ms=excluded.position_ms, duration_ms=excluded.duration_ms,
                 updated_at=excluded.updated_at"#,
            params![
                r.media_id, r.source_key, r.title, r.poster, r.episode_label,
                r.position_ms as i64, r.duration_ms as i64, r.updated_at,
            ],
        )?;
        Ok(())
    }

    pub fn get_play_record(&self, media_id: &str, source_key: &str) -> Result<Option<PlayRecord>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT media_id, source_key, title, poster, episode_label,
                    position_ms, duration_ms, updated_at
             FROM play_records WHERE media_id=?1 AND source_key=?2",
        )?;
        let row = stmt
            .query_row(params![media_id, source_key], |row| {
                Ok(PlayRecord {
                    media_id: row.get(0)?,
                    source_key: row.get(1)?,
                    title: row.get(2)?,
                    poster: row.get(3)?,
                    episode_label: row.get(4)?,
                    position_ms: row.get::<_, i64>(5)? as u64,
                    duration_ms: row.get::<_, i64>(6)? as u64,
                    updated_at: row.get(7)?,
                })
            })
            .optional()?;
        Ok(row)
    }

    /// 按更新时间倒序的播放记录
    pub fn list_play_records(&self, limit: u32) -> Result<Vec<PlayRecord>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT media_id, source_key, title, poster, episode_label,
                    position_ms, duration_ms, updated_at
             FROM play_records ORDER BY updated_at DESC LIMIT ?1",
        )?;
        let rows = stmt
            .query_map(params![limit as i64], |row| {
                Ok(PlayRecord {
                    media_id: row.get(0)?,
                    source_key: row.get(1)?,
                    title: row.get(2)?,
                    poster: row.get(3)?,
                    episode_label: row.get(4)?,
                    position_ms: row.get::<_, i64>(5)? as u64,
                    duration_ms: row.get::<_, i64>(6)? as u64,
                    updated_at: row.get(7)?,
                })
            })?
            .collect::<std::result::Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    pub fn delete_play_record(&self, media_id: &str, source_key: &str) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "DELETE FROM play_records WHERE media_id=?1 AND source_key=?2",
            params![media_id, source_key],
        )?;
        Ok(())
    }

    // ---------- 收藏 ----------

    pub fn add_favorite(&self, f: &Favorite) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "INSERT OR IGNORE INTO favorites
             (media_id, source_key, title, poster, created_at) VALUES (?1,?2,?3,?4,?5)",
            params![f.media_id, f.source_key, f.title, f.poster, f.created_at],
        )?;
        Ok(())
    }

    pub fn remove_favorite(&self, media_id: &str, source_key: &str) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "DELETE FROM favorites WHERE media_id=?1 AND source_key=?2",
            params![media_id, source_key],
        )?;
        Ok(())
    }

    pub fn is_favorite(&self, media_id: &str, source_key: &str) -> Result<bool> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT 1 FROM favorites WHERE media_id=?1 AND source_key=?2",
        )?;
        Ok(stmt.exists(params![media_id, source_key])?)
    }

    pub fn list_favorites(&self) -> Result<Vec<Favorite>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT media_id, source_key, title, poster, created_at
             FROM favorites ORDER BY created_at DESC",
        )?;
        let rows = stmt
            .query_map([], |row| {
                Ok(Favorite {
                    media_id: row.get(0)?,
                    source_key: row.get(1)?,
                    title: row.get(2)?,
                    poster: row.get(3)?,
                    created_at: row.get(4)?,
                })
            })?
            .collect::<std::result::Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    // ---------- 源配置 ----------

    pub fn save_sources(&self, sites: &[ApiSite]) -> Result<()> {
        let mut conn = self.conn.lock().unwrap();
        let tx = conn.transaction()?;
        tx.execute("DELETE FROM sources", [])?;
        {
            let mut stmt = tx.prepare(
                "INSERT INTO sources (source_key, name, api, detail, enabled, priority)
                 VALUES (?1,?2,?3,?4,?5,?6)",
            )?;
            for s in sites {
                stmt.execute(params![
                    s.key, s.name, s.api, s.detail, s.enabled as i32, s.priority,
                ])?;
            }
        }
        tx.commit()?;
        Ok(())
    }

    pub fn load_sources(&self) -> Result<Vec<ApiSite>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT source_key, name, api, detail, enabled, priority FROM sources",
        )?;
        let rows = stmt
            .query_map([], |row| {
                Ok(ApiSite {
                    key: row.get(0)?,
                    name: row.get(1)?,
                    api: row.get(2)?,
                    detail: row.get(3)?,
                    enabled: row.get::<_, i32>(4)? != 0,
                    priority: row.get(5)?,
                })
            })?
            .collect::<std::result::Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    // ---------- 设置 ----------

    pub fn set_setting(&self, key: &str, value: &str) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "INSERT INTO settings (setting_key, value) VALUES (?1,?2)
             ON CONFLICT(setting_key) DO UPDATE SET value=excluded.value",
            params![key, value],
        )?;
        Ok(())
    }

    pub fn get_setting(&self, key: &str) -> Result<Option<String>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare("SELECT value FROM settings WHERE setting_key=?1")?;
        Ok(stmt
            .query_row(params![key], |row| row.get(0))
            .optional()?)
    }

    // ---------- 下载任务 ----------

    pub fn save_download_task(&self, t: &DownloadTaskInfo) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            r#"INSERT INTO download_tasks
               (id, title, episode_label, url, status, progress, downloaded_bytes,
                total_bytes, local_path, error, created_at)
               VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11)
               ON CONFLICT(id) DO UPDATE SET
                 status=excluded.status, progress=excluded.progress,
                 downloaded_bytes=excluded.downloaded_bytes, total_bytes=excluded.total_bytes,
                 local_path=excluded.local_path, error=excluded.error"#,
            params![
                t.id, t.title, t.episode_label, t.url, t.status.as_str(),
                t.progress, t.downloaded_bytes as i64, t.total_bytes as i64,
                t.local_path, t.error, chrono::Utc::now().timestamp(),
            ],
        )?;
        Ok(())
    }

    pub fn list_download_tasks(&self) -> Result<Vec<DownloadTaskInfo>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT id, title, episode_label, url, status, progress, downloaded_bytes,
                    total_bytes, local_path, error
             FROM download_tasks ORDER BY rowid DESC",
        )?;
        let rows = stmt
            .query_map([], |row| {
                let status: String = row.get(4)?;
                Ok(DownloadTaskInfo {
                    id: row.get(0)?,
                    title: row.get(1)?,
                    episode_label: row.get(2)?,
                    url: row.get(3)?,
                    status: DownloadStatus::from_str(&status),
                    progress: row.get(5)?,
                    downloaded_bytes: row.get::<_, i64>(6)? as u64,
                    total_bytes: row.get::<_, i64>(7)? as u64,
                    local_path: row.get(8)?,
                    error: row.get(9)?,
                })
            })?
            .collect::<std::result::Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    pub fn delete_download_task(&self, id: &str) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute("DELETE FROM download_tasks WHERE id=?1", params![id])?;
        Ok(())
    }

    // ---------- 响应缓存 ----------

    /// 读取缓存；超过 max_age_secs 视为过期返回 None。
    /// max_age_secs 传 0 表示忽略时间（用于离线兜底）。
    pub fn cache_get(&self, key: &str, max_age_secs: i64) -> Result<Option<String>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt =
            conn.prepare("SELECT payload, updated_at FROM response_cache WHERE cache_key=?1")?;
        let row: Option<(String, i64)> = stmt
            .query_row(params![key], |r| Ok((r.get(0)?, r.get(1)?)))
            .optional()?;
        Ok(row.and_then(|(payload, ts)| {
            let age = chrono::Utc::now().timestamp() - ts;
            if max_age_secs <= 0 || age <= max_age_secs {
                Some(payload)
            } else {
                None
            }
        }))
    }

    pub fn cache_put(&self, key: &str, payload: &str) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "INSERT INTO response_cache (cache_key, payload, updated_at) VALUES (?1,?2,?3)
             ON CONFLICT(cache_key) DO UPDATE SET payload=excluded.payload, updated_at=excluded.updated_at",
            params![key, payload, chrono::Utc::now().timestamp()],
        )?;
        Ok(())
    }

    pub fn cache_clear(&self) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute("DELETE FROM response_cache", [])?;
        Ok(())
    }

    /// 缓存条目数与总字节数，用于设置页展示
    pub fn cache_stat(&self) -> Result<(u32, u64)> {
        let conn = self.conn.lock().unwrap();
        let count: i64 =
            conn.query_row("SELECT COUNT(*) FROM response_cache", [], |r| r.get(0))?;
        let bytes: i64 = conn.query_row(
            "SELECT COALESCE(SUM(LENGTH(payload)), 0) FROM response_cache",
            [],
            |r| r.get(0),
        )?;
        Ok((count as u32, bytes as u64))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn 播放记录_存改查删() {
        let db = Storage::in_memory().unwrap();
        let mut r = PlayRecord {
            media_id: "m1".into(),
            source_key: "s1".into(),
            title: "测试剧".into(),
            poster: None,
            episode_label: "第1集".into(),
            position_ms: 1000,
            duration_ms: 100000,
            updated_at: 100,
        };
        db.save_play_record(&r).unwrap();
        let got = db.get_play_record("m1", "s1").unwrap().unwrap();
        assert_eq!(got.position_ms, 1000);

        r.position_ms = 5000;
        r.updated_at = 200;
        db.save_play_record(&r).unwrap();
        let got = db.get_play_record("m1", "s1").unwrap().unwrap();
        assert_eq!(got.position_ms, 5000); // 更新而非重复插入

        assert_eq!(db.list_play_records(10).unwrap().len(), 1);
        db.delete_play_record("m1", "s1").unwrap();
        assert!(db.get_play_record("m1", "s1").unwrap().is_none());
    }

    #[test]
    fn 源配置_批量保存加载() {
        let db = Storage::in_memory().unwrap();
        let sites = vec![
            ApiSite::new("a", "A源", "http://a"),
            ApiSite::new("b", "B源", "http://b"),
        ];
        db.save_sources(&sites).unwrap();
        let loaded = db.load_sources().unwrap();
        assert_eq!(loaded.len(), 2);
        assert_eq!(loaded[0].key, "a");
        assert!(loaded[0].enabled);
    }

    #[test]
    fn 收藏与设置() {
        let db = Storage::in_memory().unwrap();
        db.add_favorite(&Favorite {
            media_id: "m1".into(),
            source_key: "s1".into(),
            title: "收藏测试".into(),
            poster: None,
            created_at: 1,
        })
        .unwrap();
        assert!(db.is_favorite("m1", "s1").unwrap());
        assert_eq!(db.list_favorites().unwrap().len(), 1);
        db.remove_favorite("m1", "s1").unwrap();
        assert!(!db.is_favorite("m1", "s1").unwrap());

        db.set_setting("theme", "dark").unwrap();
        assert_eq!(db.get_setting("theme").unwrap().as_deref(), Some("dark"));
    }
}
