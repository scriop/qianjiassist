package com.qianjiassistant.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.qianjiassistant.app.data.ShoppingHistoryStore
import top.yukonga.miuix.kmp.basic.BasicComponent
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.data.LocalStore
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ListeningAppsPage(
    store: LocalStore,
    settings: AppSettings,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    SettingsDetailScaffold(title = "监听应用", onBack = onBack) {
        item(key = "pay_title") { SmallTitle(text = "支付平台（支付成功页 / 账单详情）") }
        item(key = "pay_card") {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                insideMargin = PaddingValues(0.dp),
            ) {
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "微信支付",
                    summary = "微信支付成功页与消费账单详情（红包/转账/收入可单独开启）",
                    checked = settings.enableWechat,
                    enabled = settings.serviceEnabled,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(enableWechat = checked) } },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "微信收款收入详情",
                    summary = "账单详情为收款/已存入等收入时弹窗，默认关",
                    checked = settings.enableWechatIncomeDetail,
                    enabled = settings.serviceEnabled && settings.enableWechat,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(enableWechatIncomeDetail = checked) } },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "微信红包与转账",
                    summary = "红包领取/发出、个人转账详情弹窗，默认关",
                    checked = settings.enableWechatRedPacketTransfer,
                    enabled = settings.serviceEnabled && settings.enableWechat,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(enableWechatRedPacketTransfer = checked) } },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "零钱充值与提现",
                    summary = "零钱与银行卡互转详情（按转账类型），默认关",
                    checked = settings.enableWechatWalletFlow,
                    enabled = settings.serviceEnabled && settings.enableWechat,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(enableWechatWalletFlow = checked) } },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "支付宝支付",
                    summary = "支付宝支付成功页与已完成账单详情",
                    checked = settings.enableAlipay,
                    enabled = settings.serviceEnabled,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(enableAlipay = checked) } },
                )
            }
        }
        item(key = "shop_title") { SmallTitle(text = "购物 App（仅已购订单详情页，默认关）") }
        item(key = "shop_card") {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                insideMargin = PaddingValues(0.dp),
            ) {
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "拼多多",
                    summary = "已购订单商品名写入备注；逛商品页不弹窗",
                    checked = settings.enablePddOrderDetail,
                    enabled = settings.serviceEnabled,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(enablePddOrderDetail = checked) } },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "京东",
                    summary = "仅京东主 App（不含京东金融）已购订单",
                    checked = settings.enableJdOrderDetail,
                    enabled = settings.serviceEnabled,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(enableJdOrderDetail = checked) } },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "淘宝",
                    summary = "淘宝普通购物已购订单写入备注；闪购与逛商品页不弹窗",
                    checked = settings.enableTbOrderDetail,
                    enabled = settings.serviceEnabled,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(enableTbOrderDetail = checked) } },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "唯品会",
                    summary = "唯品会已购订单商品名写入备注；逛商品页不弹窗",
                    checked = settings.enableVipOrderDetail,
                    enabled = settings.serviceEnabled,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(enableVipOrderDetail = checked) } },
                )
            }
        }
        item(key = "shop_mode_title") { SmallTitle(text = "购物识别方式") }
        item(key = "shop_mode_card") {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                insideMargin = PaddingValues(0.dp),
            ) {
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "在订单详情页始终弹确认面板",
                    summary = "关闭时优先合并待确认账单并防重复记账",
                    checked = settings.shoppingAlwaysShowConfirm,
                    enabled = settings.serviceEnabled,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(shoppingAlwaysShowConfirm = checked) } },
                )
            }
        }
        item(key = "shop_clear_cooldown") {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                insideMargin = PaddingValues(0.dp),
            ) {
                BasicComponent(
                    title = "清除购物忽略冷却",
                    summary = "清除点过「忽略」产生的 7 天购物冷却与短冷却，让订单页可重新自动识别（不删除识别记录与规则）",
                    insideMargin = CompactRowMargin,
                    onClick = {
                        ShoppingHistoryStore.get(context).clear()
                        com.qianjiassistant.app.service.QianjiAccessibilityService.clearShoppingShortCooldowns()
                        store.emitMessage("已清除购物忽略冷却")
                    },
                )
            }
        }
        item(key = "foot_note") {
            Text(
                text = "首页「自动识别服务」总开关关闭时，以上应用会保留开关勾选但暂停监听，重新开启总开关后自动恢复。每个平台的开关只控制该平台，不再额外叠加小总开关。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
            )
        }
    }
}
