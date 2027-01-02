package com.qianjiassistant.app.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.qianjiassistant.app.core.BillDraft
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.ReviewCategoryEdits
import com.qianjiassistant.app.core.SyncEntryDestination
import com.qianjiassistant.app.core.SyncReviewLogic
import com.qianjiassistant.app.core.encodeAssetOverride
import com.qianjiassistant.app.core.toDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.data.QianjiLauncher
import com.qianjiassistant.app.data.UpdateController
import com.qianjiassistant.app.service.AutoSyncBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.BookmarkFill
import top.yukonga.miuix.kmp.icon.symbol.HomeFill
import top.yukonga.miuix.kmp.icon.symbol.NotesFill
import top.yukonga.miuix.kmp.icon.symbol.SettingsFill
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.springAnimateToPage

@Stable
private class ShellSelectionCoordinator(
    private val pagerState: PagerState,
    private val scope: CoroutineScope,
) {
    var selectedIndex by mutableIntStateOf(pagerState.currentPage)
        private set
    var isNavigating by mutableStateOf(false)
        private set

    private var generation = 0
    private var activeJob: Job? = null

    fun select(target: Int) {
        if (target !in 0 until pagerState.pageCount) return
        if (target == selectedIndex && !isNavigating) return
        val token = ++generation
        activeJob?.cancel()
        selectedIndex = target
        isNavigating = true
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (kotlin.math.abs(target - pagerState.currentPage) == 1) {
                    pagerState.springAnimateToPage(target)
                } else {
                    pagerState.scrollToPage(target)
                }
            } finally {
                if (token == generation) {
                    isNavigating = false
                    selectedIndex = pagerState.currentPage
                    activeJob = null
                }
            }
        }
        activeJob = job
        job.start()
    }

    fun syncFromCurrentPage(currentPage: Int) {
        if (!isNavigating) selectedIndex = currentPage
    }
}

@Composable
private fun rememberShellSelection(pagerState: PagerState): ShellSelectionCoordinator {
    val scope = rememberCoroutineScope()
    val coordinator = remember(pagerState, scope) { ShellSelectionCoordinator(pagerState, scope) }
    LaunchedEffect(pagerState, coordinator) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { coordinator.syncFromCurrentPage(it) }
    }
    return coordinator
}

@Composable
private fun DetailRouteBackdrop(
    record: Boolean,
    backdrop: LayerBackdrop,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (record) Modifier.layerBackdrop(backdrop) else Modifier),
    ) {
        content()
    }
}

@Composable
fun MainScreen(
    store: LocalStore,
    permissionRefreshTick: Int,
    openRecordRequest: String?,
    onConsumeOpenRecordRequest: () -> Unit,
    openSyncRequest: Boolean,
    onConsumeOpenSyncRequest: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
) {
    val context = LocalContext.current
    val updateController = remember(context) { UpdateController.get(context) }
    val updateUiState by updateController.uiState.collectAsState()
    val currentVersion = remember(context) { appVersionName(context) }
    val backStack = rememberNavBackStack<AppRoute>(AppRoute.Shell)
    val pagerState = rememberPagerState(pageCount = { 4 })
    val selection = rememberShellSelection(pagerState)
    val blurSupported = isRuntimeShaderSupported()
    val shellBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    val settings by store.settings.collectAsState()
    val categories by store.categories.collectAsState()
    val accounts by store.accounts.collectAsState()
    val records by store.records.collectAsState()
    val syncState by AutoSyncBridge.uiState.collectAsState()

    val navItems = remember {
        val weight = SymbolWeights.Regular
        listOf(
            GlassNavigationItem(MiuixIcons.Symbol.HomeFill.toImageVector(weight = weight), "首页", "首页"),
            GlassNavigationItem(MiuixIcons.Symbol.NotesFill.toImageVector(weight = weight), "识别记录", "识别记录"),
            GlassNavigationItem(MiuixIcons.Symbol.BookmarkFill.toImageVector(weight = weight), "规则", "规则"),
            GlassNavigationItem(MiuixIcons.Symbol.SettingsFill.toImageVector(weight = weight), "设置", "设置"),
        )
    }

    var confirmRecordId by remember { mutableStateOf<String?>(null) }
    var manualSheetOpen by remember { mutableStateOf(false) }
    var presentedRecord by remember { mutableStateOf<BillRecord?>(null) }
    var presentedDraft by remember { mutableStateOf<BillDraft?>(null) }
    var presentedSessionKey by remember { mutableIntStateOf(0) }

    var detailRecord by remember { mutableStateOf<BillRecord?>(null) }
    var showDetailDialog by remember { mutableStateOf(false) }
    var detailDeleteConfirm by remember { mutableStateOf(false) }
    var detailBusy by remember { mutableStateOf(false) }
    var pendingDetailPrefill by remember { mutableStateOf<BillRecord?>(null) }
    var pendingRuleRecord by remember { mutableStateOf<BillRecord?>(null) }
    var saveRuleRecord by remember { mutableStateOf<BillRecord?>(null) }
    var saveRuleSheetOpen by remember { mutableStateOf(false) }
    val ruleJsonDraftHolder = remember { object { var text: String? = null } }
    var syncSheetOpen by remember { mutableStateOf(false) }
    var lastAutoHandledPreviewId by rememberSaveable { mutableLongStateOf(0L) }

    val previewEditsMap = remember { mutableStateMapOf<Long, ReviewCategoryEdits>() }
    val previewActionHost = remember { CategoryActionHostState() }
    val localActionHost = remember { CategoryActionHostState() }
    val iconPickerSessions = remember { mutableStateMapOf<String, IconPickerSession>() }
    val previewDraftFiles = remember { mutableMapOf<Long, MutableSet<String>>() }

    val albumCallbackHolder = remember { mutableStateOf<((android.net.Uri?) -> Unit)?>(null) }
    val currentAlbumCallback by rememberUpdatedState(albumCallbackHolder.value)
    val albumLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val cb = currentAlbumCallback
        albumCallbackHolder.value = null
        cb?.invoke(uri)
    }
    val launchAlbumPicker: ((android.net.Uri?) -> Unit) -> Unit = { cb ->
        albumCallbackHolder.value = cb
        albumLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    LaunchedEffect(syncState.isPreview, syncState.previewSessionId) {
        val sid = syncState.previewSessionId
        if (syncState.isPreview && sid != 0L) {
            val staleKeys = previewEditsMap.keys.filter { it != sid }
            staleKeys.forEach { previewEditsMap.remove(it) }
            val staleFiles = previewDraftFiles.entries.filter { it.key != sid }.flatMap { it.value }.toSet()
            previewDraftFiles.keys.toList().filter { it != sid }.forEach { previewDraftFiles.remove(it) }
            if (staleFiles.isNotEmpty()) {
                withContext(Dispatchers.IO) { store.deleteUnreferencedDraftOverrides(staleFiles) }
            }
        } else if (!syncState.isPreview) {
            val allFiles = previewDraftFiles.values.flatten().toSet()
            previewDraftFiles.clear()
            previewEditsMap.clear()
            previewActionHost.sheetVisible = false
            previewActionHost.targetKey = null
            if (allFiles.isNotEmpty()) {
                withContext(Dispatchers.IO) { store.deleteUnreferencedDraftOverrides(allFiles) }
            }
        }
    }

    fun openIconPickerSession(session: IconPickerSession) {
        iconPickerSessions[session.requestId] = session
        pushAppRouteOnce(backStack, AppRoute.IconPicker(session.requestId))
    }

    LaunchedEffect(Unit) {
        if (store.settings.value.autoCheckUpdate) {
            updateController.checkForUpdate(currentVersion, automatic = true)
        }
    }

    LaunchedEffect(updateUiState.notice) {
        val notice = updateUiState.notice
        if (!notice.isNullOrBlank()) {
            Toast.makeText(context, notice, Toast.LENGTH_LONG).show()
            updateController.consumeNotice()
        }
    }

    val onBack: () -> Unit = {
        val top = backStack.lastOrNull()
        if (top is AppRoute.IconPicker) iconPickerSessions.remove(top.requestId)
        popAppRouteIfCan(backStack)
    }
    val onOpenSection: (AppRoute) -> Unit = { route -> pushAppRouteOnce(backStack, route) }

    fun openSyncPreviewRoute() {
        lastAutoHandledPreviewId = maxOf(lastAutoHandledPreviewId, syncState.previewSessionId)
        syncSheetOpen = false
        pushAppRouteOnce(backStack, AppRoute.SyncPreview)
    }

    fun manualDefaultDraft(prefill: BillRecord? = null): BillDraft = BillDraft(
        type = prefill?.type ?: BillType.EXPENSE,
        amountCents = prefill?.amountCents,
        timeMillis = System.currentTimeMillis(),
        remark = prefill?.remark.orEmpty(),
        categoryPath = prefill?.categoryPath,
        useCategoryPicker = prefill?.let { it.categoryPath == null } ?: true,
        bookName = prefill?.bookName ?: (if (settings.useLastAccountBook) store.lastBookName().ifBlank { settings.defaultBook } else settings.defaultBook),
        accountName = prefill?.accountName ?: (if (settings.useLastAccountBook) {
            store.lastAccountName().ifBlank { settings.defaultAccount.ifBlank { "微信" } }
        } else {
            settings.defaultAccount.ifBlank { "微信" }
        }),
        accountName2 = prefill?.accountName2.orEmpty(),
        tags = prefill?.tags.orEmpty(),
    )

    fun openConfirmSheetFor(record: BillRecord) {
        presentedRecord = record
        presentedDraft = record.toDraft()
        presentedSessionKey++
        confirmRecordId = record.id
        manualSheetOpen = false
        NotificationManagerCompat.from(context).cancel(record.id.hashCode())
    }

    fun openManualSheet(prefill: BillRecord? = null) {
        presentedRecord = null
        presentedDraft = manualDefaultDraft(prefill)
        presentedSessionKey++
        confirmRecordId = null
        manualSheetOpen = true
    }

    LaunchedEffect(openRecordRequest, records) {
        val req = openRecordRequest ?: return@LaunchedEffect
        val record = records.firstOrNull { it.id == req }
        if (record != null && record.status == RecordStatus.PENDING) {
            openConfirmSheetFor(record)
        } else if (record != null) {
            store.emitMessage("该记录已处理（${record.status.label}）")
        }
        onConsumeOpenRecordRequest()
    }

    LaunchedEffect(openSyncRequest, syncState.isPreview, syncState.previewSessionId) {
        val decision = SyncReviewLogic.decideSyncNavigation(
            isPreview = syncState.isPreview,
            previewSessionId = syncState.previewSessionId,
            lastAutoHandledId = lastAutoHandledPreviewId,
            openSyncRequest = openSyncRequest,
        )
        if (decision.destination != SyncEntryDestination.NONE) {
            lastAutoHandledPreviewId = decision.lastAutoHandledId
            when (decision.destination) {
                SyncEntryDestination.REVIEW_PAGE -> {
                    syncSheetOpen = false
                    pushAppRouteOnce(backStack, AppRoute.SyncPreview)
                }
                SyncEntryDestination.SYNC_WIZARD_SHEET -> syncSheetOpen = true
                SyncEntryDestination.NONE -> Unit
            }
        }
        if (openSyncRequest) {
            onConsumeOpenSyncRequest()
        }
    }

    val topRoute = backStack.lastOrNull()
    val onShellRoute = topRoute == AppRoute.Shell

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        Box(Modifier.fillMaxSize()) {
            NavDisplay(
                backStack = backStack,
                modifier = Modifier.fillMaxSize(),
                onBack = onBack,
            ) {
                entry<AppRoute.Shell> {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = MiuixTheme.colorScheme.surface,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                FloatingUpdateDownloadBar(
                                    uiState = updateUiState,
                                    controller = updateController,
                                    backdrop = if (blurSupported) shellBackdrop else null,
                                )
                                GlassNavigationBar(
                                    items = navItems,
                                    selectedIndex = selection.selectedIndex,
                                    onSelect = { index -> selection.select(index) },
                                    backdrop = if (blurSupported) shellBackdrop else null,
                                    defaultWindowInsetsPadding = true,
                                    capsuleMaxWidth = GlassNavigationBarDefaults.maxWidth(navItems.size),
                                )
                            }
                        },
                    ) { innerPadding ->
                        val bottomNavSpace = innerPadding.calculateBottomPadding() + 12.dp
                        Box(Modifier.fillMaxSize()) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(MiuixTheme.colorScheme.surface)
                                    .then(if (onShellRoute) Modifier.layerBackdrop(shellBackdrop) else Modifier),
                            ) {
                                HorizontalPager(
                                    state = pagerState,
                                    modifier = Modifier.fillMaxSize(),
                                    flingBehavior = PagerDefaults.flingBehavior(
                                        state = pagerState,
                                        snapAnimationSpec = PagerNavigationSpringSpec,
                                    ),
                                    overscrollEffect = null,
                                    beyondViewportPageCount = 3,
                                ) { page ->
                                    when (page) {
                                        0 -> HomePage(
                                            store = store,
                                            settings = settings,
                                            records = records,
                                            permissionRefreshTick = permissionRefreshTick,
                                            bottomContentPadding = bottomNavSpace,
                                            onRequestNotificationPermission = onRequestNotificationPermission,
                                            onManualAdd = { openManualSheet() },
                                            onOpenListeningApps = { pushAppRouteOnce(backStack, AppRoute.ListeningApps) },
                                        )
                                        1 -> RecognitionPage(
                                            store = store,
                                            records = records,
                                            bottomContentPadding = bottomNavSpace,
                                            backdrop = if (blurSupported) shellBackdrop else null,
                                            onOpenRecord = { record ->
                                                if (record.status == RecordStatus.PENDING) {
                                                    openConfirmSheetFor(record)
                                                } else {
                                                    detailRecord = record
                                                    detailDeleteConfirm = false
                                                    detailBusy = false
                                                    pendingDetailPrefill = null
                                                    showDetailDialog = true
                                                }
                                            },
                                        )
                                        2 -> RulesPage(
                                            store = store,
                                            backdrop = if (blurSupported) shellBackdrop else null,
                                            bottomContentPadding = bottomNavSpace,
                                            onOpenSection = onOpenSection,
                                            onImportJsonText = { text ->
                                                ruleJsonDraftHolder.text = text
                                                pushAppRouteOnce(backStack, AppRoute.RuleJsonEditor(groupId = "", mode = "import"))
                                            },
                                        )
                                        3 -> SettingsPage(
                                            settings = settings,
                                            categories = categories,
                                            accounts = accounts,
                                            permissionRefreshTick = permissionRefreshTick,
                                            bottomContentPadding = bottomNavSpace,
                                            onOpenSection = onOpenSection,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                entry<AppRoute.QianjiConfig> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.QianjiConfig, backdrop = shellBackdrop) {
                        QianjiConfigDetailPage(
                            store = store,
                            settings = settings,
                            categoriesCount = categories.size,
                            accountsCount = accounts.size,
                            onOpenSyncWizard = { syncSheetOpen = true },
                            onBack = onBack,
                            syncState = syncState,
                            onOpenSyncPreview = { openSyncPreviewRoute() },
                        )
                    }
                }
                entry<AppRoute.SyncPreview> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.SyncPreview, backdrop = shellBackdrop) {
                        SyncPreviewPage(
                            store = store,
                            syncState = syncState,
                            onBack = onBack,
                            onOpenResyncWizard = {
                                popAppRouteIfCan(backStack)
                                syncSheetOpen = true
                            },
                            edits = previewEditsMap[syncState.previewSessionId] ?: ReviewCategoryEdits(),
                            onEditsChange = { next ->
                                val id = syncState.previewSessionId
                                if (id != 0L) previewEditsMap[id] = next
                            },
                            onOpenIconPicker = { openIconPickerSession(it) },
                            actionHost = previewActionHost,
                            onPickAlbum = launchAlbumPicker,
                            onDraftOverrideFileCreated = { fname ->
                                val id = syncState.previewSessionId
                                if (id != 0L) previewDraftFiles.getOrPut(id) { mutableSetOf() }.add(fname)
                            },
                            backdrop = if (blurSupported) shellBackdrop else null,
                        )
                    }
                }
                entry<AppRoute.IconPicker> { iconRoute ->
                    val reqId = iconRoute.requestId
                    DetailRouteBackdrop(record = topRoute is AppRoute.IconPicker, backdrop = shellBackdrop) {
                        IconPickerPage(
                            session = iconPickerSessions[reqId],
                            onUseImageFile = { imageFile ->
                                val s = iconPickerSessions.remove(reqId)
                                popAppRouteIfCan(backStack)
                                val ov = encodeAssetOverride(imageFile)
                                if (s != null && ov != null) s.onSelected(ov)
                            },
                            onCancel = onBack,
                            backdrop = if (blurSupported) shellBackdrop else null,
                        )
                    }
                }
                entry<AppRoute.RuleGroupDetail> { route ->
                    DetailRouteBackdrop(record = topRoute is AppRoute.RuleGroupDetail, backdrop = shellBackdrop) {
                        RuleGroupDetailPage(
                            store = store,
                            groupId = route.groupId,
                            initialFilter = route.initialFilter,
                            onOpenRoute = onOpenSection,
                            onBack = onBack,
                            backdrop = if (blurSupported) shellBackdrop else null,
                        )
                    }
                }
                entry<AppRoute.RuleJsonEditor> { route ->
                    DetailRouteBackdrop(record = topRoute is AppRoute.RuleJsonEditor, backdrop = shellBackdrop) {
                        RuleJsonEditorPage(
                            store = store,
                            groupId = route.groupId,
                            mode = route.mode,
                            onConsumeDraft = {
                                val t = ruleJsonDraftHolder.text
                                ruleJsonDraftHolder.text = null
                                t
                            },
                            onBack = onBack,
                            backdrop = if (blurSupported) shellBackdrop else null,
                        )
                    }
                }
                entry<AppRoute.RuleTester> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.RuleTester, backdrop = shellBackdrop) {
                        RuleTesterPage(
                            store = store,
                            onBack = onBack,
                            backdrop = if (blurSupported) shellBackdrop else null,
                        )
                    }
                }
                entry<AppRoute.LocalData> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.LocalData, backdrop = shellBackdrop) {
                        LocalDataDetailPage(
                            store = store,
                            categories = categories,
                            accounts = accounts,
                            backdrop = if (blurSupported) shellBackdrop else null,
                            onBack = onBack,
                            onOpenIconPicker = { openIconPickerSession(it) },
                            onOpenQianjiData = {
                                val idx = backStack.lastIndexOf(AppRoute.QianjiConfig)
                                if (idx >= 0) {
                                    while (backStack.lastIndex > idx) backStack.removeAt(backStack.lastIndex)
                                } else {
                                    pushAppRouteOnce(backStack, AppRoute.QianjiConfig)
                                }
                            },
                            actionHost = localActionHost,
                            onPickAlbum = launchAlbumPicker,
                        )
                    }
                }
                entry<AppRoute.Automation> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.Automation, backdrop = shellBackdrop) {
                        AutomationDetailPage(
                            store = store,
                            settings = settings,
                            backdrop = if (blurSupported) shellBackdrop else null,
                            onBack = onBack,
                            onOpenRoute = onOpenSection,
                        )
                    }
                }
                entry<AppRoute.ListeningApps> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.ListeningApps, backdrop = shellBackdrop) {
                        ListeningAppsPage(
                            store = store,
                            settings = settings,
                            onBack = onBack,
                        )
                    }
                }
                entry<AppRoute.BackgroundRun> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.BackgroundRun, backdrop = shellBackdrop) {
                        BackgroundRunDetailPage(store = store, permissionRefreshTick = permissionRefreshTick, onBack = onBack)
                    }
                }
                entry<AppRoute.About> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.About, backdrop = shellBackdrop) {
                        AboutPage(
                            store = store,
                            settings = settings,
                            updateController = updateController,
                            onOpenSection = onOpenSection,
                            onBack = onBack,
                        )
                    }
                }
                entry<AppRoute.CurrentVersionLog> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.CurrentVersionLog, backdrop = shellBackdrop) {
                        CurrentVersionLogPage(versionName = currentVersion, onBack = onBack)
                    }
                }
                entry<AppRoute.AboutDoc> { docRoute ->
                    DetailRouteBackdrop(record = topRoute is AppRoute.AboutDoc, backdrop = shellBackdrop) {
                        AboutDocPage(kind = docRoute.kind, onBack = onBack, onOpenSection = onOpenSection)
                    }
                }
                entry<AppRoute.LicenseDetail> { licRoute ->
                    DetailRouteBackdrop(record = topRoute is AppRoute.LicenseDetail, backdrop = shellBackdrop) {
                        LicenseDetailPage(licenseKey = licRoute.licenseKey, onBack = onBack)
                    }
                }
                entry<AppRoute.Appearance> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.Appearance, backdrop = shellBackdrop) {
                        AppearanceDetailPage(store = store, settings = settings, onBack = onBack)
                    }
                }
                entry<AppRoute.DataPrivacy> {
                    DetailRouteBackdrop(record = topRoute == AppRoute.DataPrivacy, backdrop = shellBackdrop) {
                        DataPrivacyDetailPage(
                            store = store,
                            settings = settings,
                            backdrop = if (blurSupported) shellBackdrop else null,
                            onBack = onBack,
                            onOpenLocalData = { pushAppRouteOnce(backStack, AppRoute.LocalData) },
                        )
                    }
                }
            }

            GlassBottomSheet(
                show = confirmRecordId != null || manualSheetOpen,
                onDismissRequest = {
                    confirmRecordId = null
                    manualSheetOpen = false
                },
                onDismissFinished = {
                    if (confirmRecordId == null && !manualSheetOpen) {
                        presentedDraft = null
                        presentedRecord = null
                    }
                },
                backdrop = if (blurSupported) shellBackdrop else null,
                insideMargin = androidx.compose.ui.unit.DpSize(0.dp, 0.dp),
                title = null,
            ) { sheetPadding ->
                val draft = presentedDraft
                if (draft != null) {
                    Box(
                        Modifier
                            .fillMaxWidth(),
                    ) {
                        key(presentedSessionKey) {
                            ConfirmPanelContent(
                                record = presentedRecord,
                                initialDraft = draft,
                                sourceLabel = presentedRecord?.source ?: "手动记账",
                                categories = categories,
                                accounts = accounts,
                                books = store.books.collectAsState().value,
                                qianjiPickerEnabled = settings.useQianjiCategoryPicker,
                                inGlassSheet = true,
                                backdrop = if (blurSupported) shellBackdrop else null,
                                onDismiss = {
                                    confirmRecordId = null
                                    manualSheetOpen = false
                                },
                                onIgnore = presentedRecord?.let { target ->
                                    {
                                        store.updateRecord(target.id) { it.copy(status = RecordStatus.IGNORED, updatedAt = System.currentTimeMillis()) }
                                        confirmRecordId = null
                                    }
                                },
                                onSubmit = { savedDraft ->
                                    val targetId = if (presentedRecord?.status == RecordStatus.PENDING && !manualSheetOpen) presentedRecord?.id else null
                                    val isManualLike = targetId == null
                                    QianjiLauncher.submitRecord(
                                        context = context,
                                        recordId = targetId,
                                        draft = savedDraft,
                                        manualEntry = isManualLike,
                                    )
                                    confirmRecordId = null
                                    manualSheetOpen = false
                                },
                            )
                        }
                    }
                }
            }

            GlassBottomSheet(
                show = syncSheetOpen,
                onDismissRequest = { syncSheetOpen = false },
                backdrop = if (blurSupported) shellBackdrop else null,
                title = "同步钱迹分类和账户",
            ) { sheetPadding ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(sheetPadding)
                        .navigationBarsPadding()
                        .padding(bottom = 12.dp),
                ) {
                    SyncWizardContent(
                        store = store,
                        settings = settings,
                        state = syncState,
                        permissionRefreshTick = permissionRefreshTick,
                        onClose = { syncSheetOpen = false },
                    )
                }
            }

            UpdateAvailableDialog(
                uiState = updateUiState,
                controller = updateController,
                backdrop = if (blurSupported) shellBackdrop else null,
            )

            RecordDetailDialog(
                show = showDetailDialog,
                record = detailRecord,
                backdrop = if (blurSupported) shellBackdrop else null,
                deleteConfirm = detailDeleteConfirm,
                busy = detailBusy,
                onDeleteConfirmChange = { confirmed -> if (!detailBusy) detailDeleteConfirm = confirmed },
                onCopyReenter = {
                    if (!detailBusy) {
                        val target = detailRecord
                        if (target != null) {
                            detailBusy = true
                            pendingDetailPrefill = target
                            showDetailDialog = false
                        }
                    }
                },
                onConfirmDelete = {
                    if (!detailBusy) {
                        detailRecord?.let { target -> store.removeRecord(target.id) }
                        detailBusy = true
                        showDetailDialog = false
                    }
                },
                onDismissRequest = {
                    if (!detailBusy) showDetailDialog = false
                },
                onDismissFinished = {
                    val prefill = pendingDetailPrefill
                    pendingDetailPrefill = null
                    val ruleRecord = pendingRuleRecord
                    pendingRuleRecord = null
                    detailRecord = null
                    detailDeleteConfirm = false
                    detailBusy = false
                    showDetailDialog = false
                    if (prefill != null) openManualSheet(prefill)
                    if (ruleRecord != null) {
                        saveRuleRecord = ruleRecord
                        saveRuleSheetOpen = true
                    }
                },
                onSaveAsRule = {
                    if (!detailBusy) {
                        val target = detailRecord
                        if (target != null && target.merchant.isNotBlank()) {
                            detailBusy = true
                            pendingRuleRecord = target
                            showDetailDialog = false
                        }
                    }
                },
            )

            SaveRuleFromRecordSheet(
                show = saveRuleSheetOpen,
                record = saveRuleRecord,
                store = store,
                backdrop = if (blurSupported) shellBackdrop else null,
                onDismissRequest = { saveRuleSheetOpen = false },
                onDismissFinished = { if (!saveRuleSheetOpen) saveRuleRecord = null },
            )
        }
    }
}
