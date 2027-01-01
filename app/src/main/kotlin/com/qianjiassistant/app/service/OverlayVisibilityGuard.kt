package com.qianjiassistant.app.service

import android.view.View

internal object OverlayVisibilityGuard {
    private val holders = java.util.Collections.synchronizedList(mutableListOf<WindowHolder>())

    fun register(holder: WindowHolder) {
        if (!holders.contains(holder)) holders.add(holder)
    }

    fun unregister(holder: WindowHolder) {
        holders.remove(holder)
    }

    fun hideAll() {
        synchronized(holders) {
            for (h in holders.toList()) {
                try {
                    if (!h.hiddenByGuard) {
                        h.hiddenByGuard = true
                        h.view.visibility = View.INVISIBLE
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun restoreAll() {
        synchronized(holders) {
            for (h in holders.toList()) {
                try {
                    if (h.hiddenByGuard) {
                        h.hiddenByGuard = false
                        h.view.visibility = View.VISIBLE
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun clearRegistry() {
        synchronized(holders) { holders.clear() }
    }
}
