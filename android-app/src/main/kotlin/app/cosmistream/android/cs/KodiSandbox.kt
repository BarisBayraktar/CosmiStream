package app.cosmistream.android.cs

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/** The app's side of the isolated add-on process: starts it, feeds it, does its networking, takes its output. */
internal object KodiSandbox {
    private const val TAG = "KodiSandbox"
    private const val MAX_RESULTS = 8 * 1024 * 1024
    private const val PROBE_TIMEOUT_MS = 30_000L
    private const val PROBE_RETRY_MS = 10L * 60 * 1000

    private val services = listOf(KodiPluginService::class.java, KodiPluginService1::class.java, KodiPluginService2::class.java)
    private val busy = BooleanArray(3)
    private val slots = Semaphore(3, true)
    private val probeLock = Any()

    @Volatile var state = "unknown"
        private set
    private var probedAt = 0L

    /** Whether this device can run add-ons isolated; tried once (and again later if it failed). */
    fun available(ctx: Context): Boolean = synchronized(probeLock) {
        if (state == "isolated") return true
        if (state != "unknown" && System.currentTimeMillis() - probedAt < PROBE_RETRY_MS) return false
        state = try {
            open(ctx.applicationContext, JSONObject().put("probe", true), ctx.filesDir, emptyList(), emptyList()).use { s ->
                s.await(PROBE_TIMEOUT_MS) { it.done }
                val answer = s.results?.let { JSONObject(it) }
                when {
                    answer?.optString("probe") != "ok" -> "unavailable: " + (s.error ?: s.log.takeLast(300).ifBlank { "no answer" })
                    !CsProcess.isIsolatedUid(answer.optInt("uid")) -> "unavailable: the process is not isolated"
                    else -> "isolated"
                }
            }
        } catch (e: Exception) {
            "unavailable: ${e.message ?: e.javaClass.simpleName}"
        }
        probedAt = System.currentTimeMillis()
        if (state != "isolated") Log.w(TAG, "Kodi add-ons run without process isolation on this device: $state")
        state == "isolated"
    }

    /**
     * Starts one run: [dirs] (relative to [root]) are what the add-on sees, [writable] what it may change.
     * The caller closes the session, which ends the process.
     */
    fun open(ctx: Context, meta: JSONObject, root: File, dirs: List<String>, writable: List<String>): Session {
        if (Looper.myLooper() == Looper.getMainLooper()) throw IOException("Add-ons can't run on the main thread")
        if (!slots.tryAcquire(40, TimeUnit.SECONDS)) throw IOException("Too many add-ons are running")
        val slot = synchronized(busy) { busy.indexOfFirst { !it }.also { busy[it] = true } }
        val session = Session(ctx.applicationContext, slot, root, writable)
        try {
            session.start(meta.put("writable", org.json.JSONArray(writable.map { "/kodi/$it" })), dirs)
        } catch (e: Exception) {
            session.close()
            throw e
        }
        return session
    }

    class Session(
        private val ctx: Context,
        private val slot: Int,
        private val root: File,
        private val writable: List<String>
    ) : IKodiHost.Stub(), ServiceConnection, AutoCloseable {
        private val connected = CountDownLatch(1)
        private val died = CountDownLatch(1)
        private val changed = Object()
        private val relay = CsRelay { if (CsSniBypass.enabled()) CsSniBypass.socketFactory() else SocketFactory.getDefault() }
        private val listeners = ConcurrentHashMap<Int, ServerSocket>()
        @Volatile private var service: IKodiPluginService? = null
        private var binder: IBinder? = null
        private var bound = false
        @Volatile private var closed = false

        @Volatile var results: String? = null
            private set
        @Volatile var log = ""
            private set
        @Volatile var error: String? = null
            private set
        @Volatile var done = false
            private set

        fun start(meta: JSONObject, dirs: List<String>) {
            bound = ctx.bindService(Intent(ctx, services[slot]), this, Context.BIND_AUTO_CREATE)
            if (!bound || !connected.await(10, TimeUnit.SECONDS)) throw IOException("The add-on process could not be started")
            val s = service ?: throw IOException("The add-on process could not be started")
            val pipe = ParcelFileDescriptor.createPipe()
            pipe[0].use { s.run(it, this) }
            thread("kodi-bundle") {
                runCatching {
                    ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { KodiProtocol.writeBundle(it, meta, root, dirs) }
                }.onFailure { finish("The add-on could not be sent to its process: ${it.message}") }
            }
        }

        /** Waits until [until] holds, the run ends, or the time is up. */
        fun await(timeoutMs: Long, until: (Session) -> Boolean) {
            val end = System.currentTimeMillis() + timeoutMs
            synchronized(changed) {
                while (!until(this) && !done) {
                    val left = end - System.currentTimeMillis()
                    if (left <= 0) return
                    changed.wait(left)
                }
            }
        }

        private fun finish(why: String?) = synchronized(changed) {
            if (!done && why != null) error = why
            done = true
            changed.notifyAll()
        }

        override fun onServiceConnected(name: ComponentName?, service: IBinder) {
            binder = service
            this.service = IKodiPluginService.Stub.asInterface(service)
            try {
                service.linkToDeath({
                    died.countDown()
                    finish("The add-on process stopped")
                }, 0)
            } catch (e: android.os.RemoteException) {
                died.countDown()
                finish("The add-on process stopped")
            }
            connected.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) = finish("The add-on process stopped")

        override fun onNullBinding(name: ComponentName?) {
            died.countDown()
            connected.countDown()
            finish("The add-on process is not isolated")
        }

        // Failures travel back as IllegalStateException, one of the few exception types Binder carries.
        override fun connect(host: String?, port: Int, timeoutMs: Int): ParcelFileDescriptor {
            check(!closed && host != null) { "No add-on is running" }
            try {
                val remote = if (KodiProtocol.isLoopback(host) && listeners.containsKey(port)) {
                    Socket().apply { connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 5000) }
                } else {
                    relay.connect(host, port, timeoutMs)
                }
                return handOver(remote)
            } catch (e: IOException) {
                throw IllegalStateException("${e.javaClass.simpleName}: ${e.message}")
            }
        }

        /** A socket pair end whose other end is relayed to [remote]. */
        private fun handOver(remote: Socket): ParcelFileDescriptor {
            val pair = try {
                ParcelFileDescriptor.createSocketPair()
            } catch (e: IOException) {
                remote.close()
                throw e
            }
            val mine = pair[0]
            try {
                relay.pump(remote, FileInputStream(mine.fileDescriptor), FileOutputStream(mine.fileDescriptor)) {
                    runCatching { Os.shutdown(mine.fileDescriptor, OsConstants.SHUT_RDWR) } // wakes the blocked read
                    mine.close()
                }
            } catch (e: IOException) {
                pair[1].close()
                throw e
            }
            return pair[1]
        }

        override fun listen(port: Int): Int {
            check(!closed && KodiProtocol.mayListen(port, listeners.size)) { "That port can't be used" }
            val server = ServerSocket()
            try {
                server.reuseAddress = true
                server.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 16)
            } catch (e: IOException) {
                server.close()
                throw IllegalStateException("${e.message}")
            }
            val actual = server.localPort
            listeners[actual] = server
            thread("kodi-accept") {
                while (!server.isClosed) {
                    runCatching {
                        handOver(server.accept()).use { service?.accepted(actual, it) }
                    }
                }
            }
            return actual
        }

        override fun unlisten(port: Int) {
            listeners.remove(port)?.close()
        }

        /** Oneway calls arrive one at a time and in order, so reading here keeps the run's output in order. */
        override fun emit(data: ParcelFileDescriptor) {
            try {
                val frame = ParcelFileDescriptor.AutoCloseInputStream(data).use { KodiProtocol.readFrame(it) }
                if (closed) return
                when (frame.header.optString("op")) {
                    "results" -> if (frame.payload.size <= MAX_RESULTS) {
                        results = String(frame.payload)
                    } else {
                        finish("The add-on returned too much data")
                    }
                    "changes" -> KodiProtocol.applyChanges(root, writable, frame.header, frame.payload)
                    "done" -> {
                        log = String(frame.payload).trim()
                        finish(null)
                    }
                    "failed" -> finish(String(frame.payload))
                }
                synchronized(changed) { changed.notifyAll() }
            } catch (e: Exception) {
                Log.w(TAG, "bad output from the add-on process: ${e.message}")
            }
        }

        override fun close() {
            synchronized(this) {
                if (closed) return
                closed = true
            }
            if (bound) runCatching { ctx.unbindService(this) }
            relay.close()
            listeners.values.forEach { runCatching { it.close() } }
            listeners.clear()
            // The slot is free once its process is gone: a new bind must not reach the old one.
            if (binder != null) runCatching { died.await(3, TimeUnit.SECONDS) }
            synchronized(busy) { busy[slot] = false }
            slots.release()
        }
    }

    private fun thread(name: String, block: () -> Unit) {
        Thread(block, name).apply { isDaemon = true }.start()
    }
}
