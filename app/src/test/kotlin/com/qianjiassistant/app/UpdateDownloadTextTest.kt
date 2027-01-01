package com.qianjiassistant.app

import com.qianjiassistant.app.core.update.downloadFailureTitle
import com.qianjiassistant.app.core.update.formatDownloadSizeText
import com.qianjiassistant.app.core.update.formatMb
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateDownloadTextTest {

    @Test
    fun formatMbFormatsPositiveAndRejectsNonPositive() {
        assertEquals("18.2", formatMb((18.2 * 1048576).toLong()))
        assertEquals("18.0", formatMb(18L * 1048576L))
        assertEquals("", formatMb(0L))
        assertEquals("", formatMb(-10L))
    }

    @Test
    fun downloadSizeTextCoversBranches() {
        val mb = 1048576L
        assertEquals("5.0 / 20.0 MB", formatDownloadSizeText(5L * mb, 20L * mb))
        assertEquals("共 20.0 MB", formatDownloadSizeText(0L, 20L * mb))
        assertEquals("", formatDownloadSizeText(0L, 0L))
        assertEquals("", formatDownloadSizeText(5L * mb, 0L))
    }

    @Test
    fun failureTitleClassifiesChecksumFailure() {
        assertEquals("安装包校验失败", downloadFailureTitle("安装包校验失败，已清理异常文件，请重试"))
        assertEquals("安装包校验失败", downloadFailureTitle("SHA-256 校验未通过"))
        assertEquals("下载失败", downloadFailureTitle("下载失败，请检查网络后重试"))
        assertEquals("下载失败", downloadFailureTitle(null))
    }
}
