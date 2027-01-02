package com.qianjiassistant.app.data

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.CategoryMode
import com.qianjiassistant.app.core.normalizeColorMode
import org.json.JSONObject

data class MigratedListeningFlags(
    val serviceEnabled: Boolean,
    val enablePddOrderDetail: Boolean,
    val enableJdOrderDetail: Boolean,
)

fun resolveMigratedListeningFlags(
    storedServiceEnabled: Boolean,
    legacyAutoRecognize: Boolean?,
    storedEnablePdd: Boolean,
    storedEnableJd: Boolean,
    legacyShoppingMaster: Boolean?,
): MigratedListeningFlags = MigratedListeningFlags(
    serviceEnabled = if (legacyAutoRecognize != null) storedServiceEnabled && legacyAutoRecognize else storedServiceEnabled,
    enablePddOrderDetail = if (legacyShoppingMaster != null) storedEnablePdd && legacyShoppingMaster else storedEnablePdd,
    enableJdOrderDetail = if (legacyShoppingMaster != null) storedEnableJd && legacyShoppingMaster else storedEnableJd,
)

object SettingsJson {
    fun toJson(s: AppSettings): JSONObject = JSONObject().apply {
        put("serviceEnabled", s.serviceEnabled)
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
        put("enablePddOrderDetail", s.enablePddOrderDetail)
        put("enableJdOrderDetail", s.enableJdOrderDetail)
        put("shoppingAlwaysShowConfirm", s.shoppingAlwaysShowConfirm)
        put("enableTbOrderDetail", s.enableTbOrderDetail)
        put("enableVipOrderDetail", s.enableVipOrderDetail)
        put("enableWechatIncomeDetail", s.enableWechatIncomeDetail)
        put("enableWechatRedPacketTransfer", s.enableWechatRedPacketTransfer)
        put("enableWechatWalletFlow", s.enableWechatWalletFlow)
    }

    fun fromJson(raw: String?): AppSettings {
        if (raw == null) return AppSettings()
        return try {
            val o = JSONObject(raw)
            val defaults = AppSettings()
            val categoryMode = CategoryMode.fromOrdinal(o.optInt("categoryMode", 0))
            val migrated = resolveMigratedListeningFlags(
                storedServiceEnabled = o.optBoolean("serviceEnabled", defaults.serviceEnabled),
                legacyAutoRecognize = if (o.has("autoRecognize")) o.optBoolean("autoRecognize", true) else null,
                storedEnablePdd = o.optBoolean("enablePddOrderDetail", defaults.enablePddOrderDetail),
                storedEnableJd = o.optBoolean("enableJdOrderDetail", defaults.enableJdOrderDetail),
                legacyShoppingMaster = if (o.has("shoppingOrderRecognizeEnabled")) o.optBoolean("shoppingOrderRecognizeEnabled", false) else null,
            )
            AppSettings(
                serviceEnabled = migrated.serviceEnabled,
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
                enablePddOrderDetail = migrated.enablePddOrderDetail,
                enableJdOrderDetail = migrated.enableJdOrderDetail,
                shoppingAlwaysShowConfirm = o.optBoolean("shoppingAlwaysShowConfirm", defaults.shoppingAlwaysShowConfirm),
                enableTbOrderDetail = o.optBoolean("enableTbOrderDetail", defaults.enableTbOrderDetail),
                enableVipOrderDetail = o.optBoolean("enableVipOrderDetail", defaults.enableVipOrderDetail),
                closeSuppressSeconds = o.optInt("closeSuppressSeconds", defaults.closeSuppressSeconds),
                wechatOcrFallbackEnabled = o.optBoolean("wechatOcrFallbackEnabled", true),
                wechatOcrAssistButton = o.optBoolean("wechatOcrAssistButton", true),
                debugSaveOcrSamples = o.optBoolean("debugSaveOcrSamples", false),
                colorMode = normalizeColorMode(o.optInt("colorMode", 0)),
                enableWechatIncomeDetail = o.optBoolean("enableWechatIncomeDetail", defaults.enableWechatIncomeDetail),
                enableWechatRedPacketTransfer = o.optBoolean("enableWechatRedPacketTransfer", defaults.enableWechatRedPacketTransfer),
                enableWechatWalletFlow = o.optBoolean("enableWechatWalletFlow", defaults.enableWechatWalletFlow),
            )
        } catch (_: Exception) {
            AppSettings()
        }
    }
}
