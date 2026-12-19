package com.lokal.music.nativeapp.morneye

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class MorneyeException(message: String) : Exception(message)

/** Routes the engine's callbacks (host calls, results) to the runtime that owns them. */
private object MorneyeHub : MorneyeEvents {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val runtimes = ConcurrentHashMap<Long, MorneyeRuntime>()
    val pending = ConcurrentHashMap<Long, CompletableDeferred<Pair<Boolean, String>>>()
    val nextRequest = AtomicLong(1)

    /** The runtime being started: the add-on's top-level code may call the host before we know its handle. */
    @Volatile
    var starting: MorneyeRuntime? = null
    val startLock = Mutex()

    override fun onHostCall(engineId: Long, callId: Long, method: String, argsJson: String) {
        scope.launch {
            val runtime = runtimes[engineId] ?: starting
            val reply = if (runtime == null) {
                JSONObject().put("failure", "Add-on is not running").toString()
            } else {
                runtime.handleHostCall(method, argsJson)
            }
            MorneyeBridge.nativeHostReply(callId, reply)
        }
    }

    override fun onResult(requestId: Long, ok: Boolean, payload: String) {
        pending.remove(requestId)?.complete(ok to payload)
    }
}

/** One add-on's QuickJS context, wrapped in coroutines. */
class MorneyeRuntime private constructor(private val host: MorneyeHost) {
    @Volatile
    private var handle = 0L
    var methods: List<String> = emptyList()
        private set

    val closed: Boolean get() = handle == 0L || MorneyeBridge.nativeIsClosed(handle)

    internal suspend fun handleHostCall(method: String, argsJson: String): String = try {
        val args = JSONTokener(argsJson).nextValue() as? JSONArray ?: JSONArray()
        val value = host.call(method, args)
        JSONObject().put("value", value ?: JSONObject.NULL).toString()
    } catch (error: Throwable) {
        JSONObject().put("failure", error.message ?: error.javaClass.simpleName).toString()
    }

    suspend fun invoke(method: String, args: JSONArray = JSONArray(), timeoutMs: Long = 30_000): Any? {
        val id = MorneyeHub.nextRequest.getAndIncrement()
        val result = CompletableDeferred<Pair<Boolean, String>>()
        MorneyeHub.pending[id] = result
        MorneyeBridge.nativeInvoke(handle, id, method, args.toString(), timeoutMs)
        val (ok, payload) = try {
            withTimeout(timeoutMs + 5_000) { result.await() }
        } finally {
            MorneyeHub.pending.remove(id)
        }
        if (!ok) throw MorneyeException(payload)
        if (payload.isBlank()) return null
        val value = JSONTokener(payload).nextValue()
        return if (value == JSONObject.NULL) null else value
    }

    fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) {
            MorneyeHub.runtimes.remove(h)
            MorneyeBridge.nativeClose(h)
        }
    }

    companion object {
        suspend fun start(code: String, bootstrap: String, config: JSONObject, host: MorneyeHost): MorneyeRuntime {
            if (!MorneyeBridge.isAvailable) throw MorneyeException("The native core is not loaded")
            val runtime = MorneyeRuntime(host)
            // Engine start blocks until the add-on has registered itself.
            return MorneyeHub.startLock.withLock {
                withContext(Dispatchers.IO) {
                    MorneyeHub.starting = runtime
                    try {
                        val reply = JSONObject(
                            MorneyeBridge.nativeStart(code, bootstrap, config.toString(), MorneyeHub)
                        )
                        if (!reply.optBoolean("ok")) {
                            throw MorneyeException(reply.optString("error", "Extension failed to start"))
                        }
                        runtime.handle = reply.getLong("handle")
                        MorneyeHub.runtimes[runtime.handle] = runtime
                        val list = JSONArray(MorneyeBridge.nativeMethods(runtime.handle))
                        runtime.methods = (0 until list.length()).map { list.getString(it) }
                        runtime
                    } finally {
                        MorneyeHub.starting = null
                    }
                }
            }
        }
    }
}
