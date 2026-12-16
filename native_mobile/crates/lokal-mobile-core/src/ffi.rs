use std::ffi::{CStr, CString};
use std::os::raw::c_char;

use crate::{dispatch_global, init_global};

fn to_c_string(s: String) -> *mut c_char {
    match CString::new(s) {
        Ok(cs) => cs.into_raw(),
        Err(_) => CString::new("{\"ok\":false,\"error\":\"interior NUL in response\"}")
            .expect("static JSON has no NUL")
            .into_raw(),
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn lokal_core_init(db_path_utf8: *const c_char) -> *mut c_char {
    if db_path_utf8.is_null() {
        return to_c_string(
            "{\"ok\":false,\"error\":\"db_path_utf8 must not be null\"}".to_string(),
        );
    }
    let path = match unsafe { CStr::from_ptr(db_path_utf8) }.to_str() {
        Ok(s) => s,
        Err(_) => {
            return to_c_string(
                "{\"ok\":false,\"error\":\"db_path_utf8 is not valid UTF-8\"}".to_string(),
            );
        }
    };
    let response = match init_global(path) {
        Ok(()) => serde_json::json!({
            "ok": true,
            "data": {
                "initialized": true,
                "version": env!("CARGO_PKG_VERSION")
            }
        })
        .to_string(),
        Err(err) => serde_json::json!({ "ok": false, "error": err }).to_string(),
    };
    to_c_string(response)
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn lokal_core_dispatch(json_cmd_utf8: *const c_char) -> *mut c_char {
    if json_cmd_utf8.is_null() {
        return to_c_string(
            "{\"ok\":false,\"error\":\"json_cmd_utf8 must not be null\"}".to_string(),
        );
    }
    let cmd = match unsafe { CStr::from_ptr(json_cmd_utf8) }.to_str() {
        Ok(s) => s,
        Err(_) => {
            return to_c_string(
                "{\"ok\":false,\"error\":\"json_cmd_utf8 is not valid UTF-8\"}".to_string(),
            );
        }
    };
    to_c_string(dispatch_global(cmd))
}

#[unsafe(no_mangle)]
pub extern "C" fn lokal_core_version() -> *mut c_char {
    to_c_string(env!("CARGO_PKG_VERSION").to_string())
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn lokal_core_free_string(ptr: *mut c_char) {
    if !ptr.is_null() {
        unsafe {
            let _ = CString::from_raw(ptr);
        }
    }
}
