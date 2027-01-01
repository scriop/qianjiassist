package com.qianjiassistant.app.data

import com.qianjiassistant.app.core.update.ReleaseUpdateInfo
import com.qianjiassistant.app.core.update.parseApiReleases
import com.qianjiassistant.app.core.update.parseManifest
import com.qianjiassistant.app.core.update.selectLatestRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class UpdateCheckException(message: String) : Exception(message)

class UpdateChecker {
    companion object {
        const val MANIFEST_URL = "https://gitee.com/scrip_shr/release/raw/main/latest.json"
        const val API_BASE = "https://gitee.com/api/v5/repos/scrip_shr/release/releases?per_page=100"
        const val RATE_LIMIT_MESSAGE = "检查更新繁忙，请稍后再试"
        const val NETWORK_ERROR_MESSAGE = "网络连接失败，请检查网络后重试"
    }

    private fun httpGet(urlString: String): Pair<Int, String> {
        val conn = URL(urlString).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.useCaches = false
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = true
            val code = conn.responseCode
            val body = if (code == 200) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else ""
            code to body
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }

    suspend fun fetchLatest(): ReleaseUpdateInfo? = withContext(Dispatchers.IO) {
        var sawRateLimit = false
        val manifestInfo: ReleaseUpdateInfo? = try {
            val (code, body) = httpGet(MANIFEST_URL)
            when (code) {
                200 -> parseManifest(body)
                403, 429 -> {
                    sawRateLimit = true
                    null
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
        if (manifestInfo != null) return@withContext manifestInfo

        val candidates = ArrayList<ReleaseUpdateInfo>()
        try {
            for (page in 1..5) {
                val (code, body) = httpGet("$API_BASE&page=$page")
                if (code == 403 || code == 429) throw UpdateCheckException(RATE_LIMIT_MESSAGE)
                if (code != 200) throw UpdateCheckException("检查更新失败，请稍后再试")
                val rawCount = try { JSONArray(body).length() } catch (_: Exception) { 0 }
                candidates.addAll(parseApiReleases(body))
                if (rawCount < 100) break
            }
        } catch (e: UpdateCheckException) {
            if (sawRateLimit) throw UpdateCheckException(RATE_LIMIT_MESSAGE) else throw e
        } catch (_: IOException) {
            throw UpdateCheckException(if (sawRateLimit) RATE_LIMIT_MESSAGE else NETWORK_ERROR_MESSAGE)
        } catch (_: Exception) {
            throw UpdateCheckException(if (sawRateLimit) RATE_LIMIT_MESSAGE else NETWORK_ERROR_MESSAGE)
        }
        return@withContext selectLatestRelease(candidates)
    }
}
