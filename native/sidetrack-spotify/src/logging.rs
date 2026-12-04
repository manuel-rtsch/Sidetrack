//! Where librespot's log records end up.
//!
//! Logcat alone is not durable enough for the failures that matter: logd keeps a few minutes of
//! this app's lines, so the record that explains a refused track is usually gone by the time the
//! buffer is dumped. The one line that names such a failure —
//! `Skipping to next track, unable to load track <..>: <error>` — is a `warn`/`error` from
//! librespot-playback, and it used to leave no trace the app could still read an hour later.
//!
//! So the records are teed: every level still goes to logd, and `warn` and above also cross the
//! JNI bridge into `NativeBridge.logFromNative`, which writes them through `SidetrackDebug` into
//! the same rolling file the Kotlin side uses. Only warn and above cross: the playback path logs
//! `info` per buffer read, and attaching the current thread to the JVM for each of those costs far
//! more than the lines are worth.
//!
//! The sink is captured in `nativeInit`, where the app's own class loader is in scope; doing the
//! lookup later, from a decoder thread, would search the system loader and find nothing.

use jni::objects::{GlobalRef, JObject, JValue};
use jni::JNIEnv;
use log::{Level, LevelFilter, Log, Metadata, Record};
use std::sync::OnceLock;

/// The app's bridge object, held so a decoder thread needs no class lookup of its own.
static SINK: OnceLock<GlobalRef> = OnceLock::new();

static VM: OnceLock<jni::JavaVM> = OnceLock::new();

/// Method that receives `(level, target, message)`; see `NativeBridge.logFromNative`.
const SINK_METHOD: &str = "logFromNative";
const SINK_SIGNATURE: &str = "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V";

/// Installs the tee. Anything about the app or the JVM that cannot be resolved here degrades to
/// logd alone: a diagnostic aid must never keep playback from starting.
pub(crate) fn install(env: &mut JNIEnv, bridge: &JObject, level: LevelFilter) {
    if let Ok(vm) = env.get_java_vm() {
        if let Ok(object) = env.new_global_ref(bridge) {
            // Prove the method exists now rather than on the first failed load.
            let known = env
                .get_object_class(bridge)
                .and_then(|class| env.get_method_id(&class, SINK_METHOD, SINK_SIGNATURE))
                .is_ok();
            if known {
                let _ = SINK.set(object);
                let _ = VM.set(vm);
            }
        }
    }

    let android = android_logger::AndroidLogger::new(
        android_logger::Config::default().with_max_level(level),
    );
    if log::set_boxed_logger(Box::new(Tee { android })).is_ok() {
        log::set_max_level(level);
    }
    // One line that proves the whole path at process start: it is a `warn`, so it only reaches the
    // file if the sink came up, and its absence says the capture is logd-only.
    log::warn!("native playback records also go to the diagnostic file");
}

/// logd for everything, the diagnostic file for what outlives a reboot.
struct Tee {
    android: android_logger::AndroidLogger,
}

impl Log for Tee {
    fn enabled(&self, metadata: &Metadata) -> bool {
        self.android.enabled(metadata)
    }

    fn log(&self, record: &Record) {
        self.android.log(record);
        if record.level() <= Level::Warn {
            forward(record);
        }
    }

    fn flush(&self) {
        self.android.flush();
    }
}

fn forward(record: &Record) {
    let (Some(sink), Some(vm)) = (SINK.get(), VM.get()) else {
        return;
    };
    let Ok(mut env) = vm.attach_current_thread() else {
        return;
    };
    let level = record.level().as_str();
    let message = record.args().to_string();
    let (Ok(level), Ok(target), Ok(message)) = (
        env.new_string(level),
        env.new_string(record.target()),
        env.new_string(message),
    ) else {
        return;
    };
    // A failed write is not worth a second failure report: the Kotlin side is the log.
    let _ = env.call_method(
        sink.as_obj(),
        SINK_METHOD,
        SINK_SIGNATURE,
        &[
            JValue::Object(&level),
            JValue::Object(&target),
            JValue::Object(&message),
        ],
    );
}
