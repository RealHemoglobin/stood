package com.quantizity.stoodKeyboard.domain.translation

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

enum class NetworkStatus {
    NO_CONNECTION,
    CELLULAR_ONLY,
    WIFI,
}

fun interface NetworkStatusProvider {
    fun getNetworkStatus(): NetworkStatus
}

class AndroidNetworkStatusProvider(
    private val context: Context,
) : NetworkStatusProvider {

    override fun getNetworkStatus(): NetworkStatus {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkStatus.NO_CONNECTION
        val activeNetwork = cm.activeNetwork ?: return NetworkStatus.NO_CONNECTION
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return NetworkStatus.NO_CONNECTION
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NetworkStatus.NO_CONNECTION
        }
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkStatus.WIFI
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkStatus.CELLULAR_ONLY
            else -> NetworkStatus.WIFI
        }
    }
}
