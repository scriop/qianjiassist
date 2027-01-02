package com.qianjiassistant.app.ui

import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

@Serializable
sealed interface AppRoute : NavKey {
    @Serializable data object Shell : AppRoute
    @Serializable data object QianjiConfig : AppRoute
    @Serializable data object LocalData : AppRoute
    @Serializable data object Automation : AppRoute
    @Serializable data object ListeningApps : AppRoute
    @Serializable data object BackgroundRun : AppRoute
    @Serializable data object Appearance : AppRoute
    @Serializable data object DataPrivacy : AppRoute
    @Serializable data object SyncPreview : AppRoute
    @Serializable data class IconPicker(val requestId: String) : AppRoute
    @Serializable data object About : AppRoute
    @Serializable data object CurrentVersionLog : AppRoute
    @Serializable data class AboutDoc(val kind: AboutDocKind) : AppRoute
    @Serializable data class RuleGroupDetail(val groupId: String, val initialFilter: Int = 0) : AppRoute
    @Serializable data class RuleJsonEditor(val groupId: String = "", val mode: String = "create") : AppRoute
    @Serializable data object RuleTester : AppRoute
    @Serializable data class LicenseDetail(val licenseKey: String) : AppRoute
}

@Serializable
enum class AboutDocKind { RECOGNITION_INFO, LICENSES, USER_AGREEMENT, DISCLAIMER, PRIVACY }

fun pushAppRouteOnce(backStack: MutableList<NavKey>, route: AppRoute): Boolean {
    if (route == AppRoute.Shell || route in backStack) return false
    backStack.add(route)
    return true
}

fun popAppRouteIfCan(backStack: MutableList<NavKey>): Boolean {
    if (backStack.size <= 1) return false
    backStack.removeAt(backStack.lastIndex)
    return true
}
