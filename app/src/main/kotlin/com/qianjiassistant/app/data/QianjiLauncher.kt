package com.qianjiassistant.app.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import com.qianjiassistant.app.core.BillDraft
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.QianjiContract
import com.qianjiassistant.app.core.SubmitQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object QianjiLauncher {
    const val QIANJI_PACKAGE = "com.mutangtech.qianji"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = SubmitQueue(minIntervalMs = QianjiContract.MIN_INTERVAL_MS)

    fun isQianjiInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(QIANJI_PACKAGE, 0)
        true
    } catch (_: Exception) {
        false
    }

    fun buildAndroidUri(built: com.qianjiassistant.app.core.BuiltQianjiUri): Uri {
        val builder = "qianji://publicapi/addbill".toUri().buildUpon()
        for ((key, value) in built.params) {
            builder.appendQueryParameter(key, value)
        }
        return builder.build()
    }

    fun openApp(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(QIANJI_PACKAGE) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun submitRecord(
        context: Context,
        recordId: String?,
        draft: BillDraft,
        manualEntry: Boolean = false,
        onMessage: (String) -> Unit = { LocalStore.get(context).emitMessage(it) },
    ) {
        val builtResult = QianjiContract.build(draft)
        val built = builtResult.getOrElse {
            onMessage(it.message ?: "账单参数不合法")
            return
        }
        val appContext = context.applicationContext
        scope.launch {
            val outcome = queue.submit {
                withContext(Dispatchers.Main) {
                    try {
                        if (!isQianjiInstalled(appContext)) {
                            Result.failure(IllegalStateException("未检测到钱迹 App（$QIANJI_PACKAGE），请先安装并登录钱迹"))
                        } else {
                            val intent = Intent(Intent.ACTION_VIEW, buildAndroidUri(built)).apply {
                                setPackage(QIANJI_PACKAGE)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            appContext.startActivity(intent)
                            val prefs = appContext.getSharedPreferences("qianji_assistant_store", Context.MODE_PRIVATE)
                            val prev = (prefs.getString("debug_launch_times", "") ?: "").split(',').filter { it.isNotBlank() }.takeLast(19)
                            prefs.edit(commit = true) { putString("debug_launch_times", (prev + System.currentTimeMillis().toString()).joinToString(",")) }
                            Result.success(Unit)
                        }
                    } catch (_: ActivityNotFoundException) {
                        Result.failure(IllegalStateException("未找到钱迹记账接口 Activity"))
                    } catch (e: Exception) {
                        Result.failure(IllegalStateException(e.message ?: "调起钱迹失败"))
                    }
                }
            }
            if (outcome.isSuccess) {
                val localStore = LocalStore.get(appContext)
                localStore.recordLastUsedAccountBook(draft.bookName, draft.accountName)
                if (recordId != null) {
                    localStore.updateRecord(recordId) {
                        it.copy(status = com.qianjiassistant.app.core.RecordStatus.SUBMITTED, updatedAt = System.currentTimeMillis())
                    }
                } else if (manualEntry) {
                    val now = System.currentTimeMillis()
                    localStore.addRecord(
                        com.qianjiassistant.app.core.BillRecord(
                            id = java.util.UUID.randomUUID().toString(),
                            dedupKey = "MANUAL|$now|" + java.util.UUID.randomUUID().toString().take(8),
                            source = "手动",
                            type = draft.type,
                            amountCents = draft.amountCents ?: 0L,
                            merchant = draft.remark.ifBlank { "手动记账" },
                            remark = draft.remark,
                            timeMillis = draft.timeMillis,
                            status = com.qianjiassistant.app.core.RecordStatus.SUBMITTED,
                            categoryPath = draft.categoryPath,
                            accountName = draft.accountName,
                            accountName2 = draft.accountName2.ifBlank { null },
                            bookName = draft.bookName,
                            tags = draft.tags,
                            useCategoryPicker = draft.useCategoryPicker,
                            updatedAt = now,
                        )
                    )
                }
                onMessage("已提交到钱迹（最终结果以钱迹提示和账单列表为准）")
            } else {
                val reason = outcome.exceptionOrNull()?.message ?: "提交钱迹失败"
                if (manualEntry && recordId == null) {
                    val now = System.currentTimeMillis()
                    LocalStore.get(appContext).addRecord(
                        com.qianjiassistant.app.core.BillRecord(
                            id = java.util.UUID.randomUUID().toString(),
                            dedupKey = "MANUAL|$now|" + java.util.UUID.randomUUID().toString().take(8),
                            source = "手动",
                            type = draft.type,
                            amountCents = draft.amountCents ?: 0L,
                            merchant = draft.remark.ifBlank { "手动记账（未提交成功）" },
                            remark = draft.remark,
                            timeMillis = draft.timeMillis,
                            status = com.qianjiassistant.app.core.RecordStatus.PENDING,
                            categoryPath = draft.categoryPath,
                            accountName = draft.accountName,
                            accountName2 = draft.accountName2.ifBlank { null },
                            bookName = draft.bookName,
                            tags = draft.tags,
                            useCategoryPicker = draft.useCategoryPicker,
                            updatedAt = now,
                        )
                    )
                    onMessage("$reason；已保留为待确认记录")
                } else {
                    onMessage(reason)
                }
            }
        }
    }
}
