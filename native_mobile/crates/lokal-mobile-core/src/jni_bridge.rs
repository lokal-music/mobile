#![cfg(target_os = "android")]

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::jstring;

use crate::{dispatch_global, init_global};

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_lokal_music_nativeapp_core_LokalCoreBridge_nativeInit<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    db_path: JString<'local>,
) -> jstring {
    android_logger::init_once(
        android_logger::Config::default()
            .with_max_level(log::LevelFilter::Info)
            .with_tag("LokalNativeCore"),
    );

    let result = match env.get_string(&db_path) {
        Ok(path) => {
            let path_str = path.to_string_lossy().into_owned();
            match init_global(&path_str) {
                Ok(()) => serde_json::json!({
                    "ok": true,
                    "data": {
                        "initialized": true,
                        "version": env!("CARGO_PKG_VERSION")
                    }
                })
                .to_string(),
                Err(err) => serde_json::json!({ "ok": false, "error": err }).to_string(),
            }
        }
        Err(err) => serde_json::json!({
            "ok": false,
            "error": format!("failed to read JNI db_path string: {err}")
        })
        .to_string(),
    };

    env.new_string(result)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_lokal_music_nativeapp_core_LokalCoreBridge_nativeDispatch<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    json_cmd: JString<'local>,
) -> jstring {
    let result = match env.get_string(&json_cmd) {
        Ok(cmd) => {
            let cmd_str = cmd.to_string_lossy();
            dispatch_global(&cmd_str)
        }
        Err(err) => serde_json::json!({
            "ok": false,
            "error": format!("failed to read JNI command string: {err}")
        })
        .to_string(),
    };

    env.new_string(result)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_lokal_music_nativeapp_core_LokalCoreBridge_nativeVersion<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    env.new_string(env!("CARGO_PKG_VERSION"))
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
