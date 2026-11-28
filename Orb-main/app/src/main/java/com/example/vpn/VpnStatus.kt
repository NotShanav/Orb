package com.example.vpn

sealed class VpnStatus {
    data object Disconnected : VpnStatus()
    data object Connecting : VpnStatus()
    data class Active(
        val isolatedPackageCount: Int,
        val packages: Set<String>
    ) : VpnStatus()
    data object Disconnecting : VpnStatus()
    data class Error(val message: String) : VpnStatus()

    val isActive: Boolean
        get() = this is Active

    val isTransitioning: Boolean
        get() = this is Connecting || this is Disconnecting
}
