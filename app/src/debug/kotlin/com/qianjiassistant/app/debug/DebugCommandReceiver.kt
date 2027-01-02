package com.qianjiassistant.app.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.service.ConfirmOverlayManager
import com.qianjiassistant.app.service.OcrCoordinator
import com.qianjiassistant.app.service.OcrFallbackPrompt
import com.qianjiassistant.app.service.QianjiAccessibilityService
import com.qianjiassistant.app.service.WeChatAssistPill

class DebugCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val cmd = intent.getStringExtra("cmd") ?: return
        val store = LocalStore.get(context)
        val service = QianjiAccessibilityService.instance
        when (cmd) {
            "ocr_capture_now" -> {
                if (service != null) {
                    OcrCoordinator.requestScreenshotOcr(service, service.serviceScope, store, manualClick = true)
                }
            }
            "ocr_auto_now" -> {
                if (service != null) {
                    OcrCoordinator.requestScreenshotOcr(service, service.serviceScope, store, manualClick = false)
                }
            }
            "query_ocr_state" -> {
                OcrCoordinator.writeDebugState(context)
            }
            "test_parse_current" -> {
                if (service != null) {
                    val r = try { service.rootInActiveWindow } catch (_: Exception) { null }
                    val out = org.json.JSONObject()
                    if (r != null) {
                        val snap = service.toSnapshotRoot(r)
                        val pkg = r.packageName?.toString() ?: ""
                        r.recycle()
                        if (snap != null) {
                            val source = if (pkg == "com.eg.android.AlipayGphone") "支付宝" else "微信"
                            val useNewWechat = source == "微信" || com.qianjiassistant.app.service.SimGate.virtualPackage == "com.tencent.mm"
                            val resObj = if (useNewWechat) {
                                com.qianjiassistant.app.core.wechat.WechatBillRecognizer.parse(snap, System.currentTimeMillis(), store.settings.value)
                            } else {
                                com.qianjiassistant.app.core.PaymentRecognitionEngine.analyze(source, snap, System.currentTimeMillis(), isScrollEvent = false, candidate = null)
                            }
                            when (val res = resObj) {
                                is com.qianjiassistant.app.core.PageRecognition.Parsed -> {
                                    out.put("outcome", "Parsed").put("pageType", res.pageType.name)
                                        .put("merchant", res.payment.merchant).put("amountCents", res.payment.amountCents)
                                        .put("timeMillis", res.payment.timeMillis).put("hasExplicitTime", res.payment.hasExplicitTime)
                                        .put("hasOrderNo", !res.payment.orderNo.isNullOrBlank())
                                        .put("orderNoLen", res.payment.orderNo?.length ?: 0)
                                }
                                is com.qianjiassistant.app.core.PageRecognition.Rejected -> out.put("outcome", "Rejected").put("reason", res.reason).put("preM", res.prefillMerchant ?: "")
                                is com.qianjiassistant.app.core.PageRecognition.SilentSkip -> out.put("outcome", "SilentSkip").put("reason", res.reason)
                                else -> out.put("outcome", res.toString())
                            }
                        }
                    } else out.put("rootNull", true)
                    context.getSharedPreferences("qianji_assistant_store", android.content.Context.MODE_PRIVATE).edit().putString("debug_parse_now", out.toString()).commit()
                }
            }
            "show_manual_overlay" -> {
                val svc = service ?: QianjiAccessibilityService.instance
                if (svc != null) {
                    ConfirmOverlayManager.showManual(
                        svc,
                        intent.getStringExtra("sourceLabel") ?: "支付宝",
                        intent.getStringExtra("merchant") ?: "星巴克臻选咖啡",
                        intent.getLongExtra("amountCents", 2650L),
                    )

                }
            }
            "remove_matching_record" -> {
                val merchantFilter = intent.getStringExtra("merchant") ?: ""
                store.records.value.filter { merchantFilter.isEmpty() || it.merchant.contains(merchantFilter) }.forEach { store.removeRecord(it.id) }
            }
            "close_confirm_overlay" -> {
                ConfirmOverlayManager.dismiss()
            }
            "dismiss_overlays" -> {
                OcrFallbackPrompt.dismiss()
                WeChatAssistPill.dismiss()
                ConfirmOverlayManager.dismiss()
            }
            "start_sync" -> {
                if (service != null) {
                    com.qianjiassistant.app.service.AutoSyncController.start(service, store)
                }
            }
            "apply_curated_preset_rules" -> {
                val r = com.qianjiassistant.app.core.PresetRules.build(store.categories.value, emptyList())
                store.replaceRules(r.toAdd)
            }
            "stop_sync" -> {
                com.qianjiassistant.app.service.AutoSyncController.requestStop(service)
            }
            "cancel_sync" -> {
                com.qianjiassistant.app.service.AutoSyncController.requestCancel()
            }
            "apply_sync" -> {
                com.qianjiassistant.app.service.AutoSyncController.applySync(store, intent.getBooleanExtra("confirmPartial", false))
            }
            "set_collect_icons" -> {
                store.updateSettings { it.copy(collectIcons = intent.getBooleanExtra("value", true)) }
            }
            "set_direct_submit" -> {
                store.updateSettings { it.copy(directSubmit = intent.getBooleanExtra("value", false)) }
            }
            "set_shopping_settings" -> {
                store.updateSettings { s ->
                    s.copy(
                        enablePddOrderDetail = if (intent.hasExtra("pdd")) intent.getBooleanExtra("pdd", false) else s.enablePddOrderDetail,
                        enableJdOrderDetail = if (intent.hasExtra("jd")) intent.getBooleanExtra("jd", false) else s.enableJdOrderDetail,
                        enableTbOrderDetail = if (intent.hasExtra("tb")) intent.getBooleanExtra("tb", false) else s.enableTbOrderDetail,
                        enableVipOrderDetail = if (intent.hasExtra("vip")) intent.getBooleanExtra("vip", false) else s.enableVipOrderDetail,
                        shoppingAlwaysShowConfirm = if (intent.hasExtra("always_confirm")) intent.getBooleanExtra("always_confirm", false) else s.shoppingAlwaysShowConfirm,
                        serviceEnabled = if (intent.hasExtra("service_enabled")) intent.getBooleanExtra("service_enabled", true) else s.serviceEnabled,
                    )
                }
            }
            "clear_shopping_state" -> {
                com.qianjiassistant.app.data.ShoppingHistoryStore.get(context).clear()
                QianjiAccessibilityService.clearShoppingShortCooldowns()
                ConfirmOverlayManager.dismiss()
                com.qianjiassistant.app.service.ShoppingNotePrompt.dismiss()
                OcrFallbackPrompt.dismiss()
                val removeAll = intent.getBooleanExtra("clear_records", true)
                if (removeAll) {
                    store.records.value.toList().forEach { store.removeRecord(it.id) }
                }
            }
            "set_wx_sub_switches" -> {
                store.updateSettings { s ->
                    s.copy(
                        enableWechatIncomeDetail = if (intent.hasExtra("income")) intent.getBooleanExtra("income", false) else s.enableWechatIncomeDetail,
                        enableWechatRedPacketTransfer = if (intent.hasExtra("red")) intent.getBooleanExtra("red", false) else s.enableWechatRedPacketTransfer,
                        enableWechatWalletFlow = if (intent.hasExtra("wallet")) intent.getBooleanExtra("wallet", false) else s.enableWechatWalletFlow,
                    )
                }
            }
            "clear_local_records_all" -> {
                store.records.value.toList().forEach { store.removeRecord(it.id) }
            }
            "create_seed_record" -> {
                val seed = com.qianjiassistant.app.core.BillRecord(
                    id = java.util.UUID.randomUUID().toString(),
                    dedupKey = "seed-" + System.currentTimeMillis() + "-" + intent.getLongExtra("amountCents", 3870L),
                    source = intent.getStringExtra("source") ?: "微信",
                    type = com.qianjiassistant.app.core.BillType.EXPENSE,
                    amountCents = intent.getLongExtra("amountCents", 3870L),
                    merchant = intent.getStringExtra("merchant") ?: "测试商家",
                    payMethod = "零钱",
                    remark = intent.getStringExtra("remark") ?: "原始备注",
                    orderNo = null,
                    timeMillis = System.currentTimeMillis(),
                    status = if (intent.getStringExtra("status") == "SUBMITTED") com.qianjiassistant.app.core.RecordStatus.SUBMITTED else com.qianjiassistant.app.core.RecordStatus.PENDING,
                    categoryPath = null,
                    accountName = "微信",
                    accountName2 = null,
                    bookName = store.settings.value.defaultBook,
                    tags = "",
                    useCategoryPicker = false,
                    updatedAt = System.currentTimeMillis(),
                )
                store.addRecord(seed)
                if (intent.getStringExtra("status") == "SUBMITTED") {
                    store.updateRecord(seed.id) { r -> r.copy(status = com.qianjiassistant.app.core.RecordStatus.SUBMITTED) }
                }
            }
            "demo_review_preview" -> {
                val existingCats = store.categories.value
                val expenseRoots = existingCats.filter { it.type == com.qianjiassistant.app.core.BillType.EXPENSE && it.parentName.isNullOrBlank() }
                val stagedCats = mutableListOf<com.qianjiassistant.app.core.CategoryItem>()
                for ((idx, root) in expenseRoots.take(12).withIndex()) {
                    val kids = existingCats.filter { it.type == root.type && it.parentName == root.name }
                    if (idx != 3) stagedCats.add(root)
                    kids.forEachIndexed { kidx, kid ->
                        when {
                            idx == 0 && kidx == 0 -> stagedCats.add(kid.copy(iconKey = "gift"))
                            idx == 0 && kidx == 1 -> Unit
                            else -> stagedCats.add(kid)
                        }
                    }
                    if (idx == 0) {
                        stagedCats.add(com.qianjiassistant.app.core.CategoryItem(
                            id = "demo_new_sub", name = "演示新菜", parentName = root.name, type = root.type, iconKey = "food",
                        ))
                    }
                }
                if (intent.getBooleanExtra("withOrphan", false)) {
                    stagedCats.add(com.qianjiassistant.app.core.CategoryItem(
                        id = "demo_orphan", name = "演示孤儿二级", parentName = "不存在的一级名",
                        type = com.qianjiassistant.app.core.BillType.EXPENSE, iconKey = "food",
                    ))
                }
                val incomeStaged = existingCats.filter { it.type == com.qianjiassistant.app.core.BillType.INCOME }
                stagedCats.addAll(incomeStaged)
                val stagedAccs = store.accounts.value.mapIndexed { i, a ->
                    if (i == 0) a.copy(iconKey = "wallet") else a
                } + com.qianjiassistant.app.core.AccountItem(name = "演示新账户", typeLabel = "信用卡", iconKey = "card")
                val stagedBooks = store.books.value.map { it.copy(isDefault = true) } + com.qianjiassistant.app.core.BookItem(name = "演示新账本", isDefault = false)
                val partial = intent.getBooleanExtra("partial", false)
                com.qianjiassistant.app.service.AutoSyncBridge.update(
                    com.qianjiassistant.app.service.AutoSyncUiState(
                        active = false,
                        stateLabel = "等待预览确认",
                        isPreview = true,
                        previewSessionId = intent.getLongExtra("sessionId", System.currentTimeMillis()),
                        partial = partial,
                        statusMessage = if (partial) "手动停止于「收入分类」· 二级遍历 9 / 14" else "遍历完成（演示预览数据）",
                        partialFailureDetails = if (partial) listOf("工资：二级分类列表加载超时", "收入阶段：用户手动停止，后续一级未遍历") else emptyList(),
                        stagedCategories = stagedCats,
                        stagedAccounts = stagedAccs,
                        stagedBooks = stagedBooks,
                    )
                )
            }
        }
    }

    companion object {
        const val ACTION = "com.qianjiassistant.app.debug.ACTION"
    }
}
