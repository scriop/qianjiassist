package com.qianjiassistant.app

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import com.qianjiassistant.app.core.shopping.isShoppingEnabled
import com.qianjiassistant.app.data.SettingsJson
import com.qianjiassistant.app.data.resolveMigratedListeningFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsListeningMigrationTest {
    @Test
    fun newFormatRoundTripWritesNoLegacyKeys() {
        val s = AppSettings(
            serviceEnabled = false,
            enableWechat = false,
            enableAlipay = true,
            enablePddOrderDetail = true,
            enableJdOrderDetail = false,
            shoppingAlwaysShowConfirm = true,
        )
        val raw = SettingsJson.toJson(s).toString()
        assertFalse(raw.contains("autoRecognize"))
        assertFalse(raw.contains("shoppingOrderRecognizeEnabled"))
        val back = SettingsJson.fromJson(raw)
        assertFalse(back.serviceEnabled)
        assertFalse(back.enableWechat)
        assertTrue(back.enableAlipay)
        assertTrue(back.enablePddOrderDetail)
        assertFalse(back.enableJdOrderDetail)
        assertTrue(back.shoppingAlwaysShowConfirm)
    }

    @Test
    fun legacyAutoRecognizeMigration() {
        assertFalse(SettingsJson.fromJson("""{"serviceEnabled":true,"autoRecognize":false}""").serviceEnabled)
        assertTrue(SettingsJson.fromJson("""{"serviceEnabled":true,"autoRecognize":true}""").serviceEnabled)
        assertFalse(SettingsJson.fromJson("""{"serviceEnabled":false}""").serviceEnabled)
        assertTrue(SettingsJson.fromJson("""{"serviceEnabled":true}""").serviceEnabled)
        assertFalse(SettingsJson.fromJson("""{"autoRecognize":false}""").serviceEnabled)
    }

    @Test
    fun legacyShoppingMasterMigration() {
        val off = SettingsJson.fromJson(
            """{"shoppingOrderRecognizeEnabled":false,"enablePddOrderDetail":true,"enableJdOrderDetail":true}""",
        )
        assertFalse(off.enablePddOrderDetail)
        assertFalse(off.enableJdOrderDetail)

        val on = SettingsJson.fromJson(
            """{"shoppingOrderRecognizeEnabled":true,"enablePddOrderDetail":true,"enableJdOrderDetail":false}""",
        )
        assertTrue(on.enablePddOrderDetail)
        assertFalse(on.enableJdOrderDetail)

        val noLegacy = SettingsJson.fromJson("""{"enablePddOrderDetail":true}""")
        assertTrue(noLegacy.enablePddOrderDetail)
        assertFalse(noLegacy.enableJdOrderDetail)
    }

    @Test
    fun migratedSettingsResaveDropsLegacyKeysAndStaysStable() {
        val first = SettingsJson.fromJson(
            """{"serviceEnabled":true,"autoRecognize":false,"shoppingOrderRecognizeEnabled":true,"enablePddOrderDetail":true}""",
        )
        assertFalse(first.serviceEnabled)
        assertTrue(first.enablePddOrderDetail)
        assertFalse(isShoppingEnabled(ShoppingPlatform.PDD, first))

        val rewritten = SettingsJson.toJson(first).toString()
        assertFalse(rewritten.contains("autoRecognize"))
        assertFalse(rewritten.contains("shoppingOrderRecognizeEnabled"))
        val second = SettingsJson.fromJson(rewritten)
        assertEquals(first.serviceEnabled, second.serviceEnabled)
        assertEquals(first.enablePddOrderDetail, second.enablePddOrderDetail)

        val pure = resolveMigratedListeningFlags(
            storedServiceEnabled = true,
            legacyAutoRecognize = true,
            storedEnablePdd = true,
            storedEnableJd = true,
            legacyShoppingMaster = true,
        )
        assertTrue(pure.serviceEnabled && pure.enablePddOrderDetail && pure.enableJdOrderDetail)
    }
}
