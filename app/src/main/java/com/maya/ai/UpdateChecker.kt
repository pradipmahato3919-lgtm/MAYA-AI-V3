package com.maya.ai

import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

internal object UpdateChecker {
    data class Release(
        val version: String,
        val url: String,
        val apkUrl: String?,
        val sha256: String?
    )

    fun latest(): Result<Release> = runCatching {
        val connection = (URL("https://api.github.com/repos/pradipmahato3919-lgtm/MAYA-AI-V3/releases/latest")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("No published release is available yet.")
            }
            val data = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val releaseUrl = data.getString("html_url").also(::validateReleasePage)
            val apk = data.optJSONArray("assets")
                ?.let { assets ->
                    (0 until assets.length())
                        .map { assets.getJSONObject(it) }
                        .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                }
            val apkUrl = apk?.optString("browser_download_url")?.takeIf { it.isNotBlank() }
                ?.also(::validateApkUrl)
            val digest = apk?.optString("digest")?.takeIf { it.startsWith("sha256:") }
                ?.removePrefix("sha256:")
            Release(
                data.optString("tag_name").ifBlank { data.optString("name") },
                releaseUrl,
                apkUrl,
                digest
            )
        } finally {
            connection.disconnect()
        }
    }

    fun download(context: Context, release: Release): File {
        val url = release.apkUrl ?: throw IllegalStateException("This release has no APK asset.")
        validateApkUrl(url)
        val folder = File(context.cacheDir, "updates")
        require(folder.isDirectory || folder.mkdirs()) { "Could not create the update cache." }
        val temporary = File(folder, "maya-update.apk.part")
        val target = File(folder, "maya-update.apk")
        val connection = openApkConnection(URL(url))
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("GitHub returned HTTP ${connection.responseCode} for the APK.")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        require(received <= MAX_APK_BYTES) { "Update APK exceeds the 100 MB size limit." }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            require(received > MIN_APK_BYTES) { "The downloaded APK is incomplete." }
            val expectedDigest = release.sha256
            if (expectedDigest != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                require(actual.equals(expectedDigest, ignoreCase = true)) {
                    "The downloaded APK failed GitHub's SHA-256 digest check."
                }
            }
            if (target.exists()) require(target.delete()) { "Could not replace the previous update." }
            require(temporary.renameTo(target)) { "Could not finalize the downloaded APK." }
            return target
        } catch (exception: Exception) {
            temporary.delete()
            throw exception
        } finally {
            connection.disconnect()
        }
    }

    fun archivePackage(context: Context, apk: File) =
        context.packageManager.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_META_DATA)

    fun isNewer(candidate: String, current: String): Boolean {
        val nextParts = versionParts(candidate)
        val currentParts = versionParts(current)
        if (nextParts.isEmpty() || currentParts.isEmpty()) return candidate != current
        for (index in 0 until maxOf(nextParts.size, currentParts.size)) {
            val next = nextParts.getOrElse(index) { 0 }
            val installed = currentParts.getOrElse(index) { 0 }
            if (next != installed) return next > installed
        }
        return false
    }

    private fun versionParts(value: String) =
        Regex("\\d+").findAll(value).mapNotNull { it.value.toIntOrNull() }.toList()

    private fun validateReleasePage(value: String) {
        val uri = URI(value)
        require(uri.scheme == "https" && uri.host == "github.com" &&
            uri.path.startsWith("/pradipmahato3919-lgtm/MAYA-AI-V3/releases/") &&
            uri.userInfo == null && uri.query == null && uri.fragment == null
        ) { "GitHub returned an unexpected release URL." }
    }

    private fun validateApkUrl(value: String) {
        val uri = URI(value)
        require(uri.scheme == "https" && uri.host == "github.com" &&
            uri.path.startsWith("/pradipmahato3919-lgtm/MAYA-AI-V3/releases/download/") &&
            uri.userInfo == null && uri.query == null && uri.fragment == null
        ) { "APK must be hosted on the official MAYA AI 3 GitHub releases page." }
    }

    private fun validateDownloadHost(uri: URI) {
        val host = uri.host.orEmpty()
        val allowedHost = host == "github.com" ||
            host == "release-assets.githubusercontent.com" ||
            host.endsWith(".githubusercontent.com")
        require(uri.scheme == "https" && allowedHost) { "APK download redirected to an untrusted host." }
    }

    private fun openApkConnection(start: URL): HttpURLConnection {
        var url = start
        repeat(MAX_REDIRECTS + 1) { attempt ->
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 45_000
                instanceFollowRedirects = false
            }
            val status = connection.responseCode
            if (status in REDIRECT_CODES) {
                val location = connection.getHeaderField("Location")
                    ?: run {
                        connection.disconnect()
                        throw IllegalStateException("GitHub returned an invalid APK redirect.")
                    }
                val target = url.toURI().resolve(location)
                connection.disconnect()
                validateDownloadHost(target)
                require(attempt < MAX_REDIRECTS) { "Too many APK download redirects." }
                url = target.toURL()
            } else {
                validateDownloadHost(connection.url.toURI())
                return connection
            }
        }
        throw IllegalStateException("Could not open the GitHub APK download.")
    }

    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private const val MAX_REDIRECTS = 5
    private const val MAX_APK_BYTES = 100L * 1024 * 1024
    private const val MIN_APK_BYTES = 64L * 1024
}
