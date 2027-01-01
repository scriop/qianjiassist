package com.qianjiassistant.app

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.colorModeLabel
import com.qianjiassistant.app.core.resolveDark
import com.qianjiassistant.app.data.SettingsJson
import com.qianjiassistant.app.ui.AppRoute
import com.qianjiassistant.app.ui.popAppRouteIfCan
import com.qianjiassistant.app.ui.pushAppRouteOnce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yukonga.miuix.kmp.nav.core.NavKey

class AppearanceAndSettingsNavTest {
    @Test
    fun legacyJsonWithoutColorModeDefaultsToSystem() {
        val parsed = SettingsJson.fromJson("""{"serviceEnabled":false,"defaultBook":"日常"}""")
        assertEquals(0, parsed.colorMode)
        assertEquals(false, parsed.serviceEnabled)
        assertEquals("日常", parsed.defaultBook)
        assertEquals(0, SettingsJson.fromJson(null).colorMode)
    }

    @Test
    fun validAndInvalidColorModeReadBackCorrectly() {
        listOf(0, 1, 2).forEach { mode ->
            val parsed = SettingsJson.fromJson(SettingsJson.toJson(AppSettings(colorMode = mode)).toString())
            assertEquals(mode, parsed.colorMode)
        }
        listOf(-1, 3, 42, Int.MIN_VALUE).forEach { bad ->
            val parsed = SettingsJson.fromJson("""{"colorMode":$bad}""")
            assertEquals(0, parsed.colorMode)
        }
        val invalidWritten = SettingsJson.fromJson(SettingsJson.toJson(AppSettings(colorMode = 9)).toString())
        assertEquals(0, invalidWritten.colorMode)
        assertEquals("跟随系统", colorModeLabel(99))
    }

    @Test
    fun updatingOtherSettingsDoesNotResetColorMode() {
        val initial = AppSettings(colorMode = 2)
        val saved = SettingsJson.fromJson(SettingsJson.toJson(initial).toString())
        val updated = saved.copy(defaultBook = "家庭", defaultAccount = "招商银行卡", directSubmit = true)
        val reloaded = SettingsJson.fromJson(SettingsJson.toJson(updated).toString())
        assertEquals(2, reloaded.colorMode)
        assertEquals("家庭", reloaded.defaultBook)
        assertEquals("招商银行卡", reloaded.defaultAccount)
        assertTrue(reloaded.directSubmit)
    }

    @Test
    fun resolveDarkCoversSystemAndForcedModes() {
        assertFalse(resolveDark(0, systemDark = false))
        assertTrue(resolveDark(0, systemDark = true))
        assertFalse(resolveDark(1, systemDark = true))
        assertFalse(resolveDark(1, systemDark = false))
        assertTrue(resolveDark(2, systemDark = false))
        assertTrue(resolveDark(2, systemDark = true))
    }

    @Test
    fun duplicateRoutePushIgnoredAndPopReturnsToShellKeepingSettingsTab() {
        val backStack = mutableListOf<NavKey>(AppRoute.Shell)
        var selectedTab = 3

        assertTrue(pushAppRouteOnce(backStack, AppRoute.Appearance))
        assertEquals(listOf<NavKey>(AppRoute.Shell, AppRoute.Appearance), backStack)

        assertFalse(pushAppRouteOnce(backStack, AppRoute.Appearance))
        assertEquals(2, backStack.size)
        assertFalse(pushAppRouteOnce(backStack, AppRoute.Shell))
        assertEquals(2, backStack.size)

        assertTrue(popAppRouteIfCan(backStack))
        assertEquals(listOf<NavKey>(AppRoute.Shell), backStack)
        assertEquals(3, selectedTab)

        assertFalse(popAppRouteIfCan(backStack))
        assertEquals(1, backStack.size)
    }
}
