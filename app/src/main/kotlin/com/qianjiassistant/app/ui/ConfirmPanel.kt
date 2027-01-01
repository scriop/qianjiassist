package com.qianjiassistant.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.BillDraft
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BookItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.Money
import com.qianjiassistant.app.core.QianjiContract
import com.qianjiassistant.app.core.SelectorMenuState
import com.qianjiassistant.app.core.SelectorMenuTarget
import com.qianjiassistant.app.core.TimeFormats
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTextFieldDefaults
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Keyboard
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val DISCOUNT_INVALID_MESSAGE = "优惠金额必须大于 0 且不能超过账单金额"

@Composable
private fun rememberSyncedTextFieldState(value: String, onValueChange: (String) -> Unit): TextFieldState {
    val state = rememberTextFieldState(value)
    val lastSyncedValue = remember(state) { mutableStateOf(value) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(state, value) {
        if (value != lastSyncedValue.value) {
            lastSyncedValue.value = value
            if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { currentOnValueChange(it) }
    }
    return state
}

@Composable
fun ConfirmPanelContent(
    record: BillRecord?,
    initialDraft: BillDraft,
    sourceLabel: String,
    categories: List<CategoryItem>,
    accounts: List<AccountItem>,
    books: List<BookItem> = emptyList(),
    qianjiPickerEnabled: Boolean = false,
    inGlassSheet: Boolean = true,
    backdrop: Backdrop? = null,
    onDismiss: () -> Unit,
    onIgnore: (() -> Unit)? = null,
    onSubmit: (draft: BillDraft) -> Unit,
) {
    var billType by remember { mutableStateOf(initialDraft.type) }
    var amountText by remember { mutableStateOf(initialDraft.amountCents?.let { Money.centsToString(it) } ?: "") }
    var remark by remember { mutableStateOf(initialDraft.remark) }
    var bookName by remember { mutableStateOf(initialDraft.bookName) }
    var accountName by remember { mutableStateOf(initialDraft.accountName) }
    var accountName2 by remember { mutableStateOf(initialDraft.accountName2.orEmpty()) }
    var timeText by remember { mutableStateOf(TimeFormats.format(initialDraft.timeMillis)) }
    var reimburseEnabled by remember { mutableStateOf(initialDraft.reimburse && initialDraft.type == BillType.EXPENSE) }
    var discountEnabled by remember { mutableStateOf(initialDraft.couponCents != null) }
    var discountText by remember { mutableStateOf(initialDraft.couponCents?.let { Money.centsToString(it) } ?: "") }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val initialPair = remember(initialDraft.categoryPath, categories, initialDraft.type) {
        if (initialDraft.type == BillType.TRANSFER) {
            null to null
        } else {
            val p = resolveInitialCategory(initialDraft.categoryPath, categories, initialDraft.type)
            val typeRoots = categories.filter { it.type == initialDraft.type && it.parentName.isNullOrBlank() }.map { it.name }
            val r = p.first?.takeIf { name -> name in typeRoots } ?: typeRoots.firstOrNull()
            val kids = if (r != null) categories.filter { it.type == initialDraft.type && it.parentName == r } else emptyList()
            val s = when {
                r == null -> null
                p.second != null -> p.second?.takeIf { sub -> kids.any { it.name == sub } } ?: kids.firstOrNull()?.name
                initialDraft.categoryPath.isNullOrBlank() -> kids.firstOrNull()?.name
                else -> null
            }
            r to s
        }
    }
    var selectedRoot by remember { mutableStateOf(initialPair.first) }
    var selectedSub by remember { mutableStateOf(initialPair.second) }

    var errorText by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var showTimeDialog by remember { mutableStateOf(false) }
    var menus by remember { mutableStateOf(SelectorMenuState()) }

    val remarkFieldState = rememberSyncedTextFieldState(remark, onValueChange = { value ->
        if (value != remark) {
            remark = value
            errorText = null
        }
    })
    val amountFieldState = rememberSyncedTextFieldState(amountText, onValueChange = { value ->
        if (value != amountText) {
            amountText = value
            errorText = null
        }
    })
    val discountFieldState = rememberSyncedTextFieldState(discountText, onValueChange = { value ->
        if (value != discountText) {
            discountText = value
            errorText = null
        }
    })
    val discountFocusRequester = remember { FocusRequester() }
    val bookFieldState = rememberSyncedTextFieldState(bookName, onValueChange = { value ->
        if (value != bookName) bookName = value
    })
    val accountFieldState = rememberSyncedTextFieldState(accountName, onValueChange = { value ->
        if (value != accountName) {
            accountName = value
            errorText = null
        }
    })
    val account2FieldState = rememberSyncedTextFieldState(accountName2, onValueChange = { value ->
        if (value != accountName2) {
            accountName2 = value
            errorText = null
        }
    })

    val roots = remember(categories, billType) {
        val forType = categories.filter { it.type == billType }
        val knownNames = forType.map { it.name }.toSet()
        forType.filter { it.parentName.isNullOrBlank() || it.parentName !in knownNames }
    }
    val childrenOfSelected = remember(categories, billType, selectedRoot) {
        val rootName = selectedRoot ?: return@remember emptyList()
        categories.filter { it.type == billType && it.parentName == rootName }
    }
    val selectedAccountItem = accounts.firstOrNull { it.name == accountName }
    val selectedAccount2Item = accounts.firstOrNull { it.name == accountName2 }
    val categoryPath = selectedCategoryPath(selectedRoot, selectedSub, billType)
    val horizontalMargin: Dp = 12.dp
    val selectedColor = MiuixTheme.colorScheme.onTertiaryContainer
    val panelBg = MiuixTheme.colorScheme.secondaryVariant
    val discountColor = discountSemanticColor()
    val discountBg = discountContainerColor()

    val categoryNameStyle = MiuixTheme.textStyles.footnote1
    val capsuleTextStyle = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
    val placeholderColor = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.65f)
    val remarkTextStyle = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface)
    val amountTextStyle = MiuixTheme.textStyles.title1.copy(
        fontSize = 24.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
        textAlign = TextAlign.End,
        color = amountColorForType(billType),
    )
    val discountTitleStyle = MiuixTheme.textStyles.title4.copy(
        fontSize = 17.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onSurface,
    )
    val discountAmountTextStyle = MiuixTheme.textStyles.title1.copy(
        fontSize = 26.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
        textAlign = TextAlign.End,
        color = discountColor,
    )
    val plainFieldColors = GlassTextFieldDefaults.textFieldColors(
        backgroundColor = Color.Transparent,
        labelColor = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.65f),
        borderColor = Color.Transparent,
    )

    fun trySubmit() {
        if (submitting) return
        if (!TimeFormats.isValidBillTime(timeText.trim())) {
            errorText = "时间格式有误，请重新选择时间"
            return
        }
        val parsedCents = Money.parseToCents(amountText)
        val millis = java.time.LocalDateTime.parse(
            timeText.trim(),
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        ).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val effectiveReimburse = billType == BillType.EXPENSE && reimburseEnabled
        var couponCents: Long? = null
        if (billType != BillType.TRANSFER && discountEnabled && discountText.isNotBlank()) {
            val parsedCoupon = Money.parseToCents(discountText)
            if (parsedCoupon == null || parsedCoupon <= 0L) {
                errorText = DISCOUNT_INVALID_MESSAGE
                return
            }
            couponCents = parsedCoupon
        }
        val effectivePicker = billType != BillType.TRANSFER && !effectiveReimburse &&
            qianjiPickerEnabled && categoryPath.isNullOrBlank()
        val draft = BillDraft(
            type = billType,
            amountCents = parsedCents,
            timeMillis = millis,
            remark = remark.trim(),
            categoryPath = if (billType == BillType.TRANSFER) null else categoryPath,
            useCategoryPicker = effectivePicker,
            bookName = bookName.trim(),
            accountName = accountName.trim(),
            accountName2 = accountName2.trim(),
            showResult = true,
            tags = initialDraft.tags,
            reimburse = effectiveReimburse,
            couponCents = couponCents,
        )
        val check = QianjiContract.build(draft)
        if (check.isFailure) {
            errorText = check.exceptionOrNull()?.message ?: "参数校验失败"
            return
        }
        errorText = null
        submitting = true
        onSubmit(draft)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .padding(bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().height(44.dp).padding(horizontal = horizontalMargin),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "确认账单",
                style = MiuixTheme.textStyles.title4,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "来源：$sourceLabel",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(
            modifier = Modifier.fillMaxWidth().height(44.dp).padding(horizontal = horizontalMargin),
            contentAlignment = Alignment.Center,
        ) {
            Box(modifier = Modifier.width(228.dp)) {
                CapsuleSegmentedTabs(
                    tabs = listOf(BillType.EXPENSE.label, BillType.INCOME.label, BillType.TRANSFER.label),
                    selectedIndex = billType.ordinal,
                    onSelect = { index ->
                        val nextType = BillType.entries[index]
                        if (nextType != billType) {
                            billType = nextType
                            errorText = null
                            if (nextType != BillType.EXPENSE) reimburseEnabled = false
                            if (nextType == BillType.TRANSFER) {
                                discountEnabled = false
                                discountText = ""
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                selectedRoot = null
                                selectedSub = null
                            } else {
                                val nextRoots = categories.filter { it.type == nextType }
                                val validRoot = selectedRoot?.takeIf { r -> nextRoots.any { it.name == r && it.parentName.isNullOrBlank() } }
                                selectedRoot = validRoot ?: nextRoots.firstOrNull { it.parentName.isNullOrBlank() }?.name
                                val kids = if (selectedRoot != null) categories.filter { it.type == nextType && it.parentName == selectedRoot } else emptyList()
                                selectedSub = kids.firstOrNull { it.name == selectedSub }?.name ?: kids.firstOrNull()?.name
                            }
                        }
                    },
                    backdrop = backdrop,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (record != null && (record.sourceChannel == "OCR" || !record.conflictNote.isNullOrBlank())) {
            val confPct = record.ocrConfidence?.let { "${(it * 100).toInt()}%" } ?: "—"
            Text(
                text = "本机离线识别 · 置信度 $confPct" + (if (record.conflictNote.isNullOrBlank()) "（请核对后保存）" else " · ${record.conflictNote}"),
                style = MiuixTheme.textStyles.body2,
                color = if (record.conflictNote.isNullOrBlank()) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = horizontalMargin),
            )
        }

        if (billType != BillType.TRANSFER) {
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = horizontalMargin)
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .height(208.dp),
                cornerRadius = 20.dp,
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (roots.isEmpty()) {
                        Text(
                            text = "暂无本地分类，保存后由钱迹使用默认分类",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    } else {
                        val expandedRowIndex = roots.indexOfFirst { it.name == selectedRoot }.let { if (it >= 0) it / 5 else -1 }
                        roots.chunked(5).forEachIndexed { rowIndex, rowRoots ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                rowRoots.forEach { root ->
                                    val isSelected = selectedRoot == root.name
                                    val fg = if (isSelected) selectedColor else MiuixTheme.colorScheme.onSurface
                                    Button(
                                        onClick = {
                                            selectedRoot = root.name
                                            val kids = categories.filter { it.type == billType && it.parentName == root.name }
                                            selectedSub = if (kids.isEmpty()) null else (selectedSub?.takeIf { s -> kids.any { it.name == s } } ?: kids.first().name)
                                            errorText = null
                                        },
                                        enabled = !submitting,
                                        modifier = Modifier
                                            .weight(1f)
                                            .semantics {
                                                selected = isSelected
                                                contentDescription = root.name
                                            },
                                        minWidth = 0.dp,
                                        minHeight = 58.dp,
                                        cornerRadius = 12.dp,
                                        insideMargin = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                                        colors = ButtonDefaults.buttonColors(color = Color.Transparent, contentColor = fg),
                                    ) {
                                        Column(
                                            Modifier.fillMaxWidth(),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .then(
                                                        if (isSelected) Modifier.clip(CircleShape)
                                                            .background(MiuixTheme.colorScheme.tertiaryContainer)
                                                        else Modifier
                                                    ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                ItemIcon(
                                                    iconKey = root.iconKey,
                                                    iconFileName = root.iconFileName,
                                                    size = 20.dp,
                                                    tint = if (isSelected) selectedColor else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                    applyTintToBitmap = true,
                                                    categoryItem = root,
                                                )
                                            }
                                            Text(
                                                text = root.name,
                                                style = categoryNameStyle,
                                                color = fg,
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                repeat(5 - rowRoots.size) { Spacer(Modifier.weight(1f)) }
                            }

                            if (rowIndex == expandedRowIndex && childrenOfSelected.isNotEmpty()) {
                                val selectedCol = rowRoots.indexOfFirst { it.name == selectedRoot }.coerceAtLeast(0)
                                Row(Modifier.fillMaxWidth().height(6.dp)) {
                                    repeat(5) { col ->
                                        Box(
                                            modifier = Modifier.weight(1f).fillMaxHeight(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (col == selectedCol) {
                                                Canvas(Modifier.width(12.dp).height(6.dp)) {
                                                    val tri = Path().apply {
                                                        moveTo(size.width / 2f, size.height)
                                                        lineTo(0f, 0f)
                                                        lineTo(size.width, 0f)
                                                        close()
                                                    }
                                                    drawPath(tri, panelBg)
                                                }
                                            }
                                        }
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 2.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(panelBg)
                                        .padding(vertical = 4.dp),
                                ) {
                                    childrenOfSelected.chunked(5).forEach { subRow ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            subRow.forEach { child ->
                                                val isSubSelected = selectedSub == child.name
                                                val fg = if (isSubSelected) selectedColor else MiuixTheme.colorScheme.onSurface
                                                Button(
                                                    onClick = {
                                                        selectedSub = child.name
                                                        errorText = null
                                                    },
                                                    enabled = !submitting,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .semantics {
                                                            selected = isSubSelected
                                                            contentDescription = child.name
                                                        },
                                                    minWidth = 0.dp,
                                                    minHeight = 50.dp,
                                                    cornerRadius = 10.dp,
                                                    insideMargin = PaddingValues(horizontal = 1.dp, vertical = 3.dp),
                                                    colors = ButtonDefaults.buttonColors(color = Color.Transparent, contentColor = fg),
                                                ) {
                                                    Column(
                                                        Modifier.fillMaxWidth(),
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                                    ) {
                                                        ItemIcon(
                                                            iconKey = child.iconKey,
                                                            iconFileName = child.iconFileName,
                                                            size = 20.dp,
                                                            tint = if (isSubSelected) selectedColor else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                            applyTintToBitmap = true,
                                                            categoryItem = child,
                                                        )
                                                        Text(
                                                            text = child.name,
                                                            style = categoryNameStyle,
                                                            color = fg,
                                                            textAlign = TextAlign.Center,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                            repeat(5 - subRow.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).height(208.dp).padding(horizontal = horizontalMargin),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val accountDropdownItems = { selectedName: String, onPick: (String) -> Unit ->
                    accounts.map { acc ->
                        DropdownItem(
                            text = acc.name,
                            selected = selectedName == acc.name,
                            icon = { m ->
                                Box(modifier = m, contentAlignment = Alignment.Center) {
                                    ItemIcon(
                                        iconKey = acc.iconKey,
                                        iconFileName = acc.iconFileName,
                                        brandHint = acc.name,
                                        size = 20.dp,
                                        accountItem = acc,
                                    )
                                }
                            },
                            onClick = { onPick(acc.name); errorText = null },
                        )
                    }
                }
                if (accounts.isNotEmpty()) {
                    TransferAccountCard(
                        label = "转入账户",
                        value = accountName2.ifBlank { "未设置" },
                        logo = {
                            ItemIcon(
                                iconKey = selectedAccount2Item?.iconKey ?: "wallet",
                                iconFileName = selectedAccount2Item?.iconFileName,
                                brandHint = accountName2,
                                size = 32.dp,
                                accountItem = selectedAccount2Item,
                            )
                        },
                        show = menus.account2,
                        onOpen = { menus = menus.open(SelectorMenuTarget.Account2) },
                        onDismiss = { menus = menus.closeAll() },
                        enabled = !submitting,
                        backdrop = backdrop,
                        items = accountDropdownItems(accountName2) { accountName2 = it },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    TransferAccountCard(
                        label = "转出账户",
                        value = accountName.ifBlank { "未设置" },
                        logo = {
                            ItemIcon(
                                iconKey = selectedAccountItem?.iconKey ?: "wallet",
                                iconFileName = selectedAccountItem?.iconFileName,
                                brandHint = accountName,
                                size = 32.dp,
                                accountItem = selectedAccountItem,
                            )
                        },
                        show = menus.account,
                        onOpen = { menus = menus.open(SelectorMenuTarget.Account) },
                        onDismiss = { menus = menus.closeAll() },
                        enabled = !submitting,
                        backdrop = backdrop,
                        items = accountDropdownItems(accountName) { accountName = it },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                } else {
                    GlassCard(modifier = Modifier.fillMaxWidth().weight(1f), cornerRadius = 20.dp) {
                        TextField(
                            state = account2FieldState,
                            label = "转入账户（转账必填）",
                            useLabelAsPlaceholder = true,
                            enabled = !submitting,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    GlassCard(modifier = Modifier.fillMaxWidth().weight(1f), cornerRadius = 20.dp) {
                        TextField(
                            state = accountFieldState,
                            label = "转出账户（转账必填）",
                            useLabelAsPlaceholder = true,
                            enabled = !submitting,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalMargin),
        ) {
            GlassCard(
                modifier = Modifier.fillMaxWidth().height(62.dp),
                cornerRadius = 20.dp,
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.secondaryVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "#",
                            style = MiuixTheme.textStyles.body1,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier.weight(1f).height(40.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        GlassTextField(
                            state = remarkFieldState,
                            modifier = Modifier.fillMaxWidth(),
                            insideMargin = DpSize(4.dp, 0.dp),
                            colors = plainFieldColors,
                            label = "",
                            useLabelAsPlaceholder = false,
                            enabled = !submitting,
                            textStyle = remarkTextStyle,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                        if (remark.isEmpty()) {
                            Text(
                                text = "点此输入备注…",
                                style = remarkTextStyle.copy(color = placeholderColor),
                                textAlign = TextAlign.Start,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier.width(108.dp).height(40.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        GlassTextField(
                            state = amountFieldState,
                            modifier = Modifier.fillMaxWidth(),
                            insideMargin = DpSize(2.dp, 0.dp),
                            colors = plainFieldColors,
                            label = "",
                            useLabelAsPlaceholder = false,
                            enabled = !submitting,
                            textStyle = amountTextStyle,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                        if (amountText.isEmpty()) {
                            Text(
                                text = "0.00",
                                style = amountTextStyle.copy(color = placeholderColor),
                                textAlign = TextAlign.End,
                                modifier = Modifier.align(Alignment.CenterEnd),
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = discountEnabled && billType != BillType.TRANSFER,
                enter = expandVertically(),
                exit = shrinkVertically(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth().height(62.dp),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = !submitting) {
                                        try {
                                            discountFocusRequester.requestFocus()
                                        } catch (_: IllegalStateException) {
                                        }
                                        keyboardController?.show()
                                    },
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(text = "优惠", style = discountTitleStyle, maxLines = 1)
                                Text(
                                    text = "此处输入你的优惠金额",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier.width(110.dp).height(40.dp),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                GlassTextField(
                                    state = discountFieldState,
                                    modifier = Modifier.fillMaxWidth().focusRequester(discountFocusRequester),
                                    insideMargin = DpSize(2.dp, 0.dp),
                                    colors = plainFieldColors,
                                    label = "",
                                    useLabelAsPlaceholder = false,
                                    enabled = !submitting,
                                    textStyle = discountAmountTextStyle,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                )
                                if (discountText.isEmpty()) {
                                    Text(
                                        text = "0.00",
                                        style = discountAmountTextStyle.copy(color = placeholderColor),
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.align(Alignment.CenterEnd),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (books.isNotEmpty()) {
            val bookAnchor = rememberGlassPopupAnchor()
            Box(
                modifier = Modifier.fillMaxWidth().height(28.dp).padding(horizontal = horizontalMargin).glassPopupAnchorContent(bookAnchor),
                contentAlignment = Alignment.CenterStart,
            ) {
                Button(
                    onClick = { menus = menus.open(SelectorMenuTarget.Book) },
                    enabled = !submitting,
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(
                        color = Color.Transparent,
                        contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    ),
                    modifier = Modifier
                        .glassPopupAnchor(bookAnchor, cornerRadius = 16.dp)
                        .semantics { contentDescription = "选择账本，当前：$bookName" },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "账本：${bookName.ifBlank { "未设置" }}",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            GlassSelectorPopupHost(
                show = menus.book,
                onDismissRequest = { menus = menus.closeAll() },
                anchor = bookAnchor,
                anchorContent = {
                    Box(modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                        Text(
                            text = "账本：${bookName.ifBlank { "未设置" }}",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                },
                entry = DropdownEntry(
                    items = books.map { b ->
                        DropdownItem(
                            text = b.name,
                            selected = bookName == b.name,
                            onClick = { bookName = b.name; errorText = null },
                        )
                    }
                ),
                backdrop = backdrop,
                maxHeight = dropdownMaxHeight(books.size),
            )
        } else {
            TextField(
                state = bookFieldState,
                label = "账本",
                useLabelAsPlaceholder = true,
                enabled = !submitting,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalMargin),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().height(40.dp).padding(horizontal = horizontalMargin),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (billType != BillType.TRANSFER) {
                if (accounts.isNotEmpty()) {
                    AccountToolCapsule(
                        text = accountName.ifBlank { "未设置" },
                        logo = {
                            ItemIcon(
                                iconKey = selectedAccountItem?.iconKey ?: "wallet",
                                iconFileName = selectedAccountItem?.iconFileName,
                                brandHint = accountName,
                                size = 20.dp,
                                accountItem = selectedAccountItem,
                            )
                        },
                        show = menus.account,
                        onOpen = { menus = menus.open(SelectorMenuTarget.Account) },
                        onDismiss = { menus = menus.closeAll() },
                        enabled = !submitting,
                        backdrop = backdrop,
                        items = accounts.map { acc ->
                            DropdownItem(
                                text = acc.name,
                                selected = accountName == acc.name,
                                icon = { m ->
                                    Box(modifier = m, contentAlignment = Alignment.Center) {
                                        ItemIcon(
                                            iconKey = acc.iconKey,
                                            iconFileName = acc.iconFileName,
                                            brandHint = acc.name,
                                            size = 20.dp,
                                            accountItem = acc,
                                        )
                                    }
                                },
                                onClick = { accountName = acc.name; errorText = null },
                            )
                        },
                        modifier = Modifier.widthIn(max = 118.dp),
                        textStyle = capsuleTextStyle,
                        contentDescription = "账户：$accountName",
                    )
                } else {
                    TextField(
                        state = accountFieldState,
                        label = "账户",
                        useLabelAsPlaceholder = true,
                        enabled = !submitting,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.width(116.dp),
                    )
                }
            }

            ToolCapsuleButton(
                onClick = { menus = menus.closeAll(); showTimeDialog = true },
                enabled = !submitting,
                modifier = if (billType == BillType.TRANSFER) Modifier.width(112.dp) else Modifier.weight(1f),
                backgroundColor = MiuixTheme.colorScheme.secondaryVariant,
                contentDescription = "时间：" + shortTimeText(timeText),
            ) {
                Text(
                    text = shortTimeText(timeText),
                    style = capsuleTextStyle,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (billType != BillType.TRANSFER) {
                val reimburseActive = reimburseEnabled && billType == BillType.EXPENSE
                ToolCapsuleButton(
                    onClick = {
                        if (billType == BillType.EXPENSE) reimburseEnabled = !reimburseEnabled
                    },
                    enabled = !submitting && billType == BillType.EXPENSE,
                    modifier = Modifier.weight(1f),
                    backgroundColor = if (reimburseActive) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryVariant,
                    contentDescription = if (reimburseActive) "关闭报销" else "开启报销",
                ) {
                    Text(
                        text = "报销",
                        style = capsuleTextStyle,
                        color = if (reimburseActive) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(30.dp),
                    )
                    Box(
                        modifier = Modifier.padding(start = 4.dp).size(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (reimburseActive) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(MiuixTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(10.dp),
                                )
                            }
                        }
                    }
                }

                ToolCapsuleButton(
                    onClick = {
                        if (!discountEnabled) {
                            discountEnabled = true
                            errorText = null
                        } else {
                            discountEnabled = false
                            discountText = ""
                            errorText = null
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                    },
                    enabled = !submitting,
                    modifier = Modifier.weight(1f),
                    backgroundColor = if (discountEnabled) discountBg else MiuixTheme.colorScheme.secondaryVariant,
                    contentDescription = if (discountEnabled) "关闭并清除优惠" else "开启优惠",
                ) {
                    Text(
                        text = "优惠",
                        style = capsuleTextStyle,
                        color = if (discountEnabled) discountColor else MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(30.dp),
                    )
                    Box(
                        modifier = Modifier.padding(start = 4.dp).size(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (discountEnabled) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(discountColor),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Close),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(10.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText.orEmpty(),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalMargin)
                    .heightIn(min = 20.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = horizontalMargin),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { if (!submitting) { if (onIgnore != null) onIgnore() else onDismiss() } },
                modifier = Modifier.weight(1f),
                enabled = !submitting,
                minHeight = 50.dp,
                cornerRadius = 16.dp,
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
            ) { Text("忽略", style = MiuixTheme.textStyles.button) }
            Button(
                onClick = { trySubmit() },
                modifier = Modifier.weight(1f),
                enabled = !submitting,
                minHeight = 50.dp,
                cornerRadius = 16.dp,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text(if (submitting) "保存中…" else "保存", style = MiuixTheme.textStyles.button) }
        }
    }

    TimePickerDialogContent(
        show = showTimeDialog,
        timeText = timeText,
        backdrop = backdrop,
        onDismiss = { showTimeDialog = false },
        onConfirm = { newText ->
            timeText = newText
            showTimeDialog = false
        },
    )
}

@Composable
private fun ToolCapsuleButton(
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    backgroundColor: Color,
    contentDescription: String,
    cornerRadius: Dp = 20.dp,
    content: @Composable () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.semantics { this.contentDescription = contentDescription },
        minWidth = 0.dp,
        minHeight = 40.dp,
        cornerRadius = cornerRadius,
        insideMargin = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(color = backgroundColor),
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content()
        }
    }
}

@Composable
private fun AccountToolCapsule(
    text: String,
    logo: @Composable () -> Unit,
    show: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    enabled: Boolean,
    backdrop: Backdrop?,
    items: List<DropdownItem>,
    modifier: Modifier = Modifier,
    textStyle: TextStyle,
    contentDescription: String,
) {
    val cornerRadius: Dp = 20.dp
    val anchor = rememberGlassPopupAnchor()
    val content: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) { logo() }
            Spacer(Modifier.width(4.dp))
            Text(
                text = text,
                style = textStyle,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
    Box(modifier = modifier.glassPopupAnchorContent(anchor)) {
        Button(
            onClick = onOpen,
            enabled = enabled,
            modifier = Modifier
                .glassPopupAnchor(anchor, cornerRadius = cornerRadius)
                .semantics { this.contentDescription = contentDescription },
            minWidth = 0.dp,
            minHeight = 40.dp,
            cornerRadius = cornerRadius,
            insideMargin = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
        ) { content() }
    }
    GlassSelectorPopupHost(
        show = show,
        onDismissRequest = onDismiss,
        anchor = anchor,
        anchorContent = {
            Box(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp)) { content() }
        },
        entry = DropdownEntry(items = items),
        backdrop = backdrop,
        maxHeight = dropdownMaxHeight(items.size),
    )
}

internal fun dropdownMaxHeight(itemCount: Int): Dp =
    minOf(44.dp * itemCount.coerceAtLeast(1) + 24.dp, 380.dp)

@Composable
private fun TransferAccountCard(
    label: String,
    value: String,
    logo: @Composable () -> Unit,
    show: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    enabled: Boolean,
    backdrop: Backdrop?,
    items: List<DropdownItem>,
    modifier: Modifier = Modifier,
) {
    val cornerRadius: Dp = 20.dp
    val anchor = rememberGlassPopupAnchor()
    Box(modifier = modifier.glassPopupAnchorContent(anchor)) {
        GlassCard(
            modifier = Modifier.fillMaxWidth().fillMaxHeight().glassPopupAnchor(anchor, cornerRadius = cornerRadius),
            cornerRadius = cornerRadius,
            insideMargin = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Button(
                onClick = onOpen,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .semantics { contentDescription = "$label：$value" },
                minWidth = 0.dp,
                minHeight = 0.dp,
                cornerRadius = 14.dp,
                insideMargin = PaddingValues(horizontal = 2.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(color = Color.Transparent),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = label,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                        Text(
                            text = value,
                            style = MiuixTheme.textStyles.title4.copy(fontWeight = FontWeight.Medium),
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) { logo() }
                }
            }
        }
    }
    GlassSelectorPopupHost(
        show = show,
        onDismissRequest = onDismiss,
        anchor = anchor,
        anchorContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = "$label：$value",
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        entry = DropdownEntry(items = items),
        backdrop = backdrop,
        maxHeight = dropdownMaxHeight(items.size),
    )
}

internal fun validateTimeInputs(
    y: String,
    m: String,
    d: String,
    h: String,
    min: String,
    second: Int = 0,
): Pair<java.time.LocalDateTime?, String?> {
    val yi = y.trim().toIntOrNull() ?: return null to "请完整输入年、月、日、时、分"
    val mi = m.trim().toIntOrNull() ?: return null to "请完整输入年、月、日、时、分"
    val di = d.trim().toIntOrNull() ?: return null to "请完整输入年、月、日、时、分"
    val hi = h.trim().toIntOrNull() ?: return null to "请完整输入年、月、日、时、分"
    val mini = min.trim().toIntOrNull() ?: return null to "请完整输入年、月、日、时、分"
    if (yi !in 2000..2100) return null to "年份需在 2000-2100 之间"
    if (mi !in 1..12) return null to "月份需在 1-12 之间"
    val daysInMonth = java.time.YearMonth.of(yi, mi).lengthOfMonth()
    if (di !in 1..daysInMonth) return null to "日期超出当月天数"
    if (hi !in 0..23) return null to "小时需在 0-23 之间"
    if (mini !in 0..59) return null to "分钟需在 0-59 之间"
    return java.time.LocalDateTime.of(yi, mi, di, hi, mini, second.coerceIn(0, 59)) to null
}

@Composable
private fun TimePickerDialogContent(
    show: Boolean,
    timeText: String,
    backdrop: Backdrop?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val parsed = remember(timeText) {
        try {
            java.time.LocalDateTime.parse(
                timeText.trim(),
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            )
        } catch (_: Exception) {
            java.time.LocalDateTime.now()
        }
    }
    var year by remember(parsed, show) { mutableIntStateOf(parsed.year) }
    var month by remember(parsed, show) { mutableIntStateOf(parsed.monthValue) }
    var day by remember(parsed, show) { mutableIntStateOf(parsed.dayOfMonth) }
    var hour by remember(parsed, show) { mutableIntStateOf(parsed.hour) }
    var minute by remember(parsed, show) { mutableIntStateOf(parsed.minute) }
    val maxDay = remember(year, month) { java.time.YearMonth.of(year, month).lengthOfMonth() }
    val safeDay = day.coerceAtMost(maxDay)

    var manualInputMode by remember(show) { mutableStateOf(false) }
    var pendingFocusIndex by remember(show) { mutableIntStateOf(-1) }
    var timeInputError by remember(show) { mutableStateOf<String?>(null) }

    var yearInput by remember(show) { mutableStateOf(parsed.year.toString()) }
    var monthInput by remember(show) { mutableStateOf(parsed.monthValue.toString()) }
    var dayInput by remember(show) { mutableStateOf(parsed.dayOfMonth.toString()) }
    var hourInput by remember(show) { mutableStateOf(parsed.hour.toString()) }
    var minuteInput by remember(show) { mutableStateOf(parsed.minute.toString()) }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequesters = remember { List(5) { FocusRequester() } }

    val yearFieldState = rememberSyncedTextFieldState(yearInput) { yearInput = it; timeInputError = null }
    val monthFieldState = rememberSyncedTextFieldState(monthInput) { monthInput = it; timeInputError = null }
    val dayFieldState = rememberSyncedTextFieldState(dayInput) { dayInput = it; timeInputError = null }
    val hourFieldState = rememberSyncedTextFieldState(hourInput) { hourInput = it; timeInputError = null }
    val minuteFieldState = rememberSyncedTextFieldState(minuteInput) { minuteInput = it; timeInputError = null }

    fun hideKeyboardAndClearFocus() {
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    fun confirmWithValues(y: Int, m: Int, d: Int, h: Int, min: Int) {
        val safeD = d.coerceAtMost(java.time.YearMonth.of(y, m).lengthOfMonth())
        val dt = java.time.LocalDateTime.of(y, m, safeD, h, min, parsed.second)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        hideKeyboardAndClearFocus()
        onConfirm(TimeFormats.format(dt))
    }

    fun handleDismiss() {
        hideKeyboardAndClearFocus()
        onDismiss()
    }

    fun enterManualMode(focusIndex: Int) {
        yearInput = year.toString()
        monthInput = month.toString()
        dayInput = safeDay.toString()
        hourInput = hour.toString()
        minuteInput = minute.toString()
        timeInputError = null
        pendingFocusIndex = focusIndex
        manualInputMode = true
    }

    fun leaveManualToWheel() {
        val y = yearInput.trim().toIntOrNull()?.takeIf { it in 2000..2100 } ?: year
        val m = monthInput.trim().toIntOrNull()?.takeIf { it in 1..12 } ?: month
        year = y
        month = m
        val dMax = java.time.YearMonth.of(y, m).lengthOfMonth()
        val d = dayInput.trim().toIntOrNull()
        day = (if (d != null && d in 1..dMax) d else day).coerceAtMost(dMax)
        hourInput.trim().toIntOrNull()?.takeIf { it in 0..23 }?.let { hour = it }
        minuteInput.trim().toIntOrNull()?.takeIf { it in 0..59 }?.let { minute = it }
        timeInputError = null
        pendingFocusIndex = -1
        manualInputMode = false
        hideKeyboardAndClearFocus()
    }

    fun onConfirmClick() {
        hideKeyboardAndClearFocus()
        if (!manualInputMode) {
            confirmWithValues(year, month, safeDay, hour, minute)
        } else {
            val (dt, err) = validateTimeInputs(yearInput, monthInput, dayInput, hourInput, minuteInput, parsed.second)
            if (dt != null && err == null) {
                timeInputError = null
                val millis = dt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                onConfirm(TimeFormats.format(millis))
            } else {
                timeInputError = err ?: "时间格式有误"
            }
        }
    }

    LaunchedEffect(manualInputMode, pendingFocusIndex) {
        if (manualInputMode && pendingFocusIndex in 0..4) {
            val index = pendingFocusIndex
            withFrameNanos { }
            try {
                focusRequesters[index].requestFocus()
                keyboardController?.show()
            } catch (_: IllegalStateException) {
            }
            pendingFocusIndex = -1
        }
    }

    val columnWeights = listOf(1.36f, 1f, 1f, 1f, 1f)
    val labels = listOf("年", "月", "日", "时", "分")
    val hintYear = yearInput.trim().toIntOrNull()?.takeIf { it in 1..9999 } ?: year
    val hintMonth = monthInput.trim().toIntOrNull()?.takeIf { it in 1..12 } ?: month
    val maxDayForHint = java.time.YearMonth.of(hintYear, hintMonth).lengthOfMonth()
    val rangeHints = listOf("2000-2100", "1-12", "1-$maxDayForHint", "0-23", "0-59")
    val inputStates = listOf(yearFieldState, monthFieldState, dayFieldState, hourFieldState, minuteFieldState)

    GlassDialog(
        show = show,
        onDismissRequest = { handleDismiss() },
        backdrop = backdrop,
        largeScreen = true,
        title = null,
        summary = null,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth().height(44.dp)) {
                Text(
                    text = "选择时间",
                    style = MiuixTheme.textStyles.title4,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.Center),
                )
                IconButton(
                    onClick = { if (manualInputMode) leaveManualToWheel() else enterManualMode(-1) },
                    modifier = Modifier.align(Alignment.CenterEnd),
                    minWidth = 44.dp,
                    minHeight = 44.dp,
                    backgroundColor = if (manualInputMode) MiuixTheme.colorScheme.tertiaryContainer else Color.Transparent,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Keyboard),
                        contentDescription = if (manualInputMode) "切换为滚轮选择" else "切换为手动输入",
                        tint = if (manualInputMode) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().height(32.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                labels.forEachIndexed { index, label ->
                    TextButton(
                        text = label,
                        onClick = { enterManualMode(index) },
                        modifier = Modifier.weight(columnWeights[index]),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                        cornerRadius = 16.dp,
                        insideMargin = PaddingValues(0.dp),
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                        textStyle = MiuixTheme.textStyles.body2,
                    )
                }
            }

            val pickerAreaHeight = 126.dp
            Box(modifier = Modifier.fillMaxWidth().height(pickerAreaHeight)) {
                Crossfade(
                    targetState = manualInputMode,
                    modifier = Modifier.fillMaxSize(),
                ) { manual ->
                    if (!manual) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            NumberPicker(
                                value = year,
                                onValueChange = { year = it; day = day.coerceAtMost(java.time.YearMonth.of(it, month).lengthOfMonth()) },
                                range = 2000..2100,
                                visibleItemCount = 3,
                                wrapAround = false,
                                label = { it.toString() },
                                modifier = Modifier.weight(columnWeights[0]),
                            )
                            NumberPicker(
                                value = month,
                                onValueChange = { month = it; day = day.coerceAtMost(java.time.YearMonth.of(year, it).lengthOfMonth()) },
                                range = 1..12,
                                visibleItemCount = 3,
                                wrapAround = true,
                                label = { if (it < 10) "0$it" else it.toString() },
                                modifier = Modifier.weight(columnWeights[1]),
                            )
                            NumberPicker(
                                value = safeDay,
                                onValueChange = { day = it },
                                range = 1..maxDay,
                                visibleItemCount = 3,
                                wrapAround = true,
                                label = { if (it < 10) "0$it" else it.toString() },
                                modifier = Modifier.weight(columnWeights[2]),
                            )
                            NumberPicker(
                                value = hour,
                                onValueChange = { hour = it },
                                range = 0..23,
                                visibleItemCount = 3,
                                wrapAround = true,
                                label = { if (it < 10) "0$it" else it.toString() },
                                modifier = Modifier.weight(columnWeights[3]),
                            )
                            NumberPicker(
                                value = minute,
                                onValueChange = { minute = it },
                                range = 0..59,
                                visibleItemCount = 3,
                                wrapAround = true,
                                label = { if (it < 10) "0$it" else it.toString() },
                                modifier = Modifier.weight(columnWeights[4]),
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            labels.indices.forEach { index ->
                                Box(
                                    modifier = Modifier.weight(columnWeights[index]).fillMaxHeight(),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .fillMaxWidth()
                                            .padding(top = 38.dp)
                                            .height(50.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        GlassTextField(
                                            state = inputStates[index],
                                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequesters[index]),
                                            insideMargin = DpSize(4.dp, 8.dp),
                                            textStyle = MiuixTheme.textStyles.title3.copy(textAlign = TextAlign.Center),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                            onKeyboardAction = { onConfirmClick() },
                                            lineLimits = TextFieldLineLimits.SingleLine,
                                        )
                                    }
                                    Text(
                                        text = rangeHints[index],
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .fillMaxWidth()
                                            .padding(top = 94.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier.fillMaxWidth().height(20.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (!timeInputError.isNullOrBlank()) {
                    Text(
                        text = timeInputError.orEmpty(),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassDialogButton(
                    onClick = { handleDismiss() },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Normal,
                ) { Text("取消", style = MiuixTheme.textStyles.button) }
                GlassDialogButton(
                    onClick = { onConfirmClick() },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                ) { Text("确定", style = MiuixTheme.textStyles.button) }
            }
        }
    }
}

internal fun shortTimeText(timeText: String): String {
    val t = timeText.trim()
    if (t.length < 16) return t
    val today = java.time.LocalDate.now().toString()
    return if (t.substring(0, 10) == today) "今天 ${t.substring(11, 16)}" else t.substring(5, 16)
}

internal fun resolveInitialCategory(path: String?, categories: List<CategoryItem>, type: BillType): Pair<String?, String?> {
    if (path.isNullOrBlank() || type == BillType.TRANSFER) {
        return null to null
    }
    if (path.contains("/::/")) {
        val parts = path.split("/::/", limit = 2)
        return parts[0] to parts[1]
    }
    val asSub = categories.firstOrNull { it.type == type && it.name == path && !it.parentName.isNullOrBlank() }
    if (asSub != null) return asSub.parentName to asSub.name
    return path to null
}

internal fun selectedCategoryPath(root: String?, sub: String?, type: BillType): String? {
    if (type == BillType.TRANSFER || root.isNullOrBlank()) return null
    if (!sub.isNullOrBlank()) return "$root/::/$sub"
    return root
}
