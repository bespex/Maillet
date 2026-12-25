//! Offline outbox: persists outgoing mails (and their attachments) locally when the network is
//! unavailable, so they leave automatically once the connection returns.

use std::io::Write;
use std::os::unix::fs::{DirBuilderExt, OpenOptionsExt};
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use anyhow::Result;
use serde::{Deserialize, Serialize};

use super::send::{Enclosure, Outgoing};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QueuedAttachment {
    pub name: String,
    pub mime: String,
    pub size: usize,
    pub file: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QueuedMail {
    pub id: String,
    pub account_id: String,
    pub account_label: String,
    pub to: Vec<String>,
    #[serde(default)]
    pub cc: Vec<String>,
    #[serde(default)]
    pub bcc: Vec<String>,
    pub subject: String,
    pub body: String,
    #[serde(default)]
    pub in_reply_to: Option<String>,
    #[serde(default)]
    pub references: Vec<String>,
    #[serde(default)]
    pub draft: Option<String>,
    #[serde(default)]
    pub expects: bool,
    #[serde(default)]
    pub done: Option<String>,
    #[serde(default)]
    pub attachments: Vec<QueuedAttachment>,
    pub created_at: i64,
    #[serde(default)]
    pub last_error: Option<String>,
    /// True after a permanent or uncertain failure: waits for the user to retry, edit or delete.
    #[serde(default)]
    pub stuck: bool,
}

impl QueuedMail {
    pub fn to_outgoing(&self, files: Vec<Enclosure>) -> Outgoing {
        Outgoing {
            to: self.to.clone(),
            cc: self.cc.clone(),
            bcc: self.bcc.clone(),
            subject: self.subject.clone(),
            body: self.body.clone(),
            in_reply_to: self.in_reply_to.clone(),
            references: self.references.clone(),
            draft: self.draft.clone(),
            expects: self.expects,
            attachments: vec![],
            files,
        }
    }
}

pub struct LocalOutbox {
    dir: Option<PathBuf>,
    lock: Mutex<()>,
}

impl LocalOutbox {
    pub fn in_dir(dir: Option<PathBuf>) -> Self {
        Self { dir, lock: Mutex::new(()) }
    }

    fn json_path(dir: &Path, id: &str) -> PathBuf {
        let safe: String = id.chars().map(|c| if c.is_ascii_alphanumeric() || c == '-' { c } else { '_' }).collect();
        dir.join(format!("{safe}.json"))
    }

    fn att_dir(dir: &Path, id: &str) -> PathBuf {
        let safe: String = id.chars().map(|c| if c.is_ascii_alphanumeric() || c == '-' { c } else { '_' }).collect();
        dir.join(safe)
    }

    fn write_item(dir: &Path, item: &QueuedMail) -> Result<()> {
        std::fs::DirBuilder::new().recursive(true).mode(0o700).create(dir)?;
        let target = Self::json_path(dir, &item.id);
        let tmp = target.with_extension("json.new");
        let _ = std::fs::remove_file(&tmp);
        let mut f = std::fs::OpenOptions::new().write(true).create_new(true).mode(0o600).open(&tmp)?;
        f.write_all(&serde_json::to_vec(item)?)?;
        f.sync_all()?;
        std::fs::rename(tmp, target)?;
        Ok(())
    }

    /// Saves a mail and its attachments into the local outbox.
    pub fn enqueue(&self, mut item: QueuedMail, files: &[Enclosure]) -> Result<QueuedMail> {
        let _g = self.lock.lock().unwrap_or_else(|e| e.into_inner());
        let Some(dir) = &self.dir else {
            anyhow::bail!("No local data directory available for the outbox");
        };
        std::fs::DirBuilder::new().recursive(true).mode(0o700).create(dir)?;
        item.attachments.clear();
        if !files.is_empty() {
            let adir = Self::att_dir(dir, &item.id);
            std::fs::DirBuilder::new().recursive(true).mode(0o700).create(&adir)?;
            for (i, enc) in files.iter().enumerate() {
                let fname = format!("att-{i}");
                let path = adir.join(&fname);
                let _ = std::fs::remove_file(&path);
                let mut f = std::fs::OpenOptions::new().write(true).create_new(true).mode(0o600).open(&path)?;
                f.write_all(&enc.data)?;
                f.sync_all()?;
                item.attachments.push(QueuedAttachment {
                    name: enc.name.clone(),
                    mime: enc.mime.clone(),
                    size: enc.data.len(),
                    file: fname,
                });
            }
        }
        Self::write_item(dir, &item)?;
        Ok(item)
    }

    /// Lists all queued mails, oldest first.
    pub fn list(&self) -> Vec<QueuedMail> {
        let _g = self.lock.lock().unwrap_or_else(|e| e.into_inner());
        let Some(dir) = &self.dir else { return vec![] };
        let Ok(entries) = std::fs::read_dir(dir) else { return vec![] };
        let mut out: Vec<QueuedMail> = entries
            .flatten()
            .filter(|e| e.path().extension().and_then(|s| s.to_str()) == Some("json"))
            .filter_map(|e| std::fs::read(e.path()).ok().and_then(|b| serde_json::from_slice(&b).ok()))
            .collect();
        out.sort_by_key(|m| m.created_at);
        out
    }

    pub fn get(&self, id: &str) -> Option<QueuedMail> {
        let _g = self.lock.lock().unwrap_or_else(|e| e.into_inner());
        let dir = self.dir.as_ref()?;
        let bytes = std::fs::read(Self::json_path(dir, id)).ok()?;
        serde_json::from_slice(&bytes).ok()
    }

    pub fn load_enclosures(&self, item: &QueuedMail) -> Result<Vec<Enclosure>> {
        let _g = self.lock.lock().unwrap_or_else(|e| e.into_inner());
        let Some(dir) = &self.dir else { return Ok(vec![]) };
        let adir = Self::att_dir(dir, &item.id);
        let mut out = Vec::with_capacity(item.attachments.len());
        for a in &item.attachments {
            let data = std::fs::read(adir.join(&a.file))?;
            out.push(Enclosure { name: a.name.clone(), mime: a.mime.clone(), data });
        }
        Ok(out)
    }

    pub fn mark_error(&self, id: &str, error: String, stuck: bool) {
        let _g = self.lock.lock().unwrap_or_else(|e| e.into_inner());
        let Some(dir) = &self.dir else { return };
        let path = Self::json_path(dir, id);
        let Ok(bytes) = std::fs::read(&path) else { return };
        let Ok(mut item) = serde_json::from_slice::<QueuedMail>(&bytes) else { return };
        item.last_error = Some(error);
        item.stuck = stuck;
        let _ = Self::write_item(dir, &item);
    }

    pub fn reset_stuck(&self, id: Option<&str>) {
        let _g = self.lock.lock().unwrap_or_else(|e| e.into_inner());
        let Some(dir) = &self.dir else { return };
        let Ok(entries) = std::fs::read_dir(dir) else { return };
        for entry in entries.flatten() {
            if entry.path().extension().and_then(|s| s.to_str()) != Some("json") {
                continue;
            }
            let Ok(bytes) = std::fs::read(entry.path()) else { continue };
            let Ok(mut item) = serde_json::from_slice::<QueuedMail>(&bytes) else { continue };
            if id.is_none_or(|wanted| wanted == item.id) {
                item.stuck = false;
                item.last_error = None;
                let _ = Self::write_item(dir, &item);
            }
        }
    }

    pub fn remove(&self, id: &str) {
        let _g = self.lock.lock().unwrap_or_else(|e| e.into_inner());
        let Some(dir) = &self.dir else { return };
        let _ = std::fs::remove_file(Self::json_path(dir, id));
        let _ = std::fs::remove_dir_all(Self::att_dir(dir, id));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample(id: &str) -> QueuedMail {
        QueuedMail {
            id: id.into(),
            account_id: "acc1".into(),
            account_label: "Work".into(),
            to: vec!["bob@example.org".into()],
            cc: vec![],
            bcc: vec![],
            subject: "Offline hello".into(),
            body: "Sent without net".into(),
            in_reply_to: None,
            references: vec![],
            draft: None,
            expects: true,
            done: None,
            attachments: vec![],
            created_at: 1700000000,
            last_error: None,
            stuck: false,
        }
    }

    #[test]
    fn enqueue_reload_and_remove_with_attachments() {
        let tmp = std::env::temp_dir().join(format!("maillet-outbox-test-{}", uuid::Uuid::new_v4()));
        let q = LocalOutbox::in_dir(Some(tmp.clone()));
        let files = vec![Enclosure { name: "note.txt".into(), mime: "text/plain".into(), data: b"hello".to_vec() }];
        let saved = q.enqueue(sample("m1"), &files).unwrap();
        assert_eq!(saved.attachments.len(), 1);

        let list = q.list();
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].subject, "Offline hello");

        let loaded = q.load_enclosures(&list[0]).unwrap();
        assert_eq!(loaded.len(), 1);
        assert_eq!(loaded[0].data, b"hello");

        q.mark_error("m1", "Connection refused".into(), true);
        let updated = q.get("m1").unwrap();
        assert!(updated.stuck);
        assert_eq!(updated.last_error.as_deref(), Some("Connection refused"));

        q.reset_stuck(Some("m1"));
        let retried = q.get("m1").unwrap();
        assert!(!retried.stuck);
        assert!(retried.last_error.is_none());

        q.remove("m1");
        assert!(q.list().is_empty());
        let _ = std::fs::remove_dir_all(tmp);
    }
}
