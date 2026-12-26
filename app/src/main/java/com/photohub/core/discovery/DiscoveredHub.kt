package com.photohub.core.discovery

import kotlinx.serialization.Serializable

@Serializable
data class DiscoveredHub(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val lastSeenTimestamp: Long = System.currentTimeMillis()
) {
    val baseUrl: String
        get() = "http://$host:$port"

    val qrConnectionUrl: String
        get() = "photohub://connect?ip=$host&port=$port&name=${java.net.URLEncoder.encode(name, "UTF-8")}"

    companion object {
        fun fromQrUrl(url: String): DiscoveredHub? {
            return try {
                val uri = android.net.Uri.parse(url)
                if (uri.scheme != "photohub" || uri.host != "connect") return null
                val ip = uri.getQueryParameter("ip") ?: return null
                val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 8989
                val name = uri.getQueryParameter("name") ?: "PhotoHub Tablet"
                DiscoveredHub(
                    id = "$ip:$port",
                    name = java.net.URLDecoder.decode(name, "UTF-8"),
                    host = ip,
                    port = port
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
