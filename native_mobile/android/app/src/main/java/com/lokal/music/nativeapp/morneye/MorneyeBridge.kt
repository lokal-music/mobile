package com.lokal.music.nativeapp.morneye

/** Callbacks the Rust add-on engine makes into Kotlin (see `morneye_jni.rs`). */
interface MorneyeEvents {
    /** The add-on's guest code called `host(method, json)`; answer with [MorneyeBridge.nativeHostReply]. */
    fun onHostCall(engineId: Long, callId: Long, method: String, argsJson: String)

    /** An invoke / callback requested with [requestId] finished. */
    fun onResult(requestId: Long, ok: Boolean, payload: String)
}

object MorneyeBridge {
    @Volatile
    private var loaded = false

    init {
        loaded = try {
            System.loadLibrary("lokal_mobile_core")
            true
        } catch (_: Throwable) {
            false
        }
    }

    val isAvailable: Boolean get() = loaded

    /** `{"ok":true,"handle":N}` or `{"ok":false,"error":"..."}`. */
    @JvmStatic
    external fun nativeStart(code: String, bootstrap: String, config: String, events: MorneyeEvents): String

    @JvmStatic
    external fun nativeMethods(handle: Long): String

    @JvmStatic
    external fun nativeIsClosed(handle: Long): Boolean

    @JvmStatic
    external fun nativeInvoke(handle: Long, request: Long, method: String, args: String, timeoutMs: Long)

    @JvmStatic
    external fun nativeCallback(handle: Long, request: Long, callbackId: Long, args: String)

    @JvmStatic
    external fun nativeHostReply(call: Long, reply: String)

    @JvmStatic
    external fun nativeClose(handle: Long)

    @JvmStatic
    external fun nativeCipher(
        data: ByteArray,
        algorithm: String,
        mode: String,
        key: ByteArray,
        iv: ByteArray,
        pkcs7: Boolean,
        decrypt: Boolean
    ): ByteArray

    @JvmStatic
    external fun nativeSeal(data: ByteArray, key: ByteArray, nonce: ByteArray): ByteArray

    @JvmStatic
    external fun nativeOpen(data: ByteArray, key: ByteArray): ByteArray
}
