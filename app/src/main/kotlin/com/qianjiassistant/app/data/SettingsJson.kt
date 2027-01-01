package com.qianjiassistant.app.data

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.CategoryMode
import com.qianjiassistant.app.core.normalizeColorMode
import org.json.JSONObject

object SettingsJson {
    fun toJson(s: AppSettings): JSONObject = JSONObject().apply {
        put("serviceEnabled", s.serviceEnabled)
        put("autoRecognize", s.autoRecognize)
        put("enableWechat", s.enableWechat)
        put("enableAlipay", s.enableAlipay)
        put("directSubmit", s.directSubmit)
        put("keepHistory", s.keepHistory)
        put("collectIcons", s.collectIcons)
        put("defaultBook", s.defaultBook)
        put("defaultAccount", s.defaultAccount)
        put("categoryMode", s.categoryMode.ordinal)
        put("useQianjiCategoryPicker", s.useQianjiCategoryPicker)
        put("closeSuppressSeconds", s.closeSuppressSeconds)
        put("wechatOcrFallbackEnabled", s.wechatOcrFallbackEnabled)
        put("wechatOcrAssistButton", s.wechatOcrAssistButton)
        put("debugSaveOcrSamples", s.debugSaveOcrSamples)
        put("colorMode", normalizeColorMode(s.colorMode))
        put("useLastAccountBook", s.useLastAccountBook)
        put("autoCheckUpdate", s.autoCheckUpdate)
    }

    fun fromJson(raw: String?): AppSettings {
        if (raw == null) return AppSettings()
        return try {
            val o = JSONObject(raw)
            val defaults = AppSettings()
            val categoryMode = CategoryMode.fromOrdinal(o.optInt("categoryMode", 0))
            AppSettings(
                serviceEnabled = o.optBoolean("serviceEnabled", defaults.serviceEnabled),
                autoRecognize = o.optBoolean("autoRecognize", defaults.autoRecognize),
                enableWechat = o.optBoolean("enableWechat", defaults.enableWechat),
                enableAlipay = o.optBoolean("enableAlipay", defaults.enableAlipay),
                directSubmit = o.optBoolean("directSubmit", defaults.directSubmit),
                keepHistory = o.optBoolean("keepHistory", defaults.keepHistory),
                collectIcons = o.optBoolean("collectIcons", defaults.collectIcons),
                defaultBook = o.optString("defaultBook", ""),
                defaultAccount = o.optString("defaultAccount", ""),
                categoryMode = categoryMode,
                useQianjiCategoryPicker = if (!o.has("useQianjiCategoryPicker") && categoryMode == CategoryMode.ALWAYS_PICKER) {
                    true
                } else {
                    o.optBoolean("useQianjiCategoryPicker", defaults.useQianjiCategoryPicker)
                },
                useLastAccountBook = o.optBoolean("useLastAccountBook", defaults.useLastAccountBook),
                autoCheckUpdate = o.optBoolean("autoCheckUpdate", defaults.autoCheckUpdate),
                closeSuppressSeconds = o.optInt("closeSuppressSeconds", defaults.closeSuppressSeconds),
                wechatOcrFallbackEnabled = o.optBoolean("wechatOcrFallbackEnabled", true),
                wechatOcrAssistButton = o.optBoolean("wechatOcrAssistButton", true),
                debugSaveOcrSamples = o.optBoolean("debugSaveOcrSamples", false),
                colorMode = normalizeColorMode(o.optInt("colorMode", 0)),
            )
        } catch (_: Exception) {
            AppSettings()
        }
    }
}
