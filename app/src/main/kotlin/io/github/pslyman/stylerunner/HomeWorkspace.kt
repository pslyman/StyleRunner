package io.github.pslyman.stylerunner

import android.animation.ValueAnimator
import android.content.ComponentName
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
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

internal class HomeResetRequest(val animateStartScroll: Boolean, val scrollAfter: Long = 0L)

@OptIn(ExperimentalFoundationApi::class)
internal class HomePageScroll(item: Int = 0, offset: Int = 0, var cacheRows: Boolean = false) {
    var rows: GridRows? = null
    val list = LazyListState(
        object : LazyLayoutCacheWindow {
            override fun Density.calculateAheadWindow(viewport: Int) = if (cacheRows) viewport / 3 else 0
            override fun Density.calculateBehindWindow(viewport: Int) = if (cacheRows) viewport / 4 else 0
        },
        firstVisibleItemIndex = item,
        firstVisibleItemScrollOffset = offset,
    )

    suspend fun animateToTop(animation: AnimationSpec<Float>, scrollAfter: Long) {
        if (!list.canScrollBackward && !list.isScrollInProgress) return
        delay(scrollAfter - SystemClock.uptimeMillis())
        list.scroll {
            // Use the first row of the lazy item to scroll the full distance without a jump.
            val firstRow = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }?.key as? Int
            val rowTop = firstRow?.let { rows?.top(it) } ?: return@scroll
            val distance = rowTop + list.firstVisibleItemScrollOffset
            var scrolled = 0f
            animate(0f, -distance.toFloat(), animationSpec = animation) { position, _ ->
                scrolled += scrollBy(position - scrolled)
            }
        }
        // Account for rounding or a layout change while the scroll was running.
        if (list.canScrollBackward) list.scrollToItem(0)
    }
}

private val pageScrollSaver = Saver<MutableMap<String, HomePageScroll>, Bundle>(
    save = { states ->
        Bundle().apply {
            for ((id, pageScroll) in states) {
                val state = pageScroll.list
                val item = state.firstVisibleItemIndex
                val offset = state.firstVisibleItemScrollOffset
                if (item != 0 || offset != 0) putIntArray(id, intArrayOf(item, offset))
            }
        }
    },
    restore = { positions ->
        positions.keySet().associateWithTo(mutableMapOf()) { id ->
            val position = checkNotNull(positions.getIntArray(id))
            HomePageScroll(position[0], position[1])
        }
    },
)

@Composable
internal fun HomeWorkspace(
    store: HomeStore,
    widgets: HomeWidgets,
    apps: List<AppEntry>?,
    canSetHome: Boolean,
    wallpaperSupported: Boolean,
    homeRequest: HomeResetRequest?,
    returnRequests: Int,
    unlockRequests: Int,
    returnMotion: HomeReturnMotion,
    unlockBackdropProgress: State<Float>,
    onSetHome: () -> Unit,
    canLockScreen: () -> Boolean,
    onSystemGesture: (GestureAction) -> Boolean,
    onAccessibilitySettings: () -> Unit,
    onPickBackground: () -> Unit,
    configBusy: Boolean,
    onConfigExport: () -> Unit,
    onConfigImport: () -> Unit,
    onOpenApp: (ComponentName, String, Rect?, ShortcutOrigin?, TileLaunch) -> Boolean,
    onAppInfo: (ComponentName, String) -> Boolean,
    appShortcuts: (ComponentName) -> List<ShortcutInfo>,
    onOpenNativeShortcut: (ShortcutInfo) -> Boolean,
) {
    val pages = store.pages
    val aliases = store.aliases
    val colors = store.colors
    val headers = store.screenHeaders
    val motion = store.motionSettings
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val pageSwipeMillis = motion.duration(MotionAnimation.PAGE_SWIPE)
    val pageSnap = remember(pageSwipeMillis) { tween<Float>(pageSwipeMillis, easing = FastOutSlowInEasing) }
    val showWallpaper = wallpaperSupported && store.usesSystemWallpaper
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val aeroSettings = store.aero
    val wallpaperAccent = if (aeroSettings.enabled || showSettings) {
        aeroWallpaperAccent(store, showWallpaper, LocalSystemWallpaperColors.current.aeroAccent())
    } else AERO_FALLBACK_ACCENT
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
    var preloadAnchor by remember(pager) { mutableIntStateOf(pager.settledPage) }
    LaunchedEffect(pager) {
        snapshotFlow {
            pager.settledPage.takeIf { !pager.isScrollInProgress && pager.currentPageOffsetFraction == 0f }
        }.collectLatest { page ->
            if (page == null || page == preloadAnchor) return@collectLatest
            // Let the landing frame draw before setting up the new offscreen neighbor.
            withFrameNanos {}
            withFrameNanos {}
            preloadAnchor = page
        }
    }
    val pageStates = rememberSaveableStateHolder()
    val pageScrolls = rememberSaveable(saver = pageScrollSaver) { mutableMapOf() }
    fun resetPageScrolls(except: HomePageScroll? = null) {
        for (pageScroll in pageScrolls.values) {
            if (pageScroll === except) continue
            val scroll = pageScroll.list
            if (scroll.firstVisibleItemIndex != 0 || scroll.firstVisibleItemScrollOffset != 0 ||
                scroll.isScrollInProgress
            ) {
                scroll.requestScrollToItem(0)
            }
        }
    }
    val drawerOrigins = remember { DrawerTileOrigins() }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val scope = rememberCoroutineScope()
    var pendingReset by remember { mutableStateOf<HomeResetRequest?>(null) }
    val resetPending by remember { derivedStateOf { pendingReset != null } }
    val changePage: (Int) -> Unit = remember(pager, scope, pageSnap) {
        { page ->
            scope.launch {
                if (!resetPending && pager.targetPage != page && page in 0 until pager.pageCount) {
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
    val tileDrag = remember { HomeTileDrag() }
    var panel by remember { mutableStateOf<TilePanelRequest?>(null) }
    var panelVisible by remember { mutableStateOf(false) }
    var pendingDrawerLaunch by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var shortcutLaunch by remember { mutableStateOf<ShortcutLaunch?>(null) }
    var handedOff by remember(shortcutLaunch) { mutableStateOf(false) }
    val closePanel = {
        pendingDrawerLaunch = null
        if (panel != null) {
            focus.clearFocus()
            keyboard?.hide()
            panelVisible = false
        }
    }
    val onPanelClosed = { panel = null }
    val dismissPanel = {
        closePanel()
        panel = null
    }
    var measuredRows by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var rowsPageId by remember { mutableStateOf<String?>(null) }
    var showHomeMenu by remember { mutableStateOf(false) }
    var showEditMenu by remember { mutableStateOf(false) }
    var showColumns by remember { mutableStateOf(false) }
    var screenToEdit by remember { mutableStateOf<HomePage?>(null) }
    var appToCustomize by remember { mutableStateOf<AppTarget?>(null) }
    var tileActions by remember { mutableStateOf<TileActionsRequest?>(null) }
    var tileActionsVisible by remember { mutableStateOf(false) }
    var tileEdit by remember { mutableStateOf<TileEdit?>(null) }
    val entries = remember(apps) { apps.orEmpty().associateBy(AppEntry::component) }
    val orderedApps = remember(apps, aliases) {
        if (aliases.isEmpty()) apps else apps?.sortedWith(
            compareBy<AppEntry, String>(Collator.getInstance()) {
                aliases[it.component.flattenToString()] ?: it.label
            }.thenBy { it.component.flattenToString() },
        )
    }
    val openPanel = { request: TilePanelRequest ->
        if (panel == null && tileActions == null && shortcutLaunch == null && !resetPending) {
            panel = if (request.content == TileContent.AllApps) {
                // Use the same tile bounds on close even if the keyboard remeasures Home.
                val source = request.origin()
                focus.clearFocus()
                if (!store.drawerSettings.autoKeyboard) keyboard?.hide()
                request.copy(origin = { source })
            } else request
            panelVisible = true
        }
    }
    val openShortcut: (ShortcutVisual, ShortcutOrigin, Drawable?) -> Unit = { tile, origin, icon ->
        if (shortcutLaunch == null && panel == null && tileActions == null) {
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
    var lockMotion by remember { mutableStateOf<Animatable<Float, AnimationVector1D>?>(null) }
    val locking = lockMotion
    val performGesture by rememberUpdatedState(onSystemGesture)
    LaunchedEffect(locking) {
        if (locking == null) return@LaunchedEffect
        locking.animateTo(1f, tween(motion.duration(MotionAnimation.APP_RETURN), easing = LinearEasing))
        // Give the fully black frame time to draw before handing off to Android.
        withFrameNanos {}
        if (performGesture(GestureAction.LOCK)) delay(1000)
        if (lockMotion === locking) lockMotion = null
    }
    val dispatchGesture by rememberUpdatedState<(HomeGesture) -> Unit> { gesture ->
        if (lockMotion != null) return@rememberUpdatedState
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
            GestureAction.LOCK -> {
                if (gesture == HomeGesture.EMPTY_DOUBLE_TAP && ValueAnimator.areAnimatorsEnabled() && canLockScreen()) {
                    lockMotion = Animatable(0f)
                } else {
                    performGesture(GestureAction.LOCK)
                }
            }
            else -> performGesture(binding.action)
        }
    }
    val onSwipeUp: () -> Unit = remember { { dispatchGesture(HomeGesture.UP) } }
    val onSwipeDown: () -> Unit = remember { { dispatchGesture(HomeGesture.DOWN) } }
    val onEmptyDoubleTap: () -> Unit = remember { { dispatchGesture(HomeGesture.EMPTY_DOUBLE_TAP) } }
    val returnRequest = returnMotion.request
    LaunchedEffect(returnRequest) {
        if (returnRequest > 0) returnMotion.play(returnRequest, motion.duration(MotionAnimation.APP_RETURN))
    }
    val resetHome: (HomeResetRequest) -> Unit = { request ->
        lockMotion = null
        focus.clearFocus(force = true)
        keyboard?.hide()
        panelVisible = false
        pendingDrawerLaunch = null
        shortcutLaunch = null
        editing = false
        showHomeMenu = false
        showEditMenu = false
        showColumns = false
        showSettings = false
        rowsPageId = null
        screenToEdit = null
        appToCustomize = null
        tileActions = null
        tileEdit = null
        pendingReset = request
    }
    // Keep the current page in place until the panel has animated back to its tile.
    val readyReset = pendingReset.takeIf { panel == null }
    LaunchedEffect(readyReset) {
        if (readyReset == null) return@LaunchedEffect
        try {
            val start = store.pages.indexOfFirst { it.id == START_PAGE_ID }.coerceAtLeast(0)
            val animateReset = ValueAnimator.areAnimatorsEnabled()
            val onStart = pager.getOffsetDistanceInPages(start) == 0f && !pager.isScrollInProgress
            val startScroll = pageScrolls[START_PAGE_ID].takeIf { animateReset && onStart && readyReset.animateStartScroll }
            resetPageScrolls(except = startScroll)
            if (animateReset) {
                val animation = tween<Float>(motion.duration(MotionAnimation.TO_START), easing = FastOutSlowInEasing)
                if (onStart) {
                    startScroll?.animateToTop(animation, readyReset.scrollAfter)
                } else {
                    // The default pager animation jumps ahead before animating a long trip.
                    pager.scroll {
                        with(pager) { updateTargetPage(start) }
                        val layout = pager.layoutInfo
                        val distance = pager.getOffsetDistanceInPages(start) * (layout.pageSize + layout.pageSpacing)
                        var scrolled = 0f
                        animate(0f, distance, animationSpec = animation) { position, _ ->
                            scrolled += scrollBy(position - scrolled)
                        }
                        with(pager) { updateCurrentPage(start) }
                    }
                }
            } else {
                pager.scrollToPage(start)
            }
        } finally {
            if (pendingReset === readyReset) pendingReset = null
        }
    }
    LaunchedEffect(homeRequest) {
        if (homeRequest != null) resetHome(homeRequest)
    }
    LaunchedEffect(returnRequests) {
        if (returnRequests > 0) {
            shortcutLaunch = null
            closePanel()
            resetPageScrolls()
        }
    }
    LaunchedEffect(unlockRequests) {
        if (unlockRequests > 0) resetPageScrolls()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        lockMotion = null
        tileActions = null
        pendingDrawerLaunch = null
        if (!handedOff) shortcutLaunch = null
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        shortcutLaunch = null
        // Android may cover Home before the drawer reaches its tile. Don't show it on return.
        if (!panelVisible && panel?.content == TileContent.AllApps) dismissPanel()
    }

    BackHandler {
        when {
            tileActions != null -> tileActionsVisible = false
            panel != null -> closePanel()
            showEditMenu -> showEditMenu = false
            shortcutLaunch != null -> shortcutLaunch = null
            lockMotion != null -> lockMotion = null
            else -> resetHome(HomeResetRequest(animateStartScroll = true))
        }
    }

    MaterialTheme(colorScheme = scheme) {
        Surface(
            color = if (showWallpaper) Color.Transparent else MaterialTheme.colorScheme.background,
            contentColor = Color(colors.text),
        ) {
            Box(Modifier.fillMaxSize()) {
                if (!showWallpaper) {
                    val background = store.background
                    HomeBackdrop(background, store.images, Modifier.matchParentSize().drawWithContent {
                        val zoom = 1f + (1f - unlockBackdropProgress.value) * 0.035f
                        if (zoom > 1f && background.visibleImage != null) {
                            scale(zoom) { this@drawWithContent.drawContent() }
                        } else drawContent()
                    })
                }
                Box(Modifier.matchParentSize().drawBehind {
                    val shade = (1f - unlockBackdropProgress.value) * 0.22f
                    if (shade > 0f) drawRect(Color.Black, alpha = shade)
                })
                val accessibility = if (panel != null || tileActions != null || showEditMenu || locking != null) {
                    Modifier.clearAndSetSemantics { hideFromAccessibility() }
                }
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
                    val homeGesturesEnabled = !editing && !resetPending && panel == null && tileActions == null &&
                        shortcutLaunch == null && locking == null && !showHomeMenu && !showSettings
                    val folderMotionEnabled = homeGesturesEnabled && tileEdit == null && appToCustomize == null &&
                        lifecycleState == Lifecycle.State.RESUMED && ValueAnimator.areAnimatorsEnabled()
                    val defaultPageFling = PagerDefaults.flingBehavior(
                        pager, snapAnimationSpec = pageSnap, snapPositionalThreshold = 0.25f,
                    )
                    val pageFling = remember(pager, defaultPageFling) { defaultPageFling.skipIdleSnap(pager) }
                    val pageOverscroll = rememberOverscrollEffect()
                    val pageDrag = if (homeGesturesEnabled) {
                        Modifier.homePageDrag(pager, direction, pageFling, pageOverscroll, widgets)
                    } else Modifier
                    val editDrag = if (editing) with(tileDrag) { Modifier.dragBetweenPages(store, pager, direction) } else Modifier
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize().then(pageDrag).then(editDrag),
                        // Lay out nearby tiles and native widgets before they slide onscreen.
                        beyondViewportPageCount = if (editing) 0 else 1,
                        userScrollEnabled = panel == null && tileActions == null && !resetPending &&
                            locking == null && tileDrag.preview == null,
                        key = { store.pages.getOrNull(it)?.id ?: it },
                        flingBehavior = pageFling,
                        overscrollEffect = pageOverscroll,
                    ) { index ->
                        val page = store.pages.getOrNull(index) ?: return@HorizontalPager
                        val gridReady by remember(pager, index) {
                            derivedStateOf {
                                abs(index - preloadAnchor) <= 1 ||
                                    abs(pager.getOffsetDistanceInPages(index)) < 1f
                            }
                        }
                        // A long drag can expose the next grid, but keep the extra offscreen
                        // slot lightweight throughout a normal one-page swipe.
                        if (!gridReady && !editing && !resetPending) {
                            Box(Modifier.fillMaxSize())
                            return@HorizontalPager
                        }
                        pageStates.SaveableStateProvider(page.id) {
                            // Use the vertical cache only after the page settles, so it doesn't compete with paging.
                            val cacheRows = homeGesturesEnabled && lifecycleState == Lifecycle.State.RESUMED &&
                                preloadAnchor == index && pager.settledPage == index && !pager.isScrollInProgress
                            val pageScroll = pageScrolls.getOrPut(page.id) { HomePageScroll(cacheRows = cacheRows) }
                            SideEffect { pageScroll.cacheRows = cacheRows }
                            DisposableEffect(pageScroll) {
                                onDispose { pageScroll.cacheRows = false }
                            }
                            val scroll = pageScroll.list
                            val verticalSwipes = if (homeGesturesEnabled) {
                                Modifier.verticalEdgeSwipes(scroll, onUp = onSwipeUp, onDown = onSwipeDown)
                            } else Modifier
                            HomeHeaderOverlay(
                                Modifier.fillMaxSize().then(verticalSwipes),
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
                                    pageScroll = pageScroll,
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
                                    tileDrag = tileDrag,
                                    bendTiles = motion.bendTiles && panel == null && ValueAnimator.areAnimatorsEnabled(),
                                    animateFolderPreviews = folderMotionEnabled && index == pager.settledPage &&
                                        !pager.isScrollInProgress,
                                    pageOffset = {
                                        if (pager.isScrollInProgress) direction * pager.getOffsetDistanceInPages(index) else 0f
                                    },
                                    expandOnLaunch = motion.launch.expandsTile,
                                    returnMotion = returnMotion,
                                    lockProgress = locking?.asState(),
                                    onEmptyLongPress = { showHomeMenu = true },
                                    onEmptyDoubleTap = onEmptyDoubleTap.takeIf {
                                        !editing && panel == null && shortcutLaunch == null && locking == null &&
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
                                    onEdit = { tileEdit = TileEdit(page.id, it.cell, it) },
                                    onOpenApp = openShortcut,
                                    onTileActions = { request ->
                                        if (tileActions == null && panel == null && shortcutLaunch == null && !resetPending) {
                                            tileActions = request
                                            tileActionsVisible = true
                                        }
                                    },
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
                            val pull = remember(request) { DrawerPull() }
                            TilePanel(
                                request, panelVisible, duration,
                                onClosed = onPanelClosed,
                                pullOffset = { pull.offset },
                                onClosingHandoff = pendingDrawerLaunch?.let { launch ->
                                    {
                                        if (pendingDrawerLaunch !== launch || panel !== request) {
                                            true
                                        } else {
                                            pendingDrawerLaunch = null
                                            val launched = launch()
                                            if (!launched) panelVisible = true
                                            launched
                                        }
                                    }
                                },
                            ) { ready ->
                                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                    AppDrawer(
                                        orderedApps, store.hiddenApps.keys, aliases, store.drawerSettings,
                                        visible = panelVisible, ready = ready,
                                        pull = pull,
                                        onClose = closePanel,
                                        onSettings = {
                                            closePanel()
                                            showSettings = true
                                        },
                                        onCustomize = { if (panelVisible) appToCustomize = AppTarget(it.component, it.label) },
                                        onOpen = { entry, label, bounds ->
                                            if (panelVisible && panel === request) {
                                                closePanel()
                                                pendingDrawerLaunch = { onOpenApp(entry.component, label, bounds, null, TileLaunch.SYSTEM) }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        is TileContent.Folder -> {
                            TilePanel(request, panelVisible, duration, onClosed = onPanelClosed, onDismiss = closePanel) {
                                FolderContents(content, entries, aliases, closePanel) { entry, label, bounds ->
                                    if (onOpenApp(entry.component, label, bounds, null, TileLaunch.SYSTEM)) dismissPanel()
                                }
                            }
                        }
                        is TileContent.StickyNote -> {
                            NotePanel(request, store, panelVisible, duration, closePanel, onClosed = onPanelClosed)
                        }
                        else -> Unit
                    }
                }
                tileActions?.let { request ->
                    val content = request.tile.content
                    val shortcut = content as? TileContent.Shortcut
                    val app = remember(content, widgets) {
                        when (content) {
                            is TileContent.Shortcut -> content.component
                            is TileContent.Widget -> widgets.providerApp(content)
                            else -> null
                        }
                    }
                    val nativeShortcuts by produceState(emptyList<ShortcutInfo>(), shortcut?.component) {
                        val component = shortcut?.component ?: return@produceState
                        value = withContext(Dispatchers.IO) { appShortcuts(component) }
                    }
                    TileActionsMenu(
                        request, store.tileCornerRadius.dp, tileActionsVisible,
                        onDismiss = { tileActionsVisible = false },
                        onClosed = { if (tileActions === request) tileActions = null },
                        onAppInfo = app?.let { component ->
                            { if (onAppInfo(component, request.label)) tileActions = null }
                        },
                        appShortcuts = nativeShortcuts,
                        onOpenAppShortcut = { if (onOpenNativeShortcut(it)) tileActions = null },
                    ) {
                        if (shortcut != null) {
                            TileLauncherTool(R.drawable.ic_edit_tile, stringResource(R.string.app_name_and_icon)) {
                                tileActions = null
                                appToCustomize = AppTarget(shortcut.component, request.label)
                            }
                        } else {
                            val label = if (content is TileContent.Widget) R.string.edit_widget_action else R.string.edit_tile
                            TileLauncherTool(R.drawable.ic_edit_tile, stringResource(label)) {
                                tileActions = null
                                tileEdit = TileEdit(request.pageId, request.tile.cell, request.tile)
                            }
                        }
                        TileLauncherTool(R.drawable.ic_edit_home, stringResource(R.string.edit_home)) {
                            tileActions = null
                            editing = true
                        }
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
                if (locking != null) {
                    Box(
                        Modifier.matchParentSize()
                            .drawBehind {
                                val progress = locking.value
                                drawRect(Color.Black, alpha = progress * progress)
                            }
                            .pointerInput(Unit) { detectTapGestures {} },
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
                        pageScrolls.remove(page.id)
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

        appToCustomize?.let { target ->
            var name by remember(target.component) { mutableStateOf(aliases[target.component.flattenToString()].orEmpty()) }
            AlertDialog(
                onDismissRequest = { appToCustomize = null },
                title = { Text(stringResource(R.string.customize_app)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        NameField(name, target.label, stringResource(R.string.app_alias), onChange = { name = it })
                        AppIconOptions(target.component, entries[target.component], name.ifBlank { target.label })
                        MenuAction(stringResource(R.string.app_info)) {
                            if (onAppInfo(target.component, target.label)) {
                                appToCustomize = null
                                dismissPanel()
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        store.setAlias(target.component, name)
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
                noteFiles = store.noteFiles,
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
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.configuration)) },
                text = { CircularProgressIndicator() },
                confirmButton = {},
            )
        }
    }
}

private data class AppTarget(val component: ComponentName, val label: String)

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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NameField(name, defaultName, stringResource(R.string.screen_name), onChange = { name = it })
                    MenuAction(stringResource(R.string.manage_rows), opensPage = true, onClick = onRows)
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
    val list = rememberLazyListState()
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
                val colors = MaterialTheme.colorScheme
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(pluralStringResource(R.plurals.row_count, count, count), style = MaterialTheme.typography.titleSmall)
                        if (list.canScrollForward || list.canScrollBackward) {
                            Text(
                                stringResource(R.string.scroll_for_rows),
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    LazyColumn(
                        Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 300.dp)
                            .clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHighest)
                            .drawWithContent {
                                drawContent()
                                val indicator = list.scrollIndicatorState ?: return@drawWithContent
                                val extent = indicator.contentSize
                                val viewport = indicator.viewportSize
                                val track = size.height - 12.dp.toPx()
                                if (extent == Int.MAX_VALUE || extent <= viewport || viewport <= 0 || track <= 0) {
                                    return@drawWithContent
                                }
                                val fraction = (indicator.scrollOffset.toFloat() / (extent - viewport)).coerceIn(0f, 1f)
                                val thickness = 3.dp.toPx()
                                val length = (track * viewport / extent).coerceIn(minOf(20.dp.toPx(), track), track)
                                val x = if (layoutDirection == LayoutDirection.Ltr) size.width - 7.dp.toPx() - thickness
                                    else 7.dp.toPx()
                                drawRoundRect(
                                    colors.primary, Offset(x, 6.dp.toPx() + (track - length) * fraction),
                                    Size(thickness, length), CornerRadius(thickness / 2),
                                )
                            },
                        state = list,
                    ) {
                        items(count) { index ->
                            val tiles = remember(page.tiles, index) {
                                page.tiles.count { index in it.cell.row until it.bottom }
                            }
                            val canRemove = count > 1
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .clickable(
                                        enabled = canRemove, role = Role.Button,
                                        onClickLabel = stringResource(R.string.remove_row, index + 1),
                                    ) {
                                        if (tiles > 0) removing = index else onRemove(index)
                                    }
                                    .padding(start = 12.dp, end = 22.dp, top = 8.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.row_number, index + 1), color = colors.onSurface)
                                    Text(
                                        if (tiles == 0) stringResource(R.string.row_empty) else
                                            pluralStringResource(R.plurals.row_tile_count, tiles, tiles),
                                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Text(
                                    stringResource(R.string.remove_tile), style = MaterialTheme.typography.labelLarge,
                                    color = if (canRemove) colors.error else colors.onSurface.copy(alpha = 0.38f),
                                )
                            }
                            if (index < count - 1) HorizontalDivider(Modifier.padding(start = 12.dp, end = 22.dp))
                        }
                    }
                    FilledTonalButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.add_row))
                    }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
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
