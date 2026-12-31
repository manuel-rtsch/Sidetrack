//! JNI surface for Sidetrack. All state lives in `engine`; these functions only translate.

mod audio;
mod catalog;
mod engine;

use jni::objects::{JObject, JString};
use jni::sys::{jboolean, jbyteArray, jfloat, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use librespot_core::Session;
use std::time::Duration;

/// Formats a native log record as a single line for the shared Kotlin rolling file.
fn format_native_log(level: log::Level, target: &str, message: &str) -> String {
    format!("[{level}] {target}: {}", message.replace('\n', " | "))
}

#[cfg(target_os = "android")]
mod jni_log {
    use jni::objects::{GlobalRef, JValue};
    use jni::JavaVM;
    use log::{Level, LevelFilter, Log, Metadata, Record};
    use std::sync::OnceLock;

    use crate::format_native_log;

    struct JniLogger {
        vm: JavaVM,
        bridge: GlobalRef,
    }

    static LOGGER: OnceLock<JniLogger> = OnceLock::new();

    /// Routes librespot's `log` records through `NativeBridge.nativeLog` into `SidetrackDebug`.
    pub fn install(env: &mut jni::JNIEnv) {
        let Ok(vm) = env.get_java_vm() else {
            return;
        };
        let Ok(class) = env.find_class("io/github/manuelrtsch/sidetrack/bridge/NativeBridge") else {
            return;
        };
        let Ok(bridge) = env.new_global_ref(class) else {
            return;
        };
        let logger = LOGGER.get_or_init(|| JniLogger { vm, bridge });
        if log::set_logger(logger).is_ok() {
            log::set_max_level(LevelFilter::Info);
        }
    }

    impl Log for JniLogger {
        fn enabled(&self, metadata: &Metadata) -> bool {
            metadata.level() <= Level::Info
        }

        fn log(&self, record: &Record) {
            if !self.enabled(record.metadata()) {
                return;
            }
            let message = record.args().to_string();
            crate::engine::note_librespot_log(record.target(), &message);
            let Ok(mut env) = self.vm.attach_current_thread_as_daemon() else {
                return;
            };
            let line = format_native_log(record.level(), record.target(), &message);
            let Ok(text) = env.new_string(line) else {
                return;
            };
            let call = env.call_static_method(
                &self.bridge,
                "nativeLog",
                "(Ljava/lang/String;)V",
                &[JValue::Object(text.as_ref())],
            );
            if call.is_err() || env.exception_check().unwrap_or(false) {
                let _ = env.exception_clear();
            }
        }

        fn flush(&self) {}
    }
}

fn string(env: &mut JNIEnv, value: &JString) -> Option<String> {
    env.get_string(value).ok().map(Into::into)
}

/// The `(id, uris)` pair every playlist mutation takes: both strings, the URIs as a JSON array.
/// `None` means an argument did not cross the bridge; the caller returns its empty value.
fn uri_args(env: &mut JNIEnv, id: &JString, uris: &JString) -> Option<(String, Vec<String>)> {
    let id = string(env, id)?;
    let uris: Vec<String> = serde_json::from_str(&string(env, uris)?).unwrap_or_default();
    Some((id, uris))
}

/// Reads those two arguments, runs `call` inside the session and answers as a JSON result string.
/// A missing argument or a failed call becomes the usual error JSON, so no entry point has to
/// check for one.
fn uri_list_call(
    env: &mut JNIEnv,
    id: JString,
    uris: JString,
    call: impl FnOnce(&Session, &str, &str, &[String]) -> Result<String, String>,
) -> jstring {
    let Some((id, uris)) = uri_args(env, &id, &uris) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| call(session, token, &id, &uris));
    catalog_result(env, result)
}

fn new_string(env: &mut JNIEnv, value: &str) -> jstring {
    env.new_string(value)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn catalog_result(env: &mut JNIEnv, result: Result<String, String>) -> jni::sys::jstring {
    let value = match result {
        Ok(value) => value,
        Err(error) => serde_json::json!({ "error": error }).to_string(),
    };
    env.new_string(value)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeInit(
    mut env: JNIEnv,
    _this: JObject,
) -> jboolean {
    #[cfg(target_os = "android")]
    jni_log::install(&mut env);
    #[cfg(not(target_os = "android"))]
    let _ = &mut env;
    if engine::init().is_ok() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeSetTmpDir(
    mut env: JNIEnv,
    _this: JObject,
    path: JString,
) {
    if let Some(path) = string(&mut env, &path) {
        engine::set_tmp_dir(&path);
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeSetCacheDir(
    mut env: JNIEnv,
    _this: JObject,
    path: JString,
    size_limit: jlong,
) {
    if let Some(path) = string(&mut env, &path) {
        engine::set_cache_dir(&path, size_limit.max(0) as u64);
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeConnect(
    mut env: JNIEnv,
    _this: JObject,
    token: JString,
) -> jstring {
    // A failed access-point connection is the one failure the Kotlin side cannot explain from a
    // boolean: the reason names the host, the port or the TLS state that refused. Null means
    // connected, so the caller can keep the happy path allocation-free.
    let Some(token) = string(&mut env, &token) else {
        return new_string(&mut env, "TOKEN_UNAVAILABLE");
    };
    match engine::connect(&token) {
        Ok(()) => std::ptr::null_mut(),
        Err(error) => {
            log::warn!("native connect failed: {error}");
            new_string(&mut env, &error)
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeSetAccessToken(
    mut env: JNIEnv,
    _this: JObject,
    token: JString,
) -> jstring {
    // A boolean flattened three different answers into one: the token was stored, the session is
    // dead, or only the OAuth token rotated while the session stayed healthy. The Kotlin side
    // rebuilt on every rejection, which tore down a live player mid-track, so the reason crosses
    // the bridge the same way it does for `nativeConnect`: null means accepted.
    let Some(token) = string(&mut env, &token) else {
        return new_string(&mut env, "TOKEN_UNAVAILABLE");
    };
    match engine::set_access_token(&token) {
        Ok(()) => std::ptr::null_mut(),
        Err(error) => new_string(&mut env, &error),
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeDisconnect(
    _env: JNIEnv,
    _this: JObject,
) {
    engine::disconnect();
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeHasPlayer(
    _env: JNIEnv,
    _this: JObject,
) -> jboolean {
    if engine::has_player() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCreatePlayer(
    _env: JNIEnv,
    _this: JObject,
    bitrate_kbps: jlong,
    normalisation: jboolean,
    gapless: jboolean,
) -> jboolean {
    bool_result(engine::create_player(
        bitrate_kbps.clamp(0, u16::MAX as i64) as u16,
        normalisation != JNI_FALSE,
        gapless != JNI_FALSE,
        false,
    ))
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeSetVolume(
    _env: JNIEnv,
    _this: JObject,
    multiplier: jfloat,
) {
    engine::set_volume(multiplier);
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeRecreatePlayer(
    _env: JNIEnv,
    _this: JObject,
    bitrate_kbps: jlong,
    normalisation: jboolean,
    gapless: jboolean,
) -> jboolean {
    bool_result(engine::create_player(
        bitrate_kbps.clamp(0, u16::MAX as i64) as u16,
        normalisation != JNI_FALSE,
        gapless != JNI_FALSE,
        true,
    ))
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePreload(
    mut env: JNIEnv,
    _this: JObject,
    uri: JString,
) -> jboolean {
    match string(&mut env, &uri).map(|uri| engine::preload(&uri)) {
        Some(Ok(())) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeLoad(
    mut env: JNIEnv,
    _this: JObject,
    uri: JString,
    position_ms: jlong,
    autoplay: jboolean,
) -> jboolean {
    match string(&mut env, &uri)
        .map(|uri| engine::load(&uri, position_ms.max(0) as u32, autoplay == JNI_TRUE))
    {
        Some(Ok(())) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePlay(
    _env: JNIEnv,
    _this: JObject,
) -> jboolean {
    bool_result(engine::play())
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePause(
    _env: JNIEnv,
    _this: JObject,
) -> jboolean {
    bool_result(engine::pause())
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeStop(
    _env: JNIEnv,
    _this: JObject,
) -> jboolean {
    bool_result(engine::stop())
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeSeek(
    _env: JNIEnv,
    _this: JObject,
    position_ms: jlong,
) -> jboolean {
    bool_result(engine::seek(position_ms.max(0) as u32))
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeReadAudio(
    env: JNIEnv,
    _this: JObject,
    timeout_ms: jlong,
) -> jbyteArray {
    let timeout = Duration::from_millis(timeout_ms.max(0) as u64);
    match engine::read_audio(timeout) {
        Some(bytes) => match env.byte_array_from_slice(&bytes) {
            Ok(array) => array.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeDrainAudio(
    _env: JNIEnv,
    _this: JObject,
) {
    engine::drain_audio();
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeAudioFormat(
    env: JNIEnv,
    _this: JObject,
) -> jni::sys::jstring {
    match env.new_string(engine::audio_format()) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// The account's plan from the session's own login attributes, or null while it is unknown.
#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeAccountType(
    mut env: JNIEnv,
    _this: JObject,
) -> jstring {
    match engine::account_type() {
        Some(value) => new_string(&mut env, &value),
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePollEvent(
    env: JNIEnv,
    _this: JObject,
) -> jni::sys::jstring {
    match engine::poll_event() {
        Some(event) => match env.new_string(event) {
            Ok(value) => value.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCatalogLibrary(
    mut env: JNIEnv,
    _this: JObject,
    filter: JString,
    offset: jlong,
    limit: jlong,
) -> jni::sys::jstring {
    let Some(filter) = string(&mut env, &filter) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::library(
            session,
            token,
            &filter,
            offset.max(0) as usize,
            limit.max(1) as usize,
        ))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCatalogCollection(
    mut env: JNIEnv,
    _this: JObject,
    kind: JString,
    id: JString,
    offset: jlong,
    limit: jlong,
) -> jni::sys::jstring {
    let (Some(kind), Some(id)) = (string(&mut env, &kind), string(&mut env, &id)) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::collection(
            session,
            token,
            &kind,
            &id,
            offset.max(0) as usize,
            limit.max(1) as usize,
        ))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCatalogArtist(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
) -> jni::sys::jstring {
    let Some(id) = string(&mut env, &id) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::artist(session, token, &id))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCatalogAlbumsBy(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
    offset: jlong,
    limit: jlong,
) -> jni::sys::jstring {
    let Some(id) = string(&mut env, &id) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::albums_by(
            session,
            token,
            &id,
            offset.max(0) as usize,
            limit.max(1) as usize,
        ))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCatalogTopTracks(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
    offset: jlong,
    limit: jlong,
) -> jni::sys::jstring {
    let Some(id) = string(&mut env, &id) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::top_tracks(
            session,
            token,
            &id,
            offset.max(0) as usize,
            limit.max(1) as usize,
        ))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCatalogSongRadio(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
    limit: jlong,
) -> jni::sys::jstring {
    let Some(id) = string(&mut env, &id) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::radio(session, token, &id, limit.max(1) as usize))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCatalogArtistRadio(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
    limit: jlong,
) -> jni::sys::jstring {
    let Some(id) = string(&mut env, &id) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::artist_radio(session, token, &id, limit.max(1) as usize))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCatalogSearch(
    mut env: JNIEnv,
    _this: JObject,
    query: JString,
    scopes: JString,
    offset: jlong,
    limit: jlong,
) -> jni::sys::jstring {
    let (Some(query), Some(scopes)) = (string(&mut env, &query), string(&mut env, &scopes)) else {
        return std::ptr::null_mut();
    };
    let scopes: Vec<String> = serde_json::from_str(&scopes).unwrap_or_default();
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::search(
            session,
            token,
            &query,
            offset.max(0) as i32,
            limit as i32,
            &scopes,
        ))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCollectionContains(
    mut env: JNIEnv,
    _this: JObject,
    set: JString,
    uris: JString,
) -> jni::sys::jstring {
    uri_list_call(&mut env, set, uris, |session, token, set, uris| {
        engine::run(catalog::collection_contains(session, token, set, uris))
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativeCollectionWrite(
    mut env: JNIEnv,
    _this: JObject,
    set: JString,
    uris: JString,
    removed: jboolean,
) -> jboolean {
    let Some((set, uris)) = uri_args(&mut env, &set, &uris) else {
        return JNI_FALSE;
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::collection_write(
            session,
            token,
            &set,
            &uris,
            removed == JNI_TRUE,
        ))
    });
    bool_result(result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePlaylistSaved(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
) -> jni::sys::jstring {
    let Some(id) = string(&mut env, &id) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::playlist_saved(session, token, &id))
            .and_then(|saved| serde_json::to_string(&saved).map_err(|e| e.to_string()))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePlaylistContains(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
    uri: JString,
) -> jni::sys::jstring {
    let (Some(id), Some(uri)) = (string(&mut env, &id), string(&mut env, &uri)) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::playlist_contains(session, token, &id, &uri))
            .and_then(|contains| serde_json::to_string(&contains).map_err(|e| e.to_string()))
    });
    catalog_result(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePlaylistSave(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
    save: jboolean,
) -> jboolean {
    let Some(id) = string(&mut env, &id) else {
        return JNI_FALSE;
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::playlist_save(
            session,
            token,
            &id,
            save == JNI_TRUE,
        ))
    });
    bool_result(result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePlaylistItemsAdd(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
    uris: JString,
) -> jni::sys::jstring {
    uri_list_call(&mut env, id, uris, |session, token, id, uris| {
        engine::run(catalog::playlist_items_add(session, token, id, uris))
            .and_then(|index| serde_json::to_string(&index).map_err(|e| e.to_string()))
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePlaylistItemsRemove(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
    uris: JString,
) -> jni::sys::jstring {
    uri_list_call(&mut env, id, uris, |session, token, id, uris| {
        engine::run(catalog::playlist_items_remove(session, token, id, uris))
            .map(|()| "ok".to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_manuelrtsch_sidetrack_bridge_NativeBridge_nativePlaylistRename(
    mut env: JNIEnv,
    _this: JObject,
    id: JString,
    name: JString,
) -> jni::sys::jstring {
    let (Some(id), Some(name)) = (string(&mut env, &id), string(&mut env, &name)) else {
        return std::ptr::null_mut();
    };
    let result = engine::with_session_and_token(|session, token| {
        engine::run(catalog::playlist_rename(session, token, &id, &name))
            .map(|()| "ok".to_string())
    });
    catalog_result(&mut env, result)
}

fn bool_result(result: Result<(), String>) -> jboolean {
    match result {
        Ok(()) => JNI_TRUE,
        Err(error) => {
            // The Kotlin side only sees a boolean, so the reason has to reach logcat from here.
            log::warn!("native call failed: {error}");
            JNI_FALSE
        }
    }
}

#[cfg(test)]
mod tests {
    use super::format_native_log;

    #[test]
    fn native_log_line_is_single_line_with_level_and_target() {
        let line = format_native_log(log::Level::Warn, "librespot_core", "one\ntwo");
        assert_eq!(line, "[WARN] librespot_core: one | two");
    }
}
