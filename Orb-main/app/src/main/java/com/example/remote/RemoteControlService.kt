package com.example.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppSettingsRepository
import com.example.vpn.OrbVpnController
import com.example.vpn.VpnStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

class RemoteControlService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + Job())
    private val auth = RemoteControlAuth()

    @Volatile
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var registeredServiceName: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopListener()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                startListener()
            }
        }
        return START_STICKY
    }

    private fun startListener() {
        if (acceptJob?.isActive == true && serverSocket != null) return

        val socket = try {
            ServerSocket(PREFERRED_PORT)
        } catch (_: Exception) {
            try {
                ServerSocket(0)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to open LAN ServerSocket", e)
                RemoteControlController.setStatus(
                    RemoteServerStatus.Error("Could not open local Wi-Fi port: ${e.message}")
                )
                stopSelf()
                return
            }
        }

        serverSocket = socket
        val boundPort = socket.localPort
        val ip = resolveLocalLanIpAddress()

        startForegroundNotification(ip, boundPort)
        registerNsdService(boundPort)

        RemoteControlController.setStatus(
            RemoteServerStatus.Running(
                port = boundPort,
                ipAddress = ip,
                serviceName = SERVICE_NAME
            )
        )

        acceptJob = serviceScope.launch {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    launch { handleClient(client) }
                } catch (e: Exception) {
                    if (isActive && !socket.isClosed) {
                        Log.w(TAG, "Socket accept error: ${e.message}")
                    }
                }
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            try {
                socket.soTimeout = CLIENT_TIMEOUT_MS
                val remoteAddr = socket.inetAddress
                if (!RemoteControlAuth.isPrivateOrLoopbackLanAddress(remoteAddr)) {
                    writeJsonResponse(
                        socket.getOutputStream(),
                        403,
                        "Forbidden",
                        JSONObject().put("error", "Non-LAN clients are rejected.")
                    )
                    return
                }

                val input = BufferedInputStream(socket.getInputStream())
                val request = parseHttpRequest(input) ?: run {
                    writeJsonResponse(
                        socket.getOutputStream(),
                        400,
                        "Bad Request",
                        JSONObject().put("error", "Malformed HTTP request.")
                    )
                    return
                }

                val path = request.path.substringBefore('?')
                val out = socket.getOutputStream()

                if (request.method == "GET" && path == "/api/ping") {
                    writeJsonResponse(
                        out,
                        200,
                        "OK",
                        JSONObject()
                            .put("app", "Offline Orb")
                            .put("protocol", 1)
                            .put("service", registeredServiceName ?: SERVICE_NAME)
                    )
                    return
                }

                val repo = AppSettingsRepository.getInstance(applicationContext)
                if (!repo.remoteControlEnabledFlow.value) {
                    writeJsonResponse(
                        out,
                        503,
                        "Service Unavailable",
                        JSONObject().put("error", "Desktop remote control is turned off on phone.")
                    )
                    return
                }

                val authResult = auth.verifyRequest(
                    secretHex = repo.remotePairingSecretFlow.value,
                    method = request.method,
                    path = path,
                    timestampHeader = request.headers["x-orb-timestamp"],
                    nonceHeader = request.headers["x-orb-nonce"],
                    signatureHeader = request.headers["x-orb-signature"],
                    body = request.body
                )

                if (authResult is RemoteControlAuth.AuthResult.Rejected) {
                    writeJsonResponse(
                        out,
                        401,
                        "Unauthorized",
                        JSONObject().put("error", authResult.reason)
                    )
                    return
                }

                remoteAddr?.hostAddress?.let { RemoteControlController.recordClientActivity(it) }

                when {
                    request.method == "GET" && path == "/api/status" -> {
                        writeJsonResponse(out, 200, "OK", buildStatusJson(repo))
                    }
                    request.method == "POST" && path == "/api/enable" -> {
                        handleEnableRequest(out, repo, request.body)
                    }
                    request.method == "POST" && path == "/api/disable" -> {
                        handleDisableRequest(out, repo)
                    }
                    request.method == "POST" && path == "/api/toggle" -> {
                        val current = OrbVpnController.status.value
                        if (current is VpnStatus.Active || current is VpnStatus.Connecting) {
                            handleDisableRequest(out, repo)
                        } else {
                            handleEnableRequest(out, repo, request.body)
                        }
                    }
                    else -> {
                        writeJsonResponse(
                            out,
                            404,
                            "Not Found",
                            JSONObject().put("error", "Unknown endpoint.")
                        )
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Client handler ended: ${e.message}")
            }
        }
    }

    private fun handleEnableRequest(out: OutputStream, repo: AppSettingsRepository, body: String) {
        val packages = repo.blockedPackagesFlow.value
        if (packages.isEmpty()) {
            writeJsonResponse(
                out,
                409,
                "Conflict",
                buildStatusJson(repo).put("error", "No apps are selected for isolation on the phone.")
            )
            return
        }

        if (VpnService.prepare(applicationContext) != null) {
            writeJsonResponse(
                out,
                409,
                "Conflict",
                buildStatusJson(repo).put(
                    "error",
                    "Android VPN consent has not been granted yet. Tap the orb once on your phone to authorize."
                )
            )
            return
        }

        if (body.isNotBlank()) {
            try {
                val json = JSONObject(body)
                if (json.has("durationSeconds") && !repo.isCurrentlyRigidLocked()) {
                    val requestedSec = json.optLong("durationSeconds", -1L)
                    if (requestedSec >= 5L) {
                        repo.setTimerEnabled(true)
                        repo.setTimerDurationSeconds(requestedSec)
                    }
                }
            } catch (_: Exception) {
                writeJsonResponse(
                    out,
                    400,
                    "Bad Request",
                    JSONObject().put("error", "Invalid JSON body.")
                )
                return
            }
        }

        OrbVpnController.startVpn(applicationContext, packages)
        writeJsonResponse(
            out,
            200,
            "OK",
            buildStatusJson(repo).put("message", "Isolation activation requested.")
        )
    }

    private fun handleDisableRequest(out: OutputStream, repo: AppSettingsRepository) {
        val allowMasterKey = repo.remoteMasterKeyEnabledFlow.value
        if (OrbVpnController.isRigidLocked(applicationContext) && !allowMasterKey) {
            writeJsonResponse(
                out,
                423,
                "Locked",
                buildStatusJson(repo).put(
                    "error",
                    "Phone is locked in Rigid Mode. Enable 'Desktop Master Key' in phone Settings to allow remote unlock."
                )
            )
            return
        }

        if (allowMasterKey && repo.isCurrentlyRigidLocked()) {
            repo.clearTimerSession()
        }

        OrbVpnController.stopVpn(applicationContext, force = allowMasterKey)
        writeJsonResponse(
            out,
            200,
            "OK",
            buildStatusJson(repo).put("message", "Network restoration requested.")
        )
    }

    private fun buildStatusJson(repo: AppSettingsRepository): JSONObject {
        val status = OrbVpnController.status.value
        val statusLabel = when (status) {
            is VpnStatus.Active -> "ACTIVE"
            is VpnStatus.Connecting -> "CONNECTING"
            is VpnStatus.Disconnecting -> "DISCONNECTING"
            is VpnStatus.Disconnected -> "DISCONNECTED"
            is VpnStatus.Error -> "ERROR"
        }
        val expiryMs = repo.sessionExpiryEpochMsFlow.value
        val remainingSec = if (expiryMs > System.currentTimeMillis()) {
            (expiryMs - System.currentTimeMillis()) / 1000L
        } else {
            0L
        }
        val pkgsArray = JSONArray()
        repo.blockedPackagesFlow.value.forEach { pkgsArray.put(it) }

        return JSONObject()
            .put("vpnStatus", statusLabel)
            .put("active", status is VpnStatus.Active)
            .put("connecting", status is VpnStatus.Connecting)
            .put("errorMessage", (status as? VpnStatus.Error)?.message ?: "")
            .put("blockedCount", repo.blockedPackagesFlow.value.size)
            .put("blockedPackages", pkgsArray)
            .put("packetsDropped", OrbVpnController.packetsDropped.value)
            .put("timerEnabled", repo.isTimerEnabledFlow.value)
            .put("timerDurationSeconds", repo.timerDurationSecondsFlow.value)
            .put("timerRemainingSeconds", remainingSec)
            .put("rigidLocked", OrbVpnController.isRigidLocked(applicationContext))
            .put("masterKeyEnabled", repo.remoteMasterKeyEnabledFlow.value)
            .put("vpnConsentReady", VpnService.prepare(applicationContext) == null)
    }

    private fun registerNsdService(port: Int) {
        unregisterNsdService()
        try {
            val manager = getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = manager
            val info = NsdServiceInfo().apply {
                serviceName = SERVICE_NAME
                serviceType = SERVICE_TYPE
                setPort(port)
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(nsdServiceInfo: NsdServiceInfo) {
                    registeredServiceName = nsdServiceInfo.serviceName
                    val ip = resolveLocalLanIpAddress()
                    RemoteControlController.setStatus(
                        RemoteServerStatus.Running(
                            port = port,
                            ipAddress = ip,
                            serviceName = nsdServiceInfo.serviceName
                        )
                    )
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "NSD registration failed: $errorCode")
                }

                override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                    registeredServiceName = null
                }

                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "NSD unregistration failed: $errorCode")
                }
            }
            registrationListener = listener
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "Could not register NSD mDNS service: ${e.message}")
        }
    }

    private fun unregisterNsdService() {
        try {
            val listener = registrationListener
            val manager = nsdManager
            if (listener != null && manager != null) {
                manager.unregisterService(listener)
            }
        } catch (_: Exception) {
        } finally {
            registrationListener = null
            registeredServiceName = null
        }
    }

    private fun stopListener() {
        unregisterNsdService()
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        } finally {
            serverSocket = null
        }
        RemoteControlController.setStatus(RemoteServerStatus.Stopped)
    }

    override fun onDestroy() {
        stopListener()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun resolveLocalLanIpAddress(): String? {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                val activeNet = cm.activeNetwork
                val caps = cm.getNetworkCapabilities(activeNet)
                if (activeNet != null && caps != null &&
                    (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
                ) {
                    val linkProps = cm.getLinkProperties(activeNet)
                    val addr = linkProps?.linkAddresses
                        ?.map { it.address }
                        ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    if (addr != null) return addr.hostAddress
                }
            }
        } catch (_: Exception) {
        }

        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { !it.isLoopback && it.isUp && !it.name.startsWith("tun") }
                ?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    private fun startForegroundNotification(ip: String?, port: Int) {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val endpointText = if (ip != null) "$ip:$port" else "Port $port (Wi-Fi LAN)"
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Offline Orb Desktop Handler Ready")
            .setContentText("Listening on $endpointText")
            .setSmallIcon(R.drawable.ic_stat_orb)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Desktop Handler LAN Listener",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Allows your paired Windows laptop on the same Wi-Fi to toggle Offline Orb"
                setShowBadge(false)
                enableVibration(false)
                enableLights(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private data class ParsedRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String
    )

    private fun parseHttpRequest(input: BufferedInputStream): ParsedRequest? {
        val headerBuffer = ByteArrayOutputStream()
        var matchState = 0
        while (headerBuffer.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBuffer.write(b)
            matchState = when {
                matchState == 0 && b == '\r'.code -> 1
                matchState == 1 && b == '\n'.code -> 2
                matchState == 2 && b == '\r'.code -> 3
                matchState == 3 && b == '\n'.code -> break
                b == '\r'.code -> 1
                else -> 0
            }
        }
        val rawHeaders = headerBuffer.toString(StandardCharsets.UTF_8.name())
        val lines = rawHeaders.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val requestParts = lines[0].split(" ")
        if (requestParts.size < 2) return null
        val method = requestParts[0].uppercase()
        val path = requestParts[1]

        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val colon = lines[i].indexOf(':')
            if (colon > 0) {
                val key = lines[i].substring(0, colon).trim().lowercase()
                val value = lines[i].substring(colon + 1).trim()
                headers[key] = value
            }
        }

        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
        val body = if (contentLength > 0) {
            val bytes = ByteArray(contentLength)
            var totalRead = 0
            while (totalRead < contentLength) {
                val n = input.read(bytes, totalRead, contentLength - totalRead)
                if (n <= 0) break
                totalRead += n
            }
            String(bytes, 0, totalRead, StandardCharsets.UTF_8)
        } else {
            ""
        }

        return ParsedRequest(method, path, headers, body)
    }

    private fun writeJsonResponse(
        out: OutputStream,
        code: Int,
        reason: String,
        json: JSONObject
    ) {
        val payload = json.toString().toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(payload.size).append("\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        out.write(header)
        out.write(payload)
        out.flush()
    }

    companion object {
        private const val TAG = "RemoteControlService"
        const val ACTION_START = "com.example.remote.ACTION_START"
        const val ACTION_STOP = "com.example.remote.ACTION_STOP"
        const val PREFERRED_PORT = 8765
        const val SERVICE_TYPE = "_offlineorb._tcp."
        const val SERVICE_NAME = "OfflineOrbPhone"
        private const val CHANNEL_ID = "offline_orb_remote_channel"
        private const val NOTIFICATION_ID = 4045
        private const val CLIENT_TIMEOUT_MS = 4000
        private const val MAX_HEADER_BYTES = 8192
        private const val MAX_BODY_BYTES = 8192
    }
}
