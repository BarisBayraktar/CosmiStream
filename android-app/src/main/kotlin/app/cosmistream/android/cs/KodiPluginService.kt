package app.cosmistream.android.cs

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.Os
import android.util.Log
import com.sun.jna.NativeLibrary
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs one Kodi add-on in an `isolatedProcess`: no permissions, no network, none of the app's files. CPython is
 * loaded from the APK's native libraries; what the add-on needs arrives as a zip, and connections, listening
 * ports and file changes go through [IKodiHost]. One run per process; unbinding ends it.
 */
open class KodiPluginService : Service() {
    private val used = AtomicBoolean()
    private val listeners = ConcurrentHashMap<Int, ParcelFileDescriptor>()
    /** The app refuses more connects at once: add-ons that open many wait their turn here. */
    private val connecting = Semaphore(CsRelay.MAX_CONNECTING)

    override fun onBind(intent: Intent?): IBinder? {
        // Add-on code must never run anywhere that can read the app's files.
        if (!CsProcess.isIsolated()) return null
        return object : IKodiPluginService.Stub() {
            override fun run(bundle: ParcelFileDescriptor, host: IKodiHost) {
                if (used.getAndSet(true)) {
                    Process.killProcess(Process.myPid())
                    return
                }
                // Python recurses on the native stack: more than a Java thread's usual one.
                Thread(null, { runPython(bundle, host) }, "kodi-python", 8L shl 20).start()
            }

            override fun accepted(port: Int, connection: ParcelFileDescriptor) {
                synchronized(listeners) {
                    val listener = listeners[port]
                    if (listener == null) {
                        connection.close()
                        return
                    }
                    val number = ByteBuffer.allocate(4).putInt(connection.detachFd()).array()
                    runCatching { FileOutputStream(listener.fileDescriptor).write(number) }
                }
            }
        }
    }

    private fun runPython(bundle: ParcelFileDescriptor, host: IKodiHost) {
        try {
            val lib = applicationInfo.nativeLibraryDir
            val control = ParcelFileDescriptor.createSocketPair()
            val mine = control[0]
            Thread({ serve(mine, host) }, "kodi-host").apply { isDaemon = true }.start()
            val stdlib = "$lib/libkpy_stdlib.so"
            val env = mapOf(
                "KPY_LIB" to lib,
                "KPY_CTL_FD" to control[1].detachFd().toString(),
                "KPY_BUNDLE_FD" to bundle.detachFd().toString(),
                "PYTHONHOME" to lib,
                "PYTHONPATH" to "$stdlib:$stdlib/site-packages",
                "PYTHONNOUSERSITE" to "1",
                "PYTHONDONTWRITEBYTECODE" to "1",
                "PYTHONUTF8" to "1",
                "SSL_CERT_FILE" to "$lib/libkpy_cacert.so"
            )
            env.forEach { (k, v) -> Os.setenv(k, v, true) }
            val script = assets.open(SCRIPT).use { it.readBytes() }
            // In dependency order: Android finds a needed library only if it is already loaded.
            for (name in LIBRARIES) {
                if (File(lib, name).isFile) NativeLibrary.getInstance("$lib/$name")
            }
            val python = NativeLibrary.getInstance("$lib/libkpy_python.so")
            python.getFunction("Py_InitializeEx").invokeVoid(arrayOf<Any>(0))
            val code = python.getFunction("PyRun_SimpleString").invokeInt(arrayOf<Any>(script + 0.toByte()))
            if (code != 0) failed(host, "Python could not run the add-on")
        } catch (t: Throwable) {
            Log.w(TAG, "add-on run failed", t)
            failed(host, t.message ?: t.javaClass.simpleName)
        }
    }

    private fun failed(host: IKodiHost, why: String) =
        forward(host, KodiProtocol.Frame(JSONObject().put("op", "failed"), why.take(500).toByteArray()))

    /** Passes one output frame to the app. */
    private fun forward(host: IKodiHost, frame: KodiProtocol.Frame) {
        runCatching {
            val pipe = ParcelFileDescriptor.createPipe()
            pipe[0].use { host.emit(it) }
            ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { KodiProtocol.writeFrame(it, frame.header, frame.payload) }
        }.onFailure { Log.w(TAG, "the app is gone", it) }
    }

    /** Answers what the Python side asks over its socket. */
    private fun serve(socket: ParcelFileDescriptor, host: IKodiHost) {
        val input = FileInputStream(socket.fileDescriptor)
        val output = FileOutputStream(socket.fileDescriptor)
        fun reply(json: JSONObject) = synchronized(output) { KodiProtocol.writeFrame(output, json) }
        try {
            while (true) {
                val frame = KodiProtocol.readFrame(input)
                val h = frame.header
                val id = h.optInt("id")
                when (h.optString("op")) {
                    // Each on its own thread: add-ons open several connections at once.
                    "connect" -> Thread {
                        val answer = JSONObject().put("id", id)
                        try {
                            connecting.acquire()
                            val fd = try {
                                host.connect(h.optString("host"), h.optInt("port"), h.optInt("timeout"))
                            } finally {
                                connecting.release()
                            }
                            answer.put("fd", fd.detachFd())
                        } catch (e: Exception) {
                            answer.put("error", e.message ?: "connection failed")
                        }
                        runCatching { reply(answer) }
                    }.start()
                    "listen" -> {
                        val answer = JSONObject().put("id", id)
                        try {
                            synchronized(listeners) {
                                val port = host.listen(h.optInt("port"))
                                val pair = ParcelFileDescriptor.createSocketPair()
                                listeners.put(port, pair[0])?.close()
                                answer.put("port", port).put("fd", pair[1].detachFd())
                            }
                        } catch (e: Exception) {
                            answer.put("error", e.message ?: "could not listen")
                        }
                        reply(answer)
                    }
                    "unlisten" -> synchronized(listeners) {
                        val port = h.optInt("port")
                        listeners.remove(port)?.close()
                        host.unlisten(port)
                    }
                    "results", "changes", "done" -> forward(host, frame)
                    "info" -> Log.i(TAG, String(frame.payload).take(200))
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "add-on channel closed: ${e.message}")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Process.killProcess(Process.myPid())
    }

    private companion object {
        const val TAG = "KodiPlugin"
        const val SCRIPT = "kodi/_cosmi_sandbox.py"
        val LIBRARIES = listOf(
            "libandroid-support.so", "libkpy_z.so", "libkpy_crypto.so", "libkpy_ssl.so", "libsqlite3.so",
            "libkpy_bz2.so", "libkpy_lzma.so", "libkpy_ffi.so", "libkpy_expat.so"
        )
    }
}

/** More processes of the same kind: one can keep serving an add-on's local stream while others browse. */
class KodiPluginService1 : KodiPluginService()

class KodiPluginService2 : KodiPluginService()
