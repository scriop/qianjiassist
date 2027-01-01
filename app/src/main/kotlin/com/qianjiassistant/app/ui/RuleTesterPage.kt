package com.qianjiassistant.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RuleMatcher
import com.qianjiassistant.app.core.findRuleCategoryItem
import com.qianjiassistant.app.core.rules.matchRuleCandidates
import com.qianjiassistant.app.data.LocalStore
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun RuleTesterPage(
    store: LocalStore,
    onBack: () -> Unit,
    backdrop: Backdrop? = null,
) {
    val settings by store.settings.collectAsState()
    val records by store.records.collectAsState()
    val groups by store.ruleGroups.collectAsState()
    val activeRules by store.rules.collectAsState()
    val categories by store.categories.collectAsState()

    val textState = rememberTextFieldState("")
    var testText by remember { mutableStateOf("") }
    var typeIndex by remember { mutableStateOf(0) }
    LaunchedEffect(textState) {
        snapshotFlow { textState.text.toString() }.collect { testText = it }
    }

    val testType = if (typeIndex == 1) BillType.INCOME else BillType.EXPENSE
    val recentMerchants = remember(records) {
        records.map { it.merchant.trim() }.filter { it.isNotBlank() }.distinct().take(20)
    }
    val recentItems = remember(recentMerchants) { listOf("选择最近商户填入") + recentMerchants }

    val trimmedInput = testText.trim()
            val match = remember(trimmedInput, testType, activeRules, settings, store) {
                RuleMatcher.match(
                    rules = activeRules,
                    merchant = trimmedInput,
                    remark = "",
                    type = testType,
                    settings = settings,
                    payMethodAccount = "",
                    lastBook = store.lastBookName(),
                    lastAccount = store.lastAccountName(),
                )
            }
            val candidates = remember(trimmedInput, testType, activeRules) {
                matchRuleCandidates(activeRules, trimmedInput, testType)
            }
            val groupNameById = remember(groups) {
                val map = HashMap<String, String>()
                for (g in groups) for (r in g.rules) map.putIfAbsent(r.id, g.name)
                map
            }

    AppGlassSecondaryScaffold(title = "规则试算", onBack = onBack) {
        item(key = "input_field") {
            TextField(
                state = textState,
                label = "商户名称或备注",
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 4.dp),
            )
        }
        item(key = "type_tabs") {
            CapsuleSegmentedTabs(
                tabs = listOf("支出", "收入"),
                selectedIndex = typeIndex,
                onSelect = { typeIndex = it },
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 10.dp, bottom = 12.dp),
            )
        }
        item(key = "recent_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                OverlayDropdownPreference(
                    items = recentItems,
                    selectedIndex = 0,
                    title = "从识别记录填入",
                    summary = if (recentMerchants.isEmpty()) "暂无识别记录可填入" else "选择最近一笔商户名作为测试输入",
                    enabled = recentMerchants.isNotEmpty(),
                    insideMargin = CompactRowMargin,
                    onSelectedIndexChange = { idx ->
                        if (idx > 0) {
                            recentItems.getOrNull(idx)?.let { m -> textState.setTextAndPlaceCursorAtEnd(m) }
                        }
                    },
                )
            }
        }

        item(key = "result_title") { SmallTitle(text = "试算结果") }

        if (trimmedInput.isEmpty()) {
            item(key = "result_empty") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    Text(
                        text = "输入商户名称或备注，实时查看会命中哪条规则、填入什么分类；试算不会创建或提交账单。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {

            val winning = match.rule
            if (winning == null) {
                item(key = "result_miss") {
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                        BasicComponent(
                            title = "未命中识别规则",
                            summary = (if (match.useCategoryPicker) {
                                "提交时将按设置调起钱迹面板选择分类（catechoose=1）"
                            } else {
                                "提交时不会自动填入分类，将在本确认面板手动选择分类"
                            }) + "\n账户与账本按「钱迹记账配置」默认规则处理。",
                        )
                    }
                }
            } else {
                val groupName = groupNameById[winning.id].orEmpty().ifBlank { "未知规则组" }
                val winLen = winning.keyword.trim().length
                item(key = "result_hit_header") {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.tertiaryContainer, contentColor = MiuixTheme.colorScheme.onSurface),
                    ) {
                        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp).clip(CircleShape).padding(2.dp),
                            )
                            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                                Text("已命中规则「${winning.keyword}」", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.primary)
                                Text("所属规则组：$groupName · 关键词长度 $winLen 字", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                    }
                }
                item(key = "result_hit_card") {
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                        if (match.useCategoryPicker) {
                            BasicComponent(
                                title = "目标分类：由钱迹面板选择（catechoose=1）",
                                summary = "规则命中了关键词，但分类按当前设置交由钱迹面板处理",
                            )
                        } else {
                            BasicComponent(
                                title = "目标分类：${match.categoryPath?.replace("/::/", " / ") ?: "未指定"}",
                                summary = "提交钱迹参数 catename = ${match.categoryPath.orEmpty()}",
                                endActions = {
                                    Text(
                                        text = "生效",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                                            .let { Modifier },
                                    )
                                },
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                        BasicComponent(
                            title = "账户与账本",
                            summary = "规则不指定，按「钱迹记账配置」默认规则处理",
                        )
                    }
                }

                val others = candidates.drop(1)
                if (others.isNotEmpty()) {
                    item(key = "others_title") { SmallTitle(text = "同时命中但未采用（${others.size}）") }
                    item(key = "others_card") {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            others.forEachIndexed { idx, r ->
                                val gName = groupNameById[r.id].orEmpty().ifBlank { "未知规则组" }
                                val len = r.keyword.trim().length
                                val reason = if (len < winLen) "较短未采用" else "同长度按顺序未采用"
                                val catItem = findRuleCategoryItem(r, categories)
                                BasicComponent(
                                    title = r.keyword,
                                    summary = "组：$gName · 长度 $len 字，$reason · 目标 ${r.displayCategory}",
                                    startAction = {
                                        ItemIcon(
                                            iconKey = catItem?.iconKey ?: "other",
                                            iconFileName = catItem?.iconFileName,
                                            size = 24.dp,
                                            categoryItem = catItem,
                                            applyTintToBitmap = true,
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    },
                                    insideMargin = CompactRowMargin,
                                )
                                if (idx < others.lastIndex) {
                                    HorizontalDivider(modifier = Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "footer_note") {
            Text(
                text = "试算完全在本机离线计算，与正式识别使用同一匹配逻辑，不会创建或提交账单；已停用的规则组或单条规则不参与试算。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}
