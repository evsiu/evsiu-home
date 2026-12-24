package com.evsiu.home.core

/** What `GET <server>/api/app/android/latest` says about the newest APK on the NAS (see docs/app-updates.md). */
data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val sha256: String,
    val size: Long,
    /** absolute URL on the configured server */
    val url: String,
    val minSdk: Int?,
    val packageName: String?,
)

/** Pure update logic: parsing the server's answer, version compare, throttle, integrity check. No Android APIs. */
object AppUpdate {
    /** at most one automatic check per ~6 h (the TV app is resumed many times a day) */
    const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000

    sealed class Parsed {
        data class Ok(val info: UpdateInfo) : Parsed()
        data class Bad(val reason: String) : Parsed()
    }

    private val HEX64 = Regex("^[0-9a-fA-F]{64}$")

    /**
     * The server's JSON → [UpdateInfo]. The download URL is resolved against [base] and must stay on that server:
     * the answer never sends the app to another host, whatever it says.
     */
    fun parse(base: String, body: String): Parsed {
        val o = try {
            Json.parse(body).obj()
        } catch (_: IllegalArgumentException) {
            null
        } ?: return Parsed.Bad("not JSON")
        val code = o.num("versionCode")?.toLong() ?: return Parsed.Bad("no versionCode")
        if (code <= 0) return Parsed.Bad("bad versionCode")
        val sha = o.str("sha256") ?: return Parsed.Bad("no sha256")
        if (!HEX64.matches(sha)) return Parsed.Bad("bad sha256")
        val size = o.num("size")?.toLong() ?: return Parsed.Bad("no size")
        if (size <= 0) return Parsed.Bad("bad size")
        val url = resolveUrl(base, o.str("url") ?: "") ?: return Parsed.Bad("bad url")
        return Parsed.Ok(
            UpdateInfo(
                versionCode = code,
                versionName = o.str("versionName")?.takeIf { it.isNotBlank() } ?: code.toString(),
                sha256 = sha.lowercase(),
                size = size,
                url = url,
                minSdk = o.num("minSdk")?.toInt(),
                packageName = o.str("package"),
            ),
        )
    }

    /** "/get/x.apk" → base + path; an absolute URL only when it is on the same origin as [base]; anything else → null */
    fun resolveUrl(base: String, url: String): String? {
        val b = ServerCheck.normalize(base) ?: return null
        if (url.startsWith("/") && !url.startsWith("//")) return b + url
        return if (ServerCheck.sameOrigin(b, url)) url else null
    }

    /**
     * What people see of a version name: the release number, the same on every device ("0.18.8"). Builds between releases add a
     * build number ("0.18.8-381"), which only logs show. Names from before 24 Dec 2026 ("0.1.0-main.374") say nothing: "".
     */
    fun shownVersion(name: String): String =
        name.substringBefore('-').takeIf { Regex("""\d+\.\d+\.\d+""").matches(it) && it != "0.1.0" } ?: ""

    /** the version to name in an offer, "" when the number people see stays the same (a build between two releases) */
    fun offeredVersion(offered: String, installed: String): String = shownVersion(offered).takeIf { it != shownVersion(installed) } ?: ""

    fun isNewer(remoteVersionCode: Long, installedVersionCode: Long): Boolean = remoteVersionCode > installedVersionCode

    /**
     * Should the app offer this build? Newer than what is installed, installable on this device (minSdk), and the same
     * application id (a debug build, `.debug`, must not be "updated" into the release package next to it).
     */
    fun isOfferable(info: UpdateInfo, installedVersionCode: Long, installedPackage: String, deviceSdk: Int): Boolean =
        isNewer(info.versionCode, installedVersionCode) &&
            (info.minSdk == null || info.minSdk <= deviceSdk) &&
            (info.packageName == null || info.packageName == installedPackage)

    /** [force] = the user asked ("Check for updates"). A clock that went backwards counts as due. */
    fun shouldCheck(nowMs: Long, lastCheckMs: Long, force: Boolean, intervalMs: Long = CHECK_INTERVAL_MS): Boolean =
        force || lastCheckMs <= 0L || nowMs < lastCheckMs || nowMs - lastCheckMs >= intervalMs

    sealed class Verify {
        data object Ok : Verify()
        data class Bad(val reason: String) : Verify()
    }

    /** the downloaded file must be exactly the size and hash the server announced */
    fun verify(expectedSize: Long, expectedSha256: String, actualSize: Long, actualSha256: String): Verify = when {
        actualSize != expectedSize -> Verify.Bad("size $actualSize, expected $expectedSize")
        !actualSha256.equals(expectedSha256, ignoreCase = true) -> Verify.Bad("checksum mismatch")
        else -> Verify.Ok
    }

    fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 0xf])
        }
        return sb.toString()
    }

    /** 0..100, or -1 while the total is unknown */
    fun percent(done: Long, total: Long): Int = if (total <= 0) -1 else (done * 100 / total).toInt().coerceIn(0, 100)
}
