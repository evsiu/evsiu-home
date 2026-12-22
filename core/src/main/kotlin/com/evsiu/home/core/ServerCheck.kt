package com.evsiu.home.core

/** The address of the evsiu Media server, as typed or as another address on it. */
object ServerCheck {
    /**
     * "192.168.1.20:8095" → "http://192.168.1.20:8095"; "media.evsiu.com" → "https://media.evsiu.com";
     * trailing slashes and paths are dropped (the web app lives at the root). Returns null when it can't be an address.
     */
    fun normalize(input: String): String? {
        var s = input.trim()
        if (s.isEmpty()) return null
        if (s.contains(' ')) return null
        val hasScheme = s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)
        if (!hasScheme) {
            val hostPart = s.substringBefore('/').substringBefore(':')
            // bare IPs, .local/.lan names and single-label hosts are on the LAN and served over plain HTTP (:8095);
            // a dotted public-looking name is most likely the NPM-fronted HTTPS name
            val lan = isIpv4(hostPart) || hostPart.endsWith(".local") || hostPart.endsWith(".lan") || hostPart.endsWith(".home.arpa") || !hostPart.contains('.')
            s = (if (lan) "http://" else "https://") + s
        }
        var scheme = s.substringBefore("://").lowercase()
        val rest = s.substringAfter("://")
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isEmpty() || authority.contains('@')) return null
        val host = authority.substringBefore(':')
        val port = if (authority.contains(':')) authority.substringAfter(':') else ""
        if (host.isEmpty() || !host.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        if (port.isNotEmpty() && (port.toIntOrNull() == null || port.toInt() !in 1..65535)) return null
        // the public name is always HTTPS (NPM answers plain HTTP with a 301 that HttpURLConnection won't follow across schemes)
        if (host.lowercase().endsWith(".evsiu.com") && port.isEmpty()) scheme = "https"
        return "$scheme://${host.lowercase()}${if (port.isNotEmpty()) ":$port" else ""}"
    }

    fun isIpv4(h: String): Boolean {
        val p = h.split('.')
        return p.size == 4 && p.all { it.toIntOrNull()?.let { n -> n in 0..255 && it == n.toString() } == true }
    }

    /** is [url] on the server [base]? (an update is only ever downloaded from there) */
    fun sameOrigin(base: String, url: String): Boolean {
        val b = normalize(base) ?: return false
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
        val u = normalize(url.substringBefore('#').substringBefore('?')) ?: return false
        return u == b
    }
}
