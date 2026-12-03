mod abi;

use base64::{engine::general_purpose::STANDARD, Engine};
use serde_json::{json, Value};
use std::fs::OpenOptions;
use std::io::{Read, Write};
use std::os::unix::fs::OpenOptionsExt;
use std::process::{Command, Stdio};
use std::sync::Mutex;

static PICKER: Mutex<()> = Mutex::new(());
const MAX_BYTES: usize = 1024 * 1024;

fn dispatch(operation: &str, payload: &Value) -> Result<Value, String> {
    if operation != "pick" {
        return Err("Unknown files operation.".into());
    }
    let _guard = PICKER
        .try_lock()
        .map_err(|_| "A file picker is already open.")?;
    let mime = payload["mimeType"].as_str().ok_or("Missing MIME type.")?;
    let (major, minor) = mime.split_once('/').ok_or("Invalid MIME type.")?;
    if major.is_empty()
        || minor.is_empty()
        || !mime
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"/.+*-_".contains(&b))
    {
        return Err("Invalid MIME type.".into());
    }
    let mut cmd = Command::new("zenity");
    cmd.args(["--file-selection", "--title=Select a file"]);
    // GTK file patterns cannot express arbitrary MIME types; validate the
    // detected MIME type after the user chooses a file.
    let output = cmd
        .output()
        .or_else(|e| {
            if e.kind() == std::io::ErrorKind::NotFound {
                Command::new("kdialog")
                    .args(["--getopenfilename", ".", mime])
                    .output()
            } else {
                Err(e)
            }
        })
        .map_err(|e| format!("Desktop picker unavailable: {e}"))?;
    if output.status.code() == Some(1) {
        return if output.stderr.is_empty() {
            Ok(Value::Null)
        } else {
            Err("Desktop picker failed.".into())
        };
    }
    if !output.status.success() {
        return Err("Desktop picker failed.".into());
    }
    use std::os::unix::ffi::OsStrExt;
    let path =
        std::ffi::OsStr::from_bytes(output.stdout.strip_suffix(b"\n").unwrap_or(&output.stdout));
    let mut file = OpenOptions::new()
        .read(true)
        .custom_flags(libc::O_NONBLOCK)
        .open(path)
        .map_err(|_| "Selected file could not be opened.")?;
    let metadata = file
        .metadata()
        .map_err(|_| "Selected file metadata unavailable.")?;
    if !metadata.is_file() || metadata.len() > MAX_BYTES as u64 {
        return Err("Selected file must be a regular file of at most 1 MiB.".into());
    }
    let mut bytes = Vec::new();
    Read::by_ref(&mut file)
        .take((MAX_BYTES + 1) as u64)
        .read_to_end(&mut bytes)
        .map_err(|_| "Selected file could not be read.")?;
    if bytes.len() > MAX_BYTES {
        return Err("Selected file exceeds 1 MiB.".into());
    }
    let detected = detect_mime(&bytes);
    if mime != "*/*"
        && !detected.as_deref().is_some_and(|actual| {
            actual == mime
                || (minor == "*"
                    && actual
                        .split_once('/')
                        .is_some_and(|(kind, _)| kind == major))
        })
    {
        return Err("Selected file does not match the requested MIME type.".into());
    }
    Ok(json!({"base64": STANDARD.encode(&bytes), "size": bytes.len(), "mimeType": detected}))
}

fn detect_mime(bytes: &[u8]) -> Option<String> {
    let mut child = Command::new("file")
        .args(["--brief", "--mime-type", "-"])
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .spawn()
        .ok()?;
    let written = child.stdin.take()?.write_all(bytes);
    let output = child.wait_with_output().ok()?;
    written.ok()?;
    output
        .status
        .success()
        .then(|| String::from_utf8(output.stdout).ok())?
        .map(|s| s.trim().to_owned())
}
