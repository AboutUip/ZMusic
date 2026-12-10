package com.kite.zmusic.ui.workshop

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.NetworkPhase
import com.kite.zmusic.plugin.BetterNcmLibs
import com.kite.zmusic.plugin.PluginDebugProbe
import com.kite.zmusic.plugin.PluginRecord
import com.kite.zmusic.ui.catalog.CatalogTopBar
import com.kite.zmusic.ui.chrome.ChromeWallpaperBackdrop
import com.kite.zmusic.ui.chrome.chromePage
import com.kite.zmusic.ui.common.BACK_EDGE_RIGHT
import com.kite.zmusic.ui.common.GlassActionSheet
import com.kite.zmusic.ui.common.LiquidUnderlineTabs
import com.kite.zmusic.ui.common.animateLiquidTabTo
import com.kite.zmusic.ui.common.GlassAlertDialog
import com.kite.zmusic.ui.common.GlassSheetAction
import com.kite.zmusic.ui.common.UrlImage
import com.kite.zmusic.ui.common.UrlImageCache
import com.kite.zmusic.ui.common.ZPullRefresh
import com.kite.zmusic.ui.common.predictiveBackLayer
import com.kite.zmusic.ui.common.rememberPredictiveBackUi
import com.kite.zmusic.ui.community.rememberCommunityLoginOpener
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.main.LandscapeCoverEnter
import com.kite.zmusic.ui.plugin.PluginRowSlots
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.main.LandscapeCoverExit
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.wallpaperItemChrome
import com.kite.zmusic.ui.notice.showIslandNotice
import com.kite.zmusic.ui.theme.MainControls
import com.kite.zmusic.workshop.WorkshopApiError
import com.kite.zmusic.workshop.WorkshopCategories
import com.kite.zmusic.workshop.WorkshopPluginCard
import com.kite.zmusic.workshop.WorkshopPluginDetail
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.kite.zmusic.i18n.t

private fun workshopTabs() = listOf(t("浏览社区"), t("模块"))
private val DrillSlideSpec = tween<IntOffset>(durationMillis = 320, easing = FastOutSlowInEasing)
private val DrillFadeSpec = tween<Float>(durationMillis = 220)

@Composable
fun CreativeWorkshopScreen(
    contentBottomInset: Dp,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPlaySong: ((Long) -> Unit)? = null,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val auth by app.workshopAuthStore.session.collectAsStateWithLifecycle()
    val net by app.networkMode.state.collectAsStateWithLifecycle()
    val communityQr = rememberCommunityLoginOpener(onPlaySong = onPlaySong)
    val pager = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val offline = net.phase == NetworkPhase.Offline
    val landscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val searchVisible = remember { MutableTransitionState(false) }
    var detailId by remember { mutableStateOf<String?>(null) }
    val detailVisible = remember { MutableTransitionState(false) }

    fun openSearch() {
        searchVisible.targetState = true
    }

    fun closeSearch() {
        searchVisible.targetState = false
    }

    fun openDetail(id: String) {
        detailId = id
        detailVisible.targetState = true
    }

    fun closeDetail() {
        detailVisible.targetState = false
    }

    BackHandler(enabled = detailVisible.targetState) { closeDetail() }
    BackHandler(enabled = searchVisible.targetState && !detailVisible.targetState) {
        closeSearch()
    }

    PluginSurfaceSlot(id = "route/creative-workshop", modifier = modifier.fillMaxSize()) {
    Box(
        Modifier
            .fillMaxSize()
            .chromePage(),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding(),
        ) {
            if (auth == null) {
                CatalogTopBar(title = t("创意工坊"), onBack = onBack)
                WorkshopGate(
                    contentBottomInset = contentBottomInset,
                    onConfirm = communityQr.openLogin,
                )
            } else {
                WorkshopHomeTopBar(
                    selected = pager.currentPage,
                    position = pager.currentPage + pager.currentPageOffsetFraction,
                    onBack = onBack,
                    onSearch = { openSearch() },
                    onSelect = { page ->
                        scope.launch { pager.animateLiquidTabTo(page) }
                    },
                )
                HorizontalPager(
                    state = pager,
                    beyondViewportPageCount = 1,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) { page ->
                    if (page == 0) {
                        if (offline) {
                            WorkshopEmptyHint(
                                text = t("浏览需要网络"),
                                contentBottomInset = contentBottomInset,
                            )
                        } else {
                            WorkshopBrowseTab(
                                contentBottomInset = contentBottomInset,
                                onOpenDetail = { openDetail(it) },
                            )
                        }
                    } else {
                        WorkshopModulesTab(contentBottomInset = contentBottomInset)
                    }
                }
            }
        }

        WorkshopDrillLayer(
            visibleState = searchVisible,
            landscape = landscape,
            zIndex = 4f,
            onBack = { closeSearch() },
        ) {
            WorkshopSearchPage(
                contentBottomInset = contentBottomInset,
                offline = offline,
                onBack = { closeSearch() },
                onOpenDetail = { openDetail(it) },
            )
        }

        WorkshopDrillLayer(
            visibleState = detailVisible,
            landscape = landscape,
            zIndex = 5f,
            onBack = { closeDetail() },
        ) {
            val id = detailId
            Column(Modifier.fillMaxSize()) {
                CatalogTopBar(
                    title = t("插件详情"),
                    onBack = { closeDetail() },
                )
                if (id != null) {
                    PluginSurfaceSlot(
                        id = "component/workshop.detail",
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        WorkshopDetailPage(
                            pluginId = id,
                            contentBottomInset = contentBottomInset,
                            offline = offline,
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun WorkshopDrillLayer(
    visibleState: MutableTransitionState<Boolean>,
    landscape: Boolean,
    zIndex: Float,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val covering = visibleState.currentState || visibleState.targetState
    val backUi = rememberPredictiveBackUi(
        enabled = visibleState.targetState,
        onBack = onBack,
    )
    AnimatedVisibility(
        visibleState = visibleState,
        modifier = Modifier
            .fillMaxSize()
            .zIndex(if (covering) zIndex else 0f)
            .predictiveBackLayer(backUi),
        enter = if (landscape) {
            LandscapeCoverEnter
        } else {
            slideInHorizontally(DrillSlideSpec) { it } + fadeIn(DrillFadeSpec)
        },
        exit = if (landscape) {
            LandscapeCoverExit
        } else {
            // 退场方向跟随手势边缘（同 SettingsDrillHost，防右缘快滑末尾横扫回屏）。
            val exitDir = if (backUi.swipeEdge == BACK_EDGE_RIGHT && backUi.progress > 0f) -1f else 1f
            slideOutHorizontally(DrillSlideSpec) { (exitDir * it).toInt() } + fadeOut(DrillFadeSpec)
        },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            ChromeWallpaperBackdrop()
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding(),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun WorkshopHomeTopBar(
    selected: Int,
    position: Float,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 8.dp),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .size(40.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBack,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = ZIcons.Back,
                contentDescription = t("返回"),
                tint = MainPalette.Ink,
                modifier = Modifier.size(22.dp),
            )
        }
        LiquidUnderlineTabs(
            labels = workshopTabs(),
            selectedIndex = selected,
            position = position,
            onSelect = onSelect,
            fontSize = 16.sp,
            tabPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            indicatorGap = 5.dp,
            modifier = Modifier.align(Alignment.Center),
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .size(40.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onSearch,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = ZIcons.Search,
                contentDescription = t("搜索插件"),
                tint = MainPalette.Ink,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun WorkshopCategoryRow(
    selected: String,
    onSelect: (String) -> Unit,
) {
    PluginSurfaceSlot(id = "component/workshop.categories", modifier = Modifier.fillMaxWidth()) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            WorkshopCategories.ALL to t("全部"),
            WorkshopCategories.BETTERNCM to t("BetterNCM"),
        ).forEach { (id, label) ->
            val on = selected == id
            Text(
                text = label,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (on) MainPalette.Accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelect(id) },
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                style = TextStyle(
                    color = if (on) MainPalette.Accent else MainPalette.Secondary,
                    fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                ),
            )
        }
    }
    }
}

@Composable
private fun WorkshopGate(
    contentBottomInset: Dp,
    onConfirm: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .padding(bottom = contentBottomInset + 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            t("授权登录社区"),
            style = TextStyle(
                color = MainPalette.Ink,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            t("点一次授权，社区会记住这个网易云账号。之后创意工坊、一起听和二楼都用这份登录，更新应用也不会掉。"),
            style = TextStyle(
                color = MainPalette.Secondary,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            ),
        )
        Spacer(Modifier.height(22.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(MainPalette.Accent)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onConfirm,
                )
                .padding(horizontal = 22.dp, vertical = 12.dp),
        ) {
            Text(
                t("授权登录"),
                style = TextStyle(
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}

@Composable
private fun WorkshopEmptyHint(text: String, contentBottomInset: Dp) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(bottom = contentBottomInset),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = TextStyle(color = MainPalette.Secondary, fontSize = 15.sp))
    }
}

@Composable
private fun WorkshopBrowseTab(
    contentBottomInset: Dp,
    onOpenDetail: (String) -> Unit,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val repo = app.workshopRepository
    var category by remember { mutableStateOf(WorkshopCategories.ALL) }
    var query by remember { mutableStateOf("") }
    var appliedQuery by remember { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    var items by remember { mutableStateOf<List<WorkshopPluginCard>>(emptyList()) }
    var more by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(1) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    fun loadFirst(pull: Boolean, q: String) {
        scope.launch {
            if (pull) refreshing = true
            val selected = category
            runCatching { repo.listPlugins(1, q = q, category = selected, refresh = pull) }
                .onSuccess {
                    if (category != selected) return@onSuccess
                    val currentQ = if (category == WorkshopCategories.BETTERNCM) appliedQuery else ""
                    if (currentQ != q) return@onSuccess
                    items = it.entries
                    more = it.more
                    page = 1
                    failed = false
                }
                .onFailure {
                    if (category != selected) return@onFailure
                    val currentQ = if (category == WorkshopCategories.BETTERNCM) appliedQuery else ""
                    if (currentQ != q) return@onFailure
                    if (!pull || items.isEmpty()) {
                        items = emptyList()
                        more = false
                    }
                    failed = items.isEmpty()
                }
            if (category == selected) {
                val currentQ = if (category == WorkshopCategories.BETTERNCM) appliedQuery else ""
                if (currentQ == q) {
                    ready = true
                    refreshing = false
                }
            }
        }
    }

    LaunchedEffect(query) {
        if (category != WorkshopCategories.BETTERNCM) return@LaunchedEffect
        delay(200)
        val next = query.trim()
        if (next != appliedQuery) appliedQuery = next
    }

    LaunchedEffect(category, appliedQuery) {
        items = emptyList()
        more = false
        page = 1
        ready = false
        failed = false
        val q = if (category == WorkshopCategories.BETTERNCM) appliedQuery else ""
        loadFirst(pull = false, q = q)
    }

    LaunchedEffect(listState, more, loadingMore, ready, failed, refreshing, category, appliedQuery) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 3
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && more && ready && !failed && !loadingMore && !refreshing) {
                loadingMore = true
                val next = page + 1
                val selected = category
                val q = if (selected == WorkshopCategories.BETTERNCM) appliedQuery else ""
                runCatching { repo.listPlugins(next, q = q, category = selected) }
                    .onSuccess {
                        if (category != selected) return@onSuccess
                        items = items + it.entries
                        more = it.more
                        page = next
                    }
                if (category == selected) loadingMore = false
            }
        }
    }

    PluginSurfaceSlot(id = "component/workshop.browse", modifier = Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        WorkshopCategoryRow(
            selected = category,
            onSelect = {
                query = ""
                appliedQuery = ""
                category = it
            },
        )
        if (category == WorkshopCategories.BETTERNCM) {
            WorkshopSearchField(
                value = query,
                onValueChange = { query = it },
                onSearch = { },
                onClear = {
                    query = ""
                    appliedQuery = ""
                },
                focusRequester = searchFocus,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        ZPullRefresh(
            refreshing = refreshing,
            onRefresh = {
                val q = if (category == WorkshopCategories.BETTERNCM) appliedQuery else ""
                loadFirst(pull = true, q = q)
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                !ready && !failed -> {
                    Box(Modifier.fillMaxSize())
                }
                failed && items.isEmpty() -> {
                    WorkshopEmptyHint(
                        if (category == WorkshopCategories.BETTERNCM) {
                            t("插件市场暂时打不开")
                        } else {
                            t("社区服务器繁忙")
                        },
                        contentBottomInset,
                    )
                }
                items.isEmpty() -> {
                    WorkshopEmptyHint(
                        if (category == WorkshopCategories.BETTERNCM && appliedQuery.isNotEmpty()) {
                            t("没有找到相关插件")
                        } else if (category == WorkshopCategories.BETTERNCM) {
                            t("这个分类还没有插件")
                        } else {
                            t("暂无上架插件")
                        },
                        contentBottomInset,
                    )
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = contentBottomInset + 16.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(items, key = { it.id }) { card ->
                            WorkshopCardRow(card) { onOpenDetail(card.id) }
                        }
                        if (loadingMore) {
                            item {
                                Box(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        t("加载中"),
                                        style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun WorkshopSearchPage(
    contentBottomInset: Dp,
    offline: Boolean,
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val repo = app.workshopRepository
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<WorkshopPluginCard>>(emptyList()) }
    var more by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(1) }
    var searching by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var didSearch by remember { mutableStateOf(false) }
    var searchFailed by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        delay(80)
        runCatching {
            searchFocus.requestFocus()
            keyboard?.show()
        }
    }

    fun runSearch(q: String, reset: Boolean) {
        val trimmed = q.trim()
        if (trimmed.isEmpty()) {
            items = emptyList()
            more = false
            didSearch = false
            searchFailed = false
            return
        }
        scope.launch {
            if (reset) searching = true
            val targetPage = if (reset) 1 else page + 1
            val market = if (reset) {
                runCatching {
                    repo.listPlugins(1, trimmed, category = WorkshopCategories.BETTERNCM, perPage = 80)
                }.getOrNull()
            } else {
                null
            }
            val community = runCatching { repo.listPlugins(targetPage, trimmed) }
            val marketEntries = market?.entries.orEmpty()
            val communityPage = community.getOrNull()
            if (communityPage == null && marketEntries.isEmpty() && reset) {
                items = emptyList()
                more = false
                searchFailed = true
                didSearch = true
            } else if (communityPage == null && !reset) {
                didSearch = true
            } else {
                val communityEntries = communityPage?.entries.orEmpty()
                items = if (reset) marketEntries + communityEntries else items + communityEntries
                more = communityPage?.more == true
                page = targetPage
                didSearch = true
                searchFailed = false
            }
            searching = false
            loadingMore = false
        }
    }

    LaunchedEffect(listState, more, loadingMore, searching, query) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 3
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && more && didSearch && !searching && !loadingMore) {
                loadingMore = true
                runSearch(query, reset = false)
            }
        }
    }

    PluginSurfaceSlot(id = "component/workshop.search", modifier = Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            keyboard?.hide()
                            focus.clearFocus(force = true)
                            onBack()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ZIcons.Back,
                    contentDescription = t("返回"),
                    tint = MainPalette.Ink,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = t("搜索插件"),
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
        WorkshopSearchField(
            value = query,
            onValueChange = { query = it },
            onSearch = {
                focus.clearFocus()
                keyboard?.hide()
                runSearch(query, reset = true)
            },
            onClear = {
                query = ""
                items = emptyList()
                more = false
                didSearch = false
                searchFailed = false
                focus.clearFocus()
            },
            focusRequester = searchFocus,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        val status = when {
            (offline || searchFailed) && items.isEmpty() -> t("社区服务器繁忙")
            query.trim().isEmpty() -> t("输入插件名或 id")
            searching && items.isEmpty() -> null
            didSearch && items.isEmpty() -> t("没有找到相关插件")
            didSearch -> t("找到 %s 个", items.size)
            else -> null
        }
        if (status != null) {
            Text(
                text = status,
                color = MainPalette.Secondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp),
            )
        }
        when {
            !searching && (offline || searchFailed) && items.isEmpty() -> {
                WorkshopEmptyHint(t("社区服务器繁忙"), contentBottomInset)
            }
            searching && items.isEmpty() -> {
                Box(Modifier.fillMaxSize())
            }
            items.isEmpty() -> Spacer(Modifier.weight(1f))
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = contentBottomInset + 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items, key = { "${it.category}:${it.id}" }) { card ->
                        WorkshopCardRow(card) { onOpenDetail(card.id) }
                    }
                    if (loadingMore) {
                        item {
                            Box(
                                Modifier.fillMaxWidth().padding(12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = MainPalette.Accent,
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun WorkshopSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .wallpaperItemChrome(RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = ZIcons.Search,
            contentDescription = null,
            tint = MainPalette.Hint,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.take(80)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            textStyle = TextStyle(
                color = MainPalette.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(MainPalette.Accent),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) {
                        Text(
                            text = t("搜索插件名或 id"),
                            color = MainPalette.Hint,
                            fontSize = 15.sp,
                        )
                    }
                    inner()
                }
            },
        )
        if (value.isNotEmpty()) {
            Icon(
                imageVector = ZIcons.Close,
                contentDescription = t("清除"),
                tint = MainPalette.Hint,
                modifier = Modifier
                    .size(18.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClear,
                    ),
            )
        }
    }
}

@Composable
private fun WorkshopCardRow(card: WorkshopPluginCard, onClick: () -> Unit) {
    PluginRowSlots(
        templateId = "row/workshop-plugin",
        instanceId = "row/workshop-plugin/workshop/${card.id}",
        modifier = Modifier.fillMaxWidth(),
    ) {
    Row(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MainPalette.Placeholder),
            contentAlignment = Alignment.Center,
        ) {
            if (card.coverUrl.startsWith("http://") || card.coverUrl.startsWith("https://")) {
                UrlImage(
                    url = card.coverUrl,
                    contentDescription = card.name,
                    modifier = Modifier.fillMaxSize(),
                    maxPx = UrlImageCache.THUMB_MAX_PX,
                )
            } else {
                Icon(
                    ZIcons.Extension,
                    contentDescription = null,
                    tint = MainPalette.Secondary,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                card.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                card.description.ifBlank { card.id },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 18.sp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                t(
                    "v%s · ★ %s · %s 次下载",
                    card.versionLabel.ifBlank { card.version.toString() },
                    String.format("%.1f", card.ratingAvg),
                    card.downloads,
                ),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
            )
        }
    }
    }
}

@Composable
private fun WorkshopModulesTab(contentBottomInset: Dp) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val repo = app.workshopRepository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modulesRevision by repo.modulesRevision().collectAsStateWithLifecycle()
    val pluginPages by app.pluginEngine.ui.pages.collectAsStateWithLifecycle()
    var modules by remember { mutableStateOf(listModulesOrdered(repo)) }
    var moreTarget by remember { mutableStateOf<PluginRecord?>(null) }
    var confirmDelete by remember { mutableStateOf<PluginRecord?>(null) }
    var installing by remember { mutableStateOf(false) }
    val switchColors = MainControls.switchColors()

    fun refresh() {
        modules = listModulesOrdered(repo)
    }

    LaunchedEffect(modulesRevision) { refresh() }

    val pickZpp = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null || installing) return@rememberLauncherForActivityResult
        installing = true
        scope.launch {
            try {
                val copied = withContext(Dispatchers.IO) { copyPickedZpp(context, uri) }
                if (copied == null) {
                    context.showIslandNotice(t("无法读取所选文件"))
                } else {
                    try {
                        repo.installFromLocalZpp(copied)
                        refresh()
                    } finally {
                        copied.delete()
                    }
                }
            } finally {
                installing = false
            }
        }
    }

    PluginSurfaceSlot(id = "component/workshop.modules", modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = contentBottomInset + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "local-install") {
            InstallLocalZppRow(
                busy = installing,
                onClick = {
                    if (!installing) pickZpp.launch(arrayOf("*/*"))
                },
            )
        }
        items(modules, key = { it.id }) { rec ->
            val probe = rec.id == PluginDebugProbe.ID
            val bundledLib = BetterNcmLibs.isModule(rec.id)
            ModuleRow(
                record = rec,
                readOnly = probe || bundledLib,
                switchColors = switchColors,
                onEnabled = { enabled ->
                    if (probe || bundledLib) return@ModuleRow
                    repo.setModuleEnabled(rec.id, enabled)
                    refresh()
                },
                onMore = if (probe || bundledLib) {
                    null
                } else {
                    { moreTarget = rec }
                },
            )
        }
    }

    moreTarget?.let { rec ->
        GlassActionSheet(
            title = rec.name,
            message = rec.id,
            onDismiss = { moreTarget = null },
            contentKey = "workshop-module-${rec.id}",
            actions = buildList {
                if (!pluginPages[rec.id].isNullOrEmpty()) {
                    add(
                        GlassSheetAction(t("打开页面")) {
                            app.pluginEngine.ui.openPreferred(rec.id)
                            moreTarget = null
                        },
                    )
                }
                add(
                    GlassSheetAction(t("删除"), destructive = true) {
                        confirmDelete = rec
                        moreTarget = null
                    },
                )
            },
        )
    }
    confirmDelete?.let { rec ->
        GlassAlertDialog(
            title = t("删除插件？"),
            message = t("「%s」会从本机移除，可之后再从创意工坊安装。", rec.name),
            confirmLabel = t("删除"),
            confirmDestructive = true,
            onConfirm = {
                confirmDelete = null
                val ok = repo.uninstallModule(rec.id)
                refresh()
                context.showIslandNotice(
                    if (ok) t("已删除「%s」", rec.name) else t("删除失败"),
                )
            },
            onDismiss = { confirmDelete = null },
        )
    }
    }
}

private fun listModulesOrdered(repo: com.kite.zmusic.workshop.WorkshopRepository): List<PluginRecord> {
    val list = repo.modules()
    val probe = list.find { it.id == PluginDebugProbe.ID } ?: PluginRecord(
        id = PluginDebugProbe.ID,
        name = t("引擎探针"),
        version = 1,
        entry = "index.js",
        engineMin = 1,
        engineMax = null,
        enabled = false,
        quarantined = false,
    )
    val others = list
        .filter { it.id != PluginDebugProbe.ID && !BetterNcmLibs.isModule(it.id) }
        .sortedBy { it.name.lowercase() }
    return listOf(probe) + BetterNcmLibs.moduleRecords() + others
}

private fun copyPickedZpp(context: Context, uri: Uri): File? {
    val dest = File(context.cacheDir, "workshop-local-${System.nanoTime()}.zpp")
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: run {
            dest.delete()
            return null
        }
        dest
    }.getOrElse {
        dest.delete()
        null
    }
}

@Composable
private fun InstallLocalZppRow(
    busy: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(RoundedCornerShape(16.dp))
            .clickable(
                enabled = !busy,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MainPalette.Accent.copy(alpha = if (busy) 0.12f else 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MainPalette.Accent,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = ZIcons.Add,
                    contentDescription = null,
                    tint = MainPalette.Accent,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (busy) t("正在安装…") else t("从本地安装 ZPP 插件"),
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                t("选择本机 .zpp 包，安装后默认不启用"),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
            )
        }
    }
}

@Composable
private fun ModuleRow(
    record: PluginRecord,
    readOnly: Boolean,
    switchColors: SwitchColors,
    onEnabled: (Boolean) -> Unit,
    onMore: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                record.name,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (readOnly) {
                    if (BetterNcmLibs.isModule(record.id)) {
                        t("内置依赖 · 已留在引擎里")
                    } else {
                        t("引擎探针 · 仅显示")
                    }
                } else {
                    buildString {
                        append(record.id)
                        append(" · v")
                        append(record.version)
                        if (record.quarantined) append(t(" · 已隔离"))
                    }
                },
                style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
            )
        }
        if (readOnly) {
            Text(
                t("系统"),
                style = TextStyle(
                    color = MainPalette.Hint,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
        } else {
            Switch(
                checked = record.enabled && !record.quarantined,
                onCheckedChange = onEnabled,
                enabled = !record.quarantined,
                colors = switchColors,
            )
        }
        if (onMore != null) {
            Box(
                Modifier
                    .padding(start = 4.dp)
                    .size(36.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onMore,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ZIcons.More,
                    contentDescription = t("更多"),
                    tint = MainPalette.Hint,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun WorkshopDetailPage(
    pluginId: String,
    contentBottomInset: Dp,
    offline: Boolean,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val repo = app.workshopRepository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<WorkshopPluginDetail?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadFailedHint by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var myRating by remember { mutableIntStateOf(0) }
    var aboutExpanded by remember { mutableStateOf(false) }
    val modulesRevision by repo.modulesRevision().collectAsStateWithLifecycle()
    val localModule = remember(modulesRevision, pluginId) { repo.findModule(pluginId) }

    LaunchedEffect(pluginId, offline) {
        if (offline) {
            loading = false
            loadFailedHint = null
            return@LaunchedEffect
        }
        loading = true
        loadFailedHint = null
        val result = runCatching { repo.detail(pluginId) }
        val d = result.getOrNull()
        detail = d
        myRating = d?.myRating ?: 0
        if (d == null) {
            loadFailedHint = when (val err = result.exceptionOrNull()) {
                is WorkshopApiError.Missing -> t("插件不存在或已下架")
                is WorkshopApiError.Unauthorized -> t("需要重新确认社区身份")
                else -> t("社区服务器繁忙")
            }
        }
        loading = false
        if (d != null && WorkshopCategories.matches(d.card, WorkshopCategories.BETTERNCM)) {
            val about = runCatching { repo.betterNcmReadme(pluginId) }.getOrNull().orEmpty()
            if (about.isNotBlank()) detail = d.copy(readme = about)
        }
    }

    if (offline) {
        WorkshopEmptyHint(t("详情需要网络"), contentBottomInset)
        return
    }
    if (loading) {
        Box(Modifier.fillMaxSize())
        return
    }
    val d = detail
    if (d == null) {
        WorkshopEmptyHint(loadFailedHint ?: t("社区服务器繁忙"), contentBottomInset)
        return
    }

    val readmeSource = d.readme
    val aboutPreviewBlocks = 4
    val totalBlocks = remember(readmeSource) { readmeBlockCount(readmeSource) }
    val canExpandAbout = totalBlocks > aboutPreviewBlocks || d.readmeTruncated

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = contentBottomInset + 24.dp),
    ) {
        // 头图区：图标 + 标题 + 作者（Play 货架感）
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MainPalette.Placeholder),
            ) {
                if (d.card.coverUrl.startsWith("http://") || d.card.coverUrl.startsWith("https://")) {
                    UrlImage(
                        url = d.card.coverUrl,
                        contentDescription = d.card.name,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        ZIcons.Extension,
                        contentDescription = null,
                        tint = MainPalette.Secondary,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(36.dp),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    d.card.name,
                    style = TextStyle(
                        color = MainPalette.Ink,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 28.sp,
                    ),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    d.card.author.ifBlank { d.card.id },
                    style = TextStyle(
                        color = MainPalette.Accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    d.card.id,
                    style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        // 指标条：评分 | 下载 | 体积 | 版本
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkshopMetricCell(
                primary = if (d.card.ratingCount > 0) {
                    String.format("%.1f", d.card.ratingAvg)
                } else {
                    "—"
                },
                secondary = if (d.card.ratingCount > 0) {
                    t("★ · %s 人", d.card.ratingCount)
                } else {
                    t("暂无评分")
                },
            )
            WorkshopMetricDivider()
            WorkshopMetricCell(
                primary = formatWorkshopCount(d.card.downloads),
                secondary = t("次下载"),
            )
            WorkshopMetricDivider()
            WorkshopMetricCell(
                primary = formatWorkshopBytes(d.sizeBytes),
                secondary = t("大小"),
            )
            WorkshopMetricDivider()
            WorkshopMetricCell(
                primary = "v${d.card.versionLabel.ifBlank { d.card.version.toString() }}",
                secondary = t("引擎 %s", d.card.engineMin) +
                    (d.card.engineMax?.let { "–$it" } ?: "+"),
            )
        }

        Spacer(Modifier.height(18.dp))

        val canInstall = localModule == null || localModule.version < d.card.version
        val installLabel = when {
            busy -> t("处理中…")
            localModule == null -> t("安装")
            localModule.version < d.card.version -> t("更新")
            else -> t("已安装")
        }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    when {
                        busy -> MainPalette.Accent.copy(alpha = 0.45f)
                        canInstall -> MainPalette.Accent
                        else -> MainPalette.Ink.copy(alpha = 0.18f)
                    },
                )
                .clickable(
                    enabled = !busy && canInstall,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    busy = true
                    scope.launch {
                        repo.downloadAndInstall(d)
                        busy = false
                    }
                }
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                installLabel,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                localModule != null && localModule.version >= d.card.version ->
                    t("已在本机 · 到「模块」开启后才会运行")
                else ->
                    t("安装后默认不启用，请到「模块」打开开关。")
            },
            style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
        )

        Spacer(Modifier.height(22.dp))
        Text(
            t("关于此插件"),
            style = TextStyle(
                color = MainPalette.Ink,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
            ),
        )
        if (d.card.description.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                d.card.description,
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                ),
            )
        }
        Spacer(Modifier.height(10.dp))
        if (readmeSource.isBlank()) {
            Text(
                t("暂无说明"),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 14.sp),
            )
        } else {
            WorkshopReadmeMarkdown(
                source = readmeSource,
                maxBlocks = if (aboutExpanded) null else aboutPreviewBlocks,
            )
            if (canExpandAbout) {
                Text(
                    if (aboutExpanded) t("收起") else t("查看更多"),
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { aboutExpanded = !aboutExpanded },
                    style = TextStyle(
                        color = MainPalette.Accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
            if (d.readmeTruncated && aboutExpanded) {
                Text(
                    t("（服务端已截断）"),
                    style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
                )
            }
        }

        Spacer(Modifier.height(22.dp))
        Text(
            t("评分"),
            style = TextStyle(
                color = MainPalette.Ink,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
            ),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (d.card.ratingCount > 0) {
                    String.format("%.1f", d.card.ratingAvg)
                } else {
                    "—"
                },
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    (1..5).forEach { star ->
                        Text(
                            if (star <= myRating) "★" else "☆",
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                scope.launch {
                                    runCatching { repo.rate(pluginId, star) }
                                        .onSuccess {
                                            myRating = it.myRating ?: star
                                            detail = d.copy(
                                                card = d.card.copy(
                                                    ratingAvg = it.ratingAvg,
                                                    ratingCount = it.ratingCount,
                                                ),
                                                myRating = it.myRating,
                                            )
                                        }
                                        .onFailure { context.showIslandNotice(it.toUserMessage()) }
                                }
                            },
                            style = TextStyle(color = MainPalette.Accent, fontSize = 22.sp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    if (myRating > 0) t("已评 %s 星 · 点击可改", myRating) else t("点星评分"),
                    style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
                )
                if (myRating > 0) {
                    Text(
                        t("取消评分"),
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                scope.launch {
                                    runCatching { repo.clearRating(pluginId) }
                                        .onSuccess {
                                            myRating = 0
                                            detail = d.copy(
                                                card = d.card.copy(
                                                    ratingAvg = it.ratingAvg,
                                                    ratingCount = it.ratingCount,
                                                ),
                                                myRating = null,
                                            )
                                        }
                                        .onFailure { context.showIslandNotice(it.toUserMessage()) }
                                }
                            },
                        style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkshopMetricCell(primary: String, secondary: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            primary,
            style = TextStyle(
                color = MainPalette.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            secondary,
            style = TextStyle(color = MainPalette.Secondary, fontSize = 11.sp),
        )
    }
}

@Composable
private fun WorkshopMetricDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(28.dp)
            .background(MainPalette.Ink.copy(alpha = 0.12f)),
    )
}

private fun formatWorkshopBytes(bytes: Long): String {
    if (bytes < 1024) return "${bytes}B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.0fKB", kb)
    val mb = kb / 1024.0
    return if (mb < 10) String.format("%.1fMB", mb) else String.format("%.0fMB", mb)
}

private fun formatWorkshopCount(n: Int): String = com.kite.zmusic.i18n.I18n.formatCompactCount(n.toLong())

private fun Throwable.toUserMessage(): String = when (this) {
    is WorkshopApiError.Unauthorized -> t("需要重新确认社区身份")
    is WorkshopApiError.RateLimited -> t("请求太频繁，稍后再试")
    is WorkshopApiError.Missing -> t("插件不存在或已下架")
    is WorkshopApiError.Message -> message
    else -> message?.takeIf { it.isNotBlank() } ?: t("网络出错")
}
