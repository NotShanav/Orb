package com.example.remote

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class RemoteServerStatus {
    data object Stopped : RemoteServerStatus()
    data object Starting : RemoteServerStatus()
    data class Running(
        val port: Int,
        val ipAddress: String?,
        val serviceName: String
    ) : RemoteServerStatus()
    data class Error(val message: String) : RemoteServerStatus()
}

object RemoteControlController {
    private const val TAG = "RemoteControlController"

    private val _status = MutableStateFlow<RemoteServerStatus>(RemoteServerStatus.Stopped)
    val status: StateFlow<RemoteServerStatus> = _status.asStateFlow()

    private val _lastConnectedClient = MutableStateFlow<String?>(null)
    val lastConnectedClient: StateFlow<String?> = _lastConnectedClient.asStateFlow()

    fun setStatus(newStatus: RemoteServerStatus) {
        _status.value = newStatus
    }

    fun recordClientActivity(clientIp: String) {
        _lastConnectedClient.value = clientIp
    }

    fun startServer(context: Context) {
        if (_status.value is RemoteServerStatus.Running || _status.value is RemoteServerStatus.Starting) {
            return
        }
        _status.value = RemoteServerStatus.Starting
        val intent = Intent(context, RemoteControlService::class.java).apply {
            action = RemoteControlService.ACTION_START
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start RemoteControlService", e)
            _status.value = RemoteServerStatus.Error("Unable to start LAN listener: ${e.message}")
        }
    }

    fun stopServer(context: Context) {
        val intent = Intent(context, RemoteControlService::class.java).apply {
            action = RemoteControlService.ACTION_STOP
        }
        try {
            context.startService(intent)
        } catch (_: Exception) {
            _status.value = RemoteServerStatus.Stopped
        }
    }
}
