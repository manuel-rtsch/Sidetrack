//! One process-wide librespot session and player, guarded independently of the JNI callers.

use crate::audio::{PcmSink, CHANNELS, SAMPLE_RATE};
use librespot_core::authentication::Credentials;
use librespot_core::cache::Cache;
use librespot_core::config::SessionConfig;
use librespot_core::session::Session;
use librespot_core::SpotifyUri;
use librespot_playback::config::{Bitrate, PlayerConfig};
use librespot_playback::mixer::VolumeGetter;
use librespot_playback::player::{Player, PlayerEventChannel};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU16, Ordering};
use std::sync::mpsc::{sync_channel, Receiver, SyncSender};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

struct Volume(AtomicU16);

struct SharedVolume(Arc<Volume>);

impl VolumeGetter for SharedVolume {
    fn attenuation_factor(&self) -> f64 {
        let volume = self.0 .0.load(Ordering::Relaxed).min(65_535) as f64 / 65_535.0;
        volume * volume
    }
}

struct State {
    session: Option<Session>,
    access_token: Option<String>,
    player: Option<Arc<Player>>,
    events: Option<PlayerEventChannel>,
    volume: Arc<Volume>,
}

impl Default for State {
    fn default() -> Self {
        Self {
            session: None,
            access_token: None,
            player: None,
            events: None,
            volume: Arc::new(Volume(AtomicU16::new(65_535))),
        }
    }
}

/// Upper bound for one librespot access-point connection attempt.
const CONNECT_TIMEOUT: Duration = Duration::from_secs(20);

static RUNTIME: OnceLock<tokio::runtime::Runtime> = OnceLock::new();
static STATE: OnceLock<Mutex<State>> = OnceLock::new();
static AUDIO_RX: OnceLock<Mutex<Receiver<Vec<u8>>>> = OnceLock::new();

pub(crate) fn runtime() -> &'static tokio::runtime::Runtime {
    RUNTIME.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .worker_threads(2)
            .build()
            .expect("tokio runtime")
    })
}

fn state() -> &'static Mutex<State> {
    STATE.get_or_init(|| Mutex::new(State::default()))
}

fn audio_rx() -> &'static Mutex<Receiver<Vec<u8>>> {
    AUDIO_RX.get_or_init(|| {
        let (tx, rx) = sync_channel::<Vec<u8>>(64);
        AUDIO_TX.set(tx).ok();
        Mutex::new(rx)
    })
}

static AUDIO_TX: OnceLock<SyncSender<Vec<u8>>> = OnceLock::new();
static TMP_DIR: OnceLock<Mutex<Option<PathBuf>>> = OnceLock::new();
static CACHE: OnceLock<Mutex<Option<(PathBuf, u64)>>> = OnceLock::new();

// shortcut: librespot's Unavailable event has no cause, so its audio-key refusal is read from the
// log record emitted just before the event; replace with the event's own reason if upstream adds one.
static AUDIO_KEY_REFUSED: AtomicBool = AtomicBool::new(false);

/// Captures librespot's audio-key refusal for the next `Unavailable` event.
pub(crate) fn note_librespot_log(target: &str, message: &str) {
    if target == "librespot_core::audio_key" && message.starts_with("error audio key") {
        AUDIO_KEY_REFUSED.store(true, Ordering::Release);
    }
}

fn clear_audio_key_refusal() {
    AUDIO_KEY_REFUSED.store(false, Ordering::Release);
}

fn take_audio_key_refusal() -> bool {
    AUDIO_KEY_REFUSED.swap(false, Ordering::AcqRel)
}

pub fn set_tmp_dir(path: &str) {
    let slot = TMP_DIR.get_or_init(|| Mutex::new(None));
    if let Ok(mut guard) = slot.lock() {
        *guard = Some(PathBuf::from(path));
    }
}

/// Enables librespot's on-disk audio cache. The cache stores the encrypted CDN blobs and is
/// bounded by `size_limit` bytes; librespot evicts least-recently-used entries past the limit.
pub fn set_cache_dir(path: &str, size_limit: u64) {
    let slot = CACHE.get_or_init(|| Mutex::new(None));
    if let Ok(mut guard) = slot.lock() {
        *guard = Some((PathBuf::from(path), size_limit));
    }
}

fn cache() -> Option<Cache> {
    let (path, size_limit) = CACHE
        .get()
        .and_then(|slot| slot.lock().ok().and_then(|guard| guard.clone()))?;
    match Cache::new::<PathBuf>(None, None, Some(path), Some(size_limit)) {
        Ok(cache) => Some(cache),
        Err(error) => {
            log::warn!("audio cache unavailable: {error}");
            None
        }
    }
}

fn tmp_dir() -> PathBuf {
    TMP_DIR
        .get()
        .and_then(|slot| slot.lock().ok().and_then(|guard| guard.clone()))
        .unwrap_or_else(std::env::temp_dir)
}

pub fn init() -> Result<(), String> {
    // Force the audio channel (and its sender) to exist before the player starts.
    let _ = audio_rx();
    Ok(())
}

pub(crate) fn run<F: std::future::Future>(future: F) -> F::Output {
    runtime().block_on(future)
}

pub(crate) fn with_session_and_token<T>(
    f: impl FnOnce(&Session, &str) -> Result<T, String>,
) -> Result<T, String> {
    // Clone out of the lock: catalog calls may make several network round trips, and the audio
    // event poller must never wait behind them.
    let (session, token) = {
        let guard = state().lock().map_err(|_| "STATE_LOCK".to_string())?;
        let session = guard
            .session
            .clone()
            .ok_or_else(|| "SESSION_NOT_CONNECTED".to_string())?;
        let token = guard
            .access_token
            .clone()
            .ok_or_else(|| "SESSION_NOT_CONNECTED".to_string())?;
        (session, token)
    };
    f(&session, &token)
}

pub fn connect(access_token: &str) -> Result<(), String> {
    clear_audio_key_refusal();
    // Keep the current session and player alive while the replacement session handshakes. A failed
    // connect is common when the network is still down, and tearing the old player down first
    // would silence buffered audio for nothing. Only a successful connect may replace it.
    log::info!(
        "engine.connect: connecting a replacement session; keeping playback until it succeeds"
    );
    let rt = runtime();
    let _guard = rt.enter();
    // The OAuth token comes from the desktop/keymaster client. librespot defaults to the Android
    // client id on this target, which would make Login5 reject the stored credential.
    let config = SessionConfig {
        client_id: "65b708073fc0480ea92a077233ca87bd".to_string(),
        tmp_dir: tmp_dir(),
        ..Default::default()
    };
    let session = Session::new(config, cache());
    // A fresh TCP handshake has no deadline of its own, and `Session::connect` may walk up to six
    // access points. Bound it so a bad network cannot wedge the caller (and the UI waiting on it)
    // indefinitely; the caller retries with a new session on the next play.
    let connect = session.connect(Credentials::with_access_token(access_token), true);
    match rt.block_on(tokio::time::timeout(CONNECT_TIMEOUT, connect)) {
        Ok(Ok(())) => {}
        Ok(Err(e)) => return Err(format!("SESSION_CONNECT_FAILED: {e}")),
        Err(_) => return Err("SESSION_CONNECT_TIMEOUT".to_string()),
    }

    let (old_player, old_session) = {
        let mut guard = state().lock().map_err(|_| "STATE_LOCK".to_string())?;
        // The new session took over only now. The player is bound to the old session, so it cannot
        // be reused; the Kotlin side creates a new one and reloads the current item.
        let old_player = guard.player.take();
        let old_session = guard.session.replace(session);
        guard.events = None;
        guard.access_token = Some(access_token.to_string());
        (old_player, old_session)
    };

    if let Some(player) = old_player {
        player.stop();
    }
    if let Some(session) = old_session {
        // Never wait for the dead session's teardown while the caller is reconnecting.
        std::thread::spawn(move || session.shutdown());
    }
    Ok(())
}

/// The account's plan, which librespot already parsed from the login `ProductInfo` packet and
/// keeps on the session (`type` = `premium`, `free`, …). Reading it here costs no request, so the
/// app does not have to ask `GET /me` — a separate, rate-limited quota — for a fact the playback
/// transport already holds.
///
/// `None` before the session is authenticated, or when the packet carried no type.
pub fn account_type() -> Option<String> {
    let session = {
        let guard = state().lock().ok()?;
        guard.session.clone()?
    };
    session.get_user_attribute("type")
}

pub fn set_access_token(access_token: &str) -> Result<(), String> {
    let mut guard = state().lock().map_err(|_| "STATE_LOCK".to_string())?;
    let (changed, invalid) = {
        let Some(session) = guard.session.as_ref() else {
            return Err("SESSION_NOT_CONNECTED".to_string());
        };
        (
            guard.access_token.as_deref() != Some(access_token),
            session.is_invalid(),
        )
    };
    // Catalog calls read this token, so keep it current even when the session has to be rebuilt.
    guard.access_token = Some(access_token.to_string());
    // librespot marks the session invalid when the access point connection closes or the
    // keep-alive times out. The stored `Session` handle stays usable, so without this check a
    // dead session would accept token updates forever and every later track would load with no
    // audio key. Reporting the invalid state lets the Kotlin side reconnect from scratch.
    if invalid {
        return Err("SESSION_INVALID".to_string());
    }
    // Do not write the OAuth token into the live session. After `connect`, librespot stores the
    // reusable stored credential returned by the access point in `auth_data`; login5 needs that
    // blob to mint audio tokens. The OAuth token is not a stored credential, so overwriting it
    // makes every audio load fail with INVALID_CREDENTIALS.
    //
    // A rotated token is therefore a separate answer, not a failure: the session above is still
    // authenticated, `access_token` now names the token catalog calls must send, and only playback
    // needs the stored credential. The Kotlin side keeps the session on this reason and rebuilds
    // only on SESSION_INVALID; rebuilding here used to drop the player between two gapless tracks.
    if changed {
        return Err("SESSION_TOKEN_CHANGED".to_string());
    }
    Ok(())
}

pub fn disconnect() {
    clear_audio_key_refusal();
    // Take the old handles out and release `STATE` before touching them. `Session::shutdown`
    // waits on librespot's component mutexes; when the access-point connection has stalled, a
    // network task can be holding one of them, so the call may not return. Holding `STATE`
    // across it would wedge every native call (including the reconnect that follows).
    let (player, session) = match state().lock() {
        Ok(mut guard) => {
            let player = guard.player.take();
            let session = guard.session.take();
            guard.events = None;
            guard.access_token = None;
            (player, session)
        }
        Err(_) => return,
    };

    if let Some(player) = player {
        player.stop();
    }

    if let Some(session) = session {
        // Reconnect must not wait for the dead session's teardown. If the shutdown cannot
        // complete it leaks one thread for the lifetime of the process; that is preferable to
        // blocking playback until the app is restarted.
        std::thread::spawn(move || session.shutdown());
    }
}

pub fn create_player(
    bitrate_kbps: u16,
    normalisation: bool,
    gapless: bool,
    recreate: bool,
) -> Result<(), String> {
    clear_audio_key_refusal();
    let _ = audio_rx();
    let tx = AUDIO_TX
        .get()
        .ok_or_else(|| "AUDIO_UNINITIALISED".to_string())?
        .clone();

    let old_player = {
        let mut guard = state().lock().map_err(|_| "STATE_LOCK".to_string())?;
        if guard.player.is_some() && !recreate {
            return Ok(());
        }
        let session = guard
            .session
            .clone()
            .ok_or_else(|| "SESSION_NOT_CONNECTED".to_string())?;
        let bitrate = match bitrate_kbps {
            0..=96 => Bitrate::Bitrate96,
            97..=160 => Bitrate::Bitrate160,
            _ => Bitrate::Bitrate320,
        };
        let config = PlayerConfig {
            bitrate,
            normalisation,
            gapless,
            position_update_interval: Some(Duration::from_millis(500)),
            ..PlayerConfig::default()
        };
        let player = Player::new(
            config,
            session,
            Box::new(SharedVolume(guard.volume.clone())),
            move || Box::new(PcmSink::new(tx)),
        );
        let events = player.get_player_event_channel();
        // Swap under the lock so a concurrent disconnect cannot resurrect a player on a dead
        // session. `Player::stop` is a queued command that can wait behind decoder work, so the
        // replaced instance is stopped only after the lock is released.
        guard.events = Some(events);
        guard.player.replace(player)
    };
    if let Some(old_player) = old_player {
        old_player.stop();
        drop(old_player);
    }
    log::info!(
        "engine.create_player created bitrate={bitrate_kbps} normalisation={normalisation} gapless={gapless} recreate={recreate}"
    );
    Ok(())
}

/// Sets the output multiplier for the sleep timer's fade.
///
/// [`SharedVolume`] squares the stored fraction to get its attenuation factor, so the atomic keeps
/// `sqrt(multiplier)`; that makes the audible ramp match the linear volume Media3 applies. A store
/// is enough: the getter is read by the player thread for every buffer, so the change crosses
/// without a command or a player rebuild.
pub fn set_volume(multiplier: f32) {
    let factor = multiplier.clamp(0.0, 1.0) as f64;
    let encoded = (factor.sqrt() * 65_535.0).round().clamp(0.0, 65_535.0) as u16;
    if let Ok(guard) = state().lock() {
        guard.volume.0.store(encoded, Ordering::Relaxed);
    }
}

/// Warms the next track into librespot's loader without changing what is playing.
pub fn preload(uri: &str) -> Result<(), String> {
    clear_audio_key_refusal();
    let uri = SpotifyUri::from_uri(uri).map_err(|e| format!("INVALID_URI: {e}"))?;
    if !uri.is_playable() {
        return Err("NOT_PLAYABLE".to_string());
    }
    player()?.preload(uri);
    Ok(())
}

pub fn load(uri: &str, position_ms: u32, autoplay: bool) -> Result<(), String> {
    clear_audio_key_refusal();
    log::info!("engine.load begin uri={uri} position_ms={position_ms} autoplay={autoplay}");
    let uri = SpotifyUri::from_uri(uri).map_err(|e| {
        log::warn!("engine.load rejected: invalid uri: {e}");
        format!("INVALID_URI: {e}")
    })?;
    if !uri.is_playable() {
        log::warn!("engine.load rejected: not playable");
        return Err("NOT_PLAYABLE".to_string());
    }
    let player = player()?;
    player.load(uri, autoplay, position_ms);
    log::info!("engine.load command queued");
    Ok(())
}

/// Whether a player is attached to the current session.
///
/// Every reconnect replaces the session and therefore drops the player, so a cached "connected"
/// flag on the Kotlin side can go stale. Asking the engine keeps playback from loading tracks
/// into a player that no longer exists.
pub fn has_player() -> bool {
    state()
        .lock()
        .map(|guard| guard.player.is_some())
        .unwrap_or(false)
}

pub fn play() -> Result<(), String> {
    log::info!("engine.play");
    player()?.play();
    Ok(())
}

// Pause and stop are the two commands a UI can send before a connect has produced a player: a
// volume-down during a slow handshake pauses whatever is on screen. They describe "be at rest",
// which a session without a player already satisfies, so the absence of one is not an error.
// Reporting PLAYER_NOT_CREATED here surfaced a recoverable race as a playback failure.

pub fn pause() -> Result<(), String> {
    log::info!("engine.pause");
    match player_if_attached() {
        Some(player) => {
            player.pause();
            Ok(())
        }
        None => {
            log::warn!("engine: pause while no player is attached; already at rest");
            Ok(())
        }
    }
}

pub fn stop() -> Result<(), String> {
    clear_audio_key_refusal();
    match player_if_attached() {
        Some(player) => player.stop(),
        None => log::warn!("engine: stop while no player is attached; already stopped"),
    }
    Ok(())
}

pub fn seek(position_ms: u32) -> Result<(), String> {
    log::info!("engine.seek position_ms={position_ms}");
    player()?.seek(position_ms);
    Ok(())
}

pub fn read_audio(timeout: Duration) -> Option<Vec<u8>> {
    audio_rx().lock().ok()?.recv_timeout(timeout).ok()
}

/// Discards queued PCM. Called when Kotlin stops draining (pause) and before starting a new
/// track, so stale audio from the previous position is not played. `PcmSink::write` no longer
/// blocks indefinitely, so this is a cleanup/safety net rather than the only way to unblock the
/// player thread.
pub fn drain_audio() {
    if let Ok(rx) = audio_rx().lock() {
        let mut drained = 0usize;
        while rx.try_recv().is_ok() {
            drained += 1;
        }
        if drained > 0 {
            log::info!("audio drained {drained} queued buffers");
        }
    }
}

pub fn audio_format() -> String {
    format!("{{\"format\":\"s16le\",\"sampleRate\":{SAMPLE_RATE},\"channels\":{CHANNELS}}}")
}

pub fn poll_event() -> Option<String> {
    use librespot_playback::player::PlayerEvent;
    use serde_json::json;

    let mut guard = state().lock().ok()?;
    let events = guard.events.as_mut()?;
    let event = events.try_recv().ok()?;
    let value = match event {
        PlayerEvent::Stopped {
            play_request_id,
            track_id,
        } => {
            json!({"type": "stopped", "uri": uri(&track_id), "playRequestId": play_request_id})
        }
        PlayerEvent::PlayRequestIdChanged { play_request_id } => {
            json!({"type": "playRequestId", "playRequestId": play_request_id})
        }
        PlayerEvent::Loading {
            play_request_id,
            track_id,
            position_ms,
        } => {
            json!({"type": "loading", "uri": uri(&track_id), "positionMs": position_ms, "playRequestId": play_request_id})
        }
        PlayerEvent::Playing {
            play_request_id,
            track_id,
            position_ms,
        } => {
            json!({"type": "playing", "uri": uri(&track_id), "positionMs": position_ms, "playRequestId": play_request_id})
        }
        PlayerEvent::Paused {
            play_request_id,
            track_id,
            position_ms,
        } => {
            json!({"type": "paused", "uri": uri(&track_id), "positionMs": position_ms, "playRequestId": play_request_id})
        }
        PlayerEvent::EndOfTrack {
            play_request_id,
            track_id,
        } => {
            json!({"type": "ended", "uri": uri(&track_id), "playRequestId": play_request_id})
        }
        PlayerEvent::Unavailable {
            play_request_id,
            track_id,
        } => {
            let mut value = json!({"type": "unavailable", "uri": uri(&track_id), "playRequestId": play_request_id});
            if take_audio_key_refusal() {
                value["reason"] = json!("audio_key");
            }
            value
        }
        // Keep the player's own seek confirmation distinct from its periodic decoder
        // positions. Kotlin uses Seeked/PositionCorrection to know a local seek landed; a
        // PositionChanged while the seek is still in flight belongs to the old clock.
        PlayerEvent::PositionChanged { position_ms, .. } => {
            json!({"type": "position", "positionMs": position_ms})
        }
        PlayerEvent::PositionCorrection { position_ms, .. } => {
            json!({"type": "positionCorrection", "positionMs": position_ms})
        }
        PlayerEvent::Seeked { position_ms, .. } => {
            json!({"type": "seeked", "positionMs": position_ms})
        }
        PlayerEvent::VolumeChanged { volume } => json!({"type": "volume", "volume": volume}),
        PlayerEvent::ShuffleChanged { shuffle } => json!({"type": "shuffle", "shuffle": shuffle}),
        PlayerEvent::RepeatChanged { context, track } => {
            json!({"type": "repeat", "context": context, "track": track})
        }
        PlayerEvent::AutoPlayChanged { auto_play } => {
            json!({"type": "autoplay", "autoplay": auto_play})
        }
        _ => json!({"type": "other"}),
    };
    Some(value.to_string())
}

fn uri(value: &SpotifyUri) -> String {
    format!("spotify:{}:{}", value.item_type(), value.to_id())
}

/// The player, when one is attached; `None` for the commands that treat its absence as "done".
fn player_if_attached() -> Option<Arc<Player>> {
    state().lock().ok().and_then(|guard| guard.player.clone())
}

fn player() -> Result<Arc<Player>, String> {
    let guard = state().lock().map_err(|_| {
        log::warn!("engine: state lock poisoned");
        "STATE_LOCK".to_string()
    })?;
    guard.player.clone().ok_or_else(|| {
        log::warn!("engine: no player attached to the current session");
        "PLAYER_NOT_CREATED".to_string()
    })
}

#[cfg(test)]
mod tests {
    use super::{audio_format, note_librespot_log, take_audio_key_refusal, AUDIO_KEY_REFUSED};
    use std::sync::atomic::Ordering;

    #[test]
    fn audio_key_refusal_log_is_attached_to_the_next_event() {
        AUDIO_KEY_REFUSED.store(false, Ordering::Release);
        note_librespot_log("librespot_core::audio_key", "error audio key 0 1");
        assert!(take_audio_key_refusal());
        assert!(!take_audio_key_refusal());
        note_librespot_log("librespot_playback::player", "Unable to load key");
        assert!(!take_audio_key_refusal());
    }

    #[test]
    fn audio_format_is_interleaved_s16_stereo() {
        let format = audio_format();
        assert!(format.contains("\"format\":\"s16le\""));
        assert!(format.contains("\"sampleRate\":44100"));
        assert!(format.contains("\"channels\":2"));
    }
}
