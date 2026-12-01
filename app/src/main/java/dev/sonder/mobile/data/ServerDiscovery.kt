package dev.sonder.mobile.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class DiscoveredServer(
    val serviceName: String,
    val displayName: String,
    val host: String,
    val port: Int,
    val fingerprintPrefix: String?,
)

/**
 * Discovers Sonder Desktop servers advertised over mDNS (`_sonder._tcp.`).
 */
class ServerDiscovery(private val context: Context) {

    @Suppress("DEPRECATION")
    fun discover(): Flow<List<DiscoveredServer>> = callbackFlow {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsdManager == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val found = linkedMapOf<String, DiscoveredServer>()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { nsdManager.stopServiceDiscovery(this) }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { nsdManager.stopServiceDiscovery(this) }
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_sonder._tcp")) return
                nsdManager.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            val attrs = info.attributes
                            val nameAttr = attrs["name"]?.decodeToString()?.takeIf { it.isNotBlank() }
                            val fpAttr = attrs["fp"]?.decodeToString()?.takeIf { it.isNotBlank() }
                            val entry = DiscoveredServer(
                                serviceName = info.serviceName,
                                displayName = nameAttr ?: info.serviceName,
                                host = host,
                                port = info.port,
                                fingerprintPrefix = fpAttr,
                            )
                            synchronized(found) {
                                found[info.serviceName] = entry
                                trySend(found.values.toList())
                            }
                        }
                    },
                )
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                synchronized(found) {
                    found.remove(serviceInfo.serviceName)
                    trySend(found.values.toList())
                }
            }
        }

        runCatching {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }

        awaitClose {
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
    }

    companion object {
        const val SERVICE_TYPE = "_sonder._tcp."
    }
}
