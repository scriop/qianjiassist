package com.qianjiassistant.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.service.Notifier
import com.qianjiassistant.app.ui.MainScreen
import com.qianjiassistant.app.ui.QianjiTheme

class MainActivity : ComponentActivity() {
    private var recordExtraState = mutableStateOf<String?>(null)
    private var syncExtraState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        recordExtraState.value = intent?.getStringExtra(Notifier.EXTRA_RECORD_ID)
        syncExtraState.value = intent?.getBooleanExtra(Notifier.EXTRA_OPEN_SYNC, false) == true
        enableEdgeToEdge()
        val store = LocalStore.get(this)
        com.qianjiassistant.app.ui.applyWindowAppearance(
            window,
            store.settings.value.colorMode,
            com.qianjiassistant.app.ui.systemDarkFromConfiguration(this),
        )
        setContent {
            val context = LocalContext.current
            val store = remember(context) { LocalStore.get(context) }
            var permissionRefresh by remember { mutableIntStateOf(0) }
            val recordRequest by recordExtraState
            val syncRequest by syncExtraState

            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { granted ->
                permissionRefresh++
                if (!granted) store.emitMessage("通知权限未授予，仍可通过悬浮窗或首页列表确认账单")
            }

            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                permissionRefresh++
            }

            LaunchedEffect(Unit) {
                store.messages.collect { message ->
                    if (!com.qianjiassistant.app.service.AutoSyncController.isRunning()) {
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                }
            }

            QianjiTheme(store = store) {
                MainScreen(
                    store = store,
                    permissionRefreshTick = permissionRefresh,
                    openRecordRequest = recordRequest,
                    onConsumeOpenRecordRequest = {
                        recordExtraState.value = null
                        intent?.removeExtra(Notifier.EXTRA_RECORD_ID)
                    },
                    openSyncRequest = syncRequest,
                    onConsumeOpenSyncRequest = {
                        syncExtraState.value = false
                        intent?.removeExtra(Notifier.EXTRA_OPEN_SYNC)
                    },
                    onRequestNotificationPermission = {
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            Toast.makeText(context, "当前系统版本无需运行时申请通知权限", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recordExtraState.value = intent.getStringExtra(Notifier.EXTRA_RECORD_ID)
        syncExtraState.value = intent.getBooleanExtra(Notifier.EXTRA_OPEN_SYNC, false)
    }
}
