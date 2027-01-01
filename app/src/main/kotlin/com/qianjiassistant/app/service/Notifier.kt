package com.qianjiassistant.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.qianjiassistant.app.MainActivity
import com.qianjiassistant.app.core.BillRecord

object Notifier {
    private const val CHANNEL_ID = "recognition"
    const val EXTRA_RECORD_ID = "extra_record_id"
    const val EXTRA_OPEN_SYNC = "extra_open_sync"

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL_ID, "记账识别与同步通知", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "待确认账单与手动同步完成提醒"
        }
        manager.createNotificationChannel(channel)
    }

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun activityPendingIntent(context: Context, recordId: String? = null, openSync: Boolean = false): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (recordId != null) putExtra(EXTRA_RECORD_ID, recordId)
            if (openSync) putExtra(EXTRA_OPEN_SYNC, true)
        }
        return PendingIntent.getActivity(
            context,
            (recordId?.hashCode() ?: 0) + if (openSync) 7 else 0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun notifyPending(context: Context, record: BillRecord) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("有一笔${record.source}账单待确认")
            .setContentText("点击打开确认面板（金额与详情仅在面板内展示）")
            .setAutoCancel(true)
            .setContentIntent(activityPendingIntent(context, record.id))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(record.id.hashCode(), notification)
        } catch (_: SecurityException) {
        }
    }

    fun notifyMessage(context: Context, title: String, text: String, openSync: Boolean = false) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(activityPendingIntent(context, openSync = openSync))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(System.currentTimeMillis().toInt(), notification)
        } catch (_: SecurityException) {
        }
    }
}
