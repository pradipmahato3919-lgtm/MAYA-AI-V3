package com.maya.ai

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal object UpdateChecker {
    data class Release(val version: String, val url: String)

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
            Release(data.optString("tag_name").ifBlank { data.optString("name") }, data.getString("html_url"))
        } finally {
            connection.disconnect()
        }
    }
}
