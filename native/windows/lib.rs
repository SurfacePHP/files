use serde_json::{json, Value};
use std::ffi::{c_char, CStr, CString};
type ResultValue = Result<Value, String>;

#[no_mangle]
pub extern "C" fn surface_plugin_abi_version() -> u32 {
    1
}
#[no_mangle]
pub extern "C" fn surface_plugin_id() -> *const c_char {
    b"files\0".as_ptr().cast()
}
#[no_mangle]
pub unsafe extern "C" fn surface_plugin_call(
    operation: *const c_char,
    payload: *const c_char,
) -> *mut c_char {
    let result = std::panic::catch_unwind(|| -> ResultValue {
        if operation.is_null() || payload.is_null() {
            return Err("Invalid request".into());
        }
        let operation = CStr::from_ptr(operation)
            .to_str()
            .map_err(|_| "Invalid operation")?;
        let payload: Value = serde_json::from_slice(CStr::from_ptr(payload).to_bytes())
            .map_err(|_| "Invalid payload")?;
        call(operation, &payload)
    })
    .unwrap_or_else(|_| Err("Plugin failed".into()));
    let envelope = match result {
        Ok(value) => json!({"ok": true, "value": value}),
        Err(error) => json!({"ok": false, "error": error}),
    };
    CString::new(envelope.to_string()).unwrap().into_raw()
}
#[no_mangle]
pub unsafe extern "C" fn surface_plugin_free(response: *mut c_char) {
    if !response.is_null() {
        drop(CString::from_raw(response));
    }
}

use base64::{engine::general_purpose::STANDARD, Engine};
use std::{io::Read, os::windows::ffi::OsStringExt};
use windows_sys::Win32::UI::{Controls::Dialogs::*, Input::KeyboardAndMouse::GetActiveWindow};
const MAX_BYTES: usize = 1024 * 1024;
const TYPES: &[(&str, &str)] = &[
    ("text/plain", "txt"),
    ("text/csv", "csv"),
    ("application/pdf", "pdf"),
    ("application/json", "json"),
    ("application/zip", "zip"),
    ("image/jpeg", "jpg"),
    ("image/jpeg", "jpeg"),
    ("image/png", "png"),
    ("image/gif", "gif"),
    ("image/webp", "webp"),
    ("image/bmp", "bmp"),
    ("audio/mpeg", "mp3"),
    ("audio/wav", "wav"),
    ("video/mp4", "mp4"),
];
fn call(operation: &str, payload: &Value) -> ResultValue {
    if operation != "pick" {
        return Err("Unknown operation".into());
    }
    let mime = payload["mimeType"].as_str().ok_or("Invalid MIME type")?;
    let pattern = if mime == "*/*" {
        "*.*".to_owned()
    } else {
        let extensions = TYPES
            .iter()
            .filter(|(kind, _)| {
                *kind == mime
                    || mime
                        .strip_suffix("/*")
                        .is_some_and(|prefix| kind.split('/').next() == Some(prefix))
            })
            .map(|(_, ext)| format!("*.{ext}"))
            .collect::<Vec<_>>();
        if extensions.is_empty() {
            return Err("Unsupported document MIME filter".into());
        }
        extensions.join(";")
    };
    let filter: Vec<u16> = format!("Documents\0{pattern}\0\0").encode_utf16().collect();
    let mut filename = vec![0u16; 32768];
    let mut dialog: OPENFILENAMEW = unsafe { std::mem::zeroed() };
    dialog.lStructSize = std::mem::size_of::<OPENFILENAMEW>() as u32;
    dialog.hwndOwner = unsafe { GetActiveWindow() };
    dialog.lpstrFilter = filter.as_ptr();
    dialog.lpstrFile = filename.as_mut_ptr();
    dialog.nMaxFile = filename.len() as u32;
    dialog.Flags =
        OFN_EXPLORER | OFN_FILEMUSTEXIST | OFN_PATHMUSTEXIST | OFN_NOCHANGEDIR | OFN_HIDEREADONLY;
    if unsafe { GetOpenFileNameW(&mut dialog) } == 0 {
        return if unsafe { CommDlgExtendedError() } == 0 {
            Ok(Value::Null)
        } else {
            Err("Cannot open document picker".into())
        };
    }
    let end = filename
        .iter()
        .position(|&c| c == 0)
        .ok_or("Invalid document path")?;
    let path = std::path::PathBuf::from(std::ffi::OsString::from_wide(&filename[..end]));
    let extension = path.extension().and_then(|ext| ext.to_str()).unwrap_or("");
    let detected = TYPES
        .iter()
        .find(|(_, ext)| extension.eq_ignore_ascii_case(ext))
        .map(|(kind, _)| *kind);
    if mime != "*/*"
        && !detected.is_some_and(|kind| {
            kind == mime
                || mime
                    .strip_suffix("/*")
                    .is_some_and(|prefix| kind.split('/').next() == Some(prefix))
        })
    {
        return Err("Selected document does not match MIME filter".into());
    }
    let mut bytes = Vec::new();
    std::fs::File::open(path)
        .map_err(|_| "Cannot read selected document")?
        .take((MAX_BYTES + 1) as u64)
        .read_to_end(&mut bytes)
        .map_err(|_| "Cannot read selected document")?;
    if bytes.len() > MAX_BYTES {
        return Err("Selected document exceeds the 1 MiB limit".into());
    }
    Ok(json!({"mimeType": detected, "size": bytes.len(), "base64": STANDARD.encode(bytes)}))
}
