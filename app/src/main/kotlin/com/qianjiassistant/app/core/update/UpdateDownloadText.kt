package com.qianjiassistant.app.core.update

internal fun formatMb(bytes: Long): String =
    if (bytes <= 0L) "" else String.format(java.util.Locale.ROOT, "%.1f", bytes / 1048576.0)

internal fun formatDownloadSizeText(downloadedBytes: Long, totalBytes: Long): String = when {
    totalBytes > 0L && downloadedBytes > 0L -> "${formatMb(downloadedBytes)} / ${formatMb(totalBytes)} MB"
    totalBytes > 0L -> "共 ${formatMb(totalBytes)} MB"
    else -> ""
}

internal fun downloadFailureTitle(errorMessage: String?): String =
    if (errorMessage != null && (errorMessage.contains("校验失败") || errorMessage.contains("校验未通过"))) {
        "安装包校验失败"
    } else {
        "下载失败"
    }
