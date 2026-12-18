package com.picosharedscreen.spatialsync.platform

import android.content.Context
import com.picosharedscreen.spatialsync.sync.HubClient
import com.picosharedscreen.spatialsync.sync.RoomFrameSolver
import com.picosharedscreen.spatialsync.sync.PlaneObservation
import com.picosharedscreen.spatialsync.sync.Vec3
import com.picosharedscreen.spatialsync.sync.activeScreenings
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.picosharedscreen.spatialsync.sync.DiscoveredCinemaRoom
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.SyncState
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Zero-configuration LAN Living Room Discovery Engine.
 *
 * Uses dual transport for maximum consumer Wi-Fi reliability:
 *   1. Android NSD (mDNS / Bonjour `_picocinema._tcp.`)
 *   2. Lightweight UDP LAN broadcast beacon (port 48487) for routers that filter mDNS
 *
 * Result: Partner B opens the app and sees "客厅影院 · 正在放映..." within ~2 seconds —
 * zero IP typing, zero UUID copying, zero external PC server needed!
 */
object LanCinemaDiscovery {
    private const val NSD_TYPE = "_picocinema._tcp."
    private const val UDP_PORT = 48487
    private const val ROOM_STALE_MS = 10_000L

    private val discoveredMap = ConcurrentHashMap<String, DiscoveredCinemaRoom>()
    private val advertising = AtomicBoolean(false)
    private val browsing = AtomicBoolean(false)

    private var appContext: Context? = null
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private val ioPool = Executors.newCachedThreadPool()
    private var beaconThread: Thread? = null
    private var listenerThread: Thread? = null
    @Volatile
    private var listenSocket: DatagramSocket? = null

    fun detectLocalLanIpv4(): String {
        val candidates = mutableListOf<String>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        // Prefer standard Wi-Fi / LAN private subnets over emulator virtual interfaces
                        if (iface.name.startsWith("wlan") || ip.startsWith("192.168.") || ip.startsWith("10.")) {
                            candidates.add(0, ip)
                        } else {
                            candidates.add(ip)
                        }
                    }
                }
            }
        }
        return candidates.firstOrNull() ?: "127.0.0.1"
    }

    fun startAdvertising(context: Context, port: Int) {
        val ctx = context.applicationContext
        appContext = ctx
        if (advertising.getAndSet(true)) return

        registerNsd(ctx, port)
        beaconThread = Thread({
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket().apply { broadcast = true }
                while (advertising.get()) {
                    val hostIp = detectLocalLanIpv4()
                    val payload = JSONObject().apply {
                        put("v", 1)
                        put("roomId", SyncState.roomId)
                        put("hostName", SyncState.deviceDisplayName)
                        put("hostIp", hostIp)
                        put("port", port)
                        put("participants", SyncState.roomParticipants.size.coerceAtLeast(1))
                        put("playing", SyncState.nativeVideoPlaying)
                    }.toString().toByteArray(Charsets.UTF_8)

                    val targets = buildBroadcastTargets(hostIp)
                    for (addr in targets) {
                        runCatching {
                            val pkt = DatagramPacket(payload, payload.size, addr, UDP_PORT)
                            sock.send(pkt)
                        }
                    }
                    Thread.sleep(2000L)
                }
            } catch (t: Throwable) {
                if (advertising.get()) {
                    Log.w(SYNC_TAG, "LAN_BEACON_WARN ${t.message}")
                }
            } finally {
                runCatching { sock?.close() }
            }
        }, "CinemaLanBeacon").apply {
            isDaemon = true
            start()
        }
        Log.i(SYNC_TAG, "LAN_DISCOVERY_ADVERTISE_START port=$port")
    }

    fun stopAdvertising() {
        if (!advertising.getAndSet(false)) return
        beaconThread?.interrupt()
        beaconThread = null
        val mgr = nsdManager
        val reg = registrationListener
        registrationListener = null
        if (mgr != null && reg != null) {
            runCatching { mgr.unregisterService(reg) }
        }
        Log.i(SYNC_TAG, "LAN_DISCOVERY_ADVERTISE_STOP")
    }

    fun startBrowsing(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (browsing.getAndSet(true)) return

        acquireMulticastLock(ctx)
        startNsdBrowse(ctx)
        listenerThread = Thread({
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 1500
                    bind(InetSocketAddress(UDP_PORT))
                }
                listenSocket = sock
                val buf = ByteArray(2048)
                while (browsing.get()) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        val text = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8)
                        val obj = runCatching { JSONObject(text) }.getOrNull() ?: continue
                        if (obj.optInt("v") != 1 || pkt.address !is Inet4Address) continue
                        val roomId = obj.optString("roomId", "")
                        val hostIp = pkt.address?.hostAddress.orEmpty()
                        val port = obj.optInt("port", 0)
                        if (roomId.length == 36 && hostIp.isNotBlank() && port in 1..65535) {
                            // Ignore self-broadcast when this device is running the embedded hub
                            val selfIp = detectLocalLanIpv4()
                            if (hostIp == selfIp && port == SyncState.embeddedHubPort) {
                                continue
                            }
                            val room = DiscoveredCinemaRoom(
                                roomId = roomId,
                                roomCode = obj.optString("roomCode", "0000"),
                                roomName = obj.optString("roomName", "客厅影院"),
                                hostName = obj.optString("hostName", "放映设备"),
                                movieTitle = obj.optString("movieTitle", "待选影片"),
                                hostIp = hostIp,
                                port = port,
                                participantCount = obj.optInt("participants", 1),
                                playing = obj.optBoolean("playing", false),
                                source = "LAN",
                                lastSeenMs = System.currentTimeMillis()
                            )
                            discoveredMap[room.endpointKey] = room
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                        pruneStaleRooms()
                    }
                }
            } catch (t: Throwable) {
                if (browsing.get()) {
                    Log.w(SYNC_TAG, "LAN_BROWSE_UDP_WARN ${t.message}")
                }
            } finally {
                runCatching { listenSocket?.close() }
                listenSocket = null
            }
        }, "CinemaLanBrowser").apply {
            isDaemon = true
            start()
        }
        Log.i(SYNC_TAG, "LAN_DISCOVERY_BROWSE_START")
    }

    /** Diagnostic: room ids of the beacon hints held, each with its age in milliseconds. */
    fun hintAges(): List<String> =
        discoveredMap.values.map { it.roomId.take(8) + ":" + (System.currentTimeMillis() - it.lastSeenMs) }

    fun stopBrowsing() {
        if (!browsing.getAndSet(false)) return
        runCatching { listenSocket?.close() }
        listenSocket = null
        listenerThread?.interrupt()
        listenerThread = null
        val mgr = nsdManager
        val disc = discoveryListener
        discoveryListener = null
        if (mgr != null && disc != null) {
            runCatching { mgr.stopServiceDiscovery(disc) }
        }
        releaseMulticastLock()
        Log.i(SYNC_TAG, "LAN_DISCOVERY_BROWSE_STOP")
    }

    // A beacon is only an address hint. Check the sender's current window before switching roles.
    suspend fun checkNearby(
        self: String, planes: List<PlaneObservation>, eye: Vec3
    ): Pair<List<DiscoveredCinemaRoom>, Set<String>> = coroutineScope {
        pruneStaleRooms()
        val hints = discoveredMap.values.filter { it.roomId != self }.take(12)
        val confirmed = hints.map { hint ->
            async {
                HubClient(hint.hostIp, hint.port, "").fetchRooms()
                    .firstOrNull { it.roomId == hint.roomId && it.open }
            }
        }.awaitAll().filterNotNull()
        // mDNS may only report a service once.
        mergeHubDiscoveredRooms(confirmed)
        val active = activeScreenings(self, confirmed).sortedBy { it.roomId }
        val matches = if (active.size < 2 || planes.isEmpty()) emptySet() else active.map { film ->
            async {
                val client = HubClient(film.hostIp, film.port, film.roomId)
                val window = client.fetchWindow() ?: return@async null
                if (!window.open) return@async null
                val signature = if (window.hasReferenceField) window.reference else client.fetchAnchor()
                if (signature != null && RoomFrameSolver.matchReferenceFrame(planes, signature, eye) != null)
                    film.roomId else null
            }
        }.awaitAll().filterNotNull().toSet()
        active to matches
    }

    private fun mergeHubDiscoveredRooms(hubRooms: List<DiscoveredCinemaRoom>) {
        val now = System.currentTimeMillis()
        for (r in hubRooms) {
            discoveredMap[r.endpointKey] = r.copy(lastSeenMs = now)
        }
        pruneStaleRooms()
    }

    private fun pruneStaleRooms() {
        val now = System.currentTimeMillis()
        for ((key, hint) in discoveredMap) {
            if (now - hint.lastSeenMs > ROOM_STALE_MS) discoveredMap.remove(key, hint)
        }
    }

    private fun registerNsd(ctx: Context, port: Int) {
        runCatching {
            val mgr = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = mgr
            val info = NsdServiceInfo().apply {
                serviceName = "PicoCinema-${SyncState.roomId.take(8)}"
                serviceType = NSD_TYPE
                setPort(port)
                setAttribute("roomId", SyncState.roomId)
                setAttribute("hostName", SyncState.deviceDisplayName)
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                    Log.i(SYNC_TAG, "NSD_REGISTERED name=${serviceInfo.serviceName} port=$port")
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.w(SYNC_TAG, "NSD_REG_FAILED code=$errorCode")
                }

                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            }
            registrationListener = listener
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            Log.w(SYNC_TAG, "NSD_REG_WARN ${it.message}")
        }
    }

    private fun startNsdBrowse(ctx: Context) {
        runCatching {
            val mgr = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = mgr
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Log.w(SYNC_TAG, "NSD_DISCOVERY_START_FAIL code=$errorCode")
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (!serviceInfo.serviceType.contains("picocinema")) return
                    resolveNsdService(mgr, serviceInfo)
                }
            }
            discoveryListener = listener
            mgr.discoverServices(NSD_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            Log.w(SYNC_TAG, "NSD_BROWSE_WARN ${it.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNsdService(mgr: NsdManager, serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                mgr.registerServiceInfoCallback(
                    serviceInfo,
                    ioPool,
                    object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                        override fun onServiceLost() {}
                        override fun onServiceInfoCallbackUnregistered() {}
                        override fun onServiceUpdated(info: NsdServiceInfo) {
                            handleResolvedNsd(info)
                            runCatching { mgr.unregisterServiceInfoCallback(this) }
                        }
                    }
                )
            }
        } else {
            runCatching {
                mgr.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            handleResolvedNsd(info)
                        }
                    }
                )
            }
        }
    }

    private fun handleResolvedNsd(info: NsdServiceInfo) {
        val hostAddr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress
        } else {
            @Suppress("DEPRECATION")
            info.host?.hostAddress
        } ?: return
        val port = info.port
        if (port !in 1..65535) return
        val attrs = info.attributes
        val roomId = attrs["roomId"]?.toString(Charsets.UTF_8).orEmpty()
        val roomCode = attrs["roomCode"]?.toString(Charsets.UTF_8).orEmpty()
        val roomName = attrs["roomName"]?.toString(Charsets.UTF_8).orEmpty().ifBlank { "客厅影院" }
        val hostName = attrs["hostName"]?.toString(Charsets.UTF_8).orEmpty().ifBlank { "放映设备" }
        if (roomId.length != 36) return
        val selfIp = detectLocalLanIpv4()
        if (hostAddr == selfIp && port == SyncState.embeddedHubPort) return

        val room = DiscoveredCinemaRoom(
            roomId = roomId,
            roomCode = roomCode,
            roomName = roomName,
            hostName = hostName,
            movieTitle = "客厅影院放映中",
            hostIp = hostAddr,
            port = port,
            source = "mDNS",
            lastSeenMs = System.currentTimeMillis()
        )
        discoveredMap[room.endpointKey] = room
        Log.i(SYNC_TAG, "NSD_FOUND room=$roomCode host=$hostAddr:$port")
    }

    private fun buildBroadcastTargets(localIp: String): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        runCatching { out.add(InetAddress.getByName("255.255.255.255")) }
        val parts = localIp.split(".")
        if (parts.size == 4) {
            runCatching { out.add(InetAddress.getByName("${parts[0]}.${parts[1]}.${parts[2]}.255")) }
        }
        return out.toList()
    }

    private fun acquireMulticastLock(ctx: Context) {
        runCatching {
            val wm = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            if (multicastLock == null) {
                multicastLock = wm.createMulticastLock("PicoLivingCinemaDiscovery").apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) multicastLock?.acquire()
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
    }
}
