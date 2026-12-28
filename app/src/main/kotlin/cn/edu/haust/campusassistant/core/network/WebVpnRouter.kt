package cn.edu.haust.campusassistant.core.network

import java.net.URI
import java.util.Locale

enum class RouteMode { AUTO, DIRECT, WEBVPN }

enum class CampusService(internal val directHost: String, internal val webVpnHost: String) {
    CAS("cas.haust.edu.cn", "cas-haust-edu-cn-s.haust.edu.cn"),
    EAMS("jwgl.haust.edu.cn", "jwgl-haust-edu-cn-s.haust.edu.cn"),
    PORTAL("i.haust.edu.cn", "i-haust-edu-cn-s.haust.edu.cn"),
    JWC("jwc.haust.edu.cn", "jwc-haust-edu-cn-s.haust.edu.cn"),
}

class WebVpnRouter {
    fun resolveUrl(service: CampusService, path: String, mode: RouteMode = RouteMode.AUTO): String {
        val relative = URI(path)
        require(!relative.isAbsolute && !path.startsWith("//")) { "Expected a service-relative path" }
        val host = if (mode == RouteMode.WEBVPN) service.webVpnHost else service.directHost
        val target = if (path.startsWith('/')) path else "/$path"
        return "https://$host$target"
    }

    fun toWebVpnUrl(directUrl: String): String = remap(directUrl, RouteMode.WEBVPN)

    fun toDirectUrl(webVpnUrl: String): String = remap(webVpnUrl, RouteMode.DIRECT)

    fun isAllowedSchoolHost(host: String?): Boolean =
        host.equals("haust.edu.cn", ignoreCase = true) || isSubdomain(host, "haust.edu.cn")

    fun isAllowedAuthHost(host: String?): Boolean =
        isAllowedSchoolHost(host) || isSubdomain(host, "chaoxing.com") ||
            host.equals("h5cloud.17wanxiao.com", ignoreCase = true)

    internal fun isAllowedAuthUrl(url: String): Boolean {
        val uri = parseUri(url) ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && uri.rawUserInfo == null && isAllowedAuthHost(uri.host)
    }

    private fun remap(url: String, mode: RouteMode): String {
        val uri = parseUri(url) ?: return url
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if ((scheme != "http" && scheme != "https") || uri.rawUserInfo != null) return url
        val service = CampusService.entries.firstOrNull {
            uri.host.equals(it.directHost, ignoreCase = true) ||
                uri.host.equals(it.webVpnHost, ignoreCase = true)
        } ?: return url
        val host = if (mode == RouteMode.WEBVPN) service.webVpnHost else service.directHost
        return buildString {
            append("https://").append(host)
            if (uri.port != -1 && !(scheme == "http" && uri.port == 80)) append(':').append(uri.port)
            append(uri.rawPath)
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        }
    }

    private fun isSubdomain(host: String?, domain: String): Boolean =
        host != null && host.endsWith(".$domain", ignoreCase = true) && dnsHost.matches(host)

    private companion object {
        val dnsHost = Regex("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*", RegexOption.IGNORE_CASE)
    }
}

internal fun parseUri(url: String): URI? = try {
    URI.create(url)
} catch (_: IllegalArgumentException) {
    null
}
