package com.qianjiassistant.app.core.update

import org.json.JSONArray
import org.json.JSONObject

data class ReleaseUpdateInfo(
    val versionName: String,
    val tag: String,
    val apkName: String,
    val apkUrl: String,
    val sha256: String?,
    val sizeBytes: Long,
    val notes: String,
    val publishedAt: String?,
)

private data class ParsedVersion(val parts: List<Int>, val beta: Int?)

private fun parseVersion(raw: String): ParsedVersion {
    val seg = raw.trim().substringAfterLast('/').removePrefix("v").removePrefix("V")
    val betaIdx = seg.indexOf("-beta.")
    val baseStr: String
    val beta: Int?
    if (betaIdx >= 0) {
        baseStr = seg.substring(0, betaIdx)
        beta = seg.substring(betaIdx + 6).takeWhile { it.isDigit() }.toIntOrNull() ?: 0
    } else {
        baseStr = seg.substringBefore('-')
        beta = null
    }
    return ParsedVersion(baseStr.split('.').map { it.trim().toIntOrNull() ?: 0 }, beta)
}

fun compareVersions(candidate: String, current: String): Int {
    val a = parseVersion(candidate)
    val b = parseVersion(current)
    val n = maxOf(a.parts.size, b.parts.size)
    for (i in 0 until n) {
        val cmp = (a.parts.getOrElse(i) { 0 }).compareTo(b.parts.getOrElse(i) { 0 })
        if (cmp != 0) return cmp
    }
    return when {
        a.beta == null && b.beta == null -> 0
        a.beta == null -> 1
        b.beta == null -> -1
        else -> a.beta.compareTo(b.beta)
    }
}

val ReleaseVersionComparator = Comparator<ReleaseUpdateInfo> { a, b -> compareVersions(a.versionName, b.versionName) }

fun selectLatestRelease(releases: List<ReleaseUpdateInfo>): ReleaseUpdateInfo? =
    releases.maxWithOrNull(ReleaseVersionComparator)

private val sha256Regex = Regex("^[0-9a-fA-F]{64}$")

private fun isValidApkUrl(url: String): Boolean = url.startsWith("https://gitee.com/")

private fun isSafeApkName(name: String): Boolean =
    name.isNotBlank() && name.endsWith(".apk", ignoreCase = true) && '/' !in name && '\\' !in name

fun parseManifest(
    jsonText: String,
    expectedAppKey: String = "qianjiassist",
    tagPrefix: String = "qianjiassist/",
): ReleaseUpdateInfo? = try {
    val root = JSONObject(jsonText)
    if (root.optInt("schemaVersion", -1) != 1) null else {
        val app = root.optJSONObject("apps")?.optJSONObject(expectedAppKey)
        if (app == null) null else {
            val versionName = app.optString("versionName").trim()
            val tag = app.optString("tag").trim()
            val sha = app.optString("sha256").trim().lowercase()
            val apkUrl = app.optString("apkUrl").trim()
            val apkName = app.optString("apkName").trim()
            if (
                versionName.isBlank() || tag.isBlank() || !tag.startsWith(tagPrefix) ||
                !sha256Regex.matches(sha) || !isValidApkUrl(apkUrl) || !isSafeApkName(apkName)
            ) {
                null
            } else {
                ReleaseUpdateInfo(
                    versionName = versionName,
                    tag = tag,
                    apkName = apkName,
                    apkUrl = apkUrl,
                    sha256 = sha,
                    sizeBytes = app.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                    notes = app.optString("notes", ""),
                    publishedAt = if (app.isNull("publishedAt")) null else app.optString("publishedAt").ifBlank { null },
                )
            }
        }
    }
} catch (_: Exception) {
    null
}

fun parseApiReleases(
    jsonArrayText: String,
    tagPrefix: String = "qianjiassist/",
): List<ReleaseUpdateInfo> = try {
    val arr = JSONArray(jsonArrayText)
    val out = ArrayList<ReleaseUpdateInfo>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val tag = o.optString("tag_name").trim()
        if (!tag.startsWith(tagPrefix) || o.optBoolean("prerelease", false) || tag.contains("-beta")) continue
        val assets = o.optJSONArray("assets") ?: continue
        var apk: JSONObject? = null
        for (j in 0 until assets.length()) {
            val a = assets.optJSONObject(j) ?: continue
            val name = a.optString("name").trim()
            val url = a.optString("browser_download_url").trim()
            if (isSafeApkName(name) && isValidApkUrl(url)) {
                apk = a
                break
            }
        }
        val asset = apk ?: continue
        val ver = tag.removePrefix(tagPrefix).removePrefix("v").removePrefix("V").trim()
        if (ver.isBlank()) continue
        out.add(
            ReleaseUpdateInfo(
                versionName = ver,
                tag = tag,
                apkName = asset.optString("name").trim(),
                apkUrl = asset.optString("browser_download_url").trim(),
                sha256 = null,
                sizeBytes = asset.optLong("size", 0L).coerceAtLeast(0L),
                notes = o.optString("body", ""),
                publishedAt = if (o.isNull("created_at")) null else o.optString("created_at").ifBlank { null },
            ),
        )
    }
    out
} catch (_: Exception) {
    emptyList()
}
