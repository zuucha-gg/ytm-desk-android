package app.ytmdesk.android.core

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

internal object ProxyConfig {
    @Volatile
    var currentProxyUrl: String = ""

    fun validate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme !in setOf("http", "https", "socks", "socks4", "socks5")) return null
        val host = uri.host?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val port = when {
            uri.port in 1..65535 -> uri.port
            scheme == "https" -> 443
            scheme.startsWith("socks") -> 1080
            else -> 8080
        }
        return "$scheme://$host:$port"
    }

    fun resolveProxy(uri: URI?): Proxy {
        val host = uri?.host?.lowercase().orEmpty()
        if (host.isEmpty() || isLocalHost(host)) return Proxy.NO_PROXY
        val normalized = validate(currentProxyUrl).orEmpty()
        if (normalized.isEmpty()) return Proxy.NO_PROXY
        val parsed = runCatching { URI(normalized) }.getOrNull() ?: return Proxy.NO_PROXY
        val proxyHost = parsed.host ?: return Proxy.NO_PROXY
        val port = parsed.port.takeIf { it in 1..65535 } ?: return Proxy.NO_PROXY
        val type = if (parsed.scheme?.lowercase()?.startsWith("socks") == true) Proxy.Type.SOCKS else Proxy.Type.HTTP
        return Proxy(type, InetSocketAddress.createUnresolved(proxyHost, port))
    }

    private fun isLocalHost(host: String): Boolean {
        val clean = host.trim('[', ']')
        if (clean == "localhost" || clean == "127.0.0.1" || clean == "::1" || clean == "10.0.2.2") return true
        if (clean.startsWith("192.168.") || clean.startsWith("10.")) return true
        if (clean.startsWith("172.")) {
            val second = clean.removePrefix("172.").substringBefore('.').toIntOrNull()
            if (second != null && second in 16..31) return true
        }
        return false
    }

    val selector: ProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = listOf(resolveProxy(uri))
        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
    }
}
