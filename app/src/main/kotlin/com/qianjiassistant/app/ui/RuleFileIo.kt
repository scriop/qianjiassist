package com.qianjiassistant.app.ui

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

const val MAX_RULE_JSON_FILE_BYTES: Int = 2 * 1024 * 1024

class RuleJsonFileTooLargeException : Exception("文件过大，请选择不超过 2MB 的 JSON 文件")

suspend fun readRuleJsonFromUri(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val stream = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("无法读取所选文件")
    stream.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > MAX_RULE_JSON_FILE_BYTES) throw RuleJsonFileTooLargeException()
            out.write(buffer, 0, n)
        }
        out.toString(Charsets.UTF_8.name())
    }
}

suspend fun writeRuleJsonToUri(context: Context, uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
    try {
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: return@withContext false
        stream.use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
        }
        true
    } catch (_: Exception) {
        false
    }
}
