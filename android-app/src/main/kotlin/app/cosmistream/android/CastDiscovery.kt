package app.cosmistream.android

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.net.InetAddress

/** The cast protocols the player can hand a stream to (no Google Play Services: both are spoken directly). */
internal enum class CastKind(val label: String, val defaultPort: Int, val serviceType: String) {
    CHROMECAST("Chromecast", 8009, "_googlecast._tcp."),
    FCAST("FCast", 46899, "_fcast._tcp.")
}

internal data class CastDevice(val name: String, val host: String, val port: Int, val kind: CastKind)

/**
 * mDNS / DNS-SD discovery of cast receivers on the local network through [NsdManager]. Holds a Wi-Fi multicast lock
 * while scanning (many devices drop multicast otherwise). Callbacks arrive on the main thread; call [stop] when done.
 */
internal class CastDiscovery(context: Context, private val kinds: List<CastKind>) {
    private val app = context.applicationContext
    private val nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val main = Handler(Looper.getMainLooper())
    private val found = LinkedHashMap<String, CastDevice>()
    private val pending = ArrayDeque<Pair<NsdServiceInfo, CastKind>>()
    private val listeners = ArrayList<NsdManager.DiscoveryListener>()
    private var resolving = false
    private var lock: WifiManager.MulticastLock? = null
    @Volatile private var stopped = false

    /** Called on the main thread whenever the device list grows. */
    var onChanged: ((List<CastDevice>) -> Unit)? = null

    val devices: List<CastDevice> get() = found.values.toList()

    fun start() {
        lock = runCatching {
            (app.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("cosmistream-cast").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        for (k in kinds) {
            val l = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onServiceFound(info: NsdServiceInfo) {
                    main.post { enqueue(info, k) }
                }
                override fun onServiceLost(info: NsdServiceInfo) {}
            }
            if (runCatching { nsd.discoverServices(k.serviceType, NsdManager.PROTOCOL_DNS_SD, l) }.isSuccess) listeners += l
        }
    }

    fun stop() {
        if (stopped) return
        stopped = true
        for (l in listeners) runCatching { nsd.stopServiceDiscovery(l) }
        listeners.clear()
        pending.clear()
        runCatching { lock?.release() }
        lock = null
        onChanged = null
    }

    private fun enqueue(info: NsdServiceInfo, kind: CastKind) {
        if (stopped) return
        pending.addLast(info to kind)
        resolveNext()
    }

    /** NsdManager resolves one service at a time before API 34 (FAILURE_ALREADY_ACTIVE otherwise), so queue them. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving || stopped) return
        val next = pending.removeFirstOrNull() ?: return
        val kind = next.second
        resolving = true
        val cb = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                main.post { resolving = false; resolveNext() }
            }
            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                main.post {
                    resolving = false
                    add(serviceInfo, kind)
                    resolveNext()
                }
            }
        }
        if (runCatching { nsd.resolveService(next.first, cb) }.isFailure) {
            resolving = false
            main.post { resolveNext() }
        }
    }

    @Suppress("DEPRECATION")
    private fun add(si: NsdServiceInfo, kind: CastKind) {
        if (stopped) return
        val addr: InetAddress? = if (Build.VERSION.SDK_INT >= 34) {
            si.hostAddresses.firstOrNull { it is Inet4Address } ?: si.hostAddresses.firstOrNull()
        } else {
            si.host
        }
        val host = addr?.hostAddress ?: return
        val fn = runCatching { si.attributes["fn"]?.let { String(it, Charsets.UTF_8) } }.getOrNull()
        val name = fn?.takeIf { it.isNotBlank() } ?: si.serviceName.orEmpty().ifBlank { host }
        val port = if (si.port > 0) si.port else kind.defaultPort
        val key = "${kind.name}|$host|$port"
        if (found.containsKey(key)) return
        found[key] = CastDevice(name, host, port, kind)
        onChanged?.invoke(devices)
    }
}
