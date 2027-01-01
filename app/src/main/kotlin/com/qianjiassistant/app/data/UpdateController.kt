package com.qianjiassistant.app.data

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import com.qianjiassistant.app.core.update.ReleaseUpdateInfo
import com.qianjiassistant.app.core.update.compareVersions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

enum class UpdateDownloadStatus { DOWNLOADING, COMPLETED, FAILED }

data class UpdateDownloadState(
    val id: Long,
    val release: ReleaseUpdateInfo,
    val progress: Int = 0,
    val status: UpdateDownloadStatus = UpdateDownloadStatus.DOWNLOADING,
    val errorMessage: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
) {
    val downloadId: Long get() = id
}

data class UpdateUiState(
    val checking: Boolean = false,
    val available: ReleaseUpdateInfo? = null,
    val download: UpdateDownloadState? = null,
    val dialogVisible: Boolean = false,
    val notice: String? = null,
)

class UpdateController private constructor(private val appContext: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val checker = UpdateChecker()
    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private var autoCheckedThisProcess = false
    private var downloadJob: Job? = null

    private val downloadManager: DownloadManager?
        get() = try { appContext.getSystemService(DownloadManager::class.java) } catch (_: Exception) { null }

    fun checkForUpdate(currentVersion: String, automatic: Boolean) {
        if (automatic) {
            if (autoCheckedThisProcess) return
            autoCheckedThisProcess = true
        }
        val cur = _uiState.value
        if (cur.checking) return
        val dl = cur.download
        if (dl != null && dl.status == UpdateDownloadStatus.DOWNLOADING) {
            if (!automatic) _uiState.update { it.copy(dialogVisible = true) }
            return
        }
        if (!automatic && dl != null && dl.status == UpdateDownloadStatus.COMPLETED) {
            _uiState.update { it.copy(dialogVisible = true) }
            return
        }

        scope.launch {
            _uiState.update { it.copy(checking = true) }
            try {
                val remote = checker.fetchLatest()
                if (remote == null || compareVersions(remote.versionName, currentVersion) <= 0) {
                    _uiState.update {
                        if (automatic) it.copy(checking = false, notice = null)
                        else it.copy(checking = false, notice = "当前已是最新版本")
                    }
                } else {
                    _uiState.update { it.copy(checking = false, available = remote, dialogVisible = true, notice = null) }
                }
            } catch (e: Exception) {
                val msg = when (e.message) {
                    UpdateChecker.RATE_LIMIT_MESSAGE, UpdateChecker.NETWORK_ERROR_MESSAGE -> e.message!!
                    else -> "检查更新失败，请检查网络后重试"
                }
                _uiState.update {
                    if (automatic) it.copy(checking = false, notice = null)
                    else it.copy(checking = false, notice = msg)
                }
            }
        }
    }

    fun consumeNotice() {
        _uiState.update { it.copy(notice = null) }
    }

    fun dismissDialog() {
        _uiState.update { it.copy(dialogVisible = false) }
    }

    fun showDialog() {
        _uiState.update { it.copy(dialogVisible = true) }
    }

    fun clearFinishedDownload() {
        if (_uiState.value.download?.status != UpdateDownloadStatus.DOWNLOADING) {
            _uiState.update { it.copy(download = null) }
        }
    }

    fun cancelDownload() {
        val curId = _uiState.value.download?.id
        downloadJob?.cancel()
        downloadJob = null
        if (curId != null && curId != 0L) {
            try { downloadManager?.remove(curId) } catch (_: Exception) {}
        }
        _uiState.update { it.copy(download = null, dialogVisible = false) }
    }

    fun startDownload(info: ReleaseUpdateInfo) {
        val oldId = _uiState.value.download?.id
        if (oldId != null && oldId != 0L && _uiState.value.download?.status != UpdateDownloadStatus.DOWNLOADING) {
            try { downloadManager?.remove(oldId) } catch (_: Exception) {}
        }
        val manager = downloadManager
        if (manager == null) {
            _uiState.update {
                it.copy(
                    available = null,
                    download = UpdateDownloadState(0L, info, status = UpdateDownloadStatus.FAILED, errorMessage = "无法启动系统下载器，请检查系统下载管理应用是否可用"),
                    dialogVisible = true,
                )
            }
            return
        }
        val id = try {
            val req = DownloadManager.Request(Uri.parse(info.apkUrl)).apply {
                setTitle("QianjiAssistant ${info.versionName}")
                setDescription(info.apkName)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, info.apkName)
                setMimeType("application/vnd.android.package-archive")
            }
            manager.enqueue(req)
        } catch (_: Exception) {
            _uiState.update {
                it.copy(
                    available = null,
                    download = UpdateDownloadState(0L, info, status = UpdateDownloadStatus.FAILED, errorMessage = "无法启动系统下载器，请检查系统下载管理应用是否可用"),
                    dialogVisible = true,
                )
            }
            return
        }
        downloadJob?.cancel()
        _uiState.update {
            it.copy(
                available = null,
                download = UpdateDownloadState(id = id, release = info, progress = 0, status = UpdateDownloadStatus.DOWNLOADING, totalBytes = info.sizeBytes),
                dialogVisible = true,
            )
        }
        downloadJob = scope.launch { pollDownload(manager, id, info) }
    }

    private suspend fun pollDownload(manager: DownloadManager, id: Long, info: ReleaseUpdateInfo) {
        var emptyCount = 0
        while (scope.isActive && _uiState.value.download?.id == id) {
            val row = queryRow(manager, id)
            if (row == null) {
                emptyCount++
                if (emptyCount >= 20) {
                    markFailed(id, "下载记录已被系统清理，请重试")
                    return
                }
                delay(500)
                continue
            }
            emptyCount = 0
            when (row.status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    verifyAndComplete(manager, id, info)
                    return
                }
                DownloadManager.STATUS_FAILED -> {
                    markFailed(id, "下载失败，请检查网络后重试")
                    return
                }
                else -> {
                    val p = if (row.total > 0) ((row.downloaded * 100L) / row.total).toInt().coerceIn(0, 100) else 0
                    _uiState.update { st ->
                        val d = st.download
                        if (d != null && d.id == id) {
                            st.copy(download = d.copy(progress = p, downloadedBytes = row.downloaded, totalBytes = if (row.total > 0) row.total else d.totalBytes))
                        } else st
                    }
                    delay(500)
                }
            }
        }
    }

    private data class DmRow(val status: Int, val downloaded: Long, val total: Long)

    private fun queryRow(manager: DownloadManager, id: Long): DmRow? {
        var cursor: android.database.Cursor? = null
        return try {
            cursor = manager.query(DownloadManager.Query().setFilterById(id)) ?: return null
            if (!cursor.moveToFirst()) return null
            val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val doneIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val st = if (statusIdx >= 0) cursor.getInt(statusIdx) else -1
            val done = if (doneIdx >= 0) cursor.getLong(doneIdx) else 0L
            val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else 0L
            DmRow(st, done, total)
        } catch (_: Exception) {
            null
        } finally {
            try { cursor?.close() } catch (_: Exception) {}
        }
    }

    private suspend fun verifyAndComplete(manager: DownloadManager, id: Long, info: ReleaseUpdateInfo) {
        val ok = withContext(Dispatchers.IO) {
            try {
                val uri = manager.getUriForDownloadedFile(id) ?: return@withContext false
                if (info.sha256 != null) {
                    val digest = MessageDigest.getInstance("SHA-256")
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            if (n > 0) digest.update(buf, 0, n)
                        }
                    } ?: return@withContext false
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    actual.equals(info.sha256, ignoreCase = true)
                } else {
                    val len = try {
                        appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                    } catch (_: Exception) { -1L }
                    len > 0L
                }
            } catch (_: Exception) {
                false
            }
        }
        if (!ok) {
            try { manager.remove(id) } catch (_: Exception) {}
            markFailed(id, "安装包校验失败，已清理异常文件，请重试")
            return
        }
        val wasDialogHidden = !_uiState.value.dialogVisible
        _uiState.update { st ->
            val d = st.download
            if (d != null && d.id == id) st.copy(download = d.copy(progress = 100, status = UpdateDownloadStatus.COMPLETED, errorMessage = null)) else st
        }
        if (wasDialogHidden) {
            LocalStore.get(appContext).emitMessage("新版本安装包已下载完成，可在「关于」中继续安装")
        }
    }

    private fun markFailed(id: Long, message: String) {
        val current = _uiState.value
        val target = current.download
        if (target != null && target.id == id) {
            val wasDialogHidden = !current.dialogVisible
            _uiState.update { st ->
                val d = st.download
                if (d != null && d.id == id) st.copy(download = d.copy(status = UpdateDownloadStatus.FAILED, errorMessage = message)) else st
            }
            if (wasDialogHidden) {
                LocalStore.get(appContext).emitMessage(message)
            }
        }
    }

    fun installDownload() {
        val dl = _uiState.value.download
        if (dl == null || dl.status != UpdateDownloadStatus.COMPLETED) return
        val manager = downloadManager
        val uri = try { manager?.getUriForDownloadedFile(dl.id) } catch (_: Exception) { null }
        if (uri == null) {
            markFailed(dl.id, "安装包文件已被清理，请重新下载")
            return
        }
        if (!appContext.packageManager.canRequestPackageInstalls()) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${appContext.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
            } catch (_: Exception) {}
            LocalStore.get(appContext).emitMessage("请先允许本应用安装未知来源应用，返回后再点击「去安装」")
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        } catch (_: Exception) {
            LocalStore.get(appContext).emitMessage("无法调起系统安装器，请稍后再试")
        }
    }

    companion object {
        @Volatile private var instance: UpdateController? = null

        fun get(context: Context): UpdateController = instance ?: synchronized(this) {
            instance ?: UpdateController(context.applicationContext).also { instance = it }
        }
    }
}
