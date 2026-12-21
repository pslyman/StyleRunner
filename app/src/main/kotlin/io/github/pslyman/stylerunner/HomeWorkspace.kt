package io.github.pslyman.stylerunner

import android.animation.ValueAnimator
import android.content.ComponentName
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import kotlin.math.abs

private val homeColors = darkColorScheme(
    primary = Color(0xFF75E2D0),
    background = Color(0xFF0E1012),
    surface = Color(0xFF171B1E),
    surfaceVariant = Color(0xFF242B30),
)

private val navigationFade = Brush.verticalGradient(
    0f to Color.Transparent,
    0.55f to Color.Black.copy(alpha = 0.24f),
    1f to Color.Black.copy(alpha = 0.85f),
)

@Composable
internal fun HomeWorkspace(
    store: HomeStore,
    widgets: HomeWidgets,
    apps: List<AppEntry>?,
    canSetHome: Boolean,
    wallpaperSupported: Boolean,
    systemWallpaperAccent: Int?,
    homeRequests: Int,
    returnRequests: Int,
    returnMotion: HomeReturnMotion,
    onSetHome: () -> Unit,
    onSystemGesture: (GestureAction) -> Unit,
    onAccessibilitySettings: () -> Unit,
    onPickBackground: () -> Unit,
    configBusy: Boolean,
    onConfigExport: () -> Unit,
    onConfigImport: () -> Unit,
    onOpenApp: (ComponentName, String, Rect?, ShortcutOrigin?, TileLaunch) -> Boolean,
) {
    val pages = store.pages
    val aliases = store.aliases
    val colors = store.colors
    val headers = store.screenHeaders
    val motion = store.motionSettings
    val pageSwipeMillis = motion.duration(MotionAnimation.PAGE_SWIPE)
    val pageSnap = remember(pageSwipeMillis) { tween<Float>(pageSwipeMillis, easing = FastOutSlowInEasing) }
    val showWallpaper = wallpaperSupported && store.usesSystemWallpaper
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val aeroSettings = store.aero
    val wallpaperAccent = if (aeroSettings.enabled || showSettings) aeroWallpaperAccent(store, showWallpaper, systemWallpaperAccent)
    else AERO_FALLBACK_ACCENT
    val aero = remember(aeroSettings, wallpaperAccent) { aeroSettings.takeIf { it.enabled }?.palette(wallpaperAccent) }
    val scheme = remember(aero?.controlAccent, aero?.controlContainer) {
        if (aero == null) homeColors else homeColors.copy(
            primary = aero.controlAccent,
            onPrimary = Color(AERO_BASE_COLOR),
            primaryContainer = aero.controlContainer,
            onPrimaryContainer = Color(DEFAULT_TEXT_COLOR),
            secondaryContainer = aero.controlContainer,
            onSecondaryContainer = Color(DEFAULT_TEXT_COLOR),
        )
    }
    val pager = rememberPagerState(initialPage = pages.indexOfFirst { it.id == START_PAGE_ID }.coerceAtLeast(0)) {
        store.pages.size
    }
    val pageStates = rememberSaveableStateHolder()
    val startScroll = rememberLazyListState()
    val drawerOrigins = remember { DrawerTileOrigins() }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val scope = rememberCoroutineScope()
    var resetPending by remember { mutableStateOf(false) }
    val changePage: (Int) -> Unit = remember(pager, scope, pageSnap) {
        { page ->
            scope.launch {
                val origin = pager.settledPage
                withFrameNanos {} // Let the native drag finish processing the release first.
                if (!resetPending && pager.settledPage == origin && pager.targetPage != page && page in 0 until pager.pageCount) {
                    pager.animateScrollToPage(page, animationSpec = pageSnap)
                }
            }
        }
    }
    val context = LocalContext.current
    val resources = LocalResources.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var editing by rememberSaveable { mutableStateOf(false) }
    var panel by remember { mutableStateOf<TilePanelRequest?>(null) }
    var panelVisible by remember { mutableStateOf(false) }
    var shortcutLaunch by remember { mutableStateOf<ShortcutLaunch?>(null) }
    var handedOff by remember(shortcutLaunch) { mutableStateOf(false) }
    val closePanel = {
        if (panel != null) {
            focus.clearFocus()
            keyboard?.hide()
            panelVisible = false
        }
    }
    val onPanelClosed = { panel = null }
    var measuredRows by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var rowsPageId by remember { mutableStateOf<String?>(null) }
    var showHomeMenu by remember { mutableStateOf(false) }
    var showEditMenu by remember { mutableStateOf(false) }
    var showColumns by remember { mutableStateOf(false) }
    var screenToEdit by remember { mutableStateOf<HomePage?>(null) }
    var appToCustomize by remember { mutableStateOf<AppEntry?>(null) }
    var tileEdit by remember { mutableStateOf<TileEdit?>(null) }
    val entries = remember(apps) { apps.orEmpty().associateBy(AppEntry::component) }
    val orderedApps = remember(apps, aliases) {
        if (aliases.isEmpty()) apps else apps?.sortedWith(
            compareBy<AppEntry, String>(Collator.getInstance()) {
                aliases[it.component.flattenToString()] ?: it.label
            }.thenBy { it.component.flattenToString() },
        )
    }
    val hidden = store.hiddenApps
    val drawerApps = remember(orderedApps, hidden) {
        orderedApps?.filterNot { it.component.flattenToString() in hidden }
    }
    val openPanel = { request: TilePanelRequest ->
        if (panel == null && shortcutLaunch == null && !resetPending) {
            panel = if (request.content == TileContent.AllApps) {
                // Use the same tile bounds on close even if the keyboard remeasures Home.
                val source = request.origin()
                focus.clearFocus()
                keyboard?.hide()
                request.copy(origin = { source })
            } else request
            panelVisible = true
        }
    }
    val openShortcut: (ShortcutVisual, ShortcutOrigin, Drawable?) -> Unit = { tile, origin, icon ->
        if (shortcutLaunch == null && panel == null) {
            val style = motion.launch
            val bounds = origin.screenBounds()
            val source = if (style.expandsTile && ValueAnimator.areAnimatorsEnabled()) {
                origin.windowBounds(requireWholeTile = !tile.allowClippedSource)
            } else null
            if (source == null) {
                val fallback = if (style.expandsTile && style != TileLaunch.TILE_FEEDBACK) TileLaunch.SYSTEM else style
                onOpenApp(tile.item.component, tile.label, bounds, origin, fallback)
            } else {
                shortcutLaunch = ShortcutLaunch(
                    tile, origin, source, bounds, icon?.constantState?.newDrawable(resources)?.mutate(),
                    motion.duration(MotionAnimation.APP_LAUNCH), style,
                )
            }
        }
    }
    val dispatchGesture by rememberUpdatedState<(HomeGesture) -> Unit> { gesture ->
        val binding = store.gestures.getValue(gesture)
        when (binding.action) {
            GestureAction.DRAWER -> {
                val origin = store.pages.getOrNull(pager.currentPage)?.let(drawerOrigins::visibleOn)
                openPanel(origin ?: TilePanelRequest(TileContent.AllApps, { ComposeRect.Zero }, homeColors.background, Color(colors.text)))
            }
            GestureAction.APP -> binding.component?.let { component ->
                val label = aliases[component.flattenToString()] ?: entries[component]?.label ?: component.packageName
                onOpenApp(component, label, null, null, TileLaunch.SYSTEM)
            }
            GestureAction.NONE -> Unit
            else -> onSystemGesture(binding.action)
        }
    }
    val handleGesture: (HomeGesture) -> Unit = remember { { dispatchGesture(it) } }
    val onEmptyDoubleTap: () -> Unit = remember { { dispatchGesture(HomeGesture.EMPTY_DOUBLE_TAP) } }
    val returnRequest = returnMotion.request
    LaunchedEffect(returnRequest) {
        if (returnRequest > 0) returnMotion.play(returnRequest, motion.duration(MotionAnimation.APP_RETURN))
    }

    val resetHome: () -> Unit = {
        focus.clearFocus(force = true)
        keyboard?.hide()
        panelVisible = false
        shortcutLaunch = null
        editing = false
        showHomeMenu = false
        showEditMenu = false
        showColumns = false
        showSettings = false
        rowsPageId = null
        screenToEdit = null
        appToCustomize = null
        tileEdit = null
        resetPending = true
    }
    // Keep the current page in place until the panel has animated back to its tile.
    val readyToReset = resetPending && panel == null
    LaunchedEffect(readyToReset) {
        if (!readyToReset) return@LaunchedEffect
        try {
            val start = store.pages.indexOfFirst { it.id == START_PAGE_ID }.coerceAtLeast(0)
            if (ValueAnimator.areAnimatorsEnabled()) {
                val duration = motion.duration(MotionAnimation.TO_START)
                if (pager.getOffsetDistanceInPages(start) != 0f || pager.isScrollInProgress) {
                    // The default pager animation jumps ahead before animating a long trip.
                    val returnToStartSlide = tween<Float>(duration, easing = FastOutSlowInEasing)
                    pager.scroll {
                        with(pager) { updateTargetPage(start) }
                        val layout = pager.layoutInfo
                        val distance = pager.getOffsetDistanceInPages(start) * (layout.pageSize + layout.pageSpacing)
                        var scrolled = 0f
                        animate(0f, distance, animationSpec = returnToStartSlide) { position, _ ->
                            scrolled += scrollBy(position - scrolled)
                        }
                        with(pager) { updateCurrentPage(start) }
                    }
                }
                if (startScroll.firstVisibleItemIndex != 0 || startScroll.firstVisibleItemScrollOffset != 0 ||
                    startScroll.isScrollInProgress
                ) {
                    // The lazy list owns its spring; scale it without replacing Android's own motion setting.
                    val systemScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
                    withContext(object : MotionDurationScale {
                        override val scaleFactor = systemScale * duration / MotionAnimation.TO_START.defaultMillis
                    }) { startScroll.animateScrollToItem(0) }
                }
            } else {
                pager.scrollToPage(start)
                startScroll.scrollToItem(0)
            }
        } finally {
            resetPending = false
        }
    }
    LaunchedEffect(homeRequests) {
        if (homeRequests > 0) resetHome()
    }
    LaunchedEffect(returnRequests) {
        if (returnRequests > 0) {
            shortcutLaunch = null
            closePanel()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (!handedOff) shortcutLaunch = null
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { shortcutLaunch = null }

    BackHandler(onBack = resetHome)

    HomeTheme(resetHome, scheme) {
        Surface(
            color = if (showWallpaper) Color.Transparent else MaterialTheme.colorScheme.background,
            contentColor = Color(colors.text),
        ) {
            Box(Modifier.fillMaxSize()) {
                if (!showWallpaper) HomeBackdrop(store.background, store.images, Modifier.matchParentSize())
                val accessibility = if (panel != null || showEditMenu) Modifier.clearAndSetSemantics { hideFromAccessibility() }
                else Modifier
                // Keep the tile grid in place while an overlay reacts to the keyboard.
                val homeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                val barPadding = homeInsets.asPaddingValues()
                val statusPadding = barPadding.calculateTopPadding()
                val bottomPadding = barPadding.calculateBottomPadding()
                HomeHeaderOverlay(
                    Modifier.fillMaxSize()
                        .windowInsetsPadding(homeInsets.only(WindowInsetsSides.Horizontal))
                        .then(accessibility),
                    topInset = statusPadding,
                    showHeader = canSetHome || headers == ScreenHeaders.NAVIGATION_ROW,
                    header = {
                        Column(Modifier.fillMaxWidth().padding(top = statusPadding)) {
                            if (canSetHome) {
                                TextButton(
                                    onClick = onSetHome,
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                ) {
                                    Text(stringResource(R.string.set_default_home))
                                }
                            }
                            if (headers == ScreenHeaders.NAVIGATION_ROW) {
                                WorkspaceHeaders(pages, pager, Color(colors.text), changePage)
                            }
                        }
                    },
                ) { topPadding ->
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = panel == null && !resetPending,
                        key = { store.pages.getOrNull(it)?.id ?: it },
                        flingBehavior = PagerDefaults.flingBehavior(
                            pager, snapAnimationSpec = pageSnap, snapPositionalThreshold = 0.25f,
                        ),
                    ) { index ->
                        val page = store.pages.getOrNull(index) ?: return@HorizontalPager
                        pageStates.SaveableStateProvider(page.id) {
                            val scroll = if (page.id == START_PAGE_ID) startScroll else rememberLazyListState()
                            val homeSwipes = if (!editing && !resetPending && panel == null && shortcutLaunch == null &&
                                !showHomeMenu && !showSettings
                            ) Modifier.homeSwipes(scroll, pager, direction, changePage, handleGesture) else Modifier
                            HomeHeaderOverlay(
                                Modifier.fillMaxSize().then(homeSwipes),
                                topInset = topPadding,
                                showHeader = headers == ScreenHeaders.PER_PAGE,
                                header = {
                                    PageHeading(
                                        title = page.name ?: defaultScreenName(page),
                                        modifier = Modifier.padding(top = topPadding).graphicsLayer {
                                            val offset = pager.getOffsetDistanceInPages(index).coerceIn(-1f, 1f)
                                            translationX = -direction * offset * size.width * 0.25f
                                            alpha = 1f - abs(offset)
                                        },
                                    )
                                },
                            ) { gridTopPadding ->
                                HomeGrid(
                                    page = page,
                                    scroll = scroll,
                                    contentPadding = PaddingValues(top = gridTopPadding, bottom = bottomPadding),
                                    modifier = Modifier.shadeBehindHeader(scroll, statusPadding, gridTopPadding),
                                    entries = entries,
                                    aliases = aliases,
                                    colors = colors,
                                    aero = aero,
                                    store = store,
                                    widgets = widgets,
                                    drawerOrigins = drawerOrigins,
                                    editing = editing,
                                    bendTiles = motion.bendTiles && panel == null,
                                    expandOnLaunch = motion.launch.expandsTile,
                                    returnMotion = returnMotion,
                                    onEmptyLongPress = { showHomeMenu = true },
                                    onEmptyDoubleTap = onEmptyDoubleTap.takeIf {
                                        !editing && panel == null && shortcutLaunch == null &&
                                            store.gestures.getValue(HomeGesture.EMPTY_DOUBLE_TAP).action != GestureAction.NONE
                                    },
                                    onEditHome = { editing = true },
                                    onSettings = { showSettings = true },
                                    onAdd = { tileEdit = TileEdit(page.id, it) },
                                    onAddRegion = { region ->
                                        if (page.canPlace(region)) {
                                            tileEdit = TileEdit(page.id, region.cell, region = region)
                                        } else {
                                            Toast.makeText(context, R.string.tile_does_not_fit, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onRowsMeasured = { count ->
                                        if (index == pager.settledPage) measuredRows = page.id to count
                                    },
                                    onMove = { from, to -> store.moveTile(page.id, from, to) },
                                    onEdit = { tileEdit = TileEdit(page.id, it.cell, it) },
                                    onOpenApp = openShortcut,
                                    onOpenPanel = openPanel,
                                )
                            }
                        }
                    }
                }
                if (bottomPadding > 0.dp) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .height(bottomPadding + 16.dp).background(navigationFade),
                    )
                }
                if (editing) {
                    val page = pages[pager.currentPage.coerceIn(pages.indices)]
                    val insert: (Int) -> Unit = { shift ->
                        val index = pages.indexOf(page) + shift
                        store.insertPage(index)
                        pager.requestScrollToPage(index)
                    }
                    if (showEditMenu) {
                        Box(Modifier.matchParentSize().pointerInput(Unit) {
                            detectTapGestures { showEditMenu = false }
                        })
                    }
                    val anchor = Modifier.align(Alignment.BottomEnd).windowInsetsPadding(homeInsets).padding(12.dp)
                    if (showEditMenu) {
                        Surface(anchor, shape = MaterialTheme.shapes.medium, shadowElevation = 6.dp) {
                            val actions = listOf(
                                stringResource(R.string.screen_settings) to { screenToEdit = page },
                                pluralStringResource(R.plurals.grid_columns, page.columns, page.columns) to { showColumns = true },
                                stringResource(R.string.add_screen_left) to { insert(if (direction == 1) 0 else 1) },
                                stringResource(R.string.add_screen_right) to { insert(if (direction == 1) 1 else 0) },
                                stringResource(R.string.done) to { editing = false },
                            )
                            Column(Modifier.widthIn(max = 240.dp).padding(horizontal = 16.dp)) {
                                for ((label, action) in actions) {
                                    MenuAction(label) {
                                        showEditMenu = false
                                        action()
                                    }
                                }
                            }
                        }
                    } else {
                        FilledTonalButton(onClick = { showEditMenu = true }, modifier = anchor) {
                            Text(stringResource(R.string.edit_home))
                        }
                    }
                }
                panel?.let { request ->
                    val duration = motion.duration(MotionAnimation.TILE_PANEL)
                    when (val content = request.content) {
                        TileContent.AllApps -> {
                            TilePanel(request, panelVisible, duration, onClosed = onPanelClosed) { ready ->
                                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                    AppDrawer(
                                        drawerApps, aliases, store.drawerSettings, ready,
                                        onClose = closePanel,
                                        onSettings = {
                                            closePanel()
                                            showSettings = true
                                        },
                                        onCustomize = { appToCustomize = it },
                                        onOpen = { entry, label, bounds ->
                                            onOpenApp(entry.component, label, bounds, null, TileLaunch.SYSTEM)
                                        },
                                    )
                                }
                            }
                        }
                        is TileContent.Folder -> {
                            TilePanel(request, panelVisible, duration, onClosed = onPanelClosed, onDismiss = closePanel) {
                                FolderContents(content, entries, aliases, closePanel) { entry, label, bounds ->
                                    if (onOpenApp(entry.component, label, bounds, null, TileLaunch.SYSTEM)) closePanel()
                                }
                            }
                        }
                        is TileContent.StickyNote -> {
                            NotePanel(request, store, panelVisible, duration, closePanel, onClosed = onPanelClosed)
                        }
                        else -> Unit
                    }
                }
                shortcutLaunch?.let { request ->
                    ShortcutLaunchOverlay(
                        request,
                        onHandoff = {
                            // A navigation event can cancel the launch while the overlay is animating.
                            if (shortcutLaunch !== request) false else {
                                handedOff = true
                                onOpenApp(
                                    request.visual.item.component, request.visual.label,
                                    request.screenBounds, request.origin, request.style,
                                )
                            }
                        },
                        onClosed = { if (shortcutLaunch === request) shortcutLaunch = null },
                    )
                }
            }
        }

        if (showHomeMenu) {
            AlertDialog(
                onDismissRequest = { showHomeMenu = false },
                title = { Text(stringResource(R.string.home)) },
                text = {
                    Column {
                        MenuAction(
                            stringResource(if (editing) R.string.done else R.string.edit_home),
                            description = if (editing) null else stringResource(R.string.edit_home_description),
                        ) {
                            editing = !editing
                            showHomeMenu = false
                        }
                        MenuAction(
                            stringResource(R.string.settings),
                            description = stringResource(R.string.settings_description), opensPage = true,
                        ) {
                            showHomeMenu = false
                            showSettings = true
                        }
                    }
                },
                confirmButton = { CancelButton { showHomeMenu = false } },
            )
        }

        if (showColumns) {
            val page = pages[pager.currentPage.coerceIn(pages.indices)]
            ColumnPicker(page, onClose = { showColumns = false }) { updated ->
                store.update(updated)
                showColumns = false
            }
        }

        if (showSettings) {
            LauncherSettings(
                store, orderedApps, wallpaperAccent, onPickBackground, onAccessibilitySettings,
                onConfigExport, onConfigImport, onClose = { showSettings = false },
            )
        }

        screenToEdit?.let { page ->
            ScreenEditor(
                page = page,
                onClose = { screenToEdit = null },
                onRows = {
                    rowsPageId = page.id
                    screenToEdit = null
                },
                onRename = { name ->
                    store.pages.find { it.id == page.id }?.let { latest ->
                        store.update(latest.copy(name = name.trim().takeIf { it.isNotEmpty() }))
                    }
                    screenToEdit = null
                },
                onRemove = {
                    val index = store.pages.indexOfFirst { it.id == page.id }
                    val start = store.pages.indexOfFirst { it.id == START_PAGE_ID }
                    store.removePage(page.id)?.let { removed ->
                        pager.requestScrollToPage(if (index > start) index - 1 else index)
                        pageStates.removeState(page.id)
                        removed.tiles.forEach {
                            (it.content as? TileContent.Widget)?.let { widget -> widgets.remove(widget.widgetId) }
                        }
                    }
                    screenToEdit = null
                },
            )
        }

        pages.find { it.id == rowsPageId }?.let { page ->
            val count = page.rowCount ?: measuredRows?.takeIf { it.first == page.id }?.second
                ?: maxOf(1, page.occupiedRows + 1)
            RowEditor(
                page, count,
                onClose = { rowsPageId = null },
                onAdd = { store.update(page.copy(rowCount = count + 1)) },
                onRemove = { row ->
                    store.removeRow(page.id, row, count).forEach {
                        (it.content as? TileContent.Widget)?.let { widget -> widgets.remove(widget.widgetId) }
                    }
                },
            )
        }

        appToCustomize?.let { entry ->
            var name by remember(entry.component) { mutableStateOf(aliases[entry.component.flattenToString()].orEmpty()) }
            AlertDialog(
                onDismissRequest = { appToCustomize = null },
                title = { Text(stringResource(R.string.customize_app)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        NameField(name, entry.label, stringResource(R.string.app_alias), onChange = { name = it })
                        AppIconOptions(entry.component, entry, name.ifBlank { entry.label })
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        store.setAlias(entry.component, name)
                        appToCustomize = null
                    }) { Text(stringResource(R.string.save_tile)) }
                },
                dismissButton = { CancelButton { appToCustomize = null } },
            )
        }

        val edit = tileEdit
        val page = pages.find { it.id == edit?.pageId }
        if (edit != null && page != null) {
            TileEditor(
                page = page,
                cell = edit.cell,
                region = edit.region,
                tile = edit.tile,
                apps = orderedApps,
                aliases = aliases,
                appGrid = store.drawerSettings.grid,
                colors = colors,
                widgets = widgets,
                onClose = { tileEdit = null },
                onSave = { tile, alias ->
                    if (store.putTile(page.id, tile, replace = edit.tile != null, alias = alias)) {
                        tileEdit = null
                    } else {
                        Toast.makeText(context, R.string.tile_does_not_fit, Toast.LENGTH_SHORT).show()
                    }
                },
                onBatch = { first, rest ->
                    if (store.putTiles(page.id, first, rest)) tileEdit = null
                    else Toast.makeText(context, R.string.batch_does_not_fit, Toast.LENGTH_SHORT).show()
                },
                onRemove = { tile ->
                    store.removeTile(page.id, tile)
                    (tile.content as? TileContent.Widget)?.let { widgets.remove(it.widgetId) }
                    tileEdit = null
                },
            )
        }
        if (configBusy) {
            CompositionLocalProvider(LocalHomeReset provides null) {
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text(stringResource(R.string.configuration)) },
                    text = { CircularProgressIndicator() },
                    confirmButton = {},
                )
            }
        }
    }
}

@Composable
private fun HomeTheme(resetHome: () -> Unit, scheme: ColorScheme, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalHomeReset provides resetHome) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

@Composable
private fun HomeHeaderOverlay(
    modifier: Modifier,
    topInset: Dp,
    showHeader: Boolean,
    header: @Composable () -> Unit,
    content: @Composable (Dp) -> Unit,
) {
    if (!showHeader) {
        Box(modifier) { content(topInset) }
        return
    }
    SubcomposeLayout(modifier) { constraints ->
        // Measure the fixed header for the list's content padding without clipping its viewport.
        val heading = subcompose("header", header).single().measure(constraints.copy(minHeight = 0))
        val topPadding = maxOf(topInset, heading.height.toDp())
        val body = subcompose("content") { content(topPadding) }.single().measure(constraints)
        layout(body.width, body.height) {
            body.placeRelative(0, 0)
            heading.placeRelative(0, 0)
        }
    }
}

private fun Modifier.shadeBehindHeader(scroll: LazyListState, status: Dp, headerBottom: Dp): Modifier {
    if (headerBottom <= status) return this
    return drawWithCache {
        val statusBottom = status.toPx()
        val headerEnd = headerBottom.toPx()
        val fadeEnd = headerEnd + 14.dp.toPx()
        val shadedStart = (statusBottom + 12.dp.toPx()).coerceAtMost(headerEnd)
        val ramp = 24.dp.toPx()
        val brush = Brush.verticalGradient(
            0f to Color.Transparent,
            statusBottom / fadeEnd to Color.Black.copy(alpha = 0.24f),
            shadedStart / fadeEnd to Color.Black.copy(alpha = 0.76f),
            headerEnd / fadeEnd to Color.Black.copy(alpha = 0.76f),
            1f to Color.Transparent,
            endY = fadeEnd,
        )
        onDrawWithContent {
            drawContent()
            val amount = if (scroll.firstVisibleItemIndex > 0) 1f
            else (scroll.firstVisibleItemScrollOffset / ramp).coerceAtMost(1f)
            if (amount > 0f) drawRect(brush, size = Size(size.width, minOf(size.height, fadeEnd)), alpha = amount)
        }
    }
}

@Composable
private fun WorkspaceHeaders(pages: List<HomePage>, pager: PagerState, color: Color, onSelect: (Int) -> Unit) {
    val selected = pager.currentPage.coerceIn(pages.indices)
    val row = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    LaunchedEffect(selected, pages) {
        val layout = row.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == selected }
        if (item == null || item.offset < layout.viewportStartOffset || item.offset + item.size > layout.viewportEndOffset) {
            if (ValueAnimator.areAnimatorsEnabled()) row.animateScrollToItem(selected)
            else row.scrollToItem(selected)
        }
    }
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup(), state = row,
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
            Box(
                Modifier.widthIn(max = 245.dp).heightIn(min = 56.dp)
                    .selectable(selected = index == selected, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    page.name ?: defaultScreenName(page),
                    modifier = Modifier.graphicsLayer {
                        alpha = 1f - abs(pager.getOffsetDistanceInPages(index)).coerceAtMost(1f) * 0.40f
                    },
                    color = color, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Light,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private data class TileEdit(
    val pageId: String,
    val cell: Cell,
    val tile: Tile? = null,
    val region: GridRegion? = null,
)

@Composable
private fun defaultScreenName(page: HomePage) = if (page.id == START_PAGE_ID) {
    stringResource(R.string.start_page)
} else {
    stringResource(R.string.screen_number, page.number)
}

@Composable
private fun ScreenEditor(
    page: HomePage, onClose: () -> Unit, onRows: () -> Unit, onRename: (String) -> Unit, onRemove: () -> Unit,
) {
    var name by remember(page.id) { mutableStateOf(page.name.orEmpty()) }
    var confirmRemove by remember(page.id) { mutableStateOf(false) }
    val defaultName = defaultScreenName(page)
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.remove_screen)) },
            text = { Text(stringResource(R.string.remove_screen_confirmation, page.name ?: defaultName)) },
            confirmButton = {
                TextButton(onClick = onRemove) { Text(stringResource(R.string.remove_screen)) }
            },
            dismissButton = { CancelButton { confirmRemove = false } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.screen_settings)) },
            text = {
                Column {
                    NameField(name, defaultName, stringResource(R.string.screen_name), onChange = { name = it })
                    TextButton(onClick = onRows) { Text(stringResource(R.string.manage_rows)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { onRename(name) }) { Text(stringResource(R.string.save_tile)) }
            },
            dismissButton = {
                Row {
                    if (page.id != START_PAGE_ID) {
                        TextButton(onClick = { confirmRemove = true }) { Text(stringResource(R.string.remove_screen)) }
                    }
                    CancelButton(onClose)
                }
            },
        )
    }
}

@Composable
private fun RowEditor(page: HomePage, count: Int, onClose: () -> Unit, onAdd: () -> Unit, onRemove: (Int) -> Unit) {
    var removing by remember { mutableStateOf<Int?>(null) }
    val row = removing
    if (row != null) {
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_row, row + 1)) },
            text = { Text(stringResource(R.string.remove_row_warning)) },
            confirmButton = {
                TextButton(onClick = { onRemove(row); removing = null }) {
                    Text(stringResource(R.string.remove_tile))
                }
            },
            dismissButton = { CancelButton { removing = null } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.manage_rows)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 290.dp)) {
                    items(count) { index ->
                        TextButton(
                            enabled = count > 1,
                            onClick = {
                                if (page.tiles.any { index in it.cell.row until it.bottom }) removing = index
                                else onRemove(index)
                            },
                        ) { Text(stringResource(R.string.remove_row, index + 1)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onAdd) { Text(stringResource(R.string.add_row)) } },
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
internal fun NameField(value: String, default: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = { Text(default) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

@Composable
private fun PageHeading(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier.fillMaxWidth().semantics { heading() }.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        fontSize = 50.sp,
        lineHeight = 56.sp,
        fontWeight = FontWeight.Light,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
